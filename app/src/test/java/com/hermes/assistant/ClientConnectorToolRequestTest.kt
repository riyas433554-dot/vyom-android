package com.hermes.assistant

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClientConnectorToolRequestTest {

    @Test fun whatsappToolCallValidatesLikeSlash() {
        val ok = BrainPolicy.requestFromToolCall(
            "whatsapp_message",
            JSONObject().put("contact", "+91 98765 43210").put("message", "Rate final hai")
        )
        assertNotNull(ok)
        assertEquals(BrainPolicy.Tool.CONNECT, ok!!.tool)
        assertEquals("whatsapp:+91 98765 43210", ok.target)
        assertEquals("Rate final hai", ok.body)
        assertTrue(ok.irreversible)

        assertNotNull(
            BrainPolicy.requestFromToolCall(
                "whatsapp_message",
                JSONObject().put("contact", "Rahul Sharma").put("message", "hi")
            )
        )
        assertNull(
            BrainPolicy.requestFromToolCall(
                "whatsapp_message",
                JSONObject().put("contact", "x").put("message", "hi")
            )
        )
        assertNull(
            BrainPolicy.requestFromToolCall(
                "whatsapp_message",
                JSONObject().put("contact", "9876543210").put("message", "")
            )
        )
    }

    @Test fun telegramAndInstagramToolCallsValidate() {
        val tg = BrainPolicy.requestFromToolCall(
            "telegram_message",
            JSONObject().put("chat", "@oil_trader99").put("message", "Catalog bheja")
        )
        assertEquals(BrainPolicy.Request(BrainPolicy.Tool.CONNECT, "telegram:@oil_trader99", "Catalog bheja"), tg)
        assertNull(
            BrainPolicy.requestFromToolCall(
                "telegram_message",
                JSONObject().put("chat", "chat").put("message", "hi")
            )
        )
        val ig = BrainPolicy.requestFromToolCall(
            "instagram_message",
            JSONObject().put("username", "@oil.store").put("message", "DM check karo")
        )
        assertEquals(BrainPolicy.Request(BrainPolicy.Tool.CONNECT, "instagram:oil.store", "DM check karo"), ig)
        assertNull(
            BrainPolicy.requestFromToolCall(
                "instagram_message",
                JSONObject().put("username", ".bad").put("message", "hi")
            )
        )
    }

    @Test fun researchAndAutopolisToolCallsValidate() {
        assertEquals(
            BrainPolicy.Request(BrainPolicy.Tool.RESEARCH, "ev charging india"),
            BrainPolicy.requestFromToolCall("deep_research", JSONObject().put("topic", "ev charging india"))
        )
        assertNull(BrainPolicy.requestFromToolCall("deep_research", JSONObject().put("topic", "ab")))
        assertEquals(
            BrainPolicy.Request(BrainPolicy.Tool.AUTOPOLIS, "status"),
            BrainPolicy.requestFromToolCall("autopolis_status", JSONObject())
        )
    }

    @Test fun slashFastPathsParse() {
        assertEquals(
            BrainPolicy.Request(BrainPolicy.Tool.CONNECT, "whatsapp:9876543210", "hello dealer"),
            BrainPolicy.request("/whatsapp 9876543210 hello dealer")
        )
        assertEquals(
            BrainPolicy.Request(BrainPolicy.Tool.CONNECT, "telegram:@oil_trader99", "catalog bheja"),
            BrainPolicy.request("/telegram @oil_trader99 catalog bheja")
        )
        assertEquals(
            BrainPolicy.Request(BrainPolicy.Tool.RESEARCH, "bulk oil suppliers india"),
            BrainPolicy.request("/research bulk oil suppliers india")
        )
        assertEquals(
            BrainPolicy.Request(BrainPolicy.Tool.AUTOPOLIS, "status"),
            BrainPolicy.request("/autopolis")
        )
        assertNull(BrainPolicy.request("/whatsapp"))
        assertNull(BrainPolicy.request("/whatsapp 9876543210"))
    }

    @Test fun conversationalTextNeverFastPaths() {
        assertNull(ToolSearch.slashRequest("whatsapp par dealer ko message kar do"))
        assertNull(ToolSearch.slashRequest("please research oil prices"))
        assertNull(ToolSearch.slashRequest("autopolis ka kaam kitna hua"))
    }
}
