package dev.caraalink.wireless

import android.content.Context
import android.net.ConnectivityManager
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import dev.caraalink.link.SocketTransport
import java.io.IOException
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Finding the car when the phone is the access point.
 *
 * This is the one case where the car cannot be discovered the usual way. Android gives no
 * public API to list the clients of a hotspot (`WifiManager` has no such call; the ones that
 * exist are `@hide`), so "Nearby cars" is legitimately empty here. The car is a plain DHCP
 * client of ours, and the only thing left is to look for it on the network we hand out.
 *
 * So: ask mDNS first (cheap and exact -- CarbitLink advertises `_EasyConn._tcp` on its own
 * Wi-Fi transport), and if nothing answers, probe our own /24 for the two ports a phone-link
 * client listens on. Whatever answers gets CarbitLink's "connect back to me" hello
 * ([CarHello]): the phone cannot start the car's mirror protocol by itself, the car has to open
 * the three ports the session is already listening on.
 *
 * Every step logs real numbers (interface, address, host, port, timing), because the open
 * question -- does this head unit dial the gateway, answer a hello, or neither -- can only be
 * settled from a drive log.
 */
object HotspotDiscovery {

    /**
     * Ports a phone-link client may be listening on for the hello.
     *
     * 10931 is first because a logged CarbitLink head unit advertised exactly that in its
     * `_EasyConn._tcp` record; 10930 is [CarHello.PORT], the documented default. 10922 is the PXC
     * control port, which a head unit running the server side has open. mDNS normally settles the
     * question, so the sweep only has to guess when mDNS says nothing.
     */
    val HELLO_PORTS = listOf(10931, CarHello.PORT, 10922)

    /** Short on purpose: on a local /24 an open port answers in single-digit milliseconds. */
    const val CONNECT_TIMEOUT_MS = 350

    private const val SCAN_THREADS = 32
    private const val MDNS_TIMEOUT_MS = 5_000L
    private const val SCAN_BUDGET_MS = 20_000L

    /** An interface we hand addresses out on, and the address we hold on it. */
    data class LocalNetwork(val iface: String, val address: Inet4Address) {
        val host: String get() = address.hostAddress.orEmpty()
    }

