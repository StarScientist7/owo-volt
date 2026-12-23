package com.owo.volt

// OWO Volt "instrument panel" kit: graphite, one warm amber filament colour,
// signal red only for danger, green only for full/safe. Cockpit font: B612 (Airbus, SIL OFL).

import android.animation.ValueAnimator
import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.roundToInt

/** VOLT's perk for the Gold Crown (20 friends): a neon instrument panel and a gold hard hat for OWO */
object Perk { var on = false }

/** the graphite panel; crown holders get the neon one */
object Pal {
    val bg get() = (if (Perk.on) 0xFF05070D else 0xFF0D0E10).toInt()
    val panel get() = (if (Perk.on) 0xFF0C1120 else 0xFF16181B).toInt()
    val face get() = (if (Perk.on) 0xFF080C18 else 0xFF121417).toInt()
    val line get() = (if (Perk.on) 0xFF1C2A4A else 0xFF2A2E33).toInt()
    val screw get() = (if (Perk.on) 0xFF2C3A5C else 0xFF3A3F46).toInt()
    val ink get() = (if (Perk.on) 0xFFE4F2FF else 0xFFE9E5DA).toInt()
    val muted get() = (if (Perk.on) 0xFF7C8CAB else 0xFF7E838A).toInt()
    val amber get() = (if (Perk.on) 0xFF2FE3FF else 0xFFF2A541).toInt()
    val red get() = (if (Perk.on) 0xFFFF4F8B else 0xFFE5484D).toInt()
    val green get() = (if (Perk.on) 0xFF3BFF8F else 0xFF4CB86B).toInt()
    val onAmber get() = (if (Perk.on) 0xFF031018 else 0xFF15110A).toInt()
}

object Fonts {
    lateinit var main: Typeface; lateinit var bold: Typeface
    lateinit var mono: Typeface; lateinit var monoBold: Typeface
    fun load(ctx: Context) {
        Perk.on = Love.friends(ctx) >= 20     // every screen and widget loads the fonts first
        if (::main.isInitialized) return
        main = Typeface.createFromAsset(ctx.assets, "fonts/b612.ttf")
        bold = Typeface.createFromAsset(ctx.assets, "fonts/b612-bold.ttf")
        mono = Typeface.createFromAsset(ctx.assets, "fonts/b612-mono.ttf")
        monoBold = Typeface.createFromAsset(ctx.assets, "fonts/b612-mono-bold.ttf")
    }
}

fun Context.dp(v: Float) = v * resources.displayMetrics.density
fun Context.dpi(v: Number) = dp(v.toFloat()).roundToInt()
fun alpha(c: Int, a: Float) = (c and 0x00FFFFFF) or ((a * 255).roundToInt() shl 24)
fun shape(color: Int, radius: Float, stroke: Int = 0, strokeColor: Int = 0) = GradientDrawable().apply {
    setColor(color); cornerRadius = radius; if (stroke > 0) setStroke(stroke, strokeColor)
}
fun ripple(content: Drawable?, radius: Float) =
    RippleDrawable(ColorStateList.valueOf(alpha(Pal.amber, 0.18f)), content, shape(Color.WHITE, radius))
fun Context.label(text: CharSequence, sp: Float, color: Int = Pal.ink, tf: Typeface = Fonts.main) = TextView(this).apply {
    this.text = text; textSize = sp; setTextColor(color); typeface = tf
}
/** engraved label: small, bold, wide-spaced capitals */
fun Context.caps(text: String, color: Int = Pal.muted) = label(text.uppercase(), 10f, color, Fonts.bold).apply {
    letterSpacing = 0.22f
}
fun lin(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)
const val MATCH = -1
const val WRAP = -2

