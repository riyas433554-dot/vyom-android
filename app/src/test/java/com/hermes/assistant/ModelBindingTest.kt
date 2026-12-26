package com.hermes.assistant

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** C1: model-emitted tool calls are shape-validated by Kotlin; contact names resolve owner-side only. */
class ModelBindingTest {
    private fun args(vararg pairs: Pair<String, String>) = JSONObject().apply { pairs.forEach { (k, v) -> put(k, v) } }

    @Test fun validModelCallsBuildRequests() {
        assertEquals(BrainPolicy.Request(BrainPolicy.Tool.DEVICE, "open youtube and search cats"),
            BrainPolicy.requestFromToolCall("device", args("goal" to "open youtube and search cats")))
        assertEquals(BrainPolicy.Request(BrainPolicy.Tool.NATIVE, "volume up"),
            BrainPolicy.requestFromToolCall("native", args("command" to "volume up")))
        assertEquals(BrainPolicy.Request(BrainPolicy.Tool.WEB, "weather kolkata"),
            BrainPolicy.requestFromToolCall("web", args("query" to "weather kolkata")))
        assertEquals(BrainPolicy.Request(BrainPolicy.Tool.GITHUB, "owner/repo"),
            BrainPolicy.requestFromToolCall("github", args("repo" to "owner/repo")))
        assertEquals(BrainPolicy.Request(BrainPolicy.Tool.READ, "note.txt"),
            BrainPolicy.requestFromToolCall("read", args("file" to "note.txt")))
        assertEquals(BrainPolicy.Request(BrainPolicy.Tool.WRITE, "note.txt", "hello"),
            BrainPolicy.requestFromToolCall("write", args("file" to "note.txt", "content" to "hello")))
        assertEquals(BrainPolicy.Request(BrainPolicy.Tool.TERMUX, "date"),
            BrainPolicy.requestFromToolCall("termux", args("command" to "date")))
        assertEquals(BrainPolicy.Request(BrainPolicy.Tool.CALL, "9876543210"),
            BrainPolicy.requestFromToolCall("call", args("number" to "9876543210")))
        assertEquals(BrainPolicy.Request(BrainPolicy.Tool.SMS, "9876543210", "come home"),
            BrainPolicy.requestFromToolCall("sms", args("number" to "9876543210", "message" to "come home")))
        assertEquals(BrainPolicy.Request(BrainPolicy.Tool.CONFIG, "orb_overlay", "on"),
            BrainPolicy.requestFromToolCall("config", args("key" to "orb_overlay", "value" to "on")))
        assertEquals(BrainPolicy.Request(BrainPolicy.Tool.CONFIG, "wake_always_on", ""),
            BrainPolicy.requestFromToolCall("config", args("key" to "wake_always_on")))
    }

    @Test fun invalidModelCallsAreRejected() {
        assertNull(BrainPolicy.requestFromToolCall("unknown_tool", args("x" to "y")))
        assertNull(BrainPolicy.requestFromToolCall("termux", args("command" to "rm -rf /")))
        assertNull(BrainPolicy.requestFromToolCall("termux", args("command" to "cat /etc/passwd")))
        assertNull(BrainPolicy.requestFromToolCall("github", args("repo" to "../private")))
        assertNull(BrainPolicy.requestFromToolCall("read", args("file" to "../settings")))
        assertNull(BrainPolicy.requestFromToolCall("write", args("file" to "/tmp/x", "content" to "text")))
        assertNull(BrainPolicy.requestFromToolCall("write", args("file" to "note.txt")))
        assertNull(BrainPolicy.requestFromToolCall("sms", args("number" to "9876543210")))
        assertNull(BrainPolicy.requestFromToolCall("sms", args("number" to "9876543210", "message" to "")))
        assertNull(BrainPolicy.requestFromToolCall("call", args("number" to "12345abc")))
        assertNull(BrainPolicy.requestFromToolCall("device", args("goal" to "")))
        assertNull(BrainPolicy.requestFromToolCall("web", args("query" to "")))
        assertNull(BrainPolicy.requestFromToolCall("native", args("command" to "volume x")))
        assertNull(BrainPolicy.requestFromToolCall("config", args("key" to "factory_reset", "value" to "on")))
        assertNull(BrainPolicy.requestFromToolCall("config", args("key" to "orb_overlay", "value" to "explode")))
        assertNull(BrainPolicy.requestFromToolCall("config", args("value" to "on")))
        assertNull(BrainPolicy.requestFromToolCall("config", args("key" to "wake_always_on", "value" to "yes")))
    }

    @Test fun contactNamesAreValidTelecomTargetsButOnlyResolveOwnerSide() {
        assertEquals(BrainPolicy.Request(BrainPolicy.Tool.SMS, "Samim", "hi"),
            BrainPolicy.requestFromToolCall("sms", args("number" to "Samim", "message" to "hi")))
        assertEquals(BrainPolicy.Request(BrainPolicy.Tool.CALL, "Samim"),
            BrainPolicy.requestFromToolCall("call", args("number" to "Samim")))
        // Name-shaped but not in the store: accepted at binding, blocked at execution with a
        // clear "not in your approved contacts" message (same owner-action rule as unknown numbers).
        assertEquals(BrainPolicy.Request(BrainPolicy.Tool.CALL, "call mom"),
            BrainPolicy.requestFromToolCall("call", args("number" to "call mom")))
        assertNull(BrainPolicy.requestFromToolCall("call", args("number" to "a")))
        val store = TelecomContactStore(load = { "" }, save = { })
        store.add("9876543210", "Samim")
        assertEquals("9876543210", store.findCanonicalByName("samim"))
        assertEquals("9876543210", store.findCanonicalByName("  Samim  "))
        assertNull(store.findCanonicalByName("Rahul"))
        assertNull(store.findCanonicalByName(""))
    }

    @Test fun weightedCharsCountScriptsAndEmojiAboveAscii() {
        assertEquals(5, NvidiaConfig.weightedChars("hello"))
        val bengali = "নমস্কার"
        assertEquals(bengali.length * 3, NvidiaConfig.weightedChars(bengali))
        assertEquals(4, NvidiaConfig.weightedChars("😀"))
        assertEquals(3 + 4, NvidiaConfig.weightedChars("hi 😀"))
    }
}
