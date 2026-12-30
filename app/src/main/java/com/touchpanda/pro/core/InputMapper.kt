package com.touchpanda.pro.core

import kotlin.math.hypot

/** Turns key, mouse and stick input into finger presses, according to a [Profile]. */
class InputMapper(private val engine: TouchEngine) {
    private var profile: Profile? = null
    private var width = 1
    private var height = 1
    private var density = 1f

    private val held = HashSet<Int>()
    private var leftX = 0f
    private var leftY = 0f
    private var rightX = 0f
    private var rightY = 0f
    private val lookPos = HashMap<String, Pair<Float, Float>>()
    private var lastLookMs = 0L

    fun configure(p: Profile, w: Int, h: Int, d: Float) {
        reset()
        profile = p
        width = w
        height = h
        density = d
        engine.setBounds(w, h)
    }

    fun reset() {
        held.clear()
        leftX = 0f; leftY = 0f; rightX = 0f; rightY = 0f
        lookPos.clear()
        engine.releaseAll()
    }

    fun isBound(code: Int) = profile?.controls?.any { code in it.allKeys() } == true

    private fun Control.cx() = x(width, height)
    private fun Control.cy() = y(width, height)
    private fun Control.radius() = size * density / 2f

    /** Returns true if the key belongs to this profile and should be consumed. */
    fun keyDown(code: Int): Boolean {
        if (!isBound(code)) return false
        if (!held.add(code)) return true
        for (c in profile!!.controls) {
            if (c.type == ControlType.JOYSTICK && code in c.allKeys()) updateJoystick(c)
            if (c.type.isDirectional || code !in c.keys) continue
            val alreadyHeld = c.keys.any { it != code && it in held }
            if (alreadyHeld) continue
            when (c.mode) {
                PressMode.HOLD -> engine.press(c.id, c.cx(), c.cy())
                PressMode.TAP -> { engine.press(c.id, c.cx(), c.cy()); engine.release(c.id) }
                PressMode.TOGGLE ->
                    if (engine.isDown(c.id)) engine.release(c.id) else engine.press(c.id, c.cx(), c.cy())
            }
        }
        return true
    }

    fun keyUp(code: Int): Boolean {
        val wasHeld = held.remove(code)
        if (!wasHeld) return isBound(code)
        for (c in profile?.controls.orEmpty()) {
            if (c.type == ControlType.JOYSTICK && code in c.allKeys()) updateJoystick(c)
            if (!c.type.isDirectional && c.mode == PressMode.HOLD && code in c.keys && c.keys.none { it in held }) {
                engine.release(c.id)
            }
        }
        return true
    }

    private fun axis(negative: List<Int>, positive: List<Int>): Float =
        (if (positive.any { it in held }) 1f else 0f) - (if (negative.any { it in held }) 1f else 0f)

    private fun direction(c: Control, stickX: Float, stickY: Float): Pair<Float, Float> {
        var x = axis(c.left, c.right)
        var y = axis(c.up, c.down)
        if (x == 0f && y == 0f && hypot(stickX, stickY) > (profile?.deadZone ?: 0f)) {
            x = stickX
            y = stickY
        }
        val length = hypot(x, y)
        return if (length > 1f) x / length to y / length else x to y
    }

    private fun updateJoystick(c: Control) {
        val (x, y) = direction(c, leftX, leftY)
        if (x == 0f && y == 0f) {
            engine.release(c.id)
            return
        }
        if (!engine.isDown(c.id)) engine.press(c.id, c.cx(), c.cy())
        engine.move(c.id, c.cx() + x * c.radius(), c.cy() + y * c.radius())
    }

    fun sticks(lx: Float, ly: Float, rx: Float, ry: Float) {
        leftX = lx; leftY = ly; rightX = rx; rightY = ry
        profile?.controls?.filter { it.type == ControlType.JOYSTICK }?.forEach { updateJoystick(it) }
    }

    /** Camera movement from a mouse, in pixels of mouse travel. */
    fun mouseMove(dx: Float, dy: Float, nowMs: Long) {
        if (dx == 0f && dy == 0f) return
        profile?.controls?.firstOrNull { it.type == ControlType.LOOK }?.let { drag(it, dx, dy, nowMs) }
    }

    /** Call about every 16 ms: drives stick/key camera movement and lifts an idle camera finger. */
    fun tick(nowMs: Long, elapsedMs: Long) {
        for (c in profile?.controls.orEmpty()) {
            if (c.type != ControlType.LOOK) continue
            val (x, y) = direction(c, rightX, rightY)
            if (x != 0f || y != 0f) {
                val step = 500f * density * elapsedMs / 1000f
                drag(c, x * step, y * step, nowMs)
            } else if (engine.isDown(c.id) && nowMs - lastLookMs > 120) {
                engine.release(c.id)
                lookPos.remove(c.id)
            }
        }
    }

    private fun drag(c: Control, dx: Float, dy: Float, nowMs: Long) {
        val sensitivity = profile?.sensitivity ?: 1f
        val mx = dx * sensitivity
        val my = dy * sensitivity
        var pos = lookPos[c.id]
        if (pos == null || !engine.isDown(c.id)) {
            engine.press(c.id, c.cx(), c.cy())
            pos = c.cx() to c.cy()
        }
        var x = pos.first + mx
        var y = pos.second + my
        if (hypot(x - c.cx(), y - c.cy()) > c.radius()) {
            // Reached the edge of the look area: lift and start again from the middle.
            engine.release(c.id)
            engine.press(c.id, c.cx(), c.cy())
            val length = hypot(mx, my)
            val scale = if (length > c.radius()) c.radius() / length else 1f
            x = c.cx() + mx * scale
            y = c.cy() + my * scale
        }
        lookPos[c.id] = x to y
        engine.move(c.id, x, y)
        lastLookMs = nowMs
    }
}
