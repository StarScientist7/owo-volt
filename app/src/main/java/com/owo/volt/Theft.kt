package com.owo.volt

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.util.Log
import java.io.File

/**
 * Anti-theft: while ARMED, pulling the charger with the phone locked starts a siren + "Put it back!"
 * after a short grace period. Only unlocking the phone (PIN/pattern/face) stops it, and disarms.
 * Lives in the always-on service (kept alive by the KeepAlive accessibility service).
 */
class Theft(private val c: Context, private val voice: Voice) {
    private val h = Handler(Looper.getMainLooper())
    private val kg = c.getSystemService(KeyguardManager::class.java)
    private val am = c.getSystemService(AudioManager::class.java)
    private var siren: MediaPlayer? = null
    private var savedVol = -1
    private var graceUntil = 0L
    private var beats = 0

    @Suppress("DEPRECATION")
    private fun showThiefScreen() {
        try {
            c.getSystemService(PowerManager::class.java).newWakeLock(
                PowerManager.FULL_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, "owovolt:thief").acquire(3000)
            c.startActivity(Intent(c, ThiefActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        } catch (e: Exception) { Log.e("OwoVolt", "thief screen", e) }
    }
    val sounding get() = siren != null

    /** charger just came out */
    fun onUnplugged() {
        if (!armed(c) || sounding || graceUntil > 0) return
        if (!kg.isKeyguardLocked) { disarm(spoken = true); return }      // you were using the phone: it's you
        graceUntil = System.currentTimeMillis() + GRACE_MS
        h.post(watchGrace)
    }

    /** grace period: unlock within 5 s and nothing happens */
    private val watchGrace: Runnable = object : Runnable { override fun run() {
        if (!kg.isKeyguardLocked) { graceUntil = 0; disarm(spoken = true); return }
        if (System.currentTimeMillis() >= graceUntil) { graceUntil = 0; startSiren(); return }
        h.postDelayed(this, 250)
    } }

    private fun startSiren() {
        voice.stop()
        try {
            val fd = c.assets.openFd("voice/theft_loop.ogg")
            siren = MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                setDataSource(fd.fileDescriptor, fd.startOffset, fd.length); fd.close()
                isLooping = true; prepare(); start()
            }
        } catch (e: Exception) { Log.e("OwoVolt", "siren", e) }
        savedVol = am.getStreamVolume(AudioManager.STREAM_ALARM)
        h.post(guard)
        note(true)
        showThiefScreen()
    }

    /** every second: volume back to max, keep buzzing, stop only when the phone is unlocked */
    private val guard: Runnable = object : Runnable { override fun run() {
        if (!kg.isKeyguardLocked) { stopSiren(); disarm(spoken = false); ThiefActivity.instance?.ownerBack(); voice.say(listOf("theft_back")); return }
        // thief turned the screen off / left the camera page: wake it and bring it back
        if (++beats % 3 == 0 && (!ThiefActivity.visible || !c.getSystemService(PowerManager::class.java).isInteractive)) showThiefScreen()
        try { am.setStreamVolume(AudioManager.STREAM_ALARM, am.getStreamMaxVolume(AudioManager.STREAM_ALARM), 0) } catch (_: Exception) {}
        c.getSystemService(Vibrator::class.java)?.vibrate(VibrationEffect.createOneShot(600, 255))
        h.postDelayed(this, 1000)
    } }

    private fun stopSiren() {
        h.removeCallbacks(guard); siren?.release(); siren = null
        if (savedVol >= 0) try { am.setStreamVolume(AudioManager.STREAM_ALARM, savedVol, 0) } catch (_: Exception) {}
        savedVol = -1
        c.getSystemService(NotificationManager::class.java).cancel(Notes.THEFT)
    }

    fun arm(): String {
        if (!kg.isDeviceSecure) { voice.say(listOf("theft_nolock")); return "nolock" }
        val plugged = (c.registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
        if (!plugged) return "unplugged"
        c.getSystemService(NotificationManager::class.java).cancel(Notes.ARM_ASK)
        setArmed(c, true); voice.say(listOf("theft_on")); note(false); return "armed"
    }

    fun disarm(spoken: Boolean) {
        h.removeCallbacks(watchGrace); graceUntil = 0
        if (sounding) stopSiren()
        if (armed(c)) { setArmed(c, false); if (spoken) voice.say(listOf("theft_off")) }
        c.getSystemService(NotificationManager::class.java).cancel(Notes.THEFT)
    }

    fun release() { h.removeCallbacksAndMessages(null); stopSiren() }

    private fun note(alarm: Boolean) {
        Notes.channels(c)
        val n = Notification.Builder(c, "alarm").setSmallIcon(R.drawable.ic_stat_volt).setOngoing(true)
            .setContentIntent(PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
        if (alarm) n.setContentTitle("🚨 ANTI-THEFT ALARM").setContentText("Charger pulled while locked · unlock the phone to stop")
        else n.setContentTitle("🛡 Anti-theft armed").setContentText("Unlock the phone before unplugging the charger")
        c.getSystemService(NotificationManager::class.java).notify(Notes.THEFT, n.build())
    }

    companion object {
        const val GRACE_MS = 5_000L
        private fun f(c: Context) = File(c.filesDir, "theft-armed.txt")   // a file: read by several processes
        fun armed(c: Context) = try { f(c).readText().trim() == "1" } catch (_: Exception) { false }
        fun setArmed(c: Context, on: Boolean) = Volt.writeAtomic(f(c), if (on) "1" else "0")
    }
}
