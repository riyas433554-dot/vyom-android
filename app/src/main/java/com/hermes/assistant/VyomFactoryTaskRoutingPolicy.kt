package com.hermes.assistant

/** Explicit task-to-system routing; an absent marker preserves legacy self-update routing. */
internal object VyomFactoryTaskRoutingPolicy {
    private const val MARKER = "<!-- VYOM_FACTORY_SYSTEM:"
    private val markerPattern = Regex("<!--\\s*VYOM_FACTORY_SYSTEM:([a-z][a-z0-9_.-]{0,63})\\s*-->")

    fun systemId(taskBody: String): String {
        val matches = markerPattern.findAll(taskBody).toList()
        if (matches.size > 1) throw SecurityException("Task contains multiple system-routing markers")
        if (matches.isEmpty()) {
            if (taskBody.contains(MARKER)) throw SecurityException("Task contains a malformed system-routing marker")
            return VyomFactoryWorkerBindingPolicy.SYSTEM_ID
        }
        val id = matches.single().groupValues[1]
        if (id !in setOf(VyomFactoryWorkerBindingPolicy.SYSTEM_ID, VyomFactoryAutopolisBindingPolicy.SYSTEM_ID)) {
            throw SecurityException("Task targets an unregistered execution system")
        }
        return id
    }
}
