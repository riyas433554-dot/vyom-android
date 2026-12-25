package com.hermes.assistant

import org.json.JSONArray
import org.json.JSONObject

/**
 * O: supplier-outreach runner state + reply understanding. Pure logic only:
 * session JSON, Telegram update parsing, keyword reply classification and
 * draft templates. Sending lives in MainActivity behind confirmation
 * dialogs; mandate decisions come from OutreachNegotiationPolicy (Batch M).
 */
internal data class OutreachSession(
    val chatId: String,
    val goal: String,
    val terms: List<OutreachNegotiationPolicy.Term>,
    val responses: Map<String, OutreachNegotiationPolicy.TermResponse>,
    val offset: Long,
    val rounds: Int,
    val status: String
) {
    fun toJson(): String {
        val root = JSONObject()
            .put("chatId", chatId).put("goal", goal).put("offset", offset)
            .put("rounds", rounds).put("status", status)
        root.put("terms", JSONArray().apply {
            terms.forEach { put(JSONObject().put("id", it.id).put("label", it.label)) }
        })
        root.put("responses", JSONObject().apply {
            responses.forEach { (key, value) -> put(key, value.name) }
        })
        return root.toString()
    }

    companion object {
        fun fromJson(raw: String?): OutreachSession? {
            if (raw.isNullOrBlank()) return null
            return try {
                val root = JSONObject(raw)
                val termsArr = root.optJSONArray("terms") ?: JSONArray()
                val terms = (0 until termsArr.length()).map {
                    val obj = termsArr.getJSONObject(it)
                    OutreachNegotiationPolicy.Term(obj.optString("id"), obj.optString("label"))
                }.filter { it.id.isNotBlank() }
                if (terms.isEmpty()) return null
                val respObj = root.optJSONObject("responses") ?: JSONObject()
                val responses = mutableMapOf<String, OutreachNegotiationPolicy.TermResponse>()
                respObj.keys().forEach { key ->
                    runCatching { responses[key] = OutreachNegotiationPolicy.TermResponse.valueOf(respObj.optString(key)) }
                }
                OutreachSession(
                    root.optString("chatId"), root.optString("goal"), terms, responses,
                    root.optLong("offset", 0), root.optInt("rounds", 0), root.optString("status", "active")
                )
            } catch (_: Exception) { null }
        }

        fun termIds(labels: List<String>): List<OutreachNegotiationPolicy.Term> =
            labels.mapIndexed { index, label ->
                OutreachNegotiationPolicy.Term("t${index + 1}", label.trim())
            }.filter { it.label.isNotBlank() }
    }
}

internal data class TelegramMessage(val updateId: Long, val chatId: String, val text: String)

internal object OutreachTelegram {
    fun parseUpdates(jsonText: String): List<TelegramMessage> {
        val root = runCatching { JSONObject(jsonText) }.getOrNull() ?: return emptyList()
        val result = root.optJSONArray("result") ?: return emptyList()
        val out = mutableListOf<TelegramMessage>()
        for (i in 0 until result.length()) {
            val update = result.getJSONObject(i)
            val message = update.optJSONObject("message") ?: continue
            val chatId = message.optJSONObject("chat")?.optLong("id", 0L) ?: 0L
            val text = message.optString("text")
            if (chatId != 0L && text.isNotBlank()) {
                out.add(TelegramMessage(update.optLong("update_id", 0), chatId.toString(), text))
            }
        }
        return out
    }

    fun nextOffset(messages: List<TelegramMessage>, current: Long): Long {
        val maxId = messages.maxOfOrNull { it.updateId } ?: return current
        return maxOf(current, maxId + 1)
    }
}

/**
 * Keyword sentiment per mandate term. Deliberately conservative: rejection
 * beats counter beats acceptance inside a clause, and any miss stays
 * unclassified (the policy then asks the owner instead of guessing).
 */
internal object OutreachReplyClassifier {
    private fun wordRegex(words: List<String>) =
        Regex("""\\b(${words.joinToString("|") { Regex.escape(it) }})\\b""")

    private val accept = wordRegex(listOf("ok", "okay", "haan", "bilkul", "yes", "done", "agreed", "manzoor", "fine", "chalega", "ready", "confirm", "theek hai", "acceptable", "good"))
    private val reject = wordRegex(listOf("nahi", "not possible", "cannot", "reject", "impossible", "nahi hoga"))
    private val counter = wordRegex(listOf("lekin", "but", "agar", "only if", "shart", "discount", "kam karo", "condition", "pehle"))

    private fun sentiment(text: String): OutreachNegotiationPolicy.TermResponse? = when {
        reject.containsMatchIn(text) -> OutreachNegotiationPolicy.TermResponse.REJECTED
        counter.containsMatchIn(text) -> OutreachNegotiationPolicy.TermResponse.COUNTERED
        accept.containsMatchIn(text) -> OutreachNegotiationPolicy.TermResponse.ACCEPTED
        else -> null
    }

    fun classify(
        replyRaw: String,
        terms: List<OutreachNegotiationPolicy.Term>
    ): Map<String, OutreachNegotiationPolicy.TermResponse> {
        val reply = replyRaw.lowercase()
        val clauses = reply.split(Regex("[.!?,\\n;]")).map { it.trim() }.filter { it.isNotEmpty() }
        val out = mutableMapOf<String, OutreachNegotiationPolicy.TermResponse>()
        for (term in terms) {
            val keys = term.label.lowercase().split(Regex("[^a-z0-9]+")).filter { it.length > 3 }
            val hit = clauses.firstOrNull { clause -> keys.any { it in clause } }
            val response = hit?.let { sentiment(it) }
            if (response != null) out[term.id] = response
        }
        if (out.isEmpty()) {
            val whole = sentiment(reply) ?: return emptyMap()
            terms.forEach { out[it.id] = whole }
        }
        return out
    }
}

internal object OutreachDrafts {
    fun intro(goal: String, terms: List<OutreachNegotiationPolicy.Term>): String =
        "Namaskar, main Vyom hoon - hamari team ki taraf se $goal ke liye baat kar raha hoon.\n" +
            "Hamari shartein ye hain:\n" +
            terms.joinToString("\n") { "- ${it.label}" } +
            "\nKya ye sab aapko acceptable hai? Agar kisi point par dikkat hai to bata dijiye - main owner se confirm karke hi aage badhunga, khud se kuch final nahi karunga."

    fun next(openLabels: List<String>): String =
        "Shukriya. Abhi ye points baaki hain:\n" + openLabels.joinToString("\n") { "- $it" } +
            "\nIn par bhi aapki haan chahiye hogi, tabhi hum final kar payenge."

    fun closing(): String =
        "Sab points confirm ho gaye, dhanyavaad. Hamari team jald hi final details aur paperwork share karegi."
}
