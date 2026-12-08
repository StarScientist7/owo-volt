package com.owo.volt

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Back up & restore: one small JSON file (.owo) the user saves wherever they like (Downloads, Drive...).
 * Holds your alert levels, voice choice and power-cut history. No accounts, no OWO servers; PINs, keys, pairings and per-install state are never included.
 */
object Backup {
    const val APP = "owo-volt"
    const val WHAT = "your alert levels, voice choice and power-cut history"
    /** prefs file -> the keys that travel (null = all of them) */
    private val PREFS: Map<String, Set<String>?> = mapOf("volt" to setOf("low", "target", "voice"))
    private val FILES: List<String> = listOf("outages.tsv")
    private fun sp(c: Context, name: String): SharedPreferences = c.getSharedPreferences(name, Context.MODE_PRIVATE)

    fun fileName() = "$APP-backup-${SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())}.owo"

    fun export(c: Context): String {
        val prefs = JSONObject()
        for ((name, keep) in PREFS) {
            val o = JSONObject()
            for ((k, v) in sp(c, name).all) {
                if (keep != null && k !in keep) continue
                val t = when (v) {
                    is String -> JSONArray().put("s").put(v); is Boolean -> JSONArray().put("b").put(v)
                    is Int -> JSONArray().put("i").put(v); is Long -> JSONArray().put("l").put(v)
                    is Float -> JSONArray().put("f").put(v.toDouble())
                    is Set<*> -> JSONArray().put("ss").put(JSONArray(v.map { it.toString() }))
                    else -> null
                } ?: continue
                o.put(k, t)
            }
            prefs.put(name, o)
        }
        val files = JSONObject()
        for (f in FILES) File(c.filesDir, f).takeIf { it.exists() }?.let { files.put(f, it.readText()) }
        return JSONObject().put("owo", "backup").put("app", APP).put("v", Updater.current(c))
            .put("t", System.currentTimeMillis()).put("prefs", prefs).put("files", files).toString(1)
    }

    /** null when it worked, else what went wrong in plain words; nothing changes unless the file is right */
    fun restore(c: Context, text: String): String? {
        val j = try { JSONObject(text) } catch (_: Exception) { return "That file isn't an OWO backup." }
        if (j.optString("owo") != "backup") return "That file isn't an OWO backup."
        if (j.optString("app") != APP) return "That's a backup from ${j.optString("app").replace("owo-", "OWO ")}, not this app."
        val prefs = j.optJSONObject("prefs") ?: JSONObject(); val files = j.optJSONObject("files") ?: JSONObject()
        
        for ((name, keep) in PREFS) {
            val o = prefs.optJSONObject(name) ?: continue
            val p = sp(c, name); val e = p.edit()
            for (k in p.all.keys) if (keep == null || k in keep) e.remove(k)          // the backup replaces what travels; the rest stays
            for (k in o.keys()) {
                if (keep != null && k !in keep) continue
                val a = o.optJSONArray(k) ?: continue
                when (a.optString(0)) {
                    "s" -> e.putString(k, a.optString(1)); "b" -> e.putBoolean(k, a.optBoolean(1))
                    "i" -> e.putInt(k, a.optInt(1)); "l" -> e.putLong(k, a.optLong(1)); "f" -> e.putFloat(k, a.optDouble(1).toFloat())
                    "ss" -> { val s = a.optJSONArray(1) ?: JSONArray(); e.putStringSet(k, (0 until s.length()).map { s.optString(it) }.toSet()) }
                }
            }
            e.commit()
        }
        for (f in FILES) {
            val dst = File(c.filesDir, f)
            if (!files.has(f)) { dst.delete(); continue }
            val tmp = File(c.filesDir, "$f.restore"); tmp.writeText(files.getString(f)); tmp.renameTo(dst)
        }
        
        return null
    }
}
