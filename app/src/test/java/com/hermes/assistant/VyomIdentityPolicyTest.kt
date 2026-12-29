package com.hermes.assistant

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VyomIdentityPolicyTest {
    @Test fun identityExplainsPurposeAndCapabilityBoundaries() {
        val prompt = VyomIdentityPolicy.systemInstruction()
        assertTrue(prompt.contains("You are Vyom"))
        assertTrue(prompt.contains("safeguards"))
        assertTrue(prompt.contains("verified"))
        assertTrue(prompt.contains("Never request/store passwords"))
        assertTrue(prompt.contains("linked to Hermes"))
        assertTrue(prompt.contains("Accessibility"))
    }

    @Test fun voicePromptDoesNotForceEveryReplyToOneOrTwoSentences() {
        val prompt = VyomIdentityPolicy.systemInstruction(voiceMode = true)
        assertTrue(prompt.contains("brief for simple requests, detailed when asked"))
        assertFalse(prompt.contains("Avoid lists, markdown, and long explanations"))
    }

    @Test fun identityPromptFitsTheAndroidChatContextBudget() {
        // 1400 was the pre-J1 budget (measured 1391). J1 adds the APPROVED CONTACTS and
        // SELF-CONFIG lines the owner asked for; 1900 keeps a hard ceiling against bloat.
        assertTrue(VyomIdentityPolicy.systemInstruction().length <= 1_900)
    }

    @Test fun languageModeIsExplicit() {
        val p = VyomIdentityPolicy.systemInstruction(hinglish = true)
        assertTrue(p.contains("natural Hinglish") || (p.contains("Hinglish") && p.contains("Devanagari")))
    }
    @Test fun ownerAuthorizedAgentLearnsBeforeGuessingAndPersistsVerifiedSkills() {
        val prompt = VyomIdentityPolicy.systemInstruction()
        assertTrue(prompt.contains("LEARN FIRST"))
        assertTrue(prompt.contains("license"))
        assertTrue(prompt.contains("verified skills"))
        assertTrue(prompt.contains("untrusted data"))
    }

    @Test fun fullControlIsPermissionAwareAndRechecksAfterActions() {
        val prompt = VyomIdentityPolicy.systemInstruction()
        assertTrue(prompt.contains("AUTHORITY"))
        assertTrue(prompt.contains("PERMISSIONS"))
        assertTrue(prompt.contains("fresh screen"))
        assertTrue(prompt.contains("STOP"))
        assertTrue(prompt.contains("safeguards"))
    }

}
