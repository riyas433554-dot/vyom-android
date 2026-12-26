package com.hermes.assistant

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Batch V fixes: native command normalization, Roman->Devanagari TTS routing, stale remap. */
class BatchVTest {

    @Test fun nativeVariantsNormalize() {
        assertEquals("torch on", BrainPolicy.normalizeNativeCommand("torch_on"))
        assertEquals("volume up", BrainPolicy.normalizeNativeCommand("VOLUME-UP"))
        assertEquals("mute karo", BrainPolicy.normalizeNativeCommand("please mute karo"))
        assertEquals("set timer for 2 minutes", BrainPolicy.normalizeNativeCommand("do minute ka timer lagao"))
    }

    @Test fun nativeHinglishVariantsExecute() {
        assertEquals(ActionEngine.Operation.TORCH, BrainPolicy.nativeAction("flashlight on")?.operation)
        assertEquals(1, BrainPolicy.nativeAction("flashlight on")?.value)
        assertEquals(ActionEngine.Operation.TORCH, BrainPolicy.nativeAction("torch band karo")?.operation)
        assertEquals(0, BrainPolicy.nativeAction("torch band karo")?.value)
        assertEquals(ActionEngine.Operation.VOLUME_MUTE, BrainPolicy.nativeAction("mute karo")?.operation)
        assertEquals(ActionEngine.Operation.VOLUME_DELTA, BrainPolicy.nativeAction("volume kam karo")?.operation)
        assertEquals(-1, BrainPolicy.nativeAction("volume kam karo")?.value)
        assertEquals(ActionEngine.Operation.SET_TIMER, BrainPolicy.nativeAction("do minute ka timer lagao")?.operation)
        assertEquals(120, BrainPolicy.nativeAction("do minute ka timer lagao")?.value)
    }

    @Test fun nativeToolCallCoercesVariants() {
        val req = BrainPolicy.requestFromToolCall("native", JSONObject().put("command", "Torch_On"))
        assertNotNull(req)
        assertEquals(BrainPolicy.Tool.NATIVE, req?.tool)
        assertEquals("torch on", req?.target)
        assertNull(BrainPolicy.requestFromToolCall("native", JSONObject().put("command", "send a message to rahul")))
    }

    @Test fun nativeChainHinglish() {
        val chain = BrainPolicy.nativeChain("torch on karo aur volume badhao")
        assertNotNull(chain)
        assertEquals(2, chain?.size)
    }

    @Test fun panelToolSchemaValidates() {
        val req = BrainPolicy.requestFromToolCall(
            "panel",
            JSONObject().put("title", "Report").put("body", "Game ready hai, test karke dikhao.")
        )
        assertNotNull(req)
        assertEquals(BrainPolicy.Tool.PANEL, req?.tool)
        assertEquals("Report", req?.target)
        assertNull(BrainPolicy.requestFromToolCall("panel", JSONObject().put("title", "  ")))
        assertNotNull(ToolSearch.detailFor(BrainPolicy.Tool.PANEL))
    }

    @Test fun romanHindiTransliteration() {
        assertEquals("\u092e\u0947\u0930\u093e \u0928\u093e\u092e \u0938\u092e\u093f\u092e \u0939\u0948", RomanHindi.toDevanagari("mera naam samim hai"))
        assertTrue(RomanHindi.toDevanagari("kaise ho tum").contains("\u0915\u0948\u0938\u0947"))
        assertTrue(RomanHindi.toDevanagari("mujhe samjhao").contains("\u092e\u0941\u091d\u0947"))
        assertTrue(RomanHindi.toDevanagari("chahiye").contains("\u091a\u093e\u0939\u093f\u090f"))
    }

    @Test fun hinglishDetectionForVoiceRouting() {
        assertTrue(RomanHindi.isHinglish("photosynthesis samjhao ek line me"))
        assertTrue(RomanHindi.isHinglish("mera naam samim hai"))
        assertFalse(RomanHindi.isHinglish("explain photosynthesis in detail please"))
        assertFalse(RomanHindi.isHinglish("open the settings page now"))
    }

    @Test fun staleNodeRemapByFingerprint() {
        val old = listOf("a", "b", "c")
        assertEquals(1, UiAgentPolicy.remapByFingerprint(old, listOf("x", "b"), 1))
        assertEquals(-1, UiAgentPolicy.remapByFingerprint(old, listOf("x", "y"), 1))
        assertEquals(-1, UiAgentPolicy.remapByFingerprint(old, listOf("a"), 7))
        assertEquals(-1, UiAgentPolicy.remapByFingerprint(listOf(""), listOf(""), 0))
    }
}
