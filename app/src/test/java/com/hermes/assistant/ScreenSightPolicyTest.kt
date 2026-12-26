package com.hermes.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenSightPolicyTest {
    @Test fun diffIdenticalIsZero() {
        val a = intArrayOf(10, 20, 30, 40)
        assertEquals(0.0, ScreenSight.meanAbsDiff(a, a.copyOf()), 0.001)
    }

    @Test fun diffOppositeIsFullRange() {
        val a = intArrayOf(0, 0, 0)
        val b = intArrayOf(255, 255, 255)
        assertEquals(255.0, ScreenSight.meanAbsDiff(a, b), 0.001)
    }

    @Test fun diffAveragesAbsoluteValues() {
        val a = intArrayOf(100, 100, 100, 100)
        val b = intArrayOf(110, 90, 100, 120)
        // diffs 10,10,0,20 -> mean 10
        assertEquals(10.0, ScreenSight.meanAbsDiff(a, b), 0.001)
    }

    @Test fun diffSizeMismatchIsMax() {
        assertEquals(Double.MAX_VALUE, ScreenSight.meanAbsDiff(intArrayOf(1), intArrayOf(1, 2)), 0.0)
        assertEquals(Double.MAX_VALUE, ScreenSight.meanAbsDiff(intArrayOf(), intArrayOf()), 0.0)
    }

    @Test fun firstFrameAlwaysSends() {
        assertTrue(ScreenSight.shouldSendVision(0.0, 0L, isFirstSend = true))
    }

    @Test fun heartbeatAlwaysSends() {
        assertTrue(ScreenSight.shouldSendVision(0.0, ScreenSight.HEARTBEAT_MS, isFirstSend = false))
        assertTrue(ScreenSight.shouldSendVision(0.0, ScreenSight.HEARTBEAT_MS + 5000, isFirstSend = false))
    }

    @Test fun changeSendsAfterMinGap() {
        assertTrue(ScreenSight.shouldSendVision(20.0, ScreenSight.MIN_SEND_GAP_MS, isFirstSend = false))
        assertTrue(ScreenSight.shouldSendVision(ScreenSight.CHANGE_THRESHOLD, 5000, isFirstSend = false))
    }

    @Test fun changeTooSoonIsHeld() {
        assertFalse(ScreenSight.shouldSendVision(250.0, ScreenSight.MIN_SEND_GAP_MS - 1, isFirstSend = false))
    }

    @Test fun noChangeNoSend() {
        assertFalse(ScreenSight.shouldSendVision(0.0, 2000, isFirstSend = false))
        assertFalse(ScreenSight.shouldSendVision(ScreenSight.CHANGE_THRESHOLD - 0.1, 3000, isFirstSend = false))
    }

    @Test fun cadenceConstants() {
        // ~3 fps capture target, throttle well below the capture rate.
        assertEquals(300L, ScreenSight.CAPTURE_INTERVAL_MS)
        assertTrue(ScreenSight.MIN_SEND_GAP_MS > ScreenSight.CAPTURE_INTERVAL_MS)
        assertTrue(ScreenSight.MAX_RUN_MS >= 5 * 60 * 1000L)
        // Video mode delivers faster than the screenshot cadence.
        assertTrue(ScreenSight.VIDEO_FRAME_INTERVAL_MS < ScreenSight.CAPTURE_INTERVAL_MS)
        assertEquals(100L, ScreenSight.VIDEO_FRAME_INTERVAL_MS)
    }

    @Test fun visionChainStartsWithSuperAndIsDistinct() {
        assertEquals(BrainPolicy.SUPER, BrainPolicy.VISION_MODELS.first())
        assertEquals(BrainPolicy.VISION_MODELS.size, BrainPolicy.VISION_MODELS.distinct().size)
        assertTrue(BrainPolicy.VISION_MODELS.size >= 2)
    }

    @Test fun instructionsNonEmpty() {
        assertTrue(ScreenSight.FIRST_INSTRUCTION.contains("frame"))
        assertTrue(ScreenSight.NEXT_INSTRUCTION.contains("BADLA"))
    }
}
