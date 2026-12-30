package com.touchpanda.pro.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import com.touchpanda.pro.data.Store
import com.touchpanda.pro.service.ControlCanvas

/** Shows the touches this app really receives, so mappings can be checked without a game. */
class TestActivity : Activity() {
    private lateinit var pad: TestPad

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        pad = TestPad(this)
        setContentView(pad)
    }

    override fun onResume() {
        super.onResume()
        pad.profile = Store(this).active()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.keyCode != KeyEvent.KEYCODE_BACK) {
            pad.lastKey = keyName(event.keyCode)
            pad.invalidate()
        }
        return super.dispatchKeyEvent(event)
    }

    private class TestPad(context: Context) : ControlCanvas(context) {
        var lastKey = "none"
        private var touches = 0
        private val points = HashMap<Int, Pair<Float, Float>>()
        private val brush = Paint(Paint.ANTI_ALIAS_FLAG)

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            val action = event.actionMasked
            if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) touches++
            points.clear()
            if (action != MotionEvent.ACTION_UP && action != MotionEvent.ACTION_CANCEL) {
                for (i in 0 until event.pointerCount) {
                    if (action == MotionEvent.ACTION_POINTER_UP && i == event.actionIndex) continue
                    points[event.getPointerId(i)] = event.getX(i) to event.getY(i)
                }
            }
            invalidate()
            return true
        }

        override fun onDraw(canvas: Canvas) {
            canvas.drawColor(Neon.BG)
            super.onDraw(canvas)
            brush.color = Neon.TEXT
            brush.textSize = 14 * density
            canvas.drawText("Fingers down: ${points.size}   Total touches: $touches", 24 * density, 56 * density, brush)
            canvas.drawText("Last unmapped key: $lastKey", 24 * density, 80 * density, brush)
            brush.color = alpha(Neon.GREEN, .8f)
            points.values.forEach { canvas.drawCircle(it.first, it.second, 28 * density, brush) }
        }
    }
}
