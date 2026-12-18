package com.hermes.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * G4a-A1 guardrails for the deterministic telecom gate. The headline rule:
 * a NEW number always requires owner confirmation — even at L3 — and STOP
 * CONTROL beats everything.
 */
class TelecomSafetyPolicyTest {

    private val approved = setOf("9876543210")
    private val quota = TelecomQuota(dailyCallLimit = 3, dailyMessageLimit = 3, perNumberCooldownMs = 0L)

    private fun decide(
        op: TelecomSafetyPolicy.Op = TelecomSafetyPolicy.Op.SMS,
        number: String = "+919876543210",
        autonomy: Autonomy = Autonomy.L3,
        stopped: Boolean = false,
        approved: Set<String> = this.approved,
        quota: TelecomQuota? = this.quota
    ) = TelecomSafetyPolicy.decide(op, number, autonomy, stopped, approved, quota)

    // --- Headline rule: NEW numbers -------------------------------------

    @Test fun newNumberConfirmsEvenAtL3() {
        assertEquals(
            TelecomSafetyPolicy.Verdict.CONFIRM,
            decide(number = "+919123456789").verdict
        )
        assertTrue(decide(number = "+919123456789").reason.contains("always required"))
    }

    @Test fun newNumberConfirmsAtEveryLevel() {
        listOf(Autonomy.L1, Autonomy.L2, Autonomy.L3).forEach { level ->
            assertEquals(
                "level $level must confirm new numbers",
                TelecomSafetyPolicy.Verdict.CONFIRM,
                decide(number = "+919123456789", autonomy = level).verdict
            )
        }
    }

    // --- Approved contacts follow normal autonomy -----------------------

    @Test fun approvedContactL3Allows() {
        assertEquals(TelecomSafetyPolicy.Verdict.ALLOW, decide().verdict)
    }

    @Test fun approvedContactL1AndL2ConfirmBecauseIrreversible() {
        assertEquals(TelecomSafetyPolicy.Verdict.CONFIRM, decide(autonomy = Autonomy.L1).verdict)
        assertEquals(TelecomSafetyPolicy.Verdict.CONFIRM, decide(autonomy = Autonomy.L2).verdict)
    }

    @Test fun callsAndSmsUseSameVerdicts() {
        listOf(TelecomSafetyPolicy.Op.CALL, TelecomSafetyPolicy.Op.SMS).forEach { op ->
            assertEquals(TelecomSafetyPolicy.Verdict.ALLOW, decide(op = op).verdict)
            assertEquals(
                TelecomSafetyPolicy.Verdict.CONFIRM,
                decide(op = op, number = "+919123456789").verdict
            )
        }
    }

    // --- STOP CONTROL beats everything -----------------------------------

    @Test fun stopControlBlocksEvenApprovedAtL3() {
        val decision = decide(stopped = true)
        assertEquals(TelecomSafetyPolicy.Verdict.BLOCKED, decision.verdict)
        assertTrue(decision.reason.contains("STOP CONTROL"))
    }

    // --- Number hygiene ----------------------------------------------------

    @Test fun indianSpellingVariantsMatchTheSameApprovedContact() {
        listOf("+91 98765 43210", "09876543210", "9876543210", "+91-98765-43210").forEach { form ->
            assertEquals("form should match: $form", "9876543210", TelecomSafetyPolicy.canonical(form))
            assertTrue("form should be approved: $form", decide(number = form).verdict == TelecomSafetyPolicy.Verdict.ALLOW)
        }
    }

    @Test fun ussdAndSpecialCodesAreBlocked() {
        listOf("*31#", "#31#", "123*45#").forEach { code ->
            assertEquals(code, TelecomSafetyPolicy.Verdict.BLOCKED, decide(number = code).verdict)
        }
    }

    @Test fun emergencyNumbersAreBlockedEvenIfApproved() {
        listOf("112", "100", "101", "108").forEach { emergency ->
            val decision = decide(number = emergency, approved = approved + emergency)
            assertEquals(emergency, TelecomSafetyPolicy.Verdict.BLOCKED, decision.verdict)
            assertTrue(decision.reason.contains("Emergency"))
        }
    }

    @Test fun shortCodesAndGarbageAreBlocked() {
        assertEquals(TelecomSafetyPolicy.Verdict.BLOCKED, decide(number = "1900").verdict)
        assertEquals(TelecomSafetyPolicy.Verdict.BLOCKED, decide(number = "12345").verdict)
        assertEquals(TelecomSafetyPolicy.Verdict.BLOCKED, decide(number = "call mom").verdict)
        assertEquals(TelecomSafetyPolicy.Verdict.BLOCKED, decide(number = "").verdict)
        assertEquals(TelecomSafetyPolicy.Verdict.BLOCKED, decide(number = "1234567890123456789").verdict)
    }

