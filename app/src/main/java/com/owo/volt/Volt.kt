package com.owo.volt

import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Settings, battery reading and the power-cut log. */
object Volt {
    /** write to a temp file, flush to disk, then rename over the old one: a crash leaves the old or the new file, never half */
    fun writeAtomic(f: File, text: String) {
        val tmp = File(f.parentFile, "${f.name}.${android.os.Process.myPid()}.tmp")
        java.io.FileOutputStream(tmp).use { it.write(text.toByteArray()); it.fd.sync() }
        if (!tmp.renameTo(f)) { tmp.delete(); throw java.io.IOException("couldn't save ${f.name}") }
    }

    private fun p(c: Context) = c.getSharedPreferences("volt", Context.MODE_PRIVATE)

    fun target(c: Context) = p(c).getInt("target", 100)            // unplug alarm level
    fun setTarget(c: Context, v: Int) = p(c).edit().putInt("target", v.coerceIn(50, 100)).apply()
    fun voice(c: Context) = p(c).getBoolean("voice", true)
    fun setVoice(c: Context, on: Boolean) = p(c).edit().putBoolean("voice", on).apply()
    fun lowWarn(c: Context) = p(c).getBoolean("low", true)          // 20% and 10% warnings
    fun setLowWarn(c: Context, on: Boolean) = p(c).edit().putBoolean("low", on).apply()

    const val HOT_C = 45f

    // ---------- battery snapshot ----------
    data class Batt(val level: Int, val plugged: Boolean, val tempC: Float, val volts: Float,
                    val health: String, val full: Boolean, val mA: Int?)

    fun read(c: Context, i: Intent?): Batt? {
        i ?: return null
        val lvl = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1); val sc = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        if (lvl < 0) return null
        val health = when (i.getIntExtra(BatteryManager.EXTRA_HEALTH, 0)) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "GOOD"; BatteryManager.BATTERY_HEALTH_OVERHEAT -> "OVERHEAT"
            BatteryManager.BATTERY_HEALTH_DEAD -> "DEAD"; BatteryManager.BATTERY_HEALTH_COLD -> "COLD"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "OVER-VOLT"; else -> "?" }
        val now = (c.getSystemService(Context.BATTERY_SERVICE) as BatteryManager)
            .getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        // some phones report µA, some mA; anything tiny or "unknown" is hidden
        val mA = when { now == Int.MIN_VALUE || now == 0 -> null; kotlin.math.abs(now) > 20000 -> now / 1000; else -> now }
        return Batt(lvl * 100 / sc, i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0,
            i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f, i.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) / 1000f,
            health, i.getIntExtra(BatteryManager.EXTRA_STATUS, 0) == BatteryManager.BATTERY_STATUS_FULL, mA)
    }

    // ---------- power cuts ----------
    data class Cut(val start: Long, val end: Long, val how: String)   // how = auto | manual

    private fun logFile(c: Context) = File(c.filesDir, "outages.tsv")
    fun cuts(c: Context): List<Cut> = logFile(c).takeIf { it.exists() }?.readLines()?.mapNotNull { l ->
        l.split('\t').takeIf { it.size >= 3 }?.let { val s = it[0].toLongOrNull(); val e = it[1].toLongOrNull()
            if (s != null && e != null) Cut(s, e, it[2]) else null } }.orEmpty()   // a half-written line is skipped, not a crash
    fun addCut(c: Context, start: Long, end: Long, how: String) { logFile(c).appendText("$start\t$end\t$how\n"); Love.saved(c); TipJar.happy(c) }
    fun removeCut(c: Context, start: Long) {
        val f = logFile(c); if (!f.exists()) return
        writeAtomic(f, f.readLines().filterNot { it.startsWith("$start\t") }.joinToString("") { "$it\n" })
    }

    /** power is off right now since this time (0 = power is on). A file, not prefs: several processes share it. */
    private fun cutFile(c: Context) = File(c.filesDir, "cut-now.txt")
    private fun cutLine(c: Context) = try { cutFile(c).readText().trim().split('\t') } catch (_: Exception) { emptyList() }
    fun cutStart(c: Context) = cutLine(c).getOrNull(0)?.toLongOrNull() ?: 0L
    fun cutHow(c: Context) = cutLine(c).getOrNull(1) ?: "auto"
    fun setCut(c: Context, start: Long, how: String = "auto") = writeAtomic(cutFile(c), if (start > 0) "$start\t$how" else "")

    fun weekStart(): Long = Calendar.getInstance().apply {
        set(Calendar.DAY_OF_WEEK, firstDayOfWeek); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis

    fun dur(ms: Long): String { val m = ms / 60000; return if (m < 60) "$m min" else "${m / 60} h ${m % 60} min" }
    fun spoken(ms: Long): String { val m = ms / 60000; val h = m / 60; val r = m % 60
        return when { m < 1 -> "less than a minute"; h == 0L -> "$r minute${if (r == 1L) "" else "s"}"
            r == 0L -> "$h hour${if (h == 1L) "" else "s"}"
            else -> "$h hour${if (h == 1L) "" else "s"} $r minute${if (r == 1L) "" else "s"}" } }
    fun clock(t: Long): String = SimpleDateFormat("EEE HH:mm", Locale.UK).format(Date(t))
}
