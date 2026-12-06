package com.hpmonitor.app

import android.Manifest
import android.app.AppOpsManager
import android.app.usage.StorageStatsManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Environment
import android.os.Process
import android.os.UserHandle
import android.os.storage.StorageManager
import java.io.File

object CacheTools {
    class Row(val pkg: String, val label: String, val cache: Long)

    /** Aplikasi dengan cache internal di bawah ini dilewati (tidak sepadan dengan waktunya). */
    const val MIN_BYTES = 2L * 1024 * 1024

    /** Hanya aplikasi dengan cache yang berarti dan lebih besar dari sisa setelah dibersihkan. */
    fun visible(c: Context, rows: List<Row>): List<Row> {
        val base = Prefs.cleared(c)
        return rows.filter { it.cache >= MIN_BYTES && it.cache > (base[it.pkg] ?: 0L) + MIN_BYTES }
    }

    fun hasStorage(c: Context): Boolean =
        c.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    fun hasUsage(c: Context): Boolean {
        val ops = c.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = ops.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.packageName
        )
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun size(f: File): Long =
        if (!f.exists()) 0L else f.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    /** /sdcard/Android/data/<pkg>/cache milik semua aplikasi (bisa diakses di Android 10 mode legacy). */
    fun externalDirs(): List<File> {
        val base = File(Environment.getExternalStorageDirectory(), "Android/data")
        val kids = base.listFiles() ?: return emptyList()
        return kids.map { File(it, "cache") }.filter { it.isDirectory }
    }

    fun externalReadable(): Boolean =
        File(Environment.getExternalStorageDirectory(), "Android/data").listFiles() != null

    fun thumbDirs(): List<File> =
        listOf(File(Environment.getExternalStorageDirectory(), "DCIM/.thumbnails"))
            .filter { it.isDirectory }

    fun ownDirs(c: Context): List<File> = listOfNotNull(c.cacheDir, c.externalCacheDir)

    /** Hapus isi folder (folder tetap ada). Mengembalikan perkiraan byte yang terbebas. */
    fun deleteContents(dirs: List<File>): Long {
        var freed = 0L
        for (d in dirs) {
            freed += size(d)
            d.listFiles()?.forEach { it.deleteRecursively() }
        }
        return freed
    }

    /** Ukuran cache internal per aplikasi (butuh Usage Access), terbesar dulu. */
    fun appCaches(c: Context): List<Row> {
        val ssm = c.getSystemService(Context.STORAGE_STATS_SERVICE) as StorageStatsManager
        val pm = c.packageManager
        val out = ArrayList<Row>()
        for (a in Guard.launchable(c)) {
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

    /**
     * Minta sistem membebaskan cache yang boleh dibuang (di atas kuota yang ditahan Android).
     * Cepat dan tanpa UI, tapi tidak selalu menghapus semuanya.
     */
    fun systemTrim(c: Context) {
        try {
            val sm = c.getSystemService(Context.STORAGE_SERVICE) as StorageManager
            val bytes = sm.getAllocatableBytes(StorageManager.UUID_DEFAULT)
            sm.allocateBytes(StorageManager.UUID_DEFAULT, bytes)
        } catch (e: Throwable) {
        }
    }
}
