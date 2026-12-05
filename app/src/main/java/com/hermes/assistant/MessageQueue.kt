package com.hermes.assistant

import java.util.ArrayDeque
import java.util.LinkedHashMap
import java.util.UUID
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException

internal enum class MessageStatus {
    QUEUED,
    RUNNING,
    DONE,
    ERROR
}

internal data class QueuedMessage(
    val id: String = UUID.randomUUID().toString(),
    val text: String,
    val status: MessageStatus = MessageStatus.QUEUED,
    val reply: String? = null,
    val error: String? = null
)

internal class MessageQueue(
    private val executor: Executor,
    private val send: (String) -> String,
    private val onUpdate: (QueuedMessage) -> Unit,
    private val onAuthRequired: () -> Unit = {}
) {
    private val lock = Any()
    private val pending = ArrayDeque<QueuedMessage>()
    private val messages = LinkedHashMap<String, QueuedMessage>()
    private var active = false
    private var paused = false
    private var closed = false

    fun enqueue(text: String): QueuedMessage {
        require(text.isNotBlank()) { "Message cannot be blank" }
        val message = QueuedMessage(text = text)
        synchronized(lock) {
            check(!closed) { "Message queue is closed" }
            messages[message.id] = message
            pending.addLast(message)
        }
        onUpdate(message)
        processNext()
        return message
    }

    fun snapshot(): List<QueuedMessage> = synchronized(lock) {
        messages.values.toList()
    }

    fun resume() {
        synchronized(lock) {
            if (closed) return
            paused = false
        }
        processNext()
    }

    fun close() {
        synchronized(lock) {
            closed = true
            pending.clear()
        }
    }

    fun isAcceptingMessages(): Boolean = synchronized(lock) { !closed }

    private fun processNext() {
        val next = synchronized(lock) {
            if (closed || paused || active || pending.isEmpty()) return
            active = true
            val queued = pending.removeFirst()
            queued.copy(status = MessageStatus.RUNNING).also {
                messages[it.id] = it
            }
        }
        onUpdate(next)

        try {
            executor.execute {
                var authRequired = false
                val finished = try {
                    next.copy(status = MessageStatus.DONE, reply = send(next.text))
                } catch (_: SessionExpiredException) {
                    authRequired = true
                    next.copy(
                        status = MessageStatus.ERROR,
                        error = "Session expired. Pair Vyom again."
                    )
                } catch (error: Exception) {
                    next.copy(
                        status = MessageStatus.ERROR,
                        error = error.message ?: "Request failed"
                    )
                }

                synchronized(lock) {
                    messages[finished.id] = finished
                    active = false
                    if (authRequired) paused = true
                }
                onUpdate(finished)

                if (authRequired) onAuthRequired() else processNext()
            }
        } catch (error: RejectedExecutionException) {
            val failed = next.copy(
                status = MessageStatus.ERROR,
                error = "Message executor is unavailable"
            )
            synchronized(lock) {
                messages[failed.id] = failed
                active = false
            }
            onUpdate(failed)
        }
    }
}
