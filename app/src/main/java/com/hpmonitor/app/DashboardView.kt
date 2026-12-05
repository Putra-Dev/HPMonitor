package com.hpmonitor.app

import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import java.util.Locale

class DashboardView(c: Context) : ScrollView(c) {
    private val stats = SystemStats(c)
    private val h = Handler(Looper.getMainLooper())
    private var running = false

    private val tvRam = Ui.text(c, "RAM", 13f)
    private val pbRam = Ui.bar(c)
    private val spRam = SparkView(c, Color.parseColor("#4FC3F7"))
    private val tvCpu = Ui.text(c, "CPU", 13f)
    private val pbCpu = Ui.bar(c)
    private val spCpu = SparkView(c, Color.parseColor("#FFB74D"))
    private val tvCores = Ui.text(c, "", 12f)
    private val tvStor = Ui.text(c, "Penyimpanan", 13f)
    private val pbStor = Ui.bar(c)
    private val tvBat = Ui.text(c, "Baterai", 13f)
    private val tvNet = Ui.text(c, "Jaringan", 13f)

    init {
        spRam.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(c, 60))
        spCpu.layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(c, 60))
        val root = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        addCard(root, "Memori (RAM)", tvRam, pbRam, spRam)
        addCard(root, "CPU", tvCpu, pbCpu, spCpu, tvCores)
        addCard(root, "Penyimpanan internal", tvStor, pbStor)
        addCard(root, "Baterai & suhu", tvBat)
        addCard(root, "Jaringan", tvNet)
        addView(root)
    }

    private fun addCard(root: LinearLayout, title: String, vararg views: View) {
        val card = Ui.card(context)
        card.addView(Ui.text(context, title, 16f, true))
        for (v in views) card.addView(v)
        root.addView(card)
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
        tvRam.text = "Terpakai ${Fmt.bytes(s.ramUsed)} dari ${Fmt.bytes(s.ramTotal)} ($ramPct%)"
        pbRam.progress = ramPct
        spRam.add(ramPct.toFloat())

        if (s.cpuLoad >= 0) {
            tvCpu.text = "Estimasi beban (dari frekuensi): ${s.cpuLoad}%"
            pbCpu.progress = s.cpuLoad
            spCpu.add(s.cpuLoad.toFloat())
        } else {
            tvCpu.text = "Frekuensi CPU tidak bisa dibaca di perangkat ini"
        }
        tvCores.text = s.cpuFreqs
            .mapIndexed { i, f -> "C$i " + (if (f > 0) "${f / 1000}MHz" else "off") }
            .joinToString("   ")

        val stPct = if (s.storTotal > 0) (s.storUsed * 100 / s.storTotal).toInt() else 0
        tvStor.text = "Terpakai ${Fmt.bytes(s.storUsed)} dari ${Fmt.bytes(s.storTotal)} ($stPct%)\n" +
            "Sisa ${Fmt.bytes(s.storTotal - s.storUsed)}"
        pbStor.progress = stPct

        val temp = String.format(Locale.US, "%.1f", s.batTemp)
        val chg = if (s.charging) " (mengisi)" else ""
        tvBat.text = "Level ${s.batLevel}%$chg\n" +
            "Suhu $temp°C  •  Thermal: ${s.thermal}\n" +
            "Voltase ${s.batVolt} mV  •  Arus ~${s.batCurrentMa} mA"

        tvNet.text = "Unduh ${Fmt.bytes(s.rxBps)}/s  •  Unggah ${Fmt.bytes(s.txBps)}/s"
    }
}
