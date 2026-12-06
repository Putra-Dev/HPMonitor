package com.hpmonitor.app

import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.Icon
import android.net.wifi.WifiManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView
import android.widget.Toast
import java.util.Locale

/**
 * Mode Turbo untuk game (tanpa root): RAM dibersihkan, notifikasi dibungkam (opsional),
 * Wi-Fi tanpa hemat daya, monitor melayang (suhu, CPU, RAM), dan jaga suhu selama bermain.
 * Berakhir otomatis ketika kamu keluar dari game (butuh Usage Access).
 */
class TurboService : Service() {

    companion object {
        const val ACTION_STOP = "com.hpmonitor.app.TURBO_STOP"
        const val EXTRA_PKG = "pkg"
        private const val CH = "turbo"

        @Volatile
        var activePkg: String? = null

        fun start(c: Context, pkg: String) {
            val i = Intent(c, TurboService::class.java)
            i.putExtra(EXTRA_PKG, pkg)
            c.startForegroundService(i)
        }

        fun stop(c: Context) {
            c.stopService(Intent(c, TurboService::class.java))
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var stats: SystemStats
    private lateinit var nm: NotificationManager
    private var game = ""
    private var gameLabel = ""
    private var hud: TextView? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var prevFilter = -1
    private var fgPkg: String? = null
    private var lastQ = 0L
    private var awaySince = 0L
    private var ticks = 0
    private var memBefore = 0L
    private var ramNote = ""
    private var lastTemp = 0f
    private var statLine = ""

    private val tick = object : Runnable {
        override fun run() {
            ticks++
            updateHud()
            if (ticks % 3 == 0) {
                watch()
                nm.notify(2, notif())
            }
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate() {
        super.onCreate()
        stats = SystemStats(this)
        nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CH, "Mode Turbo", NotificationManager.IMPORTANCE_LOW)
        )
        startForeground(2, notif())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        val p = intent?.getStringExtra(EXTRA_PKG)
        if (p == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        activate(p)
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        cleanup()
        super.onDestroy()
    }

    // ---------- sesi ----------

    private fun availMem(): Long {
        val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        return mi.availMem
    }

    private fun activate(p: String) {
        handler.removeCallbacksAndMessages(null)
        cleanup()
        game = p
        activePkg = p
        gameLabel = try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(p, 0)).toString()
        } catch (e: Exception) {
            p
        }
        ramNote = ""
        memBefore = availMem()
        ticks = 0
        fgPkg = null
        lastQ = System.currentTimeMillis() - 5000L
        awaySince = SystemClock.elapsedRealtime()

        if (Prefs.flag(this, "t_clean", true)) {
            Thread {
                val n = Guard.sweep(this, p)
                CacheTools.systemTrim(this)
                handler.postDelayed({
                    val gain = (availMem() - memBefore) / (1024L * 1024L)
                    ramNote = if (gain > 0L) "RAM kosong +$gain MB" else "RAM dibersihkan ($n aplikasi)"
                    nm.notify(2, notif())
                }, 2000)
            }.start()
        }
        if (Prefs.flag(this, "t_dnd", false)) enableDnd()
        if (Prefs.flag(this, "t_hud", false)) showHud()
        if (Prefs.flag(this, "t_wifi", true)) lockWifi()
        nm.notify(2, notif())
        handler.postDelayed(tick, 1000)
    }

    private fun cleanup() {
        hideHud()
        unlockWifi()
        restoreDnd()
        Thermal.restoreBrightness(this)
        activePkg = null
        game = ""
    }

    private fun notif(): Notification {
        val stopPi = PendingIntent.getService(
            this, 3, Intent(this, TurboService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        val openPi = PendingIntent.getActivity(
            this, 4, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val stopAct = Notification.Action.Builder(
            Icon.createWithResource(this, R.drawable.ic_stat), "Berhenti", stopPi
        ).build()
        val title = if (game.isEmpty()) "Turbo" else "Turbo  •  $gameLabel"
        val line = if (statLine.isNotEmpty()) statLine else "Menyiapkan..."
        val big = line + (if (ramNote.isNotEmpty()) "\n⚡ $ramNote" else "")
        return Notification.Builder(this, CH)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setContentText(line)
            .setStyle(Notification.BigTextStyle().bigText(big))
            .setContentIntent(openPi)
            .addAction(stopAct)
            .setOngoing(true)
            .build()
    }

    // ---------- pemantauan ----------

    private fun pollForeground() {
        try {
            val usm = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val now = System.currentTimeMillis()
            val ev = usm.queryEvents(lastQ, now)
            val e = UsageEvents.Event()
            while (ev != null && ev.hasNextEvent()) {
                ev.getNextEvent(e)
                if (e.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND) fgPkg = e.packageName
            }
            lastQ = now
        } catch (e: Exception) {
        }
    }

    private fun watch() {
        if (Prefs.flag(this, "thermal_on", false)) Thermal.onTemperature(this, lastTemp)
        if (CacheTools.hasUsage(this)) {
            pollForeground()
            val now = SystemClock.elapsedRealtime()
            if (fgPkg == game) {
                awaySince = now
            } else if (now - awaySince > 25000L) {
                Toast.makeText(this, "Turbo selesai: kamu keluar dari $gameLabel", Toast.LENGTH_SHORT).show()
                stopSelf()
            }
        }
    }

    private fun updateHud() {
        val s = stats.read()
        lastTemp = s.batTemp
        val mhz = (s.cpuFreqs.maxOrNull() ?: -1L) / 1000L
        statLine = String.format(
            Locale.US, "🌡%.1f°  CPU %d MHz  RAM %s",
            s.batTemp, mhz, Fmt.bytes(s.ramTotal - s.ramUsed)
        )
        val h = hud ?: return
        h.text = String.format(
            Locale.US, "%.1f°C  CPU %d MHz\nRAM bebas %s  Bat %d%%",
            s.batTemp, mhz, Fmt.bytes(s.ramTotal - s.ramUsed), s.batLevel
        )
        h.setTextColor(if (Thermal.isHot(this, s.batTemp)) Ui.BAD else Color.WHITE)
    }

    // ---------- monitor melayang ----------

    private fun showHud() {
        if (hud != null) return
        if (!Settings.canDrawOverlays(this)) return
        try {
            val t = TextView(this)
            t.textSize = 11f
            t.setTextColor(Color.WHITE)
            t.background = Ui.rounded(this, Color.parseColor("#B30B1220"), 10)
            t.setPadding(Ui.dp(this, 10), Ui.dp(this, 6), Ui.dp(this, 10), Ui.dp(this, 6))
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            )
            lp.gravity = Gravity.TOP or Gravity.START
            lp.x = Ui.dp(this, 8)
            lp.y = Ui.dp(this, 36)
            (getSystemService(Context.WINDOW_SERVICE) as WindowManager).addView(t, lp)
            hud = t
        } catch (e: Exception) {
            hud = null
        }
    }

    private fun hideHud() {
        val h = hud ?: return
        try {
            (getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeView(h)
        } catch (e: Exception) {
        }
        hud = null
    }

    // ---------- jangan ganggu & Wi-Fi ----------

    private fun enableDnd() {
        if (!nm.isNotificationPolicyAccessGranted) return
        prevFilter = nm.currentInterruptionFilter
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALARMS)
    }

    private fun restoreDnd() {
        if (prevFilter < 0) return
        if (nm.isNotificationPolicyAccessGranted) {
            val f = if (prevFilter <= 0) NotificationManager.INTERRUPTION_FILTER_ALL else prevFilter
            nm.setInterruptionFilter(f)
        }
        prevFilter = -1
    }

    private fun lockWifi() {
        try {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val l = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "hpmonitor:turbo")
            l.acquire()
            wifiLock = l
        } catch (e: Exception) {
        }
    }

    private fun unlockWifi() {
        try {
            val l = wifiLock
            if (l != null && l.isHeld) l.release()
        } catch (e: Exception) {
        }
        wifiLock = null
    }
}
