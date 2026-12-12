package dev.caraalink.web

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

/**
 * Everything the split can do, in one place: which app, how the screen is divided, which side, and
 * whether the dock stays.
 *
 * This replaces a row of small unlabelled buttons. Targets are 64dp, the app choices are full
 * tiles rather than a list, and the ratios are drawn as miniatures instead of numbers, because a
 * control on a car screen has to be readable at a glance.
 */
class AppSheet(context: Context) : FrameLayout(context) {

    var onPick: (WebTarget) -> Unit = {}
    var onPreset: (Float) -> Unit = {}
    var onSwap: () -> Unit = {}
    var onKeyboard: () -> Unit = {}
    var onHideDock: () -> Unit = {}
    var onShowBar: () -> Unit = {}
    var onDismiss: () -> Unit = {}

    /** 1 = Android Auto only, 0 = web only. */
    private val presets = listOf(1f, 0.7f, 0.5f, 0.3f, 0f)
    private val glyphs = mutableListOf<Pair<SplitGlyph, Float>>()

    init {
        visibility = GONE
        setBackgroundColor(Color.parseColor("#B8000000"))
        isClickable = true
        setOnClickListener { onDismiss() }
    }

    fun open(aaShare: Float, webFirst: Boolean) {
        if (childCount == 0) addView(buildCard(), LayoutParams(dp(560), WRAP_CONTENT, Gravity.CENTER))
        for ((glyph, share) in glyphs) {
            glyph.webFirst = webFirst
            glyph.highlight = abs(share - aaShare) < 0.02f
        }
        visibility = VISIBLE
        bringToFront()
    }

    fun close() {
        visibility = GONE
    }

    val isOpen: Boolean get() = visibility == VISIBLE

    private fun buildCard(): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(24), dp(18), dp(24), dp(22))
        background = rounded(CARD)
        isClickable = true
        val title = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        title.addView(
            TextView(context).apply {
                text = "Tampilan"
                textSize = 24f
                setTextColor(TEXT)
                typeface = Typeface.DEFAULT_BOLD
            },
            LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f),
        )
        title.addView(
            TextView(context).apply {
                text = "✕"
                textSize = 24f
                setTextColor(MUTED)
                gravity = Gravity.CENTER
                background = rounded(CARD2)
                isClickable = true
                setOnClickListener { onDismiss() }
            },
            LinearLayout.LayoutParams(dp(64), dp(64)),
        )
        addView(title)

        addView(section("APLIKASI"))
        val tiles = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        tiles.addView(tile(WebTarget.YOUTUBE), LinearLayout.LayoutParams(0, dp(96), 1f).apply { setMargins(0, 0, dp(12), 0) })
        tiles.addView(tile(WebTarget.TV), LinearLayout.LayoutParams(0, dp(96), 1f))
        addView(tiles)

        addView(section("TATA LETAK"))
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        for ((index, share) in presets.withIndex()) {
            val glyph = SplitGlyph(context).apply { aaShare = share }
            glyphs += glyph to share
            val holder = FrameLayout(context).apply {
                background = rounded(CARD2)
                setPadding(dp(10), dp(10), dp(10), dp(10))
                addView(glyph, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
                setOnClickListener { onPreset(share) }
            }
            row.addView(
                holder,
                LinearLayout.LayoutParams(0, dp(64), 1f).apply {
                    if (index < presets.lastIndex) setMargins(0, 0, dp(10), 0)
                },
            )
        }
        addView(row)

        val actions = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(14), 0, 0)
        }
        actions.addView(
            actionButton("⇄  Tukar sisi") { onSwap() },
            LinearLayout.LayoutParams(0, dp(64), 1f).apply { setMargins(0, 0, dp(10), 0) },
        )
        actions.addView(
            actionButton("⌨  Keyboard") { onKeyboard() },
            LinearLayout.LayoutParams(0, dp(64), 1f).apply { setMargins(0, 0, dp(10), 0) },
        )
        actions.addView(
            actionButton("◉  Dock") { onHideDock() },
            LinearLayout.LayoutParams(0, dp(64), 1f),
        )
        addView(actions)

        addView(
            TextView(context).apply {
                text = "Tampilkan bar web"
                textSize = 17f
                setTextColor(MUTED)
                gravity = Gravity.CENTER_VERTICAL
                isClickable = true
                setPadding(dp(12), 0, 0, 0)
                setOnClickListener { onShowBar() }
            },
            LinearLayout.LayoutParams(MATCH_PARENT, dp(48)).apply { topMargin = dp(6) },
        )
    }

    private fun section(text: String) = TextView(context).apply {
        this.text = text
        textSize = 15f
        setTextColor(MUTED)
        letterSpacing = 0.1f
        setPadding(dp(4), dp(18), 0, dp(8))
    }

    private fun tile(target: WebTarget): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(18), 0, dp(18), 0)
        background = rounded(CARD2)
        isClickable = true
        addView(
            ImageView(context).apply { setImageResource(target.iconRes) },
            LinearLayout.LayoutParams(dp(40), dp(40)).apply { setMargins(0, 0, dp(14), 0) },
        )
        addView(
            TextView(context).apply {
                text = target.title
                textSize = 24f
                setTextColor(TEXT)
            },
        )
        setOnClickListener { onPick(target) }
    }

    private fun actionButton(label: String, onClick: () -> Unit) = TextView(context).apply {
        text = label
        textSize = 17f
        setTextColor(TEXT)
        gravity = Gravity.CENTER
        isClickable = true
        background = rounded(CARD2)
        setOnClickListener { onClick() }
    }

    private fun rounded(color: Int) = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        setColor(color)
        cornerRadius = dp(14).toFloat()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private companion object {
        val TEXT = Color.parseColor("#E8F3F0")
        val MUTED = Color.parseColor("#8FA39D")
        val CARD = Color.parseColor("#121917")
        val CARD2 = Color.parseColor("#1F2A27")
    }
}
