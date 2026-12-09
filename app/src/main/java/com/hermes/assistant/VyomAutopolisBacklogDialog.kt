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
        add("PROGRESS ${task.progress}%")
        if (task.lastProgress > task.progress) add("LAST ATTEMPT ${task.lastProgress}%")
        add("VYOM ATTEMPTS ${task.vyomAttempts}/5")
        if (task.companyName.isNotBlank()) add(if (task.companyId.isNotBlank()) "${task.companyName} [${task.companyId}]" else task.companyName)
        else if (task.companyId.isNotBlank()) add(task.companyId)
        if (task.teamName.isNotBlank()) add(if (task.teamId.isNotBlank()) "${task.teamName} [${task.teamId}]" else task.teamName)
        else if (task.teamId.isNotBlank()) add(task.teamId)
    }.joinToString("  ·  ")

    fun backlogSummary(mission: JSONObject?, loadedCount: Int): String {
        val scanned = (mission?.optInt("backlog_count", loadedCount) ?: loadedCount).coerceAtLeast(0)
        val total = (mission?.optInt("backlog_total", scanned) ?: scanned).coerceAtLeast(scanned)
        val pages = (mission?.optInt("backlog_pages", 1) ?: 1).coerceAtLeast(1)
        val truncated = mission?.optBoolean("backlog_truncated", false) ?: false
        val limitWarning = if (truncated) "  ·  SCAN LIMIT REACHED — REMAINING TASKS NOT YET SCANNED" else ""
        return "HERMES SCANNED $scanned/$total NONTERMINAL TASKS  ·  $pages PAGE(S)$limitWarning"
    }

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
            val scopeCreated = mission?.optInt("scope_tasks_created", 0) ?: 0
            val scopeExisting = mission?.optInt("scope_tasks_existing", 0) ?: 0
            val scopeError = mission?.optString("scope_task_generation_error")?.takeIf { !it.isNullOrBlank() }
            text = "MISSION: ${missionStatus.uppercase()}  ·  COMPLETED: $completed  ·  ACTIVE TASK: ${if (currentTask > 0) "#$currentTask" else "NONE"}\nSCOPE TASKS: $scopeCreated CREATED  ·  $scopeExisting ALREADY QUEUED\n${VyomAutopolisBacklogPresentation.backlogSummary(mission, tasks.size)}\nREAD-ONLY BACKLOG PAGE  ·  ${tasks.size} SOURCE TASK${if (tasks.size == 1) "" else "S"}  ·  UNSUPPORTED TYPES: $unsupported" +
                (scopeError?.let { "\nTASK GENERATION BLOCKER: $it" } ?: "") +
                "\nCode changes are delivered as draft PRs; Vyom does not merge or deploy them automatically. Check Inbox for missing server credentials or unsupported deliverable adapters."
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

        mission?.optJSONObject("audit")?.let { audit ->
            val expected = audit.optJSONObject("expected")
            val actual = audit.optJSONObject("actual")
            val companies = actual?.optJSONObject("companies")
            val roles = actual?.optJSONObject("role_templates")
            val fleet = actual?.optJSONObject("fleet_memberships")
            val academy = actual?.optJSONObject("academy")
            val staffing = actual?.optJSONObject("staffing")
            content.addView(TextView(activity).apply {
                text = "MASTER-SCOPE AUDIT\\n" +
                    "BUILDINGS: ${actual?.optJSONObject("buildings")?.optInt("total", 0) ?: 0}/${expected?.optInt("buildings", 51) ?: 51}  ·  " +
                    "ACTIVE COMPANIES: ${companies?.optInt("active_scope", 0) ?: 0}/${expected?.optInt("active_companies", 37) ?: 37}  ·  " +
                    "AGENTS: ${actual?.optJSONObject("agents")?.optInt("total", 0) ?: 0}/${expected?.optInt("agents", 2054) ?: 2054}\\n" +
                    "ROLE TEMPLATES: ${roles?.optInt("total", 0) ?: 0}  ·  MISSING SOURCE KEYS: ${roles?.optInt("missing_source_agent_key", 0) ?: 0}  ·  " +
                    "MISSING FLEET ROLES: ${fleet?.optInt("missing_role_template", 0) ?: 0}  ·  RESERVE: ${fleet?.optInt("reserve_candidates", 0) ?: 0}/${expected?.optInt("reserve_seats", 520) ?: 520}\\n" +
                    "ACADEMY CYCLES: ${academy?.optInt("cycles", 0) ?: 0}/${expected?.optInt("academy_cycles", 2000) ?: 2000}  ·  " +
                    "COMPLETED: ${academy?.optInt("completed", 0) ?: 0}  ·  " +
                    "COMPANY SEATS: ${staffing?.optInt("active_company_memberships", 0) ?: 0}/${expected?.optInt("company_seats", 1480) ?: 1480}"
                textSize = 12f
                setTextColor(Color.CYAN)
                setPadding(0, 4, 0, 12)
            })
            val findings = audit.optJSONArray("findings")
            if (findings != null) {
                for (index in 0 until minOf(findings.length(), 12)) {
                    val finding = findings.optJSONObject(index) ?: continue
                    content.addView(TextView(activity).apply {
                        val severity = finding.optString("severity", "info").uppercase()
                        val gap = finding.optInt("gap", 0)
                        text = "$severity  ·  ${finding.optString("title", finding.optString("key"))}  ·  GAP $gap\\n${finding.optString("summary")}"
                        textSize = 11f
                        setTextColor(Color.LTGRAY)
                        setPadding(0, 4, 0, 10)
                    })
                }
            }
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
