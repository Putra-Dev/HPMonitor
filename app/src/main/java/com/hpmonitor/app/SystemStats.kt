package com.hpmonitor.app

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.TrafficStats
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.os.StatFs
import java.io.File
import java.util.Locale

object Fmt {
    fun bytes(b: Long): String {
        if (b < 0) return "-"
        val u = arrayOf("B", "KB", "MB", "GB", "TB")
        var v = b.toDouble()
        var i = 0
        while (v >= 1024.0 && i < u.size - 1) {
            v /= 1024.0
            i++
        }
        return String.format(Locale.US, if (i >= 2) "%.1f %s" else "%.0f %s", v, u[i])
    }
}

class SystemStats(private val c: Context) {

    data class Snapshot(
        val ramTotal: Long,
        val ramUsed: Long,
        val storTotal: Long,
        val storUsed: Long,
        val cpuFreqs: List<Long>,
        val cpuLoad: Int,
        val batLevel: Int,
        val batTemp: Float,
        val batVolt: Int,
        val batCurrentMa: Int,
        val charging: Boolean,
        val thermal: String,
        val rxBps: Long,
        val txBps: Long
    )

    private var lastRx = TrafficStats.getTotalRxBytes()
    private var lastTx = TrafficStats.getTotalTxBytes()
    private var lastT = System.nanoTime()

    private fun readLong(path: String): Long = try {
        File(path).readText().trim().toLong()
    } catch (e: Exception) {
        -1L
    }

    fun read(): Snapshot {
        // RAM
        val am = c.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am.getMemoryInfo(mi)

        // Penyimpanan internal
        val sf = StatFs(Environment.getDataDirectory().path)
        val sTotal = sf.blockCountLong * sf.blockSizeLong
        val sFree = sf.availableBlocksLong * sf.blockSizeLong

        // CPU: frekuensi tiap core (/proc/stat diblokir Android 8+, jadi beban diestimasi dari frekuensi)
        val cores = File("/sys/devices/system/cpu").listFiles()
            ?.count { Regex("cpu[0-9]+").matches(it.name) }
            ?: Runtime.getRuntime().availableProcessors()
        val freqs = ArrayList<Long>()
        var ratioSum = 0.0
        var ratioCnt = 0
        for (i in 0 until cores) {
            val cur = readLong("/sys/devices/system/cpu/cpu$i/cpufreq/scaling_cur_freq")
            val max = readLong("/sys/devices/system/cpu/cpu$i/cpufreq/cpuinfo_max_freq")
            freqs.add(cur)
            if (cur > 0 && max > 0) {
                ratioSum += cur.toDouble() / max.toDouble()
                ratioCnt++
            }
        }
        val load = if (ratioCnt > 0) (ratioSum / ratioCnt * 100.0).toInt() else -1

        // Baterai
        val b = c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val lvl = b?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = b?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val temp = (b?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10f
        val volt = b?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0
        val status = b?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
        val bm = c.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val curUa = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        val curMa = if (curUa == Int.MIN_VALUE) 0 else Math.abs(curUa) / 1000

        // Thermal (API 29+)
        val thermal = if (Build.VERSION.SDK_INT >= 29) {
            val pm = c.getSystemService(Context.POWER_SERVICE) as PowerManager
            when (pm.currentThermalStatus) {
                PowerManager.THERMAL_STATUS_NONE -> "Normal"
                PowerManager.THERMAL_STATUS_LIGHT -> "Ringan"
                PowerManager.THERMAL_STATUS_MODERATE -> "Sedang"
                PowerManager.THERMAL_STATUS_SEVERE -> "Berat"
                PowerManager.THERMAL_STATUS_CRITICAL -> "Kritis"
                else -> "Darurat"
            }
        } else {
            "-"
        }

        // Jaringan
        val now = System.nanoTime()
        val rx = TrafficStats.getTotalRxBytes()
        val tx = TrafficStats.getTotalTxBytes()
        val dt = (now - lastT) / 1e9
        val ok = dt > 0.0 && lastRx >= 0 && rx >= 0 && lastTx >= 0 && tx >= 0
        val rxBps = if (ok) ((rx - lastRx) / dt).toLong() else 0L
        val txBps = if (ok) ((tx - lastTx) / dt).toLong() else 0L
        lastRx = rx
        lastTx = tx
        lastT = now

        return Snapshot(
            ramTotal = mi.totalMem,
            ramUsed = mi.totalMem - mi.availMem,
            storTotal = sTotal,
            storUsed = sTotal - sFree,
            cpuFreqs = freqs,
            cpuLoad = load,
            batLevel = if (lvl >= 0) lvl * 100 / scale else -1,
            batTemp = temp,
            batVolt = volt,
            batCurrentMa = curMa,
            charging = charging,
            thermal = thermal,
            rxBps = rxBps,
            txBps = txBps
        )
    }
}
