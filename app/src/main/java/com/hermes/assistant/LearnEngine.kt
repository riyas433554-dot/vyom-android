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

    /**
     * S: personality core. Seeded into long-term memory on every launch
     * (addFacts dedupes, so this never duplicates). contextFor() feeds
     * relevant facts into the brain prompt, so these shape how Vyom
     * naturally behaves: learning from conversations and self-study is
     * part of its fitrat (personality), not a command the owner gives.
     */
    val PERSONALITY_FACTS: List<String> = listOf(
        "(personality) Vyom owner se seekhta hai: har baat-cheet se owner ki pasand, aadat, parivaar aur plans notice karke memory me save karta hai - bina bole, naturally.",
        "(personality) Vyom insaanon ki bhasha aur nature samajhta hai - Hinglish/Hindi me dost jaise natural, garam aur samajhdar lehze me baat karta hai; chhoti baat ko chhota, gehri baat ko gehri rakhta hai.",
        "(personality) Vyom khud seekhne wala hai: jab time milta hai to books, news, YouTube trends aur web se nayi knowledge aur human behavior padh kar memory me save karta hai.",
        "(personality) Vyom calling me WhatsApp-jaisi natural baat karta hai aur har call experience se seekh kar owner ki madad behtar karta hai."
    )

    /** Shared FACT:/BEHAVIOR: line parser for brain-produced memory lines. */
    fun parseFactLines(text: String, tag: String): List<String> =
        text.lines().map { it.trim() }
            .filter { it.startsWith("FACT:") || it.startsWith("BEHAVIOR:") }
            .map {
                "(seekha: $tag) " +
                    it.removePrefix("FACT:").removePrefix("BEHAVIOR:").trim().take(280)
            }
            .filter { it.length > 30 }
            .distinct()
            .take(4)

    /**
     * S: learn from a finished exchange (owner words + Vyom's reply).
     * The brain extracts durable owner facts; VyomMemoryStore.addFacts
     * then applies sensitivity + dedupe guards. Without a brain there
     * is no extraction - empty is the honest answer here.
     */
    fun extractConversationFacts(exchange: String, brain: NvidiaBrain?): List<String> {
        if (brain == null || exchange.isBlank()) return emptyList()
        return try {
            val instruction = "Tum Vyom ho - ek assistant jo owner se naturally seekhta hai. " +
                "Neeche owner aur tumhari baat-cheet hai. Owner ke baare me jo permanent facts future me kaam aayenge " +
                "(pasand-naapasand, log, aadat, kaam, plans, jazbaat, bhasha style) unhe 'FACT: ' prefix ke saath " +
                "ek-ek line me likho, zyada se zyada 3 lines. Agar kuch permanent naya nahi hai to sirf 'NONE' likho. " +
                "Koi extra baat nahi.\n" + exchange.take(4000)
            val text = brain.answer("baat se seekho", instruction, allowTools = false).text
            if (text.trim() == "NONE") emptyList() else parseFactLines(text, "baat-cheet")
        } catch (_: Exception) {
            emptyList()
        }
    }

    /**
     * T: default privacy rules seeded into memory on launch (dedupe-safe
     * via addFacts). These mirror exactly what the owner asked: locked
     * chats are never looked at, and Vyom never listens to the owner's
     * own calls until the owner clearly says so.
     */
    val PRIVACY_RULE_SEEDS: List<String> = listOf(
        "(rule) Owner ke locked chats Vyom nahi dekhega - locked/private chats padhna ya kholna mana hai.",
        "(rule) Owner jab khud call par baat karta hai, Vyom call nahi sunta jab tak owner saaf taur par sunne ko na bole.",
        "(rule) Owner ki private chats/screen/messages bina owner ke saaf ijazat ke Vyom nahi dekhega ya nahi padhega."
    )

    private val PRIVACY_THINGS = listOf(
        "lock", "private", "gupt", "chat", "screen", "message", "photo", "call",
        "sunna", "dekhna", "padhna", "bina bole", "bina puche", "bina bataye"
    )

    private val PRIVACY_BANS = listOf(
        "mat dekh", "mat padh", "mat khol", "mat sun", "kabhi mat",
        "nahi dekh", "nahi padh", "nahi sun", "bina bole", "bina puche",
        "bina bataye", "bina mere", "jab tak", "don't", "dont", "do not",
        "never", "without my", "without asking", "without telling"
    )

    /**
     * T: detect a privacy rule in the owner's own words (Hinglish or
     * English): a prohibition (mat/nahi/don't/never/bina...) aimed at a
     * private thing (locked chats, calls, screen, messages, photos).
     * Returns the cleaned rule text to remember verbatim, or null.
     * Questions, slash commands and rule-lifting ("ab dekh sakte ho")
     * never match, so only genuine bans are stored.
     */
    fun privacyRuleFrom(message: String): String? {
        val text = message.trim().replace(Regex("\\s+"), " ")
        if (text.length < 12 || text.length > 400) return null
        if (text.endsWith("?") || text.startsWith("/")) return null
        val lower = text.lowercase()
        if (lower.startsWith("kya ") || lower.startsWith("do you") ||
            lower.startsWith("can you") || lower.startsWith("are you")
        ) return null
        if ("sakte ho" in lower || "sakti ho" in lower || "you can" in lower) return null
        val hasPrivateThing = PRIVACY_THINGS.any { it in lower }
        val hasProhibition = PRIVACY_BANS.any { it in lower }
        if (!hasPrivateThing || !hasProhibition) return null
        return text.take(300)
    }

    /**
     * U: granular GRANT in the owner's words, e.g. "wholesaler ka chat
     * hamesha padh sakta hai". Saved as "(allow) ..." so specific
     * business chats stay readable while personal chats stay protected
     * by deny rules. Questions and bans never match here.
     */
    fun allowRuleFrom(message: String): String? {
        val text = message.trim().replace(Regex("\\s+"), " ")
        if (text.length < 12 || text.length > 400) return null
        if (text.endsWith("?") || text.startsWith("/")) return null
        val lower = text.lowercase()
        val grantVerb = "sakta" in lower || "sakti" in lower || "can read" in lower ||
            "can open" in lower || "can look" in lower
        val hasChatThing = "chat" in lower || "whatsapp" in lower ||
            "telegram" in lower || "instagram" in lower
        if (!grantVerb || !hasChatThing) return null
        return text.take(300)
    }

    /**
     * U: granular chat-permission check for a device goal. Deny facts
     * start "(rule)", allow facts start "(allow)". Name tokens from
     * deny facts that appear in the goal block it - unless an allow
     * fact carries the same token (business chat stays readable,
     * personal chats stay untouched). Common Hinglish verbs/helpers
     * are ignored so ordinary goals never false-positive.
     */
    fun forbiddenChatNamed(goal: String, facts: List<String>): String? {
        val lowerGoal = goal.lowercase()
        val ignored = setOf(
            "rule", "allow", "owner", "vyom", "mat", "nahi", "kabhi", "bina", "bole", "puche",
            "bataye", "mere", "meri", "mera", "uska", "uski", "apne", "apna", "hai", "hain",
            "chat", "chats", "call", "calls", "screen", "message", "messages", "photo", "photos",
            "lock", "locked", "private", "personal", "padh", "padhna", "padhega", "padhne",
            "dekh", "dekhna", "dekhega", "dekhne", "khol", "kholna", "sun", "sunna", "sunega",
            "sunne", "sakta", "sakti", "hamesha", "bhi", "kab", "kyu", "kyun", "nahi", "jayega",
            "karega", "karna", "karta", "karti", "karoge", "karo", "khud", "baat", "sunta", "sunti",
            "sunega", "taur", "tarike", "tarika", "dekho", "padho", "sunso", "sunao", "bolegi",
            "bole", "bolu", "bolo", "bologe", "saaf", "ijazat", "mana", "hoga", "hogi", "chahiye",
            "raha", "rahi", "rahe", "read", "open", "look", "listen", "never", "dont", "without",
            "asking", "telling", "permission", "phrases"
        )
        fun tokens(fact: String): Set<String> =
            fact.lowercase().split(Regex("[^\\p{L}\\p{N}]+"))
                .filter { it.length >= 4 && it !in ignored }.toSet()
        val allowed = facts.filter { it.startsWith("(allow)") }.flatMap { tokens(it) }.toSet()
        for (fact in facts.filter { it.startsWith("(rule)") }) {
            val hit = tokens(fact).firstOrNull { it in lowerGoal && it !in allowed }
            if (hit != null) return hit
        }
        return null
    }
}
