package com.hermes.assistant

import org.json.JSONArray
import org.json.JSONObject

/** Strict Android-side contract for the existing Hermes → Autopolis mission bridge. */
internal object AutopolisMissionApiContract {
    private const val MAX_LIMIT = 500
    private const val MAX_OFFSET = 5000

    fun tasksPath(limit: Int, offset: Int): String {
        require(limit in 1..MAX_LIMIT) { "Autopolis backlog limit must be between 1 and $MAX_LIMIT" }
        require(offset in 0..MAX_OFFSET) { "Autopolis backlog offset must be between 0 and $MAX_OFFSET" }
        return "/api/v1/autopolis/tasks?limit=$limit&offset=$offset"
    }

    fun missionFromResponse(response: JSONObject): JSONObject =
        response.optJSONObject("mission")
            ?: throw IllegalStateException("Autopolis mission response is missing its mission object")

    fun tasksFromResponse(response: JSONObject): List<JSONObject> {
        if (response.optString("source_of_truth") != "Autopolis") {
            throw IllegalStateException("Autopolis backlog response has an unexpected source of truth")
        }
        val tasks = response.optJSONArray("tasks")
            ?: throw IllegalStateException("Autopolis backlog response is missing its tasks array")
        if (tasks.length() > MAX_LIMIT) {
            throw IllegalStateException("Autopolis backlog response exceeded the page limit")
        }
        return buildList {
            for (index in 0 until tasks.length()) {
                val task = tasks.optJSONObject(index)
                    ?: throw IllegalStateException("Autopolis backlog contains an invalid task at index $index")
                if (task.optInt("id", -1) <= 0 || task.optString("status").isBlank()) {
                    throw IllegalStateException("Autopolis backlog contains an incomplete task at index $index")
                }
                add(task)
            }
        }
    }

    fun nextOffset(response: JSONObject): Int? {
        if (!response.has("next_offset") || response.isNull("next_offset")) return null
        val offset = response.optInt("next_offset", -1)
        if (offset !in 0..MAX_OFFSET) {
            throw IllegalStateException("Autopolis backlog returned an invalid next offset")
        }
        return offset
    }
}
