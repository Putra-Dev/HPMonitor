package com.hpmonitor.app

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast

/**
 * Lapis 2 (keras): membuka halaman Info Aplikasi tiap target lalu menekan
 * "Force stop" + konfirmasi OK. Aplikasi yang di-force-stop tidak bisa jalan
 * di latar belakang sampai kamu membukanya lagi.
 *
 * Jika tombol di MIUI-mu berlabel lain, tambahkan teksnya ke STOP / OK di bawah.
 */
class ForceStopService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: ForceStopService? = null

        // Pencocokan substring, tidak peka huruf besar/kecil
        private val STOP = listOf(
            "force stop", "paksa berhenti", "hentikan paksa", "berhenti paksa", "paksa henti"
        )

        // Pencocokan persis (tombol di dialog konfirmasi)
        private val OK = listOf("ok", "oke", "ya", "yes")

        fun isEnabled(c: Context): Boolean {
            val s = Settings.Secure.getString(
                c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            val cn = ComponentName(c, ForceStopService::class.java)
            return s.contains(cn.flattenToString()) || s.contains(cn.flattenToShortString())
        }
    }

    private enum class St { IDLE, DETAILS, CONFIRM, SETTLE }

    private var st = St.IDLE
    private val queue = ArrayDeque<String>()
    private val handler = Handler(Looper.getMainLooper())
    private var gen = 0
    private var total = 0
    private var done = 0

    fun begin(pkgs: List<String>) {
        queue.clear()
        queue.addAll(pkgs)
        total = pkgs.size
        done = 0
        next()
    }

    private fun next() {
        gen++
        val g = gen
        val pkg = queue.removeFirstOrNull()
        if (pkg == null) {
            finish()
            return
        }
        st = St.DETAILS
        try {
            val i = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", pkg, null)
            )
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(i)
        } catch (e: Exception) {
        }
        // Batas waktu per aplikasi: lewati jika tombol tidak ketemu
        handler.postDelayed({ if (g == gen && st != St.IDLE) next() }, 5000)
    }

    private fun settle() {
        st = St.SETTLE
        done++
        val g = gen
        handler.postDelayed({ if (g == gen) next() }, 600)
    }

    private fun finish() {
        gen++
        st = St.IDLE
        Toast.makeText(this, "Force stop selesai: $done dari $total", Toast.LENGTH_LONG).show()
        try {
            val i = Intent(this, MainActivity::class.java)
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(i)
        } catch (e: Exception) {
            performGlobalAction(GLOBAL_ACTION_HOME)
        }
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        if (e == null || st == St.IDLE || st == St.SETTLE) return
        if (e.packageName?.toString() == packageName) return
        val root = rootInActiveWindow ?: return
        if (st == St.DETAILS) onDetails(root) else if (st == St.CONFIRM) onConfirm(root)
    }

    private fun clickable(n: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        var x: AccessibilityNodeInfo? = n
        var depth = 0
        while (x != null && depth < 4) {
            if (x.isClickable) return x
            x = x.parent
            depth++
        }
        return null
    }

    private fun onDetails(root: AccessibilityNodeInfo) {
        for (label in STOP) {
            val nodes = root.findAccessibilityNodeInfosByText(label) ?: continue
            for (n in nodes) {
                val t = clickable(n) ?: continue
                if (!t.isEnabled) {
                    // tombol nonaktif = aplikasi sudah berhenti
                    settle()
                    return
                }
                if (t.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    st = St.CONFIRM
                    return
                }
            }
        }
    }

    private fun onConfirm(root: AccessibilityNodeInfo) {
        for (label in OK) {
            val nodes = root.findAccessibilityNodeInfosByText(label) ?: continue
            for (n in nodes) {
                val txt = n.text?.toString()?.trim() ?: continue
                if (!txt.equals(label, ignoreCase = true)) continue
                val t = clickable(n) ?: continue
                if (t.isEnabled && t.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    settle()
                    return
                }
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }
}
