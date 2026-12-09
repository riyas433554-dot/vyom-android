package com.hermes.assistant

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Local human-in-the-loop inbox. It stores request metadata only; secret values
 * must be entered in their destination's secure settings and are never accepted here.
 */
internal object VyomInboxSecretValuePolicy {
    private val patterns = listOf(
        Regex("(?i)\\b(?:nvapi-[A-Za-z0-9_-]{16,}|sk-[A-Za-z0-9_-]{16,}|sk_(?:live|test)_[A-Za-z0-9]{16,}|gh[pousr]_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,}|xox[baprs]-[A-Za-z0-9-]{20,}|AIza[A-Za-z0-9_-]{30,}|AKIA[A-Z0-9]{16})"),
        Regex("(?i)\\bBearer\\s+[A-Za-z0-9._~+/-]{20,}"),
        Regex("-----BEGIN (?:RSA |EC |OPENSSH )?PRIVATE KEY-----"),
        Regex("\\b\\d{13,19}\\b")
    )

    fun containsSecretValue(text: String): Boolean = patterns.any { it.containsMatchIn(text) }
}

internal class VyomInboxStore(private val prefs: SharedPreferences) {
    enum class Category { SECRET, PERMISSION, CONFIGURATION, REPOSITORY, DECISION, CLARIFICATION }
    enum class Status { OPEN, RESOLVED, DISMISSED }

    data class Draft(
        val category: Category,
        val title: String,
        val details: String,
        val destination: String,
        val source: String,
        val dedupeKey: String,
        val configKey: String? = null
    )

    data class Request(
        val id: String,
        val category: Category,
        val title: String,
        val details: String,
        val destination: String,
        val source: String,
        val dedupeKey: String,
        val configKey: String?,
        val status: Status,
        val createdAtMs: Long,
        val updatedAtMs: Long
    )

    data class AddResult(val request: Request, val created: Boolean)

    @Synchronized
    fun add(draft: Draft, nowMs: Long = System.currentTimeMillis()): AddResult {
        validate(draft)
        require(nowMs > 0) { "Invalid inbox timestamp" }
        val current = readAll().toMutableList()
        current.firstOrNull { it.status == Status.OPEN && it.dedupeKey == draft.dedupeKey }?.let {
            return AddResult(it, created = false)
        }
        val request = Request(
            id = UUID.randomUUID().toString(),
            category = draft.category,
            title = draft.title.trim(),
            details = draft.details.trim(),
            destination = draft.destination.trim(),
            source = draft.source.trim(),
            dedupeKey = draft.dedupeKey.trim(),
            configKey = draft.configKey?.trim()?.takeIf { it.isNotEmpty() },
            status = Status.OPEN,
            createdAtMs = nowMs,
            updatedAtMs = nowMs
        )
        current.add(0, request)
        while (current.size > MAX_ITEMS) {
            val removable = current.indexOfLast { it.status != Status.OPEN }
            if (removable < 0) throw IllegalStateException("Inbox is full of open requests; resolve an item before adding another.")
            current.removeAt(removable)
        }
        persist(current)
        return AddResult(request, created = true)
    }

    @Synchronized
    fun all(): List<Request> = readAll()

    @Synchronized
    fun open(): List<Request> = readAll().filter { it.status == Status.OPEN }

    @Synchronized
    fun resolve(id: String, nowMs: Long = System.currentTimeMillis()): Boolean =
        updateStatus(id, Status.RESOLVED, nowMs)

    @Synchronized
    fun dismiss(id: String, nowMs: Long = System.currentTimeMillis()): Boolean =
        updateStatus(id, Status.DISMISSED, nowMs)

    private fun updateStatus(id: String, status: Status, nowMs: Long): Boolean {
        require(ID_PATTERN.matches(id)) { "Invalid inbox request ID" }
        require(nowMs > 0) { "Invalid inbox timestamp" }
        val current = readAll().toMutableList()
        val index = current.indexOfFirst { it.id == id }
        if (index < 0 || current[index].status != Status.OPEN) return false
        current[index] = current[index].copy(status = status, updatedAtMs = nowMs)
        persist(current)
        return true
    }

