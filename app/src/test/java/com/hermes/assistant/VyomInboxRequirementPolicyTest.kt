package com.hermes.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VyomInboxRequirementPolicyTest {
    @Test fun missingGithubTokenBecomesSecureInboxRequestWithoutSecretValue() {
        val request = VyomInboxRequirementPolicy.fromFailure(
            "Autopolis mission",
            "Save a GitHub token in Vyom Settings first."
        )

        assertNotNull(request)
        assertEquals(VyomInboxStore.Category.SECRET, request!!.category)
        assertEquals("GITHUB_TOKEN", request.configKey)
        assertTrue(request.destination.contains("Vyom"))
        assertTrue(!request.details.contains("ghp_"))
    }

    @Test fun missingModelCredentialBecomesProviderSetupRequest() {
        val request = VyomInboxRequirementPolicy.fromFailure(
            "Autopolis mission",
            "Gemma/Nemotron provider key is not configured in Vyom Settings."
        )

        assertNotNull(request)
        assertEquals("MODEL_PROVIDER_API_KEY", request!!.configKey)
        assertEquals(VyomInboxStore.Category.SECRET, request.category)
    }

    @Test fun ownerLifecycleTokenIsRequestedForAutopolisServerNotAndroid() {
        val request = VyomInboxRequirementPolicy.fromFailure(
            "Autopolis mission",
            "AUTOPOLIS_LIFECYCLE_ADMIN_TOKEN is not configured."
        )

        assertNotNull(request)
        assertEquals("AUTOPOLIS_LIFECYCLE_ADMIN_TOKEN", request!!.configKey)
        assertTrue(request.destination.contains("server"))
        assertTrue(request.details.contains("do not put it in the Vyom APK"))
    }

    @Test fun currentAutopolisBridgeGapIsExplicitlyListed() {
        val request = VyomInboxRequirementPolicy.missingAutopolisLifecycleApi()

        assertEquals(VyomInboxStore.Category.CONFIGURATION, request.category)
        assertEquals("autopolis-secure-task-lifecycle-api", request.dedupeKey)
        assertTrue(request.details.contains("source-task completion"))
        assertTrue(request.details.contains("Vyom Construction"))
    }

    @Test fun unrelatedErrorsDoNotCreateNoisyInboxRequests() {
        assertNull(VyomInboxRequirementPolicy.fromFailure("chat", "Temporary network error."))
    }
}
