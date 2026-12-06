package com.hpmonitor.app

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast

/**
 * Otomatisasi Info Aplikasi lewat Aksesibilitas, dua mode:
 *  - STOP  : tekan "Force stop" + OK, lalu VERIFIKASI status berhenti (ulang sekali bila belum).
 *  - CACHE : Penyimpanan > Hapus data (hanya membuka menu) > Hapus cache.
 *
 * Mesin memakai polling 200 ms, membaca SEMUA jendela aplikasi (dialog dan popup MIUI ikut),
 * memastikan halaman milik aplikasi yang benar, dan mencatat hasil tiap aplikasi
 * (tombol "Salin diagnosa"). Tidak pernah menekan "Hapus data".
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

        /** Catatan hasil dan isi layar saat gagal; disalin lewat tombol "Salin diagnosa". */
        @Volatile
        var report: String = ""

        /** Aplikasi yang tetap aktif walau sudah di-force-stop pada proses terakhir. */
        @Volatile
        var lastAlive: List<String> = emptyList()

        /** Aplikasi dengan tombol Force stop nonaktif yang mungkin masih berjalan (beserta alasannya). */
        @Volatile
        var lastLocked: List<String> = emptyList()

        private const val PAGE_TIMEOUT = 6000L
        private const val STEP_TIMEOUT = 3500L

        // Cocok sebagian (huruf kecil)
        private val STOP_LABELS = listOf(
            "force stop", "paksa berhenti", "hentikan paksa", "berhenti paksa", "paksa henti"
        )

        // Cocok persis (tombol konfirmasi dialog)
        private val OK_LABELS = listOf("ok", "oke", "ya", "yes")

        // Tombol "hapus semua" di layar Recent (dicari lewat id view atau label)
        private val CLEAR_LABELS = listOf("clear all", "hapus semua", "tutup semua", "bersihkan semua", "clean all")

        // Harus diawali kata ini; teks yang memuat "data" diabaikan
        private val CACHE_LABELS = listOf(
            "clear cache", "hapus cache", "kosongkan cache", "bersihkan cache", "hapus tembolok"
        )

        // Tombol yang hanya MEMBUKA menu popup berisi "Hapus cache" (cocok persis)
        private val DATA_LABELS = listOf("hapus data", "clear data")

        // Hanya untuk berpindah ke halaman/menu yang berisi tombol cache (cocok persis)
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
    private val rep = StringBuilder()
    private val retried = HashSet<String>()
    private val aliveNow = ArrayList<String>()
    private val lockedNow = ArrayList<String>()
    private var blockers: Map<String, String> = emptyMap()
    private var hint: Map<String, Long> = emptyMap()
    private var freed = 0L
    private var shownFreed = 0f
    private var freedAnim: ValueAnimator? = null
    private var memStart = 0L
    private var mode = Mode.STOP
    private var running = false
    private var cur: String? = null
    private var curLabel = ""
    private var note = ""
    private var phase = 0 // 1 cari tombol, 2 konfirmasi / tunggu tombol cache, 3 jeda + verifikasi
    private var phaseAt = 0L
    private var pkgAt = 0L
    private var opened = 0
    private var pageReady = false
    private var navCount = 0
    private var lastNav = ""
    private var confirmedCache = false
    private var total = 0
    private var done = 0
    private var skipped = 0
    private var failStreak = 0

    // tahap Recent (buang kartu aplikasi)
    private var stage = 0 // 0 = per aplikasi, 1 = layar Recent
    private var recLabels: List<String> = emptyList()
    private var recAt = 0L
    private var recGestureAt = 0L
    private var recEmpty = 0
    private var recDismissed = 0
    private var recClearTried = false
    private val recTries = HashMap<String, Int>()

    private var overlay: View? = null
    private var overlaySub: TextView? = null
    private var overlayBar: ProgressBar? = null
    private var overlayFreed: TextView? = null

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

    fun run(
        m: Mode,
        pkgs: List<String>,
        hints: Map<String, Long> = emptyMap(),
        recents: List<String> = emptyList()
    ) {
        handler.removeCallbacks(tick)
        if (pkgs.isEmpty() && recents.isEmpty()) {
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
        hint = hints
        recLabels = recents
        stage = 0
        recDismissed = 0
        freed = 0L
        shownFreed = 0f
        retried.clear()
        aliveNow.clear()
        lastAlive = emptyList()
        lockedNow.clear()
        lastLocked = emptyList()
        blockers = if (m == Mode.STOP) Guard.blockReasons(this) else emptyMap()
        memStart = availMem()
        rep.setLength(0)
        rep.append("Mode: ").append(m).append("  |  ").append(Build.MODEL)
            .append("  |  Android ").append(Build.VERSION.RELEASE).append('\n')
        report = ""
        running = true
        showOverlay(if (m == Mode.STOP) "Menghentikan aplikasi" else "Membersihkan cache")
        if (queue.isEmpty()) beginRecents() else advance()
        handler.postDelayed(tick, 200)
    }

    private fun availMem(): Long {
        val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)
        return mi.availMem
    }

    private fun stopEngine() {
        running = false
        handler.removeCallbacks(tick)
        freedAnim?.cancel()
        freedAnim = null
        removeOverlay()
    }

    private fun cancelByUser() {
        stopEngine()
        publishReport()
        bringToFront()
        onFinish?.invoke(done, total)
    }

    private fun publishReport() {
        rep.append("\nRingkasan: berhasil=").append(done)
            .append(", dilewati=").append(skipped)
            .append(", total=").append(total).append('\n')
        if (aliveNow.isNotEmpty()) {
            rep.append("Masih aktif setelah force stop: ").append(aliveNow.joinToString(", ")).append('\n')
        }
        if (lockedNow.isNotEmpty()) {
            rep.append("Tombol Force stop nonaktif tapi mungkin masih berjalan: ")
                .append(lockedNow.joinToString(", ")).append('\n')
        }
        report = rep.toString()
        lastAlive = ArrayList(aliveNow)
        lastLocked = ArrayList(lockedNow)
    }

    private fun finish() {
        if (mode == Mode.STOP && stage == 0 && recLabels.isNotEmpty()) beginRecents() else finalFinish()
    }

    private fun finalFinish() {
        stopEngine()
        publishReport()
        var msg = if (total > 0) "Selesai: $done dari $total aplikasi" else "Selesai"
        if (recLabels.isNotEmpty()) msg += "  •  Recent: $recDismissed kartu dibuang"
        if (mode == Mode.STOP) {
            val gain = (availMem() - memStart) / (1024L * 1024L)
            if (gain > 20L) msg += "  •  RAM kosong +$gain MB"
            if (aliveNow.isNotEmpty()) msg += "  •  aktif lagi: " + aliveNow.take(3).joinToString(", ")
            if (lockedNow.isNotEmpty()) msg += "  •  terlindungi: " + lockedNow.size
        }
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
        bringToFront()
        onFinish?.invoke(done, total)
    }

    private fun abort(msg: String) {
        stopEngine()
        publishReport()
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

    private fun setBar(target: Int) {
        val b = overlayBar ?: return
        ObjectAnimator.ofInt(b, "progress", b.progress, target).setDuration(300).start()
    }

    private fun advance() {
        val p = queue.removeFirstOrNull()
        if (p == null) {
            finish()
            return
        }
        cur = p
        curLabel = labelOf(p)
        navCount = 0
        lastNav = ""
        confirmedCache = false
        pageReady = false
        note = ""
        opened = 0
        pkgAt = SystemClock.uptimeMillis()
        val n = done + skipped
        onProgress?.invoke(n, total, curLabel)
        overlaySub?.text = "${n + 1} dari $total  •  $curLabel"
        setBar(if (total > 0) n * 100 / total else 0)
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
            var f = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_NO_ANIMATION or
                Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
            // Bersihkan tumpukan Pengaturan tiap beberapa aplikasi agar tidak menumpuk
            if ((done + skipped) % 6 == 0) f = f or Intent.FLAG_ACTIVITY_CLEAR_TASK
            i.addFlags(f)
            startActivity(i)
        } catch (e: Exception) {
            note = "startActivity gagal: ${e.javaClass.simpleName}"
        }
    }

    private fun completeNow(why: String) {
        val p = cur ?: ""
        rep.append("OK    ").append(p).append(" : ").append(why).append('\n')
        if (mode == Mode.CACHE && why != "cache kosong") {
            freed += hint[p] ?: 0L
            animateFreed()
        }
        done++
        failStreak = 0
        advance()
    }

    private fun skip() {
        recordSkip(cur ?: "")
        skipped++
        failStreak++
        if (failStreak >= 3) {
            abort("Gagal 3 kali berturut-turut. Ketuk \"Salin diagnosa\" lalu kirim ke saya.")
            return
        }
        advance()
    }

    private fun animateFreed() {
        val tv = overlayFreed ?: return
        freedAnim?.cancel()
        val a = ValueAnimator.ofFloat(shownFreed, freed.toFloat())
        a.duration = 600
        a.addUpdateListener { anim ->
            val v = anim.animatedValue as Float
            shownFreed = v
            tv.text = Fmt.bytes(v.toLong())
        }
        freedAnim = a
        a.start()
        tv.animate().scaleX(1.1f).scaleY(1.1f).setDuration(120).withEndAction {
            tv.animate().scaleX(1f).scaleY(1f).setDuration(160).start()
        }.start()
    }

    // ---------- membaca layar ----------

    /** Semua jendela aplikasi selain aplikasi ini (dialog dan popup ikut). */
    private fun roots(): List<AccessibilityNodeInfo> {
        val out = ArrayList<AccessibilityNodeInfo>()
        try {
            for (w in windows) {
                if (w.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
                val r = w.root ?: continue
                if (r.packageName?.toString() == packageName) continue
                out.add(r)
            }
        } catch (e: Exception) {
        }
        if (out.isEmpty()) {
            val r = rootInActiveWindow
            if (r != null && r.packageName?.toString() != packageName) out.add(r)
        }
        return out
    }

    private fun nodeLabel(n: AccessibilityNodeInfo): String =
        (n.text ?: n.contentDescription)?.toString()?.trim() ?: ""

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

    private fun hasText(rts: List<AccessibilityNodeInfo>, s: String): Boolean {
        if (s.isEmpty()) return true
        for (r in rts) {
            val nodes = r.findAccessibilityNodeInfosByText(s)
            if (nodes != null && nodes.isNotEmpty()) return true
        }
        return false
    }

    /** Jalankan [fn] untuk setiap node yang cocok dengan [label]; berhenti saat [fn] mengembalikan true. */
    private fun each(
        rts: List<AccessibilityNodeInfo>,
        label: String,
        fn: (AccessibilityNodeInfo) -> Boolean
    ): Boolean {
        for (r in rts) {
            val nodes = r.findAccessibilityNodeInfosByText(label) ?: continue
            for (n in nodes) {
                if (fn(n)) return true
            }
        }
        return false
    }

    private fun dumpTree(n: AccessibilityNodeInfo?, depth: Int, sb: StringBuilder, count: IntArray) {
        if (n == null || count[0] >= 150 || depth > 14) return
        count[0]++
        val t = nodeLabel(n)
        val vid = n.viewIdResourceName
        if (t.isNotEmpty() || n.isClickable || vid != null) {
            sb.append("  ".repeat(depth))
            sb.append(n.className?.toString()?.substringAfterLast('.') ?: "?")
            if (vid != null) sb.append(" #").append(vid.substringAfter('/'))
            if (t.isNotEmpty()) sb.append(" \"").append(t.take(40)).append('"')
            if (n.isClickable) sb.append(" [klik]")
            if (!n.isEnabled) sb.append(" [mati]")
            sb.append('\n')
        }
        for (i in 0 until n.childCount) dumpTree(n.getChild(i), depth + 1, sb, count)
    }

    private fun recordSkip(p: String) {
        if (rep.length > 24000) return
        rep.append("\n=== GAGAL: ").append(p)
            .append(" | fase=").append(phase)
            .append(" | nav=").append(navCount)
            .append(" | halamanSiap=").append(pageReady).append('\n')
        if (note.isNotEmpty()) rep.append("Catatan: ").append(note).append('\n')
        val rts = roots()
        if (rts.isEmpty()) rep.append("(tidak ada jendela aplikasi lain yang terbaca)\n")
        for (r in rts) {
            rep.append("[jendela ").append(r.packageName).append("]\n")
            dumpTree(r, 0, rep, IntArray(1))
        }
        report = rep.toString()
    }

    // ---------- satu langkah (dipanggil tiap 200 ms) ----------

    private fun step() {
        val now = SystemClock.uptimeMillis()
        if (stage == 1) {
            stepRecents(now)
            return
        }
        val p = cur ?: return

        if (phase == 3) {
            if (mode == Mode.CACHE && !confirmedCache && tryConfirmCache()) {
                confirmedCache = true
                phaseAt = now
            }
            if (now - phaseAt >= 500L) {
                if (mode == Mode.STOP && !Guard.isStopped(packageManager, p)) {
                    // Force stop sudah ditekan tapi sistem belum mencatat aplikasi berhenti
                    if (retried.add(p)) {
                        rep.append("ULANG  ").append(p).append(" : belum berstatus berhenti\n")
                        queue.addFirst(p)
                        advance()
                    } else {
                        rep.append("AKTIF  ").append(p).append(" : tetap hidup setelah force stop\n")
                        aliveNow.add(curLabel)
                        skipped++
                        advance()
                    }
                } else {
                    completeNow(if (mode == Mode.STOP) "berhenti (terverifikasi)" else "hapus cache ditekan")
                }
            }
            return
        }

        val timeout = if (phase == 1) PAGE_TIMEOUT else STEP_TIMEOUT
        val since = if (phase == 1) pkgAt else phaseAt
        if (now - since > timeout) {
            skip()
            return
        }

        val rts = roots()
        if (rts.isEmpty()) {
            note = "Halaman Pengaturan belum terbuka (izin pop-up MIUI?)."
            if (phase == 1 && opened < 2 && now - phaseAt > 1500L) open(p)
            return
        }

        if (phase == 1 && !pageReady) {
            // Pastikan ini halaman aplikasi yang benar (bukan sisa halaman sebelumnya)
            pageReady = hasText(rts, curLabel) || now - pkgAt > 1500L
            if (!pageReady) return
        }

        if (mode == Mode.STOP) {
            if (phase == 1) findStop(rts, now) else confirm(rts, now)
        } else {
            findCache(rts, now)
        }
    }

    private fun findStop(rts: List<AccessibilityNodeInfo>, now: Long) {
        for (label in STOP_LABELS) {
            val hit = each(rts, label) { n ->
                val t = clickable(n)
                if (t == null) {
                    false
                } else if (!t.isEnabled) {
                    // tombol nonaktif = tidak berjalan, atau dilindungi sistem
                    disabledStop()
                    true
                } else if (t.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    phase = 2
                    phaseAt = now
                    true
                } else {
                    false
                }
            }
            if (hit) return
        }
        note = "Tombol Force stop tidak ditemukan."
    }

    /**
     * Tombol Force stop nonaktif. Biasanya aplikasi memang tidak berjalan (MIUI mengabukannya),
     * tapi admin perangkat / layanan foreground bisa tetap berjalan. Untuk itu matikan proses
     * latar belakangnya dan laporkan sebagai "terlindungi".
     */
    private fun disabledStop() {
        val p = cur ?: ""
        val reason = blockers[p]
        if (reason != null && !Guard.isStopped(packageManager, p)) {
            try {
                (getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).killBackgroundProcesses(p)
            } catch (e: Exception) {
            }
            rep.append("TERKUNCI ").append(p).append(" : tombol nonaktif, ").append(reason).append('\n')
            lockedNow.add("$curLabel ($reason)")
            skipped++
            failStreak = 0
            advance()
        } else {
            completeNow("tidak berjalan / sudah berhenti (tombol nonaktif)")
        }
    }

    private fun confirm(rts: List<AccessibilityNodeInfo>, now: Long) {
        for (label in OK_LABELS) {
            val hit = each(rts, label) { n ->
                if (!nodeLabel(n).equals(label, ignoreCase = true)) {
                    false
                } else {
                    val t = clickable(n)
                    if (t != null && t.isEnabled && t.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                        phase = 3
                        phaseAt = now
                        true
                    } else {
                        false
                    }
                }
            }
            if (hit) return
        }
        // Tidak ada dialog tapi tombol Force stop sudah nonaktif = sudah berhenti
        for (label in STOP_LABELS) {
            val hit = each(rts, label) { n ->
                val t = clickable(n)
                if (t != null && !t.isEnabled) {
                    phase = 3
                    phaseAt = now
                    true
                } else {
                    false
                }
            }
            if (hit) return
        }
        note = "Tombol konfirmasi OK tidak ditemukan."
    }

    private fun tapCache(n: AccessibilityNodeInfo, now: Long): Boolean {
        val t = clickable(n) ?: return false
        if (!t.isEnabled) {
            // tombol nonaktif = cache sudah kosong
            completeNow("cache kosong")
            return true
        }
        if (t.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            phase = 3
            phaseAt = now
            return true
        }
        return false
    }

    private fun tapNav(n: AccessibilityNodeInfo, now: Long): Boolean {
        val t = clickable(n) ?: return false
        if (!t.isEnabled) return false
        if (t.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            navCount++
            phase = 2
            phaseAt = now
            return true
        }
        return false
    }

    private fun findCache(rts: List<AccessibilityNodeInfo>, now: Long) {
        // 1) tombol "Hapus cache" (juga di menu popup setelah menekan Hapus data)
        for (label in CACHE_LABELS) {
            val hit = each(rts, label) { n ->
                val txt = nodeLabel(n).lowercase()
                if (!txt.startsWith(label) || txt.contains("data")) false else tapCache(n, now)
            }
            if (hit) return
        }

        if (navCount >= 2) {
            note = "Tombol Hapus cache tidak ditemukan."
            return
        }

        if (navCount == 1) {
            // Sudah di halaman Penyimpanan: tekan "Hapus data" hanya untuk membuka menu popup.
            // Jangan ditekan lagi jika langkah sebelumnya sudah menekannya (popup mungkin masih muncul).
            if (lastNav in DATA_LABELS) {
                note = "Menu Hapus data terbuka tapi tombol Hapus cache tidak ditemukan."
                return
            }
            for (label in DATA_LABELS) {
                val hit = each(rts, label) { n ->
                    if (!nodeLabel(n).equals(label, ignoreCase = true)) {
                        false
                    } else {
                        lastNav = label
                        tapNav(n, now)
                    }
                }
                if (hit) return
            }
            note = "Tombol Hapus data tidak ditemukan di halaman Penyimpanan."
            return
        }

        // navCount == 0
        // 2) baris yang memuat kata cache (mis. "Penyimpanan & cache"): hanya berpindah halaman
        for (word in listOf("cache", "tembolok")) {
            val hit = each(rts, word) { n ->
                val txt = nodeLabel(n).lowercase()
                if (txt.length > 40 || txt.contains("data")) {
                    false
                } else {
                    lastNav = word
                    tapNav(n, now)
                }
            }
            if (hit) return
        }
        // 3) menu Penyimpanan / Hapus data (hanya membuka halaman atau menu, tidak menghapus apa pun)
        for (label in NAV_LABELS) {
            val hit = each(rts, label) { n ->
                if (!nodeLabel(n).equals(label, ignoreCase = true)) {
                    false
                } else {
                    lastNav = label
                    tapNav(n, now)
                }
            }
            if (hit) return
        }
        note = "Menu Penyimpanan / Hapus data tidak ditemukan."
    }

    /**
     * Setelah "Hapus cache" ditekan, sebagian ROM menampilkan dialog konfirmasi.
     * Hanya ditekan bila dialog itu memuat kata "cache" (tidak pernah untuk dialog hapus data).
     */
    private fun tryConfirmCache(): Boolean {
        for (r in roots()) {
            val one = listOf(r)
            if (!hasText(one, "cache")) continue
            for (label in OK_LABELS) {
                val hit = each(one, label) { n ->
                    if (!nodeLabel(n).equals(label, ignoreCase = true)) {
                        false
                    } else {
                        val t = clickable(n)
                        t != null && t.isEnabled && t.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    }
                }
                if (hit) return true
            }
        }
        return false
    }

    // ---------- tahap Recent: buang kartu aplikasi yang dihentikan ----------

    private fun beginRecents() {
        stage = 1
        cur = null
        removeOverlay() // supaya gestur tidak tertahan layar progres
        recAt = SystemClock.uptimeMillis()
        recGestureAt = 0L
        recEmpty = 0
        recClearTried = false
        recTries.clear()
        rep.append("\nRECENT: mulai (").append(recLabels.size).append(" nama target)\n")
        Toast.makeText(this, "Membersihkan layar Recent...", Toast.LENGTH_SHORT).show()
        performGlobalAction(GLOBAL_ACTION_RECENTS)
    }

    private fun endRecents() {
        stage = 0
        rep.append("RECENT: dibuang ").append(recDismissed).append(" kartu\n")
        finalFinish()
    }

    private fun recentsRoots(): List<AccessibilityNodeInfo> {
        val out = ArrayList<AccessibilityNodeInfo>()
        try {
            for (w in windows) {
                if (w.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD ||
                    w.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY
                ) continue
                val r = w.root ?: continue
                if (r.packageName?.toString() == packageName) continue
                out.add(r)
            }
        } catch (e: Exception) {
        }
        if (out.isEmpty()) {
            val r = rootInActiveWindow
            if (r != null && r.packageName?.toString() != packageName) out.add(r)
        }
        return out
    }

    private fun stepRecents(now: Long) {
        if (now - recAt > 25000L) {
            rep.append("RECENT: batas waktu\n")
            endRecents()
            return
        }
        if (now - recAt < 1500L) return // tunggu layar Recent terbuka
        if (now - recGestureAt < 800L) return // tunggu animasi kartu
        val rts = recentsRoots()
        if (rts.isEmpty()) {
            if (now - recAt > 5000L) {
                rep.append("RECENT: jendela tidak terbaca\n")
                endRecents()
            }
            return
        }
        val hit = findRecentCard(rts)
        if (hit == null) {
            recEmpty++
            if (recEmpty >= 3) {
                if (recDismissed == 0) {
                    dumpRecents(rts)
                    // cadangan: tombol X "hapus semua" MIUI. Hanya bila diizinkan, karena ikut menutup
                    // aplikasi di daftar izin (kecuali yang dikunci MIUI di Recent).
                    if (!recClearTried &&
                        (Prefs.flag(this, "recent_all", false) || Prefs.whitelist(this).isEmpty())
                    ) {
                        recClearTried = true
                        val ok = clickClearAll(rts, Prefs.flag(this, "recent_all", false))
                        rep.append("RECENT: tombol hapus semua ")
                            .append(if (ok) "ditekan" else "tidak ditemukan").append('\n')
                        if (ok) {
                            recDismissed++
                            recEmpty = 0
                            recGestureAt = now
                            return
                        }
                    }
                }
                endRecents()
            }
            return
        }
        recEmpty = 0
        if (dismissCard(hit.first, hit.second)) recDismissed++
        recGestureAt = now
    }

    /** Cari kartu aplikasi target berdasarkan nama persis di layar Recent. */
    private fun findRecentCard(rts: List<AccessibilityNodeInfo>): Pair<AccessibilityNodeInfo, String>? {
        for (label in recLabels) {
            if ((recTries[label] ?: 0) >= 3) continue
            for (r in rts) {
                val nodes = r.findAccessibilityNodeInfosByText(label) ?: continue
                for (n in nodes) {
                    if (nodeLabel(n).equals(label, ignoreCase = true)) return Pair(n, label)
                }
            }
        }
        return null
    }

    /** Perkiraan kotak kartu; bila struktur tidak jelas, pakai posisi di bawah judul kartu. */
    private fun cardBounds(n: AccessibilityNodeInfo): Rect {
        val dm = resources.displayMetrics
        val r = Rect()
        var x: AccessibilityNodeInfo? = n.parent
        var depth = 0
        while (x != null && depth < 5) {
            x.getBoundsInScreen(r)
            if (r.height() >= 300 && r.width() >= 200 &&
                r.width() <= dm.widthPixels * 0.8f && r.height() <= dm.heightPixels * 0.85f
            ) return Rect(r)
            x = x.parent
            depth++
        }
        n.getBoundsInScreen(r)
        return Rect(r.left, r.bottom, r.left + 320, r.bottom + 520)
    }

    /** Geser kartu: 0 = kanan, 1 = kiri, 2 = atas. */
    private fun swipeCard(b: Rect, dir: Int): Boolean {
        val dm = resources.displayMetrics
        val w = dm.widthPixels
        val h = dm.heightPixels
        val path = Path()
        when (dir) {
            0 -> {
                path.moveTo((b.left + b.width() / 4).toFloat(), b.centerY().toFloat())
                path.lineTo((w - 4).toFloat(), b.centerY().toFloat())
            }
            1 -> {
                path.moveTo((b.right - b.width() / 4).toFloat(), b.centerY().toFloat())
                path.lineTo(4f, b.centerY().toFloat())
            }
            else -> {
                path.moveTo(b.centerX().toFloat(), b.centerY().toFloat())
                path.lineTo(
                    b.centerX().toFloat(),
                    maxOf(10, b.centerY() - (h * 0.55f).toInt()).toFloat()
                )
            }
        }
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 140L))
            .build()
        return dispatchGesture(g, null, null)
    }

    private fun dismissCard(n: AccessibilityNodeInfo, label: String): Boolean {
        val attempt = (recTries[label] ?: 0) + 1
        recTries[label] = attempt
        if (attempt == 1) {
            // 1) aksi DISMISS bawaan bila launcher menyediakannya
            var x: AccessibilityNodeInfo? = n
            var depth = 0
            while (x != null && depth < 4) {
                val can = x.actionList.any { it.id == AccessibilityNodeInfo.ACTION_DISMISS }
                if (can && x.performAction(AccessibilityNodeInfo.ACTION_DISMISS)) {
                    rep.append("RECENT: ").append(label).append(" -> aksi dismiss\n")
                    return true
                }
                x = x.parent
                depth++
            }
        }
        // 2) geser kartu ke samping: percobaan 1 ke kanan, 2 ke kiri, 3 ke atas
        val dir = (attempt - 1) % 3
        val b = cardBounds(n)
        val ok = swipeCard(b, dir)
        rep.append("RECENT: ").append(label).append(" -> geser ")
            .append(arrayOf("kanan", "kiri", "atas")[dir])
            .append(" dari (").append(b.centerX()).append(",").append(b.centerY()).append(") ")
            .append(if (ok) "terkirim" else "gagal").append('\n')
        return ok
    }

    private fun findClear(n: AccessibilityNodeInfo?, depth: Int, count: IntArray): AccessibilityNodeInfo? {
        if (n == null || count[0] >= 400 || depth > 14) return null
        count[0]++
        val id = n.viewIdResourceName?.lowercase() ?: ""
        val lb = nodeLabel(n).lowercase()
        if (id.contains("clear") || id.contains("clean") || lb in CLEAR_LABELS) return n
        for (i in 0 until n.childCount) {
            val f = findClear(n.getChild(i), depth + 1, count)
            if (f != null) return f
        }
        return null
    }

    private fun clickClearAll(rts: List<AccessibilityNodeInfo>, blind: Boolean): Boolean {
        for (r in rts) {
            val found = findClear(r, 0, IntArray(1)) ?: continue
            val t = clickable(found) ?: found
            if (t.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
        }
        if (!blind) return false
        // Terakhir: ketuk posisi tombol X di layar Recent MIUI (tengah, di atas bilah navigasi)
        val dm = resources.displayMetrics
        val p = Path()
        p.moveTo(dm.widthPixels * 0.5f, dm.heightPixels * 0.858f)
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(p, 0L, 60L))
            .build()
        return dispatchGesture(g, null, null)
    }

    private fun dumpRecents(rts: List<AccessibilityNodeInfo>) {
        if (rep.length > 24000) return
        rep.append("\n=== RECENT: tidak ada kartu target yang dibuang. Isi layar:\n")
        for (r in rts) {
            rep.append("[jendela ").append(r.packageName).append("]\n")
            dumpTree(r, 0, rep, IntArray(1))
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
            val hintTv = Ui.text(this, "Jangan sentuh layar sampai selesai.", 13f, Ui.MUTED)
            hintTv.gravity = Gravity.CENTER
            root.addView(t)
            root.addView(hintTv)

            if (mode == Mode.CACHE) {
                val label = Ui.text(this, "Terbebas", 12f, Ui.MUTED)
                label.gravity = Gravity.CENTER
                val fr = Ui.text(this, "0 B", 38f, Ui.GOOD, true)
                fr.gravity = Gravity.CENTER
                root.addView(Ui.space(this, 20))
                root.addView(label)
                root.addView(fr)
                overlayFreed = fr
            }

            val s = Ui.text(this, "", 14f, Ui.TEXT)
            s.gravity = Gravity.CENTER
            val b = Ui.bar(this)
            val cancel = Ui.ghostButton(this, "Batal") { cancelByUser() }
            root.addView(Ui.space(this, 20))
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
            overlayFreed = null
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
        overlayFreed = null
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
