package com.hermes.assistant

/**
 * M: deep-research planner. Pure Kotlin — the angle list is unit-tested.
 *
 * Owner requirement: "jad se research" — one shallow query is not enough.
 * Each topic is attacked from five angles (overview, latest, market/price,
 * suppliers/players, risks/comparison) and [DeepResearcher] runs every
 * angle through the existing bounded [WebReader] (DuckDuckGo HTML + page
 * extracts, Wikipedia fallback) into one source-carrying report.
 */
internal object DeepResearchPlanner {

    data class Angle(val label: String, val query: String)

    fun angles(topicRaw: String): List<Angle> {
        val topic = topicRaw.trim().trimEnd('.')
        if (topic.isBlank()) return emptyList()
        return listOf(
            Angle("overview", topic),
            Angle("latest", "$topic latest news 2026"),
            Angle("market and price", "$topic price market demand India"),
            Angle("suppliers and players", "$topic manufacturers suppliers companies list"),
            Angle("risks and comparison", "$topic risks challenges comparison alternatives")
        )
    }
}

/** Executes the planner. Blocking IO — call from a background thread only. */
internal object DeepResearcher {

    private const val PER_ANGLE_CHARS = 1200
    private const val TOTAL_CHARS = 6000

    fun run(topic: String): String {
        val angles = DeepResearchPlanner.angles(topic)
        if (angles.isEmpty()) return "Topic empty hai - research ke liye ek topic do."
        val out = StringBuilder()
        out.append("DEEP RESEARCH: ").append(topic.trim()).append("\n")
            .append("Har angle ke sources usi ke neeche diye hain. Apne summary me source URLs cite karna.\n")
        for (angle in angles) {
            if (out.length > TOTAL_CHARS) {
                out.append("\n[char limit - baaki angles skip]\n")
                break
            }
            val text = runCatching { WebReader.read(angle.query) }
                .getOrElse { "angle fetch failed (${it.message ?: it.javaClass.simpleName})" }
            out.append("\n--- ").append(angle.label).append(" · ").append(angle.query).append(" ---\n")
                .append(text.take(PER_ANGLE_CHARS)).append("\n")
        }
        return out.toString().take(TOTAL_CHARS + 512)
    }

    /** X23: chat grounding ke liye tez research — pehle 2 angles (overview + latest) hi. */
    fun runQuick(topic: String): String {
        val angles = DeepResearchPlanner.angles(topic).take(2)
        if (angles.isEmpty()) return ""
        val out = StringBuilder()
        for (angle in angles) {
            val text = runCatching { WebReader.read(angle.query) }.getOrDefault("")
            if (text.isNotBlank()) {
                out.append("--- ").append(angle.label).append(" · ").append(angle.query).append(" ---\n")
                    .append(text.take(PER_ANGLE_CHARS)).append("\n")
            }
            if (out.length > 3200) break
        }
        return out.toString().take(3400)
    }
}
