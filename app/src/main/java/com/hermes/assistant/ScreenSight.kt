package com.hermes.assistant

/**
 * P: live-screen policy (pure logic). The capture loop in MainActivity
 * grabs frames at ~3 fps, reduces each to a small luminance thumbnail,
 * and only spends a cloud vision call when the screen actually changed
 * (or a heartbeat frame is due) - so Vyom "sees" continuously without
 * burning 180 vision requests a minute.
 */
internal object ScreenSight {
    /** Screenshot-mode capture cadence: ~3 frames per second (owner ask). */
    const val CAPTURE_INTERVAL_MS = 300L
    /** Video-mode (MediaProjection) delivery throttle: ~10 frames per second. */
    const val VIDEO_FRAME_INTERVAL_MS = 100L
    /** Minimum gap between two cloud vision calls. */
    const val MIN_SEND_GAP_MS = 1200L
    /** Even a static screen re-sends this often (keeps the owner posted). */
    const val HEARTBEAT_MS = 6000L
    /** Mean absolute luminance change (0..255 scale) that counts as "screen changed". */
    const val CHANGE_THRESHOLD = 6.0
    /** Safety auto-stop after 10 minutes of live sight. */
    const val MAX_RUN_MS = 10 * 60 * 1000L
    /** Frame sent to the vision model: longest edge in px + JPEG quality. */
    const val FRAME_MAX_DIM = 1280
    const val FRAME_QUALITY = 72

    const val FIRST_INSTRUCTION = "Ye phone ki screen ki ek frame hai (live sight shuru hua hai). " +
        "Screen par kya dikh raha hai saaf batao: kaunsi app hai, upar kya heading hai, " +
        "beech me main content kya hai, aur koi button/dialog/notification hai to wo bhi. " +
        "Hinglish me, 4-6 lines."

    const val NEXT_INSTRUCTION = "Ye phone screen ki nayi frame hai (live dekh raha hoon). " +
        "Pichhli batayi gayi screen ke muqable kya BADLA hai? Naya message, notification, " +
        "dialog, page change - jo badla wahi batao. Agar kuch khaas nahi badla to " +
        "'koi khaas badlav nahi' bolo. Hinglish me 1-3 lines."

    /** Mean absolute difference of two equal-length luminance arrays. */
    fun meanAbsDiff(a: IntArray, b: IntArray): Double {
        if (a.isEmpty() || b.isEmpty() || a.size != b.size) return Double.MAX_VALUE
        var sum = 0L
        for (i in a.indices) {
            val d = a[i] - b[i]
            sum += if (d < 0) -d.toLong() else d.toLong()
        }
        return sum.toDouble() / a.size.toDouble()
    }

    /**
     * Decide whether this captured frame deserves a vision call:
     * first frame always; heartbeat always; otherwise only on a real
     * change and only after the minimum gap since the last send.
     */
    fun shouldSendVision(diff: Double, msSinceLastSend: Long, isFirstSend: Boolean): Boolean {
        if (isFirstSend) return true
        if (msSinceLastSend >= HEARTBEAT_MS) return true
        return diff >= CHANGE_THRESHOLD && msSinceLastSend >= MIN_SEND_GAP_MS
    }

    /**
     * T/U: lock-screen, chat-lock and secret-screen markers (Render
     * environment-variable pages, archived chats, password fields)
     * seen in the visible
     * accessibility text. When any hits, sight loops skip the frame -
     * a locked screen is never saved or sent to vision, in either
     * screenshot or video mode. Best-effort text gate (safety net).
     */
    private val LOCK_SCREEN_MARKERS = listOf(
        "chat lock", "locked chats", "locked chat", "enter pin", "enter your pin",
        "fingerprint", "screen locked", "device locked", "unlock with", "enter password",
        "environment variable", "environment variables", "archived chats", "[password]"
    )

    fun isLockScreenText(sample: String?): Boolean {
        if (sample.isNullOrBlank()) return false
        val lower = sample.lowercase()
        return LOCK_SCREEN_MARKERS.any { it in lower }
    }
}
