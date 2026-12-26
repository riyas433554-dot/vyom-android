package com.hermes.assistant

import android.content.SharedPreferences

/**
 * R: Vyom's learning loop. Vyom studies a topic on the live web
 * (DeepResearcher: multi-angle search over books/news/trends/social
 * buzz), distills it into short memory facts + one human-behavior
 * note, and saves them into long-term memory (VyomMemoryStore) so
 * future answers carry real understanding of human nature and
 * everyday language - not just model defaults. Deliberate via the
 * learn_topic tool, or daily alongside the proactive report.
 */
internal object LearnEngine {

    /** Rotation of self-study topics when the owner does not pick one. */
    val ROTATION: List<String> = listOf(
        "how Indians express agreement, refusal and respect in everyday Hinglish chat replies",
        "common Hindi Hinglish phrases for asking help politely and saying no softly",
        "how people show emotions in text messages and emoji usage patterns in India",
        "Indian festivals family and friendship conversation topics people love",
        "how to give a thoughtful human-like opinion on movies food and daily life in India",
        "latest tech and AI news Indians discuss on social media this week",
        "what is trending on X Twitter in India today",
        "popular YouTube topics and creator trends in India this week",
        "how good hosts and friends keep a conversation going naturally",
        "everyday money farming and small business topics Indian families discuss",
        "Hinglish slang young Indians use in chats and what it means",
        "supportive phrases for a friend who is sad or stressed"
    )

    private const val PREF_ROTATION = "learn_rotation"

    fun nextTopic(prefs: SharedPreferences): String {
        val idx = prefs.getInt(PREF_ROTATION, 0)
        val topic = ROTATION[idx.mod(ROTATION.size)]
        prefs.edit().putInt(PREF_ROTATION, (idx + 1).mod(ROTATION.size)).apply()
        return topic
    }

    /** No-brain fallback: keep sentence-like lines from the research notes. */
    fun fallbackFacts(topic: String, notes: String): List<String> =
        notes.lines().map { it.trim() }
            .filter { it.length in 40..300 && ' ' in it && !it.startsWith("http") }
            .take(4)
            .map { "(seekha: $topic) $it" }

    /**
     * Distill research notes into memory facts. With a brain available,
     * ask it for FACT/BEHAVIOR lines in Hinglish; otherwise fall back
     * to trimmed note lines. Returns facts ready for addFacts().
     */
    fun distill(topic: String, notes: String, brain: NvidiaBrain?): List<String> {
        if (brain != null) {
            try {
                val instruction = "Tum Vyom ho - ek assistant jo insaanon ko samajhna seekh raha hai. " +
                    "Neeche ek topic par research notes hain. Permanent memory ke liye facts nikalo:\n" +
                    "- 5 FACT lines: chhote concrete facts jo future baaton me kaam aayenge (human behavior, language, trends, knowledge). Prefix \"FACT: \".\n" +
                    "- 1 BEHAVIOR line: is topic par insaan aam taur par kaise react karte ya bolte hain, taaki tum human nature samajh sako. Prefix \"BEHAVIOR: \".\n" +
                    "Sirf ye 6 lines do, koi extra baat nahi.\nTopic: $topic\nResearch:\n${notes.take(5000)}"
                val text = brain.answer("memory facts", instruction, allowTools = false).text
                val facts = text.lines().map { it.trim() }
                    .filter { it.startsWith("FACT:") || it.startsWith("BEHAVIOR:") }
                    .map {
                        "(seekha: $topic) " + it.removePrefix("FACT:").removePrefix("BEHAVIOR:").trim()
                    }
                    .filter { it.length > 25 }
                if (facts.isNotEmpty()) return facts.take(6)
            } catch (_: Exception) {
                // Fall through to note-based facts.
            }
        }
        return fallbackFacts(topic, notes)
    }
}
