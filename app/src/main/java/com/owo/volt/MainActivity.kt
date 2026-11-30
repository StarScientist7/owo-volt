package com.owo.volt

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.sin

/** Big neon battery gauge. Charging = energy flowing round the ring. */
class BatteryRing(c: Context) : View(c) {
    private val d = resources.displayMetrics.density
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.BUTT }
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val tick = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 2f }
    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Hud.MONO_BOLD; textAlign = Paint.Align.CENTER }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Hud.MONO; textAlign = Paint.Align.CENTER; letterSpacing = 0.15f }
    private val box = RectF()
    private var shown = 0f
    var level = 0; var charging = false; var target = 100; var hot = false
    var label = ""

    override fun onMeasure(w: Int, h: Int) { val s = MeasureSpec.getSize(w); setMeasuredDimension(s, (s * 0.78f).toInt()) }

    override fun onDraw(cv: Canvas) {
        val t = SystemClock.uptimeMillis() / 1000f
        shown += (level - shown) * 0.08f
        val cx = width / 2f; val cy = height * 0.52f; val r = minOf(width, height) * 0.40f
        val sw = 14 * d; box.set(cx - r, cy - r, cx + r, cy + r)
        val main = if (hot) Hud.MAGENTA else Hud.CYAN
        track.strokeWidth = sw; track.color = Hud.a(main, 0x22)
        cv.drawArc(box, 135f, 270f, false, track)
        // 20 ticks round the outside
        for (i in 0..20) { val a = Math.toRadians(135.0 + i * 13.5); val r1 = r + sw * 0.9f; val r2 = r1 + if (i % 5 == 0) 10 * d else 5 * d
            tick.color = Hud.a(main, if (i * 5 <= shown) 0xCC else 0x33)
            cv.drawLine(cx + (r1 * Math.cos(a)).toFloat(), cy + (r1 * Math.sin(a)).toFloat(), cx + (r2 * Math.cos(a)).toFloat(), cy + (r2 * Math.sin(a)).toFloat(), tick) }
        arc.strokeWidth = sw; arc.color = main
        arc.setShadowLayer(18f, 0f, 0f, main)
        cv.drawArc(box, 135f, 270f * shown / 100f, false, arc)
        arc.clearShadowLayer()
        // target marker (unplug alarm level)
        if (target < 100) { val a = Math.toRadians(135.0 + 270.0 * target / 100); tick.color = Hud.MAGENTA; tick.strokeWidth = 4 * d
            cv.drawLine(cx + ((r - sw) * Math.cos(a)).toFloat(), cy + ((r - sw) * Math.sin(a)).toFloat(), cx + ((r + sw) * Math.cos(a)).toFloat(), cy + ((r + sw) * Math.sin(a)).toFloat(), tick)
            tick.strokeWidth = 2f }
        // charging: a bright pulse running along the filled arc
        if (charging && shown > 2) { val p = (t * 0.6f) % 1f; val ang = 135f + 270f * shown / 100f * p
            arc.color = 0xFFFFFFFF.toInt(); arc.alpha = (200 * sin(p * Math.PI).toFloat()).toInt().coerceAtLeast(0)
            cv.drawArc(box, ang, 6f, false, arc); arc.alpha = 255 }
        big.color = Hud.TEXT; big.textSize = r * 0.62f; big.setShadowLayer(16f, 0f, 0f, main)
        cv.drawText("${shown.toInt().coerceIn(0, 100)}", cx, cy + r * 0.18f, big)
        small.color = main; small.textSize = r * 0.13f
        cv.drawText("% $label", cx, cy + r * 0.45f, small)
        if (charging) { small.color = Hud.MAGENTA; small.alpha = (150 + 100 * sin(t * 4)).toInt().coerceIn(0, 255)
            cv.drawText("⚡ CHARGING", cx, cy - r * 0.42f, small); small.alpha = 255 }
        postInvalidateOnAnimation()
    }
}

class MainActivity : Activity() {
    private lateinit var ring: BatteryRing
    private lateinit var stats: TextView
    private lateinit var cutNow: TextView
    private lateinit var cutWeek: TextView
    private lateinit var cutList: TextView
    private lateinit var tgt: TextView
    private lateinit var btnVoice: Button
    private lateinit var btnLow: Button
    private lateinit var btnTheft: Button
    private lateinit var banner: TextView
    private val buttons = mutableListOf<View>()
    private val tickH = Handler(Looper.getMainLooper())
    private val tick = object : Runnable { override fun run() { refreshCuts(); tickH.postDelayed(this, 30_000) } }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun lp(hgt: Int = -2, top: Int = 10) = LinearLayout.LayoutParams(-1, hgt).apply { topMargin = dp(top) }

