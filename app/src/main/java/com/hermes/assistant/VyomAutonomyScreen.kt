package com.hermes.assistant

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.widget.TextView

/**
 * Owner autonomy screen (L1/L2/L3). Presentation only — the selection is
 * applied by MainActivity through the existing setAutonomy path, and L3 still
 * requires device-credential confirmation there. STOP CONTROL always applies.
 */
internal class VyomAutonomyScreen(
    private val activity: Activity,
    private val current: () -> Autonomy,
    private val onSelect: (Autonomy) -> Unit
) {

    data class LevelOption(
        val level: Autonomy,
        val title: String,
        val detail: String
    )

    private lateinit var frame: VyomScreenFrame

    fun show() {
        frame = VyomScreenFrame(
            activity,
            "AUTONOMY",
            "OWNER CONTROL · STOP CONTROL ALWAYS APPLIES",
            VyomDesignSpec.VIOLET
        )
        val selected = current()
        LEVELS.forEach { option ->
            val active = option.level == selected
            val card = frame.card(if (active) 150 else 60)
            val head = android.widget.LinearLayout(activity).apply {
                orientation = android.widget.LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
            }
            head.addView(TextView(activity).apply {
                text = option.title
                textSize = 14f
                typeface = Typeface.create("sans-serif", Typeface.NORMAL)
                setTextColor(VyomDesignSpec.TEXT_PRIMARY)
            }, android.widget.LinearLayout.LayoutParams(0, -2, 1f))
            if (active) {
                head.addView(TextView(activity).apply {
                    text = "CURRENT"
                    textSize = 9f
                    typeface = Typeface.MONOSPACE
                    setTextColor(VyomDesignSpec.VIOLET)
                    setPadding(frame.dp(8), frame.dp(4), frame.dp(8), frame.dp(4))
                    background = android.graphics.drawable.GradientDrawable().apply {
                        setColor(Color.argb(36, 139, 92, 246))
                        cornerRadius = frame.dp(999).toFloat()
                    }
                })
            }
            card.addView(head)
            card.addView(TextView(activity).apply {
                text = option.detail
                textSize = 12f
                setTextColor(VyomDesignSpec.TEXT_SECONDARY)
                setPadding(0, frame.dp(6), 0, 0)
            })
            card.setOnClickListener {
                frame.dialog.dismiss()
                onSelect(option.level)
            }
            card.isClickable = true
            frame.addToBody(card)
        }
        frame.addToBody(frame.note(
            "Safety confirmations for SMS, payments, deletes and settings are deterministic Kotlin policy " +
                "(DeviceActionSafetyPolicy) — never decided by the AI brain, at any level."
        ), 4)
        frame.addToBody(frame.note(
            "L2 is the default: known reversible navigation proceeds, irreversible actions always ask. " +
                "L3 needs a device lock and still asks before consequential Android-control steps. " +
                "L4 needs a device lock too and auto-runs even full Android control; STOP CONTROL, privacy rules and no-go zones always apply."
        ), 4)
        frame.show()
    }

    companion object {
        val LEVELS = listOf(
            LevelOption(
                Autonomy.L1,
                "L1 · ASK FOR EVERY ACTION",
                "Every device action waits for your confirmation — reversible or not. Safest mode."
            ),
            LevelOption(
                Autonomy.L2,
                "L2 · ASK FOR CONSEQUENTIAL ACTIONS",
                "Default. Known reversible navigation proceeds; irreversible actions always ask first."
            ),
            LevelOption(
                Autonomy.L3,
                "L3 · ASK FOR ANDROID-CONTROL STEPS",
                "Normal tools run without prompts, but consequential screen-control steps (send, call, delete) still ask. STOP CONTROL and access limits apply. Requires a device lock."
            ),
            LevelOption(
                Autonomy.L4,
                "L4 · FULL AUTO (HIGHLY ADVANCED)",
                "Everything auto - including full Android control. Policy no-go zones (secrets/passwords, locked or personal-denied chats, apps without permission, Render env keys) still block at every level. Requires a device lock."
            )
        )
    }
}
