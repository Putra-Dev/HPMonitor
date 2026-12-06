package com.hpmonitor.app

import android.app.Activity
import android.app.ActivityManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.telecom.TelecomManager
import android.widget.Toast

data class AppItem(val pkg: String, val label: String)

object Guard {
    /** Paket inti yang tidak pernah dihentikan (sistem, MIUI, layanan push). */
    private val PROTECTED_PREFIX = listOf(
        "android",
        "com.android.",
        "com.google.android.gms",
        "com.google.android.gsf",
        "com.miui.",
        "com.xiaomi.",
        "com.mediatek"
    )

    /** Pengecualian dari awalan com.android. (aplikasi biasa yang boleh dihentikan). */
    private val CORE_EXCEPTIONS = setOf("com.android.chrome", "com.android.vending")

    /** Paket inti: jangan dihentikan (sistem, MIUI, push, dan jam/kalender agar alarm tidak hilang). */
    private fun isCore(p: String): Boolean {
        if (p in CORE_EXCEPTIONS) return false
        if (p.contains("deskclock") || p.contains("calendar")) return true
        return PROTECTED_PREFIX.any { p.startsWith(it) }
    }

    /** Paket yang tidak ikut dihapus cache-nya lewat Aksesibilitas. */
    private val CACHE_SKIP = setOf("android", "com.android.settings", "com.miui.securitycenter")

    /** Semua aplikasi yang punya ikon launcher (kecuali aplikasi ini). */
    fun launchable(c: Context): List<AppItem> {
        val pm = c.packageManager
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(i, 0)
            .map { AppItem(it.activityInfo.packageName, it.loadLabel(pm).toString()) }
            .filter { it.pkg != c.packageName }
            .distinctBy { it.pkg }
            .sortedBy { it.label.lowercase() }
    }

    private fun protectedPackages(c: Context): Set<String> {
        val s = HashSet<String>()
        s.add(c.packageName)
        val pm = c.packageManager
        try {
            val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            pm.resolveActivity(home, 0)?.activityInfo?.packageName?.let { s.add(it) }
        } catch (e: Exception) {
        }
        try {
            (c.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager)
                ?.defaultDialerPackage?.let { s.add(it) }
        } catch (e: Exception) {
        }
        try {
            android.provider.Telephony.Sms.getDefaultSmsPackage(c)?.let { s.add(it) }
        } catch (e: Exception) {
        }
        try {
            Settings.Secure.getString(c.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
                ?.substringBefore('/')?.let { s.add(it) }
        } catch (e: Exception) {
        }
        return s
    }

    private fun isUserApp(pm: PackageManager, p: String): Boolean = try {
        val f = pm.getApplicationInfo(p, 0).flags
        (f and ApplicationInfo.FLAG_SYSTEM) == 0 || (f and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
    } catch (e: Exception) {
        false
    }

    fun isStopped(pm: PackageManager, p: String): Boolean = try {
        (pm.getApplicationInfo(p, 0).flags and ApplicationInfo.FLAG_STOPPED) != 0
    } catch (e: Exception) {
        false
    }

    /** Aplikasi yang boleh diatur penjaga: aplikasi pengguna (atau sistem yang sudah diperbarui), bukan inti sistem. */
    fun candidates(c: Context): List<AppItem> {
        val pm = c.packageManager
        val prot = protectedPackages(c)
        return launchable(c).filter { a ->
            a.pkg !in prot &&
                !isCore(a.pkg) &&
                isUserApp(pm, a.pkg)
        }
    }

    /** Aplikasi yang akan dihentikan = kandidat - whitelist (opsional tanpa yang sudah berhenti). */
    fun targets(c: Context, skipStopped: Boolean = false): List<String> {
        val allow = Prefs.whitelist(c)
        val pm = c.packageManager
        return candidates(c).map { it.pkg }.filter { p ->
            p !in allow && !(skipStopped && isStopped(pm, p))
        }
    }

    fun cacheSafe(c: Context, p: String): Boolean = p != c.packageName && p !in CACHE_SKIP

    /** Lapis 1 (lunak): minta sistem mematikan proses latar belakang tiap target. */
    fun sweep(c: Context): Int {
        val am = c.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val t = targets(c)
        for (p in t) am.killBackgroundProcesses(p)
        return t.size
    }

    /** Lapis 3 (permanen): perintah ADB yang membatasi aktivitas latar belakang. */
    fun adbScript(c: Context): String {
        val sb = StringBuilder("# Jalankan dari PC (USB debugging aktif)\n")
        for (p in targets(c)) {
            sb.append("adb shell cmd appops set $p RUN_ANY_IN_BACKGROUND ignore\n")
            sb.append("adb shell cmd appops set $p RUN_IN_BACKGROUND ignore\n")
        }
        return sb.toString()
    }

    fun openDetails(act: Activity, pkg: String) {
        try {
            act.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", pkg, null))
            )
        } catch (e: Exception) {
        }
    }

    /** Halaman izin MIUI (pop-up latar belakang, autostart); jatuh ke Info Aplikasi jika tidak ada. */
    fun openPermissionPage(act: Activity) {
        try {
            val i = Intent("miui.intent.action.APP_PERM_EDITOR")
            i.setClassName("com.miui.securitycenter", "com.miui.permcenter.permissions.PermissionsEditorActivity")
            i.putExtra("extra_pkgname", act.packageName)
            act.startActivity(i)
        } catch (e: Exception) {
            openDetails(act, act.packageName)
        }
    }

    /** Salin catatan isi layar dari percobaan otomatisasi terakhir (untuk dikirim saat gagal). */
    fun copyReport(act: Activity) {
        val txt = AutoService.report
        if (txt.isEmpty()) {
            Toast.makeText(act, "Belum ada diagnosa. Jalankan pembersihan atau penghentian dulu.", Toast.LENGTH_LONG).show()
            return
        }
        val cm = act.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("diagnosa", txt))
        Toast.makeText(act, "Diagnosa disalin. Tempel dan kirim ke saya.", Toast.LENGTH_LONG).show()
    }
}
