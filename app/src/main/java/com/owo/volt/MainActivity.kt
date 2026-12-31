@file:Suppress("DEPRECATION")

package com.owo.volt

import android.Manifest
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.*
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Analogue battery meter: engraved 0–100 scale, amber needle on a spring, red low zone and alarm mark. */
class Meter(c: Context) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val box = RectF()
    private var pos = 0f; private var vel = 0f; private var last = 0L
    var level = 0; var charging = false; var target = 100; var hot = false; var full = false
    var status = ""

    private fun ang(v: Float) = Math.toRadians(150.0 + 240.0 * v / 100.0)

    override fun onMeasure(w: Int, h: Int) {
        val s = MeasureSpec.getSize(w); val r = s * 0.40f
        setMeasuredDimension(s, (r + context.dp(22f) + r * 1.16f + context.dp(10f)).toInt())
    }

    private var sparks: List<Pair<Path, Float>> = emptyList()
    private var sparkAt = 0L; private var nextSpark = 0L; private var kickAt = 0L

    /** plug-in: the needle drops and springs back up, the dial face flashes */
    fun kick() { pos = (pos - 22f).coerceAtLeast(0f); vel = 0f; kickAt = SystemClock.uptimeMillis(); postInvalidateOnAnimation() }

    override fun onDraw(c: Canvas) {
        // needle physics: a damped spring, so it swings in like a real meter
        val now = SystemClock.uptimeMillis(); val dt = if (last == 0L) 16f else (now - last).coerceIn(1, 50).toFloat(); last = now
        val k = dt / 16f
        vel += (level - pos) * 0.010f * k; vel *= Math.pow(0.88, k.toDouble()).toFloat(); pos += vel * k

        val w = width.toFloat(); val r = w * 0.40f; val cx = w / 2f; val cy = r + context.dp(22f)
        val d = context.dp(1f)
        // dial face
        p.style = Paint.Style.FILL
        p.shader = RadialGradient(cx, cy, r * 1.18f, intArrayOf(0xFF1A1D21.toInt(), Pal.face), null, Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r * 1.16f, p); p.shader = null
        val ka = now - kickAt
        if (kickAt > 0 && ka < 450) { p.color = alpha(Pal.amber, 0.14f * (1f - ka / 450f)); c.drawCircle(cx, cy, r * 1.16f, p) }
        p.style = Paint.Style.STROKE; p.strokeWidth = d; p.color = Pal.line
        c.drawCircle(cx, cy, r * 1.16f, p)
        // red low zone (0–20) and green full zone (95–100)
        box.set(cx - r * 1.04f, cy - r * 1.04f, cx + r * 1.04f, cy + r * 1.04f)
        p.strokeWidth = d * 3f; p.strokeCap = Paint.Cap.BUTT
        p.color = alpha(Pal.red, 0.75f); c.drawArc(box, 150f, 240f * 0.20f, false, p)
        p.color = alpha(Pal.green, 0.75f); c.drawArc(box, 150f + 240f * 0.95f, 240f * 0.05f, false, p)
        // ticks: minor every 2, mid every 10, numbers every 20
        txt.typeface = Fonts.mono; txt.textSize = r * 0.085f; txt.color = Pal.muted
        for (i in 0..50) {
            val v = i * 2f; val a = ang(v); val major = i % 5 == 0
            val r1 = r * 0.97f; val r2 = r1 - if (major) r * 0.10f else r * 0.05f
            p.strokeWidth = if (major) d * 1.6f else d
            p.color = if (v <= pos) alpha(Pal.ink, if (major) 0.9f else 0.55f) else alpha(Pal.ink, if (major) 0.35f else 0.18f)
            c.drawLine(cx + (r1 * cos(a)).toFloat(), cy + (r1 * sin(a)).toFloat(), cx + (r2 * cos(a)).toFloat(), cy + (r2 * sin(a)).toFloat(), p)
            if (i % 10 == 0) {
                val rt = r * 0.74f
                c.drawText("${v.toInt()}", cx + (rt * cos(a)).toFloat(), cy + (rt * sin(a)).toFloat() - (txt.ascent() + txt.descent()) / 2, txt)
            }
        }
        // unplug alarm mark: red triangle pointing in
        if (target <= 100) {
            val a = ang(target.toFloat()); val ro = r * 1.13f; val ri = r * 1.05f; val sp = 0.035
            val path = Path().apply {
                moveTo(cx + (ri * cos(a)).toFloat(), cy + (ri * sin(a)).toFloat())
                lineTo(cx + (ro * cos(a - sp)).toFloat(), cy + (ro * sin(a - sp)).toFloat())
                lineTo(cx + (ro * cos(a + sp)).toFloat(), cy + (ro * sin(a + sp)).toFloat()); close()
            }
            p.style = Paint.Style.FILL; p.color = Pal.red; c.drawPath(path, p)
        }
        // charging: a current pulse running along the scale up to the needle
        if (charging && pos > 2) {
            val t = (now % 1600) / 1600f; val a = ang(pos * t); val rr = r * 1.04f
            val x = cx + (rr * cos(a)).toFloat(); val y = cy + (rr * sin(a)).toFloat()
            p.style = Paint.Style.FILL
            p.shader = RadialGradient(x, y, r * 0.07f, intArrayOf(alpha(Pal.amber, 0.9f * sin(t * Math.PI).toFloat()), alpha(Pal.amber, 0f)),
                null, Shader.TileMode.CLAMP)
            c.drawCircle(x, y, r * 0.07f, p); p.shader = null
        }
        // engraved dial text
        txt.typeface = Fonts.bold; txt.textSize = r * 0.075f; txt.color = alpha(Pal.muted, 0.8f); txt.letterSpacing = 0.25f
        c.drawText("BATTERY  %", cx, cy - r * 0.34f, txt)
        txt.letterSpacing = 0f
        // needle with glowing tip
        val col = when { hot -> Pal.red; full -> Pal.green; else -> Pal.amber }
        val a = ang(pos.coerceIn(-2f, 102f))
        val tipR = r * 0.90f; val tx = cx + (tipR * cos(a)).toFloat(); val ty = cy + (tipR * sin(a)).toFloat()
        p.style = Paint.Style.FILL
        p.shader = RadialGradient(tx, ty, r * 0.16f, intArrayOf(alpha(col, 0.35f), alpha(col, 0f)), null, Shader.TileMode.CLAMP)
        c.drawCircle(tx, ty, r * 0.16f, p); p.shader = null
        p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND; p.color = col; p.strokeWidth = d * 2.4f
        p.setShadowLayer(d * 6, 0f, 0f, alpha(col, 0.8f))
        val tail = r * 0.14f
        c.drawLine(cx - (tail * cos(a)).toFloat(), cy - (tail * sin(a)).toFloat(), tx, ty, p)
        p.clearShadowLayer()
        // charging: tiny sparks crackle at the needle tip now and then
        if (charging) {
            if (now >= nextSpark) {
                sparks = List(2 + Bolt.rnd.nextInt(2)) {
                    val sa = a + (Bolt.rnd.nextFloat() - 0.5f) * 2.2f; val len = r * (0.08f + Bolt.rnd.nextFloat() * 0.08f)
                    Bolt.jag(tx, ty, tx + (len * cos(sa)).toFloat(), ty + (len * sin(sa)).toFloat(), len * 0.5f, 3).first to 0.6f
                }
                sparkAt = now; nextSpark = now + 2200 + Bolt.rnd.nextInt(3300)
            }
            val sa = now - sparkAt
            if (sa < 220) Bolt.draw(c, context, sparks, Pal.amber, (1f - sa / 220f) * (if ((sa / 40) % 2 == 0L) 1f else 0.5f), 0.7f)
        }
        // hub
        p.style = Paint.Style.FILL; p.color = Pal.panel; c.drawCircle(cx, cy, r * 0.075f, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = d * 1.5f; p.color = col; c.drawCircle(cx, cy, r * 0.075f, p)
        // digital readout in the open bottom of the dial
        txt.typeface = Fonts.monoBold; txt.textSize = r * 0.40f; txt.color = Pal.ink
        val n = "${level.coerceIn(0, 100)}"
        c.drawText(n, cx, cy + r * 0.62f, txt)
        txt.typeface = Fonts.mono; txt.textSize = r * 0.13f; txt.color = Pal.muted; txt.textAlign = Paint.Align.LEFT
        c.drawText("%", cx + txt.measureText("0") * 0.2f + (Paint(txt).apply { typeface = Fonts.monoBold; textSize = r * 0.40f }).measureText(n) / 2, cy + r * 0.62f, txt)
        txt.textAlign = Paint.Align.CENTER
        txt.typeface = Fonts.bold; txt.textSize = r * 0.075f; txt.letterSpacing = 0.25f; txt.color = col
        c.drawText(status, cx, cy + r * 0.84f, txt)
        txt.letterSpacing = 0f
        if (charging || abs(level - pos) > 0.05f || abs(vel) > 0.01f || now - kickAt < 450) postInvalidateOnAnimation() else last = 0L
    }
}

