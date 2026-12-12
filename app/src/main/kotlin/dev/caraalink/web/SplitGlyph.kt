package dev.caraalink.web

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View

/**
 * A miniature of the split, drawn rather than described.
 *
 * Five words of text ("30/70", "balanced", ...) are slow to read at a glance and collide in
 * translation; two rectangles at the right proportions are understood instantly, which is what a
 * control on a car screen has to be.
 */
class SplitGlyph(context: Context) : View(context) {

    var aaShare: Float = 0.5f
        set(value) {
            if (value == field) return
            field = value
            invalidate()
        }

    var webFirst: Boolean = false
        set(value) {
            if (value == field) return
            field = value
            invalidate()
        }

    var highlight: Boolean = false
        set(value) {
            if (value == field) return
            field = value
            invalidate()
        }

    private val aaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#8FD3D0") }
    private val webPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#46564F") }
    private val activeWeb = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#B9D8D3") }

    override fun onDraw(canvas: Canvas) {
        val pad = dp(3)
        val gap = dp(3)
        val radius = dp(3).toFloat()
        val w = width - pad * 2
        val h = height - pad * 2
        if (w <= 0 || h <= 0) return
        val usable = (w - gap).coerceAtLeast(1)
        val aaW = (usable * aaShare).toInt().coerceIn(1, usable - 1)
        val webW = usable - aaW
        val top = pad.toFloat()
        val bottom = (pad + h).toFloat()
        val webLeft = if (webFirst) pad.toFloat() else (pad + aaW + gap).toFloat()
        val webRight = webLeft + webW
        val aaLeft = if (webFirst) webRight + gap else pad.toFloat()
        val aaRight = aaLeft + aaW
        canvas.drawRoundRect(webLeft, top, webRight, bottom, radius, radius, if (highlight) activeWeb else webPaint)
        canvas.drawRoundRect(aaLeft, top, aaRight, bottom, radius, radius, aaPaint)
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
