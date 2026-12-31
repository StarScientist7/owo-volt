package com.owo.volt

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.speech.tts.TextToSpeech
import java.util.Locale

/** Fast path: reacts the instant the charger changes, when HiOS lets it run.
 *  The every-minute PollReceiver covers the times HiOS freezes this process. */
class VoltService : Service() {
    private lateinit var voice: Voice
    private var tts: TextToSpeech? = null

    private val h = android.os.Handler(android.os.Looper.getMainLooper())
    private lateinit var theft: Theft
    private var lastPlugged: Boolean? = null
    private var up = false
    private val decide: Runnable = Runnable { Brain.tickSoon(this) { run(it) } }

    /** do what the brain says; if a power-cut decision is pending, look again when it's due */
    private fun run(out: Brain.Out) {
        if (!up) return            // the service closed while the brain was busy
        Brain.perform(this, out, voice, { tts }) {}
        if (stale) { stale = false; Widgets.refresh(this) }       // after the tick: they show what it saved
        out.recheckMs?.let { h.removeCallbacks(decide); h.postDelayed(decide, it) }
    }

    private var stale = false; private var wLevel = -2; private var wPlug: Boolean? = null
    private val rx = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_SCREEN_ON, Intent.ACTION_SCREEN_OFF, Intent.ACTION_USER_PRESENT -> Brain.screen(c, i.action!!)
                else -> {
                    val plugged = (c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                        ?.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
                    if ((i.action == Intent.ACTION_POWER_DISCONNECTED || (lastPlugged == true && !plugged))) theft.onUnplugged()
                    if (i.action != Intent.ACTION_POWER_DISCONNECTED) lastPlugged = plugged else lastPlugged = false
                    val lv = i.getIntExtra(android.os.BatteryManager.EXTRA_LEVEL, -1)
                    if (lv != wLevel || plugged != wPlug) { wLevel = lv; wPlug = plugged; stale = true }   // widgets follow level/plug changes
                    Brain.tickSoon(this@VoltService) { run(it) }
                }
            }
        }
    }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        // Android 12+ may restart a closed service in the background, then refuse it: bow out, the every-minute check carries on
        try { startForeground(Notes.STATUS, Notes.statusNote(this, "watching battery…"), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE) }
        catch (_: IllegalStateException) { Brain.schedule(this); stopSelf(); return }
        up = true
        voice = Voice(this)
        theft = Theft(this, voice)
        tts = TextToSpeech(this) { if (it == TextToSpeech.SUCCESS) tts?.language = Locale.US }
        registerReceiver(rx, IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED); addAction(Intent.ACTION_POWER_CONNECTED); addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_USER_PRESENT) })
        Brain.screen(this, if (getSystemService(android.os.PowerManager::class.java).isInteractive) Intent.ACTION_SCREEN_ON else Intent.ACTION_SCREEN_OFF)
        Brain.schedule(this)
    }

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        if (!up) return START_NOT_STICKY
        when (i?.action) {
            ACT_ARM -> theft.arm()
            ACT_DISARM -> theft.disarm(spoken = true)
        }
        return START_STICKY
    }

    override fun onDestroy() {
        if (!up) { super.onDestroy(); return }
        up = false; h.removeCallbacksAndMessages(null)
        try { unregisterReceiver(rx) } catch (_: Exception) {}
        theft.release(); voice.stop(); tts?.shutdown(); super.onDestroy()
    }

    companion object {
        const val ACT_ARM = "com.owo.volt.ARM"; const val ACT_DISARM = "com.owo.volt.DISARM"
        fun start(c: Context, act: String? = null) {
            if (BuildConfig.DEBUG) return          // the OWO test copy never watches the battery (no double alarms)
            c.startForegroundService(Intent(c, VoltService::class.java).also { if (act != null) it.action = act }); Brain.schedule(c) }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) { VoltService.start(c) }
}
