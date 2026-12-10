package com.hermes.assistant

import java.util.concurrent.ConcurrentHashMap

/** Tracks only active UI gestures so the UI Agent STOP button cannot cancel installs. */
internal class ShizukuUiRequestTracker {
    private val active = ConcurrentHashMap.newKeySet<String>()

    fun register(requestId: String): Boolean = active.add(requestId)

    fun complete(requestId: String): Boolean = active.remove(requestId)

    fun snapshot(): Set<String> = active.toSet()
}