class MainActivity : Activity() {
    private lateinit var meter: Meter
    private lateinit var arcs: ArcLayer
    private lateinit var bg: PanelBg
    private lateinit var lamp: Led
    private lateinit var title: TextView
    private var lastPlugged: Boolean? = null
    private var lastFull: Boolean? = null; private var lastHot: Boolean? = null; private var lastArmed: Boolean? = null
    private var testCut = false; private var testGuard = false      // test copy only
    private var lastCut = -1L; private var lastBatt: Volt.Batt? = null
    private lateinit var tiles: List<Pair<TextView, TextView>>
    private lateinit var cutNow: TextView
    private lateinit var cutWeek: TextView
    private lateinit var cutList: LinearLayout
    private lateinit var question: LinearLayout
    private lateinit var qText: TextView
    private lateinit var tgt: TextView
    private lateinit var swVoice: Breaker
    private lateinit var swLow: Breaker
    private lateinit var theftCard: LinearLayout
    private lateinit var theftLed: Led
    private lateinit var theftSub: TextView
    private lateinit var theftBtn: TextView
    private lateinit var banner: LinearLayout
    private lateinit var bannerText: TextView
    private lateinit var owo: Owo
    private lateinit var scroll: ScrollView
    private lateinit var aboutView: TextView
    private lateinit var shareView: View
    private lateinit var meterBox: FrameLayout
    private lateinit var controls: View
    private lateinit var cutsBox: View
    private lateinit var updSlot: FrameLayout
    private lateinit var tipSlot: FrameLayout
    private val tickH = Handler(Looper.getMainLooper())
    private val tick = object : Runnable { override fun run() { refreshCuts(); tickH.postDelayed(this, 15_000) } }

