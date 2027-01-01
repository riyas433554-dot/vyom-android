package com.hermes.assistant

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * X14 (Claude plan §6/§7): nightly report trigger ~22:00 via WorkManager (inexact).
 * Worker sirf flag + notification lagata hai; asal hisaab (counts code se) app khulne
 * par diary banati hai — numbers kabhi invent nahi hote.
 */
internal class VyomNightlyWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        runCatching {
            applicationContext.getSharedPreferences("vyom_nightly", Context.MODE_PRIVATE)
                .edit().putString("due_date", today).apply()
        }
        // X23: khaali waqt me ek topic research karke Learned journal me save (owner Learned page par dekhega)
        runCatching {
            val topics = listOf("YouTube trending India aaj", "WhatsApp ka naya feature update", "Android AI assistant technology news", "India technology news aaj ki khabar", "freelancing aur online earning nayi technique", "science aur space latest news", "mobile technology nayi launch India", "artificial intelligence latest news")
            val topic = topics[java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_YEAR) % topics.size]
            val notes = DeepResearcher.runQuick(topic)
            val source = Regex("https?://[^\\s)]+").find(notes)?.value ?: "web research"
            val summary = notes.lines().filter { it.isNotBlank() }.take(6).joinToString(" ").take(700)
            if (summary.isNotBlank()) LearningJournal.add(applicationContext, topic, source, summary)
        }
        runCatching {
            val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val ch = NotificationChannel("vyom_nightly", "Vyom nightly report", NotificationManager.IMPORTANCE_DEFAULT)
                ch.description = "Raat ki report yaad dilata hai"
                nm.createNotificationChannel(ch)
            }
            val n = NotificationCompat.Builder(applicationContext, "vyom_nightly")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("Vyom nightly report taiyaar hai")
                .setContentText("App kholo — aaj ka hisaab diary me dikhega.")
                .setAutoCancel(true)
                .build()
            nm.notify(4107, n)
        }
        Result.success()
    }
}

internal object VyomNightlyScheduler {
    fun schedule(ctx: Context) {
        val now = Calendar.getInstance()
        val target = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 22)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (before(now)) add(Calendar.DAY_OF_YEAR, 1)
        }
        val delayMin = TimeUnit.MILLISECONDS.toMinutes(target.timeInMillis - now.timeInMillis).coerceAtLeast(15)
        val req = PeriodicWorkRequestBuilder<VyomNightlyWorker>(24, TimeUnit.HOURS)
            .setInitialDelay(delayMin, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(ctx.applicationContext)
            .enqueueUniquePeriodicWork("vyom_nightly_report", ExistingPeriodicWorkPolicy.KEEP, req)
    }
}
