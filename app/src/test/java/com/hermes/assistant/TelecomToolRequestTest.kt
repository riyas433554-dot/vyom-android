package com.hermes.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A2: call_number / send_sms registration and owner-text routing into the telecom policy. */
class TelecomToolRequestTest {

    @Test fun slashCallParsesValidNumber() {
        val request = BrainPolicy.request("/call +91 98765 43210")
        assertNotNull(request)
        assertEquals(BrainPolicy.Tool.CALL, request!!.tool)
        assertEquals("+91 98765 43210", request.target)
    }

    @Test fun slashCallRejectsLetters() {
        assertNull(BrainPolicy.request("/call call mom"))
        assertNull(BrainPolicy.request("/call 12345"))
        assertNull(BrainPolicy.request("/call "))
    }

    @Test fun slashSmsSplitsNumberAndMessage() {
        val request = BrainPolicy.request("/sms 9876543210 come home by 8")
        assertNotNull(request)
        assertEquals(BrainPolicy.Tool.SMS, request!!.tool)
        assertEquals("9876543210", request.target)
        assertEquals("come home by 8", request.body)
    }

    @Test fun slashSmsRejectsEmptyMessage() {
        assertNull(BrainPolicy.request("/sms 9876543210"))
        assertNull(BrainPolicy.request("/sms 9876543210 "))
    }

    @Test fun telecomRequestsAreIrreversible() {
        assertTrue(BrainPolicy.Request(BrainPolicy.Tool.CALL, "9876543210").irreversible)
        assertTrue(BrainPolicy.Request(BrainPolicy.Tool.SMS, "9876543210", "hi").irreversible)
    }

    @Test fun ownerTextRoutesToCallTool() {
        val request = ToolSearch.ownerRequest("call +91 98765 43210")
        assertNotNull(request)
        assertEquals(BrainPolicy.Tool.CALL, request!!.tool)
        assertEquals("+91 98765 43210", request.target)
    }

    @Test fun ownerTextRoutesToSmsTool() {
        val request = ToolSearch.ownerRequest("text 9876543210 saying come home")
        assertNotNull(request)
        assertEquals(BrainPolicy.Tool.SMS, request!!.tool)
        assertEquals("9876543210", request.target)
        assertEquals("come home", request.body)
    }

    @Test fun plainConversationNeverBecomesTelecom() {
        assertNull(ToolSearch.ownerRequest("please draft a message for mom"))
        assertNull(ToolSearch.ownerRequest("call me later maybe"))
        assertNull(ToolSearch.ownerRequest("what did I text her yesterday"))
    }

    @Test fun telecomToolsAreDiscoverable() {
        assertEquals(BrainPolicy.Tool.CALL, ToolSearch.ranked("call the number", BrainPolicy.Tool.CALL).first())
        assertEquals(BrainPolicy.Tool.SMS, ToolSearch.ranked("send an sms message", BrainPolicy.Tool.SMS).first())
        val names = ToolSearch.schemas(listOf(BrainPolicy.Tool.CALL, BrainPolicy.Tool.SMS), search = false)
        assertEquals("call", names.getJSONObject(0).getJSONObject("function").getString("name"))
        assertEquals("sms", names.getJSONObject(1).getJSONObject("function").getString("name"))
    }

    @Test fun emergencyNumbersAreBlockedBeforeAnyDecision() {
        assertEquals(TelecomSafetyPolicy.Verdict.BLOCKED,
            TelecomSafetyPolicy.decide(TelecomSafetyPolicy.Op.CALL, "112", Autonomy.L3, false,
                setOf("9876543210"), TelecomQuota()).verdict)
    }
}
