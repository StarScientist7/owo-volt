package com.owo.volt

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.util.Log

/** Ava (en-US-AvaMultilingualNeural), pre-recorded clips in assets/voice, played back to back.
 *  Works offline. Alarm volume is lifted to at least [MIN_VOL] while he talks, then put back. */
class Voice(private val c: Context) {
    private val clips: Set<String> = (c.assets.list("voice") ?: emptyArray()).map { it.removeSuffix(".ogg") }.toSet()
    private val queue = ArrayDeque<String>()
    private var player: MediaPlayer? = null
    private var savedVol = -1
    /** called once when everything queued has been spoken */
    var onIdle: (() -> Unit)? = null
    private val am = c.getSystemService(AudioManager::class.java)

    fun has(keys: List<String>) = keys.all { it in clips }

    /** queue one sentence made of clips; returns false if a clip is missing (caller falls back to TTS) */
    fun say(keys: List<String>): Boolean {
        if (keys.isEmpty() || !has(keys)) return false
        queue.addAll(keys)
        if (player == null) { boost(); next() }
        return true
    }

    fun stop() { queue.clear(); player?.release(); player = null; restore() }

    private fun next() {
        val key = queue.removeFirstOrNull() ?: run { player = null; restore(); onIdle?.invoke(); onIdle = null; return }
        try {
            val fd = c.assets.openFd("voice/$key.ogg")
            player = MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                setDataSource(fd.fileDescriptor, fd.startOffset, fd.length); fd.close()
                setOnCompletionListener { it.release(); next() }
                setOnErrorListener { mp, _, _ -> mp.release(); next(); true }
                prepare(); start()
            }
        } catch (e: Exception) { Log.e("OwoVolt", "clip $key", e); player = null; next() }
    }

    private fun boost() {
        try {
            val max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM)
            val cur = am.getStreamVolume(AudioManager.STREAM_ALARM)
            val want = (max * MIN_VOL).toInt().coerceAtLeast(1)
            if (cur < want) { savedVol = cur; am.setStreamVolume(AudioManager.STREAM_ALARM, want, 0) }
        } catch (e: Exception) { Log.e("OwoVolt", "volume", e) }   // e.g. Do Not Disturb blocks changes
    }

    private fun restore() {
        if (savedVol >= 0) try { am.setStreamVolume(AudioManager.STREAM_ALARM, savedVol, 0) } catch (_: Exception) {}
        savedVol = -1
    }

    companion object {
        const val MIN_VOL = 0.85f

        /** "2 hours and 14 minutes." as clip names (null = too long, use TTS) */
        fun duration(ms: Long): List<String>? {
            val m = ms / 60000; val h = (m / 60).toInt(); val r = (m % 60).toInt()
            return when { m < 1 -> listOf("dur_lt1"); h == 0 -> listOf("min_$r"); h > 48 -> null
                r == 0 -> listOf("hr_${h}_end"); else -> listOf("hr_$h", "and_min_$r") }
        }
    }
}
