package com.hpmonitor.app

import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import java.util.Locale

class DashboardView(c: Context) : ScrollView(c) {
    private val stats = SystemStats(c)
    private val h = Handler(Looper.getMainLooper())
    private var running = false

    private val ramBig = Ui.big(c)
    private val ramSub = Ui.text(c, "", 12f, Ui.MUTED)
    private val ramBar = Ui.bar(c)

    private val stoBig = Ui.big(c)
    private val stoSub = Ui.text(c, "", 12f, Ui.MUTED)
    private val stoBar = Ui.bar(c)

    private val cpuBig = Ui.big(c)
    private val cpuSub = Ui.text(c, "Estimasi beban dari frekuensi core", 12f, Ui.MUTED)
    private val cpuSpark = SparkView(c, Color.parseColor("#FBBF24"))
    private val cpuCores = Ui.text(c, "", 12f, Ui.MUTED)

    private val batBig = Ui.big(c)
    private val batSub = Ui.text(c, "", 13f, Ui.MUTED)

    private val netDown = Ui.text(c, "-", 20f, Ui.TEXT, true)
    private val netUp = Ui.text(c, "-", 20f, Ui.TEXT, true)

    init {
        val root = LinearLayout(c)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(Ui.dp(c, 6), Ui.dp(c, 4), Ui.dp(c, 6), Ui.dp(c, 16))

        // Baris 1: RAM dan penyimpanan
        val row = LinearLayout(c)
        row.orientation = LinearLayout.HORIZONTAL
        row.addView(metricCard("RAM", ramBig, ramSub, ramBar))
        row.addView(metricCard("Penyimpanan", stoBig, stoSub, stoBar))
        root.addView(row)

        // CPU
        cpuSpark.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(c, 56)
        )
        val cpu = Ui.card(c)
        cpu.addView(Ui.text(c, "CPU", 12f, Ui.MUTED, true))
        cpu.addView(cpuBig)
        cpu.addView(cpuSub)
        cpu.addView(Ui.space(c, 10))
        cpu.addView(cpuSpark)
        cpu.addView(Ui.space(c, 8))
        cpu.addView(cpuCores)
        root.addView(cpu)

        // Baterai
        val bat = Ui.card(c)
        bat.addView(Ui.text(c, "Baterai & suhu", 12f, Ui.MUTED, true))
        bat.addView(batBig)
        bat.addView(Ui.space(c, 4))
        bat.addView(batSub)
        root.addView(bat)

        // Jaringan
        val net = Ui.card(c)
        net.addView(Ui.text(c, "Jaringan", 12f, Ui.MUTED, true))
        net.addView(Ui.space(c, 6))
        val cols = LinearLayout(c)
        cols.orientation = LinearLayout.HORIZONTAL
        cols.addView(column("Unduh", netDown))
        cols.addView(column("Unggah", netUp))
        net.addView(cols)
        root.addView(net)

        addView(root)
    }

    private fun metricCard(title: String, big: TextView, sub: TextView, bar: ProgressBar): LinearLayout {
        val card = Ui.card(context, true)
        card.addView(Ui.text(context, title, 12f, Ui.MUTED, true))
        card.addView(big)
        card.addView(sub)
        card.addView(Ui.space(context, 10))
        card.addView(bar)
        return card
    }

    private fun column(label: String, value: TextView): LinearLayout {
        val l = LinearLayout(context)
        l.orientation = LinearLayout.VERTICAL
        l.addView(Ui.text(context, label, 12f, Ui.MUTED))
        l.addView(value)
        l.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        return l
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            update()
            h.postDelayed(this, 1000)
        }
    }

    fun start() {
        if (running) return
        running = true
        h.post(tick)
    }

    fun stop() {
        running = false
        h.removeCallbacks(tick)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        start()
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == View.VISIBLE) start() else stop()
    }

    private fun update() {
        val s = stats.read()

        val ramPct = if (s.ramTotal > 0) (s.ramUsed * 100 / s.ramTotal).toInt() else 0
        ramBig.text = "$ramPct%"
        ramBig.setTextColor(Ui.levelColor(ramPct))
        ramSub.text = "${Fmt.bytes(s.ramUsed)} / ${Fmt.bytes(s.ramTotal)}"
        Ui.setLevel(ramBar, ramPct)

        val stPct = if (s.storTotal > 0) (s.storUsed * 100 / s.storTotal).toInt() else 0
        stoBig.text = "$stPct%"
        stoBig.setTextColor(Ui.levelColor(stPct))
        stoSub.text = "Sisa ${Fmt.bytes(s.storTotal - s.storUsed)}"
        Ui.setLevel(stoBar, stPct)

        if (s.cpuLoad >= 0) {
            cpuBig.text = "${s.cpuLoad}%"
            cpuBig.setTextColor(Ui.levelColor(s.cpuLoad))
            cpuSpark.add(s.cpuLoad.toFloat())
        } else {
            cpuBig.text = "-"
        }
        cpuCores.text = s.cpuFreqs
            .mapIndexed { i, f -> "C$i " + (if (f > 0) "${f / 1000}MHz" else "off") }
            .joinToString("   ")

        batBig.text = "${s.batLevel}%"
        batBig.setTextColor(
            when {
                s.batLevel <= 15 -> Ui.BAD
                s.batLevel <= 30 -> Ui.WARN
                else -> Ui.GOOD
            }
        )
        val temp = String.format(Locale.US, "%.1f", s.batTemp)
        val chg = if (s.charging) "Mengisi" else "Tidak mengisi"
        batSub.text = "$chg  •  $temp°C  •  Thermal ${s.thermal}\n" +
            "${s.batVolt} mV  •  ~${s.batCurrentMa} mA"

        netDown.text = "${Fmt.bytes(s.rxBps)}/s"
        netUp.text = "${Fmt.bytes(s.txBps)}/s"
    }
}
