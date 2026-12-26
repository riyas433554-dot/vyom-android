package com.hermes.assistant

/**
 * Deterministic telecom safety gate for outbound calls and SMS.
 *
 * Pure Kotlin: no Android, no network, no LLM input. The brain can request a
 * call or message but can never supply its own approval — this policy decides
 * before any dialer/SmsManager code runs (wired in the A2 integration group).
 *
 * Owner-approved rules (2026-12):
 *  - STOP CONTROL on            -> BLOCKED, always, every level.
 *  - USSD / malformed / short
 *    code / emergency number    -> BLOCKED, always.
 *  - NEW (never-approved) number -> CONFIRM **even at L3**.
 *  - Owner-approved contact      -> normal autonomy. Calls and SMS are
 *    irreversible, so L1 and L2 both ask; only L3 skips prompts.
 */
internal object TelecomSafetyPolicy {

    enum class Op { CALL, SMS }

    enum class Verdict { ALLOW, CONFIRM, BLOCKED }

    data class Decision(val verdict: Verdict, val reason: String) {
        val allowed get() = verdict == Verdict.ALLOW
    }

    /** Indian emergency destinations — must be dialed by a human, never by Vyom. */
    private val EMERGENCY = setOf("100", "101", "102", "108", "112", "1078")

    /**
     * Canonical digits used for storage and comparison. Accepts the three
     * common Indian spellings (+91…, 0…, bare 10-digit) plus international
     * numbers; returns null when the input is not a dialable 6-15 digit form.
     */
    fun canonical(raw: String): String? {
        val value = raw.trim()
        if (value.isEmpty() || value.any { it.isLetter() }) return null
        if (value.contains('*') || value.contains('#')) return null
        var digits = value.filter { it.isDigit() }
        if (digits.startsWith("00")) digits = digits.removePrefix("00")
        if (digits.length == 12 && digits.startsWith("91") && digits[2] in '6'..'9') {
            digits = digits.substring(2)
        } else if (digits.length == 11 && digits.startsWith("0") && digits[1] in '6'..'9') {
            digits = digits.substring(1)
        }
        if (digits.length !in 6..15) return null
        return digits
    }

    /**
     * Decide before acting. [quota] (optional) additionally enforces the
     * daily/cooldown budget even for ALLOW-worthy destinations.
     * Execution code MUST call [TelecomQuota.record] only after a real
     * dial/send attempt, never on a blocked or confirmed-away decision.
     */
    fun decide(
        op: Op,
        rawNumber: String,
        autonomy: Autonomy,
        stopped: Boolean,
        approved: Set<String>,
        quota: TelecomQuota? = null
    ): Decision {
        if (stopped) return Decision(Verdict.BLOCKED, "STOP CONTROL is ON; outbound telecom is disabled")

        val trimmed = rawNumber.trim()
        if (trimmed.contains('*') || trimmed.contains('#'))
            return Decision(Verdict.BLOCKED, "USSD/special codes are blocked")
        if (trimmed.isEmpty() || trimmed.any { it.isLetter() })
            return Decision(Verdict.BLOCKED, "Number contains invalid characters")

        val rawDigits = trimmed.filter { it.isDigit() }
        if (rawDigits.isEmpty())
            return Decision(Verdict.BLOCKED, "Number has no digits")
        if (rawDigits in EMERGENCY)
            return Decision(Verdict.BLOCKED, "Emergency number $rawDigits must be dialed manually")
        if (rawDigits.length <= 5)
            return Decision(Verdict.BLOCKED, "Short codes are blocked")

        val canon = canonical(trimmed)
            ?: return Decision(Verdict.BLOCKED, "Number must resolve to 6-15 digits")

        quota?.blocked(op, canon)?.let { return Decision(Verdict.BLOCKED, it) }

        if (canon !in approved) return Decision(
            Verdict.CONFIRM,
            "New number (+$canon): owner confirmation always required, every autonomy level"
        )

        // Approved contact → normal autonomy. Calls and SMS are irreversible.
        return if (autonomy.asks(irreversible = true)) Decision(
            Verdict.CONFIRM,
            "Approved contact at ${autonomy.name}: confirmation required for irreversible actions"
        ) else Decision(Verdict.ALLOW, "Approved contact at ${autonomy.name}")
    }
}

/**
 * Daily + per-number cooldown budget for outbound telecom. Pure Kotlin with an
 * injectable clock so tests are deterministic. Thread-safe.
 */
internal class TelecomQuota(
    private val dailyCallLimit: Int = 25,
    private val dailyMessageLimit: Int = 50,
    private val perNumberCooldownMs: Long = 30_000L,
    private val clock: () -> Long = System::currentTimeMillis
) {
    private var day = -1L
    private var calls = 0
    private var messages = 0
    private val lastUsed = HashMap<String, Long>()

    private fun rollDay() {
        val today = clock() / 86_400_000L
        if (today != day) {
            day = today
            calls = 0
            messages = 0
            lastUsed.clear()
        }
    }

    /** Non-null reason when this op is blocked by budget right now. */
    @Synchronized
    fun blocked(op: TelecomSafetyPolicy.Op, canonical: String): String? {
        rollDay()
        val used = if (op == TelecomSafetyPolicy.Op.CALL) calls else messages
        val limit = if (op == TelecomSafetyPolicy.Op.CALL) dailyCallLimit else dailyMessageLimit
        if (used >= limit) {
            val noun = if (op == TelecomSafetyPolicy.Op.CALL) "call" else "message"
            return "Daily $noun limit ($limit) reached"
        }
        val last = lastUsed[canonical]
        if (last != null && clock() - last < perNumberCooldownMs)
            return "Cooldown active for this number"
        return null
    }

    /** Record a REAL dial/send attempt (never a blocked or unconfirmed one). */
    @Synchronized
    fun record(op: TelecomSafetyPolicy.Op, canonical: String) {
        rollDay()
        if (op == TelecomSafetyPolicy.Op.CALL) calls++ else messages++
        lastUsed[canonical] = clock()
    }
}
