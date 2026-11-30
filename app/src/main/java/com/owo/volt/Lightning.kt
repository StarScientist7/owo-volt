package com.owo.volt

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.os.SystemClock
import android.widget.FrameLayout
import android.widget.TextView
import kotlin.random.Random

/** The "◢ OWO//VOLT" title with electric bolts crackling across it every few seconds. */
class LightningTitle(c: Context, text: String) : FrameLayout(c) {
    val title: TextView = Hud.text(c, text, 32f, Hud.CYAN, glow = true, bold = true)
    private val d = resources.displayMetrics.density
    private val rnd = Random(SystemClock.uptimeMillis())
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val core = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; color = 0xFFFFFFFF.toInt() }
    private val bolts = mutableListOf<Path>()
    private var strikeAt = 0L
    private var nextAt = SystemClock.uptimeMillis() + 1200
    private var restrike = 0L           // a quick second flash, like real lightning

    init {
        setWillNotDraw(false)
        clipChildren = false
        val pad = (10 * d).toInt()
        title.setPadding(pad, pad, pad, pad)          // room for the glow, so it never gets boxed in
        addView(title, LayoutParams(-2, -2))
    }

    private fun textLeft() = title.left + title.paddingLeft.toFloat()
    private fun textRight() = textLeft() + title.paint.measureText(title.text.toString())
    private fun textTop() = title.top + title.paddingTop.toFloat()
    private fun textBottom() = title.bottom - title.paddingBottom.toFloat()

    override fun onDraw(cv: Canvas) {}   // bolts go on top of the text: dispatchDraw

    override fun dispatchDraw(cv: Canvas) {
        val now = SystemClock.uptimeMillis()
        if (now >= nextAt) strike(now)
        if (restrike in 1..now) { restrike = 0; strike(now, again = true) }

        // title flashes white-hot during a strike, then settles back to its colour
        val age = now - strikeAt
        val hot = (1f - age / 260f).coerceIn(0f, 1f)
        title.setTextColor(mix(Hud.CYAN, 0xFFFFFFFF.toInt(), hot * 0.85f))
        title.setShadowLayer(14f + 8f * hot, 0f, 0f, Hud.CYAN)
        super.dispatchDraw(cv)

        if (bolts.isNotEmpty() && age < 420) {
            val a = (1f - age / 420f).coerceIn(0f, 1f)
            val flick = if ((age / 45) % 2 == 0L) 1f else 0.55f          // crackle
            glow.color = Hud.CYAN; glow.alpha = (200 * a * flick).toInt(); glow.strokeWidth = 5 * d
            glow.setShadowLayer(16 * d, 0f, 0f, Hud.CYAN)
            core.alpha = (255 * a * flick).toInt(); core.strokeWidth = 1.6f * d
            for (p in bolts) { cv.drawPath(p, glow); cv.drawPath(p, core) }
        } else if (age >= 420) bolts.clear()
        postInvalidateOnAnimation()
    }

    private fun strike(now: Long, again: Boolean = false) {
        strikeAt = now
        bolts.clear()
        val l = textLeft(); val r = textRight(); val t = textTop(); val b = textBottom()
        val w = r - l; val h = b - t
        if (w <= 0) { nextAt = now + 500; return }
        // main bolt: across the word, from near the top on one side to near the bottom on the other
        val down = rnd.nextBoolean()
        val main = jag(l + w * rnd.nextFloat() * 0.1f, if (down) t + h * 0.1f else b - h * 0.1f,
                       r - w * rnd.nextFloat() * 0.15f, if (down) b - h * 0.15f else t + h * 0.15f, h * 1.3f, 4, t, b)
        bolts += main.first
        // a short branch forking off, staying on the word
        if (rnd.nextFloat() < 0.7f) {
            val (bx, by) = main.second[2 + rnd.nextInt(main.second.size - 4)]
            bolts += jag(bx, by, (bx + w * (0.1f + rnd.nextFloat() * 0.15f)).coerceAtMost(r), if (by < t + h / 2) b - h * 0.05f else t + h * 0.05f,
                         h * 0.7f, 3, t, b).first
        }
        if (!again) {
            if (rnd.nextFloat() < 0.4f) restrike = now + 110          // double strike
            nextAt = now + 1800 + rnd.nextInt(3200)                     // next one in 1.8–5 s
        }
    }

    /** midpoint-displacement lightning between two points; returns the path and its points */
    private fun jag(x0: Float, y0: Float, x1: Float, y1: Float, spread: Float, depth: Int, top: Float, bottom: Float): Pair<Path, List<Pair<Float, Float>>> {
        var pts = listOf(x0 to y0, x1 to y1)
        var s = spread
        repeat(depth) {
            val out = mutableListOf(pts[0])
            for (i in 0 until pts.size - 1) {
                val (ax, ay) = pts[i]; val (bx, by) = pts[i + 1]
                out += ((ax + bx) / 2 + (rnd.nextFloat() - 0.5f) * s * 0.15f) to
                    ((ay + by) / 2 + (rnd.nextFloat() - 0.5f) * s).coerceIn(top, bottom)
                out += pts[i + 1]
            }
            pts = out; s *= 0.5f
        }
        val p = Path(); p.moveTo(pts[0].first, pts[0].second); pts.drop(1).forEach { p.lineTo(it.first, it.second) }
        return p to pts
    }

    private fun mix(a: Int, b: Int, t: Float): Int {
        fun ch(sh: Int) = (((a shr sh) and 0xFF) * (1 - t) + ((b shr sh) and 0xFF) * t).toInt() shl sh
        return (0xFF shl 24) or ch(16) or ch(8) or ch(0)
    }
}
