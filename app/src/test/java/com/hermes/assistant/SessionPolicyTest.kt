package com.hermes.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionPolicyTest {
    @Test
    fun usesTheSavedBearerTokenWithoutChangingIt() {
        val token = "saved.bearer.token"
        assertEquals(token, SessionPolicy.requireAccessToken(token))
    }

    @Test
    fun missingOrBlankBearerRequiresPairing() {
        listOf(null, "", "   ").forEach { token ->
            try {
                SessionPolicy.requireAccessToken(token)
                throw AssertionError("Missing token must require pairing")
            } catch (_: SessionExpiredException) {
                // Expected: do not silently pair with a stored pairing code.
            }
        }
    }

    @Test
    fun onlyUnauthorizedResponseMeansTheSessionExpired() {
        assertTrue(SessionPolicy.isUnauthorizedStatus(401))
        assertFalse(SessionPolicy.isUnauthorizedStatus(403))
        assertFalse(SessionPolicy.isUnauthorizedStatus(500))
    }
}
