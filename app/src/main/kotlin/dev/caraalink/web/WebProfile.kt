package dev.caraalink.web

import android.annotation.SuppressLint
import android.graphics.Color
import android.webkit.WebSettings
import android.webkit.WebView

/**
 * One place that configures every WebView in the app, so the page on the car's screen and the
 * page on the phone share the same cookie jar (a WebView's session is per app data directory,
 * not per instance -- which is what makes "log in on the phone" also log in the car pane).
 *
 * Deliberately small: no JavaScript bridge, no file access, no mixed content, no autoplay.
 * Nothing on a remote page can reach the app through this profile.
 */
object WebProfile {

    /**
     * Chrome's own user agent with the WebView marker removed.
     *
     * Google's sign-in refuses a bare WebView agent ("this browser or app may not be secure"),
     * and this is the cheapest thing that gets past it. It is not a guarantee: if sign-in is
     * still blocked, the account has to be paired through youtube.com/tv instead.
     */
    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/122.0.0.0 Mobile Safari/537.36"

    @SuppressLint("SetJavaScriptEnabled")
    fun apply(web: WebView) {
        val s = web.settings
        // Both destinations are JavaScript apps; without this YouTube is a blank page.
        s.javaScriptEnabled = true
        // The signed-in Google session is stored here; losing it means logging in every trip.
        s.domStorageEnabled = true
        s.userAgentString = USER_AGENT
        // Never begin decoding on our own: on a phone already decoding AA, an auto-playing
        // video is the difference between "works" and "the car stutters".
        s.mediaPlaybackRequiresUserGesture = true
        // A remote page must not be able to read files out of the app's sandbox.
        s.allowFileAccess = false
        s.allowContentAccess = false
        s.setGeolocationEnabled(false)
        s.databaseEnabled = false
        s.javaScriptCanOpenWindowsAutomatically = false
        s.setSupportMultipleWindows(false)
        s.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        // The car has no pinch gesture and the pane is sized to its own pixels; zoom UI here
        // only ever means the page is rendered at a scale the encoder has to resample.
        s.builtInZoomControls = false
        s.displayZoomControls = false
        s.useWideViewPort = false
        s.loadWithOverviewMode = false
        s.cacheMode = WebSettings.LOAD_DEFAULT

        web.isVerticalScrollBarEnabled = false
        web.isHorizontalScrollBarEnabled = false
        web.setBackgroundColor(Color.BLACK)
        WebView.setWebContentsDebuggingEnabled(false)
        // No downloads: a stray link must not start an invisible file transfer.
        web.setDownloadListener { _, _, _, _, _ -> }
    }
}
