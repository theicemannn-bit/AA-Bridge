package dev.caraalink.web

import android.content.Context
import android.net.Uri
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream

/**
 * Serves the TV channel list out of the APK instead of the network.
 *
 * The pane loads `https://tv-digital-id.local/`; nothing resolves that host, so every request
 * for it is answered here. Keeping the index local means the list opens instantly, works with
 * no signal, and cannot be swapped out from under the user by a DNS answer.
 */
object TvIndex {

    private const val HOST = "tv-digital-id.local"

    @Volatile
    private var cached: String? = null

    fun serve(context: Context, url: Uri): WebResourceResponse? {
        if (url.host != HOST) return null
        val html = cached ?: read(context)
        if (html == null) {
            return text("Daftar channel TV tidak ditemukan di dalam APK.")
        }
        return WebResourceResponse(
            "text/html",
            "utf-8",
            ByteArrayInputStream(html.toByteArray(Charsets.UTF_8)),
        )
    }

    private fun read(context: Context): String? {
        val html = runCatching {
            context.assets.open("web/tv.html").bufferedReader().use { it.readText() }
        }.getOrNull() ?: return null
        cached = html
        return html
    }

    private fun text(body: String) = WebResourceResponse(
        "text/plain",
        "utf-8",
        ByteArrayInputStream(body.toByteArray(Charsets.UTF_8)),
    )
}
