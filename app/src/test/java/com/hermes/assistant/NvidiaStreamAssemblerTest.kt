package com.hermes.assistant

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NvidiaStreamAssemblerTest {

    @Test
    fun contentFragmentsConcatenateInOrder() {
        val assembler = NvidiaStreamAssembler()
        assembler.feed("""{"choices":[{"delta":{"role":"assistant","content":"Hel"}}]}""")
        assembler.feed("""{"choices":[{"delta":{"content":"lo "}}]}""")
        assembler.feed("""{"choices":[{"delta":{"content":"world"},"finish_reason":"stop"}]}""")
        val response = assembler.toResponse()
        val message = response.getJSONArray("choices").getJSONObject(0).getJSONObject("message")
        assertEquals("Hello world", message.getString("content"))
        assertEquals("stop", response.getJSONArray("choices").getJSONObject(0).getString("finish_reason"))
        assertFalse(message.has("tool_calls"))
    }

    @Test
    fun toolCallFragmentsAssembleAcrossDeltas() {
        val assembler = NvidiaStreamAssembler()
        assembler.feed("""{"choices":[{"delta":{"role":"assistant","tool_calls":[{"index":0,"id":"call_1","function":{"name":"search_tools","arguments":""}}]}}]}""")
        assembler.feed("{\"choices\":[{\"delta\":{\"tool_calls\":[{\"index\":0,\"function\":{\"arguments\":\"{\\\"que\"}}]}}]}")
        assembler.feed("""{"choices":[{"delta":{"tool_calls":[{"index":0,"function":{"arguments":"ry\":\"date\"}"}}]}}]}""")
        assembler.feed("""{"choices":[{"delta":{},"finish_reason":"tool_calls"}]}""")
        val response = assembler.toResponse()
        val choice = response.getJSONArray("choices").getJSONObject(0)
        assertEquals("tool_calls", choice.getString("finish_reason"))
        val call = choice.getJSONObject("message").getJSONArray("tool_calls").getJSONObject(0)
        assertEquals("function", call.getString("type"))
        assertEquals("call_1", call.getString("id"))
        assertEquals("search_tools", call.getJSONObject("function").getString("name"))
        val args = JSONObject(call.getJSONObject("function").getString("arguments"))
        assertEquals("date", args.getString("query"))
    }

    @Test
    fun ultraRespondAnswerSurvivesDeltaSplit() {
        val assembler = NvidiaStreamAssembler()
        assembler.feed("""{"choices":[{"delta":{"tool_calls":[{"index":0,"id":"c1","function":{"name":"respond","arguments":""}}]}}]}""")
        assembler.feed("{\"choices\":[{\"delta\":{\"tool_calls\":[{\"index\":0,\"function\":{\"arguments\":\"{\\\"answer\\\":\\\"Nam\"}}]}}]}")
        assembler.feed("""{"choices":[{"delta":{"tool_calls":[{"index":0,"function":{"arguments":"aste, Vyom!\"}"}}]}}]}""")
        assembler.feed("""{"choices":[{"delta":{},"finish_reason":"tool_calls"}]}""")
        val response = assembler.toResponse()
        val fn = response.getJSONArray("choices").getJSONObject(0).getJSONObject("message")
            .getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function")
        assertEquals("respond", fn.getString("name"))
        assertEquals("Namaste, Vyom!", JSONObject(fn.getString("arguments")).getString("answer"))
    }

    @Test
    fun usageOnlyAndMalformedChoiceChunksAreIgnored() {
        val assembler = NvidiaStreamAssembler()
        assembler.feed("""{"id":"x","usage":{"total_tokens":5}}""")
        assembler.feed("""{"choices":[]}""")
        assembler.feed("""{"choices":[{"delta":{"content":"ok"}}]}""")
        assembler.feed("""{"choices":[{"delta":{},"finish_reason":"stop"}]}""")
        val response = assembler.toResponse()
        val choice = response.getJSONArray("choices").getJSONObject(0)
        assertEquals("ok", choice.getJSONObject("message").getString("content"))
        assertFalse(choice.getJSONObject("message").has("tool_calls"))
        assertEquals("stop", choice.getString("finish_reason"))
    }

    @Test
    fun emptyStreamStillBuildsParseableEnvelope() {
        val assembler = NvidiaStreamAssembler()
        val response = assembler.toResponse()
        val message = response.getJSONArray("choices").getJSONObject(0).getJSONObject("message")
        assertEquals("", message.getString("content"))
        assertFalse(message.has("tool_calls"))
    }

    @Test
    fun partialContentExposesAccumulatedText() {
        val assembler = NvidiaStreamAssembler()
        assembler.feed("""{"choices":[{"delta":{"content":"one "}}]}""")
        assertEquals("one ", assembler.partialContent)
        assembler.feed("""{"choices":[{"delta":{"content":"two"}}]}""")
        assertEquals("one two", assembler.partialContent)
        assertTrue(assembler.partialContent.startsWith("one"))
    }

    @Test
    fun sseParserAndAssemblerWorkTogether() {
        val parser = NvidiaSseParser()
        val assembler = NvidiaStreamAssembler()
        val stream = "data: {\"choices\":[{\"delta\":{\"content\":\"A\"}}]}\n\n" +
            "data: {\"choices\":[{\"delta\":{\"content\":\"B\"},\"finish_reason\":\"stop\"}]}\n\n" +
            ": keepalive\n\n" +
            "data: [DONE]\n\n"
        val payloads = parser.feed(stream) + parser.finish()
        payloads.forEach { assembler.feed(it) }
        assertTrue(parser.done)
        val response = assembler.toResponse()
        assertEquals("AB", response.getJSONArray("choices").getJSONObject(0)
            .getJSONObject("message").getString("content"))
        assertEquals("stop", response.getJSONArray("choices").getJSONObject(0).getString("finish_reason"))
    }
}
