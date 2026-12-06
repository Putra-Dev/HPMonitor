package com.hpmonitor.app

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast

class CleanerView(private val act: Activity) : ScrollView(act), Page {

    private val ui = Handler(Looper.getMainLooper())
    private var busy = false

    private val tvBig = Ui.text(act, "-", 30f, Ui.TEXT, true)
    private val tvSub = Ui.text(act, "Memindai...", 13f, Ui.MUTED)
    private val tvStatus = Ui.text(act, "", 13f, Ui.ACCENT)
    private val bar = Ui.bar(act)
    private val btn: Button = Ui.primaryButton(act, "Bersihkan sekarang") { cleanAll() }
    private val setupCard = Ui.card(act)
    private val listBox = LinearLayout(act)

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

    // ---------- pemindaian ----------

    private fun scan() {
        Thread {
            val ext = if (CacheTools.hasStorage(act)) {
                (CacheTools.externalDirs() + CacheTools.thumbDirs()).sumOf { CacheTools.size(it) }
            } else {
                0L
            }
            val extOk = CacheTools.externalReadable()
            val usage = CacheTools.hasUsage(act)
            val rows = if (usage) CacheTools.appCaches(act) else emptyList<CacheTools.Row>()
            ui.post { render(ext, rows, usage, extOk) }
        }.start()
    }

    private fun render(ext: Long, rows: List<CacheTools.Row>, usage: Boolean, extOk: Boolean) {
        val internal = rows.sumOf { it.cache }
        tvBig.text = Fmt.bytes(ext + internal)
        tvSub.text = "Eksternal ${Fmt.bytes(ext)}" +
            (if (extOk) "" else " (folder tidak terbaca)") +
            "  •  Internal " +
            (if (usage) Fmt.bytes(internal) else "butuh Usage Access")

        listBox.removeAllViews()
        val icons = ArrayList<Pair<String, ImageView>>()
        for (r in rows.filter { it.cache > 0 }.take(15)) {
            val size = Ui.text(act, Fmt.bytes(r.cache), 13f, Ui.ACCENT, true)
            val row = AppRow(act, size)
            row.title.text = r.label
            row.sub.text = r.pkg
            row.setOnClickListener { Guard.openDetails(act, r.pkg) }
            listBox.addView(row)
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
        bar.progress = 0
        bar.visibility = View.VISIBLE
        AutoService.onProgress = { d, t, name ->
            tvStatus.text = "Membersihkan cache ($d/$t) $name"
            bar.progress = if (t > 0) d * 100 / t else 0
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
                    val after = CacheTools.appCaches(act).sumOf { it.cache }
                    val freedInt = if (before > after) before - after else 0L
                    ui.post { finishRun("Selesai. Terbebas ±${Fmt.bytes(freedExt + freedInt)}.") }
                }.start()
            }
        }
        svc.run(AutoService.Mode.CACHE, targets.map { it.pkg })
    }

    private fun finishRun(msg: String) {
        busy = false
        btn.isEnabled = true
        btn.text = "Bersihkan sekarang"
        bar.visibility = View.GONE
        tvStatus.text = msg
        AutoService.onProgress = null
        AutoService.onFinish = null
        buildSetup()
        scan()
    }
}