/** A panel module: graphite plate, hairline border, four screw heads in the corners. */
class ModuleBg(private val ctx: Context, var border: Int = Pal.line, var fill: Int = Pal.panel,
               private val screws: Boolean = true) : Drawable() {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()
    override fun draw(c: Canvas) {
        val b = bounds; val rad = ctx.dp(6f); val sw = ctx.dp(1f)
        r.set(b.left + sw / 2, b.top + sw / 2, b.right - sw / 2, b.bottom - sw / 2)
        p.style = Paint.Style.FILL
        p.shader = LinearGradient(0f, r.top, 0f, r.bottom, lighten(fill, 0.035f), fill, Shader.TileMode.CLAMP)
        c.drawRoundRect(r, rad, rad, p); p.shader = null
        p.style = Paint.Style.STROKE; p.strokeWidth = sw; p.color = border
        c.drawRoundRect(r, rad, rad, p)
        if (!screws) return
        val i = ctx.dp(8f); val sr = ctx.dp(2.3f)
        for ((x, y) in listOf(r.left + i to r.top + i, r.right - i to r.top + i, r.left + i to r.bottom - i, r.right - i to r.bottom - i)) {
            p.style = Paint.Style.FILL; p.color = Pal.screw; c.drawCircle(x, y, sr, p)
            p.style = Paint.Style.STROKE; p.strokeWidth = ctx.dp(0.8f); p.color = Pal.bg
            c.drawLine(x - sr * 0.7f, y + sr * 0.7f, x + sr * 0.7f, y - sr * 0.7f, p)
        }
    }
    private fun lighten(c: Int, f: Float): Int {
        fun ch(s: Int) = ((c shr s and 0xFF) + (255 - (c shr s and 0xFF)) * f).roundToInt().coerceIn(0, 255) shl s
        return (c and 0xFF000000.toInt()) or ch(16) or ch(8) or ch(0)
    }
    override fun setAlpha(a: Int) {}
    override fun setColorFilter(cf: ColorFilter?) {}
    @Deprecated("Deprecated in Java") override fun getOpacity() = PixelFormat.TRANSLUCENT
}

fun Context.module(v: View, pad: Int = 18, border: Int = Pal.line) = v.apply {
    background = ModuleBg(this@module, border)
    setPadding(dpi(pad), dpi(pad), dpi(pad), dpi(pad))
}

enum class Key { AMBER, RED, GHOST }

/** a hardware-style key */
fun Context.key(t: String, kind: Key = Key.GHOST, click: () -> Unit) =
    label(t.uppercase(), 12.5f, when (kind) { Key.GHOST -> Pal.ink; else -> Pal.onAmber }, Fonts.bold).apply {
        letterSpacing = 0.14f; gravity = Gravity.CENTER
        setPadding(dpi(16), dpi(13), dpi(16), dpi(13))
        val body = when (kind) {
            Key.AMBER -> shape(Pal.amber, dp(6f)); Key.RED -> shape(Pal.red, dp(6f))
            Key.GHOST -> shape(0, dp(6f), dpi(1), Pal.line)
        }
        background = ripple(body, dp(6f))
        setOnClickListener { click() }
    }

/** a small indicator lamp */
class Led(ctx: Context, var color: Int = Pal.amber) : View(ctx) {
    var lit = false
        set(v) { field = v; invalidate() }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(context.dpi(14), context.dpi(14))
    override fun onDraw(c: Canvas) {
        val cx = width / 2f; val cy = height / 2f; val r = context.dp(3.5f)
        if (lit) {
            p.shader = RadialGradient(cx, cy, r * 2f, intArrayOf(alpha(color, 0.55f), alpha(color, 0f)), null, Shader.TileMode.CLAMP)
            c.drawCircle(cx, cy, r * 2f, p); p.shader = null
        }
        p.color = if (lit) color else alpha(color, 0.18f)
        c.drawCircle(cx, cy, r, p)
    }
}

/** breaker-style toggle with a lamp: off = dark, on = amber block slid right */
class Breaker(ctx: Context) : View(ctx) {
    var on = false
        private set
    private var pos = 0f
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()
    fun set(v: Boolean, animate: Boolean) {
        on = v
        if (!animate) { pos = if (v) 1f else 0f; invalidate(); return }
        ValueAnimator.ofFloat(pos, if (v) 1f else 0f).apply {
            duration = 160; interpolator = DecelerateInterpolator()
            addUpdateListener { pos = it.animatedValue as Float; invalidate() }; start()
        }
    }
    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(context.dpi(54), context.dpi(30))
    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat(); val rad = context.dp(5f)
        r.set(0f, 0f, w, h)
        p.style = Paint.Style.FILL; p.color = Pal.face; c.drawRoundRect(r, rad, rad, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = context.dp(1f); p.color = if (on) alpha(Pal.amber, 0.7f) else Pal.line
        c.drawRoundRect(r, rad, rad, p)
        val k = context.dp(3f); val kw = w * 0.5f - k
        val x = k + (w - 2 * k - kw) * pos
        r.set(x, k, x + kw, h - k)
        p.style = Paint.Style.FILL
        p.color = blend(Pal.screw, Pal.amber, pos)
        c.drawRoundRect(r, rad * 0.6f, rad * 0.6f, p)
        // grip lines on the block
        p.color = alpha(Pal.bg, 0.5f); p.strokeWidth = context.dp(1f)
        for (i in -1..1) { val gx = r.centerX() + i * context.dp(3.5f); c.drawLine(gx, r.top + k, gx, r.bottom - k, p) }
    }
    private fun blend(a: Int, b: Int, t: Float): Int {
        fun ch(s: Int) = ((a shr s and 0xFF) * (1 - t) + (b shr s and 0xFF) * t).roundToInt() shl s
        return ch(24) or ch(16) or ch(8) or ch(0)
    }
}

