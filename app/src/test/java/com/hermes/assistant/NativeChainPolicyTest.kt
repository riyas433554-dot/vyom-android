package com.hermes.assistant

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** N: casual multi-step chains ("brightness badha de thoda aur volume up kar do"). */
class NativeChainPolicyTest {

    @Test fun twoSegmentCasualChainValidates() {
        val chain = BrainPolicy.nativeChain("brightness badha de thoda aur volume up kar do")
        assertNotNull(chain)
        assertEquals(
            listOf(ActionEngine.Operation.BRIGHTNESS_DELTA, ActionEngine.Operation.VOLUME_DELTA),
            chain!!.map { it.operation }
        )
        assertEquals(
            BrainPolicy.Request(BrainPolicy.Tool.NATIVE, "brightness badha de thoda aur volume up kar do"),
            BrainPolicy.request("brightness badha de thoda aur volume up kar do")
        )
    }

    @Test fun threeSegmentChainWithCasualTorch() {
        val chain = BrainPolicy.nativeChain("volume up, torch on kar do and brightness badha de")
        assertNotNull(chain)
        assertEquals(
            listOf(
                ActionEngine.Operation.VOLUME_DELTA,
                ActionEngine.Operation.TORCH,
                ActionEngine.Operation.BRIGHTNESS_DELTA
            ),
            chain!!.map { it.operation }
        )
    }

    @Test fun anyUnrecognizedSegmentRejectsWholeChain() {
        assertNull(BrainPolicy.nativeChain("volume up and send a message to Rahul"))
        assertNull(BrainPolicy.request("Volume up and send a message"))
        assertNull(BrainPolicy.nativeChain("volume up and call mom"))
        assertNull(BrainPolicy.nativeChain("open youtube and volume up"))
    }

    @Test fun questionsAndSinglesAreNotChains() {
        assertNull(BrainPolicy.nativeChain("how do i turn on torch and volume up"))
        assertNull(BrainPolicy.nativeChain("volume up"))
        assertNull(BrainPolicy.nativeChain("turn on torch"))
    }

    @Test fun modelNativeToolCallAcceptsChain() {
        val req = BrainPolicy.requestFromToolCall(
            "native",
            JSONObject().put("command", "volume up and turn on torch")
        )
        assertNotNull(req)
        assertEquals(BrainPolicy.Tool.NATIVE, req!!.tool)
        assertEquals("volume up and turn on torch", req.target)
    }

    @Test fun brightnessThodaKamDecreasesNotIncreases() {
        // Regression: "thoda" sits in the increase word-set, so before the
        // order swap "brightness thoda kam kar do" wrongly raised brightness.
        val down = ActionEngine.classify("brightness thoda kam kar do")
        assertEquals(ActionEngine.Operation.BRIGHTNESS_DELTA, down?.operation)
        assertEquals(-1, down?.value)
        val up = ActionEngine.classify("brightness thoda badha de")
        assertEquals(ActionEngine.Operation.BRIGHTNESS_DELTA, up?.operation)
        assertEquals(1, up?.value)
    }

    @Test fun casualTorchPhrasesClassify() {
        val on = ActionEngine.classify("torch on kar do")
        assertEquals(ActionEngine.Operation.TORCH, on?.operation)
        assertEquals(1, on?.value)
        val off = ActionEngine.classify("torch band kar do")
        assertEquals(ActionEngine.Operation.TORCH, off?.operation)
        assertEquals(0, off?.value)
    }
}
