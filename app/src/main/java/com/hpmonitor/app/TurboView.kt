package com.hpmonitor.app

import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.Toast
import java.util.Locale

class TurboView(private val act: Activity) : ScrollView(act), Page {

    private val ui = Handler(Looper.getMainLooper())
    private val stats = SystemStats(act)
    private var running = false
    private var hudSwitch: Switch? = null

    private val tvTemp = Ui.text(act, "-", 30f, Ui.TEXT, true)
    private val tvTempSub = Ui.text(act, "", 12f, Ui.MUTED)
    private val tvTurbo = Ui.text(act, "", 12f, Ui.ACCENT)
    private val gamesBox = LinearLayout(act)

    init {
        val root = LinearLayout(act)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(Ui.dp(act, 6), Ui.dp(act, 4), Ui.dp(act, 6), Ui.dp(act, 24))

        // --- Mode Game (Turbo) ---
        val turbo = Ui.card(act)
        turbo.addView(Ui.text(act, "Mode Game (Turbo)", 16f, Ui.TEXT, true))
        turbo.addView(
            Ui.text(
                act,
                "Pilih game lalu ketuk Main: RAM dibersihkan, notifikasi dibungkam, Wi-Fi tanpa hemat daya. " +
                    "Suhu, CPU, dan RAM tampil di notifikasi. Turbo berakhir otomatis saat kamu keluar dari game.",
                12f, Ui.MUTED
            )
        )
        turbo.addView(Ui.space(act, 8))
        turbo.addView(option("Bersihkan RAM sebelum main", "t_clean", true, null))
        turbo.addView(
            option("Jangan ganggu (hanya alarm)", "t_dnd", false) { on ->
                if (on) askDndPermission()
            }
        )
        val swHud = option("Monitor melayang (berisiko di game online)", "t_hud", false) { on ->
            if (on) confirmHud()
        }
        hudSwitch = swHud
        turbo.addView(swHud)
        turbo.addView(option("Wi-Fi performa tinggi", "t_wifi", true, null))
        turbo.addView(Ui.space(act, 8))
        turbo.addView(tvTurbo)
        root.addView(turbo)

        // --- Game saya ---
        val games = Ui.card(act)
        games.addView(Ui.text(act, "Game saya", 16f, Ui.TEXT, true))
        games.addView(Ui.space(act, 8))
        games.addView(
            Ui.row(
                act,
                Ui.ghostButton(act, "Pilih game") { pickGames() },
                Ui.ghostButton(act, "Hentikan Turbo") {
                    TurboService.stop(act)
                    ui.postDelayed({ refreshTurbo() }, 400)
                }
            )
        )
        games.addView(Ui.space(act, 6))
        gamesBox.orientation = LinearLayout.VERTICAL
        games.addView(gamesBox)
        root.addView(games)

        // --- Jaga suhu ---
        val th = Ui.card(act)
        th.addView(Ui.text(act, "Jaga suhu", 16f, Ui.TEXT, true))
        th.addView(tvTemp)
        th.addView(tvTempSub)
        th.addView(Ui.space(act, 8))
        th.addView(
            option("Jaga suhu otomatis", "thermal_on", false) { _ ->
                GuardService.sync(act)
            }
        )
        th.addView(
            option("Turunkan kecerahan saat panas", "dim_hot", false) { on ->
                if (on) askWritePermission()
            }
        )
        th.addView(Ui.space(act, 8))

        val rowLim = LinearLayout(act)
        rowLim.orientation = LinearLayout.HORIZONTAL
        rowLim.gravity = Gravity.CENTER_VERTICAL
        rowLim.addView(Ui.text(act, "Batas suhu", 14f))
        val et = EditText(act)
        et.setText(Thermal.limit(act).toString())
        et.inputType = InputType.TYPE_CLASS_NUMBER
        et.filters = arrayOf<InputFilter>(InputFilter.LengthFilter(2))
        et.setTextColor(Ui.TEXT)
        et.textSize = 15f
        et.gravity = Gravity.CENTER
        et.isSingleLine = true
        et.background = Ui.rounded(act, Ui.BG, 10)
        et.setPadding(Ui.dp(act, 8), Ui.dp(act, 8), Ui.dp(act, 8), Ui.dp(act, 8))
        val etLp = LinearLayout.LayoutParams(Ui.dp(act, 64), ViewGroup.LayoutParams.WRAP_CONTENT)
        etLp.setMargins(Ui.dp(act, 10), 0, Ui.dp(act, 6), 0)
        rowLim.addView(et, etLp)
        rowLim.addView(Ui.text(act, "°C", 14f))
        val applyLp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        applyLp.leftMargin = Ui.dp(act, 12)
        rowLim.addView(Ui.ghostButton(act, "Terapkan") { applyLimit(et) }, applyLp)
        th.addView(rowLim)
        th.addView(Ui.space(act, 6))
        th.addView(
            Ui.text(
                act,
                "Saat suhu melewati batas (35-55°C), aplikasi latar belakang di luar daftar izin ditutup, " +
                    "kecerahan diturunkan (opsional), dan kamu diberi peringatan. Kecerahan dikembalikan setelah dingin. " +
                    "Tanpa root, aplikasi tidak bisa menurunkan kinerja CPU atau menghentikan pengisian daya.",
                11f, Ui.MUTED
            )
        )
        root.addView(th)

        // --- Performa sistem ---
        val sys = Ui.card(act)
        sys.addView(Ui.text(act, "Performa sistem", 16f, Ui.TEXT, true))
        sys.addView(
            Ui.text(
                act,
                "Mode kinerja dan Game Turbo bawaan MIUI mengatur CPU/GPU, yang tidak bisa diubah aplikasi biasa. " +
                    "Buka pengaturan baterai untuk memilih mode kinerja.",
                12f, Ui.MUTED
            )
        )
        sys.addView(Ui.space(act, 8))
        sys.addView(
            Ui.ghostButton(act, "Pengaturan baterai & performa") {
                try {
                    act.startActivity(Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS))
                } catch (e: Exception) {
                    act.startActivity(Intent(Settings.ACTION_SETTINGS))
                }
            }
        )
        root.addView(sys)

