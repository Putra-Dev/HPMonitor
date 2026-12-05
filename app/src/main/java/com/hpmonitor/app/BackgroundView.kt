package com.hpmonitor.app

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.provider.Settings
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.Switch
import android.widget.Toast

class BackgroundView(private val act: Activity) : LinearLayout(act) {

    private val apps = Guard.launchable(act).filter { it.pkg != act.packageName }
    private val lv = ListView(act)

    init {
        orientation = VERTICAL

        val info = Ui.text(
            act,
            "Centang = BOLEH jalan di latar belakang (whitelist). Aplikasi yang tidak dicentang akan dihentikan oleh penjaga. Centang WhatsApp/pesan penting dulu agar notifikasi tidak terlambat.",
            12f
        )
        info.setPadding(Ui.dp(act, 12), Ui.dp(act, 8), Ui.dp(act, 12), Ui.dp(act, 4))
        addView(info)

        val swGuard = Switch(act)
        swGuard.text = "Penjaga aktif (sweep saat layar mati)"
        swGuard.setTextColor(Color.WHITE)
        swGuard.isChecked = Prefs.guardOn(act)
        swGuard.setOnCheckedChangeListener { _, on ->
            Prefs.setGuardOn(act, on)
            if (on) GuardService.start(act) else GuardService.stop(act)
        }
        swGuard.setPadding(Ui.dp(act, 12), Ui.dp(act, 4), Ui.dp(act, 12), Ui.dp(act, 4))
        addView(swGuard)

        val swOn = Switch(act)
        swOn.text = "Sweep juga saat layar menyala (tiap 10 menit)"
        swOn.setTextColor(Color.WHITE)
        swOn.isChecked = Prefs.sweepWhileOn(act)
        swOn.setOnCheckedChangeListener { _, on -> Prefs.setSweepWhileOn(act, on) }
        swOn.setPadding(Ui.dp(act, 12), Ui.dp(act, 4), Ui.dp(act, 12), Ui.dp(act, 4))
        addView(swOn)

        addView(
            Ui.row(
                act,
                Ui.button(act, "Sweep") { sweepNow() },
                Ui.button(act, "Force stop") { forceStop() },
                Ui.button(act, "Salin ADB") { copyAdb() }
            )
        )

        val labels = apps.map { it.label }
        lv.choiceMode = ListView.CHOICE_MODE_MULTIPLE
        lv.adapter = ArrayAdapter(act, android.R.layout.simple_list_item_multiple_choice, labels)
        val wl = Prefs.whitelist(act)
        for (i in apps.indices) lv.setItemChecked(i, apps[i].pkg in wl)
        lv.setOnItemClickListener { _, _, _, _ -> saveWhitelist() }
        addView(lv, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
    }

    private fun saveWhitelist() {
        val checked = lv.checkedItemPositions
        val set = HashSet<String>()
        for (i in apps.indices) if (checked.get(i)) set.add(apps[i].pkg)
        Prefs.setWhitelist(act, set)
    }

    private fun sweepNow() {
        val n = Guard.sweep(act)
        Toast.makeText(act, "Perintah hentikan dikirim ke $n aplikasi", Toast.LENGTH_SHORT).show()
    }

    private fun forceStop() {
        if (!ForceStopService.isEnabled(act) || ForceStopService.instance == null) {
            Toast.makeText(
                act,
                "Aktifkan layanan HP Monitor di Aksesibilitas, lalu kembali ke sini",
                Toast.LENGTH_LONG
            ).show()
            act.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            return
        }
        val t = Guard.targets(act, skipStopped = true)
        if (t.isEmpty()) {
            Toast.makeText(act, "Semua target sudah berhenti", Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(act)
            .setMessage("Force stop ${t.size} aplikasi? Layar akan berpindah-pindah sekitar ${t.size * 2} detik. Jangan sentuh layar sampai selesai.")
            .setPositiveButton("Mulai") { _, _ -> ForceStopService.instance?.begin(t) }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun copyAdb() {
        val cm = act.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("adb", Guard.adbScript(act)))
        Toast.makeText(act, "Perintah ADB disalin. Tempel di PC (USB debugging).", Toast.LENGTH_LONG).show()
    }
}
