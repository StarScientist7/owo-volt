package com.owo.volt

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Volt's widgets: instrument panels with corner screws, mono caps, amber needle. */
/** an instrument backlight in the battery scale (red, amber, green) rising into the space below [end] */
private fun Canvas.backlight(w: Float, h: Float, end: Float) {
    glow(w, h, h - 2f, end + 8f, (if (Perk.on) intArrayOf(0xFFB8860B.toInt(), 0xFFFFE08A.toInt(), 0xFFB8860B.toInt()) else intArrayOf(Pal.red, Pal.amber, Pal.green)), 10f, 0x5C)
    for ((x, y) in listOf(9f to h - 9f, w - 9f to h - 9f)) dot(x, y, 2.2f, Pal.screw)
}
private fun Canvas.panel(w: Float, h: Float) {
    card(w, h, Pal.panel, 10f, Pal.line)
    for ((x, y) in listOf(9f to 9f, w - 9f to 9f, 9f to h - 9f, w - 9f to h - 9f)) dot(x, y, 2.2f, Pal.screw)
}
private fun batt(c: Context) = Volt.read(c, c.applicationContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)))

/** battery gauge: needle dial, level, and the unplug target while charging */
class GaugeWidget : OwoWidget() {
    override fun paint(c: Context, cv: Canvas, w: Float, h: Float) {
        cv.panel(w, h)
        val b = batt(c) ?: return
        val lvl = b.level; val col = when { lvl <= 15 -> Pal.red; b.plugged -> Pal.green; else -> Pal.amber }
        val r = minOf(w * 0.36f, (h - 46f) * 0.62f).coerceAtLeast(18f)
        val cx = w / 2; val cy = 16f + r + 4f
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 5f; strokeCap = Paint.Cap.ROUND }
        cv.backlight(w, h, if (cy + 40f < h) cy + 42f else cy + 26f)
        val box = RectF(cx - r, cy - r, cx + r, cy + r)
        p.color = Pal.line; cv.drawArc(box, 180f, 180f, false, p)
        p.color = col; cv.drawArc(box, 180f, 180f * lvl / 100f, false, p)
        for (k in 0..10) { val a = Math.toRadians(180.0 + 18.0 * k); val r1 = r - 9f; val r2 = r - (if (k % 5 == 0) 16f else 12f)
            cv.line(cx + (r1 * Math.cos(a)).toFloat(), cy + (r1 * Math.sin(a)).toFloat(), cx + (r2 * Math.cos(a)).toFloat(), cy + (r2 * Math.sin(a)).toFloat(), Pal.muted, 1f) }
        val na = Math.toRadians(180.0 + 1.8 * lvl)
        cv.line(cx, cy, cx + ((r - 14f) * Math.cos(na)).toFloat(), cy + ((r - 14f) * Math.sin(na)).toFloat(), Pal.amber, 2.2f)
        cv.dot(cx, cy, 3.5f, Pal.red)
        cv.text("$lvl%", cx, cy + 22f, minOf(22f, r * 0.5f + 6f), Pal.ink, Fonts.monoBold, Paint.Align.CENTER)
        val sub = if (b.plugged) "UNPLUG AT ${Volt.target(c)}%" else "ON BATTERY"
        if (cy + 40f < h) cv.text(sub, cx, cy + 38f, 9.5f, Pal.muted, Fonts.mono, Paint.Align.CENTER, w - 20f, 0.08f)
    }
}

/** mains: is the power on? how long off the charger, and the last cut */
class MainsWidget : OwoWidget() {
    override fun paint(c: Context, cv: Canvas, w: Float, h: Float) {
        cv.panel(w, h)
        val b = batt(c); val plugged = b?.plugged == true
        val s = Brain.peek(c)
        val cy = h / 2
        cv.dot(22f, cy - 8f, 5f, if (plugged) Pal.green else Pal.amber)
        cv.text(if (plugged) "MAINS ON" else "OFF CHARGER", 34f, cy - 3.5f, 13f, Pal.ink, Fonts.monoBold, max = w - 48f, spacing = 0.06f)
        val last = Volt.cuts(c).maxByOrNull { it.start }
        val sub = when {
            !plugged && s.unpluggedAt > 0 -> "for " + span(System.currentTimeMillis() - s.unpluggedAt)
            last != null -> "last cut ${ago(last.end)}"
            else -> "no cuts logged"
        }
        cv.text(sub.uppercase(), 18f, cy + 16f, 10f, if (!plugged) Pal.amber else Pal.muted, Fonts.mono, max = w - 34f, spacing = 0.06f)
    }
}

/** the power-cut log: this week, and the latest few */
class CutsWidget : OwoWidget() {
    override fun paint(c: Context, cv: Canvas, w: Float, h: Float) {
        cv.panel(w, h)
        val cuts = Volt.cuts(c).sortedByDescending { it.start }
        val week = cuts.filter { System.currentTimeMillis() - it.start < 7 * 86_400_000L }
        cv.text("POWER CUTS", 18f, 28f, 11f, Pal.amber, Fonts.monoBold, spacing = 0.12f)
        cv.text("${week.size} THIS WEEK", w - 18f, 28f, 9.5f, Pal.muted, Fonts.mono, Paint.Align.RIGHT, spacing = 0.06f)
        if (cuts.isEmpty()) { cv.backlight(w, h, 60f); cv.text("NONE LOGGED YET", 18f, 56f, 10.5f, Pal.muted, Fonts.mono, max = w - 36f, spacing = 0.06f); return }
        val f = SimpleDateFormat("EEE d MMM HH:mm", Locale.getDefault())
        val rows = ((h - 44f) / 20f).toInt().coerceAtLeast(1)
        cv.backlight(w, h, 52f + 20f * (minOf(rows, cuts.size) - 1) + 6f)
        var y = 52f
        for (k in cuts.take(rows)) {
            cv.line(18f, y - 4f, 24f, y - 4f, Pal.red, 2f)
            cv.text(f.format(Date(k.start)).uppercase(), 32f, y, 10.5f, Pal.ink, Fonts.mono, max = w * 0.58f)
            cv.text(span(k.end - k.start).uppercase(), w - 18f, y, 10.5f, Pal.amber, Fonts.mono, Paint.Align.RIGHT)
            y += 20f
        }
    }
}
