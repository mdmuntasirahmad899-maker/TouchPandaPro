package com.touchpanda.pro.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.ContextThemeWrapper
import android.view.Display
import android.view.Gravity
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.LinearLayout
import android.widget.Toast
import com.touchpanda.pro.core.InputMapper
import com.touchpanda.pro.core.MouseKeys
import com.touchpanda.pro.core.Profile
import com.touchpanda.pro.core.Stroke
import com.touchpanda.pro.core.TouchEngine
import com.touchpanda.pro.data.Store
import com.touchpanda.pro.ui.*
import kotlin.math.abs

/** Real screen size in pixels, including system bars and cutouts. */
fun screenSize(context: Context): Point {
    val display = context.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
    val size = Point()
    @Suppress("DEPRECATION")
    display.getRealSize(size)
    return size
}

/**
 * Listens for hardware input and performs the matching touches. It never reads screen content:
 * the config sets canRetrieveWindowContent=false and accessibility events are ignored.
 */
class TouchService : AccessibilityService() {
    companion object {
        var instance: TouchService? = null
            private set
        private const val FRAME_MS = 30L
        val SYSTEM_KEYS = setOf(
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_HOME, KeyEvent.KEYCODE_POWER,
            KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN,
            KeyEvent.KEYCODE_VOLUME_MUTE, KeyEvent.KEYCODE_APP_SWITCH
        )
    }

    private val handler = Handler(Looper.getMainLooper())
    private val engine = TouchEngine()
    private val mapper = InputMapper(engine)
    private lateinit var store: Store
    private lateinit var wm: WindowManager
    private lateinit var ui: Context

    var active = false
        private set

    private var markers: ControlCanvas? = null
    private val macros = ArrayList<MacroButton>()
    private var panel: LinearLayout? = null
    private var panelParams: WindowManager.LayoutParams? = null
    private var expanded = false
    private var editor: Editor? = null
    private var keyCapture: ((Int) -> Unit)? = null
    private val swallowUp = HashSet<Int>()

    private var dispatching = false
    private var generation = 0
    private val previous = HashMap<String, GestureDescription.StrokeDescription>()

