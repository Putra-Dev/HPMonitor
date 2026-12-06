package com.hpmonitor.app

import android.content.Context
import android.media.MediaScannerConnection
import android.os.Environment
import java.io.File

/**
 * Deep clean: mencari sampah di seluruh penyimpanan (bukan hanya cache aplikasi).
 * Semua kategori ditampilkan dulu dan bisa dicentang sebelum dihapus.
 */
object DeepClean {

    class Cat(val id: String, val title: String, val on: Boolean) {
        val files = ArrayList<File>()
        val sizes = ArrayList<Long>()
        var bytes = 0L
    }

    private class State(val cats: Map<String, Cat>, val progress: (String) -> Unit) {
        var count = 0
    }

    private const val LIMIT = 250000

    // Folder isi pengguna: hanya dicari folder sampah tersembunyi dan file sementara pasti
    private val PROTECTED_TOP = setOf(
        "dcim", "pictures", "download", "downloads", "music", "movies", "documents",
        "alarms", "notifications", "ringtones", "podcasts", "audiobooks"
    )
    private val TEMP_EXT = setOf("tmp", "temp", "log", "dmp", "crdownload", "part", "partial", "chk", "cache")
    private val TEMP_EXT_SAFE = setOf("tmp", "temp", "crdownload", "part", "partial", "dmp")
    private val APK_EXT = setOf("apk", "xapk", "apks", "apkm")
    private val THUMB_DIRS = setOf(".thumbnails", ".thumbs", ".cache", ".tmp", "debug_log")
    private val CACHE_DIRS = setOf("cache", "tmp", "temp", "thumbnails", ".temp")
    private val TRASH_DIRS = setOf(".trash", ".trashed", ".recycle", "lost.dir", ".recyclebin")

    fun scan(c: Context, progress: (String) -> Unit): List<Cat> {
        val cats = listOf(
            Cat("temp", "File sementara & log", true),
            Cat("thumbs", "Cache & thumbnail sisa", true),
            Cat("trash", "Tempat sampah & LOST.DIR", true),
            Cat("empty", "Folder kosong", true),
            Cat("orphan", "Sisa data aplikasi yang sudah dihapus", true),
            Cat("obb", "File OBB aplikasi yang sudah dihapus", false),
            Cat("apk", "Installer APK (.apk, .xapk)", false)
        )
        val st = State(cats.associateBy { it.id }, progress)
        orphans(c, st)
        walk(Environment.getExternalStorageDirectory(), 0, false, st)
        return cats.filter { it.files.isNotEmpty() }
    }

    private fun add(st: State, kind: String, f: File, size: Long) {
        val c = st.cats[kind] ?: return
        c.files.add(f)
        c.sizes.add(size)
        c.bytes += size
    }

    private fun dirKind(name: String, inProt: Boolean): String? = when {
        name in TRASH_DIRS || name.startsWith(".trashed-") -> "trash"
        name in THUMB_DIRS -> "thumbs"
        !inProt && name in CACHE_DIRS -> "thumbs"
        else -> null
    }

    private fun fileKind(name: String, inProt: Boolean): String? {
        if (name.startsWith(".trashed-")) return "trash"
        if (name.startsWith("~") || name.endsWith("~")) return "temp"
        val dot = name.lastIndexOf('.')
        val ext = if (dot >= 0) name.substring(dot + 1) else ""
        if (ext in APK_EXT) return "apk"
        if (ext in (if (inProt) TEMP_EXT_SAFE else TEMP_EXT)) return "temp"
        return null
    }

    /** Folder data/OBB milik aplikasi yang sudah tidak terpasang. */
    private fun orphans(c: Context, st: State) {
        val pm = c.packageManager
        val ext = Environment.getExternalStorageDirectory()
        val targets = listOf("Android/data" to "orphan", "Android/obb" to "obb")
        for ((sub, cat) in targets) {
            val kids = File(ext, sub).listFiles() ?: continue
            for (k in kids) {
                if (!k.isDirectory) continue
                val n = k.name
                if (!n.contains('.') || n.startsWith(".")) continue
                val installed = try {
                    pm.getApplicationInfo(n, 0)
                    true
                } catch (e: Exception) {
                    false
                }
                if (!installed) add(st, cat, k, CacheTools.size(k))
            }
        }
    }

    /** Mengembalikan true bila folder ini kosong total (hanya berisi folder kosong). */
    private fun walk(dir: File, depth: Int, inProt: Boolean, st: State): Boolean {
        if (st.count > LIMIT || depth > 8) return false
        val kids = dir.listFiles() ?: return false
        var hasContent = false
        val empties = ArrayList<File>()
        for (k in kids) {
            st.count++
            if (st.count % 1000 == 0) st.progress(dir.path)
            val name = k.name.lowercase()
            if (k.isDirectory) {
                if (depth == 0 && name == "android") {
                    hasContent = true
                    continue
                }
                val kind = dirKind(name, inProt)
                if (kind != null) {
                    add(st, kind, k, CacheTools.size(k))
                    hasContent = true
                    continue
                }
                val top = depth == 0 && name in PROTECTED_TOP
                val e = walk(k, depth + 1, inProt || top, st)
                if (e && !top) empties.add(k) else hasContent = true
            } else {
                hasContent = true
                val kind = fileKind(name, inProt)
                if (kind != null) add(st, kind, k, k.length())
            }
        }
        if (!hasContent) return true
        for (e in empties) add(st, "empty", e, 0L)
        return false
    }

    /** Hapus kategori terpilih. Mengembalikan byte yang terbebas. */
    fun delete(c: Context, cats: List<Cat>): Long {
        var freed = 0L
        val paths = ArrayList<String>()
        for (cat in cats) {
            for (i in cat.files.indices) {
                val f = cat.files[i]
                try {
                    val wasFile = f.isFile
                    if (f.deleteRecursively()) {
                        freed += cat.sizes[i]
                        if (wasFile && paths.size < 400) paths.add(f.path)
                    }
                } catch (e: Exception) {
                }
            }
        }
        if (paths.isNotEmpty()) {
            try {
                MediaScannerConnection.scanFile(c, paths.toTypedArray(), null, null)
            } catch (e: Exception) {
            }
        }
        return freed
    }
}
