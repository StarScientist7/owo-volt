package com.owo.volt

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.speech.tts.TextToSpeech
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.util.Locale

/**
 * All of OWO VOLT's decisions live here. State is kept in a file (not memory), because two
 * processes call this: the always-on service (fast, but HiOS "Hiber" may freeze it) and a fresh
 * ":poll" process started by an alarm every minute (slow, but HiOS can't freeze what was just born).
 */
object Brain {
    private const val POLL_MS = 60_000L
    const val DECIDE_MS = 20_000L      // wait this long after the charger drops (HiOS charging animation lasts ~10 s)
    private const val IN_USE_MS = 3_000L

    /** screen on/off and unlock, recorded by the service (the poll process reads them from the file) */
    fun screen(c: Context, action: String) {
        val now = System.currentTimeMillis()
        locked(c) { s -> when (action) {
            Intent.ACTION_SCREEN_ON -> { if (!s.screenOn) s.screenOnAt = now; s.screenOn = true }
            Intent.ACTION_SCREEN_OFF -> s.screenOn = false
            Intent.ACTION_USER_PRESENT -> { s.unlockAt = now; if (!s.screenOn) { s.screenOn = true; s.screenOnAt = now } }
            else -> {} }; Unit }
    }

    data class State(var plugged: Boolean? = null, var alarmed: Boolean = false, var alarmCount: Int = 0,
                     var lastAlarm: Long = 0, var lowDone: Int = 101, var hotDone: Boolean = false,
                     var unpluggedAt: Long = 0, var askedCut: Boolean = false, var lastNote: String = "",
                     // screen tracking (HiOS lights the screen on every plug/unplug, so "screen on" alone means nothing)
                     var screenOn: Boolean = false, var screenOnAt: Long = 0, var unlockAt: Long = 0,
                     var pendingCut: Boolean = false)

    // ---------- state file (cross-process lock) ----------
    private fun <T> locked(c: Context, f: (State) -> T): T {
        val file = File(c.filesDir, "state.json")
        RandomAccessFile(File(c.filesDir, "state.lock"), "rw").channel.use { ch ->
            ch.lock().use {
                val s = load(file); val r = f(s); save(file, s); return r
            }
        }
    }

    private fun load(f: File): State = try {
        val j = JSONObject(f.readText())
        State(if (j.has("plugged")) j.getBoolean("plugged") else null, j.optBoolean("alarmed"), j.optInt("alarmCount"),
            j.optLong("lastAlarm"), j.optInt("lowDone", 101), j.optBoolean("hotDone"), j.optLong("unpluggedAt"),
            j.optBoolean("askedCut"), j.optString("lastNote"), j.optBoolean("screenOn"), j.optLong("screenOnAt"),
            j.optLong("unlockAt"), j.optBoolean("pendingCut"))
    } catch (_: Exception) { State() }

    private fun save(f: File, s: State) = f.writeText(JSONObject().apply {
        s.plugged?.let { put("plugged", it) }; put("alarmed", s.alarmed); put("alarmCount", s.alarmCount)
        put("lastAlarm", s.lastAlarm); put("lowDone", s.lowDone); put("hotDone", s.hotDone)
        put("unpluggedAt", s.unpluggedAt); put("askedCut", s.askedCut); put("lastNote", s.lastNote)
        put("screenOn", s.screenOn); put("screenOnAt", s.screenOnAt); put("unlockAt", s.unlockAt); put("pendingCut", s.pendingCut)
    }.toString())

    // ---------- what to say / show (collected, then done outside the lock) ----------
    class Out { val speech = mutableListOf<Pair<String, List<String>?>>(); var buzz = false
        /** a power-cut decision is pending: look again in this many ms */
        var recheckMs: Long? = null
        val notes = mutableListOf<() -> Unit>() }

