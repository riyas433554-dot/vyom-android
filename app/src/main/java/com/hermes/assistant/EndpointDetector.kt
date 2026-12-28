package com.hermes.assistant

/**
 * X5 (GPT spec §3): do-stage turn endpointing.
 *
 * VAD sirf batata hai "awaaz hai ya nahi" — "vakya khatm hua ya nahi" isse alag sawal hai.
 * Isiliye commit teen signals se hota hai:
 *  1. recognizer ka final aa gaya + thodi khamoshi (250ms) -> turant commit
 *  2. 700ms khamoshi + partial 2 baar stable + vakya semantically pura -> commit
 *  3. 1800ms khamoshi (incomplete ending ho ya na ho) -> pakka commit
 * "aur/lekin/toh/and/but" par vakya adhoora mana jata hai — user aksar beech me
 * ruk ke sochta hai ("YouTube kholo... aur trending videos dikhao"), pehle pause par
 * commit karne se aadha vakya jaata tha.
 *
 * Dhyaan: state thread-safe nahi hai — capture loop ek hi thread se khilata hai.
 */
internal class EndpointDetector(
    private val silenceCommitMs: Long = 700L,
    private val incompleteWaitMs: Long = 1800L,
    private val minUtteranceMs: Long = 300L,
    private val maxUtteranceMs: Long = 15_000L,
    private val stablePartialCount: Int = 2
) {
    private var speechStartedAt = 0L
    private var lastSpeechAt = 0L
    private var currentText = ""
    private var stableCount = 0

    fun reset() {
        speechStartedAt = 0L
        lastSpeechAt = 0L
        currentText = ""
        stableCount = 0
    }

    /** Har frame par bulayo. true = ab commit kar do (caller final le/force kare). */
    fun onFrame(nowMs: Long, isSpeech: Boolean, partial: String, isFinal: Boolean): Boolean {
        if (isSpeech) {
            if (speechStartedAt == 0L) speechStartedAt = nowMs
            lastSpeechAt = nowMs
        }
        val p = partial.trim()
        if (p.isNotBlank()) {
            if (p == currentText) stableCount++ else { currentText = p; stableCount = 1 }
        }
        if (speechStartedAt == 0L) return false
        // Asli boli hui lambai (khamoshi mila kar nahi) — chhoti khans/bleb commit na ho.
        val speechSpan = lastSpeechAt - speechStartedAt
        if (speechSpan < minUtteranceMs) return false
        val duration = nowMs - speechStartedAt
        val silence = nowMs - lastSpeechAt
        if (duration >= maxUtteranceMs) return true
        if (isFinal && silence >= 250L) return true
        if (silence >= incompleteWaitMs) return true
        if (silence >= silenceCommitMs && stableCount >= stablePartialCount && isSemanticallyComplete(currentText)) return true
        return false
    }

    companion object {
        private val incompleteEndings = listOf(
            "aur", "lekin", "kyunki", "toh", "isliye", "phir", "because", "and", "but", "or"
        )

        /** Normalized text ka aakhri shabd conjunction ho to vakya adhoora hai. */
        fun isSemanticallyComplete(text: String): Boolean {
            val normalized = normalize(text)
            if (normalized.isBlank()) return false
            val lastWord = normalized.substringAfterLast(' ')
            return lastWord !in incompleteEndings
        }

        fun normalize(text: String): String = text.lowercase()
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }
}
