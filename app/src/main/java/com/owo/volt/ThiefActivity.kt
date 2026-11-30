package com.owo.volt

import android.Manifest
import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.ContentValues
import android.content.pm.PackageManager
import android.graphics.Color
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.VideoView
import androidx.activity.ComponentActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The anti-theft screen: shows over the lock screen, films the thief with the front camera,
 * strobes screen + flash. After the owner unlocks: stops and plays the evidence back.
 */
class ThiefActivity : ComponentActivity() {
    private val h = Handler(Looper.getMainLooper())
    private lateinit var preview: PreviewView
    private lateinit var strobe: View
    private lateinit var banner: TextView
    private lateinit var owner: Button
    private lateinit var evidence: LinearLayout
    private lateinit var player: VideoView
    private var recording: Recording? = null
    private var savedUri: Uri? = null
    private var torchId: String? = null
    private var tick = 0
    private var ownerMode = false
    private val kg by lazy { getSystemService(KeyguardManager::class.java) }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        setShowWhenLocked(true); setTurnScreenOn(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.attributes = window.attributes.apply { screenBrightness = 1f }
        Hud.load(this)

        val root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        preview = PreviewView(this).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
        root.addView(preview)
        strobe = View(this); root.addView(strobe)
        banner = TextView(this).apply {
            text = "🚨 STOLEN PHONE 🚨\n\n📹 YOU ARE BEING RECORDED\n\nPUT IT BACK"
            textSize = 30f; setTextColor(Color.WHITE); typeface = Hud.MONO_BOLD; gravity = Gravity.CENTER
            setShadowLayer(18f, 0f, 0f, Color.RED)
        }
        root.addView(banner, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        owner = Button(this).apply {
            text = "🔓 OWNER: UNLOCK"; textSize = 15f; typeface = Hud.MONO_BOLD; setTextColor(Color.WHITE)
            background = Hud.neon(context, Color.WHITE)
            setOnClickListener { kg.requestDismissKeyguard(this@ThiefActivity, null) }
        }
        root.addView(owner, FrameLayout.LayoutParams(-1, (64 * resources.displayMetrics.density).toInt(), Gravity.BOTTOM).apply {
            val m = (24 * resources.displayMetrics.density).toInt(); setMargins(m, 0, m, m) })

        // evidence viewer (after unlock)
        evidence = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE
            setBackgroundColor(Hud.BG); val p = (20 * resources.displayMetrics.density).toInt(); setPadding(p, p * 2, p, p) }
        evidence.addView(Hud.text(this, "📹 EVIDENCE", 26f, Hud.MAGENTA, glow = true, bold = true))
        val sub = Hud.text(this, "", 12f, Hud.DIM); evidence.addView(sub)
        player = VideoView(this); evidence.addView(player, LinearLayout.LayoutParams(-1, 0, 1f).apply { topMargin = 20 })
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false }
        fun b(t: String, st: Hud.Style, f: () -> Unit) = Hud.button(this, t, st).apply { textSize = 13f; setOnClickListener { f() } }
        row.addView(b("▶ REPLAY", Hud.Style.NEON) { player.seekTo(0); player.start() }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = 12 })
        row.addView(b("✓ KEEP", Hud.Style.SOLID) { finish() }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = 12 })
        row.addView(b("🗑 DELETE", Hud.Style.ACCENT) { savedUri?.let { contentResolver.delete(it, null, null) }; finish() }, LinearLayout.LayoutParams(0, -2, 1f))
        evidence.addView(row, LinearLayout.LayoutParams(-1, (56 * resources.displayMetrics.density).toInt()).apply { topMargin = 16 })
        evidence.tag = sub
        root.addView(evidence)
        setContentView(root)

        torchId = try { getSystemService(CameraManager::class.java).let { cm -> cm.cameraIdList.firstOrNull {
            cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true } } } catch (_: Exception) { null }
        instance = this
        if (!kg.isKeyguardLocked) { ownerBack(); return }
        startCamera()
        h.post(strobeLoop)
    }

    override fun onRestart() { super.onRestart(); if (!ownerMode && recording == null) startCamera() }   // came back after screen-off: new clip
    override fun onResume() { super.onResume(); visible = true; if (!ownerMode && !kg.isKeyguardLocked) ownerBack() }
    override fun onPause() { visible = false; super.onPause() }
    override fun onDestroy() { instance = null; h.removeCallbacksAndMessages(null); torch(false); recording?.stop(); super.onDestroy() }
    @Deprecated("") @SuppressLint("MissingSuperCall") override fun onBackPressed() { if (ownerMode) finish() }   // thief can't back out

    // ---------- strobe: screen red/white + camera flash ----------
    private val strobeLoop: Runnable = object : Runnable { override fun run() {
        if (ownerMode) return
        tick++
        val on = tick % 2 == 0
        strobe.setBackgroundColor(when { !on -> Color.TRANSPARENT; tick % 4 == 0 -> 0xAAFF0000.toInt(); else -> 0x99FFFFFF.toInt() })
        banner.alpha = if (on) 1f else 0.6f
        torch(on)
        h.postDelayed(this, 90)
    } }

    private fun torch(on: Boolean) { torchId?.let { try { getSystemService(CameraManager::class.java).setTorchMode(it, on) } catch (_: Exception) { torchId = null } } }

    // ---------- front camera ----------
    @SuppressLint("MissingPermission")
    private fun startCamera() {
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) { Log.e("OwoVolt", "no camera permission"); return }
        val fut = ProcessCameraProvider.getInstance(this)
        fut.addListener({
            try {
                val cp = fut.get()
                val pv = Preview.Builder().build().also { it.setSurfaceProvider(preview.surfaceProvider) }
                val rec = Recorder.Builder().setQualitySelector(QualitySelector.from(Quality.HD,
                    androidx.camera.video.FallbackStrategy.lowerQualityOrHigherThan(Quality.SD))).build()
                val vc = VideoCapture.withOutput(rec)
                cp.unbindAll()
                cp.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, pv, vc)
                val name = "THIEF_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val out = MediaStoreOutputOptions.Builder(contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
                    .setContentValues(ContentValues().apply {
                        put(MediaStore.MediaColumns.DISPLAY_NAME, "$name.mp4")
                        put(MediaStore.MediaColumns.RELATIVE_PATH, "Movies/OWO VOLT") }).build()
                var pending = vc.output.prepareRecording(this, out)
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) pending = pending.withAudioEnabled()
                recording = pending.start(mainExecutor) { e ->
                    if (e is VideoRecordEvent.Finalize) {
                        savedUri = e.outputResults.outputUri.takeIf { it != Uri.EMPTY }
                        if (e.hasError()) Log.e("OwoVolt", "record error ${e.error}", e.cause)
                        if (ownerMode) showEvidence()
                    }
                }
            } catch (e: Exception) { Log.e("OwoVolt", "camera", e) }
        }, mainExecutor)
    }

    /** owner unlocked: stop everything, then play what was filmed */
    fun ownerBack() {
        if (ownerMode) return
        ownerMode = true
        h.removeCallbacks(strobeLoop); torch(false)
        strobe.setBackgroundColor(Color.TRANSPARENT); banner.visibility = View.GONE; owner.visibility = View.GONE
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        evidence.visibility = View.VISIBLE
        (evidence.tag as TextView).text = "saving the recording…"
        val r = recording
        if (r != null) { recording = null; r.stop() } else showEvidence()
    }

    private fun showEvidence() {
        val sub = evidence.tag as TextView
        val u = savedUri
        if (u == null) { sub.text = "No video (camera permission missing or camera busy)."; return }
        sub.text = "Saved in Movies/OWO VOLT · the thief's face, as they held your phone"
        player.setVideoURI(u); player.setOnPreparedListener { it.isLooping = false; player.start() }
    }

    companion object {
        @Volatile var instance: ThiefActivity? = null
        @Volatile var visible = false
    }
}
