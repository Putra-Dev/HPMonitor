package com.hpmonitor.app

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.InputFilter
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.Toast

class BackgroundView(private val act: Activity) : ScrollView(act), Page {

    private class Item(val app: AppItem, val row: AppRow, val cb: CheckBox)

    private val ui = Handler(Looper.getMainLooper())
    private val apps = Guard.candidates(act)
    private val checked = HashSet<String>(Prefs.whitelist(act))
    private val items = ArrayList<Item>()
    private val tvCount = Ui.text(act, "", 12f, Ui.MUTED)
    private val tvStatus = Ui.text(act, "", 12f, Ui.ACCENT)
    private val listBox = LinearLayout(act)

    init {
        val root = LinearLayout(act)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(Ui.dp(act, 6), Ui.dp(act, 4), Ui.dp(act, 6), Ui.dp(act, 24))

        // --- Penjaga otomatis ---
        val guard = Ui.card(act)
        guard.addView(Ui.text(act, "Penjaga otomatis", 16f, Ui.TEXT, true))
        guard.addView(
            Ui.text(
                act,
                "Menghentikan aplikasi yang tidak ada di daftar izin saat layar mati, lalu mengulang sesuai jeda di bawah.",
                12f, Ui.MUTED
            )
        )
        guard.addView(Ui.space(act, 8))
        val swGuard = Switch(act)
        swGuard.text = "Aktifkan penjaga"
        swGuard.setTextColor(Ui.TEXT)
        swGuard.isChecked = Prefs.guardOn(act)
        swGuard.setOnCheckedChangeListener { _, on ->
            Prefs.setGuardOn(act, on)
            GuardService.sync(act)
        }
        guard.addView(swGuard)
        guard.addView(Ui.space(act, 8))
        val swOn = Switch(act)
        swOn.text = "Juga saat layar menyala"
        swOn.setTextColor(Ui.TEXT)
        swOn.isChecked = Prefs.sweepWhileOn(act)
        swOn.setOnCheckedChangeListener { _, on -> Prefs.setSweepWhileOn(act, on) }
        guard.addView(swOn)
        guard.addView(Ui.space(act, 12))

        val rowInt = LinearLayout(act)
        rowInt.orientation = LinearLayout.HORIZONTAL
        rowInt.gravity = Gravity.CENTER_VERTICAL
        rowInt.addView(Ui.text(act, "Ulangi tiap", 14f))
        val etMin = EditText(act)
        etMin.setText(Prefs.intervalMin(act).toString())
        etMin.inputType = InputType.TYPE_CLASS_NUMBER
        etMin.filters = arrayOf<InputFilter>(InputFilter.LengthFilter(4))
        etMin.setTextColor(Ui.TEXT)
        etMin.textSize = 15f
        etMin.gravity = Gravity.CENTER
        etMin.isSingleLine = true
        etMin.background = Ui.rounded(act, Ui.BG, 10)
        etMin.setPadding(Ui.dp(act, 8), Ui.dp(act, 8), Ui.dp(act, 8), Ui.dp(act, 8))
        val minLp = LinearLayout.LayoutParams(Ui.dp(act, 72), ViewGroup.LayoutParams.WRAP_CONTENT)
        minLp.setMargins(Ui.dp(act, 10), 0, Ui.dp(act, 10), 0)
        rowInt.addView(etMin, minLp)
        rowInt.addView(Ui.text(act, "menit", 14f))
        val applyLp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        applyLp.leftMargin = Ui.dp(act, 12)
        rowInt.addView(Ui.ghostButton(act, "Terapkan") { applyInterval(etMin) }, applyLp)
        guard.addView(rowInt)
        guard.addView(Ui.space(act, 6))
        guard.addView(
            Ui.text(
                act,
                "Isi 1 sampai 1440 menit. Saat HP idle (Doze), Android bisa menunda jadwal; saat layar menyala jadwal lebih tepat.",
                11f, Ui.MUTED
            )
        )
        root.addView(guard)

        // --- Hentikan sekarang ---
        val now = Ui.card(act)
        now.addView(Ui.text(act, "Hentikan sekarang", 16f, Ui.TEXT, true))
        now.addView(
            Ui.text(
                act,
                "Force stop semua aplikasi di luar daftar izin, lalu diperiksa apakah benar-benar berhenti. " +
                    "Force stop juga membatalkan alarm/pengingat aplikasi itu, jadi centang aplikasi jam atau alarm.",
                12f, Ui.MUTED
            )
        )
        now.addView(Ui.space(act, 8))
        val swRec = Switch(act)
        swRec.text = "Buang juga dari layar Recent"
        swRec.setTextColor(Ui.TEXT)
        swRec.isChecked = Prefs.clearRecents(act)
        swRec.setOnCheckedChangeListener { _, on -> Prefs.setClearRecents(act, on) }
        now.addView(swRec)
        val swAll = Switch(act)
        swAll.text = "Recent: pakai tombol X bila kartu tak bisa digeser (menutup semua kecuali yang dikunci MIUI)"
        swAll.setTextColor(Ui.TEXT)
        swAll.isChecked = Prefs.flag(act, "recent_all", false)
        swAll.setOnCheckedChangeListener { _, on -> Prefs.setFlag(act, "recent_all", on) }
        now.addView(swAll)
        now.addView(Ui.space(act, 12))
        now.addView(
            Ui.primaryButton(act, "Hentikan sekarang") { stopNow() },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        now.addView(Ui.space(act, 10))
        now.addView(tvStatus)
        now.addView(Ui.space(act, 6))
        now.addView(
            Ui.row(
                act,
                Ui.ghostButton(act, "Periksa status") { tvStatus.text = statusText() },
                Ui.ghostButton(act, "Percepat MIUI") {
                    if (!Guard.openMiuiSecurity(act)) toast("Aplikasi Keamanan MIUI tidak ditemukan.")
                },
                Ui.ghostButton(act, "Salin diagnosa") { Guard.copyReport(act) }
            )
        )
        now.addView(Ui.space(act, 6))
        now.addView(
            Ui.row(
                act,
                Ui.ghostButton(act, "Aksesibilitas") {
                    act.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                },
                Ui.ghostButton(act, "Izin MIUI") { Guard.openPermissionPage(act) },
                Ui.ghostButton(act, "Salin ADB") { copyAdb() }
            )
        )
        now.addView(Ui.space(act, 6))
        now.addView(
            Ui.text(
                act,
                "Tombol Force stop abu-abu = aplikasi tidak berjalan, atau dilindungi (admin perangkat, layanan foreground); yang dilindungi dilaporkan di status. " +
                    "\"Hidup lagi\" berarti sistem/MIUI menjalankannya ulang (matikan Mulai otomatis di Keamanan > Izin, " +
                    "atau kunci permanen lewat ADB).",
                11f, Ui.MUTED
            )
        )
        root.addView(now)

        // --- Daftar izin ---
        root.addView(Ui.section(act, "DIIZINKAN BERJALAN DI LATAR BELAKANG"))
        tvCount.setPadding(Ui.dp(act, 12), 0, Ui.dp(act, 12), Ui.dp(act, 8))
        root.addView(tvCount)

        val et = EditText(act)
        et.hint = "Cari aplikasi"
        et.setHintTextColor(Ui.MUTED)
        et.setTextColor(Ui.TEXT)
        et.textSize = 14f
        et.isSingleLine = true
        et.background = Ui.rounded(act, Ui.CARD, 12)
        et.setPadding(Ui.dp(act, 16), Ui.dp(act, 12), Ui.dp(act, 16), Ui.dp(act, 12))
        val etLp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
        etLp.setMargins(Ui.dp(act, 6), 0, Ui.dp(act, 6), Ui.dp(act, 6))
        et.layoutParams = etLp
        et.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                filter(s?.toString() ?: "")
            }
        })
        root.addView(et)

        listBox.orientation = LinearLayout.VERTICAL
        val icons = ArrayList<Pair<String, ImageView>>()
        for (a in apps) {
            val cb = CheckBox(act)
            cb.isClickable = false
            cb.isFocusable = false
            cb.buttonTintList = ColorStateList.valueOf(Ui.ACCENT)
            cb.isChecked = a.pkg in checked
            val row = AppRow(act, cb)
            row.title.text = a.label
            row.sub.text = a.pkg
            row.setOnClickListener { toggle(a.pkg, cb) }
            listBox.addView(row)
            items.add(Item(a, row, cb))
            icons.add(Pair(a.pkg, row.icon))
        }
        root.addView(listBox)
        Ui.loadIcons(act, icons)
        updateCount()

        addView(root)
    }

    override fun onShow() {
        if (tvStatus.text.isEmpty()) tvStatus.text = statusText()
    }

    private fun toggle(pkg: String, cb: CheckBox) {
        if (pkg in checked) checked.remove(pkg) else checked.add(pkg)
        cb.isChecked = pkg in checked
        Prefs.setWhitelist(act, checked)
        updateCount()
    }

    private fun updateCount() {
        tvCount.text = "${checked.size} dari ${apps.size} aplikasi diizinkan. Yang tidak dicentang akan dihentikan."
    }

    private fun filter(q: String) {
        for (item in items) {
            val show = q.isEmpty() ||
                item.app.label.contains(q, ignoreCase = true) ||
                item.app.pkg.contains(q, ignoreCase = true)
            item.row.visibility = if (show) View.VISIBLE else View.GONE
        }
    }

    private fun toast(s: String) {
        Toast.makeText(act, s, Toast.LENGTH_LONG).show()
    }

    /**
     * Status = apakah sistem mencatat aplikasi masih "berhenti" sejak force stop.
     * Bila tidak, aplikasi itu sudah dijalankan lagi (oleh pengguna, sistem, atau MIUI).
     */
    private fun statusText(): String {
        val pm = act.packageManager
        val t = Guard.targets(act)
        if (t.isEmpty()) return "Tidak ada aplikasi target."
        val names = apps.associate { it.pkg to it.label }
        val awake = t.filter { !Guard.isStopped(pm, it) }
        var s = "Berhenti penuh: ${t.size - awake.size} dari ${t.size} aplikasi."
        if (awake.isNotEmpty()) {
            s += "\nBelum berhenti / hidup lagi: " +
                awake.take(6).joinToString(", ") { names[it] ?: it } +
                (if (awake.size > 6) " +${awake.size - 6} lagi" else "")
        }
        return s
    }

    private fun stopNow() {
        fun go() {
            val n = Guard.sweep(act)
            val svc = AutoService.instance
            if (AutoService.isEnabled(act) && svc != null) {
                val t = Guard.targets(act, true)
                val labels = if (Prefs.clearRecents(act)) Guard.recentsLabels(act) else emptyList<String>()
                if (t.isEmpty() && labels.isEmpty()) {
                    tvStatus.text = statusText()
                    toast("Semua aplikasi target sudah berhenti.")
                } else {
                    tvStatus.text = if (t.isEmpty()) "Membersihkan layar Recent..." else "Menghentikan ${t.size} aplikasi..."
                    AutoService.onFinish = { _, _ ->
                        AutoService.onFinish = null
                        ui.postDelayed({
                            var s = statusText()
                            val alive = AutoService.lastAlive
                            if (alive.isNotEmpty()) {
                                s += "\nTetap aktif setelah force stop: " + alive.take(6).joinToString(", ")
                            }
                            val locked = AutoService.lastLocked
                            if (locked.isNotEmpty()) {
                                s += "\nTombol Force stop nonaktif tapi mungkin masih jalan: " +
                                    locked.take(5).joinToString(", ") +
                                    "\nNonaktifkan admin/layanannya di Setelan, atau kunci lewat ADB."
                            }
                            tvStatus.text = s
                        }, 1500)
                    }
                    svc.run(AutoService.Mode.STOP, t, emptyMap(), labels)
                }
            } else {
                toast("Mode lunak dijalankan untuk $n aplikasi. Aktifkan Aksesibilitas untuk force stop penuh.")
            }
        }

        if (checked.isEmpty()) {
            AlertDialog.Builder(act)
                .setMessage("Daftar izin masih kosong, jadi SEMUA aplikasi (termasuk WhatsApp) akan dihentikan. Lanjutkan?")
                .setPositiveButton("Lanjutkan") { _, _ -> go() }
                .setNegativeButton("Batal", null)
                .show()
        } else {
            go()
        }
    }

    private fun applyInterval(et: EditText) {
        val v = et.text.toString().trim().toIntOrNull()
        if (v == null || v < 1) {
            toast("Masukkan angka menit antara 1 dan 1440.")
            return
        }
        val m = if (v > 1440) 1440 else v
        Prefs.setIntervalMin(act, m)
        et.setText(m.toString())
        if (Prefs.guardOn(act)) GuardService.start(act) // jadwal ulang
        toast("Penjaga akan berjalan tiap $m menit.")
    }

    private fun copyAdb() {
        val cm = act.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("adb", Guard.adbScript(act)))
        toast("Perintah ADB disalin. Tempel di terminal PC (USB debugging aktif).")
    }
}
