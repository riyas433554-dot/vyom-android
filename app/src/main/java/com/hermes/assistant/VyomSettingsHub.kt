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
                    setPadding(0, dp(8), 0, dp(8))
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
        frame.show()
    }
}
