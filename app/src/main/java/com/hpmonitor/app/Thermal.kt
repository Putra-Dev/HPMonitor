package com.hpmonitor.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import java.util.Locale

/**
 * Jaga suhu tanpa root: saat panas, aplikasi latar belakang ditutup, kecerahan diturunkan
 * (opsional, butuh izin "ubah setelan sistem"), dan pengguna diberi peringatan.
 * Kecerahan dikembalikan setelah suhu turun.
 */
object Thermal {
    private var lastCool = 0L
    private var lastNotify = 0L

    fun limit(c: Context): Int = Prefs.num(c, "thermal_limit", 42).coerceIn(35, 55)

    fun isHot(c: Context, t: Float): Boolean {
        if (t >= limit(c)) return true
        if (Build.VERSION.SDK_INT >= 29) {
            val pm = c.getSystemService(Context.POWER_SERVICE) as PowerManager
            if (pm.currentThermalStatus >= PowerManager.THERMAL_STATUS_MODERATE) return true
        }
        return false
    }

    /** Dipanggil tiap suhu baterai berubah. */
    fun onTemperature(c: Context, t: Float) {
        val now = SystemClock.elapsedRealtime()
        if (isHot(c, t)) {
            if (now - lastCool > 120000L) {
                lastCool = now
                cool(c, t, now)
            }
        } else if (t <= limit(c) - 3) {
            restoreBrightness(c)
        }
    }

    private fun cool(c: Context, t: Float, now: Long) {
        val n = Guard.sweep(c)
        if (Prefs.flag(c, "dim_hot", false)) dim(c)
        if (now - lastNotify > 300000L) {
            lastNotify = now
            notifyHot(c, t, n)
        }
    }

    private fun notifyHot(c: Context, t: Float, n: Int) {
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel("thermal", "Peringatan suhu", NotificationManager.IMPORTANCE_HIGH)
        )
        val open = PendingIntent.getActivity(
            c, 1, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val txt = "Suhu " + String.format(Locale.US, "%.1f", t) + "°C. " + n +
            " aplikasi latar belakang ditutup. Istirahatkan HP, lepas casing dan charger."
        val b = Notification.Builder(c, "thermal")
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("HP panas")
            .setContentText(txt)
            .setStyle(Notification.BigTextStyle().bigText(txt))
            .setContentIntent(open)
            .setAutoCancel(true)
        nm.notify(7, b.build())
    }

    private fun dim(c: Context) {
        if (Prefs.flag(c, "dimmed", false)) return
        if (!Settings.System.canWrite(c)) return
        try {
            val cr = c.contentResolver
            val cur = Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS, 128)
            val mode = Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, 0)
            Prefs.setNum(c, "prev_bright", cur)
            Prefs.setNum(c, "prev_mode", mode)
            Settings.System.putInt(
                cr, Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
            )
            Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, minOf(cur, 70))
            Prefs.setFlag(c, "dimmed", true)
        } catch (e: Exception) {
        }
    }

    fun restoreBrightness(c: Context) {
        if (!Prefs.flag(c, "dimmed", false)) return
        try {
            if (Settings.System.canWrite(c)) {
                val cr = c.contentResolver
                Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, Prefs.num(c, "prev_bright", 128))
                Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Prefs.num(c, "prev_mode", 0))
            }
        } catch (e: Exception) {
        }
        Prefs.setFlag(c, "dimmed", false)
    }
}
