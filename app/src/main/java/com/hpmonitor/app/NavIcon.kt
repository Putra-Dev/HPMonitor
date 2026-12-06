package com.hpmonitor.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.view.View

/** Ikon garis sederhana untuk navigasi bawah (kotak 24x24). */
class NavIcon(c: Context, kind: Int) : View(c) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    init {
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        paint.color = Ui.MUTED
        when (kind) {
            0 -> { // denyut / monitor
                path.moveTo(2f, 12f)
                path.lineTo(7f, 12f)
                path.lineTo(10f, 5f)
                path.lineTo(14f, 19f)
                path.lineTo(17f, 12f)
                path.lineTo(22f, 12f)
            }
            1 -> { // tong sampah
                path.moveTo(4f, 6f)
                path.lineTo(20f, 6f)
                path.moveTo(9f, 6f)
                path.lineTo(9f, 3f)
                path.lineTo(15f, 3f)
                path.lineTo(15f, 6f)
                path.moveTo(6f, 6f)
                path.lineTo(7f, 20f)
                path.lineTo(17f, 20f)
                path.lineTo(18f, 6f)
                path.moveTo(10f, 10f)
                path.lineTo(10f, 16f)
                path.moveTo(14f, 10f)
                path.lineTo(14f, 16f)
            }
            3 -> { // petir (Turbo)
                path.moveTo(13f, 2f)
                path.lineTo(4f, 14f)
                path.lineTo(11f, 14f)
                path.lineTo(10f, 22f)
                path.lineTo(20f, 9f)
                path.lineTo(13f, 9f)
                path.close()
            }
            else -> { // perisai
                path.moveTo(12f, 2f)
                path.lineTo(20f, 5f)
                path.lineTo(20f, 12f)
                path.lineTo(12f, 22f)
                path.lineTo(4f, 12f)
                path.lineTo(4f, 5f)
                path.close()
                path.moveTo(8.5f, 12f)
                path.lineTo(11f, 14.5f)
                path.lineTo(15.5f, 9.5f)
            }
        }
    }

    fun tint(color: Int) {
        paint.color = color
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val s = minOf(width, height) / 24f
        canvas.save()
        canvas.scale(s, s)
        canvas.drawPath(path, paint)
        canvas.restore()
    }
}