    private fun validate(draft: Draft) {
        require(draft.title.trim().length in 1..120) { "Inbox title must contain 1–120 characters" }
        require(draft.details.trim().length in 1..1_500) { "Inbox details must contain 1–1,500 characters" }
        require(draft.destination.trim().length in 1..180) { "Inbox destination must contain 1–180 characters" }
        require(draft.source.trim().length in 1..80) { "Inbox source must contain 1–80 characters" }
        require(draft.dedupeKey.trim().length in 1..180) { "Inbox dedupe key must contain 1–180 characters" }
        require(draft.configKey == null || (
            CONFIG_KEY_PATTERN.matches(draft.configKey.trim()) &&
                !VyomInboxSecretValuePolicy.containsSecretValue(draft.configKey)
        )) {
            "Config key must be an environment-variable name, not a secret value"
        }
        val safeText = listOf(draft.title, draft.details, draft.destination, draft.source, draft.dedupeKey)
        require(safeText.none(VyomInboxSecretValuePolicy::containsSecretValue)) {
            "Sensitive values cannot be stored in the Vyom Inbox. Store only the request and destination."
        }
    }

    private fun readAll(): List<Request> {
        val raw = prefs.getString(KEY_ITEMS, null) ?: return emptyList()
        if (raw.length !in 2..MAX_SERIALIZED_CHARS) {
            throw IllegalStateException("Inbox data is outside the allowed size; refusing to overwrite it.")
        }
        return try {
            val array = JSONArray(raw)
            require(array.length() <= MAX_ITEMS) { "Inbox item count exceeds the allowed limit." }
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.optJSONObject(index)
                        ?: throw IllegalStateException("Inbox item $index is invalid.")
                    val request = decode(item)
                    add(request)
                }
            }.also { items ->
                require(items.map { it.id }.distinct().size == items.size) { "Inbox contains duplicate IDs." }
                require(items.groupBy { it.dedupeKey }.values.all { group ->
                    group.count { it.status == Status.OPEN } <= 1
                }) { "Inbox contains duplicate open requests." }
            }
        } catch (error: Exception) {
            throw IllegalStateException("Inbox data is unreadable; refusing to overwrite it.", error)
        }
    }

    private fun decode(item: JSONObject): Request {
        val id = item.getString("id")
        val category = Category.valueOf(item.getString("category"))
        val status = Status.valueOf(item.getString("status"))
        val configKey = item.optString("config_key").takeIf { it.isNotBlank() }
        val request = Request(
            id = id,
            category = category,
            title = item.getString("title"),
            details = item.getString("details"),
            destination = item.getString("destination"),
            source = item.getString("source"),
            dedupeKey = item.getString("dedupe_key"),
            configKey = configKey,
            status = status,
            createdAtMs = item.getLong("created_at_ms"),
            updatedAtMs = item.getLong("updated_at_ms")
        )
        require(ID_PATTERN.matches(request.id))
        require(request.title.length in 1..120 && request.details.length in 1..1_500)
        require(request.destination.length in 1..180 && request.source.length in 1..80)
        require(request.dedupeKey.length in 1..180)
        require(request.configKey == null || (
            CONFIG_KEY_PATTERN.matches(request.configKey) &&
                !VyomInboxSecretValuePolicy.containsSecretValue(request.configKey)
        ))
        require(request.createdAtMs > 0 && request.updatedAtMs >= request.createdAtMs)
        require(listOf(request.title, request.details, request.destination, request.source, request.dedupeKey)
            .none(VyomInboxSecretValuePolicy::containsSecretValue))
        return request
    }

    private fun persist(items: List<Request>) {
        val array = JSONArray()
        items.forEach { request ->
            array.put(JSONObject()
                .put("id", request.id)
                .put("category", request.category.name)
                .put("title", request.title)
                .put("details", request.details)
                .put("destination", request.destination)
                .put("source", request.source)
                .put("dedupe_key", request.dedupeKey)
                .put("config_key", request.configKey ?: "")
                .put("status", request.status.name)
                .put("created_at_ms", request.createdAtMs)
                .put("updated_at_ms", request.updatedAtMs))
        }
        check(prefs.edit().putString(KEY_ITEMS, array.toString()).commit()) {
            "Inbox request could not be saved."
        }
    }

    companion object {
        private const val PREFS = "vyom_inbox"
        private const val KEY_ITEMS = "requests_v1"
        private const val MAX_ITEMS = 100
        private const val MAX_SERIALIZED_CHARS = 256_000
        private val ID_PATTERN = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[1-8][0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$")
        private val CONFIG_KEY_PATTERN = Regex("^[A-Z][A-Z0-9_]{1,79}$")

        fun from(context: Context): VyomInboxStore =
            VyomInboxStore(context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE))
    }
}
