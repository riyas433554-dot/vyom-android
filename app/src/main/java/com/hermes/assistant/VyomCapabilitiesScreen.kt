package com.hermes.assistant

import android.app.Activity
import android.graphics.Typeface
import android.widget.TextView

/**
 * Capability list screen: what Vyom can do now vs what is planned. Grouping is
 * delegated to [VyomCapabilityGroups] so tests can assert the truthful
 * integrated/planned split without touching Android UI.
 */
internal object VyomCapabilityGroups {
    fun byStatus(): Map<VyomCapabilityCatalog.Status, List<VyomCapabilityCatalog.Entry>> =
        VyomCapabilityCatalog.entries.groupBy { it.status }

    fun count(status: VyomCapabilityCatalog.Status): Int =
        VyomCapabilityCatalog.entries.count { it.status == status }

    /** Section headers shown on screen; never claim a planned item works. */
    fun sections(): List<Pair<String, List<VyomCapabilityCatalog.Entry>>> {
        val grouped = byStatus()
        return listOf(
            VyomCapabilityCatalog.Status.INTEGRATED to "INTEGRATED · NOT FULLY END-TO-END VERIFIED",
            VyomCapabilityCatalog.Status.PLANNED to "PLANNED · NOT INSTALLED",
            VyomCapabilityCatalog.Status.REVIEW_REQUIRED to "REVIEW REQUIRED · DO NOT INSTALL",
            VyomCapabilityCatalog.Status.REFERENCE_ONLY to "REFERENCE ONLY · NOT A RUNTIME"
        ).map { (status, header) -> header to grouped[status].orEmpty() }
    }
}

internal class VyomCapabilitiesScreen(
    private val activity: Activity,
    private val onNavigate: (String) -> Unit
) {
    private lateinit var frame: VyomScreenFrame

    fun show() {
        frame = VyomScreenFrame(
            activity,
            "CAPABILITIES",
            "WHAT VYOM CAN DO NOW · WHAT IS PLANNED",
            VyomDesignSpec.VIOLET
        )

        frame.addToBody(frame.sectionLabel("WORKING NOW · CORE"))
        val core = frame.card(120)
        CORE_NOW.forEach { line ->
            core.addView(TextView(activity).apply {
                text = "• $line"
                textSize = 12f
                setTextColor(VyomDesignSpec.TEXT_PRIMARY)
                setPadding(0, frame.dp(4), 0, frame.dp(4))
            })
        }
        frame.addToBody(core)
        frame.addToBody(frame.note(
            "Everything above runs inside this app. Device actions still pass the deterministic " +
                "safety gate and STOP CONTROL regardless of autonomy level."
        ))

        VyomCapabilityGroups.sections().forEach { (header, entries) ->
            if (entries.isEmpty()) return@forEach
            frame.addToBody(frame.sectionLabel("$header · ${entries.size}"))
            entries.forEach { entry ->
                val card = frame.card(statusStroke(entry.status))
                card.addView(TextView(activity).apply {
                    text = entry.name
                    textSize = 13f
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    setTextColor(VyomDesignSpec.TEXT_PRIMARY)
                })
                card.addView(TextView(activity).apply {
                    text = entry.summary
                    textSize = 11f
                    setTextColor(VyomDesignSpec.TEXT_SECONDARY)
                    setPadding(0, frame.dp(4), 0, 0)
                })
                card.addView(TextView(activity).apply {
                    text = "${entry.category} · ${entry.source}"
                    textSize = 9f
                    typeface = Typeface.MONOSPACE
                    setTextColor(statusAccent(entry.status))
                    setPadding(0, frame.dp(6), 0, 0)
                })
                frame.addToBody(card)
            }
        }

        frame.addToBody(frame.sectionLabel("NAVIGATE"))
        frame.addToBody(buttonRow(
            "SKILLS" to { frame.dialog.dismiss(); onNavigate("skills") },
            "MEMORY" to { frame.dialog.dismiss(); onNavigate("memory") },
            "HOME" to { frame.dialog.dismiss(); onNavigate("home") }
        ))
        frame.show()
    }

    private fun statusStroke(status: VyomCapabilityCatalog.Status): Int = when (status) {
        VyomCapabilityCatalog.Status.INTEGRATED -> 140
        VyomCapabilityCatalog.Status.PLANNED -> 70
        VyomCapabilityCatalog.Status.REVIEW_REQUIRED -> 110
        VyomCapabilityCatalog.Status.REFERENCE_ONLY -> 55
    }

    private fun statusAccent(status: VyomCapabilityCatalog.Status): Int = when (status) {
        VyomCapabilityCatalog.Status.INTEGRATED -> VyomDesignSpec.GREEN
        VyomCapabilityCatalog.Status.PLANNED -> VyomDesignSpec.VIOLET
        VyomCapabilityCatalog.Status.REVIEW_REQUIRED -> VyomDesignSpec.AMBER
        VyomCapabilityCatalog.Status.REFERENCE_ONLY -> VyomDesignSpec.TEXT_SECONDARY
    }

    private fun buttonRow(vararg actions: Pair<String, () -> Unit>): android.widget.LinearLayout =
        android.widget.LinearLayout(activity).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            actions.forEach { (label, action) ->
                addView(android.widget.Button(activity).apply {
                    text = label
                    VyomTheme.stylePill(this, activity, "violet", "secondary")
                    setOnClickListener { action() }
                }, android.widget.LinearLayout.LayoutParams(0, frame.dp(44), 1f).apply {
                    marginEnd = frame.dp(6)
                })
            }
        }

    companion object {
        val CORE_NOW = listOf(
            "Chat with NVIDIA brain (Ultra text / Super VL vision) — direct API",
            "Strict command fast-path · planner scratchpad · verify_outcome",
            "Termux shell tool (output returned to brain) · web search + page reads",
            "GitHub public lookup + MCP coding agent (isolated branch writes)",
            "Private file read/write · encrypted memory (facts, preferences, abilities)",
            "Accessibility UI automation behind the Kotlin safety gate",
            "Device skills: open apps, volume, torch, settings panels"
        )
    }
}
