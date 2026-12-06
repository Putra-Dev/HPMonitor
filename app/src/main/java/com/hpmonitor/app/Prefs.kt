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

    /** Ukuran cache (byte) tepat setelah aplikasi dibersihkan; dipakai agar sisa kecil tidak ditampilkan lagi. */
    fun cleared(c: Context): Map<String, Long> {
        val out = HashMap<String, Long>()
        val set = sp(c).getStringSet("cleared", emptySet()) ?: emptySet()
        for (e in set) {
            val i = e.lastIndexOf('|')
            if (i <= 0) continue
            val v = e.substring(i + 1).toLongOrNull() ?: continue
            out[e.substring(0, i)] = v
        }
        return out
    }

    fun setCleared(c: Context, m: Map<String, Long>) {
        val s = HashSet<String>()
        for ((k, v) in m) s.add("$k|$v")
        sp(c).edit().putStringSet("cleared", s).apply()
    }

    /** Jeda penjaga otomatis (menit), 1..1440. */
    fun intervalMin(c: Context): Int = sp(c).getInt("interval_min", 10).coerceIn(1, 1440)
    fun setIntervalMin(c: Context, v: Int) {
        sp(c).edit().putInt("interval_min", v.coerceIn(1, 1440)).apply()
    }

    /** Buang juga kartu aplikasi dari layar Recent setelah force stop. */
    fun clearRecents(c: Context): Boolean = sp(c).getBoolean("clear_recents", true)
    fun setClearRecents(c: Context, v: Boolean) {
        sp(c).edit().putBoolean("clear_recents", v).apply()
    }

    fun flag(c: Context, key: String, def: Boolean): Boolean = sp(c).getBoolean(key, def)
    fun setFlag(c: Context, key: String, v: Boolean) {
        sp(c).edit().putBoolean(key, v).apply()
    }

    fun num(c: Context, key: String, def: Int): Int = sp(c).getInt(key, def)
    fun setNum(c: Context, key: String, v: Int) {
        sp(c).edit().putInt(key, v).apply()
    }

    /** Daftar game untuk Mode Turbo. */
    fun games(c: Context): Set<String> =
        HashSet<String>(sp(c).getStringSet("games", emptySet()) ?: emptySet())

    fun setGames(c: Context, v: Set<String>) {
        sp(c).edit().putStringSet("games", HashSet<String>(v)).apply()
    }

    fun str(c: Context, key: String): String = sp(c).getString(key, "") ?: ""
    fun setStr(c: Context, key: String, v: String) {
        sp(c).edit().putString(key, v).apply()
    }
}
