package com.owo.volt

import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.view.View
import kotlin.math.hypot
import kotlin.random.Random

/** Lightning only when something electrical happens: plug-in strike, needle sparks, power-cut storm, title crackle. */
object Bolt {
    val rnd = Random(SystemClock.uptimeMillis())

    /** midpoint displacement, pushed sideways (perpendicular to the bolt) so any direction looks right */
    fun jag(x0: Float, y0: Float, x1: Float, y1: Float, spread: Float, depth: Int): Pair<Path, List<PointF>> {
        var pts = listOf(PointF(x0, y0), PointF(x1, y1))
        var s = spread
        repeat(depth) {
            val out = mutableListOf(pts[0])
            for (i in 0 until pts.size - 1) {
                val a = pts[i]; val b = pts[i + 1]
                val dx = b.x - a.x; val dy = b.y - a.y; val len = hypot(dx, dy).coerceAtLeast(1f)
                val off = (rnd.nextFloat() - 0.5f) * s
                out += PointF((a.x + b.x) / 2 - dy / len * off, (a.y + b.y) / 2 + dx / len * off)
                out += b
            }
            pts = out; s *= 0.55f
        }
        val p = Path(); p.moveTo(pts[0].x, pts[0].y); pts.drop(1).forEach { p.lineTo(it.x, it.y) }
        return p to pts
    }

    /** a main bolt plus a few short forks */
    fun strike(x0: Float, y0: Float, x1: Float, y1: Float, spread: Float, forks: Int): List<Pair<Path, Float>> {
        val (main, pts) = jag(x0, y0, x1, y1, spread, 6)
        val out = mutableListOf(main to 1f)
        repeat(forks) {
            val b = pts[pts.size / 5 + rnd.nextInt((pts.size * 3) / 5)]
            val len = hypot(x1 - x0, y1 - y0) * (0.12f + rnd.nextFloat() * 0.18f)
            val dirX = (x1 - x0) / hypot(x1 - x0, y1 - y0); val dirY = (y1 - y0) / hypot(x1 - x0, y1 - y0)
            val side = if (rnd.nextBoolean()) 1 else -1
            val ex = b.x + (dirX * 0.6f - dirY * 0.8f * side) * len; val ey = b.y + (dirY * 0.6f + dirX * 0.8f * side) * len
            out += jag(b.x, b.y, ex, ey, len * 0.4f, 4).first to 0.5f
        }
        return out
    }

    private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }
    private val core = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }

    /** draw bolts with a soft coloured glow and a white-hot core; k = 0..1 brightness */
    fun draw(c: Canvas, ctx: Context, bolts: List<Pair<Path, Float>>, color: Int, k: Float, width: Float = 1f) {
        if (k <= 0f) return
        val d = ctx.dp(1f)
        for ((p, w) in bolts) {
            glow.color = alpha(color, 0.55f * k); glow.strokeWidth = 5f * d * w * width
            glow.setShadowLayer(12f * d * width, 0f, 0f, alpha(color, k))
            c.drawPath(p, glow)
            core.color = alpha(0xFFFFF6E5.toInt(), k); core.strokeWidth = 1.5f * d * w * width
            c.drawPath(p, core)
        }
    }
}

/** Transparent layer on top of the whole screen for strikes between views, plus a soft panel flash. */
class ArcLayer(ctx: Context) : View(ctx) {
    private class Strike(val bolts: List<Pair<Path, Float>>, val born: Long, val life: Long, val color: Int, val width: Float)
    private val strikes = mutableListOf<Strike>()
    private var flashAt = 0L
    private var flashColor = Pal.amber
    private val p = Paint()

    init { isClickable = false; isFocusable = false }

    /** strike from one point to another (window coordinates of this layer) */
    fun strike(x0: Float, y0: Float, x1: Float, y1: Float, color: Int = Pal.amber, forks: Int = 2,
               life: Long = 380, width: Float = 1f, delay: Long = 0) {
        val spread = hypot(x1 - x0, y1 - y0) * 0.22f
        strikes += Strike(Bolt.strike(x0, y0, x1, y1, spread, forks), SystemClock.uptimeMillis() + delay, life, color, width)
        postInvalidateOnAnimation()
    }

    fun flash(color: Int = Pal.amber) { flashColor = color; flashAt = SystemClock.uptimeMillis(); postInvalidateOnAnimation() }

    /** centre of a view, in this layer's coordinates */
    fun centre(v: View): PointF {
        val a = IntArray(2); val me = IntArray(2)
        v.getLocationInWindow(a); getLocationInWindow(me)
        return PointF(a[0] - me[0] + v.width / 2f, a[1] - me[1] + v.height / 2f)
    }
    fun topLeft(v: View): PointF {
        val a = IntArray(2); val me = IntArray(2)
        v.getLocationInWindow(a); getLocationInWindow(me)
        return PointF((a[0] - me[0]).toFloat(), (a[1] - me[1]).toFloat())
    }

    override fun onDraw(c: Canvas) {
        val now = SystemClock.uptimeMillis()
        val fa = now - flashAt
        if (flashAt > 0 && fa < 320) {
            p.color = alpha(flashColor, 0.10f * (1f - fa / 320f)); c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), p)
        }
        strikes.removeAll { now - it.born > it.life }
        for (s in strikes) {
            val age = now - s.born
            if (age < 0) continue
            val flick = if ((age / 45) % 2 == 0L) 1f else 0.55f          // crackle
            Bolt.draw(c, context, s.bolts, s.color, (1f - age.toFloat() / s.life) * flick, s.width)
        }
        if (strikes.isNotEmpty() || (flashAt > 0 && fa < 320)) postInvalidateOnAnimation()
    }
}
