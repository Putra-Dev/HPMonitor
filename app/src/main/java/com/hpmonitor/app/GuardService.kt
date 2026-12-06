package com.hpmonitor.app

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import java.util.Locale

/** Layanan latar belakang untuk Penjaga otomatis dan Jaga suhu. Berjalan bila salah satunya aktif. */
class GuardService : Service() {

    companion object {
        const val ACTION_SWEEP = "com.hpmonitor.app.SWEEP"
        private const val CHANNEL = "guard"

        fun start(c: Context) {
            c.startForegroundService(Intent(c, GuardService::class.java))
        }

        fun stop(c: Context) {
            c.stopService(Intent(c, GuardService::class.java))
        }

        /** Jalankan layanan bila penjaga atau jaga suhu aktif; hentikan bila keduanya mati. */
        fun sync(c: Context) {
            if (Prefs.guardOn(c) || Prefs.flag(c, "thermal_on", false)) start(c) else stop(c)
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var stats: SystemStats
    private lateinit var nm: NotificationManager

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, i: Intent) {
            when (i.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    if (Prefs.guardOn(ctx)) handler.postDelayed({ Guard.sweep(ctx) }, 3000)
                }
                ACTION_SWEEP -> {
                    if (Prefs.guardOn(ctx) && (!interactive() || Prefs.sweepWhileOn(ctx))) Guard.sweep(ctx)
                    schedule()
                }
                Intent.ACTION_BATTERY_CHANGED -> {
                    if (Prefs.flag(ctx, "thermal_on", false)) {
                        val t = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) / 10f
                        Thermal.onTemperature(ctx, t)
                    }
                }
            }
        }
    }

    private val tick = object : Runnable {
        override fun run() {
            if (interactive()) nm.notify(1, buildNotification())
            handler.postDelayed(this, 5000)
        }
    }

    private fun interactive(): Boolean =
        (getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive

    private fun alarmIntent(): PendingIntent = PendingIntent.getBroadcast(
        this, 0,
        Intent(ACTION_SWEEP).setPackage(packageName),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun intervalMs(): Long = Prefs.intervalMin(this).toLong() * 60000L

    private fun schedule() {
        if (!Prefs.guardOn(this)) return
        val am = getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.setExactAndAllowWhileIdle(
            AlarmManager.ELAPSED_REALTIME_WAKEUP,
            SystemClock.elapsedRealtime() + intervalMs(),
            alarmIntent()
        )
    }

    private fun buildNotification(): Notification {
        val s = stats.read()
        val pct = if (s.ramTotal > 0) (s.ramUsed * 100 / s.ramTotal).toInt() else 0
        val temp = String.format(Locale.US, "%.1f", s.batTemp)
        val g = Prefs.guardOn(this)
        val th = Prefs.flag(this, "thermal_on", false)

        // Judul singkat; ikon menunjukkan fitur yang aktif (🔒 penjaga, 🌡 jaga suhu)
        val title = "HP Monitor" + (if (g) "  🔒" else "") + (if (th) "  🌡" else "")
        val line = "RAM $pct%  •  🔋${s.batLevel}%  •  $temp°"
        val big = "RAM terpakai $pct%\n" +
            "🔋 Baterai ${s.batLevel}%  •  $temp°C\n" +
            (if (g) "🔒 Penjaga aktif  •  ${Prefs.whitelist(this).size} diizinkan  •  tiap ${Prefs.intervalMin(this)} mnt"
            else "🔓 Penjaga mati") + "\n" +
            (if (th) "🌡 Jaga suhu aktif  •  batas ${Thermal.limit(this)}°C" else "🌡 Jaga suhu mati")

        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setContentText(line)
            .setStyle(Notification.BigTextStyle().bigText(big))
            .setContentIntent(open)
            .setOngoing(true)
            .build()
    }

    override fun onCreate() {
        super.onCreate()
        stats = SystemStats(this)
        nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Penjaga latar belakang", NotificationManager.IMPORTANCE_LOW)
        )
        startForeground(1, buildNotification())

        val f = IntentFilter()
        f.addAction(Intent.ACTION_SCREEN_OFF)
        f.addAction(Intent.ACTION_BATTERY_CHANGED)
        f.addAction(ACTION_SWEEP)
        registerReceiver(receiver, f)

        schedule()
        handler.postDelayed(tick, 5000)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        schedule() // jadwal ulang bila interval diubah
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        try {
            unregisterReceiver(receiver)
        } catch (e: Exception) {
        }
        (getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(alarmIntent())
        Thermal.restoreBrightness(this)
        super.onDestroy()
    }
}
