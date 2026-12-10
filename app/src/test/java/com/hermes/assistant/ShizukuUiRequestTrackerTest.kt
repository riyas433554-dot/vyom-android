package com.hermes.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShizukuUiRequestTrackerTest {
    @Test fun stopSnapshotContainsOnlyOutstandingUiActionsNotOtherShellWork() {
        val tracker = ShizukuUiRequestTracker()
        assertTrue(tracker.register("ui-1"))
        assertTrue(tracker.register("ui-2"))
        assertFalse(tracker.register("ui-1"))

        val attempted = mutableListOf<String>()
        val cancelled = ShizukuRequestCancellation.cancelOutstanding(
            remoteBinderAlive = true,
            requestIds = tracker.snapshot()
        ) { attempted += it }

        assertEquals(setOf("ui-1", "ui-2"), cancelled)
        assertEquals(cancelled, attempted.toSet())
        assertFalse("install-1" in cancelled)
    }

    @Test fun completedUiActionIsNotIncludedInLaterStopSnapshot() {
        val tracker = ShizukuUiRequestTracker()
        tracker.register("ui-completed")
        tracker.register("ui-running")
        assertTrue(tracker.complete("ui-completed"))
        assertFalse(tracker.complete("ui-completed"))

        assertEquals(setOf("ui-running"), tracker.snapshot())
    }
}
