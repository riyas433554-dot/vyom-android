package com.hermes.assistant

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** N: Home Assistant service control - allowlist builders + tool validation. */
class HomeAssistantControlTest {

    @Test fun serviceAllowlistIsExact() {
        assertTrue(ClientConnectors.isValidHomeAssistantService("light.turn_on"))
        assertTrue(ClientConnectors.isValidHomeAssistantService("switch.toggle"))
        assertTrue(ClientConnectors.isValidHomeAssistantService("fan.turn_off"))
        assertTrue(!ClientConnectors.isValidHomeAssistantService("light.set_brightness"))
        assertTrue(!ClientConnectors.isValidHomeAssistantService("camera.snapshot"))
        assertTrue(!ClientConnectors.isValidHomeAssistantService("turn_on"))
    }

    @Test fun entityIdsMustBeDomainObject() {
        assertTrue(ClientConnectors.isValidHomeAssistantEntity("light.living_room"))
        assertTrue(ClientConnectors.isValidHomeAssistantEntity("switch.kitchen_pump"))
        assertTrue(!ClientConnectors.isValidHomeAssistantEntity("living room"))
        assertTrue(!ClientConnectors.isValidHomeAssistantEntity("light."))
        assertTrue(!ClientConnectors.isValidHomeAssistantEntity("light"))
    }

    @Test fun serviceUrlAndBodyBuildExactly() {
        assertEquals(
            "http://192.168.1.50:8123/api/services/light/turn_on",
            ClientConnectors.homeAssistantServiceUrl("http://192.168.1.50:8123", "light.turn_on")
        )
        assertNull(ClientConnectors.homeAssistantServiceUrl("http://192.168.1.50:8123", "camera.snapshot"))
        assertNull(ClientConnectors.homeAssistantServiceUrl("192.168.1.50:8123", "light.turn_on"))
        assertEquals(
            "{\"entity_id\":\"light.living_room\"}",
            ClientConnectors.homeAssistantServiceBody("light.living_room")
        )
    }

    @Test fun toolCallValidationBuildsIrreversibleRequest() {
        val req = BrainPolicy.requestFromToolCall(
            "home_assistant",
            JSONObject().put("entity_id", "light.living_room").put("service", "light.turn_on")
        )
        assertEquals(
            BrainPolicy.Request(BrainPolicy.Tool.HOMEASSISTANT, "light.turn_on", "light.living_room"),
            req
        )
        assertTrue(req!!.irreversible)
        assertNull(
            BrainPolicy.requestFromToolCall(
                "home_assistant",
                JSONObject().put("entity_id", "light.living_room").put("service", "camera.snapshot")
            )
        )
        assertNull(
            BrainPolicy.requestFromToolCall(
                "home_assistant",
                JSONObject().put("entity_id", "living room").put("service", "light.turn_on")
            )
        )
    }

    @Test fun showArtifactToolAndSlashValidate() {
        assertEquals(
            BrainPolicy.Request(BrainPolicy.Tool.ARTIFACT, "show", "video"),
            BrainPolicy.requestFromToolCall("show_artifact", JSONObject().put("query", "Video"))
        )
        assertEquals(
            BrainPolicy.Request(BrainPolicy.Tool.ARTIFACT, "show", "video"),
            BrainPolicy.request("/show video")
        )
        assertEquals(
            BrainPolicy.Request(BrainPolicy.Tool.ARTIFACT, "show", ""),
            BrainPolicy.request("/show")
        )
        assertEquals(
            BrainPolicy.Request(BrainPolicy.Tool.ARTIFACT, "show", ""),
            ToolSearch.slashRequest("/show")
        )
    }
}
