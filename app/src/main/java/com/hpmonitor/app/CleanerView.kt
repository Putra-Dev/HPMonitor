package com.hpmonitor.app

import android.Manifest
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast

class CleanerView(private val act: Activity) : ScrollView(act), Page {

    private val ui = Handler(Looper.getMainLooper())
    private var busy = false
    private var shownTotal = 0L
    private var token = 0
    private val rowViews = ArrayList<Pair<String, View>>()

    private val tvBig = Ui.text(act, "-", 30f, Ui.TEXT, true)
    private val tvSub = Ui.text(act, "Memindai...", 13f, Ui.MUTED)
    private val tvStatus = Ui.text(act, "", 13f, Ui.ACCENT)
    private val bar = Ui.bar(act)
    private val btn: Button = Ui.primaryButton(act, "Bersihkan sekarang") { cleanAll() }
    private val setupCard = Ui.card(act)
    private val listBox = LinearLayout(act)
    private val tvDeep = Ui.text(act, "", 13f, Ui.ACCENT)
    private val btnDeep: Button = Ui.ghostButton(act, "Deep clean") { deepScan() }

    init {
        val root = LinearLayout(act)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(Ui.dp(act, 6), Ui.dp(act, 4), Ui.dp(act, 6), Ui.dp(act, 24))

        val hero = Ui.card(act)
        hero.addView(Ui.text(act, "Cache yang bisa dibersihkan", 12f, Ui.MUTED, true))
        hero.addView(tvBig)
        hero.addView(tvSub)
        hero.addView(Ui.space(act, 14))
        hero.addView(
            btn,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        hero.addView(Ui.space(act, 10))
        hero.addView(tvStatus)
        bar.visibility = View.GONE
        hero.addView(bar)
        hero.addView(Ui.space(act, 8))
        hero.addView(Ui.ghostButton(act, "Salin diagnosa") { Guard.copyReport(act) })
        root.addView(hero)

        val deep = Ui.card(act)
        deep.addView(Ui.text(act, "Deep clean", 16f, Ui.TEXT, true))
        deep.addView(
            Ui.text(
                act,
                "Cari sampah sampai ke akarnya di seluruh penyimpanan: file sementara dan log, cache dan thumbnail sisa, " +
                    "tempat sampah, folder kosong, sisa data aplikasi yang sudah dihapus, dan installer APK. " +
                    "Hasil ditampilkan dulu; kamu yang memilih apa yang dihapus.",
                12f, Ui.MUTED
            )
        )
        deep.addView(Ui.space(act, 10))
        deep.addView(btnDeep)
        deep.addView(Ui.space(act, 6))
        deep.addView(tvDeep)
        root.addView(deep)

        root.addView(setupCard)
        root.addView(Ui.section(act, "Aplikasi dengan cache terbesar"))
        listBox.orientation = LinearLayout.VERTICAL
        root.addView(listBox)
        addView(root)
    }

    override fun onShow() {
        buildSetup()
        if (!busy) scan()
    }

    // ---------- persiapan sekali saja ----------

    private fun requestStorage() {
        act.requestPermissions(
            arrayOf(
                Manifest.permission.READ_EXTERNAL_STORAGE,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ), 10
        )
    }

    private fun setupRow(label: String, ok: Boolean, actionLabel: String, action: () -> Unit): View {
        val r = LinearLayout(act)
        r.orientation = LinearLayout.HORIZONTAL
        r.gravity = Gravity.CENTER_VERTICAL
        r.setPadding(0, Ui.dp(act, 4), 0, Ui.dp(act, 4))
        val dot = Ui.text(act, if (ok) "✓" else "○", 16f, if (ok) Ui.GOOD else Ui.WARN, true)
        dot.setPadding(0, 0, Ui.dp(act, 10), 0)
        r.addView(dot)
        r.addView(
            Ui.text(act, label, 14f),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        if (!ok) r.addView(Ui.ghostButton(act, actionLabel, action))
        return r
    }

    private fun buildSetup() {
        setupCard.removeAllViews()
        val sOk = CacheTools.hasStorage(act)
        val uOk = CacheTools.hasUsage(act)
        val aOk = AutoService.isEnabled(act)
        if (sOk && uOk && aOk) {
            setupCard.visibility = View.GONE
            return
        }
        setupCard.visibility = View.VISIBLE
        setupCard.addView(Ui.text(act, "Persiapan (sekali saja)", 15f, Ui.TEXT, true))
        setupCard.addView(
            Ui.text(act, "Agar satu tap bisa membersihkan semuanya, aktifkan:", 12f, Ui.MUTED)
        )
        setupCard.addView(Ui.space(act, 6))
        setupCard.addView(setupRow("Akses penyimpanan", sOk, "Izinkan") { requestStorage() })
        setupCard.addView(
            setupRow("Usage Access (baca ukuran cache)", uOk, "Buka") {
                act.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
            }
        )
        setupCard.addView(
            setupRow("Aksesibilitas HP Monitor (hapus cache app lain)", aOk, "Buka") {
                act.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        )
        if (Build.MANUFACTURER.equals("xiaomi", ignoreCase = true)) {
            setupCard.addView(
                setupRow("Izin pop-up latar belakang MIUI (wajib)", false, "Buka") {
                    Guard.openPermissionPage(act)
                }
            )
        }
    }

    // ---------- animasi ----------

    private fun animateBar(to: Int) {
        ObjectAnimator.ofInt(bar, "progress", bar.progress, to).setDuration(300).start()
    }

    private fun showTotal(t: Long) {
        if (t < CacheTools.MIN_BYTES) {
            tvBig.text = "Bersih ✓"
            tvBig.setTextColor(Ui.GOOD)
        } else {
            tvBig.text = Fmt.bytes(t)
            tvBig.setTextColor(Ui.TEXT)
        }
    }

    /** Angka menghitung turun lalu "berdenyut" sekali. */
    private fun animateTotal(from: Long, to: Long) {
        val a = ValueAnimator.ofFloat(from.toFloat(), to.toFloat())
        a.duration = 900
        a.interpolator = DecelerateInterpolator()
        a.addUpdateListener { anim ->
            tvBig.text = Fmt.bytes((anim.animatedValue as Float).toLong())
        }
        a.start()
        ui.postDelayed({
            showTotal(to)
            tvBig.animate().scaleX(1.12f).scaleY(1.12f).setDuration(140).withEndAction {
                tvBig.animate().scaleX(1f).scaleY(1f).setDuration(160).start()
            }.start()
        }, 940)
    }

    /** Baris bergeser keluar sambil memudar, lalu menciut dan dilepas. */
    private fun removeRow(v: View, delay: Long) {
        v.animate()
            .alpha(0f)
            .translationX(v.width * 0.4f)
            .setStartDelay(delay)
            .setDuration(260)
            .withEndAction {
                val a = ValueAnimator.ofInt(v.height, 0)
                a.duration = 200
                a.addUpdateListener { anim ->
                    val lp = v.layoutParams
                    lp.height = anim.animatedValue as Int
                    v.layoutParams = lp
                }
                a.start()
                ui.postDelayed({ listBox.removeView(v) }, 220)
            }
            .start()
    }

    // ---------- pemindaian ----------

    private fun scan(animate: Boolean = false) {
        Thread {
            val ext = if (CacheTools.hasStorage(act)) {
                (CacheTools.externalDirs() + CacheTools.thumbDirs()).sumOf { CacheTools.size(it) }
            } else {
                0L
            }
            val extOk = CacheTools.externalReadable()
            val usage = CacheTools.hasUsage(act)
            val rows = if (usage) CacheTools.appCaches(act) else emptyList<CacheTools.Row>()
            ui.post { render(ext, rows, usage, extOk, animate) }
        }.start()
    }

    private fun render(
        ext: Long,
        all: List<CacheTools.Row>,
        usage: Boolean,
        extOk: Boolean,
        animate: Boolean
    ) {
        val vis = CacheTools.visible(act, all)
        val internal = vis.sumOf { it.cache }
        val total = ext + internal
        tvSub.text = "Eksternal ${Fmt.bytes(ext)}" +
            (if (extOk) "" else " (folder tidak terbaca)") +
            "  •  Internal " +
            (if (usage) Fmt.bytes(internal) else "butuh Usage Access")

        val top = vis.take(15)
        if (animate && shownTotal > total) {
            animateTotal(shownTotal, total)
            val keep = top.map { it.pkg }.toSet()
            var n = 0
            for ((pkg, v) in rowViews) {
                if (pkg !in keep) {
                    removeRow(v, n * 90L)
                    n++
                }
            }
            val tok = ++token
            ui.postDelayed({ if (tok == token) rebuildRows(top) }, n * 90L + 700L)
        } else {
            token++
            showTotal(total)
            rebuildRows(top)
        }
        shownTotal = total
    }

    private fun rebuildRows(top: List<CacheTools.Row>) {
        listBox.removeAllViews()
        rowViews.clear()
        if (top.isEmpty()) {
            val t = Ui.text(act, "Tidak ada aplikasi dengan cache besar.", 13f, Ui.MUTED)
            t.setPadding(Ui.dp(act, 12), Ui.dp(act, 8), Ui.dp(act, 12), Ui.dp(act, 8))
            listBox.addView(t)
        }
        val icons = ArrayList<Pair<String, ImageView>>()
        for (r in top) {
            val size = Ui.text(act, Fmt.bytes(r.cache), 13f, Ui.ACCENT, true)
            val row = AppRow(act, size)
            row.title.text = r.label
            row.sub.text = r.pkg
            row.setOnClickListener { Guard.openDetails(act, r.pkg) }
            listBox.addView(row)
            rowViews.add(Pair(r.pkg, row))
            icons.add(Pair(r.pkg, row.icon))
        }
        Ui.loadIcons(act, icons)
    }

    // ---------- satu tap ----------

    private fun cleanAll() {
        if (busy) return
        if (!CacheTools.hasStorage(act)) {
            requestStorage()
            Toast.makeText(act, "Izinkan akses penyimpanan, lalu tap lagi", Toast.LENGTH_LONG).show()
            return
        }
        busy = true
        btn.isEnabled = false
        btn.text = "Membersihkan..."
        tvStatus.text = "Menghapus cache eksternal..."
        bar.progress = 0
        bar.visibility = View.VISIBLE
        animateBar(25)
        Thread {
            val freed = CacheTools.deleteContents(
                CacheTools.externalDirs() + CacheTools.thumbDirs() + CacheTools.ownDirs(act)
            )
            CacheTools.systemTrim(act)
            val usage = CacheTools.hasUsage(act)
            val rows = if (usage) CacheTools.appCaches(act) else emptyList<CacheTools.Row>()
            val before = rows.sumOf { it.cache }
            val targets = rows
                .filter { it.cache >= CacheTools.MIN_BYTES && Guard.cacheSafe(act, it.pkg) }
                .take(30)
            ui.post { phase2(freed, before, targets, usage) }
        }.start()
    }

    private fun saveBaselines(targets: List<CacheTools.Row>, after: List<CacheTools.Row>) {
        val base = HashMap<String, Long>(Prefs.cleared(act))
        val now = after.associate { it.pkg to it.cache }
        for (t in targets) {
            val a = now[t.pkg] ?: continue
            if (a < t.cache / 2) base[t.pkg] = a else base.remove(t.pkg)
        }
        Prefs.setCleared(act, base)
    }

    private fun phase2(
        freedExt: Long,
        before: Long,
        targets: List<CacheTools.Row>,
        usage: Boolean
    ) {
        val extMsg = "Terbebas ±${Fmt.bytes(freedExt)} dari cache eksternal."
        if (targets.isEmpty()) {
            finishRun(
                if (usage) "$extMsg Tidak ada cache aplikasi yang besar."
                else "$extMsg Beri Usage Access agar cache aplikasi ikut dibersihkan."
            )
            return
        }
        val svc = AutoService.instance
        if (!AutoService.isEnabled(act) || svc == null) {
            finishRun("$extMsg Cache internal ${Fmt.bytes(before)} butuh layanan Aksesibilitas (lihat Persiapan).")
            return
        }
        tvStatus.text = "Membersihkan cache aplikasi..."
        AutoService.onProgress = { d, t, name ->
            tvStatus.text = "Membersihkan cache ($d/$t) $name"
            animateBar(25 + (if (t > 0) d * 75 / t else 0))
        }
        AutoService.onFinish = { d, _ ->
            if (d == 0) {
                ui.post {
                    finishRun(
                        "$extMsg Cache aplikasi tidak ada yang terhapus (dibatalkan atau gagal). " +
                            "Jika gagal, ketuk Salin diagnosa lalu kirim ke saya."
                    )
                }
            } else {
                Thread {
                    // beri waktu sistem memperbarui ukuran cache
                    Thread.sleep(1200)
                    val after = CacheTools.appCaches(act)
                    saveBaselines(targets, after)
                    val afterTotal = after.sumOf { it.cache }
                    val freedInt = if (before > afterTotal) before - afterTotal else 0L
                    ui.post { finishRun("Selesai. Terbebas ±${Fmt.bytes(freedExt + freedInt)}.") }
                }.start()
            }
        }
        svc.run(
            AutoService.Mode.CACHE,
            targets.map { it.pkg },
            targets.associate { it.pkg to it.cache }
        )
    }

    private fun finishRun(msg: String) {
        busy = false
        btn.isEnabled = true
        btn.text = "Bersihkan sekarang"
        animateBar(100)
        ui.postDelayed({ bar.visibility = View.GONE }, 500)
        tvStatus.text = msg
        AutoService.onProgress = null
        AutoService.onFinish = null
        buildSetup()
        scan(true)
    }

    // ---------- deep clean ----------

    private fun deepScan() {
        if (busy) return
        if (!CacheTools.hasStorage(act)) {
            requestStorage()
            Toast.makeText(act, "Izinkan akses penyimpanan, lalu tap lagi", Toast.LENGTH_LONG).show()
            return
        }
        busy = true
        btnDeep.isEnabled = false
        tvDeep.text = "Memindai penyimpanan..."
        Thread {
            val cats = try {
                DeepClean.scan(act) { p -> ui.post { tvDeep.text = "Memindai: " + p.takeLast(40) } }
            } catch (e: Exception) {
                emptyList<DeepClean.Cat>()
            }
            ui.post { showDeepDialog(cats) }
        }.start()
    }

    private fun showDeepDialog(cats: List<DeepClean.Cat>) {
        busy = false
        btnDeep.isEnabled = true
        if (cats.isEmpty()) {
            tvDeep.text = "Tidak ada sampah yang ditemukan."
            return
        }
        tvDeep.text = "Ditemukan ${Fmt.bytes(cats.sumOf { it.bytes })} yang bisa dihapus."
        val labels = cats.map { it.title + "  —  " + Fmt.bytes(it.bytes) + " (" + it.files.size + ")" }.toTypedArray()
        val checked = BooleanArray(cats.size) { cats[it].on }
        AlertDialog.Builder(act)
            .setTitle("Deep clean")
            .setMultiChoiceItems(labels, checked) { _, which, isChecked -> checked[which] = isChecked }
            .setPositiveButton("Hapus yang dicentang") { _, _ ->
                deepDelete(cats.filterIndexed { i, _ -> checked[i] })
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun deepDelete(sel: List<DeepClean.Cat>) {
        if (sel.isEmpty()) {
            tvDeep.text = "Tidak ada yang dipilih."
            return
        }
        busy = true
        btnDeep.isEnabled = false
        tvDeep.text = "Menghapus..."
        Thread {
            val freed = DeepClean.delete(act, sel)
            ui.post {
                busy = false
                btnDeep.isEnabled = true
                animateDeep(freed)
                scan(true)
            }
        }.start()
    }

    private fun animateDeep(freed: Long) {
        val a = ValueAnimator.ofFloat(0f, freed.toFloat())
        a.duration = 900
        a.interpolator = DecelerateInterpolator()
        a.addUpdateListener { anim ->
            tvDeep.text = "Terbebas ±" + Fmt.bytes((anim.animatedValue as Float).toLong())
        }
        a.start()
    }
}
