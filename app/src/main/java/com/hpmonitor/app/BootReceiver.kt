package com.hpmonitor.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action == Intent.ACTION_BOOT_COMPLETED &&
            (Prefs.guardOn(c) || Prefs.flag(c, "thermal_on", false))
        ) {
            GuardService.start(c)
        }
    }
}
