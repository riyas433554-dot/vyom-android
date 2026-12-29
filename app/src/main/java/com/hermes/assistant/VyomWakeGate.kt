package com.hermes.assistant

/**
 * N2 always-on wake gate: pure keyword matching + debounce shared by the wake
 * service and the unit tests. The voice pipeline writes [ttsPlaying] so Vyom
 * never wakes on her own speech; the service reads [listener] to hand off to
 * the voice pipeline in-process (same process, no broadcast needed).
 */
object VyomWakeGate {
    /** Normalized wake spellings — the English Vosk model hears "Vyom" as these. */
    private val WAKE_PATTERNS = listOf("vyom", "vium", "vyum", "viom", "vome")

    @Volatile var ttsPlaying: Boolean = false
    @Volatile var listener: (() -> Unit)? = null
    /** X11: MainActivity zinda hai? (false = wake VoiceBridgeActivity se aayega) */
    @Volatile var activityAlive: Boolean = false

    // MIN/2 so the first attempt at any realistic timestamp clears the cooldown.
    private var lastFiredAtMs: Long = Long.MIN_VALUE / 2
    private var lastPartialMatchAtMs: Long = 0L
    private var lastPartialText: String = ""

    /** Lowercase and keep only letters/spaces so punctuation cannot mask a hit. */
    fun normalize(text: String): String =
        text.lowercase().filter { it in 'a'..'z' || it == ' ' }.trim()

    fun isWakeText(text: String): Boolean {
        val n = normalize(text)
        if (n.isEmpty()) return false
        return WAKE_PATTERNS.any { n.contains(it) }
    }

    /**
     * Fire when a final transcript contains the wake word, or when the same
     * wake-bearing partial repeats (Vosk still assembling the utterance).
     * Cooldown stops one utterance from firing twice; [ttsPlaying] suppresses
     * echo of Vyom's own voice.
     */
    @Synchronized
    fun tryFire(text: String, nowMs: Long, isPartial: Boolean): Boolean {
        if (ttsPlaying) return false
        if (nowMs - lastFiredAtMs < COOLDOWN_MS) return false
        if (!isWakeText(text)) {
            if (!isPartial) {
                lastPartialText = ""
                lastPartialMatchAtMs = 0L
            }
            return false
        }
        if (isPartial) {
            val n = normalize(text)
            val repeated = n == lastPartialText && nowMs - lastPartialMatchAtMs <= PARTIAL_WINDOW_MS
            if (!repeated) {
                lastPartialText = n
                lastPartialMatchAtMs = nowMs
                return false
            }
        } else {
            lastPartialText = ""
            lastPartialMatchAtMs = 0L
        }
        lastFiredAtMs = nowMs
        return true
    }

    /** Test seam — clears debounce state and suppression. */
    @Synchronized
    fun resetForTest() {
        lastFiredAtMs = Long.MIN_VALUE / 2
        lastPartialMatchAtMs = 0L
        lastPartialText = ""
        ttsPlaying = false
    }

    private const val COOLDOWN_MS = 4_000L
    private const val PARTIAL_WINDOW_MS = 2_500L
}
