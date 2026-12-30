package com.touchpanda.pro.core

/** One segment of a simulated finger for the next gesture "frame". */
data class Stroke(
    val id: String,
    val fromX: Float, val fromY: Float,
    val toX: Float, val toY: Float,
    val isNew: Boolean,
    val willContinue: Boolean
)

/**
 * Keeps track of simulated fingers. Android cancels the previous injected gesture when a new
 * one is dispatched, so all fingers must travel together: the service asks for one short frame,
 * dispatches it, and asks for the next one when it completes. Not thread safe (main thread only).
 */
class TouchEngine(private val maxFingers: Int = 10) {
    private class Finger(var startX: Float, var startY: Float) {
        var x = startX
        var y = startY
        var curX = startX
        var curY = startY
        var live = false
        var release = false
        var again: Pair<Float, Float>? = null
        var againStart: Pair<Float, Float>? = null
    }

    private val fingers = LinkedHashMap<String, Finger>()
    private var width = 1
    private var height = 1

    fun setBounds(w: Int, h: Int) { width = w; height = h }

    private fun cx(v: Float) = v.coerceIn(1f, maxOf(1f, width - 3f))
    private fun cy(v: Float) = v.coerceIn(1f, maxOf(1f, height - 3f))

    fun isDown(id: String): Boolean = fingers[id]?.let { !it.release || it.again != null } == true

    val isIdle get() = fingers.isEmpty()

    fun press(id: String, x: Float, y: Float) {
        val f = fingers[id]
        when {
            f == null -> fingers[id] = Finger(cx(x), cy(y))
            f.release && f.live -> { f.againStart = cx(x) to cy(y); f.again = f.againStart }
            f.release -> { f.release = false; f.x = cx(x); f.y = cy(y) }
        }
    }

    fun move(id: String, x: Float, y: Float) {
        val f = fingers[id] ?: return
        if (f.again != null) f.again = cx(x) to cy(y)
        else if (!f.release) { f.x = cx(x); f.y = cy(y) }
    }

    fun release(id: String) {
        val f = fingers[id] ?: return
        f.release = true
        f.again = null
        f.againStart = null
    }

    /** Lifts every finger; fingers that never reached the screen are simply forgotten. */
    fun releaseAll() {
        fingers.values.removeAll { !it.live }
        fingers.keys.toList().forEach { release(it) }
    }

    fun clear() = fingers.clear()

    fun nextFrame(): List<Stroke> {
        val out = ArrayList<Stroke>()
        // Fingers already on the screen must be in every frame, so they go first.
        val ordered = fingers.entries.sortedByDescending { it.value.live }.map { it.key to it.value }
        for ((id, f) in ordered) {
            if (out.size >= maxFingers) break
            val fromX = if (f.live) f.curX else f.startX
            val fromY = if (f.live) f.curY else f.startY
            var toX = f.x
            val toY = f.y
            // A stroke needs a non-empty path, so a resting finger wiggles by one pixel.
            if (toX == fromX && toY == fromY) toX = fromX + 1f
            out += Stroke(id, fromX, fromY, toX, toY, isNew = !f.live, willContinue = !f.release)
            if (!f.release) {
                f.live = true
                f.curX = toX
                f.curY = toY
                continue
            }
            val start = f.againStart
            val target = f.again
            if (start != null && target != null) {
                fingers[id] = Finger(start.first, start.second).also { it.x = target.first; it.y = target.second }
            } else {
                fingers.remove(id)
            }
        }
        return out
    }

    /** The system cancelled our gesture (usually a real finger touched the screen). */
    fun onCancelled() {
        for (id in fingers.keys.toList()) {
            val f = fingers.getValue(id)
            val target = f.again ?: if (f.release) null else f.x to f.y
            if (target == null) fingers.remove(id)
            else fingers[id] = Finger(target.first, target.second)
        }
    }
}
