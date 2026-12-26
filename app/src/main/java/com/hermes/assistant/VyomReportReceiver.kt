package com.hermes.assistant

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * O: daily proactive report scheduling. MainActivity keeps a fresh Autopolis
 * summary snapshot in vyom_settings prefs on every task render; this
 * receiver posts it once a day (09:00, inexact alarm - no exact-alarm
 * permission needed) and reschedules itself while the toggle stays on.
 */
internal object ReportScheduler {
    const val PREF_ENABLED = "daily_report"
    const val PREF_SNAPSHOT = "report_snapshot"
    const val PREF_SNAPSHOT_AT = "report_snapshot_at"
    const val REQUEST_CODE = 4101
    const val HOUR = 9

    fun nextTriggerMillis(nowMillis: Long, hour: Int = HOUR): Long {
        val cal = Calendar.getInstance()
        cal.timeInMillis = nowMillis
        cal.set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        if (cal.timeInMillis <= nowMillis) cal.add(Calendar.DAY_OF_YEAR, 1)
        return cal.timeInMillis
    }
}

internal class VyomReportReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val prefs = context.getSharedPreferences("vyom_settings", Context.MODE_PRIVATE)
        if (!prefs.getBoolean(ReportScheduler.PREF_ENABLED, false)) return
        // Reschedule first so a failure below never breaks the daily chain.
        val alarm = context.getSystemService(AlarmManager::class.java)
        alarm?.setAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            ReportScheduler.nextTriggerMillis(System.currentTimeMillis()),
            pendingIntent(context)
        )
        val snapshot = prefs.getString(ReportScheduler.PREF_SNAPSHOT, null)
        val at = prefs.getLong(ReportScheduler.PREF_SNAPSHOT_AT, 0L)
        val text = if (snapshot.isNullOrBlank()) {
            "Aaj ka koi task snapshot nahi hai. Vyom kholo aur tasks check karo."
        } else {
            snapshot + if (at > 0) {
                "\n\nSnapshot: " + SimpleDateFormat("dd MMM, HH:mm", Locale.getDefault()).format(Date(at))
            } else ""
        }
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel("vyom_daily", "Vyom daily report", NotificationManager.IMPORTANCE_DEFAULT)
        )
        val open = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val contentPi = PendingIntent.getActivity(
            context, 4102, open,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = Notification.Builder(context, "vyom_daily")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Vyom daily report")
            .setContentText(text.take(120))
            .setStyle(Notification.BigTextStyle().bigText(text.take(900)))
            .setContentIntent(contentPi)
            .setAutoCancel(true)
            .build()
        runCatching { manager.notify(4103, notification) }
        // R: idle learning - one rotation topic per daily cycle, distilled
        // into long-term memory. Best-effort: never blocks the report, and
        // goAsync keeps the process alive until the study finishes.
        val pending = goAsync()
        Thread {
            try {
                val topic = LearnEngine.nextTopic(prefs)
                val notes = DeepResearcher.run(topic)
                val facts = LearnEngine.distill(topic, notes, null)
                if (facts.isNotEmpty()) {
                    VyomMemoryStore(context.applicationContext).addFacts(facts)
                }
            } catch (_: Exception) {
                // Learning is background work; failures stay silent.
            } finally {
                pending.finish()
            }
        }.start()
    }

    companion object {
        fun pendingIntent(context: Context): PendingIntent =
            PendingIntent.getBroadcast(
                context, ReportScheduler.REQUEST_CODE,
                Intent(context, VyomReportReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

        fun schedule(context: Context) {
            val alarm = context.getSystemService(AlarmManager::class.java) ?: return
            alarm.setAndAllowWhileIdle(
                AlarmManager.RTC_WAKEUP,
                ReportScheduler.nextTriggerMillis(System.currentTimeMillis()),
                pendingIntent(context)
            )
        }

        fun cancel(context: Context) {
            val alarm = context.getSystemService(AlarmManager::class.java) ?: return
            alarm.cancel(pendingIntent(context))
        }
    }
}