    private var mouseButtons = 0
    private var lastMouseX = Float.NaN
    private var lastMouseY = Float.NaN
    private val axisKeys = HashSet<Int>()

    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) = setActive(false)
    }

    private val ticker = object : Runnable {
        private var last = 0L
        override fun run() {
            if (!active) return
            val now = SystemClock.uptimeMillis()
            mapper.tick(now, if (last == 0L) 16 else (now - last).coerceAtMost(50))
            last = now
            markers?.invalidate()
            pump()
            handler.postDelayed(this, 16)
        }
    }

    override fun onServiceConnected() {
        store = Store(this)
        ui = ContextThemeWrapper(this, android.R.style.Theme_Material)
        wm = getSystemService(WindowManager::class.java)
        registerReceiver(screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF))
        instance = this
        refresh()
    }

    override fun onDestroy() {
        if (instance === this) {
            setActive(false)
            closeEditor()
            removePanel()
            unregisterReceiver(screenOff)
            instance = null
        }
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = setActive(false)

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (instance == null) return
        // Coordinates change with rotation, so lift everything and reload.
        handler.post { refresh() }
    }

    /** Re-reads the active profile and settings. */
    fun refresh() {
        val size = screenSize(this)
        val profile = store.active()
        mapper.configure(profile, size.x, size.y, resources.displayMetrics.density)
        markers?.profile = profile
        pump()
        updateMotionSources()
        if (store.showPanel) showPanel() else removePanel()
        if (active) updateMarkers()
    }

    fun setActive(value: Boolean) {
        if (value == active) return
        active = value
        mapper.reset()
        axisKeys.clear()
        mouseButtons = 0
        lastMouseX = Float.NaN
        handler.removeCallbacks(ticker)
        if (value) {
            closeEditor()
            val size = screenSize(this)
            mapper.configure(store.active(), size.x, size.y, resources.displayMetrics.density)
            handler.post(ticker)
        }
        pump()
        updateMotionSources()
        updateMarkers()
        buildPanel()
    }

    // ---- Keys ----

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        if (code in SYSTEM_KEYS) return false
        val down = event.action == KeyEvent.ACTION_DOWN
        // Auto-repeat of a key we already took must not fill the next binding prompt.
        if (down && event.repeatCount > 0 && code in swallowUp) return true
        if (!down && swallowUp.remove(code)) {
            if (active) { mapper.keyUp(code); pump() }
            return true
        }
        val capture = keyCapture
        if (capture != null && down) {
            keyCapture = null
            swallowUp += code
            handler.post { capture(code) }
            return true
        }
        if (down && code == store.pauseKey) {
            swallowUp += code
            if (event.repeatCount == 0) setActive(!active)
            return true
        }
        if (!active || !down) return false
        val used = mapper.keyDown(code)
        if (used) {
            swallowUp += code
            pump()
        }
        return used
    }

    // ---- Mouse and analog sticks (Android 14+) ----

    private fun updateMotionSources() {
        if (Build.VERSION.SDK_INT < 34) return
        val info = serviceInfo ?: return
        var sources = 0
        if ((active || editor != null) && store.captureSticks) sources = sources or InputDevice.SOURCE_JOYSTICK
        if (active && store.captureMouse) sources = sources or InputDevice.SOURCE_MOUSE
        info.motionEventSources = sources
        serviceInfo = info
    }

    override fun onMotionEvent(event: MotionEvent) {
        if (!active && editor == null) return
        if (event.isFromSource(InputDevice.SOURCE_JOYSTICK)) joystick(event)
        else if (active && event.isFromSource(InputDevice.SOURCE_MOUSE)) mouse(event)
        pump()
    }

    private fun joystick(e: MotionEvent) {
        if (active) mapper.sticks(
            e.getAxisValue(MotionEvent.AXIS_X), e.getAxisValue(MotionEvent.AXIS_Y),
            e.getAxisValue(MotionEvent.AXIS_Z), e.getAxisValue(MotionEvent.AXIS_RZ)
        )
        // Many gamepads report the D-pad and triggers as axes; present them as keys.
        fun virtualKey(code: Int, pressed: Boolean) {
            if (pressed && axisKeys.add(code)) {
                val capture = keyCapture
                if (capture != null) { keyCapture = null; capture(code) } else if (active) mapper.keyDown(code)
            } else if (!pressed && axisKeys.remove(code)) {
                mapper.keyUp(code)
            }
        }
        val hatX = e.getAxisValue(MotionEvent.AXIS_HAT_X)
        val hatY = e.getAxisValue(MotionEvent.AXIS_HAT_Y)
        virtualKey(KeyEvent.KEYCODE_DPAD_LEFT, hatX < -.5f)
        virtualKey(KeyEvent.KEYCODE_DPAD_RIGHT, hatX > .5f)
        virtualKey(KeyEvent.KEYCODE_DPAD_UP, hatY < -.5f)
        virtualKey(KeyEvent.KEYCODE_DPAD_DOWN, hatY > .5f)
        val lt = maxOf(e.getAxisValue(MotionEvent.AXIS_LTRIGGER), e.getAxisValue(MotionEvent.AXIS_BRAKE))
        val rt = maxOf(e.getAxisValue(MotionEvent.AXIS_RTRIGGER), e.getAxisValue(MotionEvent.AXIS_GAS))
        virtualKey(KeyEvent.KEYCODE_BUTTON_L2, lt > .4f)
        virtualKey(KeyEvent.KEYCODE_BUTTON_R2, rt > .4f)
    }

    private fun mouse(e: MotionEvent) {
        val buttons = e.buttonState
        listOf(
            MotionEvent.BUTTON_PRIMARY to MouseKeys.LEFT,
            MotionEvent.BUTTON_SECONDARY to MouseKeys.RIGHT,
            MotionEvent.BUTTON_TERTIARY to MouseKeys.MIDDLE
        ).forEach { (mask, code) ->
            val now = buttons and mask != 0
            val before = mouseButtons and mask != 0
            if (now && !before) mapper.keyDown(code)
            if (!now && before) mapper.keyUp(code)
        }
        mouseButtons = buttons
        var dx = e.getAxisValue(MotionEvent.AXIS_RELATIVE_X)
        var dy = e.getAxisValue(MotionEvent.AXIS_RELATIVE_Y)
        for (i in 0 until e.historySize) {
            dx += e.getHistoricalAxisValue(MotionEvent.AXIS_RELATIVE_X, i)
            dy += e.getHistoricalAxisValue(MotionEvent.AXIS_RELATIVE_Y, i)
        }
        if (dx == 0f && dy == 0f && !lastMouseX.isNaN() && abs(e.x - lastMouseX) + abs(e.y - lastMouseY) < 400) {
            dx = e.x - lastMouseX
            dy = e.y - lastMouseY
        }
        lastMouseX = e.x
        lastMouseY = e.y
        mapper.mouseMove(dx, dy, SystemClock.uptimeMillis())
    }

    // ---- Gesture loop ----

    /** Dispatches the next short gesture frame unless one is already in flight. */
    private fun pump() {
        if (dispatching) return
        val frame = engine.nextFrame()
        if (frame.isEmpty()) return
        val builder = GestureDescription.Builder()
        val continuing = frame.any { !it.isNew }
        val next = HashMap<String, GestureDescription.StrokeDescription>()
        try {
            for (s in frame) {
                val description = stroke(s, continuing) ?: continue
                builder.addStroke(description)
                if (s.willContinue) next[s.id] = description
            }
            val gesture = builder.build()
            val mine = ++generation
            dispatching = true
            val accepted = dispatchGesture(gesture, object : GestureResultCallback() {
                override fun onCompleted(g: GestureDescription?) {
                    if (mine != generation) return
                    dispatching = false
                    pump()
                }

                override fun onCancelled(g: GestureDescription?) {
                    if (mine != generation) return
                    recover()
                }
            }, handler)
            previous.clear()
            previous.putAll(next)
            if (!accepted) recover()
        } catch (e: IllegalArgumentException) {
            recover()
        } catch (e: IllegalStateException) {
            recover()
        }
    }

    private fun stroke(s: Stroke, frameContinues: Boolean): GestureDescription.StrokeDescription? {
        val path = Path().apply { moveTo(s.fromX, s.fromY); lineTo(s.toX, s.toY) }
        if (!s.isNew) return previous[s.id]?.continueStroke(path, 0, FRAME_MS, s.willContinue)
        // A finger joining others starts 1 ms late so the first step holds only continued fingers.
        val start = if (frameContinues) 1L else 0L
        return GestureDescription.StrokeDescription(path, start, FRAME_MS - start, s.willContinue)
    }

    private fun recover() {
        // Stay "busy" during the back-off, or the ticker would re-dispatch at once.
        dispatching = true
        val mine = ++generation
        previous.clear()
        engine.onCancelled()
        handler.postDelayed({
            if (mine == generation) {
                dispatching = false
                pump()
            }
        }, 60)
    }

    // ---- Overlay windows ----

    private fun params(width: Int, height: Int, flags: Int) = WindowManager.LayoutParams(
        width, height, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, flags, PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= 30) {
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        } else {
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        if (Build.VERSION.SDK_INT >= 30) fitInsetsTypes = 0
    }

    private val fullScreenFlags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE

    private fun updateMarkers() {
        val wanted = active && store.showMarkers
        if (wanted && markers == null) {
            val view = ControlCanvas(ui)
            view.profile = store.active()
            view.isLit = { engine.isDown(it) }
            // Not touchable: injected and real touches pass straight through to the game.
            wm.addView(view, params(-1, -1, fullScreenFlags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE))
            markers = view
        } else if (!wanted) {
            markers?.let { wm.removeView(it) }
            markers = null
        }
    }

    private val macroPrefs by lazy { getSharedPreferences("macros", Context.MODE_PRIVATE) }

    private fun showMacros() {
        val count = macroPrefs.getInt("count", 1)
        while (macros.size > count) macros.removeAt(macros.lastIndex).hide()
        while (macros.size < count) macros += MacroButton(this, "m${macros.size + 1}")
        macros.forEach { it.show() }
    }

    private fun hideMacros() = macros.forEach { it.hide() }

    private fun changeMacroCount(delta: Int) {
        val count = (macroPrefs.getInt("count", 1) + delta).coerceIn(0, 6)
        macroPrefs.edit().putInt("count", count).apply()
        showMacros()
    }

    fun showPanel() {
        showMacros()
        if (panel == null) {
            val view = LinearLayout(ui).apply { orientation = LinearLayout.VERTICAL }
            val p = params(-2, -2, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE).apply { x = dp(8); y = dp(60) }
            panel = view
            panelParams = p
            wm.addView(view, p)
        }
        buildPanel()
    }

    private fun removePanel() {
        hideMacros()
        panel?.let { wm.removeView(it) }
        panel = null
        expanded = false
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildPanel() {
        val view = panel ?: return
        view.removeAllViews()
        val color = if (active) Neon.GREEN else Neon.PURPLE
        val bubble = ui.text(if (active) "▶ TP" else "Ⅱ TP", 13f, color, true).apply {
            gravity = Gravity.CENTER
            background = ui.box(alpha(Neon.BG, .8f), color, 24)
        }
        var startX = 0f
        var startY = 0f
        var originX = 0
        var originY = 0
        var moved = false
        bubble.setOnTouchListener { _, e ->
            val p = panelParams ?: return@setOnTouchListener false
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = e.rawX; startY = e.rawY; originX = p.x; originY = p.y; moved = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - startX
                    val dy = e.rawY - startY
                    if (abs(dx) + abs(dy) > dp(8)) moved = true
                    if (moved) {
                        p.x = originX + dx.toInt()
                        p.y = originY + dy.toInt()
                        wm.updateViewLayout(view, p)
                    }
                }
                MotionEvent.ACTION_UP -> if (!moved) { expanded = !expanded; buildPanel() }
            }
            true
        }
        view.addView(bubble, LinearLayout.LayoutParams(dp(56), dp(48)))
        if (!expanded) return

        val menu = ui.card(
            ui.text(store.active().name, 13f, Neon.GREEN, true),
            ui.button(if (active) "Pause" else "Start mapping") { expanded = false; setActive(!active) },
            ui.button("Edit layout", Neon.PURPLE) { openEditor() },
            ui.button("Next profile", Neon.PURPLE) { nextProfile() },
            ui.button(if (store.showMarkers) "Hide markers" else "Show markers", Neon.PURPLE) {
                store.showMarkers = !store.showMarkers
                updateMarkers()
                buildPanel()
            },
            ui.button("Add macro", Neon.PURPLE) { changeMacroCount(1) },
            ui.button("Remove macro", Neon.PURPLE) { changeMacroCount(-1) },
            ui.button("Close panel", Neon.DANGER) {
                setActive(false)
                store.showPanel = false
                removePanel()
            }
        )
        view.addView(menu, LinearLayout.LayoutParams(dp(190), -2))
        menu.alpha = 0f
        menu.animate().alpha(1f).setDuration(150).start()
    }

    private fun nextProfile() {
        val all = store.profiles()
        val index = all.indexOfFirst { it.id == store.activeId }
        store.activeId = all[(index + 1) % all.size].id
        refresh()
        Toast.makeText(this, "Profile: ${store.active().name}", Toast.LENGTH_SHORT).show()
    }

    fun openEditor() {
        if (editor != null) return
        setActive(false)
        expanded = false
        buildPanel()
        val draft: Profile = store.active().deepCopy()
        val view = Editor(ui, draft, { store.newId() }, { keyCapture = it }) { saved ->
            if (saved != null) store.save(saved)
            closeEditor()
            refresh()
        }
        panel?.visibility = View.GONE
        hideMacros()
        wm.addView(view, params(-1, -1, fullScreenFlags))
        editor = view
        updateMotionSources()
    }

    private fun closeEditor() {
        keyCapture = null
        editor?.let { wm.removeView(it) }
        editor = null
        panel?.visibility = View.VISIBLE
        if (panel != null) showMacros()
        updateMotionSources()
    }
}!/system/bin/sh
# Free Fire MAX helper for Android 13
# Run from an ADB shell or a Shizuku-powered shell terminal.
# This script uses only reversible, per-app Android game-mode/standby commands.
# It does NOT modify game files, inject code, bypass anti-cheat, or promise higher FPS.

