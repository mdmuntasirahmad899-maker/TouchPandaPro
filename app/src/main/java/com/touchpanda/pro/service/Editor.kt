package com.touchpanda.pro.service

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ScrollView
import com.touchpanda.pro.core.Control
import com.touchpanda.pro.core.ControlType
import com.touchpanda.pro.core.MouseKeys
import com.touchpanda.pro.core.PressMode
import com.touchpanda.pro.core.Profile
import com.touchpanda.pro.ui.*

/** Full-screen layout editor drawn over the game. Works on a copy until Save is pressed. */
class Editor(
    context: Context,
    private val draft: Profile,
    private val newId: () -> String,
    private val captureKey: (((Int) -> Unit)?) -> Unit,
    private val done: (Profile?) -> Unit
) : FrameLayout(context) {
    private val canvas = EditCanvas(context) { show(it) }
    private val panel = context.column()
    private val scroller = ScrollView(context)
    private var atTop = true

    init {
        setBackgroundColor(alpha(Neon.BG, .35f))
        canvas.profile = draft
        addView(canvas, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        panel.setPadding(context.dp(12), context.dp(8), context.dp(12), context.dp(8))
        scroller.background = context.box(alpha(Neon.CARD, .96f), Neon.PURPLE)
        scroller.addView(panel)
        addView(scroller, panelParams())
        show(null)
    }

    private fun panelParams() = LayoutParams(
        context.dp(330), context.dp(250),
        Gravity.CENTER_HORIZONTAL or (if (atTop) Gravity.TOP else Gravity.BOTTOM)
    ).apply { setMargins(0, context.dp(28), 0, context.dp(28)) }

    private fun show(c: Control?) {
        captureKey(null)
        canvas.highlighted = c
        panel.removeAllViews()
        val add: (View) -> Unit = { panel.addView(it, context.spaced()) }
        add(context.row(
            context.button("Save") { done(draft) },
            context.button("Cancel", Neon.DANGER) { done(null) },
            context.button("Move panel", Neon.PURPLE) { atTop = !atTop; scroller.layoutParams = panelParams() }
        ))
        if (c == null) {
            add(context.text("Drag a circle to move it. Tap one to edit it.", 13f, Neon.MUTED))
            add(context.text("Add a control:", 13f, Neon.MUTED))
            ControlType.values().toList().chunked(4).forEach { group ->
                add(context.row(*group.map { type ->
                    context.button(if (type == ControlType.CUSTOM) "POINT" else type.label, Neon.PURPLE) {
                        addControl(type)
                    }
                }.toTypedArray()))
            }
            return
        }

        add(context.text(c.label, 16f, Neon.GREEN, true))
        if (c.type.isDirectional) {
            add(context.text(
                "Up: ${keyNames(c.up)}   Down: ${keyNames(c.down)}\n" +
                    "Left: ${keyNames(c.left)}   Right: ${keyNames(c.right)}\n" +
                    if (c.type == ControlType.JOYSTICK) "Gamepad left stick works on Android 14+."
                    else "Mouse and right stick work on Android 14+.", 12f, Neon.MUTED))
            add(context.row(
                context.button("Bind 4 keys") { bindDirections(c) },
                context.button("Clear", Neon.DANGER) {
                    c.up = emptyList(); c.down = emptyList(); c.left = emptyList(); c.right = emptyList()
                    show(c)
                }
            ))
        } else {
            add(context.text("Keys: ${keyNames(c.keys)}", 12f, Neon.MUTED))
            add(context.row(
                context.button("Add key") { bindButton(c) },
                context.button("Clear keys", Neon.DANGER) { c.keys = emptyList(); show(c) }
            ))
            add(context.button("Mode: ${c.mode}", Neon.PURPLE) {
                c.mode = PressMode.values()[(c.mode.ordinal + 1) % PressMode.values().size]
                show(c)
            })
        }
        add(context.slider("Size", 36, 360, c.size, " dp") { c.size = it; canvas.invalidate() })
        add(context.slider("Opacity", 10, 100, (c.opacity * 100).toInt(), "%") {
            c.opacity = it / 100f
            canvas.invalidate()
        })
        add(context.button("Delete control", Neon.DANGER) { draft.controls.remove(c); show(null) })
    }

    private fun addControl(type: ControlType) {
        val control = Control(newId(), type)
        if (type == ControlType.CUSTOM) {
            control.label = "P${draft.controls.count { it.type == ControlType.CUSTOM } + 1}"
        }
        draft.controls += control
        show(control)
    }

    private fun prompt(message: String, c: Control, onKey: (Int) -> Unit) {
        panel.removeAllViews()
        panel.addView(context.text(message, 16f, Neon.GREEN, true))
        panel.addView(context.button("Cancel", Neon.DANGER) { show(c) })
        captureKey(onKey)
    }

    private fun bindButton(c: Control) {
        prompt("Press a key or gamepad button, or pick a mouse button:", c) { code -> addKey(c, code) }
            .also {
                panel.addView(context.row(*listOf(MouseKeys.LEFT, MouseKeys.RIGHT, MouseKeys.MIDDLE).map { code ->
                    context.button(keyName(code), Neon.PURPLE) { addKey(c, code) }
                }.toTypedArray()), context.spaced())
            }
    }

    private fun addKey(c: Control, code: Int) {
        c.keys = (c.keys + code).distinct()
        show(c)
    }

    private fun bindDirections(c: Control) {
        val names = listOf("UP", "DOWN", "LEFT", "RIGHT")
        val codes = ArrayList<Int>()
        fun next() {
            prompt("Press the key for ${names[codes.size]}", c) { code ->
                codes += code
                if (codes.size < 4) next() else {
                    c.up = listOf(codes[0]); c.down = listOf(codes[1])
                    c.left = listOf(codes[2]); c.right = listOf(codes[3])
                    show(c)
                }
            }
        }
        next()
    }
}
