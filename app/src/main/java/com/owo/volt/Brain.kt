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
    const val ASK_MS = 5 * 60_000L      // no answer in 5 minutes = decided automatically

    // ---------- off the screen's thread ----------
    /** the one thread that changes the state files: a slow disk, or the other process holding the lock, must never freeze the app */
    private val io = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "volt-brain").apply { isDaemon = true } }
    private val ui by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }
    private val ticking = java.util.concurrent.atomic.AtomicBoolean()

    /** [job] in the background, then [then] with its answer on the main thread */
    fun work(job: () -> Out, then: (Out) -> Unit) = io.execute {
        val out = try { job() } catch (e: java.io.IOException) { android.util.Log.e("OwoVolt", "state", e); Out() }
        ui.post { then(out) }
    }
    /** a tick reads the battery itself, so one that is still waiting its turn speaks for all that come meanwhile */
    fun tickSoon(c: Context, then: (Out) -> Unit) { if (ticking.compareAndSet(false, true)) work({ ticking.set(false); tick(c) }, then) }

    /** screen on/off and unlock, recorded by the service (the poll process reads them from the file) */
    fun screen(c: Context, action: String) {
        val now = System.currentTimeMillis()
        work({ locked(c) { s -> when (action) {
            Intent.ACTION_SCREEN_ON -> { if (!s.screenOn) s.screenOnAt = now; s.screenOn = true }
            Intent.ACTION_SCREEN_OFF -> s.screenOn = false
            Intent.ACTION_USER_PRESENT -> { s.unlockAt = now; if (!s.screenOn) { s.screenOn = true; s.screenOnAt = now } }
            else -> {} }; Unit }; Out() }) {}
    }

    data class State(var plugged: Boolean? = null, var alarmed: Boolean = false, var alarmCount: Int = 0,
                     var lastAlarm: Long = 0, var lowDone: Int = 101, var hotDone: Boolean = false,
                     var unpluggedAt: Long = 0, var askedCut: Boolean = false, var lastNote: String = "",
                     // screen tracking (HiOS lights the screen on every plug/unplug, so "screen on" alone means nothing)
                     var screenOn: Boolean = false, var screenOnAt: Long = 0, var unlockAt: Long = 0,
                     var pendingCut: Boolean = false, var askStart: Long = 0, var askEnd: Long = 0,
                     var askAt: Long = 0, var askAlarm: Boolean = false)

    // ---------- state file (cross-process lock) ----------
    private const val WAIT_MS = 4_000L
    /** change the state, one process at a time. Gives up after [WAIT_MS]: the phone may have frozen the other process with the lock in its hand */
    private fun locked(c: Context, f: (State) -> Unit) {
        val file = File(c.filesDir, "state.json"); val until = SystemClock.elapsedRealtime() + WAIT_MS
        RandomAccessFile(File(c.filesDir, "state.lock"), "rw").channel.use { ch ->
            var lock = ch.tryLock()
            while (lock == null) { if (SystemClock.elapsedRealtime() > until) throw java.io.IOException("state is busy"); Thread.sleep(50); lock = ch.tryLock() }
            lock.use { val s = load(file); val was = s.copy(); f(s); if (s != was) save(file, s) }
        }
    }
    /** just look, no lock: the file is swapped whole, so it is never half written */
    fun peek(c: Context): State = load(File(c.filesDir, "state.json"))

    private fun load(f: File): State = try {
        val j = JSONObject(f.readText())
        State(if (j.has("plugged")) j.getBoolean("plugged") else null, j.optBoolean("alarmed"), j.optInt("alarmCount"),
            j.optLong("lastAlarm"), j.optInt("lowDone", 101), j.optBoolean("hotDone"), j.optLong("unpluggedAt"),
            j.optBoolean("askedCut"), j.optString("lastNote"), j.optBoolean("screenOn"), j.optLong("screenOnAt"),
            j.optLong("unlockAt"), j.optBoolean("pendingCut"), j.optLong("askStart"), j.optLong("askEnd"),
            j.optLong("askAt"), j.optBoolean("askAlarm"))
    } catch (_: Exception) { State() }

    private fun save(f: File, s: State) = Volt.writeAtomic(f, JSONObject().apply {
        s.plugged?.let { put("plugged", it) }; put("alarmed", s.alarmed); put("alarmCount", s.alarmCount)
        put("lastAlarm", s.lastAlarm); put("lowDone", s.lowDone); put("hotDone", s.hotDone)
        put("unpluggedAt", s.unpluggedAt); put("askedCut", s.askedCut); put("lastNote", s.lastNote)
        put("screenOn", s.screenOn); put("screenOnAt", s.screenOnAt); put("unlockAt", s.unlockAt); put("pendingCut", s.pendingCut)
        put("askStart", s.askStart); put("askEnd", s.askEnd); put("askAt", s.askAt); put("askAlarm", s.askAlarm)
    }.toString())

    // ---------- what to say / show (collected, then done outside the lock) ----------
    class Out { val speech = mutableListOf<Pair<String, List<String>?>>(); var buzz = false
        /** a power-cut decision is pending: look again in this many ms */
        var recheckMs: Long? = null
        val notes = mutableListOf<() -> Unit>() }

    /** Look at the battery right now and react. Safe to call from both processes, any number of times, never on the main thread. */
    fun tick(c: Context): Out {
        val out = Out()
        val b = Volt.read(c, c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))) ?: return out
        val now = System.currentTimeMillis()
        locked(c) { s ->
            val was = s.plugged
            // ---- charger events ----
            if (was == false && b.plugged) {                      // plugged in / power came back
                s.alarmed = false; s.alarmCount = 0; s.lowDone = 101; s.askedCut = false; s.pendingCut = false
                if (s.askStart > 0 && s.askEnd == 0L && Volt.cutStart(c) == 0L) {
                    s.askEnd = now; s.askAt = now; val a = s.askStart; val al = s.askAlarm
                    out.notes += { Notes.askAfter(c, a, now, al) }
                }
                if (!Theft.armed(c)) out.notes += { Notes.askTheft(c) }       // "turn on the theft alarm?"
                val start = Volt.cutStart(c)
                if (start > 0) endCut(c, start, now, out)
            }
            if (was == true && !b.plugged) {                      // charger lost
                s.unpluggedAt = now
                cancel(c, Notes.ARM_ASK)
                if (s.alarmed) cancel(c, Notes.FULL)
                // never guess (pulling the plug at 100% with the screen off looked like a cut): always ask.
                // while anti-theft is armed, an unplug is its business.
                // STAR: never time an outage when the battery was already full (100%) — that's you unplugging.
                if (!Theft.armed(c) && Volt.cutStart(c) == 0L && b.level < 100) {
                    // unplugged after the "battery full" alarm = almost surely you, not the mains
                    s.askStart = now; s.askEnd = 0; s.askAt = now; s.askAlarm = s.alarmed
                    val al = s.askAlarm
                    out.notes += { Notes.ask(c, now, al) }
                }
            }
            s.plugged = b.plugged
            // ---- unanswered for 5 minutes: decide automatically ----
            if (s.askStart > 0 && now - s.askAt >= ASK_MS) {
                cancel(c, Notes.ASK)
                if (!s.askAlarm) {
                    if (s.askEnd > 0) {                                     // power already back: log it after the fact
                        Volt.addCut(c, s.askStart, s.askEnd, "auto")
                        val st = s.askStart; val e = s.askEnd; out.notes += { Notes.back(c, st, e) }
                    } else if (Volt.cutStart(c) == 0L && !b.plugged) startCut(c, s.askStart, "auto", out)
                }
                s.askStart = 0; s.askEnd = 0
            }
            if (s.askStart > 0) out.recheckMs = (ASK_MS - (now - s.askAt)).coerceAtLeast(0) + 500
            // ---- unplug alarm ----
            if (b.plugged && b.level >= Volt.target(c)) {
                if (!s.alarmed || (s.alarmCount < 5 && now - s.lastAlarm >= 55_000)) {
                    s.alarmed = true; s.alarmCount++; s.lastAlarm = now
                    out.speech += (if (b.level >= 100) "Battery full, 100 percent. Unplug the charger now." else "Battery at ${b.level} percent. Unplug the charger now.") to
                        listOf(if (b.level >= 100) "full_100" else "full_${b.level}")
                    out.buzz = true; out.notes += { Notes.full(c, b.level) }
                }
            }
            // ---- battery health / wear (Volt features #1, #2, #5) ----
            try { Health.sample(c, b) } catch (_: Exception) {}
            if (b.plugged && b.level >= 100 && Health.wearDue(c)) out.notes += { Notes.wear(c) }
            // ---- power cut: battery time left (Volt feature #4) ----
            val cs = Volt.cutStart(c)
            var cutLeft: Int? = null
            if (cs > 0 && !b.plugged) {
                Health.cutSaw(c, b, cs); cutLeft = Health.leftInCut(c, b, cs)
                for (lv in listOf(50, 30)) if (b.level <= lv && b.level > 20 && Health.read(c).optInt("cutLvl") > lv && Health.cutSay(c, lv)) {   // only levels crossed during the cut
                    val left = cutLeft
                    out.speech += ("Power still off. Battery at ${b.level} percent." + (left?.let { " " + Health.leftText(it) } ?: "")) to
                        (listOf("cutlvl_${b.level}") + (left?.let { Health.leftKeys(it) } ?: emptyList())); break }
            }
            // ---- low battery ----
            if (!b.plugged && Volt.lowWarn(c)) for (lv in listOf(10, 20)) if (b.level <= lv && s.lowDone > lv) {
                val left = cutLeft
                s.lowDone = lv; out.speech += ("Battery low. ${b.level} percent left." + (left?.let { " " + Health.leftText(it) } ?: "")) to
                    (listOf("low_${b.level}") + (left?.let { Health.leftKeys(it) } ?: emptyList())); out.buzz = true; break }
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
                Notes.ACT_YES_CUT -> {
                    cancel(c, Notes.ASK)
                    val start = s.askStart.takeIf { it > 0 } ?: s.unpluggedAt.takeIf { it > 0 } ?: now
                    when {
                        s.askEnd > 0 -> {                                   // power already came back: log it after the fact
                            Volt.addCut(c, start, s.askEnd, "manual")
                            val e = s.askEnd; out.notes += { Notes.back(c, start, e) }
                        }
                        Volt.cutStart(c) == 0L && s.plugged == false -> startCut(c, start, "manual", out)
                    }
                    s.askStart = 0; s.askEnd = 0
                }
                Notes.ACT_NO_CUT -> { cancel(c, Notes.ASK); s.askStart = 0; s.askEnd = 0 }
                Notes.ACT_NO_ARM -> cancel(c, Notes.ARM_ASK)
                Notes.ACT_END_CUT -> { Volt.cutStart(c).takeIf { it > 0 }?.let { endCut(c, it, now, out, spoken = false) } }
                else -> {}
            }
        }
        return out
    }

    /** the open "was that a power cut?" question for the app screen: (start, end or 0), or null */
    data class Question(val start: Long, val end: Long, val deadline: Long, val afterAlarm: Boolean)
    fun pendingQuestion(c: Context): Question? = peek(c).let { s ->
        if (s.askStart > 0) Question(s.askStart, s.askEnd, s.askAt + ASK_MS, s.askAlarm) else null }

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
        if (android.os.Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi)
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
        Brain.work({ if (i.action == TICK) Brain.tick(c) else Brain.action(c, i.action ?: "") }) { out ->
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
    }
    companion object { const val TICK = "com.owo.volt.TICK" }
}
