package com.hermes.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class VyomWakeGateTest {
    @Before fun reset() = VyomWakeGate.resetForTest()

    @Test fun finalWakeTextFires() {
        assertTrue(VyomWakeGate.tryFire("hey vyom", nowMs = 1_000, isPartial = false))
    }

    @Test fun hearVariantsFire() {
        assertTrue(VyomWakeGate.isWakeText("hello vium there"))
        assertTrue(VyomWakeGate.isWakeText("vyom, stop"))
        assertFalse(VyomWakeGate.isWakeText("nothing relevant here"))
    }

    @Test fun partialNeedsTwoSightings() {
        assertFalse(VyomWakeGate.tryFire("hey vium", nowMs = 1_000, isPartial = true))
        assertTrue(VyomWakeGate.tryFire("hey vium", nowMs = 1_500, isPartial = true))
    }

    @Test fun partialWindowExpires() {
        assertFalse(VyomWakeGate.tryFire("hey vyom", nowMs = 1_000, isPartial = true))
        assertFalse(VyomWakeGate.tryFire("hey vyom", nowMs = 5_000, isPartial = true))
    }

    @Test fun cooldownStopsDoubleFire() {
        assertTrue(VyomWakeGate.tryFire("vyom", nowMs = 1_000, isPartial = false))
        assertFalse(VyomWakeGate.tryFire("vyom", nowMs = 2_000, isPartial = false))
        assertTrue(VyomWakeGate.tryFire("vyom", nowMs = 6_000, isPartial = false))
    }

    @Test fun ttsSpeakingSuppresses() {
        VyomWakeGate.ttsPlaying = true
        assertFalse(VyomWakeGate.tryFire("hey vyom", nowMs = 1_000, isPartial = false))
        VyomWakeGate.ttsPlaying = false
        assertTrue(VyomWakeGate.tryFire("hey vyom", nowMs = 1_000, isPartial = false))
    }

    @Test fun normalizeStripsPunctuationAndCase() {
        assertEquals("hey vyom", VyomWakeGate.normalize("Hey, Vyom!"))
        assertEquals("vyom", VyomWakeGate.normalize("  VYOM?  "))
    }
}
