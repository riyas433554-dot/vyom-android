package com.hermes.assistant

/**
 * M: negotiation-mandate engine for owner business outreach — e.g. "oil
 * manufacturing ke liye bulk wholesaler dhoondo jo delivery khud le aur
 * hamare rate se satisfy ho".
 *
 * Owner's rules, encoded exactly:
 * - Counterparty accepts inside the mandate -> Vyom proceeds on its own.
 * - Counterparty accepts almost everything but rejects/counters on one
 *   term -> Vyom stops and takes the OWNER's confirmation before going
 *   further. Price/payment/commitment changes are never accepted silently.
 * - Counterparty rejects everything (nothing accepted, nothing countered)
 *   -> Vyom stops talking. No deal.
 *
 * Pure logic: a conversation layer supplies per-term responses, this
 * policy decides. It has no network, no Android, and no way to say yes
 * to a deviation by itself.
 */
internal object OutreachNegotiationPolicy {

    enum class TermResponse { ACCEPTED, REJECTED, COUNTERED }

    enum class Decision { PROCEED_WITHIN_MANDATE, NEEDS_OWNER_CONFIRMATION, STOP_NO_DEAL }

    data class Term(val id: String, val label: String, val required: Boolean = true)

    data class Verdict(val decision: Decision, val reason: String, val openTermIds: List<String>)

    fun decide(
        terms: List<Term>,
        responses: Map<String, TermResponse>,
        ownerConfirmedDeviation: Boolean = false
    ): Verdict {
        require(terms.isNotEmpty()) { "mandate needs at least one term" }
        val openIds = terms.filter { responses[it.id] == null }.map { it.id }
        val accepted = terms.count { responses[it.id] == TermResponse.ACCEPTED }
        val rejectedIds = terms.filter { responses[it.id] == TermResponse.REJECTED }.map { it.id }
        val counteredIds = terms.filter { responses[it.id] == TermResponse.COUNTERED }.map { it.id }
        val respondedCount = terms.size - openIds.size
        val deviations = rejectedIds + counteredIds
        return when {
            deviations.isEmpty() && openIds.isEmpty() -> Verdict(
                Decision.PROCEED_WITHIN_MANDATE,
                "Saari terms mandate ke andar accepted - deal aage badhao.", emptyList()
            )
            respondedCount > 0 && accepted == 0 && counteredIds.isEmpty() -> Verdict(
                Decision.STOP_NO_DEAL,
                "Counterparty ne sab kuch mana kar diya - baat-cheet band, koi deal nahi.",
                openIds
            )
            ownerConfirmedDeviation && openIds.isEmpty() -> Verdict(
                Decision.PROCEED_WITHIN_MANDATE,
                "Owner ne deviation confirm kiya - confirm ki hui seema me aage badho.", emptyList()
            )
            else -> Verdict(
                Decision.NEEDS_OWNER_CONFIRMATION,
                when {
                    counteredIds.isNotEmpty() ->
                        "Counter-offers aaye hain: ${counteredIds.joinToString(", ")} - owner ki confirmation chahiye."
                    rejectedIds.isNotEmpty() ->
                        "Terms reject hue: ${rejectedIds.joinToString(", ")} - owner ki confirmation chahiye."
                    else ->
                        "Terms abhi baaki hain: ${openIds.joinToString(", ")} - owner ko update karo."
                },
                openIds
            )
        }
    }
}
