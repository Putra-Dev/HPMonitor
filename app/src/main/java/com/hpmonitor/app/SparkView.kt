package com.hpmonitor.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View

/** Grafik garis sederhana (0..100) untuk 60 sampel terakhir. */
class SparkView(c: Context, col: Int) : View(c) {
    private val data = ArrayList<Float>()

    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = col
        style = Paint.Style.STROKE
        strokeWidth = 4f
    }
    private val grid = Paint().apply {
        color = 0x33FFFFFF
        strokeWidth = 2f
    }

    fun add(v: Float) {
        data.add(v.coerceIn(0f, 100f))
        if (data.size > 60) data.removeAt(0)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        canvas.drawLine(0f, h / 2f, w, h / 2f, grid)
        if (data.size < 2) return
        val path = Path()
        val step = w / 59f
        for (i in data.indices) {
            val x = i * step
            val y = h - (data[i] / 100f) * h
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        canvas.drawPath(path, line)
    }
}
