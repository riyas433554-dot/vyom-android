package com.hermes.assistant

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/** Durable attempt ledger; unchanged issue revisions are never auto-executed twice after a side effect starts. */
internal class VyomFactoryMcpTaskCompletionStore internal constructor(
    private val prefs: SharedPreferences
) {
    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    )

    enum class State { STARTED, COMPLETED }

    data class Completion(
        val issueNumber: Int,
        val sourceId: String,
        val idempotencyKey: String,
        val updatedAt: String,
        val completedAtEpochMs: Long,
        val state: State
    )

    fun isCompleted(task: VyomFactoryGitHubClient.Task): Boolean = synchronized(LOCK) {
        val identity = identityOf(task)
        readAll().any { it.sameTaskRevision(identity) && it.state == State.COMPLETED }
    }

    /** True for both in-flight/interrupted and completed revisions; STARTED is a no-replay fence. */
    fun isHandled(task: VyomFactoryGitHubClient.Task): Boolean = synchronized(LOCK) {
        val identity = identityOf(task)
        readAll().any { it.sameTaskRevision(identity) }
    }

    /** Persist before any remote side effect. A crash leaves a durable no-replay fence. */
    fun markStarted(task: VyomFactoryGitHubClient.Task, startedAtEpochMs: Long): Boolean =
        synchronized(LOCK) {
            require(startedAtEpochMs > 0L)
            val identity = identityOf(task)
            val current = readAll().toMutableList()
            if (current.any { it.sameTaskRevision(identity) }) return@synchronized false
            check(current.size < MAX_ENTRIES) {
                "MCP attempt ledger is full; refusing to discard deduplication history"
            }
            current += identity.copy(completedAtEpochMs = startedAtEpochMs, state = State.STARTED)
            persist(current)
            true
        }

    /** Converts a previously-started attempt to completed; duplicate completion is rejected. */
    fun markCompleted(task: VyomFactoryGitHubClient.Task, completedAtEpochMs: Long): Boolean =
        synchronized(LOCK) {
            require(completedAtEpochMs > 0L)
            val identity = identityOf(task)
            val current = readAll().toMutableList()
            val index = current.indexOfFirst { it.sameTaskRevision(identity) }
            if (index >= 0) {
                if (current[index].state == State.COMPLETED) return@synchronized false
                current[index] = current[index].copy(
                    completedAtEpochMs = completedAtEpochMs,
                    state = State.COMPLETED
                )
                persist(current)
                return@synchronized true
            }
            check(current.size < MAX_ENTRIES) {
                "MCP attempt ledger is full; refusing to discard deduplication history"
            }
            current += identity.copy(completedAtEpochMs = completedAtEpochMs, state = State.COMPLETED)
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
        return Completion(task.number, sourceId, idempotencyKey, task.updatedAt, 1L, State.STARTED)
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
                        completedAtEpochMs = item.getLong("completed_at"),
                        state = State.valueOf(item.getString("state"))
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
            throw IllegalStateException("MCP attempt ledger is unreadable; refusing automatic dispatch", error)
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
                .put("completed_at", entry.completedAtEpochMs)
                .put("state", entry.state.name))
        }
        check(prefs.edit().putString(KEY_COMPLETED, array.toString()).commit()) {
            "MCP attempt ledger could not be persisted"
        }
    }

    companion object {
        private const val PREFS = "vyom_factory_mcp_task_completions"
        private const val KEY_COMPLETED = "completed_mcp_tasks_v1"
        private const val MAX_ENTRIES = 2_000
        private val LOCK = Any()
    }
}
