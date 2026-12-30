package com.touchpanda.pro.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import com.touchpanda.pro.R
import com.touchpanda.pro.core.ControlType
import com.touchpanda.pro.core.Profile
import com.touchpanda.pro.data.Store
import com.touchpanda.pro.service.TouchService

class MainActivity : Activity() {
    private val tabs = listOf("Home", "Profiles", "Settings", "Help", "About")
    private lateinit var store: Store
    private lateinit var content: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var nav: LinearLayout
    private var tab = "Home"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = Store(this)
        tab = savedInstanceState?.getString("tab") ?: "Home"
        content = column().apply { setPadding(dp(16), dp(12), dp(16), dp(24)) }
        scroll = ScrollView(this).apply { addView(content) }
        nav = LinearLayout(this).apply { setBackgroundColor(Neon.CARD) }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Neon.BG)
            addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(nav, LinearLayout.LayoutParams(-1, -2))
        }
        // Keep content clear of system bars (Android 15 draws apps edge to edge).
        root.setOnApplyWindowInsetsListener { view, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            } else {
                @Suppress("DEPRECATION")
                view.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            }
            insets
        }
        setContentView(root)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("tab", tab)
    }

    override fun onResume() {
        super.onResume()
        render()
        // The service may bind a moment after we return from system settings.
        content.postDelayed({ if (tab == "Home") render() }, 600)
    }

    private fun add(view: View) = content.addView(view, spaced())

    private fun changed() {
        TouchService.instance?.refresh()
    }

    private fun render(animate: Boolean = false) {
        nav.removeAllViews()
        tabs.forEach { name ->
            val item = text(name, 12f, if (name == tab) Neon.GREEN else Neon.MUTED, name == tab).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(14), 0, dp(14))
                setOnClickListener { tab = name; scroll.scrollTo(0, 0); render(true) }
            }
            nav.addView(item, LinearLayout.LayoutParams(0, -2, 1f))
        }
        content.removeAllViews()
        add(text("TOUCH PANDA PRO", 24f, Neon.GREEN, true).apply {
            setShadowLayer(18f, 0f, 0f, Neon.GREEN)
        })
        add(text(tab, 14f, Neon.PURPLE, true))
        when (tab) {
            "Home" -> home()
            "Profiles" -> profiles()
            "Settings" -> settings()
            "Help" -> add(card(text(getString(R.string.help_text))))
            else -> add(card(text(getString(R.string.about_text))))
        }
        if (animate) {
            content.alpha = 0f
            content.translationY = dp(20).toFloat()
            content.animate().alpha(1f).translationY(0f).setDuration(220).start()
        }
    }

    private fun serviceEnabled(): Boolean {
        val mine = ComponentName(this, TouchService::class.java)
        val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        return enabled.orEmpty().split(':').any { ComponentName.unflattenFromString(it) == mine }
    }

    private fun home() {
        val service = TouchService.instance
        val ready = serviceEnabled() && service != null
        add(card(
            text(if (ready) "● Service ready" else "● Service is off", 17f,
                if (ready) Neon.GREEN else Neon.DANGER, true).apply {
                animate().alpha(.5f).setDuration(700).withEndAction { animate().alpha(1f).duration = 700 }
            },
            text("Active profile: ${store.active().name}", 13f, Neon.MUTED),
            button(if (ready) "Accessibility settings" else "Enable the service", Neon.PURPLE) { askPermission() }
        ))
        add(button("Show floating panel") {
            val running = TouchService.instance
            if (running == null) askPermission() else {
                store.showPanel = true
                running.showPanel()
                toast("Open your game, then tap the TP bubble")
            }
        })
        add(button("Test pad", Neon.PURPLE) { startActivity(Intent(this, TestActivity::class.java)) })
        add(card(
            text("Quick start", 15f, Neon.GREEN, true),
            text("1. Enable the service.\n2. Show the floating panel and open your game.\n" +
                "3. TP → Edit layout: drag circles over the game's buttons, then Save.\n" +
                "4. TP → Start mapping (or press ${keyName(store.pauseKey)}).")
        ))
    }

    private fun askPermission() {
        AlertDialog.Builder(this)
            .setTitle("Accessibility permission")
            .setMessage(R.string.disclosure)
            .setPositiveButton("I agree, open settings") { _, _ ->
                store.disclosureAccepted = true
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
            .setNegativeButton("Not now", null)
            .show()
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    private fun ask(title: String, initial: String, onDone: (String) -> Unit) {
        val input = EditText(this).apply { setText(initial); setSingleLine() }
        AlertDialog.Builder(this).setTitle(title).setView(input)
            .setPositiveButton("Save") { _, _ ->
                val value = input.text.toString().trim().take(30)
                if (value.isNotEmpty()) onDone(value)
            }
            .setNegativeButton("Cancel", null).show()
    }

    private fun profiles() {
        add(button("+ New profile") {
            ask("Profile name", "My game") { name ->
                val profile = Profile.default(store.newId(), name)
                store.save(profile)
                store.activeId = profile.id
                changed(); render()
            }
        })
        val active = store.active().id
        val all = store.profiles()
        all.forEach { p ->
            add(card(
                text(p.name + if (p.id == active) "  ✓ active" else "", 16f,
                    if (p.id == active) Neon.GREEN else Neon.TEXT, true),
                text("${p.controls.size} controls", 12f, Neon.MUTED),
                row(
                    button("Load") { store.activeId = p.id; changed(); render() },
                    button("Rename", Neon.PURPLE) {
                        ask("Rename profile", p.name) { p.name = it; store.save(p); changed(); render() }
                    }
                ),
                row(
                    button("Copy", Neon.PURPLE) {
                        store.save(p.deepCopy(store.newId(), p.name + " copy")); render()
                    },
                    button("Labels", Neon.PURPLE) { labels(p) },
                    button("Delete", Neon.DANGER) {
                        if (all.size == 1) toast("Keep at least one profile") else
                            AlertDialog.Builder(this).setTitle("Delete ${p.name}?")
                                .setPositiveButton("Delete") { _, _ -> store.delete(p.id); changed(); render() }
                                .setNegativeButton("Cancel", null).show()
                    }
                )
            ))
        }
    }

    private fun labels(p: Profile) {
        val names = p.controls.map { "${it.label}  (${it.type})" }.toTypedArray()
        AlertDialog.Builder(this).setTitle("Rename a control")
            .setItems(names) { _, i ->
                val control = p.controls[i]
                ask("Label", control.label) { control.label = it.take(10); store.save(p); changed() }
            }.show()
    }

    private fun settings() {
        val p = store.active()
        fun update(edit: () -> Unit) { edit(); store.save(p); changed() }
        val views = mutableListOf<View>(
            text("Profile: ${p.name}", 15f, Neon.GREEN, true),
            slider("Look sensitivity", 10, 300, (p.sensitivity * 100).toInt(), "%") { v ->
                update { p.sensitivity = v / 100f }
            },
            slider("Stick dead zone", 0, 50, (p.deadZone * 100).toInt(), "%") { v ->
                update { p.deadZone = v / 100f }
            }
        )
        p.controls.filter { it.type == ControlType.JOYSTICK }.forEach { c ->
            views += slider("Joystick size", 60, 360, c.size, " dp") { v -> update { c.size = v } }
        }
        views += slider("All buttons opacity", 10, 100,
            ((p.controls.firstOrNull()?.opacity ?: .7f) * 100).toInt(), "%") { v ->
            update { p.controls.forEach { it.opacity = v / 100f } }
        }
        views += button("Reset layout and keys", Neon.DANGER) {
            AlertDialog.Builder(this).setTitle("Reset ${p.name}?")
                .setPositiveButton("Reset") { _, _ ->
                    store.save(Profile.default(p.id, p.name)); changed(); render()
                }
                .setNegativeButton("Cancel", null).show()
        }
        add(card(*views.toTypedArray()))

        val general = mutableListOf<View>(
            toggle("Show button markers while playing", store.showMarkers) { store.showMarkers = it; changed() },
            button("Start/pause key: ${keyName(store.pauseKey)}", Neon.PURPLE) { pickPauseKey() }
        )
        if (Build.VERSION.SDK_INT >= 34) {
            general += toggle("Use gamepad analog sticks", store.captureSticks) { store.captureSticks = it; changed() }
            general += toggle("Capture mouse (experimental)", store.captureMouse) { store.captureMouse = it; changed() }
            general += text("While captured, the mouse does not control Android. Pause with the hotkey.",
                12f, Neon.MUTED)
        } else {
            general += text("Analog sticks and mouse input need Android 14 or newer. " +
                "Keyboard keys and gamepad buttons work on this device.", 12f, Neon.MUTED)
        }
        add(card(*general.toTypedArray()))
    }

    private fun pickPauseKey() {
        AlertDialog.Builder(this)
            .setTitle("Press the new key")
            .setNegativeButton("Cancel", null)
            .setOnKeyListener { dialog, code, event ->
                if (code in TouchService.SYSTEM_KEYS || event.action != KeyEvent.ACTION_DOWN) false else {
                    store.pauseKey = code
                    dialog.dismiss()
                    render()
                    true
                }
            }.show()
    }
}
