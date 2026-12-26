package com.hermes.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageGenTest {
    @Test fun endpointAllowlist() {
        assertEquals("https://ai.api.nvidia.com/v1/genai/black-forest-labs/flux.1-schnell", ImageGen.endpoint(ImageGen.FAST_MODEL))
        assertEquals("https://ai.api.nvidia.com/v1/genai/black-forest-labs/flux.1-dev", ImageGen.endpoint(ImageGen.QUALITY_MODEL))
        assertNull(ImageGen.endpoint("evil.example.com/model"))
        assertNull(ImageGen.endpoint(""))
    }

    @Test fun requestBodySchema() {
        val body = org.json.JSONObject(ImageGen.requestBody("ek billi chhat par", 768, 512, 2, 42))
        assertEquals("ek billi chhat par", body.getString("prompt"))
        assertEquals(768, body.getInt("width"))
        assertEquals(512, body.getInt("height"))
        assertEquals(2, body.getInt("steps"))
        assertEquals(42, body.getLong("seed"))
        assertEquals(0.0, body.getDouble("cfg_scale"), 0.001)
    }

    @Test fun requestBodyClamps() {
        val body = org.json.JSONObject(ImageGen.requestBody("x", 64, 9999, 99, -1))
        assertEquals(512, body.getInt("width"))
        assertEquals(1024, body.getInt("height"))
        assertEquals(4, body.getInt("steps"))
        assertTrue(org.json.JSONObject(ImageGen.requestBody("   ")).getString("prompt").isNotEmpty())
    }

    @Test fun parsesBase64Artifact() {
        val longB64 = "QUJD".repeat(40)
        val json = "{\"artifacts\":[{\"base64\":\"$longB64\",\"seed\":7}]}"
        assertEquals(longB64, ImageGen.parseBase64(json))
        assertNull(ImageGen.parseBase64("{\"status\":\"error\"}"))
        assertNull(ImageGen.parseBase64("not json"))
        assertNull(ImageGen.parseBase64("{\"artifacts\":[{\"base64\":\"x\"}]}"))
    }

    @Test fun errorDetailExtracted() {
        assertTrue(ImageGen.errorDetail("{\"detail\":\"quota exceeded\"}").contains("quota"))
        assertTrue(ImageGen.errorDetail("plain").contains("plain"))
    }
}
