package com.hermes.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OutreachNegotiationPolicyTest {

    private val terms = listOf(
        OutreachNegotiationPolicy.Term("price", "Hamara rate"),
        OutreachNegotiationPolicy.Term("delivery", "Supplier khud deliver kare"),
        OutreachNegotiationPolicy.Term("payment", "Payment terms")
    )

    private fun decide(vararg pairs: Pair<String, OutreachNegotiationPolicy.TermResponse>) =
        OutreachNegotiationPolicy.decide(terms, mapOf(*pairs))

    @Test fun allAcceptedProceedsWithinMandate() {
        val v = decide(
            "price" to OutreachNegotiationPolicy.TermResponse.ACCEPTED,
            "delivery" to OutreachNegotiationPolicy.TermResponse.ACCEPTED,
            "payment" to OutreachNegotiationPolicy.TermResponse.ACCEPTED
        )
        assertEquals(OutreachNegotiationPolicy.Decision.PROCEED_WITHIN_MANDATE, v.decision)
    }

    @Test fun everythingRejectedStopsTheConversation() {
        val v = decide(
            "price" to OutreachNegotiationPolicy.TermResponse.REJECTED,
            "delivery" to OutreachNegotiationPolicy.TermResponse.REJECTED,
            "payment" to OutreachNegotiationPolicy.TermResponse.REJECTED
        )
        assertEquals(OutreachNegotiationPolicy.Decision.STOP_NO_DEAL, v.decision)
    }

    @Test fun almostAllAcceptedButOneRejectedAsksOwner() {
        val v = decide(
            "price" to OutreachNegotiationPolicy.TermResponse.ACCEPTED,
            "delivery" to OutreachNegotiationPolicy.TermResponse.ACCEPTED,
            "payment" to OutreachNegotiationPolicy.TermResponse.REJECTED
        )
        assertEquals(OutreachNegotiationPolicy.Decision.NEEDS_OWNER_CONFIRMATION, v.decision)
        assertTrue(v.reason.contains("payment"))
    }

    @Test fun counterOfferAsksOwner() {
        val v = decide(
            "price" to OutreachNegotiationPolicy.TermResponse.COUNTERED,
            "delivery" to OutreachNegotiationPolicy.TermResponse.ACCEPTED,
            "payment" to OutreachNegotiationPolicy.TermResponse.ACCEPTED
        )
        assertEquals(OutreachNegotiationPolicy.Decision.NEEDS_OWNER_CONFIRMATION, v.decision)
        assertTrue(v.reason.contains("price"))
    }

    @Test fun ownerConfirmedDeviationProceeds() {
        val responses = mapOf(
            "price" to OutreachNegotiationPolicy.TermResponse.ACCEPTED,
            "delivery" to OutreachNegotiationPolicy.TermResponse.COUNTERED,
            "payment" to OutreachNegotiationPolicy.TermResponse.ACCEPTED
        )
        val v = OutreachNegotiationPolicy.decide(terms, responses, ownerConfirmedDeviation = true)
        assertEquals(OutreachNegotiationPolicy.Decision.PROCEED_WITHIN_MANDATE, v.decision)
    }

    @Test fun missingResponsesStayOpenAndAskOwner() {
        val v = decide("price" to OutreachNegotiationPolicy.TermResponse.ACCEPTED)
        assertEquals(OutreachNegotiationPolicy.Decision.NEEDS_OWNER_CONFIRMATION, v.decision)
        assertEquals(listOf("delivery", "payment"), v.openTermIds)
    }

    @Test fun noResponsesYetAsksOwnerInsteadOfStopping() {
        val v = OutreachNegotiationPolicy.decide(terms, emptyMap())
        assertEquals(OutreachNegotiationPolicy.Decision.NEEDS_OWNER_CONFIRMATION, v.decision)
        assertEquals(listOf("price", "delivery", "payment"), v.openTermIds)
    }
}