    /**
     * Every private IPv4 address we hold on a real interface. Wi-Fi Direct, loopback and mobile
     * data are excluded: none of them is where a hotspot client would appear, and sweeping a
     * carrier network would be both useless and rude.
     */
    fun localNetworks(): List<LocalNetwork> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .filterNot { iface -> EXCLUDED_PREFIXES.any { prefix -> iface.name.startsWith(prefix) } }
            .flatMap { iface ->
                iface.inetAddresses.toList().filterIsInstance<Inet4Address>()
                    .filter { SocketTransport.isPrivateAddress(it) }
                    .map { LocalNetwork(iface.name, it) }
            }
    }.getOrDefault(emptyList())

    /** The address a hotspot client has to aim at; what the waiting screen shows the driver. */
    fun hotspotAddress(networks: List<LocalNetwork> = localNetworks()): String? = networks.firstOrNull()?.host

    /**
     * The interface carrying the phone's normal Wi-Fi connection, if any -- i.e. someone else's
     * network. A car only ever joins the hotspot we host, so this one is never worth sweeping.
     */
    fun activeWifiInterface(context: Context): String? = runCatching {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return@runCatching null
        val network = cm.activeNetwork ?: return@runCatching null
        cm.getLinkProperties(network)?.interfaceName
    }.getOrNull()

    /**
     * Which local networks to look on, in order of preference.
     *
     * A phone can hold a station address (`wlan0`, the network it joined) and a hotspot address
     * (`ap0`) at once, and sweeping the station means scanning a network we do not own -- slow,
     * useless on someone else's router, and rude. So an access-point address is tried first. The
     * station stays in the list rather than being dropped: when the driver joins the car's own
     * network (or a shared router) there is no `ap0` at all, and stopping at "no access point"
     * is exactly the bug that made a shared Wi-Fi look unsupported.
     */
    fun sweepableNetworks(networks: List<LocalNetwork>, stationIface: String?): List<LocalNetwork> =
        networks.sortedWith(
            compareByDescending<LocalNetwork> { looksLikeAccessPoint(it.iface) }
                // Last resort, not excluded: someone else's network is still a place the car can be.
                .thenByDescending { it.iface == stationIface },
        )

    /**
     * Vendor SoftAP interface names, matched exactly or with a numeric suffix (`ap0`, `swlan0`,
     * `softap0`, `wlan1`). Deliberately not a prefix test: `"ap".startsWith` style matching treats
     * names like `apn0` or a second station (`wlan1`) as an access point, which reorders the sweep
     * onto the wrong interface.
     */
    internal fun looksLikeAccessPoint(iface: String): Boolean =
        ACCESS_POINT_NAMES.any { base -> iface == base || iface.matches(Regex("$base\\d+")) }

    /**
     * Every usable host in [address]'s own /24, minus our own address. A /24 window regardless
     * of the real prefix keeps the sweep bounded even where a /16 is handed out.
     */
    fun hostsToScan(address: Inet4Address): List<String> {
        val b = address.address
        val prefix = "${b[0].toInt() and 0xFF}.${b[1].toInt() and 0xFF}.${b[2].toInt() and 0xFF}"
        val own = b[3].toInt() and 0xFF
        return (1..254).filter { it != own }.map { "$prefix.$it" }
    }

    /** True if something accepts a TCP connection on [host]:[port] within [timeoutMs]. */
    fun isOpen(host: String, port: Int, timeoutMs: Int = CONNECT_TIMEOUT_MS): Boolean = try {
        Socket().use { it.connect(InetSocketAddress(host, port), timeoutMs) }
        true
    } catch (_: IOException) {
        false
    }

    /**
     * Sweeps [network] for a phone-link client, returning the first host that answered and the
     * port it answered on. Bounded: 254 hosts, two ports, [CONNECT_TIMEOUT_MS] each,
     * [SCAN_THREADS] at a time.
     */
    fun sweep(network: LocalNetwork, log: (String) -> Unit): CarEndpoint? {
        val started = System.currentTimeMillis()
        val hosts = hostsToScan(network.address)
        val pool = Executors.newFixedThreadPool(SCAN_THREADS) { r ->
            Thread(r, "hotspot-sweep").apply { isDaemon = true }
        }
        try {
            val tasks = hosts.map { host ->
                Callable<CarEndpoint?> {
                    HELLO_PORTS.firstOrNull { port -> isOpen(host, port) }?.let { CarEndpoint(host, it) }
                }
            }
            val answers = pool.invokeAll(tasks, SCAN_BUDGET_MS, TimeUnit.MILLISECONDS)
                .mapNotNull { future -> runCatching { future.get() }.getOrNull() }
            val elapsed = System.currentTimeMillis() - started
            log(
                "hotspot sweep ${network.iface}/${network.host}: ${hosts.size} hosts, " +
                    "${answers.size} answered in ${elapsed}ms" +
                    if (answers.isEmpty()) " (nothing on ${HELLO_PORTS.joinToString("/")})" else "",
            )
            return answers.firstOrNull()
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            return null
        } finally {
            pool.shutdownNow()
        }
    }

    /** Where a car was found: its address, and the port it actually listens on. */
    data class CarEndpoint(val host: String, val port: Int)

    /**
     * Full sequence for a hotspot session: mDNS, then the sweep, then CarbitLink's hello.
     * [cancelled] aborts once the session stopped. Returns the car's endpoint once it has been
     * asked to connect back, or null.
     */
    fun findAndGreet(
        log: (String) -> Unit,
        mdnsLookup: (timeoutMs: Long) -> CarEndpoint?,
        networks: List<LocalNetwork> = localNetworks(),
        cancelled: () -> Boolean = { false },
    ): CarEndpoint? {
        if (networks.isEmpty()) {
            log("hotspot: no private IPv4 interface -- is the hotspot actually on?")
            return null
        }
        networks.forEach { log("hotspot: local ${it.iface} ${it.host}") }

        var target = if (cancelled()) null else mdnsLookup(MDNS_TIMEOUT_MS)
        target?.let { log("hotspot: mDNS found the car at ${it.host}:${it.port}") }

        if (target == null && !cancelled()) {
            for (network in networks) {
                target = sweep(network, log) ?: continue
                break
            }
        }
        if (target == null) {
            log("hotspot: the car did not turn up -- leave its phone-link page open and try again")
            return null
        }
        if (!cancelled()) greet(target, networks.firstOrNull()?.address, log, cancelled)
        return target
    }

    /**
     * Sends the "connect back to me" hello on the port the car advertised. That port is not always
     * [CarHello.PORT]: a logged drive answered on `10931`, and sending to the default there looked
     * exactly like a car refusing to connect.
     */
    fun greet(target: CarEndpoint, local: Inet4Address?, log: (String) -> Unit, cancelled: () -> Boolean = { false }): Boolean {
        if (cancelled()) return false
        val reply = CarHello.probe(target.host, local, CarHello.CARBITLINK_PACKAGE, port = target.port)
        val answered = reply == CarHello.ANSWER
        val what = when (reply) {
            null -> "no connection"
            CarHello.NO_REPLY -> "connected, no reply"
            else -> "reply=0x%08X".format(reply)
        }
        log("hotspot: hello to ${target.host}:${target.port} -> $what")
        return answered
    }

    /**
     * Blocks up to [timeoutMs] looking for CarbitLink's `_EasyConn._tcp` advertisement, which is
     * how its own Wi-Fi transport finds the other side. Returns the resolved endpoint -- address
     * *and* the port the car chose, which is not always [CarHello.PORT] -- or null. Never throws: NSD
     * is unreliable on some OEM ROMs, and this is only a shortcut.
     */
    fun mdnsLookup(context: Context, timeoutMs: Long, log: (String) -> Unit): CarEndpoint? {
        val nsd = context.getSystemService(NsdManager::class.java) ?: return null
        val found = CountDownLatch(1)
        val reported = AtomicBoolean(false)
        var target: CarEndpoint? = null

        fun finish(value: CarEndpoint?) = if (reported.compareAndSet(false, true)) {
            target = value
            found.countDown()
        } else Unit

        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) = log("mDNS: looking for $serviceType")
            override fun onDiscoveryStopped(serviceType: String) = Unit
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) =
                log("mDNS: start failed $errorCode").also { finish(null) }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            override fun onServiceLost(service: NsdServiceInfo) = Unit
            override fun onServiceFound(service: NsdServiceInfo) {
                @Suppress("DEPRECATION")
                nsd.resolveService(service, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(service: NsdServiceInfo, errorCode: Int) =
                        log("mDNS: resolve failed $errorCode")
                    override fun onServiceResolved(service: NsdServiceInfo) {
                        val address = service.host?.hostAddress ?: return
                        log("mDNS: '${service.serviceName}' at $address:${service.port}")
                        // The advertised port is the one the car actually listens on; 10930 is only
                        // the documented default and a real head unit answered on 10931.
                        finish(CarEndpoint(address, service.port))
                    }
                })
            }
        }

        if (runCatching { nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener) }.isFailure) {
            log("mDNS: discovery unavailable")
            return null
        }
        runCatching { found.await(timeoutMs, TimeUnit.MILLISECONDS) }
        runCatching { nsd.stopServiceDiscovery(listener) }
        if (target == null) log("mDNS: no $SERVICE_TYPE within ${timeoutMs}ms")
        return target
    }

    private const val SERVICE_TYPE = "_EasyConn._tcp."

    /** Interfaces a car can never appear on: Wi-Fi Direct, loopback and mobile data. */
    private val EXCLUDED_PREFIXES = listOf("p2p", "lo", "rmnet", "dummy", "tun", "ccmni", "clat")

    /** Names a vendor's SoftAP interface takes; used only to order the sweep, never to exclude. */
    private val ACCESS_POINT_NAMES = listOf("ap", "swlan", "softap", "wlan1")
}
