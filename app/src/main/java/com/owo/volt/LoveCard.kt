package com.owo.volt

// ♥ love tracker card for the About sheet (template: ~/Projects/owo-kit/LoveCard.kt.template). Numbers come from Love.kt.

import android.app.Activity
import android.app.Dialog
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

fun Activity.loveCard(dlg: Dialog): View {
    val accent = Pal.amber
    val card = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dpi(16), dpi(12), dpi(16), dpi(14)); background = shape(alpha(accent, 0.08f), dp(10f), dpi(1), alpha(accent, 0.35f))
    }
    card.addView(label("the love tracker ♥", 18f, accent, Fonts.bold))
    val row = LinearLayout(this).apply { gravity = Gravity.CENTER }
    fun col(title: String, dot: Boolean): TextView {
        val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        val n = label("—", 34f, Pal.ink, Fonts.monoBold).apply { gravity = Gravity.CENTER }
        c.addView(n, lin(MATCH, WRAP))
        val t = LinearLayout(this).apply { gravity = Gravity.CENTER }
        if (dot) t.addView(View(this).apply {
            background = shape(accent, dp(4f))
            animate().alpha(0.25f).setDuration(900).withEndAction(object : Runnable {
                override fun run() { if (isAttachedToWindow) animate().alpha(if (alpha < 0.5f) 1f else 0.25f).setDuration(900).withEndAction(this) }
            })
        }, lin(dpi(8), dpi(8)).apply { rightMargin = dpi(6) })
        t.addView(caps(title))
        c.addView(t, lin(MATCH, WRAP))
        row.addView(c, lin(0, WRAP, 1f))
        return n
    }
    val liveN = col("Using now", true)
    row.addView(View(this).apply { setBackgroundColor(alpha(accent, 0.3f)) }, lin(dpi(1), dpi(44)))
    val allN = col("All-time", false)
    card.addView(row, lin(MATCH, WRAP).apply { topMargin = dpi(6) })
    val note = label("", 12.5f, Pal.muted, Fonts.main).apply { gravity = Gravity.CENTER }
    card.addView(note, lin(MATCH, WRAP).apply { topMargin = dpi(6) })
    fun show(v: Int) = if (v < 0) "—" else "%,d".format(v)
    val tick = object : Runnable {
        override fun run() {
            if (card.tag == "done") return
            if (!Updater.online(this@loveCard)) note.text = "offline: numbers show when you're connected"
            Love.count(this@loveCard) {
                liveN.text = show(Love.live); allN.text = show(Love.allTime)
                if (Love.live >= 0) note.text = "counted anonymously · live = last 2 min"
            }
            card.postDelayed(this, 15_000)
        }
    }
    dlg.setOnDismissListener { card.tag = "done"; card.removeCallbacks(tick) }
    card.post(tick)
    return card
}