    private val batt = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) = show(Volt.read(c, i))
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        Hud.load(this)
        window.statusBarColor = Hud.BG; window.navigationBarColor = Hud.BG
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Hud.BG))
        val frame = FrameLayout(this); frame.addView(LiveBg(this))
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(22), dp(28), dp(22), dp(16)) }
        val bolt = LightningTitle(this, "◢ OWO//VOLT")   // ⚡ bolts crackle across the title
        root.addView(bolt, LinearLayout.LayoutParams(-1, -2).apply { leftMargin = -dp(10); topMargin = -dp(10); bottomMargin = -dp(10) })
        val title = bolt
        val sub = Hud.text(this, "BATTERY · POWER-CUT MONITOR", 11f, Hud.DIM).apply { letterSpacing = 0.15f }
        root.addView(sub)
        val rule = View(this).apply { setBackgroundColor(Hud.a(Hud.CYAN, 0x88)); pivotX = 0f }
        root.addView(rule, lp(dp(1), 12))

        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        banner = Hud.text(this, "⚠ BATTERY SAVER CAN STOP OWO VOLT\n› tap: allow it to run in the background", 12f, Hud.MAGENTA).apply {
            visibility = View.GONE; setPadding(dp(12), dp(10), dp(12), dp(10)); background = Hud.neon(context, Hud.MAGENTA)
            setOnClickListener { startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))) } }
        col.addView(banner, lp(top = 10))
        ring = BatteryRing(this); col.addView(ring, lp(top = 4))
        stats = Hud.text(this, "", 13f).apply { background = Hud.panel(context); setPadding(dp(14), dp(10), dp(14), dp(10)); setLineSpacing(0f, 1.25f) }
        col.addView(stats, lp(top = 4))

        // unplug alarm level
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false; gravity = Gravity.CENTER_VERTICAL }
        val minus = Hud.button(this, "−").apply { setOnClickListener { stepTarget(-5) } }
        tgt = Hud.text(this, "", 14f, Hud.CYAN, bold = true).apply { gravity = Gravity.CENTER }
        val plus = Hud.button(this, "+").apply { setOnClickListener { stepTarget(+5) } }
        row.addView(minus, LinearLayout.LayoutParams(dp(56), dp(48)))
        row.addView(tgt, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(plus, LinearLayout.LayoutParams(dp(56), dp(48)))
        col.addView(row, lp(top = 12))

        val toggles = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false }
        btnVoice = Hud.button(this, "").apply { textSize = 13f; setOnClickListener { Volt.setVoice(context, !Volt.voice(context)); refreshToggles() } }
        btnLow = Hud.button(this, "").apply { textSize = 13f; setOnClickListener { Volt.setLowWarn(context, !Volt.lowWarn(context)); refreshToggles() } }
        toggles.addView(btnVoice, LinearLayout.LayoutParams(0, dp(46), 1f).apply { marginEnd = dp(8) })
        toggles.addView(btnLow, LinearLayout.LayoutParams(0, dp(46), 1f))
        col.addView(toggles, lp(top = 8))

        btnTheft = Hud.button(this, "", Hud.Style.ACCENT).apply { textSize = 14f; setOnClickListener { toggleTheft() } }
        col.addView(btnTheft, lp(dp(50), 8))

        // power cuts
        col.addView(Hud.text(this, "POWER CUTS", 12f, Hud.DIM).apply { letterSpacing = 0.2f }, lp(top = 18))
        cutNow = Hud.text(this, "", 15f, Hud.MAGENTA, bold = true).apply { visibility = View.GONE
            setPadding(dp(12), dp(10), dp(12), dp(10)); background = Hud.neon(context, Hud.MAGENTA) }
        col.addView(cutNow, lp(top = 6))
        cutWeek = Hud.text(this, "", 14f, Hud.CYAN, bold = true)
        col.addView(cutWeek, lp(top = 6))
        cutList = Hud.text(this, "", 12f).apply { background = Hud.panel(context); setPadding(dp(14), dp(10), dp(14), dp(10)); setLineSpacing(0f, 1.3f) }
        col.addView(cutList, lp(top = 6))
        col.addView(Hud.text(this, "ⓘ cuts are detected while the phone is charging: the charger loses power and nobody is holding the phone.", 10f, Hud.DIM), lp(top = 6))
        root.addView(ScrollView(this).apply { addView(col) }, LinearLayout.LayoutParams(-1, 0, 1f))

        val bottom = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; isBaselineAligned = false }
        bottom.addView(Hud.button(this, "TEST VOICE").apply { textSize = 13f; setOnClickListener { testVoice() } },
            LinearLayout.LayoutParams(0, dp(46), 1f).apply { marginEnd = dp(8) })
        bottom.addView(Hud.button(this, "THEME", Hud.Style.ACCENT).apply { textSize = 13f; setOnClickListener { pickTheme() } },
            LinearLayout.LayoutParams(0, dp(46), 1f))
        root.addView(bottom, lp(top = 8))
        frame.addView(root); setContentView(frame)

        for (v in listOf(minus, plus, btnVoice, btnLow, btnTheft) + (0 until bottom.childCount).map { bottom.getChildAt(it) }) { buttons += v; Fx.press(v) }
        buttons.forEach { (it as? Button)?.let { bt -> val sp = (bt.textSize / resources.displayMetrics.scaledDensity).toInt()
            bt.setAutoSizeTextTypeUniformWithConfiguration(8, sp.coerceAtLeast(9), 1, android.util.TypedValue.COMPLEX_UNIT_SP) } }
        Fx.enter(title, sub, ring, stats, row, toggles, bottom)
        rule.scaleX = 0f; rule.animate().scaleX(1f).setStartDelay(150).setDuration(700).start()

        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        VoltService.start(this)
    }

    override fun onResume() {
        super.onResume()
        show(Volt.read(this, registerReceiver(batt, IntentFilter(Intent.ACTION_BATTERY_CHANGED))))
        refreshToggles(); tick.run()
        val keepAlive = (Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: "")
            .contains("$packageName/")
        val battOk = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
        when {
            !keepAlive -> { banner.text = "⚠ KEEP-ALIVE IS OFF - HiOS may freeze OWO VOLT\n› tap: Accessibility → OWO VOLT keep-alive → ON"
                banner.setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }; banner.visibility = View.VISIBLE }
            !battOk -> { banner.text = "⚠ BATTERY SAVER CAN STOP OWO VOLT\n› tap: allow it to run in the background"
                banner.setOnClickListener { startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))) }
                banner.visibility = View.VISIBLE }
            else -> banner.visibility = View.GONE
        }
    }

    override fun onPause() { try { unregisterReceiver(batt) } catch (_: Exception) {}; tickH.removeCallbacks(tick); super.onPause() }

    private fun show(b: Volt.Batt?) {
        b ?: return
        ring.level = b.level; ring.charging = b.plugged && !b.full; ring.hot = b.tempC >= Volt.HOT_C; ring.target = Volt.target(this)
        ring.label = if (b.full) "FULL" else ""
        val cur = b.mA?.let { m -> val a = kotlin.math.abs(m)
            if (b.plugged) "IN  %d mA · %.1f W".format(a, a * b.volts / 1000) else "OUT %d mA · %.1f W".format(a, a * b.volts / 1000) } ?: "current: n/a on this phone"
        stats.text = "🌡 %.1f°C%s   ⚡ %.2f V\n♥ HEALTH %s\n↯ %s".format(b.tempC, if (b.tempC >= Volt.HOT_C) " HOT!" else "", b.volts, b.health, cur)
        stats.setTextColor(if (b.tempC >= Volt.HOT_C) Hud.MAGENTA else Hud.TEXT)
    }

    private val voice by lazy { Voice(this) }
    private fun testVoice() {
        val lvl = Volt.read(this, registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)))?.level ?: 0
        if (!voice.say(listOf("check_$lvl"))) android.widget.Toast.makeText(this, "voice clip missing", android.widget.Toast.LENGTH_SHORT).show()
    }

    private fun toggleTheft() {
        if (Theft.armed(this)) { VoltService.start(this, VoltService.ACT_DISARM) }
        else {
            val kg = getSystemService(android.app.KeyguardManager::class.java)
            val plugged = (registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                ?.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
            when {
                !kg.isDeviceSecure -> Hud.show(AlertDialog.Builder(this, R.style.Theme_OwoVolt_Dialog).setTitle("🔒 SCREEN LOCK NEEDED")
                    .setMessage("Anti-theft is stopped by unlocking the phone. With swipe-to-unlock, a thief could stop it too.\n\nSet a PIN, pattern or password first.")
                    .setPositiveButton("OPEN SETTINGS") { _, _ -> startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS)) }
                    .setNegativeButton("LATER", null))
                !plugged -> android.widget.Toast.makeText(this, "Plug in the charger first, then arm.", android.widget.Toast.LENGTH_LONG).show()
                else -> {
                    val need = arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
                        .filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
                    if (need.isNotEmpty()) requestPermissions(need.toTypedArray(), 2)   // for filming the thief
                    VoltService.start(this, VoltService.ACT_ARM)
                }
            }
        }
        btnTheft.postDelayed({ refreshToggles() }, 400)
    }

    private fun stepTarget(d: Int) { Volt.setTarget(this, Volt.target(this) + d); refreshToggles(); ring.target = Volt.target(this) }

    private fun refreshToggles() {
        val t = Volt.target(this)
        tgt.text = "UNPLUG ALARM AT $t%"
        btnVoice.text = if (Volt.voice(this)) "🔊 VOICE ON" else "🔇 VOICE OFF"
        btnLow.text = if (Volt.lowWarn(this)) "LOW 20/10% ON" else "LOW 20/10% OFF"
        btnVoice.alpha = if (Volt.voice(this)) 1f else 0.55f; btnLow.alpha = if (Volt.lowWarn(this)) 1f else 0.55f
        val armed = Theft.armed(this)
        btnTheft.text = if (armed) "🛡 ANTI-THEFT ARMED · TAP TO DISARM" else "🛡 ANTI-THEFT: OFF · TAP TO ARM"
        btnTheft.background = if (armed) Hud.solid(this, Hud.MAGENTA) else Hud.neon(this, Hud.MAGENTA)
        btnTheft.setTextColor(if (armed) Hud.BG else Hud.MAGENTA)
    }

    private fun refreshCuts() {
        val now = System.currentTimeMillis()
        val start = Volt.cutStart(this)
        if (start > 0) { cutNow.text = "⚡ POWER OFF · ${Volt.dur(now - start)} so far"; Fx.show(cutNow) } else cutNow.visibility = View.GONE
        val cuts = Volt.cuts(this)
        val week = cuts.filter { it.end >= Volt.weekStart() }
        val total = week.sumOf { it.end - maxOf(it.start, Volt.weekStart()) }
        cutWeek.text = if (week.isEmpty()) "THIS WEEK: no cuts recorded ✓" else "THIS WEEK: ${week.size} cut${if (week.size == 1) "" else "s"} · ${Volt.dur(total)} without power"
        cutList.text = if (cuts.isEmpty()) "No power cuts logged yet.\nLeave the phone charging and OWO VOLT does the rest."
            else cuts.takeLast(6).reversed().joinToString("\n") { "${Volt.clock(it.start)} → ${Volt.clock(it.end).substringAfter(' ')}   ${Volt.dur(it.end - it.start)}${if (it.how == "manual") " ✎" else ""}" }
    }

    private fun pickTheme() {
        val cur = Hud.theme.id
        val items = Themes.all.map { t ->
            android.text.SpannableStringBuilder().apply {
                append("■", android.text.style.ForegroundColorSpan(t.main), 0)
                append("■ ", android.text.style.ForegroundColorSpan(t.accent), 0)
                append((if (t.id == cur) "▸ " else "") + t.name, android.text.style.ForegroundColorSpan(t.main), 0)
                append("\n   " + t.tag, android.text.style.ForegroundColorSpan(t.dim), 0)
            } as CharSequence
        }.toMutableList()
        val live = Themes.live(this)
        items += android.text.SpannableString(if (live) "◐ Background: LIVE  (tap for STILL - saves battery)" else "◑ Background: STILL  (tap for LIVE)")
        Hud.show(AlertDialog.Builder(this, R.style.Theme_OwoVolt_Dialog).setTitle("THEME PACK")
            .setItems(items.toTypedArray()) { _, w ->
                if (w < Themes.all.size) Themes.set(this, Themes.all[w].id) else Themes.setLive(this, !live)
                recreate()
            })
    }
}
