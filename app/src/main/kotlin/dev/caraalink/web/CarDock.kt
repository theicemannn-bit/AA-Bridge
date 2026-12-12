package dev.caraalink.web

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.TextView
import kotlin.math.abs

/**
 * The one always-available control on the car screen: a 64dp button the driver can drag anywhere.
 *
 * 64dp is Google's `UX-1` minimum touch target for car apps, and 24dp clear of the screen edges is
 * `UX-2`. The old strip used 38dp targets two pixels apart, which is why taps did not register.
 *
 * A drag moves it; a tap without movement opens the sheet. Releasing snaps it to the nearer edge so
 * it never ends up stranded in the middle of the picture.
 *
 * "Hide" shrinks it to a small tab, it does not remove it. The previous version set it GONE and
 * remembered that across sessions, which left no way back at all -- a dead end created by the app.
 */
@SuppressLint("ClickableViewAccessibility")
class CarDock(context: Context) : FrameLayout(context) {

    var onOpen: () -> Unit = {}
    /** Settled position as fractions of the parent, so it can be remembered. */
    var onMoved: (Float, Float) -> Unit = { _, _ -> }
    var onMinimized: (Boolean) -> Unit = {}

    private val fullSize = dp(64)
    private val miniSize = dp(38)
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var minimized = false
    private var startRawX = 0f
    private var startRawY = 0f
    private var startX = 0f
    private var startY = 0f
    private var dragging = false

    init {
        layoutParams = LayoutParams(fullSize, fullSize)
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#E60E1413"))
            setStroke(dp(2), Color.parseColor("#8FD3D0"))
        }
        elevation = dp(14).toFloat()
        addView(
            TextView(context).apply {
                text = "▦"
                textSize = 24f
                setTextColor(Color.parseColor("#E8F3F0"))
                gravity = Gravity.CENTER
            },
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT),
        )
        setOnTouchListener { v, ev -> handle(v, ev) }
    }

    fun isMinimized(): Boolean = minimized

    fun setMinimized(min: Boolean) {
        if (minimized == min) return
        minimized = min
        val size = currentSize()
        (layoutParams as LayoutParams).apply {
            width = size
            height = size
        }
        alpha = if (min) 0.55f else 1f
        requestLayout()
    }

    /** Places it from a remembered fraction; safe to call before the parent has been measured. */
    fun placeWithin(parentWidth: Int, parentHeight: Int, xFraction: Float, yFraction: Float) {
        val size = currentSize()
        if (parentWidth <= size || parentHeight <= size) return
        x = (xFraction * (parentWidth - size)).coerceIn(0f, (parentWidth - size).toFloat())
        y = (yFraction * (parentHeight - size)).coerceIn(0f, (parentHeight - size).toFloat())
    }

    private fun handle(v: View, ev: MotionEvent): Boolean {
        val size = currentSize()
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startRawX = ev.rawX
                startRawY = ev.rawY
                startX = v.x
                startY = v.y
                dragging = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = ev.rawX - startRawX
                val dy = ev.rawY - startRawY
                if (!dragging && (abs(dx) > slop || abs(dy) > slop)) dragging = true
                if (dragging) {
                    val parent = v.parent as? View ?: return true
                    v.x = (startX + dx).coerceIn(0f, (parent.width - size).toFloat())
                    v.y = (startY + dy).coerceIn(0f, (parent.height - size).toFloat())
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (dragging) {
                    snapToEdge(v)
                } else {
                    // A tap on the minimised tab brings the dock back first, then opens the sheet:
                    // the app never leaves the user with nothing to press.
                    if (minimized) {
                        setMinimized(false)
                        onMinimized(false)
                    }
                    onOpen()
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> return true
        }
        return false
    }

    private fun snapToEdge(v: View) {
        val parent = v.parent as? View ?: return
        val size = currentSize()
        val margin = dp(24).toFloat()
        val maxX = (parent.width - size).coerceAtLeast(0)
        val maxY = (parent.height - size).coerceAtLeast(0)
        v.x = if (v.x + size / 2f < parent.width / 2f) margin else (maxX - margin).coerceAtLeast(0f)
        v.y = v.y.coerceIn(minOf(margin, maxY.toFloat()), (maxY - margin).coerceAtLeast(0f))
        onMoved(
            if (parent.width > size) v.x / (parent.width - size) else 0f,
            if (parent.height > size) v.y / (parent.height - size) else 0f,
        )
    }

    private fun currentSize(): Int = if (minimized) miniSize else fullSize

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
