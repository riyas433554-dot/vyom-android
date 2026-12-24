package com.hermes.assistant

import org.json.JSONObject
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

    @Test fun modelProposedCallTargetsValidate() {
        assertEquals(BrainPolicy.Request(BrainPolicy.Tool.CALL, "+91 98765 43210"),
            BrainPolicy.requestFromToolCall("call", JSONObject().put("number", "+91 98765 43210")))
        assertEquals(BrainPolicy.Request(BrainPolicy.Tool.CALL, "Samim"),
            BrainPolicy.requestFromToolCall("call", JSONObject().put("number", "Samim")))
        assertNull(BrainPolicy.requestFromToolCall("call", JSONObject().put("number", "12345abc")))
    }

    @Test fun modelProposedSmsTargetsValidate() {
        assertEquals(BrainPolicy.Request(BrainPolicy.Tool.SMS, "9876543210", "come home"),
            BrainPolicy.requestFromToolCall("sms",
                JSONObject().put("number", "9876543210").put("message", "come home")))
        assertNull(BrainPolicy.requestFromToolCall("sms", JSONObject().put("number", "9876543210")))
    }

    @Test fun plainConversationNeverBecomesTelecom() {
        assertNull(ToolSearch.slashRequest("please draft a message for mom"))
        assertNull(ToolSearch.slashRequest("call me later maybe"))
        assertNull(ToolSearch.slashRequest("what did I text her yesterday"))
    }

    @Test fun telecomToolsAreDiscoverable() {
        val schemas = ToolSearch.allSchemas()
        val names = (0 until schemas.length())
            .map { schemas.getJSONObject(it).getJSONObject("function").getString("name") }
        assertTrue(names.contains("call") && names.contains("sms"))
        val sms = schemas.getJSONObject(names.indexOf("sms")).getJSONObject("function").getJSONObject("parameters")
        val props = sms.getJSONObject("properties")
        assertTrue(props.has("number") && props.has("message"))
        val required = sms.getJSONArray("required").let { r -> (0 until r.length()).map { r.getString(it) }.toSet() }
        assertEquals(setOf("number", "message"), required)
    }

    @Test fun emergencyNumbersAreBlockedBeforeAnyDecision() {
        assertEquals(TelecomSafetyPolicy.Verdict.BLOCKED,
            TelecomSafetyPolicy.decide(TelecomSafetyPolicy.Op.CALL, "112", Autonomy.L3, false,
                setOf("9876543210"), TelecomQuota()).verdict)
    }
}
