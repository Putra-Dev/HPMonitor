package com.hpmonitor.app

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.provider.Settings
import android.telecom.TelecomManager

data class AppItem(val pkg: String, val label: String)

object Guard {
    /** Paket yang tidak pernah disentuh (komponen inti sistem / MIUI / push). */
    private val PROTECTED_PREFIX = listOf(
        "android",
        "com.android.",
        "com.google.android.gms",
        "com.google.android.gsf",
        "com.miui.",
        "com.xiaomi.",
        "com.mediatek"
    )

    /** Semua aplikasi yang punya ikon launcher (kecuali aplikasi ini). */
    fun launchable(c: Context): List<AppItem> {
        val pm = c.packageManager
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(i, 0)
            .map { AppItem(it.activityInfo.packageName, it.loadLabel(pm).toString()) }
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
            Settings.Secure.getString(c.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
                ?.substringBefore('/')?.let { s.add(it) }
        } catch (e: Exception) {
        }
        return s
    }

    private fun isStopped(pm: PackageManager, p: String): Boolean = try {
        (pm.getApplicationInfo(p, 0).flags and ApplicationInfo.FLAG_STOPPED) != 0
    } catch (e: Exception) {
        false
    }

    /** Aplikasi yang akan dihentikan = launchable - whitelist - protected. */
    fun targets(c: Context, skipStopped: Boolean = false): List<String> {
        val allow = Prefs.whitelist(c)
        val prot = protectedPackages(c)
        val pm = c.packageManager
        return launchable(c).map { it.pkg }.filter { p ->
            p !in allow &&
                p !in prot &&
                PROTECTED_PREFIX.none { p.startsWith(it) } &&
                !(skipStopped && isStopped(pm, p))
        }
    }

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
}
