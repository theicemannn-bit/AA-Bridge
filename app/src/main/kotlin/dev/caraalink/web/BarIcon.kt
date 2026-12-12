package dev.caraalink.web

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable

/**
 * The web bar's icons, drawn as strokes instead of typed characters.
 *
 * `←` and `→` were typed glyphs, and on the owner's head unit they came out as boxes and stray
 * symbols: an arrow renders only if the device's font stack happens to cover U+2190/U+2192, and a
 * vendor font layered over Roboto can drop them entirely. A path draws the same shape on every
 * device, at every density, regardless of what fonts are installed.
 */
class BarIcon(private val kind: Kind) : Drawable() {

    enum class Kind { BACK, FORWARD, RELOAD, HOME, EXPAND, CLOSE, CHEVRON_DOWN, CHEVRON_UP }

    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = Color.WHITE
    }

    private val solid = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.WHITE
    }

    private val path = Path()
    private val arc = RectF()

    override fun draw(canvas: Canvas) {
        val b = bounds
        val size = minOf(b.width(), b.height()).toFloat()
        if (size <= 0f) return
        val cx = b.exactCenterX()
        val cy = b.exactCenterY()
        // Half the icon's extent, leaving room for the stroke inside the button's bounds.
        val r = size * 0.28f
        line.strokeWidth = (size * 0.085f).coerceAtLeast(1.5f)
        path.reset()
        when (kind) {
            Kind.BACK, Kind.FORWARD -> {
                // s is the direction the arrow points.
                val s = if (kind == Kind.BACK) -1f else 1f
                path.moveTo(cx - s * r * 0.9f, cy)
                path.lineTo(cx + s * r * 0.9f, cy)
                path.moveTo(cx + s * r * 0.05f, cy - r * 0.75f)
                path.lineTo(cx + s * r * 0.9f, cy)
                path.lineTo(cx + s * r * 0.05f, cy + r * 0.75f)
            }

            Kind.RELOAD -> {
                // An open ring with an arrowhead at the gap, pointing clockwise.
                arc.set(cx - r, cy - r, cx + r, cy + r)
                path.addArc(arc, -55f, 300f)
                val tipX = cx + r * kotlin.math.cos(Math.toRadians(-55.0)).toFloat()
                val tipY = cy + r * kotlin.math.sin(Math.toRadians(-55.0)).toFloat()
                canvas.drawPath(path, line)
                path.reset()
                path.moveTo(tipX - r * 0.12f, tipY - r * 0.46f)
                path.lineTo(tipX - r * 0.12f, tipY + r * 0.46f)
                path.lineTo(tipX + r * 0.52f, tipY)
                path.close()
                canvas.drawPath(path, solid)
                return
            }

            Kind.HOME -> {
                path.moveTo(cx, cy - r * 0.95f)
                path.lineTo(cx + r * 0.95f, cy - r * 0.1f)
                path.lineTo(cx + r * 0.58f, cy - r * 0.1f)
                path.lineTo(cx + r * 0.58f, cy + r * 0.85f)
                path.lineTo(cx - r * 0.58f, cy + r * 0.85f)
                path.lineTo(cx - r * 0.58f, cy - r * 0.1f)
                path.lineTo(cx - r * 0.95f, cy - r * 0.1f)
            }

            Kind.EXPAND -> {
                val a = r * 0.95f
                val arm = r * 0.45f
                path.moveTo(cx - a, cy - a + arm)
                path.lineTo(cx - a, cy - a)
                path.lineTo(cx - a + arm, cy - a)
                path.moveTo(cx + a - arm, cy - a)
                path.lineTo(cx + a, cy - a)
                path.lineTo(cx + a, cy - a + arm)
                path.moveTo(cx - a, cy + a - arm)
                path.lineTo(cx - a, cy + a)
                path.lineTo(cx - a + arm, cy + a)
                path.moveTo(cx + a - arm, cy + a)
                path.lineTo(cx + a, cy + a)
                path.lineTo(cx + a, cy + a - arm)
            }

            Kind.CLOSE -> {
                path.moveTo(cx - r * 0.72f, cy - r * 0.72f)
                path.lineTo(cx + r * 0.72f, cy + r * 0.72f)
                path.moveTo(cx + r * 0.72f, cy - r * 0.72f)
                path.lineTo(cx - r * 0.72f, cy + r * 0.72f)
            }

            Kind.CHEVRON_DOWN, Kind.CHEVRON_UP -> {
                val dy = if (kind == Kind.CHEVRON_DOWN) r * 0.4f else -r * 0.4f
                path.moveTo(cx - r * 0.7f, cy - dy)
                path.lineTo(cx, cy + dy)
                path.lineTo(cx + r * 0.7f, cy - dy)
            }
        }
        canvas.drawPath(path, line)
    }

    override fun setAlpha(alpha: Int) {
        line.alpha = alpha
        solid.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(filter: ColorFilter?) {
        line.colorFilter = filter
        solid.colorFilter = filter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Drawable, still required by the platform")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