/** graphite background: faint blueprint grid, a warm glow behind the meter,
 *  and a distant storm behind the panels while a power cut is running */
class PanelBg(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    var storm = false
        set(v) { if (field != v) { field = v; next = android.os.SystemClock.uptimeMillis() + 1200; invalidate() } }
    private var bolts: List<Pair<Path, Float>> = emptyList()
    private var born = 0L; private var next = 0L; private var again = 0L
    override fun onDraw(c: Canvas) {
        base(c)
        if (!storm) return
        val now = android.os.SystemClock.uptimeMillis()
        val w = width.toFloat(); val h = height.toFloat()
        if (now >= next) {
            val x0 = w * (0.1f + Bolt.rnd.nextFloat() * 0.8f)
            bolts = Bolt.strike(x0, -10f, x0 + (Bolt.rnd.nextFloat() - 0.5f) * w * 0.6f, h * (0.45f + Bolt.rnd.nextFloat() * 0.4f), w * 0.30f, 3)
            born = now; next = now + 4000 + Bolt.rnd.nextInt(8000)
            again = if (Bolt.rnd.nextFloat() < 0.45f) now + 130 else 0L
        }
        if (again in 1..now) { born = now; again = 0L }
        val age = now - born
        if (age < 520) {
            p.color = alpha(Pal.ink, 0.045f * (1f - age / 520f)); c.drawRect(0f, 0f, w, h, p)   // sheet lightning
            Bolt.draw(c, context, bolts, Pal.amber, 0.5f * (1f - age / 520f) * (if ((age / 50) % 2 == 0L) 1f else 0.5f), 1.3f)
            postInvalidateOnAnimation()
        } else postInvalidateDelayed((minOf(next, if (again > 0) again else next) - now).coerceAtLeast(16))
    }
    private fun base(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        p.shader = LinearGradient(0f, 0f, 0f, h, 0xFF121316.toInt(), Pal.bg, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, p)
        p.shader = RadialGradient(w / 2, h * 0.36f, w * 0.75f, intArrayOf(alpha(Pal.amber, 0.07f), alpha(Pal.amber, 0f)),
            null, Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, p); p.shader = null
        p.color = alpha(Pal.ink, 0.025f); p.strokeWidth = 1f
        val g = context.dp(24f)
        var x = 0f; while (x < w) { c.drawLine(x, 0f, x, h, p); x += g }
        var y = 0f; while (y < h) { c.drawLine(0f, y, w, y, p); y += g }
    }
}

fun Context.scrim() = View(this).apply {
    background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
        intArrayOf(Pal.bg, alpha(Pal.bg, 0.92f), alpha(Pal.bg, 0f)))
}

@Suppress("DEPRECATION")
fun Activity.panelWindow() {
    window.statusBarColor = Color.TRANSPARENT
    window.navigationBarColor = Pal.bg
    window.setBackgroundDrawable(ColorDrawable(Pal.bg))
    window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
}

/** bottom sheet styled as a pull-out panel */
fun Activity.openSheet(): Pair<Dialog, LinearLayout> {
    val dlg = Dialog(this)
    val r = dp(10f)
    val box = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dpi(22), dpi(10), dpi(22), dpi(26))
        background = GradientDrawable().apply {
            setColor(Pal.panel); setStroke(dpi(1), Pal.line)
            cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
        }
    }
    box.addView(View(this).apply { background = shape(Pal.screw, dp(2f)) },
        lin(dpi(38), dpi(4)).apply { bottomMargin = dpi(18) })
    dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)
    dlg.setContentView(ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(box) })
    dlg.window!!.apply {
        setBackgroundDrawable(ColorDrawable(0))
        setLayout(MATCH, WRAP); setGravity(Gravity.BOTTOM)
        if (android.os.Build.VERSION.SDK_INT >= 35) { val t0 = box; val pb0 = t0.paddingBottom   // Android 15+ (edge to edge): keep the sheet clear of the nav bar and keyboard
            decorView.setOnApplyWindowInsetsListener { v, ins -> t0.setPadding(t0.paddingLeft, t0.paddingTop, t0.paddingRight, pb0 + ins.getInsets(android.view.WindowInsets.Type.navigationBars() or android.view.WindowInsets.Type.ime()).bottom); v.onApplyWindowInsets(ins) } }
        setWindowAnimations(android.R.style.Animation_InputMethod); setDimAmount(0.6f)
    }
    return dlg to box
}

