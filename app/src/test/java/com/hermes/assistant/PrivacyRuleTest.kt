package com.hermes.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivacyRuleTest {

    // Owner's own phrasings (Batch T ask) must be captured as rules.
    @Test fun ownerPhrasingsBecomeRules() {
        assertNotNull(LearnEngine.privacyRuleFrom("mere lock chats mat dekhna"))
        assertNotNull(
            LearnEngine.privacyRuleFrom(
                "meh jab khud baat karoo call meh mat sunna jab tak meh sunne na bolu"
            )
        )
        assertNotNull(LearnEngine.privacyRuleFrom("bina bole meri screen mat dekhna"))
        assertNotNull(LearnEngine.privacyRuleFrom("don't read my messages"))
        assertNotNull(LearnEngine.privacyRuleFrom("never open my locked chats"))
        assertNotNull(LearnEngine.privacyRuleFrom("mere private photos mat kholna"))
    }

    // Questions, rule-lifting and ordinary chat must never become rules.
    @Test fun nonRulesStayNull() {
        assertNull(LearnEngine.privacyRuleFrom("kya tum mere locked chats dekh sakte ho?"))
        assertNull(LearnEngine.privacyRuleFrom("ab tum mere chats dekh sakte ho"))
        assertNull(LearnEngine.privacyRuleFrom("9876543210 par call karo"))
        assertNull(LearnEngine.privacyRuleFrom("aaj mausam kaisa hai"))
        assertNull(LearnEngine.privacyRuleFrom("/screen live"))
        assertNull(LearnEngine.privacyRuleFrom("torch on karo"))
        assertNull(LearnEngine.privacyRuleFrom("call mat karo abhi"))
        assertNull(LearnEngine.privacyRuleFrom("hi"))
        assertNull(LearnEngine.privacyRuleFrom(""))
    }

    @Test fun capturedRuleIsCleanedVerbatim() {
        val rule = LearnEngine.privacyRuleFrom("  mere   lock chats  mat dekhna  ")
        assertEquals("mere lock chats mat dekhna", rule)
    }

    @Test fun seedRulesShape() {
        assertTrue(LearnEngine.PRIVACY_RULE_SEEDS.size >= 2)
        assertTrue(LearnEngine.PRIVACY_RULE_SEEDS.all {
            it.startsWith("(rule)") && it.length in 40..300
        })
        assertTrue(LearnEngine.PRIVACY_RULE_SEEDS.any { "locked" in it })
        assertTrue(LearnEngine.PRIVACY_RULE_SEEDS.any { "call" in it && "sun" in it })
    }

    @Test fun lockScreenMarkersDetect() {
        assertTrue(ScreenSight.isLockScreenText("Chat Lock\nEnter your PIN"))
        assertTrue(ScreenSight.isLockScreenText("Locked chats\nFingerprint required"))
        assertTrue(ScreenSight.isLockScreenText("Enter PIN to continue"))
        assertFalse(ScreenSight.isLockScreenText("WhatsApp chats list\nRahul: kal milte hain"))
        assertFalse(ScreenSight.isLockScreenText("Settings\nWi-Fi\nBluetooth\nDisplay"))
        assertFalse(ScreenSight.isLockScreenText(null))
        assertFalse(ScreenSight.isLockScreenText(""))
        assertFalse(ScreenSight.isLockScreenText("   "))
    }

    @Test fun allowRuleCapturedForBusinessChat() {
        assertNotNull(LearnEngine.allowRuleFrom("wholesaler ka chat hamesha padh sakta hai"))
        assertNull(LearnEngine.allowRuleFrom("wholesaler ka chat mat padhna"))
        assertNull(LearnEngine.allowRuleFrom("kya tum wholesaler ka chat padh sakte ho?"))
        assertNull(LearnEngine.allowRuleFrom("aaj kuch khana khaya"))
    }

    @Test fun forbiddenChatBlockedUnlessAllowed() {
        assertEquals(
            "wholesaler",
            LearnEngine.forbiddenChatNamed(
                "WhatsApp kholo wholesaler ko DM karo",
                listOf("(rule) wholesaler ka chat mat padhna")
            )
        )
        assertNull(
            LearnEngine.forbiddenChatNamed(
                "WhatsApp kholo wholesaler ko DM karo",
                listOf(
                    "(rule) wholesaler ka chat mat padhna",
                    "(allow) wholesaler ka chat hamesha padh sakta hai"
                )
            )
        )
        assertNull(
            LearnEngine.forbiddenChatNamed(
                "WhatsApp kholo Rahul ko call karo",
                listOf("(rule) wholesaler ka chat mat padhna")
            )
        )
        assertNull(
            LearnEngine.forbiddenChatNamed(
                "torch on karo",
                listOf("(rule) wholesaler ka chat mat padhna")
            )
        )
    }

    @Test fun secretScreenMarkersDetect() {
        assertTrue(ScreenSight.isLockScreenText("Render environment variables\nKEY=****"))
        assertTrue(ScreenSight.isLockScreenText("Archived chats"))
        assertTrue(ScreenSight.isLockScreenText("Login\n[password]"))
        assertFalse(ScreenSight.isLockScreenText("Render pricing plans"))
    }
}