PKG="com.dts.freefiremax"

usage() {
  echo "Free Fire MAX helper"
  echo "Usage: sh ffmax_helper.sh [enable|reset|status]"
  echo "  enable - request Android Performance game mode (if supported)"
  echo "           and mark the game active in app standby"
  echo "  reset  - return game mode to standard (if supported)"
  echo "  status - show package and current game-mode information"
}

has_cmd() {
  command -v "$1" >/dev/null 2>&1
}

if [ "$(id -u 2>/dev/null)" != "2000" ] && [ "$(id -u 2>/dev/null)" != "0" ]; then
  echo "Permission note: run this through ADB shell or a Shizuku shell session."
  echo "Current UID: $(id -u 2>/dev/null)"
  exit 1
fi

ACTION="${1:-status}"

case "$ACTION" in
  enable)
    echo "Checking Free Fire MAX package..."
    if ! pm path "$PKG" >/dev/null 2>&1; then
      echo "Free Fire MAX package not found: $PKG"
      echo "If your regional version uses another package ID, this script needs updating."
      exit 1
    fi

    echo "Marking the game active (supported Android versions only)..."
    am set-inactive "$PKG" false 2>/dev/null || true
    am set-standby-bucket "$PKG" active 2>/dev/null || true

    echo "Requesting Android Performance game mode..."
    if has_cmd cmd; then
      cmd game mode performance "$PKG" 2>&1
      RESULT=$?
      if [ "$RESULT" -ne 0 ]; then
        echo "Performance game mode is not supported or not exposed on this phone."
      fi
    else
      echo "'cmd game' is unavailable on this Android build."
    fi

    echo "Finished. Open Free Fire MAX normally."
    echo "Note: actual effects depend on Xiaomi/Android firmware and game-mode support."
    ;;

  reset)
    echo "Returning Free Fire MAX to Standard game mode..."
    if has_cmd cmd; then
      cmd game mode standard "$PKG" 2>&1
    else
      echo "'cmd game' is unavailable; no game-mode change was made."
    fi
    echo "The app standby state is managed by Android and will update naturally."
    ;;

  status)
    echo "Package: $PKG"
    if pm path "$PKG" >/dev/null 2>&1; then
      echo "Installed: yes"
    else
      echo "Installed: no (or package ID differs)"
    fi
    if has_cmd cmd; then
      cmd game help 2>&1 | head -n 30
    fi
    ;;

  *)
    usage
    exit 2
    ;;
esac
