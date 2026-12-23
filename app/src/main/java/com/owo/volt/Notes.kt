package com.owo.volt

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent

/** All OWO VOLT notifications. Buttons go to PollReceiver (fresh process), never the maybe-frozen service. */
object Notes {
    const val STATUS = 1; const val FULL = 2; const val CUT = 3; const val ASK = 4; const val BACK = 5; const val HOT = 6; const val THEFT = 7; const val ARM_ASK = 8
    const val ACT_STOP_ALARM = "com.owo.volt.STOP_ALARM"; const val ACT_YES_CUT = "com.owo.volt.YES_CUT"
    const val ACT_NO_CUT = "com.owo.volt.NO_CUT"; const val ACT_END_CUT = "com.owo.volt.END_CUT"
    const val ACT_NO_ARM = "com.owo.volt.NO_ARM"

    fun channels(c: Context) = c.getSystemService(NotificationManager::class.java).apply {
        createNotificationChannel(NotificationChannel("watch", "Battery watcher (always on)", NotificationManager.IMPORTANCE_MIN))
        createNotificationChannel(NotificationChannel("alarm", "Unplug & battery alarms", NotificationManager.IMPORTANCE_HIGH))
        createNotificationChannel(NotificationChannel("info", "Power cuts", NotificationManager.IMPORTANCE_DEFAULT))
    }

    private fun nm(c: Context) = c.getSystemService(NotificationManager::class.java)
    private fun openApp(c: Context) = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
    private fun btn(c: Context, label: String, act: String) = Notification.Action.Builder(null, label,
        PendingIntent.getBroadcast(c, act.hashCode(), Intent(c, PollReceiver::class.java).setAction(act), PendingIntent.FLAG_IMMUTABLE)).build()

    private fun post(c: Context, id: Int, ch: String, title: String, text: String, vararg acts: Notification.Action) {
        channels(c)
        val n = Notification.Builder(c, ch).setSmallIcon(R.drawable.ic_stat_volt).setContentTitle(title).setContentText(text)
            .setContentIntent(openApp(c)).setAutoCancel(true)
        acts.forEach { n.addAction(it) }
        nm(c).notify(id, n.build())
    }

    fun statusNote(c: Context, txt: String): Notification { channels(c)
        return Notification.Builder(c, "watch").setSmallIcon(R.drawable.ic_stat_volt).setContentTitle("OWO VOLT")
            .setContentText(txt).setOngoing(true).setContentIntent(openApp(c)).build() }
    /** WEAR TIP (Volt feature #5): once per charge after 2 h at 100% */
    fun wear(c: Context) = post(c, FULL, "info", "🔋 At 100% for 2 hours", "Unplugging now helps your battery last longer. Most wear happens while it sits full and warm.")
    fun status(c: Context, txt: String) = nm(c).notify(STATUS, statusNote(c, txt))

    fun full(c: Context, level: Int) = post(c, FULL, "alarm", "🔌 Unplug now: $level%", "Repeats every minute (up to 5 times) until you unplug",
        btn(c, "STOP ALARM", ACT_STOP_ALARM))
    fun hot(c: Context, t: Float, plugged: Boolean) = post(c, HOT, "alarm", "🌡 Battery hot: %.1f°C".format(t),
        "Let it cool down${if (plugged) " · consider unplugging" else ""}")
    private fun auto(alarm: Boolean) = if (alarm) "No answer in 5 min = it was you (the full alarm had rung)."
        else "No answer in 5 min = counted as a power cut."
    fun ask(c: Context, at: Long, alarm: Boolean) = post(c, ASK, "info", "Charger unplugged at ${Volt.clock(at).substringAfter(' ')}",
        "Was it a power cut? ${auto(alarm)}",
        btn(c, "YES, POWER CUT", ACT_YES_CUT), btn(c, "NO, I UNPLUGGED", ACT_NO_CUT))
    /** power came back before the question was answered */
    fun askAfter(c: Context, start: Long, end: Long, alarm: Boolean) = post(c, ASK, "info",
        "Charger was off for ${Volt.dur(end - start)}",
        "${Volt.clock(start)} → ${Volt.clock(end).substringAfter(' ')}. Was that a power cut? ${auto(alarm)}",
        btn(c, "YES, LOG IT", ACT_YES_CUT), btn(c, "NO", ACT_NO_CUT))
    fun cut(c: Context, start: Long) = post(c, CUT, "info", "⚡ Power OFF since ${Volt.clock(start).substringAfter(' ')}",
        "Timer running · ends when the charger gets power again", btn(c, "POWER IS BACK", ACT_END_CUT))
    /** asked every time the charger goes in: arm anti-theft straight from the notification */
    fun askTheft(c: Context) {
        channels(c)
        val arm = Notification.Action.Builder(null, "🛡 ARM", PendingIntent.getForegroundService(c, 81,
            Intent(c, VoltService::class.java).setAction(VoltService.ACT_ARM), PendingIntent.FLAG_IMMUTABLE)).build()
        nm(c).notify(ARM_ASK, Notification.Builder(c, "alarm").setSmallIcon(R.drawable.ic_stat_volt)
            .setContentTitle("🔌 Charging · turn on the theft alarm?")
            .setContentText("If the charger is pulled while the phone is locked: siren + camera")
            .setContentIntent(openApp(c)).setAutoCancel(true).setOnlyAlertOnce(true)
            .addAction(arm).addAction(btn(c, "NOT NOW", ACT_NO_ARM)).build())
    }

    fun back(c: Context, start: Long, end: Long) = post(c, BACK, "info", "✅ Power back after ${Volt.dur(end - start)}",
        "Off ${Volt.clock(start)} → ${Volt.clock(end).substringAfter(' ')}")
}
