package com.touchpanda.pro.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import com.touchpanda.pro.core.MouseKeys

object Neon {
    val BG = Color.parseColor("#0B0814")
    val CARD = Color.parseColor("#171127")
    val GREEN = Color.parseColor("#39FF88")
    val PURPLE = Color.parseColor("#B45CFF")
    val TEXT = Color.parseColor("#F2EEFF")
    val MUTED = Color.parseColor("#9C93B8")
    val DANGER = Color.parseColor("#FF5C7A")
}

fun Context.dp(v: Int) = (v * resources.displayMetrics.density).toInt()

fun alpha(color: Int, a: Float) =
    Color.argb((a.coerceIn(0f, 1f) * 255).toInt(), Color.red(color), Color.green(color), Color.blue(color))

fun Context.box(fill: Int, stroke: Int, radius: Int = 16) = GradientDrawable().apply {
    setColor(fill)
    cornerRadius = dp(radius).toFloat()
    setStroke(dp(1), stroke)
}

fun Context.text(value: String, size: Float = 14f, color: Int = Neon.TEXT, bold: Boolean = false) =
    TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
        setPadding(0, dp(3), 0, dp(3))
    }

fun Context.button(label: String, color: Int = Neon.GREEN, onClick: () -> Unit) =
    text(label, 14f, color, true).apply {
        gravity = Gravity.CENTER
        background = box(alpha(color, .12f), color, 12)
        setPadding(dp(14), dp(10), dp(14), dp(10))
        isClickable = true
        isFocusable = true
        setOnClickListener { onClick() }
        setOnTouchListener { v, e ->
            val scale = if (e.action == MotionEvent.ACTION_DOWN) .95f else 1f
            if (e.action != MotionEvent.ACTION_MOVE) v.animate().scaleX(scale).scaleY(scale).setDuration(90).start()
            false
        }
    }

fun Context.column(vararg children: View) = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    children.forEach { addView(it, spaced()) }
}

fun Context.row(vararg children: View) = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    children.forEach {
        addView(it, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            setMargins(dp(3), dp(3), dp(3), dp(3))
        })
    }
}

fun Context.spaced() = LinearLayout.LayoutParams(
    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
).apply { setMargins(0, dp(4), 0, dp(4)) }

fun Context.card(vararg children: View) = column(*children).apply {
    background = box(Neon.CARD, alpha(Neon.PURPLE, .6f))
    setPadding(dp(14), dp(12), dp(14), dp(12))
}

fun Context.toggle(label: String, checked: Boolean, onChange: (Boolean) -> Unit) = Switch(this).apply {
    text = label
    setTextColor(Neon.TEXT)
    isChecked = checked
    setOnCheckedChangeListener { _, v -> onChange(v) }
}

/** A labelled slider over the integer range [min]..[max]. */
fun Context.slider(label: String, min: Int, max: Int, value: Int, unit: String, onChange: (Int) -> Unit): LinearLayout {
    val title = text("$label: $value$unit", 13f, Neon.MUTED)
    val bar = SeekBar(this).apply {
        this.min = min
        this.max = max
        progress = value
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                title.text = "$label: $p$unit"
                if (fromUser) onChange(p)
            }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
    }
    return column(title, bar)
}

fun keyName(code: Int): String = when (code) {
    MouseKeys.LEFT -> "Mouse L"
    MouseKeys.RIGHT -> "Mouse R"
    MouseKeys.MIDDLE -> "Mouse M"
    else -> KeyEvent.keyCodeToString(code).removePrefix("KEYCODE_").replace('_', ' ')
}

fun keyNames(codes: List<Int>) = if (codes.isEmpty()) "—" else codes.joinToString(", ") { keyName(it) }
