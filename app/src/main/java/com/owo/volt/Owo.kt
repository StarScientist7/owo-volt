package com.owo.volt

// OWO, the engineer edition: Volt's little mascot. Same OWO as in TIK, Buzz and Planner (two round "O"
// eyes, a "w" mouth), here in a small amber hard hat with a headlamp, on Volt's graphite instrument panel.
// Drawn in code, no images, never makes a sound. Lives on a see-through layer over the header:
//   floors = the gap between "OWO VOLT" and the (i), and the top rim of the dial module (he walks on it).
// Acts every 8-15 s: maintenance (tightens a corner screw), meter check (probes the dial), recharging
// himself (cable + battery icon), catching a spark in a jar, night nap (headlamp off).
// States from Volt: power cut running = he holds a lantern and the header dims around him;
// theft guard armed = he stands guard, headlamp on, eyes scanning. Never on the thief alarm screen.

import android.animation.ValueAnimator
import android.graphics.PointF
import android.graphics.RadialGradient
import android.graphics.Shader
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

class Owo(c: Context, private val portrait: Boolean = false) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val rr = RectF()
    private val moving = ValueAnimator.areAnimatorsEnabled()
    private val PIf = PI.toFloat()

    // ---- the scene (stage mode) ----
    private var floorsOf: (() -> List<RectF>)? = null
    private var hideOf: (() -> RectF?)? = null
    private var avoidOf: (() -> List<RectF>)? = null
    private var screwsOf: (() -> List<PointF>)? = null       // the dial module's two top screw heads
    fun scene(floors: () -> List<RectF>, hide: () -> RectF?, avoid: () -> List<RectF> = { emptyList() }, screws: () -> List<PointF> = { emptyList() }) {
        floorsOf = floors; hideOf = hide; avoidOf = avoid; screwsOf = screws
    }
    /** a power cut is running: he holds up a lantern and the header dims around him */
    var cut = false
        set(v) { if (field != v) { field = v; if (v) endAct(); kick() } }
    /** the theft guard is armed: he stands guard, headlamp on, eyes scanning */
    var guard = false
        set(v) { if (field != v) { field = v; if (v) endAct(); kick() } }

    // ---- speech ----
    private var speech = ""; private var speechT = -1f; private var speechDur = 0f
    private var speechLayout: android.text.StaticLayout? = null
    private val tp = android.text.TextPaint(Paint.ANTI_ALIAS_FLAG)
    private var held = ""
    private fun sayHeld() { if (held.isNotEmpty()) { val h = held; held = ""; postDelayed({ say(h) }, 900) } }
    fun say(text: String) {
        if (!portrait && !onStage && text.isNotBlank()) { held = text; return }   // not out yet: say it when he walks on
        if (portrait || !onStage || text.isBlank()) return
        speech = text; speechT = 0f; speechLayout = null
        speechDur = (2.4f + text.length * 0.055f).coerceIn(2.8f, 6.5f)
        if (!moving) postDelayed({ speech = ""; speechT = -1f; invalidate() }, (speechDur * 1000).toLong())
        kick(); invalidate()
    }
    var talk: ((String) -> Unit)? = null
    private fun floors() = floorsOf?.invoke()?.filter { it.width() >= body * 3.2f }.orEmpty()

    // ---- where he is ----
    private var x = -1f; private var gy = -1f
    private var target = -1f
    private var floor = 0
    private var face = -1f
    private var onStage = !moving || portrait
    private var last = 0L
    private var clock = 0f
    private var hopT = -1f; private var hx0 = 0f; private var hy0 = 0f; private var hx1 = 0f; private var hy1 = 0f; private var hopTo = 0
    private var hopDur = 0.6f

    private var nextBlink = 2f; private var blinkT = -1f
    private var nextGlance = 3f; private var look = 0f; private var lookTo = 0f; private var lookDown = 0f
    private var nextStroll = 6f
    private var jumpT = -1f; private var waveT = -1f; private var nodT = -1f
    // ---- picked up by a finger ----
    private var pressed = false; private var dragging = false
    private var downX = 0f; private var downY = 0f
    private var dragX = 0f; private var dragG = 0f; private var swing = 0f; private var lastDragX = 0f
    private var fallT = -1f; private var fx0 = 0f; private var fg0 = 0f; private var fx1 = 0f; private var fg1 = 0f
    private var fallFloor = 0; private var fallDur = 0.4f; private var landT = -1f
    private val slop = android.view.ViewConfiguration.get(c).scaledTouchSlop

    // ---- acts ----
    private var act = ""; private var actT = 0f; private var actReady = false; private var nextAct = 9f
    private class Bit(val x: Float, val glyph: String, val color: Int, val life: Float, val rise: Float, var t: Float = 0f, val dy: Float = 0f)
    private val bits = ArrayList<Bit>(); private var bitEvery = 0f
    private var count = 0
    private var propX = 0f                                  // where a prop (pot, steps, ember) stands

    private fun d(v: Float) = context.dp(v)
    private val body get() = d(13f)
    private val k get() = if (portrait) height / context.dp(56f) else 1f
    private val wide get() = width / k
    private fun cur() = floors().getOrNull(floor) ?: floors().firstOrNull()
    private fun lo() = (cur()?.left ?: 0f) + body * 1.5f
    private fun hi() = (cur()?.right ?: wide) - body * 1.5f

    init {
        contentDescription = "OWO, Volt's little mascot"
        if (portrait) nextAct = 1e9f
    }

    override fun onMeasure(w: Int, h: Int) =
        if (portrait) setMeasuredDimension(resolveSize(context.dpi(56), w), resolveSize(context.dpi(56), h))
        else setMeasuredDimension(MeasureSpec.getSize(w),
            if (MeasureSpec.getMode(h) == MeasureSpec.EXACTLY) MeasureSpec.getSize(h) else 0)

    fun wave() { if (moving) { waveT = 0f; kick() } }

    /** on opening: he hops down from behind the (i) onto the first floor that fits him */
    fun enter() {
        if (!moving || portrait) { onStage = true; place(); invalidate(); sayHeld(); return }
        if (onStage) return
        val f = floors().firstOrNull() ?: run { postDelayed({ enter() }, 800); return }   // layout not ready yet
        val h = hideOf?.invoke()
        onStage = true; floor = 0; face = -1f; sayHeld()
        if (h == null) { place(); kick(); return }
        x = h.centerX(); gy = h.bottom - d(2f)
        hx0 = x; hy0 = gy; hopTo = 0
        hx1 = (f.left + f.width() * (0.5f + Random.nextFloat() * 0.3f)).coerceIn(f.left + body * 1.5f, f.right - body * 1.5f)
        hy1 = f.bottom; hopDur = 0.75f; hopT = 0f
        kick()
    }
    private fun place() {
        if (portrait) return
        val f = floors().firstOrNull() ?: return
        floor = 0; gy = f.bottom; x = (lo() + hi()) / 2; target = x
    }

    // ---------------------------------------------------------------- reactions (called by Planner)
    fun react(what: String) {
        if (!onStage || portrait || !moving) return
        when (what) {
            "plug" -> { endAct(); jumpT = 0f; bits += Bit(x, "⚡", Pal.amber, 1.0f, d(18f)); startAct("cheer") }
            "unplug" -> { endAct(); lookTo = 0f; nodT = 0f; bits += Bit(x + body * 0.7f, "?", Pal.amber, 1.0f, d(14f)) }
            "full" -> { endAct(); jumpT = 0f; startAct("cheer") }
            "hot" -> { endAct(); startAct("fan") }
            "back" -> { endAct(); jumpT = 0f; startAct("cheer") }
        }
        kick()
    }

    // ---------------------------------------------------------------- touch
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (portrait || !onStage || !moving) return false
        val r = body
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val near = hopT < 0 && fallT < 0 && abs(e.x - x) < r * 2.2f && abs(e.y - (gy - r * 1.3f)) < r * 2.2f
                if (!near) return false
                pressed = true; downX = e.x; downY = e.y
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!pressed) return false
                if (!dragging && kotlin.math.hypot(e.x - downX, e.y - downY) > slop) {
                    dragging = true; parent?.requestDisallowInterceptTouchEvent(true)
                    endAct(); jumpT = -1f; waveT = -1f
                    lastDragX = x
                }
                if (dragging) { holdAt(e.x, e.y); kick() }
            }
            MotionEvent.ACTION_UP -> {
                if (dragging) drop()
                else if (pressed) {
                    val wasNapping = act == "nap"
                    endAct(); jumpT = 0f; waveT = if (wasNapping) -1f else 0f
                    if (wasNapping) bits += Bit(x, "!", Pal.amber, 0.9f, d(12f))
                    face = if (Random.nextBoolean()) -1f else 1f; kick(); performClick()
                    talk?.invoke(if (wasNapping) OwoLines.wake() else if (Random.nextInt(3) == 0) OwoLines.tap() else "")
                }
                pressed = false
            }
            MotionEvent.ACTION_CANCEL -> { if (dragging) drop(); pressed = false }
        }
        return true
    }

    private fun holdAt(fx: Float, fy: Float) {
        val r = body
        dragX = fx.coerceIn(r * 1.3f, width - r * 1.3f)
        dragG = (fy + r * 2.2f).coerceIn(r * 2.4f, height.toFloat() + r * 0.5f)
    }

    private fun drop() {
        dragging = false; pressed = false
        val fl = floors()
        if (fl.isEmpty()) { x = dragX; gy = dragG; target = x; return }
        val r = body
        fun cost(f: RectF): Float {
            val out = when { dragX < f.left -> f.left - dragX; dragX > f.right -> dragX - f.right; else -> 0f }
            val below = f.bottom - dragG
            return out + (if (below >= -r) below * 0.6f else -below * 2f)
        }
        val i = fl.indices.minBy { cost(fl[it]) }
        val f = fl[i]
        fx0 = dragX; fg0 = dragG
        fx1 = dragX.coerceIn(f.left + r * 1.5f, f.right - r * 1.5f); fg1 = f.bottom
        fallFloor = i
        fallDur = (0.18f + kotlin.math.sqrt(abs(fg1 - fg0) / d(300f))).coerceIn(0.18f, 0.6f)
        fallT = 0f; kick()
        if (Random.nextInt(3) == 0) talk?.invoke(OwoLines.drop())
    }
    override fun performClick(): Boolean { super.performClick(); return true }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        if (portrait) { x = wide / 2; target = x; return }
        if (onStage && gy < 0) post { place(); invalidate() }
    }

    // ---- runs only while visible ----
    private val seen = Rect()
    private fun visible() = isAttachedToWindow && windowVisibility == VISIBLE && isShown && getGlobalVisibleRect(seen)
    private var ticking = false
    private fun kick() { if (moving && !ticking) { ticking = true; last = 0L; postInvalidateOnAnimation() } }
    private val retry = Runnable { if (visible()) kick() else recheck() }
    private fun recheck() { removeCallbacks(retry); postDelayed(retry, 600) }
    override fun onWindowVisibilityChanged(v: Int) { super.onWindowVisibilityChanged(v); if (v == VISIBLE) kick() }
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        kick(); if (portrait) postDelayed({ wave() }, 250)
    }
    override fun onDetachedFromWindow() { removeCallbacks(retry); ticking = false; super.onDetachedFromWindow() }

    // ---------------------------------------------------------------- life
    private fun step(dt: Float) {
        clock += dt
        val napping = act == "nap" && actReady
        nextBlink -= dt
        if (nextBlink <= 0 && !napping) { blinkT = 0f; nextBlink = 2.5f + Random.nextFloat() * 2.5f; if (Random.nextInt(5) == 0) nextBlink = 0.35f }
        if (blinkT >= 0) { blinkT += dt; if (blinkT > 0.16f) blinkT = -1f }
        nextGlance -= dt
        if (guard && act.isEmpty()) { lookTo = sin(clock * 1.6f) * 1f; lookDown = 0f }
        else if (nextGlance <= 0 && act.isEmpty()) {
            lookTo = listOf(-1f, -0.5f, 0f, 0f, 0.5f, 1f).random(); lookDown = 0f
            nextGlance = 1.5f + Random.nextFloat() * 3f
        }
        look += (lookTo - look) * (dt * 6f).coerceAtMost(1f)
        bits.forEach { it.t += dt }; bits.removeAll { it.t > it.life }
        if (jumpT >= 0) { jumpT += dt; if (jumpT > 0.45f) jumpT = -1f }
        if (waveT >= 0) { waveT += dt; if (waveT > 1.1f) waveT = -1f }
        if (nodT >= 0) { nodT += dt; if (nodT > 0.5f) nodT = -1f }
        if (speechT >= 0) { speechT += dt; if (speechT > speechDur) { speechT = -1f; speech = "" } }
        if (portrait || !onStage) return

        if (landT >= 0) { landT += dt; if (landT > 0.3f) landT = -1f }
        if (dragging) {
            swing += ((lastDragX - dragX) * 0.9f - swing) * (dt * 8f).coerceAtMost(1f)
            lastDragX = dragX; lookTo = 0f
            return
        }
        if (fallT >= 0) {
            fallT += dt / fallDur
            if (fallT >= 1f) { fallT = -1f; x = fx1; gy = fg1; floor = fallFloor; target = x; landT = 0f; swing = 0f; nextStroll = 3f }
            return
        }
        if (hopT >= 0) {
            hopT += dt / hopDur
            if (hopT >= 1f) { hopT = -1f; x = hx1; gy = hy1; floor = hopTo; target = x; hopDur = 0.6f; landT = 0f }
            return
        }
        val fl = floors()
        if (fl.isEmpty()) return
        if (floor >= fl.size) { hopTo(nearest(fl)); return }
        // his floor moved under him (e.g. the name changed): if he's no longer on it, hop to the nearest one that fits
        val here = fl[floor]
        if (x < here.left + body * 0.5f || x > here.right - body * 0.5f || abs(gy - here.bottom) > body * 0.6f) {
            endAct(); hopTo(nearest(fl)); return
        }
        gy = here.bottom
        if (target > hi() + 1 && x <= hi() + 1) target = hi()      // the floor got shorter (e.g. a longer name)
        if (target < lo() - 1 && x >= lo() - 1) target = lo()
        if (x > hi() + body && act.isEmpty() && abs(target - x) < 1f) target = hi()

        if (act.isEmpty() && abs(target - x) < 1f && jumpT < 0) {
            nextAct -= dt
            if (nextAct <= 0) {
                val h = java.time.LocalTime.now().hour
                val pool = mutableListOf("meter", "charge", "spark")
                if (screwsOf?.invoke().orEmpty().isNotEmpty()) pool += "screw"
                if (h >= 22 || h < 5) { pool += "nap"; pool += "nap" }
                if (!cut && !guard) { val q = queued; queued = ""; startAct(q.ifEmpty { pool.random() }) } else nextAct = 6f
            }
        }
        if (act.isNotEmpty()) runAct(dt)

        if (act.isEmpty() && abs(target - x) < 1f && !guard) {
            nextStroll -= dt
            if (nextStroll <= 0) {
                nextStroll = 6f + Random.nextFloat() * 8f
                if (fl.size > 1 && Random.nextFloat() < 0.35f) hopTo((floor + 1) % fl.size)
                else target = lo() + Random.nextFloat() * (hi() - lo()).coerceAtLeast(0f)
            }
        }
        val dx = target - x
        if (abs(dx) >= 1f) {
            face = if (dx < 0) -1f else 1f; if (act.isEmpty()) lookTo = face
            x += dx.coerceIn(-d(32f) * dt, d(32f) * dt)
        }
    }

    private fun nearest(fl: List<RectF>): Int = fl.indices.minBy { i ->
        val f = fl[i]; val dx = when { x < f.left -> f.left - x; x > f.right -> x - f.right; else -> 0f }
        dx + abs(f.bottom - gy) }

    private fun hopTo(n: Int) {
        val f = floors().getOrNull(n) ?: return
        hx0 = x; hy0 = gy; hopTo = n
        hx1 = (f.left + body * 1.5f + Random.nextFloat() * (f.width() - body * 3f).coerceAtLeast(0f))
        hy1 = f.bottom; hopT = 0f
        face = if (hx1 < x) -1f else 1f; lookTo = face
    }


    // ---------------------------------------------------------------- acts
    fun doAct(a: String) {
        if (!onStage || portrait || !moving) return
        endAct(); if (a == "hop") { if (hopT < 0) hopTo((floor + 1) % floors().size.coerceAtLeast(1)) } else startAct(a); kick()
    }

    private var screw: PointF? = null
    private var queued = ""            // an act to start once he has hopped where it happens
    private fun startAct(a: String) {
        act = a; actT = 0f; bitEvery = 0.2f; actReady = true; count = 0
        when (a) {
            "screw" -> {                                       // walk to a top corner screw of the dial module and stand beside it
                val fl = floors(); val sc = screwsOf?.invoke().orEmpty()
                val rim = fl.indexOfFirst { f -> sc.any { abs(it.y - f.bottom) < body * 2.5f } }
                if (rim < 0 || sc.isEmpty()) { endAct(); return }
                if (rim != floor) { hopTo(rim); endAct(); nextAct = 1.2f; queued = "screw"; return }
                val s = sc.minBy { abs(it.x - x) }; screw = s
                val side = if (s.x < (fl[rim].left + fl[rim].right) / 2) 1f else -1f    // stand on the inner side
                target = (s.x + side * body * 1.5f).coerceIn(lo(), hi()); face = -side; actReady = false
            }
            "spark" -> { val room = d(34f); if (x - lo() < room && hi() - x >= room) face = 1f else face = -1f; propX = x + face * body * 2.3f }
        }
    }
    private fun endAct() { act = ""; actReady = false; nextAct = 8f + Random.nextFloat() * 7f; lookDown = 0f }
    private fun runAct(dt: Float) {
        if (!actReady) {
            if (abs(target - x) < 1f) { actReady = true; screw?.let { face = if (it.x < x) -1f else 1f } } else return
        }
        actT += dt
        bitEvery -= dt
        when (act) {
            "screw" -> { lookTo = face; lookDown = 1f; if (actT > 3.4f && count == 0) { count = 1; bits += Bit(screw?.x ?: x, "✓", Pal.green, 1.0f, d(14f), dy = body * 1.2f) }
                if (actT > 4.2f) endAct() }
            "meter" -> { lookTo = 0.3f * face; lookDown = 1f; if (actT > 4.6f) endAct() }
            "charge" -> { lookTo = 0f; if (actT > 4.4f && count == 0) { count = 1; bits += Bit(x, "✦", Pal.amber, 0.9f, d(18f)) }; if (actT > 5.2f) endAct() }
            "spark" -> { lookTo = face; if (actT > 1.5f && count == 0) { count = 1; jumpT = 0f }; if (actT > 4.4f) endAct() }
            "fan" -> { lookTo = 0f; if (bitEvery <= 0 && actT < 3.6f) { bitEvery = 1.1f; bits += Bit(x + body * 0.95f, "💧", 0xFF8FC7FF.toInt(), 1.0f, -d(10f), dy = -body * 1.0f) }
                if (actT > 4.2f) endAct() }
            "nap" -> { if (bitEvery <= 0) { bitEvery = 0.9f; bits += Bit(x + body * 0.7f, listOf("z", "Z", "z").random(), Pal.muted, 2.2f, d(30f)) }
                if (actT > 9f) endAct() }
            "cheer" -> {
                if (bitEvery <= 0 && actT < 0.8f) { bitEvery = 0.12f
                    bits += Bit(x + (Random.nextFloat() - 0.5f) * body * 3f, "✦", listOf(Pal.amber, Pal.ink, Pal.green).random(), 0.9f, d(22f)) }
                if (actT > 1.4f) endAct()
            }
        }
    }

    // ---------------------------------------------------------------- drawing
    override fun onDraw(c: Canvas) {
        if (moving && ticking) {
            if (!visible()) { ticking = false; recheck(); return }
            val now = SystemClock.uptimeMillis()
            val dt = if (last == 0L) 0f else ((now - last) / 1000f).coerceAtMost(0.05f)
            last = now; step(dt)
            postInvalidateOnAnimation()
        }
        if (!onStage) return
        if (!portrait && gy < 0) return
        c.save(); c.scale(k, k)
        val r = body
        val hopping = hopT >= 0
        val walking = !hopping && abs(target - x) >= 1f
        var cxBase = x; var ground = if (portrait) height / k - d(5f) else gy
        var lift = 0f
        val held = dragging
        if (held) { cxBase = dragX; ground = dragG }
        if (fallT >= 0) { val t = fallT * fallT; cxBase = fx0 + (fx1 - fx0) * fallT; ground = fg0 + (fg1 - fg0) * t }
        if (hopping) { val t = hopT; cxBase = hx0 + (hx1 - hx0) * t; ground = hy0 + (hy1 - hy0) * t; lift = sin(PI * t).toFloat() * d(16f) }
        val hop = if (jumpT >= 0) sin(PI * jumpT / 0.45f).toFloat() * d(12f) else 0f
        val bob = if (walking) abs(sin(clock * 9f)) * d(1.8f) else 0f
        val napping = act == "nap" && actReady
        val breathe = when { !moving || walking -> 0f; napping -> sin(clock * 1.3f) * 0.06f; else -> sin(clock * 2.4f) * 0.035f }
        val nod = if (nodT >= 0) sin(PIf * nodT / 0.5f) * d(2f) else 0f
        val cx = cxBase
        val cy = ground - d(4f) - r - hop - bob - lift
        val airborne = held || fallT >= 0

        // power cut: the header dims, except a warm pool of light around his lantern
        if (cut && !portrait && !airborne) {
            val lx = cx + face * r * 1.3f; val ly = cy
            p.style = Paint.Style.FILL
            p.shader = RadialGradient(lx, ly, d(140f), intArrayOf(0x00000000, 0x00000000, 0x8C000000.toInt()), floatArrayOf(0f, 0.25f, 1f), Shader.TileMode.CLAMP)
            val dimTo = (floors().maxOfOrNull { it.bottom } ?: (height / k)) + d(1f)   // the header only, down to the dial's rim
            c.drawRect(0f, 0f, width / k, dimTo, p); p.shader = null
            p.shader = RadialGradient(lx, ly, d(46f), alpha(Pal.amber, 0.22f), 0x00000000, Shader.TileMode.CLAMP)
            c.drawCircle(lx, ly, d(46f), p); p.shader = null
        }
        c.save()
        if (!dragging && fallT < 0) hideOf?.invoke()?.let { h ->
            path.reset(); path.addRoundRect(RectF(h).apply { inset(-d(1.5f), -d(1.5f)) }, d(7f), d(7f), Path.Direction.CW)
            c.clipOutPath(path)
        }

        if (bits.isNotEmpty()) {
            p.style = Paint.Style.FILL; p.textAlign = Paint.Align.CENTER; p.typeface = Fonts.bold
            for (b in bits) {
                val f = b.t / b.life
                val zz = b.glyph == "z" || b.glyph == "Z"
                p.textSize = d(when { zz -> 11f + 5f * f; b.glyph == "💧" -> 9f; else -> 12f + 4f * f })
                p.color = alpha(b.color, (if (f < 0.15f) f / 0.15f else 1f - (f - 0.15f) / 0.85f).coerceIn(0f, 1f))
                val drift = if (zz) f * d(14f) else if (b.glyph == "💧") 0f else sin(b.t * 5f) * d(4f)
                c.drawText(b.glyph, b.x + drift, cy - r * 0.7f - f * b.rise + b.dy, p)
            }
        }
        if (actReady && !airborne) when (act) {
            "screw" -> drawScrewdriver(c, cx, cy, r)
            "spark" -> drawSpark(c, ground, r)
        }

        if (!airborne) {
            p.style = Paint.Style.FILL; p.color = alpha(0xFF000000.toInt(), 0.5f)
            val sw = r * (0.95f - (hop + lift) / d(40f)).coerceAtLeast(0.4f)
            rr.set(cx - sw, ground - d(2.2f), cx + sw, ground + d(1.8f)); c.drawOval(rr, p)
        }
        val step = if (walking) sin(clock * 9f) * d(2.5f) else 0f
        p.color = 0xFF4A4E55.toInt()                                                // boots
        for ((i, side) in listOf(-1f, 1f).withIndex()) {
            val fx = cx + side * r * 0.45f + (if (i == 0) step else -step)
            val up = when {
                airborne -> -d(1.5f) + (if (held) sin(clock * 8f + i * 2f) * d(1.6f) else 0f)
                hop > 0 || lift > 0 -> (hop + lift) * 0.7f
                walking && (i == 0) == (step > 0) -> abs(step) * 0.6f
                else -> 0f
            }
            val fy = ground - d(3.2f) - up
            rr.set(fx - d(4.2f), fy - d(2.7f), fx + d(4.2f), fy + d(2.7f)); c.drawOval(rr, p)
        }

        c.save()
        if (held) c.rotate((swing * 0.6f).coerceIn(-28f, 28f) + sin(clock * 5f) * 3f, cx, cy - r)
        if (napping) c.rotate(-7f * face, cx, ground)
        if (landT >= 0) { val q = sin(PI * landT / 0.3f).toFloat() * 0.16f; c.scale(1f + q, 1f - q, cx, ground) }
        c.scale(1f - breathe * 0.6f, 1f + breathe, cx, cy + r)
        c.translate(0f, nod)

        if (act == "charge" && actReady) drawCable(c, cx, cy, r)                    // the cable runs behind him
        p.style = Paint.Style.FILL; p.color = 0xFFF0ECE2.toInt()
        rr.set(cx - r * 1.08f, cy - r, cx + r * 1.08f, cy + r); c.drawOval(rr, p)

        // face
        val fx = cx + look * r * 0.22f + face * r * 0.06f
        val ey = cy - r * 0.02f + lookDown * r * 0.08f
        val eo = r * 0.36f; val er = r * 0.23f
        val ink = 0xFF16181B.toInt()
        val happy = act == "cheer" || (act == "screw" && count == 1) || (act == "spark" && count == 1)
        val shut = napping && !airborne
        p.strokeCap = Paint.Cap.ROUND
        for (side in listOf(-1f, 1f)) {
            val ex = fx + side * eo
            p.style = Paint.Style.STROKE; p.strokeWidth = d(1.8f); p.color = ink
            when {
                airborne -> { c.drawCircle(ex, ey, er * 1.15f, p); p.style = Paint.Style.FILL; c.drawCircle(ex, ey, er * 0.3f, p) }
                happy -> { rr.set(ex - er, ey - er * 0.6f, ex + er, ey + er * 1.2f); c.drawArc(rr, 200f, 140f, false, p) }
                shut || (act == "fan" && actT < 3.6f && side < 0) -> c.drawLine(ex - er, ey + er * 0.2f, ex + er, ey + er * 0.2f, p)
                blinkT >= 0 && !guard -> c.drawLine(ex - er, ey, ex + er, ey, p)
                else -> { c.drawCircle(ex, ey, er, p); p.style = Paint.Style.FILL
                    c.drawCircle(ex + look * er * 0.4f, ey + er * (0.1f + 0.3f * lookDown), er * 0.45f, p) }
            }
        }
        p.style = Paint.Style.FILL; p.color = alpha(if (act == "fan") Pal.red else 0xFFE58A6A.toInt(), if (act == "fan") 0.55f else 0.35f)
        for (side in listOf(-1f, 1f)) { rr.set(fx + side * r * 0.72f - d(3f), ey + r * 0.22f, fx + side * r * 0.72f + d(3f), ey + r * 0.42f); c.drawOval(rr, p) }
        p.style = Paint.Style.STROKE; p.strokeWidth = d(1.6f); p.strokeJoin = Paint.Join.ROUND; p.color = ink
        val my = cy + r * 0.42f
        val talking = speechT in 0f..(0.35f + speech.length * 0.045f).coerceAtMost(3f) && ((speechT * 8f).toInt() % 2 == 0)
        when {
            airborne || (act == "spark" && actT in 0.9f..1.5f) -> c.drawCircle(fx, my + r * 0.08f, r * 0.12f, p)
            talking && !shut -> { p.style = Paint.Style.FILL; rr.set(fx - r * 0.15f, my - r * 0.02f, fx + r * 0.15f, my + r * 0.24f); c.drawOval(rr, p) }
            shut -> c.drawCircle(fx, my + r * 0.06f, r * 0.07f, p)
            guard -> c.drawLine(fx - r * 0.18f, my + r * 0.08f, fx + r * 0.18f, my + r * 0.08f, p)        // serious
            else -> { val mw = r * 0.24f; val mh = r * (if (hop > d(4f) || act == "cheer") 0.24f else 0.15f)
                path.reset(); path.moveTo(fx - mw, my); path.lineTo(fx - mw / 2, my + mh); path.lineTo(fx, my)
                path.lineTo(fx + mw / 2, my + mh); path.lineTo(fx + mw, my); c.drawPath(path, p) }
        }

        drawHat(c, cx, cy, fx, r, napping)

        when {
            airborne -> { arm(c, cx, cy, r, -1f, 0.9f + sin(clock * 9f) * 0.3f); arm(c, cx, cy, r, 1f, 0.9f + sin(clock * 9f + 2f) * 0.3f) }
            waveT >= 0 -> arm(c, cx, cy, r, face, Math.toRadians(45.0 + 28.0 * sin(waveT * 14f)).toFloat())
            act == "cheer" -> { arm(c, cx, cy, r, -1f, 1.2f + 0.2f * sin(actT * 16f)); arm(c, cx, cy, r, 1f, 1.2f + 0.2f * sin(actT * 16f + 1f)) }
            cut -> drawLantern(c, cx, cy, r)
            guard -> arm(c, cx, cy, r, face, 1.45f)                                          // a hand to his hat brim: on watch
            act == "meter" && actReady -> drawMultimeter(c, cx, cy, ground, r)
            act == "charge" && actReady -> drawBattery(c, cx, cy, r)
            act == "fan" -> { val a = 0.9f + sin(actT * 18f) * 0.35f; arm(c, cx, cy, r, 1f, a)
                p.style = Paint.Style.FILL; p.color = alpha(Pal.ink, 0.25f); val hx = cx + r * 1.4f; val hy = cy - r * 0.2f
                c.drawCircle(hx, hy - sin(actT * 18f) * d(3f), d(4f), p) }
            act == "spark" && actReady -> drawJar(c, cx, cy, r)
        }
        c.restore()
        c.restore()
        c.restore()
        if (speechT >= 0 && speech.isNotEmpty() && !portrait) drawSpeech(c, cx, cy, r)
    }

    /** amber hard hat with a little headlamp (lit on guard and in a cut, off while napping) */
    private fun drawHat(c: Canvas, cx: Float, cy: Float, fx: Float, r: Float, napping: Boolean) {
        val top = cy - r * 1.12f
        p.style = Paint.Style.FILL; p.color = Pal.amber
        if (Perk.on) p.shader = android.graphics.LinearGradient(cx - r, top, cx + r, cy - r * 0.4f, intArrayOf(0xFFFFF4B8.toInt(), 0xFFF5C842.toInt(), 0xFFC8921A.toInt(), 0xFFFFE07A.toInt()), null, Shader.TileMode.CLAMP)   // Gold Crown: a polished gold hard hat
        rr.set(cx - r * 0.98f, top, cx + r * 0.98f, cy - r * 0.05f); c.drawArc(rr, 180f, 180f, true, p)
        rr.set(cx - r * 1.18f, cy - r * 0.6f, cx + r * 1.18f, cy - r * 0.44f); c.drawRoundRect(rr, d(2f), d(2f), p)   // brim
        p.shader = null
        p.color = if (Perk.on) 0xFFB8860B.toInt() else 0xFFD98E2F.toInt(); c.drawRect(cx - r * 0.08f, top + d(1f), cx + r * 0.08f, cy - r * 0.62f, p)       // ridge
        if (Perk.on) {      // shine and a twinkle
            p.color = 0xB3FFFFFF.toInt(); rr.set(cx - r * 0.72f, top + r * 0.16f, cx - r * 0.3f, top + r * 0.36f); c.drawOval(rr, p)
            val tw = 0.6f + 0.4f * sin(clock * 3f); val sx = cx + r * 0.62f; val sy = top + r * 0.12f; val sr = r * 0.22f * tw
            path.reset(); path.moveTo(sx, sy - sr); path.lineTo(sx + sr * 0.25f, sy); path.lineTo(sx, sy + sr); path.lineTo(sx - sr * 0.25f, sy); path.close()
            path.moveTo(sx - sr, sy); path.lineTo(sx, sy - sr * 0.25f); path.lineTo(sx + sr, sy); path.lineTo(sx, sy + sr * 0.25f); path.close()
            p.color = 0xFFFFFBE6.toInt(); c.drawPath(path, p)
        }
        val lx = fx + face * r * 0.05f; val ly = cy - r * 0.82f
        p.color = 0xFF2A2E33.toInt(); c.drawCircle(lx, ly, r * 0.2f, p)
        val lit = !napping && (guard || cut || (act == "meter" && actReady))
        p.color = if (lit) 0xFFFFF3C4.toInt() else 0xFF5A5F66.toInt(); c.drawCircle(lx, ly, r * 0.12f, p)
        if (lit && guard) {                                                          // the beam sweeps with his eyes
            val a = Math.toRadians((if (look >= 0) -8.0 else 188.0) + look * 6.0)
            p.shader = RadialGradient(lx, ly, r * 3.2f, alpha(0xFFFFF3C4.toInt(), 0.25f), 0x00000000, Shader.TileMode.CLAMP)
            path.reset(); path.moveTo(lx, ly)
            path.lineTo(lx + (cos(a - 0.3) * r * 3.2).toFloat(), ly + (sin(a - 0.3) * r * 3.2).toFloat())
            path.lineTo(lx + (cos(a + 0.3) * r * 3.2).toFloat(), ly + (sin(a + 0.3) * r * 3.2).toFloat()); path.close()
            c.drawPath(path, p); p.shader = null
        }
    }

    /** a tiny screwdriver turning the corner screw beside him */
    private fun drawScrewdriver(c: Canvas, cx: Float, cy: Float, r: Float) {
        val s = screw ?: return
        if (abs(target - x) >= 1f) return
        val hx = s.x - face * d(1f); val hy = s.y - d(7f)
        hand(c, cx + face * r * 0.9f, cy + r * 0.35f, hx, hy - d(3f))
        val turn = sin(actT * 9f) * d(1.2f)
        p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND
        p.strokeWidth = d(3f); p.color = Pal.red; c.drawLine(hx + turn, hy - d(3f), hx, hy + d(1f), p)               // handle
        p.strokeWidth = d(1.2f); p.color = 0xFFB9BEC6.toInt(); c.drawLine(hx, hy + d(1f), s.x, s.y - d(1.5f), p)      // shaft
        if (actT > 3.4f) { p.style = Paint.Style.STROKE; p.strokeWidth = d(1f); p.color = alpha(Pal.green, (1f - (actT - 3.4f) / 0.8f).coerceIn(0f, 1f))
            c.drawCircle(s.x, s.y, d(4.5f), p) }
    }

    /** a little multimeter; one probe touches the panel below him and its screen reads volts */
    private fun drawMultimeter(c: Canvas, cx: Float, cy: Float, ground: Float, r: Float) {
        val mx = cx - face * r * 0.2f; val my = cy + r * 0.75f
        p.style = Paint.Style.FILL; p.color = Pal.amber
        rr.set(mx - r * 0.55f, my - r * 0.5f, mx + r * 0.55f, my + r * 0.45f); c.drawRoundRect(rr, d(2f), d(2f), p)
        p.color = 0xFF1A2A1E.toInt(); rr.set(mx - r * 0.4f, my - r * 0.38f, mx + r * 0.4f, my - r * 0.02f); c.drawRect(rr, p)
        p.color = Pal.green; p.textSize = r * 0.32f; p.textAlign = Paint.Align.CENTER; p.typeface = Fonts.monoBold
        val v = if (actT > 1.0f) "4.2V" else listOf("0.0V", "1.7V", "3.9V")[((actT * 6).toInt()) % 3]
        c.drawText(v, mx, my - r * 0.1f, p)
        p.color = 0xFF2A2E33.toInt(); c.drawCircle(mx, my + r * 0.22f, r * 0.13f, p)
        hand(c, cx - face * r * 0.85f, cy + r * 0.4f, mx - face * r * 0.5f, my)
        // the probe wire down to the panel
        val px = cx + face * r * 1.5f; val py = ground + d(6f) + sin(actT * 3f) * d(0.6f)
        p.style = Paint.Style.STROKE; p.strokeWidth = d(1.2f); p.color = Pal.red
        path.reset(); path.moveTo(mx + face * r * 0.3f, my + r * 0.4f); path.quadTo(cx + face * r * 1.2f, ground + d(2f), px, py); c.drawPath(path, p)
        hand(c, cx + face * r * 0.9f, cy + r * 0.35f, px, py - d(5f))
        p.strokeWidth = d(1.6f); p.color = 0xFFB9BEC6.toInt(); c.drawLine(px, py - d(4f), px, py, p)
    }

    /** a cable plugged into his back */
    private fun drawCable(c: Canvas, cx: Float, cy: Float, r: Float) {
        p.style = Paint.Style.STROKE; p.strokeWidth = d(1.8f); p.strokeCap = Paint.Cap.ROUND; p.color = 0xFF4A4E55.toInt()
        val bx = cx - face * r * 0.95f; val by = cy + r * 0.3f
        path.reset(); path.moveTo(bx, by); path.cubicTo(bx - face * r * 1.2f, by + r * 0.2f, bx - face * r * 1.0f, by + r * 1.3f, bx - face * r * 2.2f, cy + r * 1.2f)
        c.drawPath(path, p)
        if (((actT * 3).toInt()) % 2 == 0) { p.color = Pal.amber; p.strokeWidth = d(1f)               // little current pulse
            val t = (actT * 1.5f) % 1f; c.drawCircle(bx - face * r * 2.2f * (1 - t), by + (cy + r * 1.2f - by) * (1 - t), d(1.2f), p) }
    }
    /** the battery icon above his head fills up */
    private fun drawBattery(c: Canvas, cx: Float, cy: Float, r: Float) {
        val f = ((actT - 0.4f) / 3.8f).coerceIn(0f, 1f)
        val w = r * 1.4f; val h = r * 0.7f; val bx = cx - w / 2; val by = cy - r * 2.35f
        p.style = Paint.Style.STROKE; p.strokeWidth = d(1.3f); p.color = Pal.ink
        rr.set(bx, by, bx + w, by + h); c.drawRoundRect(rr, d(2f), d(2f), p)
        p.style = Paint.Style.FILL; c.drawRect(bx + w, by + h * 0.3f, bx + w + d(2f), by + h * 0.7f, p)
        p.color = if (f >= 1f) Pal.green else Pal.amber
        c.drawRect(bx + d(2f), by + d(2f), bx + d(2f) + (w - d(4f)) * f, by + h - d(2f), p)
        arm(c, cx, cy, r, face, 0.25f + sin(clock * 2f) * 0.05f)
    }

    /** a spark crackles beside him and he catches it in a jar */
    private fun drawSpark(c: Canvas, ground: Float, r: Float) {
        if (actT > 1.4f) return
        val sx = propX; val sy = ground - r * 1.2f
        p.style = Paint.Style.STROKE; p.strokeWidth = d(1.4f); p.strokeCap = Paint.Cap.ROUND
        p.color = alpha(Pal.amber, if (((actT * 14).toInt()) % 2 == 0) 1f else 0.5f)
        val k = r * 0.5f; val j = Random.nextFloat() * 0.3f
        path.reset(); path.moveTo(sx - k * 0.2f, sy - k * (1.2f + j)); path.lineTo(sx + k * 0.3f, sy - k * 0.2f)
        path.lineTo(sx - k * 0.2f, sy); path.lineTo(sx + k * 0.2f, sy + k * (1.0f + j)); c.drawPath(path, p)
    }
    private fun drawJar(c: Canvas, cx: Float, cy: Float, r: Float) {
        val reach = if (actT < 1.4f) ((actT - 0.6f) / 0.8f).coerceIn(0f, 1f) else (1f - ((actT - 1.6f) / 0.5f)).coerceIn(0f, 1f)
        val jx = cx + face * r * (1.0f + 0.9f * reach); val jy = cy + r * 0.1f - reach * r * 0.3f
        val w = r * 0.42f; val h = r * 0.58f
        p.style = Paint.Style.FILL; p.color = alpha(0xFFBFD8E8.toInt(), 0.35f)
        rr.set(jx - w, jy - h, jx + w, jy + h); c.drawRoundRect(rr, d(3f), d(3f), p)
        p.color = 0xFF7E838A.toInt(); rr.set(jx - w * 1.05f, jy - h - d(2f), jx + w * 1.05f, jy - h + d(1f)); c.drawRect(rr, p)
        if (count == 1) {                                                              // the caught spark glows inside
            val gl = 0.6f + 0.4f * sin(clock * 9f)
            p.shader = RadialGradient(jx, jy, w * 1.4f, alpha(Pal.amber, 0.7f * gl), 0x00000000, Shader.TileMode.CLAMP)
            c.drawCircle(jx, jy, w * 1.4f, p); p.shader = null
            p.style = Paint.Style.STROKE; p.strokeWidth = d(1.1f); p.color = Pal.amber
            c.drawLine(jx - w * 0.3f, jy - h * 0.4f, jx + w * 0.2f, jy, p); c.drawLine(jx + w * 0.2f, jy, jx - w * 0.2f, jy + h * 0.4f, p)
        }
        hand(c, cx + face * r * 0.9f, cy + r * 0.35f, jx - face * w, jy + h * 0.2f)
    }

    /** a little lantern held up during a power cut */
    private fun drawLantern(c: Canvas, cx: Float, cy: Float, r: Float) {
        val lx = cx + face * r * 1.3f; val ly = cy + sin(clock * 2f) * d(0.8f)
        hand(c, cx + face * r * 0.9f, cy + r * 0.35f, lx, ly - r * 0.55f)
        p.style = Paint.Style.STROKE; p.strokeWidth = d(1.1f); p.color = 0xFF7E838A.toInt()
        rr.set(lx - r * 0.22f, ly - r * 0.75f, lx + r * 0.22f, ly - r * 0.35f); c.drawArc(rr, 180f, 180f, false, p)
        p.style = Paint.Style.FILL; p.color = 0xFF3A3F46.toInt()
        rr.set(lx - r * 0.3f, ly - r * 0.5f, lx + r * 0.3f, ly - r * 0.38f); c.drawRect(rr, p)
        rr.set(lx - r * 0.3f, ly + r * 0.32f, lx + r * 0.3f, ly + r * 0.44f); c.drawRect(rr, p)
        val fl = 0.85f + 0.15f * sin(clock * 13f)
        p.color = alpha(0xFFFFE2A0.toInt(), fl); rr.set(lx - r * 0.24f, ly - r * 0.38f, lx + r * 0.24f, ly + r * 0.32f); c.drawRect(rr, p)
        p.color = alpha(Pal.amber, fl); c.drawCircle(lx, ly, r * 0.1f, p)
    }

    private fun drawSpeech(c: Canvas, cx: Float, cy: Float, r: Float) {
        tp.typeface = Fonts.main; tp.textSize = d(13.5f); tp.color = Pal.ink
        val maxW = (width * 0.55f).toInt().coerceAtLeast(d(120f).toInt())
        val lay = speechLayout ?: android.text.StaticLayout.Builder.obtain(speech, 0, speech.length, tp, maxW)
            .setLineSpacing(0f, 1.0f).setIncludePad(false).build().also { speechLayout = it }
        var tw = 0f; for (i in 0 until lay.lineCount) tw = maxOf(tw, lay.getLineWidth(i))
        val padX = d(12f); val padY = d(7f); val tail = d(7f)
        val bw = tw + padX * 2; val bh = lay.height + padY * 2
        val headY = cy - r * 0.4f
        val cands = listOf(
            RectF(cx - r * 1.5f - tail - bw, headY - bh / 2, cx - r * 1.5f - tail, headY + bh / 2),
            RectF(cx - bw / 2, cy - r * 1.35f - tail - bh, cx + bw / 2, cy - r * 1.35f - tail),
            RectF(cx + r * 1.5f + tail, headY - bh / 2, cx + r * 1.5f + tail + bw, headY + bh / 2),
            RectF(cx - bw + r, cy + r + tail + d(4f), cx + r, cy + r + tail + d(4f) + bh),
            RectF(cx + r * 0.6f - bw, cy - r * 1.35f - tail - bh, cx + r * 0.6f, cy - r * 1.35f - tail))
        val avoid = avoidOf?.invoke().orEmpty() + listOfNotNull(hideOf?.invoke())
        fun cost(b: RectF): Float {
            var k = 0f
            if (b.left < 0) k += -b.left * 40; if (b.right > width) k += (b.right - width) * 40
            if (b.top < -d(2f)) k += (-d(2f) - b.top) * 60; if (b.bottom > height + d(4f)) k += (b.bottom - height - d(4f)) * 40
            for (a in avoid) { val o = RectF(); if (o.setIntersect(a, b)) k += o.width() * o.height() / d(1f) }
            return k
        }
        val (bi, best) = cands.withIndex().minBy { cost(it.value) }
        val b = RectF(best); if (b.left < d(2f)) b.offset(d(2f) - b.left, 0f); if (b.right > width - d(2f)) b.offset(width - d(2f) - b.right, 0f)
        val a = (minOf(speechT / 0.18f, (speechDur - speechT) / 0.3f)).coerceIn(0f, 1f)
        val pop = 0.85f + 0.15f * (speechT / 0.18f).coerceAtMost(1f)
        c.save(); c.scale(pop, pop, b.centerX(), b.centerY())
        path.reset()
        val tx: Float; val ty: Float
        when (bi) {
            0 -> { tx = b.right; ty = headY.coerceIn(b.top + d(8f), b.bottom - d(8f)); path.moveTo(tx - d(1f), ty - d(5f)); path.lineTo(tx + tail, ty + d(1f)); path.lineTo(tx - d(1f), ty + d(5f)) }
            1 -> { tx = cx.coerceIn(b.left + d(12f), b.right - d(12f)); ty = b.bottom; path.moveTo(tx - d(5f), ty - d(1f)); path.lineTo(tx, ty + tail); path.lineTo(tx + d(5f), ty - d(1f)) }
            2 -> { tx = b.left; ty = headY.coerceIn(b.top + d(8f), b.bottom - d(8f)); path.moveTo(tx + d(1f), ty - d(5f)); path.lineTo(tx - tail, ty + d(1f)); path.lineTo(tx + d(1f), ty + d(5f)) }
            4 -> { tx = (cx - r * 0.2f).coerceIn(b.left + d(12f), b.right - d(12f)); ty = b.bottom; path.moveTo(tx - d(5f), ty - d(1f)); path.lineTo(tx + d(2f), ty + tail); path.lineTo(tx + d(5f), ty - d(1f)) }
            else -> { tx = (cx - r * 0.3f).coerceIn(b.left + d(12f), b.right - d(12f)); ty = b.top; path.moveTo(tx - d(5f), ty + d(1f)); path.lineTo(tx + d(2f), ty - tail); path.lineTo(tx + d(5f), ty + d(1f)) }
        }
        path.close()
        val bubble = Path().apply { addRoundRect(b, d(6f), d(6f), Path.Direction.CW) }
        bubble.op(path, Path.Op.UNION); path.set(bubble)
        p.style = Paint.Style.FILL; p.color = alpha(0xFF1E2125.toInt(), a)
        p.setShadowLayer(d(8f), 0f, d(2f), alpha(0xFF000000.toInt(), 0.5f * a)); c.drawPath(path, p); p.clearShadowLayer()
        p.style = Paint.Style.STROKE; p.strokeWidth = d(1.1f); p.color = alpha(Pal.amber, 0.7f * a); c.drawPath(path, p)
        tp.alpha = (255 * a).toInt()      // each line by hand: Layout.draw() skips lines that fall outside OWO's own box
        for (i in 0 until lay.lineCount)
            c.drawText(speech, lay.getLineStart(i), lay.getLineEnd(i), b.left + padX + lay.getLineLeft(i), b.top + padY + lay.getLineBaseline(i), tp)
        c.restore()
    }

    private fun arm(c: Canvas, cx: Float, cy: Float, r: Float, side: Float, a: Float) {
        val len = r * 0.85f
        val sx = cx + side * r * 0.92f; val sy = cy + r * 0.38f
        val ex = sx + side * cos(a) * len; val ey = sy - sin(a) * len
        p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND; p.strokeWidth = d(3.4f); p.color = 0xFFF0ECE2.toInt()
        c.drawLine(sx, sy, ex, ey, p)
        p.style = Paint.Style.FILL; c.drawCircle(ex, ey, d(2.8f), p)
            }
    private fun hand(c: Canvas, sx: Float, sy: Float, ex: Float, ey: Float) {
        p.style = Paint.Style.STROKE; p.strokeCap = Paint.Cap.ROUND; p.strokeWidth = d(3.2f); p.color = 0xFFF0ECE2.toInt()
        c.drawLine(sx, sy, ex, ey, p); p.style = Paint.Style.FILL; c.drawCircle(ex, ey, d(2.6f), p)
    }

    /** a tiny notebook held in front, one hand scribbling with a pencil */
}
