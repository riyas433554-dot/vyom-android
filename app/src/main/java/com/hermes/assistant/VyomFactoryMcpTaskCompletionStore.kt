package com.hermes.assistant

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/** Durable success ledger; unchanged issue revisions are never auto-executed twice. */
internal class VyomFactoryMcpTaskCompletionStore internal constructor(
    private val prefs: SharedPreferences
) {
    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    )

    data class Completion(
        val issueNumber: Int,
        val sourceId: String,
        val idempotencyKey: String,
        val updatedAt: String,
        val completedAtEpochMs: Long
    )

    fun isCompleted(task: VyomFactoryGitHubClient.Task): Boolean = synchronized(LOCK) {
        val identity = identityOf(task)
        readAll().any { it.sameTaskRevision(identity) }
    }

    /** Idempotent durable write. Returns false only when the exact revision was already recorded. */
    fun markCompleted(task: VyomFactoryGitHubClient.Task, completedAtEpochMs: Long): Boolean =
        synchronized(LOCK) {
            require(completedAtEpochMs > 0L)
            val identity = identityOf(task)
            val current = readAll().toMutableList()
            if (current.any { it.sameTaskRevision(identity) }) return@synchronized false
            check(current.size < MAX_ENTRIES) {
                "MCP completion ledger is full; refusing to discard deduplication history"
            }
            current += identity.copy(completedAtEpochMs = completedAtEpochMs)
            persist(current)
            true
        }

    private fun identityOf(task: VyomFactoryGitHubClient.Task): Completion {
        require(task.number > 0)
        val sourceId = task.metadata.sourceId
        val idempotencyKey = task.metadata.idempotencyKey
        require(sourceId.isNotBlank() && sourceId.length <= 160)
        require(idempotencyKey.isNotBlank() && idempotencyKey.length <= 160)
        require(task.updatedAt.isNotBlank() && task.updatedAt.length <= 80)
        return Completion(task.number, sourceId, idempotencyKey, task.updatedAt, 1L)
    }

    private fun Completion.sameTaskRevision(other: Completion): Boolean =
        issueNumber == other.issueNumber &&
            sourceId == other.sourceId &&
            idempotencyKey == other.idempotencyKey &&
            updatedAt == other.updatedAt

    private fun readAll(): List<Completion> {
        val raw = prefs.getString(KEY_COMPLETED, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            require(array.length() <= MAX_ENTRIES)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.getJSONObject(index)
                    val entry = Completion(
                        issueNumber = item.getInt("issue_number"),
                        sourceId = item.getString("source_id"),
                        idempotencyKey = item.getString("idempotency_key"),
                        updatedAt = item.getString("updated_at"),
                        completedAtEpochMs = item.getLong("completed_at")
                    )
                    require(entry.issueNumber > 0 && entry.sourceId.isNotBlank() &&
                        entry.sourceId.length <= 160 && entry.idempotencyKey.isNotBlank() &&
                        entry.idempotencyKey.length <= 160 && entry.updatedAt.isNotBlank() &&
                        entry.updatedAt.length <= 80 && entry.completedAtEpochMs > 0)
                    require(none { it.sameTaskRevision(entry) }) { "Duplicate MCP completion entry" }
                    add(entry)
                }
            }
        } catch (error: Exception) {
            throw IllegalStateException("MCP completion ledger is unreadable; refusing automatic dispatch", error)
        }
    }

    private fun persist(entries: List<Completion>) {
        val array = JSONArray()
        entries.forEach { entry ->
            array.put(JSONObject()
                .put("issue_number", entry.issueNumber)
                .put("source_id", entry.sourceId)
                .put("idempotency_key", entry.idempotencyKey)
                .put("updated_at", entry.updatedAt)
                .put("completed_at", entry.completedAtEpochMs))
        }
        check(prefs.edit().putString(KEY_COMPLETED, array.toString()).commit()) {
            "MCP completion ledger could not be persisted"
        }
    }

    companion object {
        private const val PREFS = "vyom_factory_mcp_task_completions"
        private const val KEY_COMPLETED = "completed_mcp_tasks_v1"
        private const val MAX_ENTRIES = 2_000
        private val LOCK = Any()
    }
}
