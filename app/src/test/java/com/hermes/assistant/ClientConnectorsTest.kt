package com.hermes.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClientConnectorsTest {

    @Test fun whatsappUrlBuildsWaMeDraftWithCountryCode() {
        assertEquals(
            "https://wa.me/919876543210?text=hi%20there",
            ClientConnectors.whatsappChatUrl("+91 98765 43210", "hi there")
        )
        assertEquals("919876543210", ClientConnectors.whatsappDigits("9876543210"))
        assertEquals("919876543210", ClientConnectors.whatsappDigits("09876543210"))
    }

    @Test fun whatsappRejectsShortNumbersAndBlankMessages() {
        assertNull(ClientConnectors.whatsappChatUrl("123", "hi"))
        assertNull(ClientConnectors.whatsappChatUrl("9876543210", " "))
        assertNull(ClientConnectors.whatsappChatUrl("9876543210", "x".repeat(1601)))
    }

    @Test fun telegramUsernamesAndChatIdsValidate() {
        assertEquals("https://t.me/oil_trader99", ClientConnectors.telegramUserUrl("@oil_trader99"))
        assertNull(ClientConnectors.telegramUserUrl("ab"))
        assertNull(ClientConnectors.telegramUserUrl("has space"))
        assertTrue(ClientConnectors.isTelegramChatId("12345678"))
        assertTrue(ClientConnectors.isTelegramChatId("@987654321"))
        assertTrue(!ClientConnectors.isTelegramChatId("123"))
        assertTrue(!ClientConnectors.isTelegramChatId("some_user"))
    }

    @Test fun telegramBotUrlAndBodyEscapeSafely() {
        val token = "123456789:" + "A".repeat(30)
        assertEquals(
            "https://api.telegram.org/bot$token/sendMessage",
            ClientConnectors.telegramSendUrl(token, "12345678")
        )
        assertNull(ClientConnectors.telegramSendUrl("short", "12345678"))
        assertNull(ClientConnectors.telegramSendUrl(token, "some_user"))
        val body = ClientConnectors.telegramSendBody("12345678", "rate \"final\" hai\nconfirm karo")
        assertTrue(body.contains("\\\"final\\\""))
        assertTrue(body.contains("\\nconfirm"))
        assertTrue(body.startsWith("{\"chat_id\":\"12345678\""))
    }

    @Test fun instagramUrlsValidateUsernames() {
        assertEquals(
            "https://www.instagram.com/oil.store_1/",
            ClientConnectors.instagramUserUrl("oil.store_1")
        )
        assertEquals(
            "instagram://user?username=oil.store_1",
            ClientConnectors.instagramAppUri("@oil.store_1")
        )
        assertNull(ClientConnectors.instagramUserUrl(".bad_start"))
        assertNull(ClientConnectors.instagramUserUrl("bad_end."))
        assertNull(ClientConnectors.instagramUserUrl("has space"))
    }

    @Test fun homeAssistantUrlsNormalize() {
        assertEquals(
            "http://192.168.1.50:8123/api/",
            ClientConnectors.homeAssistantUrl("http://192.168.1.50:8123/", "/api/")
        )
        assertEquals(
            "https://ha.local/api/",
            ClientConnectors.homeAssistantUrl("https://ha.local", "api/")
        )
        assertNull(ClientConnectors.homeAssistantUrl("192.168.1.50:8123", "/api/"))
        assertNull(ClientConnectors.homeAssistantUrl("", "/api/"))
    }

    @Test fun smsAndCallUrisBuild() {
        assertEquals("smsto:9876543210?body=hi%20u", ClientConnectors.smsUri("9876543210", "hi u"))
        assertEquals("tel:9876543210", ClientConnectors.callUri("9876543210"))
        assertNull(ClientConnectors.callUri("abc"))
    }

    @Test fun sendGatesMatchChannelRisk() {
        assertEquals(ClientConnectors.SendGate.TELECOM_POLICY, ClientConnectors.gateFor(ClientConnectors.Channel.CALL))
        assertEquals(ClientConnectors.SendGate.OWNER_TAPS_SEND, ClientConnectors.gateFor(ClientConnectors.Channel.WHATSAPP))
        assertEquals(ClientConnectors.SendGate.CONFIRM_DIALOG_FIRST, ClientConnectors.gateFor(ClientConnectors.Channel.TELEGRAM))
        assertEquals(ClientConnectors.SendGate.OPEN_ONLY, ClientConnectors.gateFor(ClientConnectors.Channel.INSTAGRAM))
        assertEquals(ClientConnectors.Channel.WHATSAPP, ClientConnectors.Channel.byId("WhatsApp"))
        assertNull(ClientConnectors.Channel.byId("carrier-pigeon"))
    }
}
