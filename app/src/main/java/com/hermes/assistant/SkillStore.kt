package com.hermes.assistant

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** R: a Vyom-made skill playbook (name + goal + researched steps). */
internal data class SkillPlaybook(
    val name: String,
    val goal: String,
    val steps: String,
    val createdAt: Long
)

/**
 * R: on-device playbook store (filesDir/vyom-skills.json). Vyom creates
 * skills by researching a goal and saving the steps; running a skill
 * hands the playbook to the brain, which executes it with its tools.
 * Remote catalogues (NVIDIA NIM, Hugging Face) are used, not installed.
 */
internal object SkillStore {

    private fun file(context: Context): File = File(context.filesDir, "vyom-skills.json")

    fun load(context: Context): List<SkillPlaybook> {
        val f = file(context)
        if (!f.exists()) return emptyList()
        return parse(runCatching { f.readText() }.getOrNull())
    }

    fun save(context: Context, playbook: SkillPlaybook): List<SkillPlaybook> {
        val all = load(context).filter { !it.name.equals(playbook.name, ignoreCase = true) } + playbook
        try {
            file(context).writeText(serialize(all))
        } catch (_: Exception) {
            // Best effort: caller still reports the in-memory playbook.
        }
        return all
    }

    fun find(context: Context, query: String): SkillPlaybook? = findIn(load(context), query)

    fun parse(jsonText: String?): List<SkillPlaybook> {
        if (jsonText.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(jsonText)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                SkillPlaybook(
                    o.optString("name"), o.optString("goal"), o.optString("steps"),
                    o.optLong("createdAt", 0)
                )
            }.filter { it.name.isNotBlank() }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun serialize(items: List<SkillPlaybook>): String {
        val arr = JSONArray()
        items.forEach {
            arr.put(
                JSONObject().put("name", it.name).put("goal", it.goal)
                    .put("steps", it.steps).put("createdAt", it.createdAt)
            )
        }
        return arr.toString()
    }

    fun findIn(items: List<SkillPlaybook>, query: String): SkillPlaybook? {
        val q = query.trim().lowercase()
        if (q.isBlank()) return null
        return items.firstOrNull { it.name.lowercase() == q }
            ?: items.firstOrNull { q in it.name.lowercase() }
    }
}
