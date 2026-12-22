package com.hermes.assistant

import org.junit.Assert.*
import org.junit.Test

class ToolSearchTest {
    @Test fun ownerBoundRequests() {
        val forms = mapOf("Please run date in Termux" to "/termux date", "Search the web for Kolkata" to "/web Kolkata",
            "Read file foo.txt" to "/read foo.txt", "Save note foo.txt: hello" to "/write foo.txt hello",
            "Check GitHub repo owner/test" to "/github owner/test", "Phone par scroll up" to "/device scroll up")
        forms.forEach { (text, command) ->
            val owner = requireNotNull(ToolSearch.ownerRequest(text))
            assertEquals(BrainPolicy.request(command), owner)
            val ranked = ToolSearch.ranked(text, owner.tool)
            assertEquals(owner.tool, ranked.first())
            assertEquals(5, ToolSearch.schemas(ranked, true).length())
        }
    }

    @Test fun searchDoesNotAuthorizeOrExpandCommands() {
        listOf("Explain how to run date in Termux", "Run date; ls in Termux", "Write a text about India",
            "Read file ../foo", "Send this to Rahul", "Do not tap delete").forEach { assertNull(ToolSearch.ownerRequest(it)) }
        assertTrue(ToolSearch.ownerRequest("Run rm notes.txt in Termux")!!.irreversible)
    }

    @Test fun naturalLanguageDeviceImperativesDeriveOwnerRequests() {
        val cases = mapOf(
            "YouTube khol kar search bar par tap karo" to "YouTube khol kar search bar par tap karo",
            "youtube mein mr beast ke recent video ko like karo" to "youtube mein mr beast ke recent video ko like karo",
            "open youtube and search bar par tap karo" to "open youtube and search bar par tap karo",
            "Vyom, Instagram kholo" to "Instagram kholo"
        )
        cases.forEach { (text, target) ->
            val owner = requireNotNull(ToolSearch.ownerRequest(text)) { "expected device request for: $text" }
            assertEquals(BrainPolicy.Tool.DEVICE, owner.tool)
            assertEquals(target, owner.target)
            assertTrue(ToolSearch.ranked(text, owner.tool).contains(BrainPolicy.Tool.DEVICE))
        }
    }

    @Test fun questionsAndNegationsNeverDeriveDeviceRequests() {
        listOf(
            "YouTube pe kya hai", "How do I like videos on YouTube", "Do not tap delete",
            "Explain how to open YouTube", "Never search for this", "kaise chalaye YouTube",
            "What is Instagram", "Please don't swipe anywhere"
        ).forEach { assertNull("should not derive: $it", ToolSearch.ownerRequest(it)) }
    }

    @Test fun bindingGateIgnoresModelArgumentsByDesign() {
        val request = requireNotNull(BrainPolicy.request("/sms 9876543210 come home by 8"))
        val ranked = ToolSearch.ranked("sms 9876543210 come home by 8", request.tool)
        assertNull(ToolSearch.bindingError(request, ranked, "sms"))
        assertNotNull(ToolSearch.bindingError(null, ranked, "sms"))
        assertNotNull(ToolSearch.bindingError(request, emptyList(), "sms"))
        assertNotNull(ToolSearch.bindingError(request, ranked, "call"))
    }

    @Test fun toolsOffNoteStatesTheRealReasonOnly() {
        assertTrue(ToolSearch.toolsOffNote(stopped = true, resumed = false).contains("STOP CONTROL"))
        assertTrue(ToolSearch.toolsOffNote(stopped = true, resumed = false).contains("not a missing capability"))
        assertTrue(ToolSearch.toolsOffNote(stopped = false, resumed = true).contains("resumed queued message"))
        assertTrue(ToolSearch.toolsOffNote(stopped = false, resumed = true).contains("never claim a permanent capability loss"))
        assertEquals("", ToolSearch.toolsOffNote(stopped = false, resumed = false))
    }

    @Test fun slashFastPathParsesExactCommandsOnly() {
        assertEquals(BrainPolicy.request("/sms 9876543210 hi"), ToolSearch.slashRequest("/sms 9876543210 hi"))
        assertEquals(BrainPolicy.request("/call +91 98765 43210"),
            ToolSearch.slashRequest("  /call +91 98765 43210  "))
        assertNull(ToolSearch.slashRequest("send this to Rahul"))
        assertNull(ToolSearch.slashRequest("please /sms later"))
        assertNull(ToolSearch.slashRequest("/sms garbage"))
    }
}
