package com.hpmonitor.app

import android.content.Context

object Prefs {
    private fun sp(c: Context) = c.getSharedPreferences("hpmonitor", Context.MODE_PRIVATE)

    fun whitelist(c: Context): Set<String> =
        HashSet<String>(sp(c).getStringSet("whitelist", emptySet()) ?: emptySet())

    fun setWhitelist(c: Context, v: Set<String>) {
        sp(c).edit().putStringSet("whitelist", HashSet<String>(v)).apply()
    }

    fun guardOn(c: Context): Boolean = sp(c).getBoolean("guard_on", false)
    fun setGuardOn(c: Context, v: Boolean) {
        sp(c).edit().putBoolean("guard_on", v).apply()
    }

    fun sweepWhileOn(c: Context): Boolean = sp(c).getBoolean("sweep_on", false)
    fun setSweepWhileOn(c: Context, v: Boolean) {
        sp(c).edit().putBoolean("sweep_on", v).apply()
    }
}
