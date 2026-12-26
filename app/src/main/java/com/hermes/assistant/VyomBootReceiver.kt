package com.hermes.assistant

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * O: after reboot, immediately resume the daily report alarm if it is on.
 * Vyom NEVER auto-starts voice services on boot (Android 12+ also forbids
 * microphone foreground starts); this only re-arms a user-enabled report.
 */
internal class VyomBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        val prefs = context.getSharedPreferences("vyom_settings", Context.MODE_PRIVATE)
        if (prefs.getBoolean(ReportScheduler.PREF_ENABLED, false)) {
            VyomReportReceiver.schedule(context)
        }
    }
}
