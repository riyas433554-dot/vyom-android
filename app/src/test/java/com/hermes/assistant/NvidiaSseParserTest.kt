package com.hermes.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** G5-1: SSE framing must survive chunk splits, keepalives and the [DONE] terminal. */
class NvidiaSseParserTest {

    @Test fun singleEventInOneChunk() {
        val parser = NvidiaSseParser()
        assertEquals(listOf("""{"a":1}"""), parser.feed("""data: {"a":1}""" + "\n\n"))
        assertFalse(parser.done)
    }

    @Test fun lineSplitAcrossNetworkReads() {
        val parser = NvidiaSseParser()
        assertEquals(emptyList<String>(), parser.feed("""data: {"a""""))
        assertEquals(emptyList<String>(), parser.feed(""":1}""" + "\n"))
        assertEquals(listOf("""{"a":1}"""), parser.feed("\n"))
    }

    @Test fun splitExactlyAtBlankLineBoundary() {
        val parser = NvidiaSseParser()
        assertEquals(emptyList<String>(), parser.feed("data: x\n"))
        assertEquals(listOf("x"), parser.feed("\n"))
    }

    @Test fun multipleEventsInOneChunk() {
        val parser = NvidiaSseParser()
        val events = parser.feed("data: one\n\ndata: two\n\n")
        assertEquals(listOf("one", "two"), events)
    }

    @Test fun keepaliveCommentsProduceNoEvents() {
        val parser = NvidiaSseParser()
        assertEquals(emptyList<String>(), parser.feed(": ping\n\n"))
        assertEquals(emptyList<String>(), parser.feed(": ping\n"))
        assertEquals(listOf("real"), parser.feed("data: real\n\n"))
    }

    @Test fun doneTerminalSetsFlagAndIsNotAPayload() {
        val parser = NvidiaSseParser()
        assertEquals(emptyList<String>(), parser.feed("data: [DONE]\n\n"))
        assertTrue(parser.done)
    }

    @Test fun crlfLineEndingsAreAccepted() {
        val parser = NvidiaSseParser()
        assertEquals(listOf("x"), parser.feed("data: x\r\n\r\n"))
    }

    @Test fun multipleDataLinesJoinWithNewline() {
        val parser = NvidiaSseParser()
        assertEquals(listOf("a\nb"), parser.feed("data: a\ndata: b\n\n"))
    }

    @Test fun nonDataFieldsAreIgnored() {
        val parser = NvidiaSseParser()
        val events = parser.feed("event: foo\nid: 3\nretry: 5\ndata: y\n\n")
        assertEquals(listOf("y"), events)
    }

    @Test fun finishFlushesPendingEventWithoutBlankLine() {
        val parser = NvidiaSseParser()
        assertEquals(emptyList<String>(), parser.feed("data: z\n"))
        assertEquals(listOf("z"), parser.finish())
        assertEquals(emptyList<String>(), parser.finish())
    }

    @Test fun nvidiaStyleStreamFixture() {
        val parser = NvidiaSseParser()
        val chunks = listOf(
            """data: {"id":"c1","choices":[{"delta":{"content":"Hel"}}]}""" + "\n\n",
            """data: {"id":"c1","choices":[{"delta":{"content":"lo"}}]}""" + "\n\n",
            """data: {"id":"c1","choices":[{"delta":{"tool_calls":[{"function":{"name":"respond"}}]}}],"finish_reason":"tool_calls"}""" + "\n\n",
            "data: [DONE]\n\n"
        )
        val payloads = chunks.flatMap { parser.feed(it) }
        assertEquals(3, payloads.size)
        assertTrue(payloads[0].contains("Hel"))
        assertTrue(payloads[2].contains("tool_calls"))
        assertTrue(parser.done)
    }

    @Test fun emptyDataFieldIsStillAnEvent() {
        val parser = NvidiaSseParser()
        assertEquals(listOf(""), parser.feed("data:\n\n"))
    }
}
