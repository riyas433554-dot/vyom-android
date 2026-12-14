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
}
