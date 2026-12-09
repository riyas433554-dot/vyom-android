package com.hermes.assistant

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject

/** Read-only view of the original Autopolis backlog. No task mutation actions are exposed. */
internal object VyomAutopolisBacklogPresentation {
    fun metadata(task: VyomAutopolisTask): String = buildList {
        add("SOURCE TASK #${task.id}")
        add(task.status.uppercase())
        add("PRIORITY ${task.priority.uppercase()}")
        add(task.deliverableType.uppercase())
        if (task.companyName.isNotBlank()) add(if (task.companyId.isNotBlank()) "${task.companyName} [${task.companyId}]" else task.companyName)
        else if (task.companyId.isNotBlank()) add(task.companyId)
        if (task.teamName.isNotBlank()) add(if (task.teamId.isNotBlank()) "${task.teamName} [${task.teamId}]" else task.teamName)
        else if (task.teamId.isNotBlank()) add(task.teamId)
    }.joinToString("  ·  ")

    fun description(task: VyomAutopolisTask, maxChars: Int = 900): String {
        require(maxChars in 1..4_000)
        val value = task.description.trim().ifBlank { "No description supplied by Autopolis." }
        return if (value.length <= maxChars) value else value.take(maxChars - 1).trimEnd() + "…"
    }
}

internal class VyomAutopolisBacklogDialog(private val activity: Activity) {
    fun show(tasks: List<VyomAutopolisTask>, mission: JSONObject? = null) {
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(18, 12, 18, 12)
        }
        val scroll = ScrollView(activity).apply {
            addView(content, ViewGroup.LayoutParams(-1, -2))
        }
        content.addView(TextView(activity).apply {
            val missionStatus = mission?.optString("status")?.takeIf { it.isNotBlank() } ?: "STATUS UNAVAILABLE"
            val completed = mission?.optInt("completed_count", 0) ?: 0
            val currentTask = mission?.optInt("current_task_id", 0) ?: 0
            val unsupported = mission?.optJSONArray("unsupported_tasks")?.length() ?: 0
            text = "MISSION: ${missionStatus.uppercase()}  ·  COMPLETED: $completed  ·  ACTIVE TASK: ${if (currentTask > 0) "#$currentTask" else "NONE"}\nREAD-ONLY BACKLOG  ·  ${tasks.size} SOURCE TASK${if (tasks.size == 1) "" else "S"}  ·  UNSUPPORTED TYPES: $unsupported\nCode changes are delivered as draft PRs; Vyom does not merge or deploy them automatically. Check Inbox for missing server credentials or unsupported deliverable adapters."
            textSize = 12f
            setTextColor(Color.CYAN)
            setPadding(0, 0, 0, 16)
        })
        if (tasks.isEmpty()) {
            content.addView(TextView(activity).apply {
                text = "No unfinished Autopolis tasks were returned by the current backlog page."
                textSize = 14f
                setTextColor(Color.WHITE)
                setPadding(0, 8, 0, 16)
            })
        }
        tasks.forEach { task ->
            val card = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(12, 12, 12, 12)
                setBackgroundColor(Color.rgb(28, 34, 44))
            }
            card.addView(TextView(activity).apply {
                text = task.title
                textSize = 15f
                setTextColor(Color.WHITE)
            })
            card.addView(TextView(activity).apply {
                text = VyomAutopolisBacklogPresentation.metadata(task)
                textSize = 10f
                setTextColor(Color.CYAN)
                setPadding(0, 6, 0, 8)
            })
            card.addView(TextView(activity).apply {
                text = VyomAutopolisBacklogPresentation.description(task)
                textSize = 12f
                setTextColor(Color.LTGRAY)
            })
            val params = LinearLayout.LayoutParams(-1, -2)
            params.bottomMargin = 12
            content.addView(card, params)
        }
        AlertDialog.Builder(activity)
            .setTitle("AUTOPOLIS BACKLOG")
            .setView(scroll)
            .setPositiveButton("OPEN INBOX") { _, _ -> VyomInboxDialog(activity).show() }
            .setNegativeButton("CLOSE", null)
            .show()
    }
}
