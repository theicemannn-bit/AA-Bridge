package dev.caraalink.aa

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import java.util.TimeZone
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Day/night for AA's night-mode sensor, from the sun's position at the phone's location.
 *
 * Fix: previously this returned null whenever there was no cached location (permission
 * missing, GPS off, or simply nothing had asked for a fix yet), so no night event was ever
 * sent and Android Auto stayed on the day theme all night. Now it
 *  1. actively requests a fresh fix when there is none (or it is very old), and
 *  2. falls back to a sun estimate from the device time zone until a fix arrives,
 * so it always answers.
 */
object NightMode {

    /** A location older than this triggers a background refresh (still used meanwhile). */
    private const val STALE_MS = 6 * 60 * 60 * 1000L

    /** Don't ask the location service more often than this. */
    private const val REFRESH_INTERVAL_MS = 10 * 60 * 1000L

    @Volatile private var freshLocation: Location? = null
    @Volatile private var lastRefreshAt = 0L

    /** Never null: real sun position when a location is known, time-zone estimate otherwise. */
    fun current(context: Context): Boolean? {
        val now = System.currentTimeMillis()
        val location = bestLocation(context)
        if (location == null || now - location.time > STALE_MS) refresh(context, now)
        return if (location != null) {
            isNight(location.latitude, location.longitude, now)
        } else {
            isNightByTimeZone(now, TimeZone.getDefault())
        }
    }

    /**
     * Fallback without a location: treat the time zone's standard meridian (raw UTC offset x 15°)
     * as the longitude and assume the equator. Accurate to within minutes near the equator
     * (e.g. Indonesia) and within an hour or two at high latitudes -- far better than "always day".
     */
    fun isNightByTimeZone(epochMillis: Long, timeZone: TimeZone): Boolean {
        val offsetHours = timeZone.rawOffset / 3_600_000.0
        return isNight(0.0, offsetHours * 15.0, epochMillis)
    }

    private fun hasPermission(context: Context): Boolean =
        context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    private fun bestLocation(context: Context): Location? {
        val fresh = freshLocation
        if (!hasPermission(context)) return fresh
        val lm = context.getSystemService(LocationManager::class.java) ?: return fresh
        val cached = try {
            lm.getProviders(true).mapNotNull { lm.getLastKnownLocation(it) }.maxByOrNull { it.time }
        } catch (e: Exception) {
            null
        }
        return listOfNotNull(fresh, cached).maxByOrNull { it.time }
    }

    @SuppressLint("MissingPermission")
    private fun refresh(context: Context, now: Long) {
        if (now - lastRefreshAt < REFRESH_INTERVAL_MS || !hasPermission(context)) return
        lastRefreshAt = now
        val lm = context.getSystemService(LocationManager::class.java) ?: return
        val provider = listOf(LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
            .firstOrNull { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) } ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                lm.getCurrentLocation(provider, null, context.mainExecutor) { location ->
                    if (location != null) freshLocation = location
                }
            } else {
                // Android 10: implement every LocationListener method explicitly -- they are
                // abstract on API 29, so a lambda-only listener could crash there.
                val listener = object : LocationListener {
                    override fun onLocationChanged(location: Location) {
                        freshLocation = location
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}

                    override fun onProviderEnabled(provider: String) {}

                    override fun onProviderDisabled(provider: String) {}
                }
                @Suppress("DEPRECATION")
                lm.requestSingleUpdate(provider, listener, Looper.getMainLooper())
            }
        } catch (e: Exception) {
            // No fix this round; the time-zone fallback keeps answering.
        }
    }

    /** Sun below the standard sunset altitude (-0.833°). Low-precision Astronomical Almanac formula. */
    fun isNight(latitude: Double, longitude: Double, epochMillis: Long): Boolean {
        val n = epochMillis / 86_400_000.0 + 2440587.5 - 2451545.0
        val meanLongitude = 280.460 + 0.9856474 * n
        val anomaly = Math.toRadians(357.528 + 0.9856003 * n)
        val eclipticLongitude = Math.toRadians(meanLongitude + 1.915 * sin(anomaly) + 0.020 * sin(2 * anomaly))
        val obliquity = Math.toRadians(23.439 - 0.0000004 * n)
        val declination = asin(sin(obliquity) * sin(eclipticLongitude))
        val rightAscension = Math.toDegrees(atan2(cos(obliquity) * sin(eclipticLongitude), cos(eclipticLongitude)))
        val siderealDegrees = (18.697374558 + 24.06570982441908 * n) * 15
        val hourAngle = Math.toRadians(siderealDegrees + longitude - rightAscension)
        val lat = Math.toRadians(latitude)
        val altitude = Math.toDegrees(asin(sin(lat) * sin(declination) + cos(lat) * cos(declination) * cos(hourAngle)))
        return altitude < -0.833
    }
}
