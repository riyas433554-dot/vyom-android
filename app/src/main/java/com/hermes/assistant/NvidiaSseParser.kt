package com.hermes.assistant

/**
 * Incremental Server-Sent Events reader for NVIDIA streaming completions.
 *
 * Pure Kotlin, no I/O: the network layer feeds raw chunks — which may split
 * a line anywhere across TCP reads — and receives completed `data:` payloads
 * in order. Follows the SSE grammar: blank line dispatches an event, `:`
 * lines are keepalive comments, `event:`/`id:`/`retry:` fields are ignored,
 * multiple `data:` lines in one event join with `\n`, and LF or CRLF line
 * endings are accepted. The terminal `data: [DONE]` sets [done] and is not
 * returned as a payload.
 */
internal class NvidiaSseParser {
    private val pending = StringBuilder()
    private var dataLines = mutableListOf<String>()

    /** True once the terminal `[DONE]` payload has been seen. */
    var done = false
        private set

    /** Feed one raw chunk; returns data payloads whose events completed inside it. */
    fun feed(chunk: String): List<String> {
        pending.append(chunk)
        val events = mutableListOf<String>()
        while (true) {
            val newline = pending.indexOf('\n')
            if (newline < 0) break
            val line = pending.substring(0, newline).removeSuffix("\r")
            pending.delete(0, newline + 1)
            handleLine(line, events)
        }
        return events
    }

    /** Connection closed: dispatch a final event that never saw its blank line. */
    fun finish(): List<String> {
        val events = mutableListOf<String>()
        if (pending.isNotEmpty()) {
            val line = pending.toString().removeSuffix("\r")
            pending.setLength(0)
            handleLine(line, events)
        }
        dispatch(events)
        return events
    }

    private fun handleLine(line: String, events: MutableList<String>) {
        if (line.isEmpty()) {
            dispatch(events)
            return
        }
        if (line.startsWith(":")) return // SSE comment / keepalive
        val colon = line.indexOf(':')
        val field = if (colon < 0) line else line.substring(0, colon)
        if (field != "data") return
        var value = if (colon < 0) "" else line.substring(colon + 1)
        if (value.startsWith(" ")) value = value.substring(1)
        dataLines.add(value)
    }

    private fun dispatch(events: MutableList<String>) {
        if (dataLines.isEmpty()) return
        val payload = dataLines.joinToString("\n")
        dataLines = mutableListOf()
        if (payload == "[DONE]") done = true else events.add(payload)
    }
}
