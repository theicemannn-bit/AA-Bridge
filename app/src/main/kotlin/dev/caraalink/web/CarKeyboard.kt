package dev.caraalink.web

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.LinearLayout
import android.widget.TextView

/**
 * A keyboard we draw ourselves, because an input method is never shown on the virtual display
 * the car is looking at -- tapping a text field on the car's screen would otherwise do nothing.
 *
 * Keys are delivered to the focused page element as real key events rather than by injecting
 * JavaScript into YouTube's markup, so this keeps working when the site's HTML changes.
 */
class CarKeyboard(
    context: Context,
    private val onKey: (code: Int, metaState: Int) -> Unit,
) : LinearLayout(context) {

    private var shift = false
    private val letters = mutableListOf<Pair<TextView, Char>>()

    init {
        orientation = VERTICAL
        setBackgroundColor(Color.parseColor("#F2101010"))
        val pad = dp(4)
        setPadding(pad, pad, pad, pad)
        addRow("1234567890")
        addRow("qwertyuiop")
        addRow("asdfghjkl")
        addRow("zxcvbnm")
        addActionRow()
    }

    private fun addRow(chars: String) {
        val row = LinearLayout(context).apply { orientation = HORIZONTAL }
        for (c in chars) {
            val key = keyView(c.toString())
            letters += key to c
            key.setOnClickListener { emit(c) }
            row.addView(key, keyParams(1f))
        }
        addView(row, rowParams())
    }

    private fun addActionRow() {
        val row = LinearLayout(context).apply { orientation = HORIZONTAL }
        val shiftKey = keyView("⇧").apply {
            setOnClickListener {
                shift = !shift
                isSelected = shift
                refreshLetters()
            }
        }
        row.addView(shiftKey, keyParams(1f))

        val space = keyView("space").apply { setOnClickListener { onKey(KeyEvent.KEYCODE_SPACE, 0) } }
        row.addView(space, keyParams(3f))

        for (c in "./-") {
            val key = keyView(c.toString())
            key.setOnClickListener { emit(c) }
            row.addView(key, keyParams(1f))
        }

        val back = keyView("⌫").apply { setOnClickListener { onKey(KeyEvent.KEYCODE_DEL, 0) } }
        row.addView(back, keyParams(1.4f))

        val enter = keyView("⏎").apply {
            setTextColor(Color.parseColor("#0B0B0B"))
            background = rounded(0xFF8FD3D0.toInt(), dp(6).toFloat())
            setOnClickListener { onKey(KeyEvent.KEYCODE_ENTER, 0) }
        }
        row.addView(enter, keyParams(1.4f))

        addView(row, rowParams())
    }

    private fun emit(c: Char) {
        val code = when {
            c in 'a'..'z' -> KeyEvent.KEYCODE_A + (c - 'a')
            c in '0'..'9' -> KeyEvent.KEYCODE_0 + (c - '0')
            c == '.' -> KeyEvent.KEYCODE_PERIOD
            c == '/' -> KeyEvent.KEYCODE_SLASH
            c == '-' -> KeyEvent.KEYCODE_MINUS
            else -> return
        }
        onKey(code, if (shift && c in 'a'..'z') KeyEvent.META_SHIFT_ON else 0)
    }

    private fun refreshLetters() {
        for ((view, c) in letters) view.text = if (shift) c.uppercase() else c.toString()
    }

    private fun keyView(label: String): TextView = TextView(context).apply {
        text = label
        textSize = 18f
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        isClickable = true
        isFocusable = false
        // Pressed and selected states, so a tap visibly lands. Without it the keys feel dead.
        background = keyBackground()
    }

    private fun keyBackground(): StateListDrawable = StateListDrawable().apply {
        addState(
            intArrayOf(android.R.attr.state_pressed),
            rounded(0xFF3F5B57.toInt(), dp(7).toFloat()),
        )
        addState(
            intArrayOf(android.R.attr.state_selected),
            rounded(0xFF2F6B63.toInt(), dp(7).toFloat()),
        )
        addState(intArrayOf(), rounded(Color.parseColor("#2A2A2A"), dp(7).toFloat()))
    }

    private fun rounded(color: Int, radiusPx: Float) = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        setColor(color)
        cornerRadius = radiusPx
    }

    private fun keyParams(weight: Float) =
        LayoutParams(0, MATCH_PARENT, weight).apply { setMargins(dp(1), dp(1), dp(1), dp(1)) }

    private fun rowParams() = LayoutParams(MATCH_PARENT, 0, 1f)

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
