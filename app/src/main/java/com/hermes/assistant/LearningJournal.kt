package com.hermes.assistant

import android.content.Context
import org.json.JSONObject
import java.io.File

/**
 * X23: khaali waqt me Vyom ne kya seekha — iska record.
 * Owner isey Home > Learned page par dekh sakta hai (topic, source, summary, samay).
 */
internal object LearningJournal {
    private fun file(ctx: Context) = File(ctx.filesDir, "learned.jsonl")
    private const val MAX_ENTRIES = 200

    data class Entry(val timeMs: Long, val topic: String, val source: String, val summary: String)

    @Synchronized
    fun add(ctx: Context, topic: String, source: String, summary: String) {
        if (topic.isBlank() || summary.isBlank()) return
        runCatching {
            val f = file(ctx)
            val row = JSONObject()
                .put("t", System.currentTimeMillis())
                .put("topic", topic.take(160))
                .put("source", source.take(300))
                .put("summary", summary.take(900))
                .toString()
            f.appendText(row + "\n")
            val all = f.readLines()
            if (all.size > MAX_ENTRIES) f.writeText(all.takeLast(MAX_ENTRIES).joinToString("\n") + "\n")
        }
    }

    @Synchronized
    fun read(ctx: Context): List<Entry> {
        val f = file(ctx)
        if (!f.exists()) return emptyList()
        return runCatching {
            f.readLines().mapNotNull { line ->
                runCatching {
                    val o = JSONObject(line)
                    Entry(o.optLong("t"), o.optString("topic"), o.optString("source"), o.optString("summary"))
                }.getOrNull()
            }.filter { it.topic.isNotBlank() && it.summary.isNotBlank() }.reversed()
        }.getOrDefault(emptyList())
    }
}
