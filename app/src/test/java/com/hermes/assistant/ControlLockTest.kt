package com.hermes.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ControlLockTest {
    @Test fun futureUntilNotExpired() { assertFalse(ControlLock.isExpired(1000L, 121000L, 61000L)) }
    @Test fun pastUntilExpired() { assertTrue(ControlLock.isExpired(1000L, 121000L, 122000L)) }
    @Test fun legacyZeroZeroExpired() { assertTrue(ControlLock.isExpired(0L, 0L, 999999999L)) }
    @Test fun legacyRecentSinceNotExpired() { assertFalse(ControlLock.isExpired(500000L, 0L, 560000L)) }
    @Test fun legacyOldSinceExpired() { assertTrue(ControlLock.isExpired(500000L, 0L, 700000L)) }
    @Test fun remainingCounts() {
        assertEquals(60000L, ControlLock.remainingMs(1000L, 121000L, 61000L))
        assertEquals(0L, ControlLock.remainingMs(0L, 0L, 5000L))
    }
}