        addView(root)
    }

    // ---------- komponen ----------

    private fun option(label: String, key: String, def: Boolean, onChange: ((Boolean) -> Unit)?): Switch {
        val s = Switch(act)
        s.text = label
        s.setTextColor(Ui.TEXT)
        s.isChecked = Prefs.flag(act, key, def)
        s.setPadding(0, Ui.dp(act, 6), 0, Ui.dp(act, 6))
        s.setOnCheckedChangeListener { _, on ->
            Prefs.setFlag(act, key, on)
            if (onChange != null) onChange(on)
        }
        return s
    }

    private fun toast(s: String) {
        Toast.makeText(act, s, Toast.LENGTH_LONG).show()
    }

    private fun askDndPermission() {
        val nm = act.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!nm.isNotificationPolicyAccessGranted) {
            toast("Izinkan HP Monitor di akses Jangan ganggu.")
            act.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
        }
    }

    /** Overlay dan Aksesibilitas bisa dianggap alat curang oleh anti-cheat sebagian game online. */
    private fun confirmHud() {
        AlertDialog.Builder(act)
            .setTitle("Risiko terdeteksi cheat")
            .setMessage(
                "Jendela mengambang (overlay), dan juga layanan Aksesibilitas yang aktif, bisa dianggap alat curang " +
                    "oleh anti-cheat di sebagian game online. Akibatnya bisa berupa peringatan atau akun dibanned. " +
                    "Tidak ada jaminan aman, dan saya tidak tahu kebijakan tiap game.\n\n" +
                    "Suhu, CPU, dan RAM sudah tampil di notifikasi tanpa overlay, jadi itu lebih aman. Tetap aktifkan?"
            )
            .setPositiveButton("Tetap aktifkan") { _, _ -> askOverlayPermission() }
            .setNegativeButton("Batal") { _, _ -> hudSwitch?.isChecked = false }
            .setOnCancelListener { hudSwitch?.isChecked = false }
            .show()
    }

    private fun askOverlayPermission() {
        if (!Settings.canDrawOverlays(act)) {
            toast("Izinkan 'Tampil di atas aplikasi lain' untuk HP Monitor.")
            act.startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + act.packageName))
            )
        }
    }

    private fun askWritePermission() {
        if (!Settings.System.canWrite(act)) {
            toast("Izinkan 'Ubah setelan sistem' untuk HP Monitor.")
            act.startActivity(
                Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + act.packageName))
            )
        }
    }

    private fun applyLimit(et: EditText) {
        val v = et.text.toString().trim().toIntOrNull()
        if (v == null || v < 35 || v > 55) {
            toast("Masukkan suhu antara 35 dan 55 °C.")
            return
        }
        Prefs.setNum(act, "thermal_limit", v)
        toast("Batas suhu diset ke $v °C.")
        refreshTemp()
    }

    // ---------- daftar game ----------

    private fun pickGames() {
        val all = Guard.candidates(act)
        val sel = Prefs.games(act)
        val labels = all.map { it.label }.toTypedArray()
        val checked = BooleanArray(all.size) { all[it].pkg in sel }
        AlertDialog.Builder(act)
            .setTitle("Pilih game")
            .setMultiChoiceItems(labels, checked) { _, which, on -> checked[which] = on }
            .setPositiveButton("Simpan") { _, _ ->
                val ns = HashSet<String>()
                for (i in all.indices) if (checked[i]) ns.add(all[i].pkg)
                Prefs.setGames(act, ns)
                rebuildGames()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun rebuildGames() {
        gamesBox.removeAllViews()
        val sel = Prefs.games(act)
        val apps = Guard.candidates(act).filter { it.pkg in sel }
        if (apps.isEmpty()) {
            gamesBox.addView(Ui.text(act, "Belum ada game. Ketuk Pilih game.", 13f, Ui.MUTED))
            return
        }
        val icons = ArrayList<Pair<String, ImageView>>()
        for (a in apps) {
            val btn = Ui.ghostButton(act, "Main") { play(a.pkg) }
            val row = AppRow(act, btn)
            row.title.text = a.label
            row.sub.text = a.pkg
            gamesBox.addView(row)
            icons.add(Pair(a.pkg, row.icon))
        }
        Ui.loadIcons(act, icons)
    }

    private fun play(pkg: String) {
        val li = act.packageManager.getLaunchIntentForPackage(pkg)
        if (li == null) {
            toast("Game tidak bisa dibuka.")
            return
        }
        if (Prefs.flag(act, "t_hud", false) && !Settings.canDrawOverlays(act)) {
            toast("Monitor melayang dilewati: izin 'Tampil di atas aplikasi lain' belum aktif.")
        }
        TurboService.start(act, pkg)
        act.startActivity(li)
    }

    // ---------- status ----------

    private fun refreshTurbo() {
        val p = TurboService.activePkg
        tvTurbo.text = if (p == null) {
            ""
        } else {
            val label = try {
                act.packageManager.getApplicationLabel(act.packageManager.getApplicationInfo(p, 0)).toString()
            } catch (e: Exception) {
                p
            }
            "Turbo aktif: $label"
        }
    }

    private fun refreshTemp() {
        val s = stats.read()
        val limit = Thermal.limit(act)
        tvTemp.text = String.format(Locale.US, "%.1f°C", s.batTemp)
        tvTemp.setTextColor(
            when {
                s.batTemp >= limit -> Ui.BAD
                s.batTemp >= limit - 3 -> Ui.WARN
                else -> Ui.GOOD
            }
        )
        tvTempSub.text = "Thermal ${s.thermal}  •  Batas $limit°C  •  " +
            (if (Prefs.flag(act, "thermal_on", false)) "penjaga suhu aktif" else "penjaga suhu mati")
    }

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            refreshTemp()
            refreshTurbo()
            ui.postDelayed(this, 2000)
        }
    }

    private fun start() {
        if (running) return
        running = true
        ui.post(tick)
    }

    override fun onShow() {
        rebuildGames()
        refreshTemp()
        refreshTurbo()
        start()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        start()
    }

    override fun onDetachedFromWindow() {
        running = false
        ui.removeCallbacks(tick)
        super.onDetachedFromWindow()
    }
}