fun Activity.ask(title: String, msg: String, yes: String, no: String?, danger: Boolean = false, onYes: () -> Unit) {
    val (dlg, box) = openSheet()
    box.addView(caps(title, if (danger) Pal.red else Pal.amber).apply { textSize = 12f; gravity = Gravity.CENTER })
    box.addView(label(msg, 15f, Pal.ink).apply { gravity = Gravity.CENTER; setLineSpacing(0f, 1.3f) },
        lin(MATCH, WRAP).apply { topMargin = dpi(12) })
    box.addView(key(yes, if (danger) Key.RED else Key.AMBER) { dlg.dismiss(); onYes() }, lin(MATCH, WRAP).apply { topMargin = dpi(22) })
    if (no != null) box.addView(key(no) { dlg.dismiss() }, lin(MATCH, WRAP).apply { topMargin = dpi(10) })
    dlg.show()
}

fun Activity.aboutSheet(name: String, tagline: String, blurb: String, rows: List<Pair<String, String>>, repo: String,
                        onUpdate: (() -> Unit)? = null, onSupport: (() -> Unit)? = null, love: Boolean = false, onTour: (() -> Unit)? = null, onBackup: (() -> Unit)? = null) {
    val (dlg, box) = openSheet()
    val stops = ArrayList<Stop>(); val details = ArrayList<View>()      // the About tour, built alongside the sheet
    box.addView(ImageView(this).apply { setImageResource(applicationInfo.icon) }, lin(dpi(64), dpi(64)))
    box.addView(label(name.uppercase(), 24f, Pal.ink, Fonts.bold).apply { letterSpacing = 0.12f },
        lin(WRAP, WRAP).apply { topMargin = dpi(10) })
    val ver = packageManager.getPackageInfo(packageName, 0).versionName
    box.addView(caps("MODEL $ver", Pal.amber), lin(WRAP, WRAP).apply { topMargin = dpi(4) })
    box.addView(label(tagline, 14f, Pal.muted).apply { gravity = Gravity.CENTER }, lin(WRAP, WRAP).apply { topMargin = dpi(8) })
    box.addView(label(blurb, 14f, alpha(Pal.ink, 0.85f)).apply { gravity = Gravity.CENTER; setLineSpacing(0f, 1.3f) },
        lin(MATCH, WRAP).apply { topMargin = dpi(14) })
    // love tracker card is TIK-only now; Love.kt still sends the anonymous stats for OWO STATS
    box.addView(View(this), lin(1, dpi(14)))
    val all = listOf("PART OF" to "The OWO apps") + rows +
        listOf("FONT" to "B612 by Airbus / the B612 Project (SIL Open Font Licence)")   // SOURCE row removed (STAR, 2026-12-23)
    for ((k, v) in all) {
        box.addView(View(this).apply { setBackgroundColor(Pal.line) }, lin(MATCH, dpi(1)))
        val r = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dpi(11), 0, dpi(11)) }
        r.addView(caps(k), lin(dpi(92), WRAP))
        r.addView(label(v, 13.5f, if (k == "SOURCE") Pal.amber else Pal.ink), lin(0, WRAP, 1f))
        if (k == "SOURCE") r.setOnClickListener { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/$repo"))) }
        box.addView(r, lin(MATCH, WRAP)); details += r
    }
    stops += Stop("the details", "What this app is part of, its fonts, and its source code: tap SOURCE to see every line on GitHub.", { details })
    fun TextView.small() = apply { textSize = 11.5f; setPadding(dpi(14), dpi(10), dpi(14), dpi(10)) }   // slimmer keys
    onSupport?.let { f -> (key("Support & feedback ♥", Key.AMBER) { dlg.dismiss(); f() }.small()).let { b -> box.addView(b, lin(MATCH, WRAP).apply { topMargin = dpi(18) })
        stops += Stop("support & feedback", "Tell OWO what you think (an idea, a bug, a kind word), straight to the person who makes it. And if OWO helps you, a small tip is welcome. Totally optional.", { listOf(b) }) } }
    box.addView(Love.shareRow(this, { t, s, c -> label(t, s, c) }, Pal.ink, Pal.muted, Pal.amber, Pal.line, ask = { off -> countsOffSheet(off) }))
    // the little tools: one row of drawn tiles instead of a stack of buttons (room for more later, same height)
    val tools = LinearLayout(this)
    val doodles = mutableListOf<Doodle>()
    fun tile(word: String, d: Doodle, go: () -> Unit) {
        val t = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            setPadding(0, dpi(12), 0, dpi(10)); background = shape(Pal.face, dp(6f), dpi(1), Pal.line)
            contentDescription = word; isClickable = true
            setOnClickListener { d.sketch(0, 300); performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY); postDelayed({ dlg.dismiss(); go() }, 330) }
        }
        t.addView(d, lin(dpi(40), dpi(40)))
        t.addView(TextView(this).apply { text = word; textSize = 10.5f; setTextColor(Pal.muted); typeface = Fonts.mono; gravity = Gravity.CENTER; isAllCaps = true; letterSpacing = 0.12f },
            lin(MATCH, WRAP).apply { topMargin = dpi(6) })
        tools.addView(t, lin(0, WRAP, 1f).apply { if (tools.childCount > 0) leftMargin = dpi(8) })
        doodles += d
    }
    onUpdate?.let { f -> tile("Update", Doodle(this, "M80,50 C80,30 66,18 50,18 C34,18 20,30 20,50 C20,70 34,82 50,82 C62,82 72,76 78,66 M78,66 L80,80 M78,66 L66,70", accent = "M55,28 L40,53 L52,53 L46,72 L62,46 L50,46 Z", inkC = Pal.ink, accentC = Pal.amber), f) }
    onBackup?.let { f -> tile("Backup", Doodle(this, "M28,12 L62,12 L74,24 L74,88 L28,88 Z M38,12 L38,24 M48,12 L48,24 M58,12 L58,22", accent = "M51,38 L51,70 M40,59 L51,71 L62,59", inkC = Pal.ink, accentC = Pal.amber), f) }
    onTour?.let { f -> tile("Tour", Doodle(this, "M16,66 C16,42 32,26 50,26 C68,26 84,42 84,66 M22,48 L29,51 M50,26 L50,34 M78,48 L71,51 M34,32 L38,38 M66,32 L62,38 M14,74 L86,74", accent = "M50,66 L66,40", mark = "O50,66,4", inkC = Pal.ink, accentC = Pal.amber, markC = Pal.red), f) }
    if (tools.childCount > 0) {
        box.addView(tools, lin(MATCH, WRAP).apply { topMargin = dpi(10) })
        stops += Stop("the little tools", "UPDATE checks for a new version right now. BACKUP saves your settings and power-cut log to a file. TOUR replays the walk-through.", { listOf(tools) })
    }
    dlg.setOnShowListener { doodles.forEachIndexed { n, d -> d.sketch(250L + n * 110L) } }
    var touring = false
    dlg.setOnDismissListener { if (touring) Tour.back() }      // closing the sheet mid-About-tour ends that tour (only that one)
    dlg.show()
    if (Tour.aboutNext) { Tour.aboutNext = false
        box.postDelayed({ touring = true
            Tour.run(this, box.parent as ScrollView, stops, onEnd = { touring = false }, root = dlg.findViewById(android.R.id.content)) }, 450) }
}

/** the tiny "why" before counts go off, in this app's own sheet style */
fun Activity.countsOffSheet(off: () -> Unit) {
    val (dlg, box) = openSheet()
    box.addView(caps("Before you switch off…", Pal.amber).apply { textSize = 12f })
    box.addView(label(Love.WHY, 15f, Pal.ink, Fonts.main).apply { setLineSpacing(0f, 1.3f) }, lin(MATCH, WRAP).apply { topMargin = dpi(12) })
    box.addView(key("Keep sharing ♥", Key.AMBER) { dlg.dismiss() }, lin(MATCH, WRAP).apply { topMargin = dpi(18) })
    box.addView(label("Switch off", 15f, Pal.muted, Fonts.main).apply { gravity = Gravity.CENTER; setPadding(0, dpi(14), 0, dpi(6)); setOnClickListener { dlg.dismiss(); off() } }, lin(MATCH, WRAP))
    dlg.show()
}
