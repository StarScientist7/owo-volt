package com.owo.volt

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.io.File

/**
 * Brag cards: a square picture (1080x1080, survives every Status crop) when a milestone is reached.
 * VOLT edition: a dark instrument panel with screws, an amber readout. Every card carries the download page and this phone's invite code.
 */
object Brag {
    private const val S = 1080
    private val MILESTONES = intArrayOf(1, 5, 10, 25, 50, 100)

    /** the newest milestone reached and not answered yet, or null */
    fun due(c: Context): Int? {
        val n = count(c); val m = MILESTONES.lastOrNull { n >= it } ?: return null
        return m.takeIf { it > c.getSharedPreferences("brag", Context.MODE_PRIVATE).getInt("milestone", 0) }
    }
    /** the person answered (shared, Not now, or back): never offer this one again. A sheet that closed by itself
     *  (first open after an install or update) is offered again next time. */
    fun answered(c: Context, m: Int) { c.getSharedPreferences("brag", Context.MODE_PRIVATE).edit().putInt("milestone", m).apply() }

    private fun text(c: Canvas, s: String, x: Float, y: Float, size: Float, color: Int, font: android.graphics.Typeface, width: Int,
                     align: Layout.Alignment = Layout.Alignment.ALIGN_CENTER, maxLines: Int = 3, spacing: Float = 1.12f, letter: Float = 0f): Float {
        val p = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; this.color = color; typeface = font; letterSpacing = letter }
        val l = StaticLayout.Builder.obtain(s, 0, s.length, p, width).setAlignment(align).setLineSpacing(0f, spacing)
            .setMaxLines(maxLines).setEllipsize(android.text.TextUtils.TruncateAt.END).build()
        c.save(); c.translate(x, y); l.draw(c); c.restore()
        return l.height.toFloat()
    }
    private fun pick(list: List<String>, n: Int) = list[((n % list.size) + list.size) % list.size]
    private fun footer(ctx: Context) = "starscientist7.github.io/owo" + (Love.myCode(ctx)?.let { "  ·  code $it" } ?: "")

    fun count(c: Context) = Volt.cuts(c).size

    private val BG = Color.rgb(0x0D, 0x0E, 0x10); private val PANEL = Color.rgb(0x16, 0x18, 0x1B); private val FACE = Color.rgb(0x12, 0x14, 0x17)
    private val LINE = Color.rgb(0x2A, 0x2E, 0x33); private val SCREW = Color.rgb(0x3A, 0x3F, 0x46); private val INK = Color.rgb(0xE9, 0xE5, 0xDA)
    private val MUTED = Color.rgb(0x9A, 0x9E, 0xA5); private val AMBER = Color.rgb(0xF2, 0xA5, 0x41)
    private val QUIPS = listOf("The lights went out. My battery didn't.", "Power cut? I saw it coming.", "Darkness: logged. Phone: alive.")

    fun card(ctx: Context, n: Int): Bitmap {
        Fonts.load(ctx)
        val b = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888); val c = Canvas(b)
        c.drawColor(BG)
        val pane = RectF(40f, 40f, S - 40f, S - 40f)
        c.drawRoundRect(pane, 18f, 18f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = PANEL })
        c.drawRoundRect(pane, 18f, 18f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = LINE; style = Paint.Style.STROKE; strokeWidth = 3f })
        // four screws
        val sp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = SCREW }; val slot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = PANEL; strokeWidth = 4f }
        for ((x, y) in listOf(84f to 84f, S - 84f to 84f, 84f to S - 84f, S - 84f to S - 84f)) { c.drawCircle(x, y, 16f, sp); c.drawLine(x - 10, y - 10, x + 10, y + 10, slot) }
        val m = 120f; val w = (S - 2 * m).toInt()
        text(c, "OWO VOLT · POWER LOG", m, 120f, 30f, MUTED, Fonts.bold, w, letter = 0.25f)
        // the readout window
        val win = RectF(m, 200f, S - m, 540f)
        c.drawRoundRect(win, 14f, 14f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = FACE })
        c.drawRoundRect(win, 14f, 14f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = LINE; style = Paint.Style.STROKE; strokeWidth = 3f })
        text(c, "$n", m, 225f, 230f, AMBER, Fonts.monoBold, w, maxLines = 1, spacing = 1f)
        text(c, if (n == 1) "POWER CUT LOGGED" else "POWER CUTS LOGGED", m, 580f, 38f, INK, Fonts.bold, w, letter = 0.12f)
        val mins = Volt.cuts(ctx).sumOf { maxOf(0L, it.end - it.start) } / 60_000L
        if (mins > 0) text(c, "${if (mins >= 60) "${mins / 60} h ${mins % 60} min" else "$mins min"} in the dark, phone still alive", m, 640f, 32f, MUTED, Fonts.main, w)
        text(c, pick(QUIPS, n), m, 720f, 44f, AMBER, Fonts.main, w, maxLines = 2)
        c.drawLine(m, S - 230f, S - m, S - 230f, Paint().apply { color = LINE; strokeWidth = 3f })
        text(c, "Made with OWO VOLT", m, S - 200f, 34f, INK, Fonts.bold, w)
        text(c, footer(ctx), m, S - 146f, 26f, MUTED, Fonts.mono, w)
        return b
    }

    /** share the card as a picture (any app: WhatsApp, Instagram, Facebook, X...) */
    fun share(a: Activity, b: Bitmap): Boolean = try {
        val dir = File(a.cacheDir, "card").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        val f = File(dir, "OWO-VOLT-cuts.png"); f.outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri = android.net.Uri.parse("content://${a.packageName}.apkshare/${f.name}")
        val code = Love.myCode(a)?.let { " (my invite code: $it)" } ?: ""
        val i = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_TEXT, "Logged with OWO VOLT. Free, no ads: https://starscientist7.github.io/owo/#volt$code")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        i.clipData = android.content.ClipData.newRawUri(f.name, uri)
        TipJar.happy(a, strong = true)
        a.startActivity(Intent.createChooser(i, "Share it").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)); true
    } catch (_: Exception) { false }

    /** keepsake brag card: Silver Pin (5 friends) or Gold Crown (20), the invite code is the way in for whoever sees it */
    fun keepsakeCard(ctx: Context, tier: Int): Bitmap {
        Fonts.load(ctx); val b = Bitmap.createBitmap(S, S, Bitmap.Config.ARGB_8888); val c = Canvas(b)
        c.drawColor(BG)
        val crown = tier >= 20; val m = 90f; val w = (S - 2 * m).toInt()
        text(c, "OWO VOLT · KEEPSAKE", m, 70f, 32f, MUTED, Fonts.main, w, letter = 0.25f)
        ctx.getDrawable(if (crown) R.drawable.keepsake_crown else R.drawable.keepsake_pin)?.apply { setBounds(300, 130, 780, 610); draw(c) }
        text(c, if (crown) "Gold Crown" else "Silver Pin", m, 615f, 100f, AMBER, Fonts.bold, w, maxLines = 1, spacing = 1f)
        text(c, "${maxOf(Love.friends(ctx), tier)} friends joined OWO with my code", m, 745f, 42f, INK, Fonts.main, w)
        text(c, if (crown) "OWO royalty. Bow politely." else "Only the well-connected wear this.", m, 810f, 48f, INK, Fonts.mono, w, maxLines = 2)
        text(c, Love.myCode(ctx)?.let { "Get OWO free · use my code $it" } ?: "Get OWO free", m, S - 175f, 40f, INK, Fonts.bold, w)
        text(c, "starscientist7.github.io/owo", m, S - 112f, 30f, MUTED, Fonts.main, w)
        return b
    }
    fun shareKeepsake(a: Activity, tier: Int): Boolean = try {
        val dir = File(a.cacheDir, "card").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        val f = File(dir, "OWO-VOLT-keepsake.png"); f.outputStream().use { keepsakeCard(a, tier).compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri = android.net.Uri.parse("content://${a.packageName}.apkshare/${f.name}")
        val what = if (tier >= 20) "the Gold Crown 👑" else "the Silver Pin 🥈"
        val code = Love.myCode(a)?.let { " Use my code $it when OWO asks." } ?: ""
        val i = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_TEXT, "I earned $what in OWO VOLT: ${maxOf(Love.friends(a), tier)} friends joined with my code. Free, no ads: https://starscientist7.github.io/owo/#volt$code")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        i.clipData = android.content.ClipData.newRawUri(f.name, uri)
        TipJar.happy(a, strong = true)
        a.startActivity(Intent.createChooser(i, "Show it off").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)); true
    } catch (_: Exception) { false }
}
