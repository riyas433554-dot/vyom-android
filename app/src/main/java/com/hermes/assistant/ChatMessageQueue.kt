package com.hermes.assistant

import java.util.ArrayDeque
import java.util.LinkedHashMap
import java.util.UUID

enum class ChatMessageStatus {
    QUEUED,
    RUNNING,
    DONE,
    ERROR
}

data class ChatMessage(
    val id: String,
    val text: String,
    var status: ChatMessageStatus = ChatMessageStatus.QUEUED,
    var reply: String? = null,
    var error: String? = null
)

class ChatMessageQueue {
    private val pending = ArrayDeque<ChatMessage>()
    private val messages = LinkedHashMap<String, ChatMessage>()
    private var activeMessageId: String? = null

    @Synchronized
    fun enqueue(text: String): ChatMessage {
        require(text.isNotBlank()) { "Message cannot be blank" }
        val message = ChatMessage(id = UUID.randomUUID().toString(), text = text)
        pending.addLast(message)
        messages[message.id] = message
        return message.copy()
    }

    @Synchronized
    fun startNext(): ChatMessage? {
        if (activeMessageId != null) return null
        val next = pending.pollFirst() ?: return null
        next.status = ChatMessageStatus.RUNNING
        activeMessageId = next.id
        return next.copy()
    }

    @Synchronized
    fun complete(id: String, reply: String) {
        val message = requireActive(id)
        message.reply = reply
        message.error = null
        message.status = ChatMessageStatus.DONE
        activeMessageId = null
    }

    @Synchronized
    fun fail(id: String, error: String) {
        val message = requireActive(id)
        message.error = error
        message.reply = null
        message.status = ChatMessageStatus.ERROR
        activeMessageId = null
    }

    @Synchronized
    fun snapshot(): List<ChatMessage> = messages.values.map { it.copy() }

    @Synchronized
    fun hasPending(): Boolean = activeMessageId != null || pending.isNotEmpty()

    private fun requireActive(id: String): ChatMessage {
        require(activeMessageId == id) { "Message $id is not the active request" }
        return messages[id] ?: error("Unknown message $id")
    }
}
