package com.touchpanda.pro.core

/** Pseudo key codes for mouse buttons (real Android key codes are positive). */
object MouseKeys {
    const val LEFT = -1
    const val RIGHT = -2
    const val MIDDLE = -3
}

enum class ControlType(val label: String, val defaultSize: Int) {
    FIRE("FIRE", 72), AIM("AIM", 60), JUMP("JUMP", 60), CROUCH("CROUCH", 56),
    RELOAD("RELOAD", 56), CUSTOM("TAP", 52), JOYSTICK("MOVE", 150), LOOK("LOOK", 200);

    val isDirectional get() = this == JOYSTICK || this == LOOK
}

enum class PressMode { HOLD, TAP, TOGGLE }

/**
 * One on-screen target. Positions are fractions of the screen (0..1) and are stored
 * separately for landscape and portrait. [size] is a diameter in dp.
 */
data class Control(
    val id: String,
    var type: ControlType,
    var label: String = type.label,
    var lx: Float = 0.5f,
    var ly: Float = 0.5f,
    var px: Float = 0.5f,
    var py: Float = 0.5f,
    var size: Int = type.defaultSize,
    var opacity: Float = 0.7f,
    var mode: PressMode = PressMode.HOLD,
    var keys: List<Int> = emptyList(),
    var up: List<Int> = emptyList(),
    var down: List<Int> = emptyList(),
    var left: List<Int> = emptyList(),
    var right: List<Int> = emptyList()
) {
    fun x(width: Int, height: Int) = (if (width >= height) lx else px) * width
    fun y(width: Int, height: Int) = (if (width >= height) ly else py) * height

    fun moveTo(x: Float, y: Float, width: Int, height: Int) {
        val fx = (x / width).coerceIn(0f, 1f)
        val fy = (y / height).coerceIn(0f, 1f)
        if (width >= height) { lx = fx; ly = fy } else { px = fx; py = fy }
    }

    fun allKeys() = keys + up + down + left + right
}

data class Profile(
    val id: String,
    var name: String,
    var sensitivity: Float = 1f,
    var deadZone: Float = 0.15f,
    val controls: MutableList<Control> = mutableListOf()
) {
    fun deepCopy(newId: String = id, newName: String = name) = Profile(
        newId, newName, sensitivity, deadZone, controls.map { it.copy() }.toMutableList()
    )

    companion object {
        /** Starter layout. Key numbers are android.view.KeyEvent key codes. */
        fun default(id: String, name: String) = Profile(id, name).apply {
            controls += Control("move", ControlType.JOYSTICK, lx = .16f, ly = .70f, px = .22f, py = .80f,
                up = listOf(51), down = listOf(47), left = listOf(29), right = listOf(32))
            controls += Control("look", ControlType.LOOK, lx = .66f, ly = .42f, px = .65f, py = .45f,
                opacity = .35f, up = listOf(19), down = listOf(20), left = listOf(21), right = listOf(22))
            controls += Control("fire", ControlType.FIRE, lx = .86f, ly = .62f, px = .82f, py = .72f,
                keys = listOf(MouseKeys.LEFT, 103, 105, 113))
            controls += Control("aim", ControlType.AIM, lx = .92f, ly = .42f, px = .85f, py = .60f,
                mode = PressMode.TAP, keys = listOf(MouseKeys.RIGHT, 102, 104))
            controls += Control("jump", ControlType.JUMP, lx = .92f, ly = .78f, px = .85f, py = .85f,
                mode = PressMode.TAP, keys = listOf(62, 96))
            controls += Control("crouch", ControlType.CROUCH, lx = .83f, ly = .85f, px = .68f, py = .90f,
                mode = PressMode.TAP, keys = listOf(31, 97))
            controls += Control("reload", ControlType.RELOAD, lx = .74f, ly = .82f, px = .65f, py = .75f,
                mode = PressMode.TAP, keys = listOf(46, 99))
        }
    }
}