    private val cutsSoon = Runnable { refreshCuts() }
    private val batt = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { show(Volt.read(c, i)); tickH.removeCallbacks(cutsSoon); tickH.postDelayed(cutsSoon, 1500) }
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        wasWelcomed = getSharedPreferences("tour", MODE_PRIVATE).getBoolean("welcomed", false)
        Fonts.load(this)
        panelWindow()
        val frame = FrameLayout(this)
        bg = PanelBg(this)
        frame.addView(bg, FrameLayout.LayoutParams(MATCH, MATCH))
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; clipToPadding = false; addView(col) }
        frame.addView(scroll, FrameLayout.LayoutParams(MATCH, MATCH))
        val scrim = scrim()
        frame.addView(scrim, FrameLayout.LayoutParams(MATCH, 0))
        frame.setOnApplyWindowInsetsListener { _, ins ->
            col.setPadding(dpi(18), dpi(22) + ins.systemWindowInsetTop, dpi(18), dpi(36) + (if (android.os.Build.VERSION.SDK_INT >= 35) ins.systemWindowInsetBottom else 0))   // Android 15+: clear of the nav bar
            scrim.layoutParams = scrim.layoutParams.apply { height = ins.systemWindowInsetTop + dpi(16) }
            ins
        }

        // header: maker plate
        val top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        lamp = Led(this).apply { lit = true }
        top.addView(lamp)
        title = label("OWO VOLT", 22f, Pal.ink, Fonts.bold).apply { letterSpacing = 0.16f }
        top.addView(title, lin(WRAP, WRAP).apply { leftMargin = dpi(8) })
        top.addView(View(this), lin(0, 1, 1f))
        shareView = ShareGlyph(this, Pal.muted, 1.4f).apply {
            contentDescription = "Share ${ShareApp.NAME} with a friend"
            background = ripple(shape(0, dp(6f), dpi(1), Pal.line), dp(6f)); setOnClickListener { v -> (v as ShareGlyph).fly(); v.postDelayed({ shareSheet() }, 380) }
        }
        top.addView(shareView, lin(dpi(34), dpi(34)).apply { rightMargin = dpi(8) })
        aboutView = label("i", 15f, Pal.muted, Fonts.bold).apply {
            gravity = Gravity.CENTER; contentDescription = "About"
            background = ripple(shape(0, dp(6f), dpi(1), Pal.line), dp(6f))
            setOnClickListener { about() }
        }
        top.addView(aboutView, lin(dpi(34), dpi(34)))
        // OWO's stage: maker plate, subtitle, banner and the dial module, with OWO on a see-through layer on top
        val head = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        head.addView(top, lin(MATCH, WRAP))
        val sub = caps("Battery & mains monitor  ·  " + LocalDate.now().format(DateTimeFormatter.ofPattern("EEE d MMM")))
        head.addView(sub, lin(MATCH, WRAP).apply { topMargin = dpi(4) })

        banner = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        module(banner, 14, Pal.red)
        banner.addView(caps("Action needed", Pal.red))
        bannerText = label("", 13.5f).apply { setLineSpacing(0f, 1.25f) }
        banner.addView(bannerText, lin(MATCH, WRAP).apply { topMargin = dpi(4) })
        head.addView(banner, lin(MATCH, WRAP).apply { topMargin = dpi(14) })

        // the meter, in its own module
        val mm = FrameLayout(this)
        module(mm, 8)
        meter = Meter(this)
        mm.addView(meter)
        meterBox = mm
        head.addView(mm, lin(MATCH, WRAP).apply { topMargin = dpi(30) })     // a little headroom: OWO walks the rim
        val stage = FrameLayout(this).apply { clipChildren = false; clipToPadding = false; translationZ = 1f }
        stage.addView(head, FrameLayout.LayoutParams(MATCH, WRAP))
        owo = Owo(this); stage.addView(owo, FrameLayout.LayoutParams(MATCH, MATCH))
        col.clipChildren = false; col.clipToPadding = false
        col.addView(stage, lin(MATCH, WRAP))
        fun inStage(v: View) = android.graphics.Rect(0, 0, v.width, v.height).also { stage.offsetDescendantRectToMyCoords(v, it) }
        fun textBox(v: TextView): RectF { val r = inStage(v); val l = v.layout
            var w = 0f; if (l != null) for (i in 0 until l.lineCount) w = maxOf(w, l.getLineRight(i))
            return RectF(r.left.toFloat(), r.top.toFloat(), r.left + v.paddingLeft + (if (l != null) w else r.width().toFloat()), r.bottom.toFloat()) }
        owo.scene(
            floors = {
                val t = textBox(title); val m = inStage(mm)
                val fl = mutableListOf(RectF(t.right + dp(14f), 0f, inStage(shareView).left - dp(6f), t.top + title.baseline + dp(3f)))   // beside "OWO VOLT"
                if (banner.visibility != View.VISIBLE) fl += RectF(m.left + dp(4f), 0f, m.right - dp(4f), m.top + dp(1f))   // the dial's top rim (not under a banner)
                fl
            },
            hide = { RectF(inStage(aboutView)) },
            avoid = { listOf(textBox(title), textBox(sub), RectF(inStage(meter)).apply { inset(dp(30f), dp(30f)) }) +
                (if (banner.visibility == View.VISIBLE) listOf(RectF(inStage(banner))) else emptyList()) },
            screws = { val m = inStage(mm); listOf(PointF(m.left + dp(8.5f), m.top + dp(8.5f)), PointF(m.right - dp(8.5f), m.top + dp(8.5f))) })
        owo.talk = { if (it.isNotEmpty()) owoSay(it) }
        updSlot = FrameLayout(this); col.addView(updSlot, lin(MATCH, WRAP))
        tipSlot = FrameLayout(this); col.addView(tipSlot, lin(MATCH, WRAP))

        // power-cut question (shows when an unplug is waiting for an answer)
        question = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        module(question, 16, Pal.amber)
        val qh = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        qh.addView(Led(this).apply { lit = true })
        qh.addView(caps("Was that a power cut?", Pal.amber), lin(WRAP, WRAP).apply { leftMargin = dpi(6) })
        question.addView(qh)
        qText = label("", 14.5f).apply { setLineSpacing(0f, 1.25f) }
        question.addView(qText, lin(MATCH, WRAP).apply { topMargin = dpi(6) })
        val qb = LinearLayout(this)
        qb.addView(key("Yes, power cut", Key.AMBER) { answer(Notes.ACT_YES_CUT) }, lin(0, WRAP, 1f).apply { rightMargin = dpi(6) })
        qb.addView(key("No, it was me") { answer(Notes.ACT_NO_CUT) }, lin(0, WRAP, 1f).apply { leftMargin = dpi(6) })
        question.addView(qb, lin(MATCH, WRAP).apply { topMargin = dpi(12) })
        col.addView(question, lin(MATCH, WRAP).apply { topMargin = dpi(12) })

        // 2 x 2 readouts
        val tl = ArrayList<Pair<TextView, TextView>>()
        for (pair in listOf(listOf("Temperature", "Voltage"), listOf("Health", "Current"))) {
            val row = LinearLayout(this)
            pair.forEachIndexed { i, name ->
                val cc = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                module(cc, 16)
                cc.addView(caps(name))
                val v = label("—", 24f, Pal.ink, Fonts.bold)
                val s = label("", 11.5f, Pal.muted)
                cc.addView(v, lin(MATCH, WRAP).apply { topMargin = dpi(6) }); cc.addView(s)
                tl += v to s
                row.addView(cc, lin(0, WRAP, 1f).apply { if (i == 0) rightMargin = dpi(5) else leftMargin = dpi(5) })
            }
            col.addView(row, lin(MATCH, WRAP).apply { topMargin = dpi(10) })
        }
        tiles = tl

        // controls
        col.addView(caps("Controls"), lin(MATCH, WRAP).apply { topMargin = dpi(24); bottomMargin = dpi(8) })
        val set = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        module(set)
        val stepRow = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val sl = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        sl.addView(caps("Unplug alarm", Pal.ink))
        sl.addView(label("Set point on the dial (red mark)", 12.5f, Pal.muted), lin(WRAP, WRAP).apply { topMargin = dpi(3) })
        stepRow.addView(sl, lin(0, WRAP, 1f))
        fun stepKey(s: String, d: Int) = label(s, 18f, Pal.ink, Fonts.monoBold).apply {
            gravity = Gravity.CENTER
            background = ripple(shape(Pal.face, dp(6f), dpi(1), Pal.line), dp(6f))
            setOnClickListener { stepTarget(d); it.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP) }
        }
        stepRow.addView(stepKey("−", -5), lin(dpi(40), dpi(40)))
        tgt = label("", 18f, Pal.amber, Fonts.monoBold).apply { gravity = Gravity.CENTER }
        stepRow.addView(tgt, lin(dpi(64), WRAP))
        stepRow.addView(stepKey("+", 5), lin(dpi(40), dpi(40)))
        set.addView(stepRow)
        fun divider() = set.addView(View(this).apply { setBackgroundColor(Pal.line) },
            lin(MATCH, dpi(1)).apply { topMargin = dpi(14); bottomMargin = dpi(14) })
        fun breakerRow(title: String, sub: String, sw: Breaker, onTap: () -> Unit): LinearLayout {
            val r = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setOnClickListener { onTap() } }
            val l = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            l.addView(caps(title, Pal.ink)); l.addView(label(sub, 12.5f, Pal.muted), lin(WRAP, WRAP).apply { topMargin = dpi(3) })
            r.addView(l, lin(0, WRAP, 1f).apply { rightMargin = dpi(12) }); r.addView(sw)
            return r
        }
        divider()
        swVoice = Breaker(this)
        set.addView(breakerRow("Voice alerts", "Ava speaks every alarm", swVoice) {
            Volt.setVoice(this, !Volt.voice(this)); swVoice.set(Volt.voice(this), true); haptic() })
        divider()
        swLow = Breaker(this)
        set.addView(breakerRow("Low battery warnings", "At 20% and 10%, and when it runs hot", swLow) {
            Volt.setLowWarn(this, !Volt.lowWarn(this)); swLow.set(Volt.lowWarn(this), true); haptic() })
        divider()
        val tv = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        val tvl = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        tvl.addView(caps("Voice test", Pal.ink))
        tvl.addView(label("Says the current battery level", 12.5f, Pal.muted), lin(WRAP, WRAP).apply { topMargin = dpi(3) })
        tv.addView(tvl, lin(0, WRAP, 1f))
        tv.addView(key("Play") { testVoice() })
        set.addView(tv)
        col.addView(set, lin(MATCH, WRAP)); controls = set

        // anti-theft
        col.addView(caps("Anti-theft"), lin(MATCH, WRAP).apply { topMargin = dpi(24); bottomMargin = dpi(8) })
        theftCard = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        module(theftCard)
        val th = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        theftLed = Led(this, Pal.red)
        th.addView(theftLed)
        th.addView(caps("Charger guard", Pal.ink).apply { textSize = 12f }, lin(0, WRAP, 1f).apply { leftMargin = dpi(6) })
        theftCard.addView(th)
        theftSub = label("", 13.5f, alpha(Pal.ink, 0.8f)).apply { setLineSpacing(0f, 1.25f) }
        theftCard.addView(theftSub, lin(MATCH, WRAP).apply { topMargin = dpi(8) })
        theftBtn = label("", 12.5f, Pal.onAmber, Fonts.bold).apply {
            letterSpacing = 0.14f; gravity = Gravity.CENTER; setPadding(0, dpi(13), 0, dpi(13)); setOnClickListener { toggleTheft() }
        }
        theftCard.addView(theftBtn, lin(MATCH, WRAP).apply { topMargin = dpi(14) })
        col.addView(theftCard, lin(MATCH, WRAP))

        // outage log
        col.addView(caps("Outage log"), lin(MATCH, WRAP).apply { topMargin = dpi(24); bottomMargin = dpi(8) })
        cutNow = label("", 14f, Pal.onAmber, Fonts.monoBold).apply {
            visibility = View.GONE; setPadding(dpi(16), dpi(12), dpi(16), dpi(12)); background = shape(Pal.amber, dp(6f))
        }
        col.addView(cutNow, lin(MATCH, WRAP).apply { bottomMargin = dpi(10) })
        val cuts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        module(cuts)
        cutWeek = label("", 14f, Pal.ink, Fonts.monoBold)
        cuts.addView(cutWeek)
        cutList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        cuts.addView(cutList, lin(MATCH, WRAP).apply { topMargin = dpi(8) })
        col.addView(cuts, lin(MATCH, WRAP)); cutsBox = cuts
        col.addView(key("Power-cut report ›") { cutReport() }, lin(MATCH, WRAP).apply { topMargin = dpi(10) })
        col.addView(label("Every unplug asks: was that a power cut? No answer in 5 minutes counts as one (unless the full-battery alarm had rung). Tap an entry to remove it.",
            12f, Pal.muted).apply { setLineSpacing(0f, 1.3f) }, lin(MATCH, WRAP).apply { topMargin = dpi(10) })

        arcs = ArcLayer(this)
        frame.addView(arcs, FrameLayout.LayoutParams(MATCH, MATCH))
        setContentView(frame)
        title.postDelayed({ titleCrackle() }, 700)
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        VoltService.start(this)
    }

    /** opening the app: a short amber crackle across the title, with a quick second flash */
    private fun titleCrackle() {
        val o = arcs.topLeft(title); val w = title.paint.measureText(title.text.toString()) * 1.12f; val h = title.height.toFloat()
        val down = Bolt.rnd.nextBoolean()
        val y0 = o.y + h * (if (down) 0.25f else 0.75f); val y1 = o.y + h * (if (down) 0.75f else 0.25f)
        arcs.strike(o.x - dp(4f), y0, o.x + w, y1, forks = 1, life = 360, width = 0.8f)
        arcs.strike(o.x - dp(4f), y1, o.x + w * 0.8f, y0, forks = 0, life = 260, width = 0.6f, delay = 140)
    }

    /** charger plugged in while the app is open: a bolt from the lamp into the dial */
    private fun plugStrike() {
        val from = arcs.centre(lamp); val m = arcs.topLeft(meter)
        val toX = m.x + meter.width / 2f; val toY = m.y + meter.width * 0.40f + dp(22f)      // the needle hub
        arcs.strike(from.x, from.y, toX, toY, forks = 3, life = 460, width = 1.2f)
        arcs.strike(from.x, from.y, toX, toY, forks = 1, life = 300, width = 0.8f, delay = 120)
        arcs.flash()
        meter.postDelayed({ meter.kick() }, 120)
        if (android.os.Build.VERSION.SDK_INT >= 30) window.decorView.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
    }

    private fun haptic() = window.decorView.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)

    override fun onResume() {
        super.onResume()
        Updater.resume(this); Love.onReply = { replySheet(it) }; Love.resume(this)
        if (Crash.unseen(this)) owo.post { if (!isFinishing) crashSheet() }
        else { val nf = Love.newFriends(this)
            val ks = if (wasWelcomed) Love.newKeepsake(this) else 0     // never on top of the welcome tour
            if (ks > 0) owo.post { if (!isFinishing) keepsakeSheet(ks) }
            else if (nf > 0) owo.post { if (!isFinishing) cheerSheet() }
            else if (wasWelcomed && Love.shouldAskInvite(this)) owo.post { if (!isFinishing) inviteAskSheet() }
            else if (wasWelcomed && Brag.due(this) != null) Brag.due(this)?.let { m -> owo.post { if (!isFinishing) bragSheet(m) } }
            else if (wasWelcomed && !WhatsNew.shownNow && TipJar.due(this)) owo.post { if (!isFinishing) tipSheet() }
            else if (wasWelcomed && !WhatsNew.shownNow) Love.shareNudge(this)?.let { line -> owo.postDelayed({ if (!isFinishing) owo.say(line) }, 1800) }
        }
        Updater.check(this, "owo-volt", false) { r -> updStrip(); r?.let { offerUpdate(it) } }
        owoTest(intent)
        lastTouch = System.currentTimeMillis(); factsThisVisit = 0; owo.removeCallbacks(idle); owo.postDelayed(idle, 5_000)
        show(Volt.read(this, registerReceiver(batt, IntentFilter(Intent.ACTION_BATTERY_CHANGED))))
        refreshToggles(false); tick.run()
        // Play build has no Accessibility keep-alive (Play bans it)
        val keepAlive = BuildConfig.PLAY || (Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: "")
            .contains("$packageName/")
        val battOk = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
        when {
            !keepAlive -> {
                bannerText.text = "Keep-alive is off, so the phone may freeze OWO Volt. Tap, then Accessibility → OWO VOLT keep-alive → On."
                banner.setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                banner.visibility = View.VISIBLE
            }
            !battOk -> {
                bannerText.text = if (BuildConfig.PLAY) "Battery saver can stop OWO Volt. Tap, then Battery → Unrestricted."
                    else "Battery saver can stop OWO Volt. Tap to let it run in the background."
                // Play build has no direct battery-exemption request: it opens OWO Volt's own settings page
                banner.setOnClickListener { startActivity(if (BuildConfig.PLAY) Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
                    else Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName"))) }
                banner.visibility = View.VISIBLE
            }
            else -> banner.visibility = View.GONE
        }
        if (BuildConfig.DEBUG) banner.visibility = View.GONE        // the OWO test copy has no keep-alive by design
    }

    override fun onPause() { owo.removeCallbacks(idle); Love.onReply = null; Love.pause(this); try { unregisterReceiver(batt) } catch (_: Exception) {}; tickH.removeCallbacksAndMessages(null); Widgets.refresh(this); super.onPause() }

    private fun show(b: Volt.Batt?) {
        b ?: return
        if (lastPlugged == false && b.plugged) { meter.post { plugStrike() }; owo.react("plug"); owoSay(OwoLines.plug(), true) }
        if (lastPlugged == true && !b.plugged) owo.react("unplug")
        lastPlugged = b.plugged
        val hot = b.tempC >= Volt.HOT_C
        val isFull = b.plugged && (b.full || b.level >= 100)
        if (lastFull == false && isFull) { owo.react("full"); owoSay(OwoLines.full(), true) }
        if (lastHot == false && hot) { owo.react("hot"); owoSay(OwoLines.hot(), true) }
        lastFull = isFull; lastHot = hot; lastBatt = b
        meter.level = b.level; meter.charging = b.plugged && !b.full; meter.hot = hot; meter.full = b.full || (b.plugged && b.level >= 100)
        meter.target = Volt.target(this)
        meter.status = when {
            hot -> "TOO HOT"; meter.full -> "FULL · UNPLUG"
            // FULL IN (Volt feature #2)
            b.plugged -> "CHARGING" + (Health.fullIn(this, b, Volt.target(this))?.let { " · ${if (Volt.target(this) >= 100) "FULL" else "${Volt.target(this)}%"} IN ${if (it < 60) "$it MIN" else "${it / 60} H ${it % 60} MIN"}" } ?: (b.mA?.let { " · ${abs(it)} mA" } ?: ""))
            else -> "ON BATTERY" + (b.mA?.let { " · ${abs(it)} mA" } ?: "")
        }
        meter.invalidate()
        val (temp, volt, health, cur) = tiles
        temp.first.text = "%.1f°C".format(b.tempC)
        temp.first.setTextColor(if (hot) Pal.red else Pal.ink)
        temp.second.text = if (hot) "Too hot, unplug" else "Normal under ${Volt.HOT_C.toInt()}°C"
        volt.first.text = "%.2f V".format(b.volts); volt.second.text = "Cell voltage"
        // REAL HEALTH (Volt feature #1): measured capacity vs what it was built to hold
        val (meas, des) = Health.capacity(this)
        if (b.health == "GOOD" && meas != null && des != null) {
            val pct = (meas * 100 / des).coerceAtMost(100)
            health.first.text = "$pct%"; health.first.setTextColor(if (pct >= 80) Pal.green else if (pct >= 65) Pal.amber else Pal.red)
            health.second.text = "%,d of %,d mAh · %.0f cycles".format(meas, des, Health.cycles(this))
        } else {
            health.first.text = b.health
            health.first.setTextColor(if (b.health == "GOOD") Pal.green else Pal.red)
            health.second.text = if (meas == null && b.health == "GOOD") "Measuring… (a few charges)" else "Reported by the phone"
        }
        val m = b.mA
        if (m == null) { cur.first.text = "—"; cur.second.text = "Not shown on this phone" }
        else {
            val a = abs(m)
            cur.first.text = "$a mA"
            cur.second.text = "%s · %.1f W".format(if (b.plugged) "In" else "Out", a * b.volts / 1000)
        }
    }

    /** POWER-CUT REPORT (Volt feature #3): week, month, longest, worst day, hours of light lost */
    private fun cutReport() {
        val (dlg, box) = openSheet()
        val cuts = Volt.cuts(this); val now = System.currentTimeMillis()
        val month = java.util.Calendar.getInstance().apply { set(java.util.Calendar.DAY_OF_MONTH, 1); set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0) }.timeInMillis
        fun inside(from: Long) = cuts.filter { it.end >= from }.sumOf { it.end - maxOf(it.start, from) }
        box.addView(label("Power-cut report", 24f, Pal.ink, Fonts.bold))
        box.addView(label("From everything Volt has logged on this phone.", 13f, Pal.muted), lin(MATCH, WRAP).apply { bottomMargin = dpi(14) })
        fun stat(name: String, v: String, sub: String = "") = box.addView(LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dpi(9), 0, dpi(9))
            addView(LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL; addView(caps(name)); if (sub.isNotEmpty()) addView(label(sub, 12f, Pal.muted)) }, lin(0, WRAP, 1f))
            addView(label(v, 18f, Pal.amber, Fonts.monoBold)) }, lin(MATCH, WRAP))
        val week = cuts.filter { it.end >= Volt.weekStart() }; val mon = cuts.filter { it.end >= month }
        stat("This week", Volt.dur(inside(Volt.weekStart())), "${week.size} cut${if (week.size == 1) "" else "s"}")
        stat("This month", Volt.dur(inside(month)), "${mon.size} cut${if (mon.size == 1) "" else "s"}")
        cuts.maxByOrNull { it.end - it.start }?.let { stat("Longest ever", Volt.dur(it.end - it.start), Volt.clock(it.start)) }
        val byDay = cuts.groupBy { java.text.SimpleDateFormat("EEE d MMM", java.util.Locale.UK).format(java.util.Date(it.start)) }.mapValues { e -> e.value.sumOf { it.end - it.start } }
        byDay.maxByOrNull { it.value }?.let { stat("Worst day", Volt.dur(it.value), it.key) }
        val wd = cuts.groupBy { java.text.SimpleDateFormat("EEEE", java.util.Locale.UK).format(java.util.Date(it.start)) }.mapValues { e -> e.value.sumOf { it.end - it.start } }
        if (cuts.size >= 5) wd.maxByOrNull { it.value }?.let { stat("Cuts love", it.key + "s", "the day with the most off-time") }
        val hr = cuts.groupBy { java.util.Calendar.getInstance().apply { timeInMillis = it.start }.get(java.util.Calendar.HOUR_OF_DAY) }.maxByOrNull { it.value.size }
        if (cuts.size >= 5 && hr != null) stat("Usual start", "%02d:00".format(hr.key), "charge up before then")
        if (cuts.isEmpty()) box.addView(label("No cuts logged yet. Lucky you!", 15f, Pal.muted), lin(MATCH, WRAP).apply { topMargin = dpi(8) })
        else box.addView(label(listOf("The power company owes you ${Volt.dur(inside(month))} this month. Don't wait up for the refund.",
            "Every cut logged is one less argument about \"was it really that long?\"",
            "Charge before ${hr?.key?.let { "%02d:00".format(it) } ?: "the usual time"} and the next cut is just a nap.").random(), 13.5f, Pal.ink).apply { setPadding(0, dpi(14), 0, 0) })
        box.addView(key("Close") { dlg.dismiss() }, lin(MATCH, WRAP).apply { topMargin = dpi(16) })
        dlg.show()
    }

    private val voice by lazy { Voice(this) }
    private fun testVoice() {
        val lvl = Volt.read(this, registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)))?.level ?: 0
        if (!voice.say(listOf("check_$lvl"))) android.widget.Toast.makeText(this, "Voice clip missing", android.widget.Toast.LENGTH_SHORT).show()
    }

    /** answer the power-cut question from the app (same path as the notification buttons) */
    private fun answer(act: String) {
        haptic()
        Brain.work({ Brain.action(applicationContext, act) }) { out -> Brain.perform(this, out, voice, { null }) {}; if (!isDestroyed) refreshCuts() }
    }

    private fun toggleTheft() {
        haptic()
        if (Theft.armed(this)) { VoltService.start(this, VoltService.ACT_DISARM) }
        else {
            val kg = getSystemService(android.app.KeyguardManager::class.java)
            val plugged = (registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
                ?.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
            when {
                !kg.isDeviceSecure -> ask("Screen lock needed",
                    "Unlocking the phone is what stops the alarm. With swipe-to-unlock, a thief could stop it too.\n\nSet a PIN, pattern or password first.",
                    "Open settings", "Later") { startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS)) }
                !plugged -> android.widget.Toast.makeText(this, "Plug in the charger first, then arm.", android.widget.Toast.LENGTH_LONG).show()
                else -> {
                    val need = arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
                        .filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
                    if (need.isNotEmpty()) requestPermissions(need.toTypedArray(), 2)   // for filming the thief
                    VoltService.start(this, VoltService.ACT_ARM)
                }
            }
        }
        theftBtn.postDelayed({ refreshToggles(true) }, 400)
    }

    private fun stepTarget(d: Int) {
        Volt.setTarget(this, Volt.target(this) + d); refreshToggles(false)
        meter.target = Volt.target(this); meter.invalidate()
    }

    private fun refreshToggles(animate: Boolean) {
        tgt.text = "${Volt.target(this)}%"
        swVoice.set(Volt.voice(this), animate); swLow.set(Volt.lowWarn(this), animate)
        val armed = Theft.armed(this)
        if (lastArmed != null && lastArmed != armed) owoSay(if (armed) OwoLines.guard() else OwoLines.disarm(), true)
        lastArmed = armed; owo.guard = armed || testGuard
        theftLed.lit = armed
        theftSub.text = if (armed) "ARMED. If the charger is pulled while the phone is locked, a siren sounds and the front camera films whoever did it. Unlocking stops it."
            else "Arm it while charging in a public place. Pulling the charger while the phone is locked sets off a siren and films the thief."
        (theftCard.background as? ModuleBg)?.let { it.border = if (armed) Pal.red else Pal.line; theftCard.invalidate() }
        theftBtn.text = if (armed) "DISARM" else "ARM THE GUARD"
        theftBtn.setTextColor(if (armed) Pal.ink else Pal.onAmber)
        theftBtn.background = ripple(if (armed) shape(0, dp(6f), dpi(1), Pal.line) else shape(Pal.red, dp(6f)), dp(6f))
    }

    private fun refreshCuts() {
        val now = System.currentTimeMillis()
        val q = Brain.pendingQuestion(this)
        if (q == null) question.visibility = View.GONE else {
            val s = q.start; val e = q.end
            val left = ((q.deadline - now) / 60000 + 1).coerceIn(1, 5)
            val auto = if (q.afterAlarm) "No answer in $left min = it was you (the full-battery alarm had rung)."
                else "No answer in $left min = counted as a power cut."
            qText.text = (if (e == 0L) "Charger unplugged at ${Volt.clock(s).substringAfter(' ')}. "
                else "Charger was off ${Volt.clock(s)} → ${Volt.clock(e).substringAfter(' ')} (${Volt.dur(e - s)}). ") + auto
            question.visibility = View.VISIBLE
        }
        val start = Volt.cutStart(this)
        bg.storm = start > 0
        owo.cut = start > 0 || testCut
        if (lastCut > 0 && start == 0L) Volt.cuts(this).lastOrNull()?.let { c -> owo.react("back"); owoSay(OwoLines.back(Volt.dur(c.end - c.start)), true) }
        else if (lastCut == 0L && start > 0) owoSay(OwoLines.cut(Volt.dur(now - start)), true)
        lastCut = start
        if (start > 0) { cutNow.text = "⚡ POWER OFF · ${Volt.dur(now - start).uppercase()} SO FAR"; cutNow.visibility = View.VISIBLE }
        else cutNow.visibility = View.GONE
        val cuts = Volt.cuts(this)
        val week = cuts.filter { it.end >= Volt.weekStart() }
        val total = week.sumOf { it.end - maxOf(it.start, Volt.weekStart()) }
        cutWeek.text = if (week.isEmpty()) "THIS WEEK  ·  NO CUTS" else
            "THIS WEEK  ·  ${week.size} CUT${if (week.size == 1) "" else "S"}  ·  ${Volt.dur(total).uppercase()}"
        cutList.removeAllViews()
        if (cuts.isEmpty()) cutList.addView(label("Nothing logged yet.", 13.5f, Pal.muted))
        val shown = cuts.takeLast(8).reversed()
        val longest = (shown.maxOfOrNull { it.end - it.start } ?: 1L).coerceAtLeast(1L)
        for (c in shown) {
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL; setPadding(0, dpi(9), 0, dpi(9))
                background = ripple(null, dp(4f))
                setOnClickListener { removeCut(c) }
            }
            val r = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
            r.addView(label("${Volt.clock(c.start)} → ${Volt.clock(c.end).substringAfter(' ')}" +
                if (c.how == "manual") "  ✎" else "", 13f, alpha(Pal.ink, 0.85f), Fonts.mono), lin(0, WRAP, 1f))
            r.addView(label(Volt.dur(c.end - c.start), 13f, Pal.amber, Fonts.monoBold))
            box.addView(r)
            val bar = FrameLayout(this).apply { background = shape(alpha(Pal.amber, 0.10f), dp(2f)) }
            bar.addView(View(this).apply { background = shape(alpha(Pal.amber, 0.7f), dp(2f)); pivotX = 0f
                scaleX = ((c.end - c.start).toFloat() / longest).coerceIn(0.02f, 1f) }, FrameLayout.LayoutParams(MATCH, MATCH))
            box.addView(bar, lin(MATCH, dpi(3)).apply { topMargin = dpi(6) })
            cutList.addView(View(this).apply { setBackgroundColor(Pal.line) }, lin(MATCH, dpi(1)))
            cutList.addView(box, lin(MATCH, WRAP))
        }
    }

    private fun removeCut(c: Volt.Cut) = ask("Remove this entry?",
        "${Volt.clock(c.start)} → ${Volt.clock(c.end).substringAfter(' ')}  (${Volt.dur(c.end - c.start)})\n\nUse this for unplugs that were wrongly logged as power cuts.",
        "Remove", "Keep", danger = true) { Volt.removeCut(this, c.start); refreshCuts() }

    private fun about() = aboutSheet(
        "OWO Volt", "Battery & mains monitor",
        "Tells you when to unplug, times every power cut you confirm, and guards your phone while it charges in public.",
        listOf("VOICE" to "Ava, a Microsoft neural voice (pre-recorded with edge-tts). Not affiliated with Microsoft."),
        "StarScientist7/owo-volt", onUpdate = { checkUpdates() }, onSupport = { supportSheet() }, onBackup = { backupSheet() }, onTour = { tour() })

    /** "Tell OWO what you think": anonymous, straight to STAR's inbox (kept and sent later when offline) */
    private fun feedbackCard(box: LinearLayout, dlg: android.app.Dialog) {
        box.addView(caps("Tell OWO what you think", Pal.amber).apply { textSize = 12f })
        fun field(h: String, lines: Int) = android.widget.EditText(this).apply {
            hint = h; setHintTextColor(alpha(Pal.muted, 0.85f)); setTextColor(Pal.ink); textSize = 15f; typeface = Fonts.main
            background = shape(alpha(Pal.ink, 0.06f), dp(6f), dpi(1), alpha(Pal.ink, 0.14f))
            setPadding(dpi(14), dpi(12), dpi(14), dpi(12)); gravity = Gravity.TOP or Gravity.START
            if (lines == 1) isSingleLine = true else minLines = lines
            filters = arrayOf(android.text.InputFilter.LengthFilter(if (lines == 1) 120 else 1000))
        }
        val msg = field("An idea, a bug, a kind word…", 3)
        val reach = field("How can STAR reach you? (optional)", 1)
        box.addView(msg, lin(MATCH, WRAP).apply { topMargin = dpi(12) })
        box.addView(reach, lin(MATCH, WRAP).apply { topMargin = dpi(8) })
        val note = label("Anonymous, unless you add a way to reach you.", 12.5f, Pal.muted).apply { gravity = Gravity.CENTER }
        var busy = false
        box.addView(key("Send to OWO", Key.AMBER) {
            val m = msg.text.toString().trim()
            if (m.length < 2) { msg.requestFocus(); note.text = "Write a few words first." }
            else if (!busy) {
                busy = true; note.text = "Sending…"
                Love.feedback(this, m, reach.text.toString()) { ok ->
                    busy = false; dlg.dismiss(); owo.react("full")
                    owoSay(if (ok) "thank you! STAR will read this ♥" else "got it! it's saved and will reach STAR soon ♥", true)
                }
            }
        }, lin(MATCH, WRAP).apply { topMargin = dpi(12) })
        box.addView(note, lin(MATCH, WRAP).apply { topMargin = dpi(8) })
        box.addView(label("Prefer email? starscientist.contact@gmail.com", 12.5f, Pal.muted).apply {
            gravity = Gravity.CENTER; setPadding(0, dpi(6), 0, dpi(6)); paintFlags = paintFlags or android.graphics.Paint.UNDERLINE_TEXT_FLAG
            setOnClickListener {
                val mail = "starscientist.contact@gmail.com"
                try { startActivity(android.content.Intent(android.content.Intent.ACTION_SENDTO,
                    android.net.Uri.parse("mailto:$mail?subject=" + android.net.Uri.encode("OWO VOLT feedback")))) }
                catch (_: Exception) {
                    getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("email", mail))
                    note.text = "No email app here, so the address is copied ✓"
                }
            }
        }, lin(MATCH, WRAP).apply { topMargin = dpi(2) })
        box.addView(android.view.View(this).apply { setBackgroundColor(alpha(Pal.ink, 0.12f)) }, lin(MATCH, dpi(1)).apply { topMargin = dpi(20); bottomMargin = dpi(18) })
    }

    private val REQ_BACKUP = 4401
    private val REQ_RESTORE = 4402
    // ---- back up & restore (a .owo file the user keeps wherever they like) ----
    private fun backupSheet() {
        val (dlg, box) = openSheet()
        box.addView(caps("Back up & restore", Pal.amber).apply { textSize = 12f })
        box.addView(label("One small file with " + Backup.WHAT + ". Keep it somewhere safe (Downloads, Google Drive…) and restore it on a new phone.",
            14f, Pal.muted, Fonts.main).apply { setLineSpacing(0f, 1.25f) }, lin(MATCH, WRAP).apply { topMargin = dpi(10) })
        box.addView(key("Back up now", Key.AMBER) { dlg.dismiss()
            try { startActivityForResult(android.content.Intent(android.content.Intent.ACTION_CREATE_DOCUMENT).addCategory(android.content.Intent.CATEGORY_OPENABLE)
                .setType("application/octet-stream").putExtra(android.content.Intent.EXTRA_TITLE, Backup.fileName()), REQ_BACKUP) }
            catch (_: Exception) { toastIt("This phone has no file picker") } }, lin(MATCH, WRAP).apply { topMargin = dpi(20) })
        box.addView(key("Restore from a file") { dlg.dismiss()
            try { startActivityForResult(android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT).addCategory(android.content.Intent.CATEGORY_OPENABLE)
                .setType("*/*"), REQ_RESTORE) }
            catch (_: Exception) { toastIt("This phone has no file picker") } }, lin(MATCH, WRAP).apply { topMargin = dpi(10) })
        dlg.show()
    }

    private fun toastIt(t: String) = android.widget.Toast.makeText(this, t, android.widget.Toast.LENGTH_LONG).show()

    @Deprecated("simple and enough here")
    override fun onActivityResult(req: Int, res: Int, data: android.content.Intent?) {
        super.onActivityResult(req, res, data)
        val uri = data?.data
        if (res != RESULT_OK || uri == null || (req != REQ_BACKUP && req != REQ_RESTORE)) return
        if (req == REQ_BACKUP) {
            val ok = try { contentResolver.openOutputStream(uri, "wt")!!.use { it.write(Backup.export(this).toByteArray()) }; true } catch (_: Exception) { false }
            toastIt(if (ok) "Backed up ✓ Keep that file safe." else "Couldn't save there. Try another place?")
            if (ok) owo.react("full")
            return
        }
        val text = try { contentResolver.openInputStream(uri)!!.use { s -> s.readBytes().takeIf { it.size < 2_000_000 }?.toString(Charsets.UTF_8) } } catch (_: Exception) { null }
        if (text == null) { toastIt("Couldn't read that file."); return }
        val (dlg, box) = openSheet()
        box.addView(caps("Back up & restore", Pal.amber).apply { textSize = 12f })
        box.addView(label("This replaces " + Backup.WHAT + " on this phone with what's in the backup.", 14f, Pal.muted, Fonts.main).apply { setLineSpacing(0f, 1.25f) },
            lin(MATCH, WRAP).apply { topMargin = dpi(10) })
        box.addView(key("Restore it", Key.AMBER) { dlg.dismiss()
            val err = try { Backup.restore(this, text) } catch (_: Exception) { "Something in that backup didn't fit." }
            if (err != null) toastIt(err) else { toastIt("Restored ✓ Welcome back!"); recreate() } }, lin(MATCH, WRAP).apply { topMargin = dpi(20) })
        box.addView(key("Cancel") { dlg.dismiss() }, lin(MATCH, WRAP).apply { topMargin = dpi(10) })
        dlg.show()
    }

    /** once after an update: what changed, in a short list */
    private fun whatsNewSheet() {
        val (dlg, box) = openSheet()
        box.addView(caps("What's new ✨", Pal.amber).apply { textSize = 12f })
        box.addView(label("You're on ${Updater.current(this)}. Here's what OWO has been up to:", 13.5f, Pal.muted, Fonts.main), lin(MATCH, WRAP).apply { topMargin = dpi(6) })
        for ((t, l) in WhatsNew.ITEMS) {
            box.addView(label(t, 15.5f, Pal.amber, Fonts.main).apply { paint.isFakeBoldText = true }, lin(MATCH, WRAP).apply { topMargin = dpi(14) })
            box.addView(label(l, 14f, Pal.ink, Fonts.main).apply { setLineSpacing(0f, 1.25f) }, lin(MATCH, WRAP).apply { topMargin = dpi(2) })
        }
        box.addView(key("Got it, OWO", Key.AMBER) { dlg.dismiss() }, lin(MATCH, WRAP).apply { topMargin = dpi(22) })
        dlg.show(); owo.react("full")
    }

    /** a reply from STAR to this phone's feedback (shown once) */
    /** the app crashed last time: say sorry once, and offer to tell STAR what happened */
    /** Share: send the app itself (offline, no data for the friend) or just a link */
    private var wasWelcomed = false     // true from the second launch on: never ask for a code on top of the welcome

    private fun shareSheet() {
        Tour.used(this, "keepsakes")
        val (dlg, box) = openSheet()
        box.addView(caps("Share OWO Volt", Pal.amber).apply { textSize = 12f })
        Love.myCode(this)?.let { code ->
            val n = Love.brought(this)
            box.addView(label(if (n > 0) "Your invite code: $code · you've brought $n friend${if (n == 1) "" else "s"} 🏆" else "Your invite code: $code. Friends type it once and you get the credit 🏆",
                14f, Pal.ink, Fonts.main).apply { setLineSpacing(0f, 1.25f) }, lin(MATCH, WRAP).apply { topMargin = dpi(10) })
        }
        box.addView(android.widget.LinearLayout(this).apply { gravity = Gravity.CENTER
            for ((t, art, need) in listOf(Triple("Silver Pin", R.drawable.keepsake_pin, 5), Triple("Gold Crown", R.drawable.keepsake_crown, 20))) { val got = Love.friends(this@MainActivity) >= need
                addView(android.widget.ImageView(this@MainActivity).apply { setImageResource(art); alpha = if (got) 1f else 0.35f; if (!got) colorFilter = android.graphics.ColorMatrixColorFilter(android.graphics.ColorMatrix().apply { setSaturation(0f) }) }, android.widget.LinearLayout.LayoutParams(dpi(30), dpi(30)).apply { marginStart = dpi(8) })
                addView(label(t, 14f, Pal.ink, Fonts.main).apply { alpha = if (got) 1f else 0.35f; setPadding(dpi(6), 0, dpi(8), 0) }) }
        }, lin(MATCH, WRAP).apply { topMargin = dpi(12) })
        box.addView(label(Love.ladderLine(this), 13.5f, Pal.amber, Fonts.main).apply { gravity = Gravity.CENTER }, lin(MATCH, WRAP).apply { topMargin = dpi(6) })
        if (Love.canThankFriend(this)) box.addView(label("Got a friend's code? Type it here ›", 14.5f, Pal.amber, Fonts.main).apply { setPadding(0, dpi(12), 0, dpi(2)); setOnClickListener { dlg.dismiss(); inviteAskSheet() } }, lin(MATCH, WRAP))
        box.addView(key("Send the app itself", Key.AMBER) { dlg.dismiss(); if (!ShareApp.sendApk(this)) ShareApp.send(this) }, lin(MATCH, WRAP).apply { topMargin = dpi(20) })
        box.addView(label(ShareApp.offlineLine(this), 14f, Pal.muted, Fonts.main).apply { setLineSpacing(0f, 1.25f) }, lin(MATCH, WRAP).apply { topMargin = dpi(10) })
        box.addView(label("Send a link instead", 15f, Pal.ink, Fonts.main).apply { gravity = Gravity.CENTER; setPadding(0, dpi(16), 0, dpi(6)); setOnClickListener { dlg.dismiss(); ShareApp.send(this@MainActivity) } }, lin(MATCH, WRAP))
        box.addView(label("Not now", 15f, Pal.muted, Fonts.main).apply { gravity = Gravity.CENTER; setPadding(0, dpi(10), 0, dpi(6)); setOnClickListener { dlg.dismiss() } }, lin(MATCH, WRAP))
        dlg.show()
    }

    /** asked once, on a new install's second launch: who sent you OWO? (credits the friend's code) */
    private fun inviteAskSheet() {
        Love.askedInvite(this)
        val (dlg, box) = openSheet()
        box.addView(caps("Did a friend send you OWO?", Pal.amber).apply { textSize = 12f })
        box.addView(label("Type their invite code. They get a trophy, you get OWO's eternal gratitude.", 15f, Pal.ink, Fonts.main).apply { setLineSpacing(0f, 1.3f) },
            lin(MATCH, WRAP).apply { topMargin = dpi(12) })
        val code = android.widget.EditText(this).apply {
            hint = "Their code, like K7F2X"; setHintTextColor(alpha(Pal.muted, 0.85f)); setTextColor(Pal.ink); textSize = 17f; typeface = Fonts.main
            background = shape(alpha(Pal.ink, 0.06f), dp(6f), dpi(1), alpha(Pal.ink, 0.14f)); setPadding(dpi(14), dpi(12), dpi(14), dpi(12))
            isSingleLine = true; inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            filters = arrayOf(android.text.InputFilter.LengthFilter(8), android.text.InputFilter.AllCaps()); letterSpacing = 0.12f
        }
        box.addView(code, lin(MATCH, WRAP).apply { topMargin = dpi(14) })
        val why = label("", 13.5f, Pal.muted, Fonts.main).apply { visibility = View.GONE }
        box.addView(why, lin(MATCH, WRAP).apply { topMargin = dpi(8) })
        var busy = false
        box.addView(key("Thank my friend", Key.AMBER) {
            if (busy) return@key
            busy = true; why.visibility = View.GONE
            Love.redeem(this, code.text.toString()) { r ->
                busy = false
                if (r == null) { dlg.dismiss(); android.widget.Toast.makeText(this, "Done! Your friend just got a trophy 🏆", android.widget.Toast.LENGTH_LONG).show() }
                else { why.text = r; why.visibility = View.VISIBLE }
            }
        }, lin(MATCH, WRAP).apply { topMargin = dpi(14) })
        box.addView(label("No, I found it myself", 15f, Pal.muted, Fonts.main).apply { gravity = Gravity.CENTER; setPadding(0, dpi(14), 0, dpi(6)); setOnClickListener { dlg.dismiss() } }, lin(MATCH, WRAP))
        dlg.show()
    }

    /** a milestone reached: a square card for socials (each milestone offered once) */
    private fun bragSheet(n: Int) {
        val bmp = Brag.card(this, n)
        val (dlg, box) = openSheet()
        box.addView(caps("Show it off? ⚡", Pal.amber).apply { textSize = 12f })
        box.addView(label("A card for your socials. Your friends see you beat the dark, OWO gets a tiny ad. Everyone wins.", 14.5f, Pal.muted, Fonts.main).apply { setLineSpacing(0f, 1.25f) }, lin(MATCH, WRAP).apply { topMargin = dpi(10) })
        val pic = android.widget.ImageView(this).apply {
            setImageBitmap(bmp); scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            clipToOutline = true; outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(v: View, o: android.graphics.Outline) { o.setRoundRect(0, 0, v.width, v.height, dp(14f)) }
            }
        }
        box.addView(pic, lin(dpi(270), dpi(270)).apply { topMargin = dpi(16); gravity = Gravity.CENTER_HORIZONTAL })
        box.addView(key("Share it", Key.AMBER) { Brag.answered(this, n); dlg.dismiss(); Brag.share(this, bmp) }, lin(MATCH, WRAP).apply { topMargin = dpi(18) })
        box.addView(label("Not now", 15f, Pal.muted, Fonts.main).apply { gravity = Gravity.CENTER; setPadding(0, dpi(14), 0, dpi(6)); setOnClickListener { Brag.answered(this@MainActivity, n); dlg.dismiss() } }, lin(MATCH, WRAP))
        dlg.setOnCancelListener { Brag.answered(this, n) }
        dlg.show()
    }

    /** a friend used this phone's code: celebrate once, nudge another share */
    private fun cheerSheet() {
        val n = Love.brought(this)
        val (dlg, box) = openSheet()
        box.addView(caps("You brought a friend! 🏆", Pal.amber).apply { textSize = 12f })
        box.addView(label(if (n == 1) "Someone joined OWO with your invite code. OWO is proud of you." else "$n friends have joined OWO with your code. OWO is considering naming a sandwich after you.",
            16f, Pal.ink, Fonts.main).apply { setLineSpacing(0f, 1.3f) }, lin(MATCH, WRAP).apply { topMargin = dpi(12) })
        box.addView(key("Send it to one more", Key.AMBER) { dlg.dismiss(); shareSheet() }, lin(MATCH, WRAP).apply { topMargin = dpi(20) })
        box.addView(label("Nice", 15f, Pal.muted, Fonts.main).apply { gravity = Gravity.CENTER; setPadding(0, dpi(14), 0, dpi(6)); setOnClickListener { dlg.dismiss() } }, lin(MATCH, WRAP))
        dlg.show()
    }

    /** a keepsake reached (5 friends = Silver Pin, 20 = Gold Crown): shown once, a proper moment */
    private fun keepsakeSheet(tier: Int) {
        val n = Love.friends(this)
        val (dlg, box) = openSheet()
        if (tier >= 20 && !Perk.on) dlg.setOnDismissListener { if (!isFinishing) recreate() }   // switch the neon on
        box.addView(android.widget.ImageView(this).apply { setImageResource(if (tier >= 20) R.drawable.keepsake_crown else R.drawable.keepsake_pin); scaleX = .5f; scaleY = .5f; alpha = 0f; animate().scaleX(1f).scaleY(1f).alpha(1f).setStartDelay(150).setDuration(650).setInterpolator(android.view.animation.OvershootInterpolator(2.2f)).start() }, lin(dpi(150), dpi(150)).apply { gravity = Gravity.CENTER_HORIZONTAL })
        box.addView(caps(Love.keepsakeTitle(tier), Pal.amber).apply { textSize = 12f })
        box.addView(label(Love.keepsakeLine(tier, n) + (if (tier >= 20) "\n\nPerk unlocked: the neon panel, and OWO gets a gold hard hat. Safety first, style a close second." else ""),
            16f, Pal.ink, Fonts.main).apply { setLineSpacing(0f, 1.3f) }, lin(MATCH, WRAP).apply { topMargin = dpi(12) })
        box.addView(key("Show it off", Key.AMBER) { dlg.dismiss(); if (!Brag.shareKeepsake(this, tier)) shareSheet() }, lin(MATCH, WRAP).apply { topMargin = dpi(20) })
        box.addView(label("Wear it proudly", 15f, Pal.muted, Fonts.main).apply { gravity = Gravity.CENTER; setPadding(0, dpi(14), 0, dpi(6)); setOnClickListener { dlg.dismiss() } }, lin(MATCH, WRAP))
        dlg.show()
    }

    private fun crashSheet() {
        val (dlg, box) = openSheet()
        box.addView(caps("Oops, OWO tripped 🙈", Pal.amber).apply { textSize = 12f })
        box.addView(label("OWO tripped over a cable and the app closed. Sorry! A short note about what broke (nothing personal) is on its way to STAR, so the fix comes in the next update.", 16f, Pal.ink, Fonts.main).apply { setLineSpacing(0f, 1.3f) },
            lin(MATCH, WRAP).apply { topMargin = dpi(14) })
        box.addView(label("Remember what you tapped just before? Telling STAR gets it fixed twice as fast. (Fixing speed not scientifically measured.)", 14f, Pal.muted, Fonts.main).apply { setLineSpacing(0f, 1.25f) },
            lin(MATCH, WRAP).apply { topMargin = dpi(10) })
        box.addView(key("Tell STAR what happened", Key.AMBER) { dlg.dismiss(); supportSheet() }, lin(MATCH, WRAP).apply { topMargin = dpi(20) })
        box.addView(label("Not now", 15f, Pal.muted, Fonts.main).apply { gravity = Gravity.CENTER; setPadding(0, dpi(14), 0, dpi(6)); setOnClickListener { dlg.dismiss() } }, lin(MATCH, WRAP))
        dlg.show()
    }

    private fun replySheet(r: Love.Reply) {
        val (dlg, box) = openSheet()
        dlg.setOnDismissListener { Love.replyRead(this, r.id) }      // counted as read only once it was on screen
        box.addView(caps("STAR replied ♥", Pal.amber).apply { textSize = 12f })
        if (r.quote.isNotBlank()) box.addView(label("You wrote: “${r.quote}”", 13.5f, Pal.muted, Fonts.main).apply { setLineSpacing(0f, 1.25f) },
            lin(MATCH, WRAP).apply { topMargin = dpi(12) })
        box.addView(label(r.message, 16.5f, Pal.ink, Fonts.main).apply { setLineSpacing(0f, 1.3f); setTextIsSelectable(true) },
            lin(MATCH, WRAP).apply { topMargin = dpi(14) })
        box.addView(key("Thanks, OWO", Key.AMBER) { dlg.dismiss() }, lin(MATCH, WRAP).apply { topMargin = dpi(20) })
        dlg.show(); owo.react("full")
    }

    /** right after a happy moment: a tip (or, where tipping can't work, a friend share). Once a month at most. */
    private fun tipSheet() {
        val (dlg, box) = openSheet()
        val tip = TipJar.canTip(this)
        box.addView(caps("OWO did good today? ⚡", Pal.amber).apply { textSize = 12f })
        box.addView(label(TipJar.line(this), 14.5f, Pal.muted, Fonts.main).apply { setLineSpacing(0f, 1.25f) }, lin(MATCH, WRAP).apply { topMargin = dpi(10) })
        val go: () -> Unit = if (tip) ({ supportSheet() }) else ({ shareSheet() })
        box.addView(key(if (tip) "Tip STAR ☕" else "Tell a friend", Key.AMBER) { TipJar.answered(this, true); dlg.dismiss(); go() }, lin(MATCH, WRAP).apply { topMargin = dpi(18) })
        box.addView(label("Maybe later", 15f, Pal.muted, Fonts.main).apply { gravity = Gravity.CENTER; setPadding(0, dpi(14), 0, dpi(6)); setOnClickListener { TipJar.answered(this@MainActivity, false); dlg.dismiss() } }, lin(MATCH, WRAP))
        dlg.setOnCancelListener { TipJar.answered(this, false) }
        dlg.show()
    }

    private fun supportSheet() {
        val (dlg, box) = openSheet()
        feedbackCard(box, dlg)
        box.addView(caps("Support OWO", Pal.amber).apply { textSize = 12f })
        box.addView(label(Support.NOTE, 14f, alpha(Pal.ink, 0.85f)).apply { gravity = Gravity.CENTER; setLineSpacing(0f, 1.3f) },
            lin(MATCH, WRAP).apply { topMargin = dpi(12) })
        box.addView(label(Support.SOON, 14f, alpha(Pal.ink, 0.85f)).apply { gravity = Gravity.CENTER; setLineSpacing(0f, 1.3f) },
            lin(MATCH, WRAP).apply { topMargin = dpi(14) })
        box.addView(key("Tell a friend", Key.AMBER) { dlg.dismiss(); shareSheet() }, lin(MATCH, WRAP).apply { topMargin = dpi(16) })
        dlg.show()
    }

    private fun offerUpdate(r: Updater.Release) {
        val (dlg, box) = openSheet()
        box.addView(caps("Update available", Pal.amber).apply { textSize = 12f })
        box.addView(label("MODEL ${r.version}", 26f, Pal.ink, Fonts.bold).apply { letterSpacing = 0.12f }, lin(WRAP, WRAP).apply { topMargin = dpi(8) })
        box.addView(label("Installed: ${Updater.current(this)}", 13.5f, Pal.muted, Fonts.mono))
        if (r.notes.isNotBlank()) box.addView(label(r.notes.replace("**", "").take(600), 13.5f, alpha(Pal.ink, 0.85f)).apply {
            setLineSpacing(0f, 1.3f) }, lin(MATCH, WRAP).apply { topMargin = dpi(14) })
        val ready = Updater.ready(this, r)
        val info = label(if (ready) "Already downloaded · installs in seconds"
            else "%.1f MB".format(r.size / 1048576.0) + if (Updater.metered(this)) " · on mobile data" else " · on Wi-Fi", 13f, Pal.muted, Fonts.mono).apply { gravity = Gravity.CENTER }
        box.addView(info, lin(MATCH, WRAP).apply { topMargin = dpi(16) })
        box.addView(key(if (ready) "Install now" else "Update now", Key.AMBER) { Updater.start(this, r) { info.text = it } }, lin(MATCH, WRAP).apply { topMargin = dpi(10) })
        box.addView(key("Later") { Updater.later(this, r); dlg.dismiss() }, lin(MATCH, WRAP).apply { topMargin = dpi(10) })
        dlg.setOnDismissListener { updStrip() }
        dlg.show()
    }

    /** after "Later": a small strip stays until they update (says "ready" once it's pre-downloaded on Wi-Fi) */
    private fun updStrip() {
        updSlot.removeAllViews()
        val r = Updater.available(this) ?: return
        val ready = Updater.ready(this, r)
        updSlot.addView(LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL; setPadding(dpi(16), dpi(12), dpi(14), dpi(12))
            background = ripple(shape(alpha(Pal.amber, 0.08f), dp(6f), dpi(1), alpha(Pal.amber, 0.5f)), dp(6f))
            addView(Led(this@MainActivity).apply { lit = true })
            addView(label("MODEL ${r.version} " + (if (ready) "READY TO INSTALL" else "IS OUT"), 12.5f, Pal.ink, Fonts.bold).apply { letterSpacing = 0.08f },
                lin(0, WRAP, 1f).apply { leftMargin = dpi(8) })
            addView(label(if (ready) "INSTALL →" else "UPDATE →", 12f, Pal.amber, Fonts.bold))
            setOnClickListener { offerUpdate(r) }
        }, FrameLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dpi(14) })
    }

    private fun checkUpdates() {
        if (!Updater.online(this)) { android.widget.Toast.makeText(this, "No internet right now", android.widget.Toast.LENGTH_SHORT).show(); return }
        Updater.check(this, "owo-volt", true) { r ->
            if (r != null) offerUpdate(r)
            else android.widget.Toast.makeText(this, "You're up to date (v${Updater.current(this)})", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    // ---------------------------------------------------------------- OWO
    private var entered = false
    override fun onWindowFocusChanged(f: Boolean) {
        super.onWindowFocusChanged(f)
        if (!f || entered) return
        entered = true
        owo.postDelayed({ owo.enter() }, 900)
        owo.postDelayed({ if (Tour.welcomed(this)) greetLine() }, 3000)
        scroll.postDelayed({ welcomeOrTip() }, 1600)
    }
    private var lastSay = 0L; private var lastTouch = 0L; private var lastFact = 0L; private var factsThisVisit = 0
    private fun owoSay(text: String, force: Boolean = false) {
        if (!::owo.isInitialized) return
        val now = System.currentTimeMillis()
        if (!force && now - lastSay < 20_000) return
        lastSay = now; owo.say(text)
    }
    /** a hello on opening, at most every 30 min (a cut, the guard or heat come first) */
    private fun greetLine() {
        val pr = getSharedPreferences("owo", MODE_PRIVATE)
        if (System.currentTimeMillis() - pr.getLong("greeted", 0) < 30 * 60_000) return
        val b = lastBatt; val h = java.time.LocalTime.now().hour
        val line = when {
            Volt.cutStart(this) > 0 || Theft.armed(this) -> return        // he already said it when the screen opened
            b != null && b.tempC >= Volt.HOT_C -> return
            b != null && !b.plugged && b.level <= 20 -> OwoLines.low(b.level)
            h >= 22 || h < 5 -> OwoLines.late()
            h in 5..10 -> OwoLines.morning()
            else -> return
        }
        pr.edit().putLong("greeted", System.currentTimeMillis()).apply()
        owoSay(line, force = true)
    }
    override fun dispatchTouchEvent(e: android.view.MotionEvent): Boolean { lastTouch = System.currentTimeMillis(); return super.dispatchTouchEvent(e) }
    /** idle for 45 s: a short fact (at most every 3 minutes, 3 per visit) */
    private val idle = object : Runnable {
        override fun run() {
            val now = System.currentTimeMillis()
            if (now - lastTouch > 45_000 && now - lastFact > 180_000 && factsThisVisit < 3 && hasWindowFocus()) {
                lastFact = now; factsThisVisit++; owoSay(OwoLines.fact())
            }
            owo.postDelayed(this, 5_000)
        }
    }
    /** test copies only: adb shell am start -f 0x20000000 -n com.owo.volt.test/com.owo.volt.MainActivity --es owo_act meter */
    private fun owoTest(i: Intent?) {
        if (!BuildConfig.DEBUG) return
        val a = i?.getStringExtra("owo_act") ?: return
        i.removeExtra("owo_act")
        owo.postDelayed({
            when (a) {
                "plug" -> { owo.react("plug"); owoSay(OwoLines.plug(), true) }
                "full" -> { owo.react("full"); owoSay(OwoLines.full(), true) }
                "hot" -> { owo.react("hot"); owoSay(OwoLines.hot(), true) }
                "cut" -> { testCut = true; owo.cut = true; owoSay(OwoLines.cut("12 min"), true) }
                "back" -> { testCut = false; owo.cut = false; owo.react("back"); owoSay(OwoLines.back("2 h 10 min"), true) }
                "guard" -> { testGuard = true; owo.guard = true; owoSay(OwoLines.guard(), true) }
                "unguard" -> { testGuard = false; owo.guard = false; owoSay(OwoLines.disarm(), true) }
                "morning" -> owoSay(OwoLines.morning(), true)
                "fact" -> owoSay(OwoLines.fact(), true)
                "tour" -> tour()
                "welcome" -> Tour.welcome(this, "OWO Volt") { tour() }
                "tip" -> { tipSlot.removeAllViews(); tipSlot.addView(Tour.tipCard(this, scroll, (tips().firstOrNull { it.id.startsWith("promo") } ?: tips().first())),
                    FrameLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dpi(14) }) }
                else -> owo.doAct(a)
            }
        }, 300)
    }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); setIntent(i) }

    // ---------------------------------------------------------------- showing people around
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { if (!Tour.back()) super.onBackPressed() }

    private var welcomedNow = false
    private fun welcomeOrTip() {
        if (welcomedNow || isFinishing) return
        welcomedNow = true
        if (!Tour.welcomed(this)) { WhatsNew.mark(this); Tour.welcome(this, "OWO Volt") { tour() }; return }
        if (WhatsNew.due(this)) { whatsNewSheet(); return }
        val t = Tour.pickTip(this, tips()) ?: return
        tipSlot.addView(Tour.tipCard(this, scroll, t), FrameLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dpi(14) })
    }

    private fun stDial() = Stop("the dial", "Battery level, charging current and heat at a glance. The red mark is your unplug alarm.", { listOf(meterBox) })
    private fun stControls() = Stop("controls", "Move the red mark with − and +, and switch Ava's voice and the low-battery warnings on or off.", { listOf(controls) })
    private fun stGuard() = Stop("charger guard", "Charging in public? Arm it. If someone pulls the charger while the phone is locked, a siren sounds and the front camera films them.", { listOf(theftCard) })
    private fun stCuts() = Stop("outage log", "Every unplug asks: was that a power cut? Confirmed cuts are timed and kept here.", { listOf(cutsBox) })
    private fun stAbout() = Stop("share and  i ", "The paper plane shares OWO Volt with a friend. The  i  holds updates, Support OWO, and this tour again.", { listOf(shareView, aboutView) },
        extra = "Show me the About page" to { Tour.aboutNext = true; about() })
    private fun stKeep() = Stop("keepsakes", "Friends who type your invite code earn you keepsakes: 5 friends get you the Silver Pin, 20 get you the Gold Crown plus the neon panel. Your code and how close you are live under the paper plane.", { listOf(shareView) })
    private fun tourStops() = listOf(stDial(), stControls(), stGuard(), stCuts(), stKeep(), stAbout())
    private fun tour() { scroll.smoothScrollTo(0, 0); Tour.run(this, scroll, tourStops()) }

    private fun has(pkg: String) = try { packageManager.getPackageInfo(pkg, 0); true } catch (e: Exception) { false }
    private val site = "https://starscientist7.github.io/owo/"
    /** OWO recommends his siblings, but only the apps this phone doesn't already have */
    private fun promos() = listOf(
        Triple("com.owo.tik", "promo_tik", "My friend OWO TIK saves videos, songs and pictures from a link in almost any app, in the best quality, and shows the data cost first."),
        Triple("com.owo.buzz", "promo_buzz", "OWO Buzz is an alarm that only vibrates: it wakes you without waking the whole room."),
        Triple("com.owo.planner", "promo_planner", "OWO Planner turns big goals into small steps, with streaks and keepsakes to earn."),
        Triple("com.owo.sentinel", "promo_sentinel", "If a thief swaps your SIM, OWO Sentinel quietly texts you where your phone is."),
    ).filter { !has(it.first) }.map { (_, id, text) -> Tip(id, text, link = "Get it free →" to site) }

    /** two Volt tips, then one OWO sibling, and so on */
    private fun tips(): List<Tip> {
        val t = listOfNotNull(
            if (Love.friends(this) >= 20) null else Tip("keepsakes", "Bring 5 friends with your invite code and you get the Silver Pin. Bring 20 for the Gold Crown and the neon panel. Bragging rights included.", stKeep()),
            Tip("target", "Set the red mark to 80% or 90%: Ava tells you to unplug before the battery sits at full for hours.", stControls()),
            Tip("guard", "Charging at a café or in class? Arm the charger guard before you look away.", stGuard()),
            Tip("cuts", "Logged a power cut by mistake? Tap it in the outage log to remove it.", stCuts()),
            Tip("hot", "Over 45°C the dial turns red. Take the phone out of the sun or off the charger for a while."),
            Tip("voice", "Tap Play under Voice test to hear Ava read your battery level.", stControls()),
            Tip("about", "Tap  i  to check for updates or replay this tour.", stAbout()))
        val pr = promos().shuffled().toMutableList(); val out = ArrayList<Tip>()
        t.forEachIndexed { i, tip -> out += tip; if (i % 2 == 1 && pr.isNotEmpty()) out += pr.removeAt(0) }
        return out + pr
    }
}
