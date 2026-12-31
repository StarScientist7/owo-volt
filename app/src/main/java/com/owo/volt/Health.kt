package com.owo.volt

// VOLT 5 (STAR, 2026-12-23): real battery health, "full in X min", charge cycles + time at 100%,
// and battery time left during a power cut. Kept in files/health.json (the ":poll" process writes it too).
import android.content.Context
import android.os.BatteryManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

object Health {
    private fun f(c: Context) = File(c.filesDir, "health.json")
    private val lock = Any()
    private fun <T> edit(c: Context, block: (JSONObject) -> T): T = synchronized(lock) {
        val j = try { JSONObject(f(c).readText()) } catch (_: Exception) { JSONObject() }
        val r = block(j); try { Volt.writeAtomic(f(c), j.toString()) } catch (_: Exception) {}; r
    }
    /** no lock: the file is swapped whole, and the screen must not wait for a save */
    fun read(c: Context): JSONObject = try { JSONObject(f(c).readText()) } catch (_: Exception) { JSONObject() }

    /** what the battery was built to hold, from Android's power profile (null when the phone hides it) */
    private var built: Int? = null                 // read once: it never changes, and the screen asks at every battery update
    fun design(c: Context): Int? = built ?: try {
        val cls = Class.forName("com.android.internal.os.PowerProfile")
        val pp = cls.getConstructor(Context::class.java).newInstance(c)
        (cls.getMethod("getBatteryCapacity").invoke(pp) as Double).toInt().takeIf { it in 500..30000 }.also { built = it }
    } catch (_: Exception) { null }
    /** charge in the battery right now, mAh (null when the phone doesn't say) */
    fun charge(c: Context): Int? = (c.getSystemService(Context.BATTERY_SERVICE) as BatteryManager).getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER)
        .takeIf { it > 0 && it != Int.MIN_VALUE }?.let { if (it > 100_000) it / 1000 else it }   // most phones say µAh

    /** called every minute and at every battery update (Brain.tick); some phones send one every second, so nothing new = nothing written */
    fun sample(c: Context, b: Volt.Batt) {
        val z = read(c).optJSONArray("hist")?.let { it.optJSONArray(it.length() - 1) }
        if (z != null && System.currentTimeMillis() - z.getLong(0) in 0 until 50_000 && z.getInt(1) == b.level && (z.getInt(2) == 1) == b.plugged) return
        take(c, b)
    }
    private fun take(c: Context, b: Volt.Batt) = edit(c) { j ->
        val now = System.currentTimeMillis()
        // capacity: charge ÷ level, averaged slowly; only mid-range levels (ends are fuzzy)
        val q = charge(c)
        if (q != null && b.level in 20..95) {
            val est = q * 100f / b.level
            val d = design(c)
            if (d == null || est in d * 0.4f..d * 1.3f) {
                val n = j.optInt("n"); val cap = j.optDouble("cap", est.toDouble())
                j.put("cap", if (n == 0) est.toDouble() else cap + (est - cap) / minOf(n + 1, 60)); j.put("n", n + 1)
            }
        }
        // cycles: every 100% charged counts as one
        val last = j.optInt("last", -1)
        if (b.plugged && last in 0 until b.level) j.put("gained", j.optInt("gained") + (b.level - last))
        j.put("last", b.level)
        // levels over the last 20 minutes (for "full in" and "time left")
        val h = j.optJSONArray("hist") ?: JSONArray()
        val keep = JSONArray(); for (i in 0 until h.length()) { val e = h.getJSONArray(i); if (now - e.getLong(0) < 20 * 60_000) keep.put(e) }
        keep.put(JSONArray().put(now).put(b.level).put(if (b.plugged) 1 else 0)); j.put("hist", keep)
        // time at 100% this charge
        if (b.plugged && b.level >= 100) { if (j.optLong("fullSince") == 0L) j.put("fullSince", now) } else { j.put("fullSince", 0L); j.put("wearSaid", false) }
        Unit
    }
    fun cycles(c: Context) = read(c).optInt("gained") / 100f
    /** (measured mAh, design mAh) */
    fun capacity(c: Context): Pair<Int?, Int?> = read(c).let { j -> (if (j.optInt("n") >= 5) j.optDouble("cap").toInt() else null) to design(c) }

    /** minutes until the battery reaches [target], null when unknown */
    fun fullIn(c: Context, b: Volt.Batt, target: Int): Int? {
        if (!b.plugged || b.level >= target) return null
        val cap = capacity(c).let { it.first ?: it.second }
        val q = charge(c); val mA = b.mA?.let { kotlin.math.abs(it) }
        if (cap != null && q != null && mA != null && mA > 50) {
            val m = ((cap * target / 100f - q) / mA * 60f * (if (target > 85) 1.15f else 1f)).toInt()
            if (m in 1..1440) return m
        }
        return rate(c, true)?.let { r -> ((target - b.level) / r).toInt().takeIf { it in 1..1440 } }
    }
    /** % per minute over the last 20 min (charging = rising, else falling); null when too little data */
    private fun rate(c: Context, charging: Boolean): Float? {
        val h = read(c).optJSONArray("hist") ?: return null
        val pts = (0 until h.length()).map { h.getJSONArray(it) }.filter { (it.getInt(2) == 1) == charging }
        if (pts.size < 5) return null
        val a = pts.first(); val z = pts.last(); val mins = (z.getLong(0) - a.getLong(0)) / 60000f
        val d = if (charging) z.getInt(1) - a.getInt(1) else a.getInt(1) - z.getInt(1)
        return if (mins >= 8 && d >= 1) d / mins else null
    }

    /** during a power cut: minutes of battery left at the rate since the cut began */
    fun leftInCut(c: Context, b: Volt.Batt, cutStart: Long): Int? {
        val j = read(c)
        if (j.optLong("cutKey") != cutStart) return null
        val mins = (System.currentTimeMillis() - j.optLong("cutAt")) / 60000f
        val drop = j.optInt("cutLvl") - b.level
        if (mins < 20 || drop < 2) return null
        return (b.level / (drop / mins)).toInt().coerceIn(1, 60 * 72)
    }
    /** remember the level when this cut began; returns levels already announced in this cut */
    fun cutSaw(c: Context, b: Volt.Batt, cutStart: Long) = if (read(c).optLong("cutKey") == cutStart) Unit else edit(c) { j ->
        if (j.optLong("cutKey") != cutStart) { j.put("cutKey", cutStart); j.put("cutLvl", b.level); j.put("cutAt", System.currentTimeMillis()); j.put("cutSaid", JSONArray()) }
        Unit
    }
    fun cutSay(c: Context, lv: Int): Boolean = edit(c) { j ->
        val s = j.optJSONArray("cutSaid") ?: JSONArray()
        if ((0 until s.length()).any { s.getInt(it) == lv }) false else { s.put(lv); j.put("cutSaid", s); true }
    }
    /** true once per charge after 2 h at 100% */
    fun wearDue(c: Context): Boolean {
        val j = read(c); val fs = j.optLong("fullSince")
        if (fs <= 0 || System.currentTimeMillis() - fs <= 2 * 3600_000L || j.optBoolean("wearSaid")) return false
        edit(c) { it.put("wearSaid", true) }; return true
    }

    /** "About 3 hours left." clips */
    fun leftKeys(m: Int): List<String> = when {
        m < 10 -> listOf("left_lt10")
        m < 60 -> listOf("left_m_${(m / 10) * 10}")
        else -> listOf("left_h_${((m + 30) / 60).coerceAtMost(30)}")
    }
    fun leftText(m: Int) = when { m < 10 -> "Less than 10 minutes left."; m < 60 -> "About ${(m / 10) * 10} minutes left."
        else -> ((m + 30) / 60).coerceAtMost(30).let { "About $it hour${if (it == 1) "" else "s"} left." } }
}
