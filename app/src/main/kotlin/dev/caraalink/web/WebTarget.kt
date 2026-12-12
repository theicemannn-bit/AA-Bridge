package dev.caraalink.web

/**
 * The one web page a car-side split may show.
 *
 * Kept as an enum rather than a free URL string so the pane can never be pointed somewhere a
 * caller invented at runtime, and so every entry has a name and a mark to put on the Android Auto
 * tile and in the bar.
 */
enum class WebTarget(val url: String, val title: String, val iconRes: Int) {
    YOUTUBE("https://m.youtube.com", "YouTube", dev.caraalink.R.drawable.ic_web_youtube),
    TV("https://tv-digital-id.local/", "TV Live ID", dev.caraalink.R.drawable.ic_web_tv),
}