    @Test fun internationalNumbersKeepTheirOwnCanonicalForm() {
        assertEquals("14155552671", TelecomSafetyPolicy.canonical("+1 415 555 2671"))
        assertNotNull(TelecomSafetyPolicy.canonical("+447911123456"))
    }

    // --- Quota --------------------------------------------------------------

    @Test fun dailyQuotaBlocksBeyondTheLimit() {
        val clock = longArrayOf(0L)
        val q = TelecomQuota(dailyCallLimit = 2, dailyMessageLimit = 2, perNumberCooldownMs = 0L, clock = { clock[0] })
        repeat(2) {
            assertNull(q.blocked(TelecomSafetyPolicy.Op.CALL, "9111111111"))
            q.record(TelecomSafetyPolicy.Op.CALL, "9111111111")
        }
        assertNotNull(q.blocked(TelecomSafetyPolicy.Op.CALL, "9111111111"))
        assertEquals(
            TelecomSafetyPolicy.Verdict.BLOCKED,
            decide(
                op = TelecomSafetyPolicy.Op.CALL,
                number = "+919111111111",
                approved = approved + "9111111111",
                quota = q
            ).verdict
        )
    }

    @Test fun dayRolloverResetsTheQuota() {
        val clock = longArrayOf(0L)
        val q = TelecomQuota(dailyCallLimit = 1, dailyMessageLimit = 1, perNumberCooldownMs = 0L, clock = { clock[0] })
        q.record(TelecomSafetyPolicy.Op.SMS, "9111111111")
        assertNotNull(q.blocked(TelecomSafetyPolicy.Op.SMS, "9111111111"))
        clock[0] += 86_400_000L + 1
        assertNull(q.blocked(TelecomSafetyPolicy.Op.SMS, "9111111111"))
    }

    @Test fun perNumberCooldownBlocksRapidRepeat() {
        val clock = longArrayOf(0L)
        val q = TelecomQuota(dailyCallLimit = 10, dailyMessageLimit = 10, perNumberCooldownMs = 60_000L, clock = { clock[0] })
        assertNull(q.blocked(TelecomSafetyPolicy.Op.SMS, "9876543210"))
        q.record(TelecomSafetyPolicy.Op.SMS, "9876543210")
        assertNotNull(q.blocked(TelecomSafetyPolicy.Op.SMS, "9876543210"))
        assertNull(q.blocked(TelecomSafetyPolicy.Op.SMS, "9111111111"))
        clock[0] += 60_001L
        assertNull(q.blocked(TelecomSafetyPolicy.Op.SMS, "9876543210"))
    }

    // --- Contact store --------------------------------------------------------

    @Test fun storeRoundTripsThroughPersistence() {
        var persisted = ""
        val store = TelecomContactStore(load = { persisted }, save = { persisted = it })
        val canonical = store.add("+91 98765 43210", "Home")
        assertEquals("9876543210", canonical)
        assertTrue(store.isApproved("09876543210"))
        assertTrue(store.all().contains("9876543210"))
        assertEquals("Home", store.label("9876543210"))
        assertTrue(persisted.contains("9876543210"))

        val reopened = TelecomContactStore(load = { persisted }, save = { persisted = it })
        assertTrue(reopened.isApproved("9876543210"))

        assertTrue(reopened.remove("9876543210"))
        assertFalse(reopened.isApproved("9876543210"))
        assertFalse(reopened.remove("9876543210"))
    }

    @Test fun storeRejectsUndialableAdditions() {
        var persisted = "untouched"
        val store = TelecomContactStore(load = { "9999999999\tExisting" }, save = { persisted = it })
        assertNull(store.add("not a number"))
        assertNull(store.add("*31#"))
        assertEquals(1, store.all().size)
        assertFalse(store.isApproved("12345"))
        assertNull(store.label("5555555555"))
        store.clear()
        assertTrue(store.all().isEmpty())
        assertTrue(persisted.isEmpty())
    }

    @Test fun brainCannotDistinguishWithoutApprovalDecision() {
        val store = TelecomContactStore(load = { "" }, save = {})
        val decision = TelecomSafetyPolicy.decide(
            TelecomSafetyPolicy.Op.SMS,
            "9123456789",
            Autonomy.L3,
            stopped = false,
            approved = store.all(),
            quota = null
        )
        assertEquals(TelecomSafetyPolicy.Verdict.CONFIRM, decision.verdict)
    }
}
