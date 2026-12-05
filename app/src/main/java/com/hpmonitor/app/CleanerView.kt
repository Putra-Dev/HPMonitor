package com.hpmonitor.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.AppOpsManager
import android.app.usage.StorageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.os.storage.StorageManager
import android.provider.Settings
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.Toast
import java.io.File

class CleanerView(private val act: Activity) : LinearLayout(act) {

    private class Row(val pkg: String, val label: String, val cache: Long)

    private val ui = Handler(Looper.getMainLooper())
    private val tvInfo = Ui.text(act, "Tekan Scan untuk menghitung sampah.", 14f)
    private val list = ListView(act)
    private var rows: List<Row> = emptyList()

    init {
        orientation = VERTICAL
        val card = Ui.card(act)
        card.addView(Ui.text(act, "Pembersih cache", 16f, true))
        card.addView(tvInfo)
        addView(card)

        addView(
            Ui.row(
                act,
                Ui.button(act, "Scan") { scan() },
                Ui.button(act, "Bersihkan") { confirmClean() },
                Ui.button(act, "Izin Usage") {
                    act.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                }
            )
        )

        addView(
            Ui.text(act, "Ketuk aplikasi untuk membuka Info Aplikasi > Penyimpanan > Hapus cache:", 12f)
        )
        addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        list.setOnItemClickListener { _, _, pos, _ ->
            if (pos in rows.indices) openDetails(rows[pos].pkg)
        }
    }

    private fun openDetails(pkg: String) {
        act.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", pkg, null))
        )
    }

    private fun ensureStorage(): Boolean {
        if (act.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED
        ) return true
        act.requestPermissions(
            arrayOf(
                Manifest.permission.READ_EXTERNAL_STORAGE,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ), 10
        )
        Toast.makeText(act, "Izinkan akses penyimpanan, lalu ulangi", Toast.LENGTH_LONG).show()
        return false
    }

    private fun hasUsageAccess(): Boolean {
        val ops = act.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = ops.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), act.packageName
        )
        return mode == AppOpsManager.MODE_ALLOWED
    }

    /** Cache eksternal semua aplikasi: /sdcard/Android/data/<pkg>/cache (bisa diakses di Android 10 mode legacy). */
    private fun externalCacheDirs(): List<File> {
        val base = File(Environment.getExternalStorageDirectory(), "Android/data")
        return (base.listFiles() ?: emptyArray<File>())
            .map { File(it, "cache") }
            .filter { it.isDirectory }
    }

    private fun thumbDirs(): List<File> =
        listOf(File(Environment.getExternalStorageDirectory(), "DCIM/.thumbnails")).filter { it.isDirectory }

    private fun ownCacheDirs(): List<File> = listOfNotNull(act.cacheDir, act.externalCacheDir)

    private fun dirSize(f: File): Long =
        if (!f.exists()) 0L else f.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    private fun loadAppCaches(): List<Row> {
        val ssm = act.getSystemService(Context.STORAGE_STATS_SERVICE) as StorageStatsManager
        val pm = act.packageManager
        val out = ArrayList<Row>()
        for (a in Guard.launchable(act)) {
            try {
                val uid = pm.getApplicationInfo(a.pkg, 0).uid
                val st = ssm.queryStatsForPackage(
                    StorageManager.UUID_DEFAULT, a.pkg, UserHandle.getUserHandleForUid(uid)
                )
                out.add(Row(a.pkg, a.label, st.cacheBytes))
            } catch (e: Exception) {
            }
        }
        return out.sortedByDescending { it.cache }
    }

    private fun scan() {
        if (!ensureStorage()) return
        tvInfo.text = "Memindai..."
        Thread {
            val ext = externalCacheDirs().sumOf { dirSize(it) }
            val thumbs = thumbDirs().sumOf { dirSize(it) }
            val own = ownCacheDirs().sumOf { dirSize(it) }
            val usage = hasUsageAccess()
            val r = if (usage) loadAppCaches() else emptyList()
            val internal = r.sumOf { it.cache }
            ui.post {
                rows = r
                var msg = "Cache eksternal semua app: ${Fmt.bytes(ext)}\n" +
                    "Thumbnail galeri: ${Fmt.bytes(thumbs)}\n" +
                    "Cache app ini: ${Fmt.bytes(own)}\n"
                msg += if (usage) {
                    "Cache internal semua app: ${Fmt.bytes(internal)} (hapus lewat daftar di bawah)"
                } else {
                    "Cache internal per app: beri izin Usage Access dulu"
                }
                tvInfo.text = msg
                list.adapter = ArrayAdapter(
                    act, android.R.layout.simple_list_item_1,
                    r.map { "${it.label}  —  ${Fmt.bytes(it.cache)}" }
                )
            }
        }.start()
    }

    private fun confirmClean() {
        if (!ensureStorage()) return
        AlertDialog.Builder(act)
            .setMessage("Hapus cache eksternal semua aplikasi, thumbnail galeri, dan cache app ini? Data pribadi tidak disentuh.")
            .setPositiveButton("Hapus") { _, _ -> clean() }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun clean() {
        tvInfo.text = "Membersihkan..."
        Thread {
            var freed = 0L
            val targets = externalCacheDirs() + thumbDirs() + ownCacheDirs()
            for (d in targets) {
                freed += dirSize(d)
                d.listFiles()?.forEach { it.deleteRecursively() }
            }
            ui.post {
                tvInfo.text = "Selesai. Terbebas sekitar ${Fmt.bytes(freed)}."
                Toast.makeText(act, "Terbebas ${Fmt.bytes(freed)}", Toast.LENGTH_SHORT).show()
            }
        }.start()
    }
}
