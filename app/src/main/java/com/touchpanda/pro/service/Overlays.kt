package com.touchpanda.pro.service

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import com.touchpanda.pro.core.Control
import com.touchpanda.pro.core.ControlType
import com.touchpanda.pro.core.Profile
import com.touchpanda.pro.ui.Neon
import com.touchpanda.pro.ui.alpha
import kotlin.math.hypot

/** Draws the controls of a profile at their screen positions. */
open class ControlCanvas(context: Context) : View(context) {
    var profile: Profile? = null
        set(v) { field = v; invalidate() }
    var highlighted: Control? = null
        set(v) { field = v; invalidate() }
    var isLit: (String) -> Boolean = { false }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val origin = IntArray(2)
    protected val density = resources.displayMetrics.density

    override fun onDraw(canvas: Canvas) {
        val p = profile ?: return
        getLocationOnScreen(origin)
        val screen = screenSize(context)
        for (c in p.controls) {
            val x = c.x(screen.x, screen.y) - origin[0]
            val y = c.y(screen.x, screen.y) - origin[1]
            val r = c.size * density / 2f
            val color = if (c.type.isDirectional || c.type == ControlType.AIM) Neon.PURPLE else Neon.GREEN
            val lit = isLit(c.id) || c === highlighted
            paint.style = Paint.Style.FILL
            paint.color = alpha(color, c.opacity * if (lit) .6f else .18f)
            canvas.drawCircle(x, y, r, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = density * if (c === highlighted) 4 else 2
            paint.color = alpha(color, c.opacity)
            canvas.drawCircle(x, y, r, paint)
            if (c.type == ControlType.JOYSTICK) canvas.drawCircle(x, y, r / 3, paint)
            paint.style = Paint.Style.FILL
            paint.textAlign = Paint.Align.CENTER
            paint.textSize = 12 * density
            paint.color = alpha(Neon.TEXT, c.opacity)
            canvas.drawText(c.label, x, y + 4 * density, paint)
        }
    }
}

/** Editor canvas: tap to select, drag to move. */
class EditCanvas(context: Context, private val onSelect: (Control?) -> Unit) : ControlCanvas(context) {
    private var dragging: Control? = null
    private var offsetX = 0f
    private var offsetY = 0f

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val p = profile ?: return false
        val screen = screenSize(context)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // Smallest circle under the finger wins, so buttons inside the look area stay reachable.
                dragging = p.controls.filter {
                    hypot(event.rawX - it.x(screen.x, screen.y), event.rawY - it.y(screen.x, screen.y)) <=
                        it.size * density / 2f
                }.minByOrNull { it.size }
                dragging?.let {
                    offsetX = it.x(screen.x, screen.y) - event.rawX
                    offsetY = it.y(screen.x, screen.y) - event.rawY
                }
                highlighted = dragging
                onSelect(dragging)
            }
            MotionEvent.ACTION_MOVE -> dragging?.let {
                it.moveTo(event.rawX + offsetX, event.rawY + offsetY, screen.x, screen.y)
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> dragging = null
        }
        return true
    }
}
