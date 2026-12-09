package com.hermes.assistant

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.net.Uri
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

internal object VyomInboxNotifier {
    private const val CHANNEL_ID = "vyom_inbox_requests"

    fun notifyNew(context: Context, request: VyomInboxStore.Request): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Vyom Inbox", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Setup requests and blockers that need your attention"
                }
            )
        }
        val openInbox = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra(EXTRA_OPEN_INBOX, true)
        }
        val pending = PendingIntent.getActivity(
            context,
            7401,
            openInbox,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Vyom needs your input")
            .setContentText("A setup request is waiting in your Inbox.")
            .setStyle(NotificationCompat.BigTextStyle().bigText("Open Vyom Inbox to review a setup request. Secret values are never included in notifications."))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        return try {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
            true
        } catch (_: SecurityException) {
            false
        }
    }

    fun cancel(context: Context) {
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
    }

    fun openNotificationSettings(activity: Activity) {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, activity.packageName)
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${activity.packageName}"))
        }
        if (intent.resolveActivity(activity.packageManager) != null) activity.startActivity(intent)
    }

    const val EXTRA_OPEN_INBOX = "com.vyom.assistant.OPEN_INBOX"
    private const val NOTIFICATION_ID = 7401
}

internal class VyomInboxDialog(private val activity: Activity) {
    fun show() {
        val store = VyomInboxStore.from(activity)
        val list = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 8, 18, 8)
        }
        val scroll = ScrollView(activity).apply { addView(list) }
        val dialog = AlertDialog.Builder(activity)
            .setTitle("VYOM INBOX")
            .setView(scroll)
            .setPositiveButton("CLOSE", null)
            .create()

        fun render() {
            list.removeAllViews()
            val requests = try {
                store.open()
            } catch (error: Exception) {
                list.addView(TextView(activity).apply {
                    text = "Inbox storage could not be read. Existing data was preserved and was not overwritten. Error type: ${error.javaClass.simpleName}"
                    textSize = 12f
                    setTextColor(Color.LTGRAY)
                    setPadding(0, 12, 0, 18)
                })
                return
            }
            if (requests.isEmpty()) {
                list.addView(TextView(activity).apply {
                    text = "No pending requests. Vyom will add an item here if it needs a credential, permission, configuration, or your decision."
                    textSize = 13f
                    setTextColor(Color.LTGRAY)
                    setPadding(0, 12, 0, 18)
                })
                return
            }
            list.addView(TextView(activity).apply {
                text = "${requests.size} OPEN REQUEST${if (requests.size == 1) "" else "S"}"
                textSize = 11f
                setTextColor(Color.CYAN)
                setPadding(0, 4, 0, 12)
            })
            if (!NotificationManagerCompat.from(activity).areNotificationsEnabled()) {
                list.addView(Button(activity).apply {
                    text = "ENABLE SYSTEM NOTIFICATIONS"
                    setOnClickListener { VyomInboxNotifier.openNotificationSettings(activity) }
                }, LinearLayout.LayoutParams(-1, -2))
            }
            requests.forEach { request ->
                val card = LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(12, 12, 12, 12)
                    setBackgroundColor(Color.rgb(28, 34, 44))
                }
                card.addView(TextView(activity).apply {
                    text = request.title
                    textSize = 15f
                    setTextColor(Color.WHITE)
                })
                card.addView(TextView(activity).apply {
                    text = "${request.category.name} · ${request.source}"
                    textSize = 10f
                    setTextColor(Color.CYAN)
                    setPadding(0, 4, 0, 8)
                })
                card.addView(TextView(activity).apply {
                    text = request.details
                    textSize = 12f
                    setTextColor(Color.LTGRAY)
                    setPadding(0, 0, 0, 8)
                })
                card.addView(TextView(activity).apply {
                    text = "WHERE: ${request.destination}"
                    textSize = 11f
                    setTextColor(Color.WHITE)
                    setPadding(0, 0, 0, 6)
                })
                request.configKey?.let { key ->
                    val copyKey = Button(activity).apply {
                        text = "COPY CONFIG NAME · $key"
                        setOnClickListener {
                            val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("Configuration name", key))
                        }
                    }
                    card.addView(copyKey, LinearLayout.LayoutParams(-1, -2))
                }
                val actions = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
                actions.addView(Button(activity).apply {
                    text = "MARK RESOLVED"
                    setOnClickListener {
                        if (store.resolve(request.id)) {
                            val remaining = store.open()
                            if (remaining.isEmpty()) VyomInboxNotifier.cancel(activity)
                            else VyomInboxNotifier.notifyNew(activity, remaining.first())
                            render()
                        }
                    }
                }, LinearLayout.LayoutParams(0, -2, 1f))
                actions.addView(Button(activity).apply {
                    text = "DISMISS"
                    setOnClickListener {
                        if (store.dismiss(request.id)) {
                            val remaining = store.open()
                            if (remaining.isEmpty()) VyomInboxNotifier.cancel(activity)
                            else VyomInboxNotifier.notifyNew(activity, remaining.first())
                            render()
                        }
                    }
                }, LinearLayout.LayoutParams(0, -2, 1f))
                card.addView(actions)
                val params = LinearLayout.LayoutParams(-1, -2)
                params.bottomMargin = 12
                list.addView(card, params)
            }
            list.addView(TextView(activity).apply {
                text = "Security: Inbox stores request metadata only. Never paste a secret into chat, notifications, or Inbox. Add it at the destination shown above."
                textSize = 10f
                setTextColor(Color.LTGRAY)
                setPadding(0, 4, 0, 12)
            })
        }

        render()
        dialog.show()
    }
}
