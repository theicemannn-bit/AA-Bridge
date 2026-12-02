package dev.caraalink.aa

import android.content.Context
import android.content.Intent
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import dev.caraalink.diagnostics.DiagnosticLogger

/**
 * Steering-wheel / Bluetooth media buttons -> Android Auto.
 *
 * Many CarbitLink head units send their steering-wheel media keys over Bluetooth
 * (AVRCP) to the phone, not over the CarbitLink link. While a bridge session runs,
 * the phone's media audio is played by this app (AaAudioPlayer), so Android routes
 * media buttons here -- and with no MediaSession of our own they were simply lost,
 * so Next/Previous on the wheel did nothing.
 *
 * This holds an active MediaSession for the length of the AA session and forwards
 * each button to Android Auto as an input KeyEvent, so AA hands it to whichever
 * media app is playing (Spotify, YouTube Music, ...).
 */
class AaMediaButtons(
    private val context: Context,
    private val logger: DiagnosticLogger,
    private val sendKey: (Int) -> Unit,
) {

    companion object {
        /** Android keycodes advertised to AA (InputSourceService.keycodes_supported). */
        val SUPPORTED_KEYCODES = intArrayOf(
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            KeyEvent.KEYCODE_MEDIA_NEXT,
            KeyEvent.KEYCODE_MEDIA_PREVIOUS,
            KeyEvent.KEYCODE_MEDIA_PLAY,
            KeyEvent.KEYCODE_MEDIA_PAUSE,
        )
    }

    private val main = Handler(Looper.getMainLooper())
    @Volatile private var session: MediaSession? = null

    fun start() {
        main.post {
            if (session != null) return@post
            runCatching {
                val s = MediaSession(context, "AaBridgeMediaButtons")
                s.setCallback(callback, main)
                s.setMetadata(
                    MediaMetadata.Builder()
                        .putString(MediaMetadata.METADATA_KEY_TITLE, "Android Auto")
                        .build(),
                )
                s.setPlaybackState(
                    PlaybackState.Builder()
                        .setActions(
                            PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
                                PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_SKIP_TO_NEXT or
                                PlaybackState.ACTION_SKIP_TO_PREVIOUS,
                        )
                        .setState(PlaybackState.STATE_PLAYING, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f)
                        .build(),
                )
                s.isActive = true
                session = s
                logger.log("media buttons: session active")
            }.onFailure { logger.log("media buttons: could not start session: $it") }
        }
    }

    fun release() {
        main.post {
            val s = session ?: return@post
            session = null
            runCatching {
                s.isActive = false
                s.release()
            }
            logger.log("media buttons: session released")
        }
    }

    private fun forward(keycode: Int, source: String) {
        logger.log("media button $source -> AA key $keycode")
        sendKey(keycode)
    }

    private val callback = object : MediaSession.Callback() {
        override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
            val event: KeyEvent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                mediaButtonIntent.getParcelableExtra(Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
            } else {
                @Suppress("DEPRECATION")
                mediaButtonIntent.getParcelableExtra(Intent.EXTRA_KEY_EVENT)
            }
            if (event == null) return false
            val keycode = when (event.keyCode) {
                KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> KeyEvent.KEYCODE_MEDIA_NEXT
                KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_MEDIA_REWIND -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                KeyEvent.KEYCODE_MEDIA_PLAY -> KeyEvent.KEYCODE_MEDIA_PLAY
                KeyEvent.KEYCODE_MEDIA_PAUSE -> KeyEvent.KEYCODE_MEDIA_PAUSE
                else -> return false
            }
            // Forward once per press: on the first DOWN, ignore auto-repeat and UP.
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                forward(keycode, "key ${event.keyCode}")
            }
            return true
        }

        // Some Bluetooth stacks deliver AVRCP as transport-control calls instead of key events.
        override fun onSkipToNext() = forward(KeyEvent.KEYCODE_MEDIA_NEXT, "skipToNext")
        override fun onSkipToPrevious() = forward(KeyEvent.KEYCODE_MEDIA_PREVIOUS, "skipToPrevious")
        override fun onPlay() = forward(KeyEvent.KEYCODE_MEDIA_PLAY, "play")
        override fun onPause() = forward(KeyEvent.KEYCODE_MEDIA_PAUSE, "pause")
    }
}
