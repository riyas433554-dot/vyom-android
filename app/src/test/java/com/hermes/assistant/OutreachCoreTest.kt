package com.hermes.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OutreachCoreTest {
    @Test fun sessionJsonRoundtrip() {
        val terms = OutreachSession.termIds(listOf("price fixed", "delivery 7 din"))
        val session = OutreachSession(
            "12345", "supplier deal", terms,
            mapOf("t1" to OutreachNegotiationPolicy.TermResponse.ACCEPTED),
            99L, 2, "active"
        )
        val back = OutreachSession.fromJson(session.toJson())
        assertNotNull(back)
        assertEquals("12345", back!!.chatId)
        assertEquals(2, back.terms.size)
        assertEquals(OutreachNegotiationPolicy.TermResponse.ACCEPTED, back.responses["t1"])
        assertEquals(99L, back.offset)
        assertEquals("active", back.status)
        assertNull(OutreachSession.fromJson("garbage"))
        assertNull(OutreachSession.fromJson(null))
        assertNull(OutreachSession.fromJson("{\"terms\":[]}"))
    }

    @Test fun telegramParsing() {
        val json = "{\"ok\":true,\"result\":[" +
            "{\"update_id\":11,\"message\":{\"chat\":{\"id\":555},\"text\":\"haan done\"}}," +
            "{\"update_id\":12}," +
            "{\"update_id\":13,\"message\":{\"chat\":{\"id\":555},\"text\":\"second\"}}]}"
        val messages = OutreachTelegram.parseUpdates(json)
        assertEquals(2, messages.size)
        assertEquals(11L, messages.first().updateId)
        assertEquals(14L, OutreachTelegram.nextOffset(messages, 0L))
        assertEquals(50L, OutreachTelegram.nextOffset(messages, 50L))
        assertTrue(OutreachTelegram.parseUpdates("bad").isEmpty())
    }

    @Test fun classifierSegments() {
        val terms = OutreachSession.termIds(listOf("price fixed rahega", "delivery 7 din me"))
        val byTerm = OutreachReplyClassifier.classify(
            "price fixed bilkul ok hai. delivery 7 din nahi hoga, 10 din lagega", terms
        )
        assertEquals(OutreachNegotiationPolicy.TermResponse.ACCEPTED, byTerm["t1"])
        assertEquals(OutreachNegotiationPolicy.TermResponse.REJECTED, byTerm["t2"])
    }

    @Test fun classifierWholeReplyFallback() {
        val terms = OutreachSession.termIds(listOf("price fixed", "delivery fast"))
        val whole = OutreachReplyClassifier.classify("sab theek hai, bilkul chalega", terms)
        assertEquals(OutreachNegotiationPolicy.TermResponse.ACCEPTED, whole["t1"])
        assertEquals(OutreachNegotiationPolicy.TermResponse.ACCEPTED, whole["t2"])
        assertTrue(OutreachReplyClassifier.classify("hmm sochta hoon kal bataunga", terms).isEmpty())
    }

    @Test fun draftsContainTerms() {
        val terms = OutreachSession.termIds(listOf("rate 100", "delivery 7 din"))
        val intro = OutreachDrafts.intro("deal", terms)
        assertTrue(intro.contains("rate 100"))
        assertTrue(intro.contains("Vyom"))
        assertTrue(OutreachDrafts.closing().contains("confirm"))
    }

    @Test fun browserUrlNormalize() {
        assertEquals("https://example.com/page", BrowserUrl.normalize("https://example.com/page"))
        assertEquals("https://example.com", BrowserUrl.normalize("example.com"))
        assertEquals("https://duckduckgo.com/?q=mango+price", BrowserUrl.normalize("mango price"))
        assertNull(BrowserUrl.normalize("   "))
        assertNull(BrowserUrl.normalize("http://nodot"))
    }

    @Test fun localEndpointResolve() {
        assertEquals("http://127.0.0.1:11434/v1", LocalEndpoint.resolve(" 127.0.0.1:11434/v1 "))
        assertEquals("http://192.168.1.50:8080", LocalEndpoint.resolve("http://192.168.1.50:8080/"))
        assertEquals("https://localhost:1234/v1", LocalEndpoint.resolve("https://localhost:1234/v1"))
        assertNull(LocalEndpoint.resolve(""))
        assertNull(LocalEndpoint.resolve("justaword"))
        assertEquals("qwen2.5:3b", LocalEndpoint.model(" qwen2.5:3b "))
        assertNull(LocalEndpoint.model(""))
    }
}
