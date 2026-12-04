package com.hermes.assistant

import java.util.ArrayDeque
import java.util.concurrent.Executor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageQueueTest {
    private class ManualExecutor : Executor {
        private val pending = ArrayDeque<Runnable>()
        val size: Int get() = pending.size

        override fun execute(command: Runnable) {
            pending.addLast(command)
        }

        fun runNext() {
            pending.removeFirst().run()
        }
    }

    @Test
    fun rapidMessagesAreQueuedAndProcessedInFifoOrder() {
        val executor = ManualExecutor()
        val sent = mutableListOf<String>()
        val queue = MessageQueue(executor, { text ->
            sent += text
            "reply:$text"
        }, {})

        val first = queue.enqueue("one")
        val second = queue.enqueue("two")
        val third = queue.enqueue("three")

        assertEquals(MessageStatus.RUNNING, queue.snapshot().first { it.id == first.id }.status)
        assertEquals(MessageStatus.QUEUED, queue.snapshot().first { it.id == second.id }.status)
        assertEquals(MessageStatus.QUEUED, queue.snapshot().first { it.id == third.id }.status)
        assertEquals(1, executor.size)

        executor.runNext()
        assertEquals(listOf("one"), sent)
        assertEquals(MessageStatus.DONE, queue.snapshot().first { it.id == first.id }.status)
        assertEquals("reply:one", queue.snapshot().first { it.id == first.id }.reply)
        assertEquals(MessageStatus.RUNNING, queue.snapshot().first { it.id == second.id }.status)

        executor.runNext()
        executor.runNext()

        assertEquals(listOf("one", "two", "three"), sent)
        assertTrue(queue.snapshot().all { it.status == MessageStatus.DONE })
    }

    @Test
    fun oneFailedMessageDoesNotPreventTheNextMessageFromRunning() {
        val executor = ManualExecutor()
        val queue = MessageQueue(executor, { text ->
            if (text == "bad") error("temporary failure")
            "reply:$text"
        }, {})

        val failed = queue.enqueue("bad")
        val next = queue.enqueue("good")

        executor.runNext()

        assertEquals(MessageStatus.ERROR, queue.snapshot().first { it.id == failed.id }.status)
        assertEquals(MessageStatus.RUNNING, queue.snapshot().first { it.id == next.id }.status)

        executor.runNext()
        assertEquals(MessageStatus.DONE, queue.snapshot().first { it.id == next.id }.status)
    }

    @Test
    fun unauthorizedResponsePausesQueueUntilPairingResumesIt() {
        val executor = ManualExecutor()
        var authRequired = false
        val queue = MessageQueue(
            executor = executor,
            send = { text ->
                if (text == "expired") throw SessionExpiredException()
                "reply:$text"
            },
            onUpdate = {},
            onAuthRequired = { authRequired = true }
        )

        val expired = queue.enqueue("expired")
        val waiting = queue.enqueue("waiting")

        executor.runNext()

        assertTrue(authRequired)
        assertEquals(MessageStatus.ERROR, queue.snapshot().first { it.id == expired.id }.status)
        assertEquals(MessageStatus.QUEUED, queue.snapshot().first { it.id == waiting.id }.status)
        assertEquals(0, executor.size)

        queue.resume()
        assertEquals(MessageStatus.RUNNING, queue.snapshot().first { it.id == waiting.id }.status)
        executor.runNext()
        assertEquals(MessageStatus.DONE, queue.snapshot().first { it.id == waiting.id }.status)
    }

    @Test
    fun closingQueuePreventsNewMessagesAndDropsPendingWork() {
        val executor = ManualExecutor()
        val queue = MessageQueue(executor, { "reply:$it" }, {})
        queue.enqueue("first")
        queue.enqueue("second")

        queue.close()
        executor.runNext()

        assertEquals(0, executor.size)
        assertEquals(MessageStatus.QUEUED, queue.snapshot().first { it.text == "second" }.status)
        assertFalse(queue.isAcceptingMessages())
    }
}
