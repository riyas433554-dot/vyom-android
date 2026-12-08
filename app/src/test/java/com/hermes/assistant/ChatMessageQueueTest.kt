package com.hermes.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatMessageQueueTest {
    @Test
    fun rapidMessagesAreAcceptedAndProcessedInOrder() {
        val queue = ChatMessageQueue()
        val first = queue.enqueue("first")
        val second = queue.enqueue("second")
        val third = queue.enqueue("third")

        assertNotEquals(first.id, second.id)
        assertNotEquals(second.id, third.id)
        assertEquals(
            listOf(ChatMessageStatus.QUEUED, ChatMessageStatus.QUEUED, ChatMessageStatus.QUEUED),
            queue.snapshot().map { it.status }
        )

        val runningFirst = queue.startNext()
        assertNotNull(runningFirst)
        assertEquals(first.id, runningFirst?.id)
        assertEquals(ChatMessageStatus.RUNNING, queue.snapshot().first().status)
        assertNull("Only one request may run at a time", queue.startNext())

        queue.complete(first.id, "first reply")
        val runningSecond = queue.startNext()
        assertEquals(second.id, runningSecond?.id)
        queue.complete(second.id, "second reply")

        val runningThird = queue.startNext()
        assertEquals(third.id, runningThird?.id)
        queue.complete(third.id, "third reply")

        val completed = queue.snapshot()
        assertEquals(listOf("first", "second", "third"), completed.map { it.text })
        assertEquals(listOf("first reply", "second reply", "third reply"), completed.map { it.reply })
        assertTrue(completed.all { it.status == ChatMessageStatus.DONE })
        assertFalse(queue.hasPending())
    }

    @Test
    fun oneFailedMessageDoesNotChangeOtherMessageStatuses() {
        val queue = ChatMessageQueue()
        val first = queue.enqueue("fails")
        val second = queue.enqueue("succeeds")

        assertEquals(first.id, queue.startNext()?.id)
        queue.fail(first.id, "network unavailable")

        assertEquals(second.id, queue.startNext()?.id)
        queue.complete(second.id, "recovered")

        val messages = queue.snapshot()
        assertEquals(ChatMessageStatus.ERROR, messages[0].status)
        assertEquals("network unavailable", messages[0].error)
        assertEquals(ChatMessageStatus.DONE, messages[1].status)
        assertEquals("recovered", messages[1].reply)
    }

    @Test
    fun rejectsBlankMessagesAndUnknownCompletionIds() {
        val queue = ChatMessageQueue()
        try {
            queue.enqueue("   ")
            throw AssertionError("Blank message should be rejected")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }

        try {
            queue.complete("unknown", "reply")
            throw AssertionError("Unknown message should be rejected")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
    }
}
