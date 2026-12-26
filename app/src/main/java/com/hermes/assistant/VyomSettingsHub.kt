package com.hermes.assistant

import android.app.Activity
import android.content.Context
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/**
 * Settings hub: four functional groups (Assistant Control / Brain / Safety /
 * System) that route to the existing screens — replaces digging through the one
 * long Profile screen. Navigation only; no settings logic lives here.
 */
internal class VyomSettingsHub(
    private val activity: Activity,
    private val onNavigate: (String) -> Unit
) {
    private val density = activity.resources.displayMetrics.density
    private fun dp(value: Int): Int = (value * density).toInt()

    fun show() {
        val frame = VyomScreenFrame(
            activity, "SETTINGS", "GROUPED BY FUNCTION — NOT ONE LONG SCREEN",
            VyomDesignSpec.CYAN
        )
        // R: prominent CONNECTORS card - every channel one tap away.
        val connCard = frame.card()
        connCard.addView(frame.sectionLabel("CONNECTORS"))
        connCard.addView(TextView(activity).apply {
            text = "WhatsApp · Telegram · Instagram · X · LinkedIn · Facebook · Home Assistant — sab ek jagah"
            textSize = 12f
            setTextColor(VyomDesignSpec.TEXT_SECONDARY)
            setPadding(0, dp(2), 0, dp(6))
        })
        connCard.addView(TextView(activity).apply {
            text = "Connectors kholo  ›"
            textSize = 15f
            setTextColor(VyomDesignSpec.TEXT_PRIMARY)
            setPadding(0, dp(12), 0, dp(12))
            setOnClickListener {
                frame.dialog.dismiss()
                onNavigate("connections")
            }
        })
        frame.body.addView(connCard, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })

        VyomDesignSpec.settingsHubGroups.forEach { group ->
            val card = frame.card()
            card.addView(frame.sectionLabel(group.title))
            card.addView(TextView(activity).apply {
                text = group.subtitle
                textSize = 12f
                setTextColor(VyomDesignSpec.TEXT_SECONDARY)
                setPadding(0, dp(2), 0, dp(6))
            })
            group.destinations.forEach { id ->
                val label = VyomDesignSpec.drawerItems.firstOrNull { it.id == id }?.label ?: id
                card.addView(TextView(activity).apply {
                    text = "$label  ›"
                    textSize = 15f
                    setTextColor(VyomDesignSpec.TEXT_PRIMARY)
                    setPadding(0, dp(12), 0, dp(12))
                    setOnClickListener {
                        frame.dialog.dismiss()
                        onNavigate(id)
                    }
                })
            }
            frame.body.addView(card, LinearLayout.LayoutParams(-1, -2).apply {
                bottomMargin = dp(10)
            })
        }
        // O: daily proactive report toggle + local-endpoint status.
        val prefs = activity.getSharedPreferences("vyom_settings", Context.MODE_PRIVATE)
        val extra = frame.card()
        extra.addView(frame.sectionLabel("PROACTIVE"))
        fun hubRow(label: String, onClick: () -> Unit) {
            extra.addView(TextView(activity).apply {
                text = label
                textSize = 15f
                setTextColor(VyomDesignSpec.TEXT_PRIMARY)
                setPadding(0, dp(12), 0, dp(12))
                setOnClickListener { onClick() }
            })
        }
        hubRow("Daily report  ·  " + if (prefs.getBoolean(ReportScheduler.PREF_ENABLED, false)) "ON (roz 9:00)" else "OFF") {
            val on = !prefs.getBoolean(ReportScheduler.PREF_ENABLED, false)
            prefs.edit().putBoolean(ReportScheduler.PREF_ENABLED, on).apply()
            if (on) VyomReportReceiver.schedule(activity) else VyomReportReceiver.cancel(activity)
            Toast.makeText(activity, if (on) "Daily report ON - roz 9:00 baje notification aayega" else "Daily report OFF", Toast.LENGTH_SHORT).show()
            frame.dialog.dismiss()
            show()
        }
        hubRow("Local LLM endpoint  ·  " + (LocalEndpoint.resolve(prefs.getString("local_llm_endpoint", "")) ?: "NVIDIA cloud")) {
            Toast.makeText(activity, "Endpoint/model badalne ke liye Secrets me local_llm_endpoint aur local_llm_model set karo; khaali = NVIDIA cloud.", Toast.LENGTH_LONG).show()
        }
        frame.body.addView(extra, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
        frame.show()
    }
}
