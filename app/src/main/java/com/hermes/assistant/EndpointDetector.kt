package com.hermes.assistant

/**
 * X6 v2 (Claude plan §2, GPT spec §3): tail-aware do-stage endpointing.
 *
 * Sirf silence timer kaafi nahi — vakya ka aakhri shabd batata hai user ruk gaya
 * ya soch raha hai:
 *  - COMPLETE_TAIL verb (kholo/dikhao/karo/hai...) -> 500ms khamoshi par commit (instant feel)
 *  - vakya bindu/?/! par khatam -> 350ms (sabse tez); trailing comma -> adhoora hi samjho
 *  - INCOMPLETE_TAIL (aur/lekin/ki/ka/ke/ko/se/mein/par...) -> 2000ms tak wait (beech wala pause)
 *  - baaki -> 420ms default (X24: jawab jaldi)
 * Saath me partial 200ms se sthir ho (textStable) tabhi commit — badalte hue partial par nahi.
 * Min boli 250ms (khans/click drop), max utterance 15s (stuck mic se bachav).
 * isFinal (recognizer ne khud final diya) ho to 250ms khamoshi par turant commit.
 *
 * Dhyaan: state thread-safe nahi hai — capture loop ek hi thread se khilata hai.
 */
internal class EndpointDetector(
    private val minSpeechMs: Long = 250L,
    private val defaultSilenceMs: Long = 420L, // X24: aur jaldi (pehle 550)
    private val completeSilenceMs: Long = 380L, // X24
    private val incompleteSilenceMs: Long = 2000L,
    private val stableMs: Long = 200L,
    private val maxUtteranceMs: Long = 15_000L,
    private val sentenceSilenceMs: Long = 350L
) {
    private var speechStartedAt = 0L
    private var lastSpeechAt = 0L
    private var currentText = ""
    private var lastPartialChangeAt = 0L
    /** X7/X10: 300ms stable + adhoora tail nahi = vakya pakka. Iske baad recognizer ko
     *  aage ka audio mat bhejo — warna jawab ke intezaar me extra shabd jud jaate hain. */
    var eagerCandidate = false
        private set

    fun reset() {
        speechStartedAt = 0L
        lastSpeechAt = 0L
        currentText = ""
        lastPartialChangeAt = 0L
        eagerCandidate = false
    }

    /** Har frame par bulayo. true = ab commit kar do (caller final le/force kare). */
    fun onFrame(nowMs: Long, isSpeech: Boolean, partial: String, isFinal: Boolean): Boolean {
        if (isSpeech) {
            if (speechStartedAt == 0L) speechStartedAt = nowMs
            lastSpeechAt = nowMs
        }
        val p = partial.trim()
        if (p.isNotBlank() && p != currentText) {
            currentText = p
            lastPartialChangeAt = nowMs
        }
        if (speechStartedAt == 0L) return false
        // Asli boli hui lambai (khamoshi mila kar nahi) — chhoti khans/bleb commit na ho.
        val speechSpan = lastSpeechAt - speechStartedAt
        if (speechSpan < minSpeechMs) { eagerCandidate = false; return false }
        val silence = nowMs - lastSpeechAt
        if (nowMs - speechStartedAt >= maxUtteranceMs) return true
        if (isFinal && silence >= 200L) return true
        val need = silenceNeedFor(currentText)
        val textStable = currentText.isBlank() || lastPartialChangeAt == 0L ||
            nowMs - lastPartialChangeAt >= stableMs
        eagerCandidate = silence >= 300L && textStable &&
            normalize(currentText).substringAfterLast(' ') !in INCOMPLETE_TAIL
        return silence >= need && textStable
    }

    private fun silenceNeedFor(text: String): Long {
        // X10 (owner report): bindu/?/! = vakya pura -> turant (350ms, extra shabd nahi);
        // trailing comma = vakya adhoora -> sochne ka poora time (2000ms)
        val trimmed = text.trim()
        if (trimmed.endsWith(',')) return incompleteSilenceMs
        if (trimmed.isNotEmpty() && trimmed.last() in PUNCT_END) return sentenceSilenceMs
        val tail = normalize(text).substringAfterLast(' ')
        return when (tail) {
            in INCOMPLETE_TAIL -> incompleteSilenceMs
            in COMPLETE_TAIL -> completeSilenceMs
            else -> defaultSilenceMs
        }
    }

    companion object {
        // Claude §2: ye shabd aakhir me hon to vakya adhoora samjho (Roman + Devanagari dono)
        private val INCOMPLETE_TAIL = setOf(
            "aur", "lekin", "kyunki", "toh", "ki", "ka", "ke", "ko", "se", "mein", "par",
            "matlab", "wo", "and", "but", "the", "to", "um", "because", "or",
            "और", "लेकिन", "क्योंकि", "तो", "कि", "का", "के", "को", "से", "में", "पर", "मतलब", "वो"
        )
        // Aakhir me ye verb ho to command pura hai — jaldi commit (instant feel)
        private val COMPLETE_TAIL = setOf(
            "kholo", "dikhao", "karo", "batao", "chalao", "bhejo", "bajao", "hai", "hain",
            "band", "do", "stop", "please",
            "खोलो", "दिखाओ", "करो", "बताओ", "चलाओ", "भेजो", "बजाओ", "है", "हैं", "बंद", "रोको", "दो"
        )

        private val PUNCT_END = setOf('.', '!', '?', '।', '…')

        fun isSemanticallyComplete(text: String): Boolean {
            val normalized = normalize(text)
            if (normalized.isBlank()) return false
            val lastWord = normalized.substringAfterLast(' ')
            return lastWord !in INCOMPLETE_TAIL
        }

        fun normalize(text: String): String = text.lowercase()
            // \p{M} zaroori hai: Devanagari ke matra-chinh (े ा ु) combining marks hain, \p{L} me nahi aate
            .replace(Regex("[^\\p{L}\\p{M}\\p{N}\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }
}
