package dev.caraalink.carapp

import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.MediaDescription
import android.media.MediaMetadata
import android.media.browse.MediaBrowser
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.service.media.MediaBrowserService
import dev.caraalink.web.WebLauncherBus
import dev.caraalink.web.WebTarget

/**
 * A media browser with nothing to play.
 *
 * Android Auto builds its media list from `MediaBrowserService` components and shows each
 * service's own `android:label`, not the app's -- so one APK can offer several tiles. The
 * single item here is not a track: choosing it asks the live head-unit session to open its
 * split pane with [target].
 *
 * The MediaSession exists only so the transport callbacks fire. Android Auto controls a media
 * app through the session, and without one the tile is listed but does nothing when tapped.
 */
abstract class WebMediaService : MediaBrowserService() {

    protected abstract val target: WebTarget

    private lateinit var session: MediaSession
    private val main = Handler(Looper.getMainLooper())
    private val logger = dev.caraalink.diagnostics.DiagnosticLogger(this, "media-service")

    /** Whoever last asked for this browser's root; only that client may drive the split. */
    @Volatile
    private var clientPackage: String? = null

    /**
     * The tile's own mark, drawn once.
     *
     * Nullable on purpose: an icon is decoration, and no decoration is worth taking the service
     * down. If drawing it fails for any reason the tile still lists and still opens the split.
     */
    private val icon: Bitmap? by lazy {
        runCatching {
            val drawable = resources.getDrawable(target.iconRes, theme)
            val w = drawable.intrinsicWidth.coerceAtLeast(96)
            val h = drawable.intrinsicHeight.coerceAtLeast(96)
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { bmp ->
                drawable.setBounds(0, 0, w, h)
                drawable.draw(Canvas(bmp))
            }
        }.getOrElse {
            logger.log("icon failed for ${target.title}: $it")
            null
        }
    }

    override fun onCreate() {
        super.onCreate()
        logger.log("onCreate ${target.title}")
        session = MediaSession(this, "aabridge-${target.name.lowercase()}").apply {
            setFlags(
                MediaSession.FLAG_HANDLES_MEDIA_BUTTONS or
                    MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS,
            )
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = openSplit(auto = false)
                override fun onPlayFromMediaId(mediaId: String?, extras: Bundle?) = openSplit(auto = false)
                // Transport pause/stop are about audio, not about the car's screen. Android Auto
                // sends them while reconnecting, and closing the pane here made the TV panel
                // disappear and reappear around every reconnect.
            })
            isActive = true
        }
        sessionToken = session.sessionToken
        runCatching { publish(PlaybackState.STATE_NONE) }
            .onFailure { logger.log("initial publish failed: $it") }
    }

    override fun onGetRoot(
        clientPackageName: String,
        clientUid: Int,
        rootHints: Bundle?,
    ): BrowserRoot {
        clientPackage = clientPackageName
        logger.log("onGetRoot ${target.title} <- $clientPackageName uid=$clientUid")
        return BrowserRoot(ROOT_ID, null)
    }

    override fun onLoadChildren(
        parentId: String,
        result: Result<MutableList<MediaBrowser.MediaItem>>,
    ) {
        logger.log("onLoadChildren ${target.title} parent=$parentId")
        if (parentId != ROOT_ID) {
            result.sendResult(mutableListOf())
            return
        }
        // Android Auto asks for the root's children when the driver opens the app. Opening the
        // split here means it is already on screen, instead of showing a one-item list that
        // needs a second tap to do anything.
        openSplit(auto = true)
        val builder = MediaDescription.Builder()
            .setMediaId(ITEM_ID)
            .setTitle("${target.title} (split)")
            .setSubtitle("Buka di panel kanan head unit")
        icon?.let { builder.setIconBitmap(it) }
        result.sendResult(
            mutableListOf(
                MediaBrowser.MediaItem(builder.build(), MediaBrowser.MediaItem.FLAG_PLAYABLE),
            ),
        )
    }

    private fun openSplit(auto: Boolean) {
        // Only Android Auto may put something on the car's screen. Any other app on the phone can
        // bind this service, and without this check it could open the split at will.
        val client = clientPackage
        if (client != null && !client.contains("projection.gearhead")) {
            logger.log("split ignored: $client is not Android Auto")
            return
        }
        // onLoadChildren arrives on a binder thread; MediaSession wants the main one.
        main.post {
            if (auto) WebLauncherBus.requestAuto(target) else WebLauncherBus.request(target)
            publish(PlaybackState.STATE_PLAYING)
        }
    }

    private fun publish(state: Int) {
        val metadata = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, target.title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, "AA Bridge")
        icon?.let { metadata.putBitmap(MediaMetadata.METADATA_KEY_ART, it) }
        session.setMetadata(metadata.build())
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
                        PlaybackState.ACTION_STOP or PlaybackState.ACTION_PLAY_FROM_MEDIA_ID,
                )
                .setState(state, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f)
                .build(),
        )
    }

    override fun onDestroy() {
        runCatching { session.release() }
        super.onDestroy()
    }

    companion object {
        private const val ROOT_ID = "aabridge_web_root"
        private const val ITEM_ID = "aabridge_web_open"
    }
}

/** Android Auto tile "YouTube": a split with m.youtube.com on the right. */
class YoutubeMediaService : WebMediaService() {
    override val target: WebTarget = WebTarget.YOUTUBE
}

/** Android Auto tile "TV Live ID": a split with the local channel list on the right. */
class TvMediaService : WebMediaService() {
    override val target: WebTarget = WebTarget.TV
}
