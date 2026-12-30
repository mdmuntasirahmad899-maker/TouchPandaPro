package com.touchpanda.pro.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Color
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.*
import android.widget.*
import kotlin.math.abs

class MacroButton(private val service: AccessibilityService, private val id: String = "m1") {
    private val wm = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val prefs = service.getSharedPreferences("macros", Context.MODE_PRIVATE)
    private val handler = Handler(Looper.getMainLooper())
    private var button: TextView? = null
    private var editor: View? = null
    private var running = false

    // উদাহরণ: স্থানাঙ্ক নিজের স্ক্রিন অনুযায়ী বদলান
    private var script: String
        get() = prefs.getString(id, "")!!
        set(v) = prefs.edit().putString(id, v).apply()

    private fun params(w: Int, h: Int, flags: Int) = WindowManager.LayoutParams(
        w, h, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        flags or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN, PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        if (android.os.Build.VERSION.SDK_INT >= 30) fitInsetsTypes = 0
    }

    fun show() {
        if (button != null) return
        val lp = params(130, 130, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE).apply {
            x = prefs.getInt("${id}x", 300)
            y = prefs.getInt("${id}y", 300)
        }
        val view = TextView(service).apply {
                        text = this@MacroButton.id.uppercase()
            gravity = Gravity.CENTER
            textSize = 18f
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0x99000000.toInt())
            }
        }
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0
        var moved = false
        val longPress = Runnable { if (!moved) { moved = true; edit() } }
        view.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; startX = lp.x; startY = lp.y
                    moved = false
                    handler.postDelayed(longPress, 600)
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX; val dy = e.rawY - downY
                    if (abs(dx) > 20 || abs(dy) > 20) {
                        moved = true
                        handler.removeCallbacks(longPress)
                        lp.x = startX + dx.toInt(); lp.y = startY + dy.toInt()
                        wm.updateViewLayout(view, lp)
                    }
                }
                MotionEvent.ACTION_UP -> {
                    handler.removeCallbacks(longPress)
                    if (moved) prefs.edit().putInt("${id}x", lp.x).putInt("${id}y", lp.y).apply()
                    else if (script.isBlank()) edit() else run()
                }
                MotionEvent.ACTION_CANCEL -> handler.removeCallbacks(longPress)
            }
            true
        }
        wm.addView(view, lp)
        button = view
    }

    fun hide() {
        handler.removeCallbacksAndMessages(null)
        running = false
        button?.let { wm.removeView(it) }; button = null
        closeEditor()
    }

    private fun edit() {
        if (editor != null) return
        val input = EditText(service).apply {
            setText(script)
            setTextColor(Color.WHITE)
            minLines = 5
        }
        val save = Button(service).apply {
            text = "OK"
            setOnClickListener { script = input.text.toString(); closeEditor() }
        }
        val box = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xEE111111.toInt())
            setPadding(24, 24, 24, 24)
            addView(input)
            addView(Button(service).apply {
                text = "+ স্ক্রিনে ট্যাপ করে পয়েন্ট নিন"
                setOnClickListener { script = input.text.toString(); closeEditor(); pick() }
            })
            addView(save)
        }
        wm.addView(box, params(700, WindowManager.LayoutParams.WRAP_CONTENT, 0))
        editor = box
    }

    /** পুরো স্ক্রিনের স্বচ্ছ লেয়ার: যেখানে ট্যাপ করবেন সেই স্থানাঙ্ক যোগ হবে। */
    private fun pick() {
        val layer = View(service).apply { setBackgroundColor(0x33FFFFFF) }
        layer.setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_UP) {
                val line = "click ${e.rawX.toInt()} ${e.rawY.toInt()}"
                script = if (script.isBlank()) line else "${script.trimEnd()}\nwait 60\n$line"
                closeEditor()
                edit()
            }
            true
        }
        wm.addView(layer, params(-1, -1, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE))
        editor = layer
    }

    private fun closeEditor() {
        editor?.let { wm.removeView(it) }; editor = null
    }

    fun run() {
        if (running) return
        running = true
        step(script.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }, 0)
    }

    // click x y | slide x1 y1 x2 y2 ms | wait ms
    private fun step(lines: List<String>, i: Int) {
        if (!running || i >= lines.size) { running = false; return }
        val p = lines[i].split(Regex("\\s+"))
        val n = p.drop(1).mapNotNull { it.toFloatOrNull()?.takeIf { v -> v >= 0 } }
        val next = { step(lines, i + 1) }
        when {
            p[0] == "click" && n.size >= 2 -> gesture(n[0], n[1], n[0], n[1], 30, next)
            p[0] == "slide" && n.size >= 4 ->
                gesture(n[0], n[1], n[2], n[3], n.getOrElse(4) { 400f }.toLong().coerceIn(1, 5000), next)
            p[0] == "wait" && n.isNotEmpty() -> handler.postDelayed({ next() }, n[0].toLong())
            else -> next()
        }
    }

    private fun gesture(x1: Float, y1: Float, x2: Float, y2: Float, ms: Long, done: () -> Unit) {
        val path = Path().apply { moveTo(x1, y1); if (x1 != x2 || y1 != y2) lineTo(x2, y2) }
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, ms))
            .build()
        val ok = service.dispatchGesture(g, object : AccessibilityService.GestureResultCallback() {
            override fun onCompleted(d: GestureDescription?) { handler.postDelayed({ done() }, 30) }
            override fun onCancelled(d: GestureDescription?) { running = false }
        }, handler)
        if (!ok) running = false
    }
}
