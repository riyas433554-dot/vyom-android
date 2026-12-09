package com.hermes.assistant

import org.json.JSONObject

internal data class VyomAutopolisTask(
    val id: String,
    val title: String,
    val description: String,
    val status: String,
    val priority: String,
    val deliverableType: String,
    val companyId: String,
    val teamId: String,
    val companyName: String,
    val teamName: String,
    val createdAt: String,
    val updatedAt: String,
    val progress: Int = 0,
    val lastProgress: Int = 0,
    val vyomAttempts: Int = 0
)

/** Strict read-only parser for the current Autopolis bridge backlog response. */
internal object VyomAutopolisTaskParser {
    private const val MAX_TASKS = 50
    private val TASK_ID_PATTERN = Regex("^[1-9][0-9]{0,18}$")
    private val PRIORITIES = setOf("low", "medium", "high", "critical")

    fun parse(payload: JSONObject): List<VyomAutopolisTask> {
        val rows = payload.optJSONArray("tasks")
            ?: throw IllegalStateException("Autopolis bridge response omitted the tasks array.")
        require(rows.length() <= MAX_TASKS) { "Autopolis bridge returned more tasks than its documented page limit." }
        return buildList {
            for (index in 0 until rows.length()) {
                val row = rows.optJSONObject(index)
                    ?: throw IllegalArgumentException("Autopolis task row $index is not an object.")
                val id = row.optString("id").trim()
                require(TASK_ID_PATTERN.matches(id)) { "Autopolis task row $index has an invalid source ID." }
                val title = row.optString("title").trim()
                require(title.isNotEmpty() && title.length <= 500) {
                    "Autopolis task $id has an invalid title."
                }
                val description = row.optString("description").take(12_000)
                val status = row.optString("status").trim().lowercase()
                require(status.isNotEmpty() && status.length <= 40) {
                    "Autopolis task $id has an invalid status."
                }
                if (status in TERMINAL_STATUSES) continue
                val priority = row.optString("priority").trim().lowercase()
                    .takeIf { it in PRIORITIES } ?: "medium"
                val deliverableType = row.optString("deliverable_type").trim().lowercase()
                    .takeIf { it.isNotEmpty() && it.length <= 40 } ?: "other"
                add(
                    VyomAutopolisTask(
                        id = id,
                        title = title,
                        description = description,
                        status = status,
                        priority = priority,
                        deliverableType = deliverableType,
                        companyId = row.optString("company_id").trim().take(80),
                        teamId = row.optString("team_id").trim().take(80),
                        companyName = row.optString("company_name").trim().take(120),
                        teamName = row.optString("team_name").trim().take(120),
                        createdAt = row.optString("created_at").trim().take(64),
                        updatedAt = row.optString("updated_at").trim().take(64),
                        progress = row.optInt("progress", 0).coerceIn(0, 100),
                        lastProgress = row.optInt("vyom_last_progress", 0).coerceIn(0, 100),
                        vyomAttempts = row.optInt("vyom_attempts", 0).coerceAtLeast(0)
                    )
                )
            }
        }
    }

    private val TERMINAL_STATUSES = setOf("completed", "cancelled")
}
