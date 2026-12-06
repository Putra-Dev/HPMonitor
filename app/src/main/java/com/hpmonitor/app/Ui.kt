package com.hpmonitor.app

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView

/** Halaman yang ingin tahu kapan ditampilkan / aplikasi kembali dari Pengaturan. */
interface Page {
    fun onShow()
}

object Ui {
    val BG = Color.parseColor("#0B1220")
    val CARD = Color.parseColor("#131C2E")
    val LINE = Color.parseColor("#22324D")
    val TEXT = Color.parseColor("#E6EDF7")
    val MUTED = Color.parseColor("#8A97AD")
    val ACCENT = Color.parseColor("#38BDF8")
    val GOOD = Color.parseColor("#34D399")
    val WARN = Color.parseColor("#FBBF24")
    val BAD = Color.parseColor("#F87171")

    fun dp(c: Context, v: Int): Int = (v * c.resources.displayMetrics.density).toInt()

    fun rounded(c: Context, color: Int, radiusDp: Int): GradientDrawable {
        val g = GradientDrawable()
        g.setColor(color)
        g.cornerRadius = dp(c, radiusDp).toFloat()
        return g
    }

    fun levelColor(pct: Int): Int = when {
        pct >= 90 -> BAD
        pct >= 75 -> WARN
        else -> GOOD
    }

    fun text(c: Context, s: String, size: Float = 14f, color: Int = TEXT, bold: Boolean = false): TextView {
        val t = TextView(c)
        t.text = s
        t.textSize = size
        t.setTextColor(color)
        if (bold) t.setTypeface(t.typeface, Typeface.BOLD)
        return t
    }

    fun big(c: Context): TextView = text(c, "-", 30f, TEXT, true)

    fun section(c: Context, s: String): TextView {
        val t = text(c, s, 12f, MUTED, true)
        t.setPadding(dp(c, 12), dp(c, 16), dp(c, 12), dp(c, 4))
        return t
    }

    fun space(c: Context, h: Int): View {
        val v = View(c)
        v.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(c, h))
        return v
    }

    fun card(c: Context, inRow: Boolean = false): LinearLayout {
        val l = LinearLayout(c)
        l.orientation = LinearLayout.VERTICAL
        val p = dp(c, 16)
        l.setPadding(p, p, p, p)
        l.background = rounded(c, CARD, 16)
        val lp = if (inRow) {
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        } else {
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        lp.setMargins(dp(c, 6), dp(c, 6), dp(c, 6), dp(c, 6))
        l.layoutParams = lp
        return l
    }

    fun bar(c: Context): ProgressBar {
        val b = ProgressBar(c, null, android.R.attr.progressBarStyleHorizontal)
        b.max = 100
        b.progressBackgroundTintList = ColorStateList.valueOf(LINE)
        b.progressTintList = ColorStateList.valueOf(ACCENT)
        b.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(c, 6))
        return b
    }

    fun setLevel(b: ProgressBar, pct: Int) {
        b.progress = pct
        b.progressTintList = ColorStateList.valueOf(levelColor(pct))
    }

    fun primaryButton(c: Context, label: String, onClick: () -> Unit): Button {
        val b = Button(c)
        b.text = label
        b.isAllCaps = false
        b.textSize = 15f
        b.setTextColor(Color.parseColor("#04121F"))
        b.setTypeface(b.typeface, Typeface.BOLD)
        b.stateListAnimator = null
        b.background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), rounded(c, ACCENT, 14), null)
        b.minHeight = dp(c, 52)
        b.minimumHeight = dp(c, 52)
        b.setOnClickListener { onClick() }
        return b
    }

    fun ghostButton(c: Context, label: String, onClick: () -> Unit): Button {
        val g = GradientDrawable()
        g.setColor(Color.TRANSPARENT)
        g.setStroke(dp(c, 1), LINE)
        g.cornerRadius = dp(c, 12).toFloat()
        val b = Button(c)
        b.text = label
        b.isAllCaps = false
        b.textSize = 13f
        b.setTextColor(TEXT)
        b.stateListAnimator = null
        b.background = RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), g, null)
        b.minHeight = dp(c, 42)
        b.minimumHeight = dp(c, 42)
        b.minWidth = 0
        b.minimumWidth = 0
        b.setOnClickListener { onClick() }
        return b
    }

    fun row(c: Context, vararg v: View): LinearLayout {
        val r = LinearLayout(c)
        r.orientation = LinearLayout.HORIZONTAL
        for (x in v) {
            val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            lp.setMargins(dp(c, 3), 0, dp(c, 3), 0)
            r.addView(x, lp)
        }
        return r
    }

    /** Muat ikon aplikasi di thread terpisah supaya daftar langsung tampil. */
    fun loadIcons(c: Context, targets: List<Pair<String, ImageView>>) {
        val pm = c.packageManager
        val h = Handler(Looper.getMainLooper())
        Thread {
            for ((pkg, iv) in targets) {
                val d: Drawable? = try {
                    pm.getApplicationIcon(pkg)
                } catch (e: Exception) {
                    null
                }
                if (d != null) h.post { iv.setImageDrawable(d) }
            }
        }.start()
    }
}

/** Baris daftar aplikasi: ikon, nama, keterangan kecil, dan satu view di kanan. */
class AppRow(c: Context, val extra: View) : LinearLayout(c) {
    val icon = ImageView(c)
    val title = Ui.text(c, "", 15f)
    val sub = Ui.text(c, "", 11f, Ui.MUTED)

    init {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val p = Ui.dp(c, 12)
        setPadding(p, Ui.dp(c, 8), p, Ui.dp(c, 8))

        val ip = LinearLayout.LayoutParams(Ui.dp(c, 40), Ui.dp(c, 40))
        ip.rightMargin = Ui.dp(c, 12)
        addView(icon, ip)

        title.maxLines = 1
        title.ellipsize = TextUtils.TruncateAt.END
        sub.maxLines = 1
        sub.ellipsize = TextUtils.TruncateAt.END
        val col = LinearLayout(c)
        col.orientation = LinearLayout.VERTICAL
        col.addView(title)
        col.addView(sub)
        addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        addView(extra)
    }
}
