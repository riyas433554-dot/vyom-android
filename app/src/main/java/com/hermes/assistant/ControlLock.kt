package com.hermes.assistant

/** X16: STOP lock ka ek hi hisaab — har STOP temporary hai (120s), purana boolean-only lock turant expire.
 *  Pehle orb-fallback/notification-stop boolean-only lock likhte the, aur 15 jagah code seedha raw boolean
 *  padhta tha — expiry kabhi check nahi hoti thi, lock hamesha band rehta tha. */
internal object ControlLock {
    const val TEMP_MS = 120_000L

    fun isExpired(since: Long, until: Long, now: Long): Boolean =
        (until > 0L && now > until) || (until == 0L && (since == 0L || now - since > TEMP_MS))

    fun remainingMs(since: Long, until: Long, now: Long): Long = when {
        isExpired(since, until, now) -> 0L
        until > 0L -> (until - now).coerceAtLeast(0L)
        else -> (TEMP_MS - (now - since)).coerceAtLeast(0L)
    }

    /** Services ke liye expiry-aware stopped? — kuch likhta nahi, sirf padhta hai. */
    fun stoppedFromPrefs(p: android.content.SharedPreferences, now: Long = System.currentTimeMillis()): Boolean {
        if (!p.getBoolean("kill_switch", false)) return false
        return !isExpired(p.getLong("kill_switch_since", 0L), p.getLong("kill_switch_until", 0L), now)
    }
}