    /** Look at the battery right now and react. Safe to call from both processes, any number of times. */
    fun tick(c: Context): Out {
        val out = Out()
        val b = Volt.read(c, c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))) ?: return out
        val now = System.currentTimeMillis()
        locked(c) { s ->
            val was = s.plugged
            // ---- charger events ----
            if (was == false && b.plugged) {                      // plugged in / power came back
                s.alarmed = false; s.alarmCount = 0; s.lowDone = 101; s.askedCut = false; s.pendingCut = false
                cancel(c, Notes.ASK)
                if (!Theft.armed(c)) out.notes += { Notes.askTheft(c) }       // "turn on the theft alarm?"
                val start = Volt.cutStart(c)
                if (start > 0) endCut(c, start, now, out)
            }
            if (was == true && !b.plugged) {                      // charger lost
                s.unpluggedAt = now
                cancel(c, Notes.ARM_ASK)
                if (s.alarmed) cancel(c, Notes.FULL)
                // HiOS lights the screen for ~10 s on every unplug, and screen broadcasts arrive late,
                // so we don't judge now: we look again in 20 s.
                if (!Theft.armed(c)) s.pendingCut = true          // while anti-theft is armed, an unplug is its business
            }
            s.plugged = b.plugged
            // ---- the 15-second power-cut decision ----
            if (s.pendingCut && !b.plugged && now - s.unpluggedAt >= DECIDE_MS) {
                s.pendingCut = false
                val inUse = c.getSystemService(PowerManager::class.java).isInteractive || s.unlockAt >= s.unpluggedAt - IN_USE_MS
                if (inUse) { if (!s.alarmed) { s.askedCut = true; Notes.ask(c) } }     // phone in use / unlocked: you unplugged it
                else if (Volt.cutStart(c) == 0L) startCut(c, s.unpluggedAt, "auto", out)   // screen dark, nobody came: power cut
            }

            if (s.pendingCut) out.recheckMs = (DECIDE_MS - (now - s.unpluggedAt)).coerceAtLeast(0) + 500
            // ---- unplug alarm ----
            if (b.plugged && b.level >= Volt.target(c)) {
                if (!s.alarmed || (s.alarmCount < 5 && now - s.lastAlarm >= 55_000)) {
                    s.alarmed = true; s.alarmCount++; s.lastAlarm = now
                    out.speech += (if (b.level >= 100) "Battery full, 100 percent. Unplug the charger now." else "Battery at ${b.level} percent. Unplug the charger now.") to
                        listOf(if (b.level >= 100) "full_100" else "full_${b.level}")
                    out.buzz = true; out.notes += { Notes.full(c, b.level) }
                }
            }
            // ---- low battery ----
            if (!b.plugged && Volt.lowWarn(c)) for (lv in listOf(10, 20)) if (b.level <= lv && s.lowDone > lv) {
                s.lowDone = lv; out.speech += "Battery low. ${b.level} percent left." to listOf("low_${b.level}"); out.buzz = true; break }
            // ---- hot ----
            if (b.tempC >= Volt.HOT_C && !s.hotDone) {
                s.hotDone = true
                out.speech += "Warning. Battery is hot, ${b.tempC.toInt()} degrees.${if (b.plugged) " Consider unplugging." else ""}" to
                    (listOf("hot_${b.tempC.toInt()}") + if (b.plugged) listOf("hot_unplug") else emptyList())
                out.notes += { Notes.hot(c, b.tempC, b.plugged) }
            } else if (b.tempC < Volt.HOT_C - 4) s.hotDone = false

            // ---- status line ----
            val txt = "${b.level}%% · ${if (b.plugged) "charging" else "on battery"} · %.1f°C".format(b.tempC) +
                (Volt.cutStart(c).takeIf { it > 0 }?.let { " · ⚡ power off ${Volt.dur(now - it)}" } ?: "")
            if (txt != s.lastNote) { s.lastNote = txt; out.notes += { Notes.status(c, txt) } }
        }
        return out
    }

    /** user tapped a notification button */
    fun action(c: Context, act: String): Out {
        val out = Out(); val now = System.currentTimeMillis()
        locked(c) { s ->
            when (act) {
                Notes.ACT_STOP_ALARM -> { s.alarmCount = 99; cancel(c, Notes.FULL) }
                Notes.ACT_YES_CUT -> { cancel(c, Notes.ASK); if (Volt.cutStart(c) == 0L && s.plugged == false)
                    startCut(c, s.unpluggedAt.takeIf { it > 0 } ?: now, "manual", out); Unit }
                Notes.ACT_NO_CUT -> cancel(c, Notes.ASK)
                Notes.ACT_NO_ARM -> cancel(c, Notes.ARM_ASK)
                Notes.ACT_END_CUT -> { Volt.cutStart(c).takeIf { it > 0 }?.let { endCut(c, it, now, out, spoken = false) } }
                else -> {}
            }
            Unit
        }
        return out
    }

    private fun startCut(c: Context, start: Long, how: String, out: Out) {
        Volt.setCut(c, start, how)
        out.speech += "Power is off. I'm timing the outage." to listOf("cut_off"); out.buzz = true
        out.notes += { Notes.cut(c, start) }
    }

    private fun endCut(c: Context, start: Long, end: Long, out: Out, spoken: Boolean = true) {
        Volt.addCut(c, start, end, Volt.cutHow(c)); Volt.setCut(c, 0)
        cancel(c, Notes.CUT)
        if (spoken) out.speech += "Power is back, after ${Volt.spoken(end - start)}." to Voice.duration(end - start)?.let { listOf("back") + it }
        out.notes += { Notes.back(c, start, end) }
    }

    private fun cancel(c: Context, id: Int) = c.getSystemService(NotificationManager::class.java).cancel(id)

    // ---------- doing it ----------
    /** speak + buzz + notify. onDone runs when Voice has finished (or straight away if silent). */
    fun perform(c: Context, out: Out, voice: Voice, tts: () -> TextToSpeech?, onDone: () -> Unit) {
        out.notes.forEach { it() }
        if (out.buzz) c.getSystemService(Vibrator::class.java)?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 400, 200, 400), -1))
        val lines = if (Volt.voice(c)) out.speech else emptyList()
        if (lines.isEmpty()) { onDone(); return }
        var waiting = 0
        for ((text, keys) in lines) {
            if (keys != null && voice.has(keys)) { waiting++; voice.say(keys) }
            else tts()?.speak(text, TextToSpeech.QUEUE_ADD, null, "v")
        }
        if (waiting > 0) voice.onIdle = onDone else onDone()
    }

    // ---------- the every-minute alarm ----------
    fun schedule(c: Context) {
        val am = c.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(c, 7, Intent(c, PollReceiver::class.java).setAction(PollReceiver.TICK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val at = SystemClock.elapsedRealtime() + POLL_MS
        if (am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi)
        else am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi)
    }
}

/** Runs in its own short-lived ":poll" process (see manifest), then ends itself. */
class PollReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        Brain.schedule(c)                                  // next minute, whatever happens below
        val pending = goAsync()
        val voice = Voice(c)
        var tts: TextToSpeech? = null
        val out = if (i.action == TICK) Brain.tick(c) else Brain.action(c, i.action ?: "")
        val needTts = Volt.voice(c) && out.speech.any { (_, k) -> k == null || !voice.has(k) }
        val finish = {
            tts?.shutdown(); pending.finish()
            // end this process so the next alarm starts a fresh one HiOS hasn't frozen
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ Process.killProcess(Process.myPid()) }, 300)
        }
        if (!needTts) Brain.perform(c, out, voice, { null }) { finish() }
        else tts = TextToSpeech(c) { st ->
            if (st == TextToSpeech.SUCCESS) tts?.language = Locale.US
            Brain.perform(c, out, voice, { tts }) {
                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ finish() }, 6000) }
        }
    }
    companion object { const val TICK = "com.owo.volt.TICK" }
}
