package com.touchpanda.pro.data

import android.content.Context
import com.touchpanda.pro.core.Control
import com.touchpanda.pro.core.ControlType
import com.touchpanda.pro.core.PressMode
import com.touchpanda.pro.core.Profile
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Profiles and settings, kept in private app storage. Every read returns a fresh copy. */
class Store(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("touchpanda", Context.MODE_PRIVATE)

    var showMarkers: Boolean
        get() = prefs.getBoolean("markers", true)
        set(v) = prefs.edit().putBoolean("markers", v).apply()

    var showPanel: Boolean
        get() = prefs.getBoolean("panel", false)
        set(v) = prefs.edit().putBoolean("panel", v).apply()

    var captureSticks: Boolean
        get() = prefs.getBoolean("sticks", true)
        set(v) = prefs.edit().putBoolean("sticks", v).apply()

    var captureMouse: Boolean
        get() = prefs.getBoolean("mouse", false)
        set(v) = prefs.edit().putBoolean("mouse", v).apply()

    /** Android key code that starts/pauses mapping. Default: F8 (138). */
    var pauseKey: Int
        get() = prefs.getInt("pauseKey", 138)
        set(v) = prefs.edit().putInt("pauseKey", v).apply()

    var disclosureAccepted: Boolean
        get() = prefs.getBoolean("disclosure", false)
        set(v) = prefs.edit().putBoolean("disclosure", v).apply()

    var activeId: String
        get() = prefs.getString("active", "") ?: ""
        set(v) = prefs.edit().putString("active", v).apply()

    fun profiles(): MutableList<Profile> {
        val list = runCatching {
            val array = JSONArray(prefs.getString("profiles", "[]"))
            MutableList(array.length()) { fromJson(array.getJSONObject(it)) }
        }.getOrElse { mutableListOf() }
        if (list.isEmpty()) {
            list += Profile.default(newId(), "Default (FPS)")
            write(list)
        }
        return list
    }

    fun active(): Profile {
        val all = profiles()
        return all.firstOrNull { it.id == activeId } ?: all.first().also { activeId = it.id }
    }

    fun save(profile: Profile) {
        val all = profiles()
        val index = all.indexOfFirst { it.id == profile.id }
        if (index >= 0) all[index] = profile else all += profile
        write(all)
    }

    fun delete(id: String) {
        write(profiles().filter { it.id != id })
        if (activeId == id) activeId = ""
    }

    fun newId(): String = UUID.randomUUID().toString()

    private fun write(list: List<Profile>) {
        val array = JSONArray()
        list.forEach { array.put(toJson(it)) }
        prefs.edit().putString("profiles", array.toString()).apply()
    }

    private fun toJson(p: Profile) = JSONObject()
        .put("id", p.id).put("name", p.name)
        .put("sensitivity", p.sensitivity.toDouble()).put("deadZone", p.deadZone.toDouble())
        .put("controls", JSONArray().also { array ->
            p.controls.forEach { c ->
                array.put(JSONObject()
                    .put("id", c.id).put("type", c.type.name).put("label", c.label)
                    .put("lx", c.lx.toDouble()).put("ly", c.ly.toDouble())
                    .put("px", c.px.toDouble()).put("py", c.py.toDouble())
                    .put("size", c.size).put("opacity", c.opacity.toDouble()).put("mode", c.mode.name)
                    .put("keys", JSONArray(c.keys)).put("up", JSONArray(c.up)).put("down", JSONArray(c.down))
                    .put("left", JSONArray(c.left)).put("right", JSONArray(c.right)))
            }
        })

    private fun ints(o: JSONObject, name: String): List<Int> {
        val a = o.optJSONArray(name) ?: return emptyList()
        return List(a.length()) { a.getInt(it) }
    }

    private fun fromJson(o: JSONObject): Profile {
        val p = Profile(o.getString("id"), o.getString("name"),
            o.optDouble("sensitivity", 1.0).toFloat(), o.optDouble("deadZone", 0.15).toFloat())
        val array = o.getJSONArray("controls")
        for (i in 0 until array.length()) {
            val c = array.getJSONObject(i)
            val type = ControlType.valueOf(c.getString("type"))
            p.controls += Control(c.getString("id"), type, c.optString("label", type.label),
                c.getDouble("lx").toFloat(), c.getDouble("ly").toFloat(),
                c.getDouble("px").toFloat(), c.getDouble("py").toFloat(),
                c.getInt("size"), c.getDouble("opacity").toFloat(), PressMode.valueOf(c.getString("mode")),
                ints(c, "keys"), ints(c, "up"), ints(c, "down"), ints(c, "left"), ints(c, "right"))
        }
        return p
    }
}
