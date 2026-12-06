package com.hpmonitor.app

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast

/**
 * Otomatisasi Info Aplikasi lewat Aksesibilitas, dua mode:
 *  - STOP  : tekan "Force stop" lalu konfirmasi OK.
 *  - CACHE : tekan "Hapus cache" (lewat Penyimpanan bila perlu).
 *
 * Mesin memakai polling 200 ms (bukan menunggu event), tiap aplikasi punya batas waktu,
 * dan ada layar progres dengan tombol Batal. Tidak pernah menekan "Hapus data".
 * Jika label tombol di ROM-mu berbeda, tambahkan ke daftar di companion object.
 */
class AutoService : AccessibilityService() {

    enum class Mode { STOP, CACHE }

    companion object {
        @Volatile
        var instance: AutoService? = null

        @Volatile
        var onProgress: ((Int, Int, String) -> Unit)? = null

        @Volatile
        var onFinish: ((Int, Int) -> Unit)? = null

        private const val PAGE_TIMEOUT = 3500L
        private const val STEP_TIMEOUT = 2200L

        // Cocok sebagian (huruf kecil)
        private val STOP_LABELS = listOf(
            "force stop", "paksa berhenti", "hentikan paksa", "berhenti paksa", "paksa henti"
        )

        // Cocok persis (tombol konfirmasi dialog)
        private val OK_LABELS = listOf("ok", "oke", "ya", "yes")

        // Harus diawali kata ini; teks yang memuat "data" diabaikan
        private val CACHE_LABELS = listOf(
            "clear cache", "hapus cache", "kosongkan cache", "bersihkan cache", "hapus tembolok"
        )

        // Hanya untuk berpindah ke halaman yang berisi tombol cache (cocok persis)
        private val NAV_LABELS = listOf(
            "storage & cache", "penyimpanan & cache", "penyimpanan dan cache",
            "storage", "penyimpanan", "clear data", "hapus data"
        )

        fun isEnabled(c: Context): Boolean {
            val s = Settings.Secure.getString(
                c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            val cn = ComponentName(c, AutoService::class.java)
            return s.contains(cn.flattenToString()) || s.contains(cn.flattenToShortString())
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private val queue = ArrayDeque<String>()
    private var mode = Mode.STOP
    private var running = false
    private var cur: String? = null
    private var phase = 0 // 1 cari tombol, 2 konfirmasi / tunggu tombol cache, 3 jeda singkat
    private var phaseAt = 0L
    private var pkgAt = 0L
    private var opened = 0
    private var navClicked = false
    private var total = 0
    private var done = 0
    private var skipped = 0
    private var failStreak = 0

    private var overlay: View? = null
    private var overlaySub: TextView? = null
    private var overlayBar: ProgressBar? = null

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            try {
                step()
            } catch (e: Exception) {
            }
            if (running) handler.postDelayed(this, 200)
        }
    }

    // ---------- kontrol ----------

    fun run(m: Mode, pkgs: List<String>) {
        handler.removeCallbacks(tick)
        if (pkgs.isEmpty()) {
            onFinish?.invoke(0, 0)
            return
        }
        queue.clear()
        queue.addAll(pkgs)
        mode = m
        total = pkgs.size
        done = 0
        skipped = 0
        failStreak = 0
        running = true
        showOverlay(if (m == Mode.STOP) "Menghentikan aplikasi" else "Membersihkan cache")
        advance()
        handler.postDelayed(tick, 200)
    }

    private fun stopEngine() {
        running = false
        handler.removeCallbacks(tick)
        removeOverlay()
    }

    private fun cancelByUser() {
        stopEngine()
        bringToFront()
        onFinish?.invoke(done, total)
    }

    private fun finish() {
        stopEngine()
        Toast.makeText(this, "Selesai: $done dari $total aplikasi", Toast.LENGTH_LONG).show()
        bringToFront()
        onFinish?.invoke(done, total)
    }

    private fun abort(msg: String) {
        stopEngine()
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
        bringToFront()
        onFinish?.invoke(done, total)
    }

    private fun bringToFront() {
        try {
            val i = Intent(this, MainActivity::class.java)
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(i)
        } catch (e: Exception) {
            performGlobalAction(GLOBAL_ACTION_HOME)
        }
    }

    // ---------- antrian ----------

    private fun labelOf(p: String): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(p, 0)).toString()
    } catch (e: Exception) {
        p
    }

    private fun advance() {
        val p = queue.removeFirstOrNull()
        if (p == null) {
            finish()
            return
        }
        cur = p
        navClicked = false
        opened = 0
        pkgAt = SystemClock.uptimeMillis()
        val label = labelOf(p)
        val n = done + skipped
        onProgress?.invoke(n, total, label)
        overlaySub?.text = "${n + 1} dari $total  •  $label"
        overlayBar?.progress = if (total > 0) n * 100 / total else 0
        open(p)
    }

    private fun open(p: String) {
        opened++
        phase = 1
        phaseAt = SystemClock.uptimeMillis()
        try {
            val i = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", p, null)
            )
            i.addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TASK or
                    Intent.FLAG_ACTIVITY_NO_ANIMATION or
                    Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
            )
            startActivity(i)
        } catch (e: Exception) {
        }
    }

    private fun completeNow() {
        done++
        failStreak = 0
        advance()
    }

    private fun skip() {
        skipped++
        failStreak++
        if (failStreak >= 3) {
            abort("Gagal 3 kali berturut-turut. Pastikan izin pop-up MIUI aktif dan layar menyala.")
            return
        }
        advance()
    }

    // ---------- satu langkah (dipanggil tiap 200 ms) ----------

    private fun step() {
        val p = cur ?: return
        val now = SystemClock.uptimeMillis()

        if (phase == 3) {
            if (now - phaseAt >= 350L) completeNow()
            return
        }

        val timeout = if (phase == 1) PAGE_TIMEOUT else STEP_TIMEOUT
        val since = if (phase == 1) pkgAt else phaseAt
        if (now - since > timeout) {
            skip()
            return
        }

        val root = rootInActiveWindow ?: return
        if (phase == 1 && root.packageName?.toString() == packageName) {
            // Pengaturan belum terbuka; coba buka sekali lagi
            if (opened < 2 && now - phaseAt > 1300L) open(p)
            return
        }

        if (mode == Mode.STOP) {
            if (phase == 1) findStop(root, now) else confirm(root, now)
        } else {
            findCache(root, now)
        }
    }

    private fun clickable(n: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var x: AccessibilityNodeInfo? = n
        var depth = 0
        while (x != null && depth < 4) {
            if (x.isClickable) return x
            x = x.parent
            depth++
        }
        return null
    }

    private fun findStop(root: AccessibilityNodeInfo, now: Long) {
        for (label in STOP_LABELS) {
            val nodes = root.findAccessibilityNodeInfosByText(label) ?: continue
            for (n in nodes) {
                val t = clickable(n) ?: continue
                if (!t.isEnabled) {
                    // tombol nonaktif = aplikasi sudah berhenti
                    completeNow()
                    return
                }
                if (t.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    phase = 2
                    phaseAt = now
                    return
                }
            }
        }
    }

    private fun confirm(root: AccessibilityNodeInfo, now: Long) {
        for (label in OK_LABELS) {
            val nodes = root.findAccessibilityNodeInfosByText(label) ?: continue
            for (n in nodes) {
                val txt = n.text?.toString()?.trim() ?: continue
                if (!txt.equals(label, ignoreCase = true)) continue
                val t = clickable(n) ?: continue
                if (t.isEnabled && t.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    phase = 3
                    phaseAt = now
                    return
                }
            }
        }
        // Tidak ada dialog tapi tombol Force stop sudah nonaktif = sudah berhenti
        for (label in STOP_LABELS) {
            val nodes = root.findAccessibilityNodeInfosByText(label) ?: continue
            for (n in nodes) {
                val t = clickable(n) ?: continue
                if (!t.isEnabled) {
                    completeNow()
                    return
                }
            }
        }
    }

    private fun findCache(root: AccessibilityNodeInfo, now: Long) {
        // 1) tombol "Hapus cache" langsung
        for (label in CACHE_LABELS) {
            val nodes = root.findAccessibilityNodeInfosByText(label) ?: continue
            for (n in nodes) {
                val txt = n.text?.toString()?.trim()?.lowercase() ?: continue
                if (!txt.startsWith(label) || txt.contains("data")) continue
                val t = clickable(n) ?: continue
                if (!t.isEnabled) {
                    // tombol nonaktif = cache sudah kosong
                    completeNow()
                    return
                }
                if (t.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    phase = 3
                    phaseAt = now
                    return
                }
            }
        }
        // 2) pindah satu kali ke halaman Penyimpanan (hanya membuka, tidak menghapus apa pun)
        if (navClicked || phase != 1) return
        for (label in NAV_LABELS) {
            val nodes = root.findAccessibilityNodeInfosByText(label) ?: continue
            for (n in nodes) {
                val txt = n.text?.toString()?.trim() ?: continue
                if (!txt.equals(label, ignoreCase = true)) continue
                val t = clickable(n) ?: continue
                if (!t.isEnabled) continue
                if (t.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    navClicked = true
                    phase = 2
                    phaseAt = now
                    return
                }
            }
        }
    }

    // ---------- layar progres (overlay aksesibilitas) ----------

    private fun showOverlay(title: String) {
        if (overlay != null) return
        try {
            val root = LinearLayout(this)
            root.orientation = LinearLayout.VERTICAL
            root.gravity = Gravity.CENTER
            root.isClickable = true
            root.setBackgroundColor(Color.parseColor("#F20B1220"))
            val p = Ui.dp(this, 32)
            root.setPadding(p, p, p, p)

            val t = Ui.text(this, title, 20f, Ui.TEXT, true)
            t.gravity = Gravity.CENTER
            val hint = Ui.text(this, "Jangan sentuh layar sampai selesai.", 13f, Ui.MUTED)
            hint.gravity = Gravity.CENTER
            val s = Ui.text(this, "", 14f, Ui.TEXT)
            s.gravity = Gravity.CENTER
            val b = Ui.bar(this)
            val cancel = Ui.ghostButton(this, "Batal") { cancelByUser() }

            root.addView(t)
            root.addView(hint)
            root.addView(Ui.space(this, 24))
            root.addView(s)
            root.addView(Ui.space(this, 12))
            root.addView(b)
            root.addView(Ui.space(this, 32))
            root.addView(cancel)

            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            )
            (getSystemService(Context.WINDOW_SERVICE) as WindowManager).addView(root, lp)
            overlay = root
            overlaySub = s
            overlayBar = b
        } catch (e: Exception) {
            overlay = null
            overlaySub = null
            overlayBar = null
        }
    }

    private fun removeOverlay() {
        val o = overlay ?: return
        try {
            (getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeView(o)
        } catch (e: Exception) {
        }
        overlay = null
        overlaySub = null
        overlayBar = null
    }

    // ---------- siklus hidup ----------

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {}

    override fun onInterrupt() {}

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onUnbind(intent: Intent?): Boolean {
        stopEngine()
        instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        stopEngine()
        instance = null
        super.onDestroy()
    }
}
