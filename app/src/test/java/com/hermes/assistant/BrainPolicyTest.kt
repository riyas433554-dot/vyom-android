package com.hermes.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrainPolicyTest {
    private val apps = listOf("com.google.android.youtube" to "YouTube")

    @Test fun strictFastPathOnly() {
        assertEquals(apps.first().first, BrainPolicy.fastPackage("Open YouTube", apps))
        assertNull(BrainPolicy.fastPackage("Open YouTube", apps + ("other" to "YouTube")))
        for (prompt in listOf("Message", "Send", "Write a text about India", "Explain how to send a message",
                "Send this to Rahul", "Share your opinion", "How do I open YouTube?", "Open YouTub", "Translate this message")) {
            assertNull(BrainPolicy.fastPackage(prompt, apps))
            assertNull(BrainPolicy.request(prompt))
        }
    }

    @Test fun nativeCommandsAreExactAndCannotComposeMessages() {
        assertEquals(BrainPolicy.Tool.NATIVE, BrainPolicy.request("Turn on torch")?.tool)
        assertNull(BrainPolicy.request("Discuss how to turn on torch"))
        assertNull(BrainPolicy.request("Volume up and send a message"))
        assertNull(BrainPolicy.nativeAction("Send text to 1234567890"))
    }

    @Test fun modelAndMemory() {
        assertEquals(BrainPolicy.SUPER, BrainPolicy.model("Hi"))
        assertEquals(BrainPolicy.ULTRA, BrainPolicy.model("Design a calendar"))
        val facts = MemoryCapturePolicy.extract("Autopolis: my project")
        assertEquals(listOf("Autopolis: my project."), MemoryCapturePolicy.relevantFacts(facts, "Autopolis"))
    }

    @Test fun toolsBoundToOwnerArguments() {
        for (prompt in listOf("/read ../settings", "/write /tmp/x text", "/termux ls; date", "/termux rm -rf", "/github ../private")) {
            assertNull(BrainPolicy.request(prompt))
        }
        assertTrue(BrainPolicy.request("/termux rm note.txt")!!.irreversible)
        assertFalse(BrainPolicy.request("/termux date")!!.irreversible)
        assertTrue(BrainPolicy.request("/write note.txt hello")!!.irreversible)
        assertEquals("owner/repo", BrainPolicy.request("/github owner/repo")!!.target)
    }

    @Test fun noImplicitTrust() {
        assertEquals(Autonomy.L2, Autonomy.restore(null))
        assertEquals(Autonomy.L2, Autonomy.restore("invalid"))
        assertEquals(DeviceActionSafetyPolicy.Decision.REQUIRE_CONFIRMATION,
            DeviceActionSafetyPolicy.evaluate(false, ActionEngine.Risk.CONFIRM, trustedDefault = true))
        assertEquals(DeviceActionSafetyPolicy.Decision.REQUIRE_CONFIRMATION,
            DeviceActionSafetyPolicy.evaluate(false, ActionEngine.Risk.SAFE, autonomy = Autonomy.L1))
        assertEquals(DeviceActionSafetyPolicy.Decision.ALLOW,
            DeviceActionSafetyPolicy.evaluate(false, ActionEngine.Risk.CONFIRM, autonomy = Autonomy.L3))
        assertEquals(DeviceActionSafetyPolicy.Decision.ALLOW,
            DeviceActionSafetyPolicy.evaluate(false, ActionEngine.Risk.CONFIRM, autonomy = Autonomy.L4))
        Autonomy.entries.forEach {
            assertEquals(DeviceActionSafetyPolicy.Decision.STOP_CONTROL,
                DeviceActionSafetyPolicy.evaluate(true, ActionEngine.Risk.CONFIRM, autonomy = it))
            assertEquals(DeviceActionSafetyPolicy.Decision.BLOCK,
                DeviceActionSafetyPolicy.evaluate(false, ActionEngine.Risk.BLOCKED, autonomy = it))
        }
    }

    @Test fun screenChangeAloneDoesNotVerifySearch() {
        val v = GoalVerifier()
        val goal = "Open YouTube and search for cricket"
        val pkg = apps.first().first
        assertEquals(BrainPolicy.Tool.DEVICE, BrainPolicy.request(goal)?.tool)
        assertTrue(v.matches("Open YouTube", pkg, apps, emptyList()))
        assertFalse(v.matches(goal, pkg, apps, listOf("cricket")))
        assertFalse(v.matches(goal, "other", apps, listOf("Results for cricket")))
        assertTrue(v.matches(goal, pkg, apps, listOf("Results for cricket")))
        assertFalse(v.matches("Send message", pkg, apps, listOf("Send")))
    }

    @Test fun validatedUiRiskPrecedesAutonomy() {
        val tap = UiAgentPolicy.Kind.TAP_NODE
        val confirm = UiAgentPolicy.Verdict.CONFIRM
        val allow = UiAgentPolicy.Verdict.ALLOW
        val reject = UiAgentPolicy.Verdict.REJECT
        assertEquals(confirm, UiAgentPolicy.ownerVerdict(allow, tap, Autonomy.L1))
        assertEquals(confirm, UiAgentPolicy.ownerVerdict(confirm, tap, Autonomy.L2))
        assertEquals(allow, UiAgentPolicy.ownerVerdict(allow, tap, Autonomy.L2))
        // U: L3 keeps the validated verdict (consequential control steps
        // still confirm); only L4 promotes CONFIRM to ALLOW.
        assertEquals(confirm, UiAgentPolicy.ownerVerdict(confirm, tap, Autonomy.L3))
        assertEquals(allow, UiAgentPolicy.ownerVerdict(confirm, tap, Autonomy.L4))
        assertEquals(reject, UiAgentPolicy.ownerVerdict(reject, tap, Autonomy.L3))
        assertEquals(reject, UiAgentPolicy.ownerVerdict(reject, tap, Autonomy.L4))
    }

    @Test fun noDuplicateSideEffects() {
        val v = GoalVerifier()
        repeat(4) { assertTrue(v.permitStep("scroll", true)) }
        assertFalse(v.permitStep("scroll", true))
        assertTrue(v.permitStep("send", false))
        assertFalse(v.permitStep("send", false))
    }

    // X32: DONE evidence = asal end-state label, sirf app khulna nahi (Claude section 4).
    @Test fun evidencedCompletionNeedsEndStateLabel() {
        val v = GoalVerifier()
        val goal = "YouTube pe lofi search karke pehla video like karo"
        val pkg = apps.first().first
        assertTrue(v.matchesWithEvidence(goal, pkg, apps, listOf("Liked"), "Liked", 4))
        assertFalse(v.matchesWithEvidence(goal, pkg, apps, listOf("Like"), "Like", 4))
        assertFalse(v.matchesWithEvidence(goal, pkg, apps, listOf("YouTube"), "YouTube", 1))
        assertTrue(v.matchesWithEvidence(goal, pkg, apps, listOf("Search results for lofi"), "Search results for lofi", 3))
        assertFalse(v.matchesWithEvidence("Send message", pkg, apps, listOf("Send"), "Send", 5))
    }
}
