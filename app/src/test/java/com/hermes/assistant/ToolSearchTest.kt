package com.hermes.assistant

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** C4: the regex derivation layer is gone — slash is the only fast path; NL routes via the model. */
class ToolSearchTest {
    @Test fun fullToolListIsOfferedEveryTurn() {
        val schemas = ToolSearch.allSchemas()
        assertEquals(26, schemas.length())
        val names = (0 until schemas.length())
            .map { schemas.getJSONObject(it).getJSONObject("function").getString("name") }.toSet()
        assertEquals(setOf("device", "native", "web", "github", "read", "write", "termux", "call", "sms", "config", "whatsapp_message", "telegram_message", "instagram_message", "deep_research", "autopolis_status", "show_artifact", "home_assistant", "generate_image", "open_website", "show_screen", "start_outreach", "outreach_step", "learn_topic", "save_skill", "run_skill", "panel"), names)
        assertFalse(names.contains("search_tools"))
        (0 until schemas.length()).forEach {
            val params = schemas.getJSONObject(it).getJSONObject("function").getJSONObject("parameters")
            assertTrue(params.getJSONObject("properties").length() > 0)
        }
    }

    @Test fun everyToolHasDetailBeforeExecution() {
        BrainPolicy.Tool.entries.forEach { tool ->
            val detail = ToolSearch.detailFor(tool)
            assertTrue("missing detail for $tool", !detail.isNullOrBlank())
            assertTrue(detail!!.contains("tools:"))
        }
    }

    @Test fun slashFastPathParsesExactCommandsOnly() {
        assertEquals(BrainPolicy.request("/sms 9876543210 hi"), ToolSearch.slashRequest("/sms 9876543210 hi"))
        assertEquals(BrainPolicy.request("/call +91 98765 43210"),
            ToolSearch.slashRequest("  /call +91 98765 43210  "))
        assertNull(ToolSearch.slashRequest("send this to Rahul"))
        assertNull(ToolSearch.slashRequest("please /sms later"))
        assertNull(ToolSearch.slashRequest("/sms garbage"))
    }

    @Test fun toolsOffNoteStatesTheRealReasonOnly() {
        assertTrue(ToolSearch.toolsOffNote(stopped = true, resumed = false).contains("never claim Vyom cannot message or call"))
        assertTrue(ToolSearch.toolsOffNote(stopped = true, resumed = false).contains("Do NOT mention any lock"))
        assertTrue(ToolSearch.toolsOffNote(stopped = false, resumed = true).contains("resumed queued message"))
        assertTrue(ToolSearch.toolsOffNote(stopped = false, resumed = true).contains("never claim a permanent capability loss"))
        assertEquals("", ToolSearch.toolsOffNote(stopped = false, resumed = false))
    }

    @Test fun naturalLanguageNeverInstantExecutes() {
        // Old forms + NL imperatives: nothing derives an execution request without the model.
        listOf(
            "Please run date in Termux", "Search the web for Kolkata", "Read file foo.txt",
            "Save note foo.txt: hello", "Check GitHub repo owner/test", "Phone par scroll up",
            "Vyom, Instagram kholo", "YouTube khol kar search bar par tap karo",
            "youtube mein mr beast ke recent video ko like karo",
            "open youtube and search bar par tap karo",
            "call +91 98765 43210", "text 9876543210 saying come home"
        ).forEach { assertNull("must not fast-path: $it", ToolSearch.slashRequest(it)) }
        // Questions, negations, quotes and drafts never fast-path either.
        listOf(
            "YouTube pe kya hai", "How do I like videos on YouTube", "Do not tap delete",
            "Explain how to open YouTube", "Never search for this", "kaise chalaye YouTube",
            "What is Instagram", "Please don't swipe anywhere", "Send this to Rahul",
            "Write a text about India", "Explain how to run date in Termux",
            "please draft a message for mom", "call me later maybe"
        ).forEach { assertNull("must not fast-path: $it", ToolSearch.slashRequest(it)) }
        // The model path still covers NL device imperatives through validated binding.
        val goal = "Instagram kholo"
        assertEquals(BrainPolicy.Request(BrainPolicy.Tool.DEVICE, goal),
            BrainPolicy.requestFromToolCall("device", JSONObject().put("goal", goal)))
        // Irreversibility stays exact on the slash forms.
        assertTrue(BrainPolicy.request("/termux rm notes.txt")!!.irreversible)
        assertFalse(BrainPolicy.request("/termux date")!!.irreversible)
    }
}
