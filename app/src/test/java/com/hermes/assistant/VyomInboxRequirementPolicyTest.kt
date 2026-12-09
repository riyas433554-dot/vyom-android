package com.hermes.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.json.JSONArray
import org.json.JSONObject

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
        assertEquals("NVIDIA_API_KEY", request!!.configKey)
        assertEquals(VyomInboxStore.Category.SECRET, request.category)
    }

    @Test fun AutopolisOwnModelAndGithubKeysAreNotRequestedForVyomExecution() {
        val model = VyomInboxRequirementPolicy.fromFailure(
            "Autopolis mission",
            "AUTOPOLIS_LLM_API_KEY is not configured."
        )
        val github = VyomInboxRequirementPolicy.fromFailure(
            "Autopolis mission",
            "AUTOPOLIS_GITHUB_TOKEN is missing."
        )

        assertNotNull(model)
        assertEquals(VyomInboxStore.Category.CONFIGURATION, model!!.category)
        assertNull(model.configKey)
        assertTrue(model.details.contains("not required for Vyom"))
        assertTrue(model.details.contains("Do not add"))
        assertNotNull(github)
        assertEquals(VyomInboxStore.Category.CONFIGURATION, github!!.category)
        assertNull(github.configKey)
        assertTrue(github.details.contains("own scoped GitHub credential"))
        assertTrue(github.details.contains("Do not add"))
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

    @Test fun bridgeUnavailableRequestsServerConfigurationWithoutAssumingWhichSecretIsMissing() {
        val request = VyomInboxRequirementPolicy.fromFailure(
            "Autopolis mission",
            "Autopolis bridge is not configured or unavailable. Check the server settings."
        )

        assertNotNull(request)
        assertEquals(VyomInboxStore.Category.CONFIGURATION, request!!.category)
        assertEquals(null, request.configKey)
        assertTrue(request.details.contains("AUTOPOLIS_VYOM_BRIDGE_URL"))
        assertTrue(request.details.contains("AUTOPOLIS_VYOM_BRIDGE_TOKEN"))
    }


    @Test fun bridgeUnauthorizedFailureUsesServerOnlyDestination() {
        val request = VyomInboxRequirementPolicy.fromFailure(
            "Autopolis mission",
            "autopolis_bridge_unauthorized"
        )

        assertNotNull(request)
        assertEquals(VyomInboxStore.Category.SECRET, request!!.category)
        assertEquals("AUTOPOLIS_VYOM_BRIDGE_TOKEN", request.configKey)
        assertTrue(request.destination.contains("Hermes"))
        assertTrue(request.destination.contains("Autopolis"))
        assertTrue(request.details.contains("server environments"))
    }

    @Test fun explicitBridgeTokenFailureRequestsOnlyTheServerSideTokenName() {
        val request = VyomInboxRequirementPolicy.fromFailure(
            "Autopolis mission",
            "AUTOPOLIS_VYOM_BRIDGE_TOKEN is missing."
        )

        assertNotNull(request)
        assertEquals(VyomInboxStore.Category.SECRET, request!!.category)
        assertEquals("AUTOPOLIS_VYOM_BRIDGE_TOKEN", request.configKey)
    }

    @Test fun HermesMissionPrerequisitesBecomeServerSideInboxRequests() {
        val mission = JSONObject()
            .put("configuration_requirements", JSONArray()
                .put(JSONObject()
                    .put("key", "GITHUB_TOKEN")
                    .put("title", "GitHub access is required")
                    .put("instructions", "Add a fine-grained token to Hermes Render."))
                .put(JSONObject()
                    .put("key", "AUTOPOLIS_VYOM_REPOSITORY_MAP")
                    .put("title", "Hermes repository map is missing")
                    .put("instructions", "Copy the approved team/company map into Hermes Render."))
                .put(JSONObject()
                    .put("key", "AUTOPOLIS_VYOM_GITHUB_TOKEN")
                    .put("title", "Autopolis server GitHub token is required")
                    .put("destination", "Autopolis server → private environment variable AUTOPOLIS_VYOM_GITHUB_TOKEN")
                    .put("instructions", "Keep the repository-scoped token server-side."))
                .put(JSONObject()
                    .put("key", "AUTOPOLIS_VYOM_BRIDGE_URL+AUTOPOLIS_VYOM_BRIDGE_TOKEN")
                    .put("title", "Bridge configuration is missing")
                    .put("instructions", "Set the HTTPS URL and matching service token on both servers.")))

        val drafts = VyomAutopolisInboxSyncPolicy.draftsFromMission(mission)

        assertEquals(4, drafts.size)
        assertEquals("GITHUB_TOKEN", drafts.first { it.configKey == "GITHUB_TOKEN" }.configKey)
        assertEquals("AUTOPOLIS_VYOM_REPOSITORY_MAP", drafts.first { it.configKey == "AUTOPOLIS_VYOM_REPOSITORY_MAP" }.configKey)
        val autopolisToken = drafts.first { it.configKey == "AUTOPOLIS_VYOM_GITHUB_TOKEN" }
        assertEquals(VyomInboxStore.Category.SECRET, autopolisToken.category)
        assertTrue(autopolisToken.destination.contains("Autopolis server"))
        val bridge = drafts.first { it.dedupeKey == "autopolis-vyom-bridge-configuration" }
        assertEquals(VyomInboxStore.Category.SECRET, bridge.category)
        assertTrue(bridge.details.contains("never add it to Vyom Android"))
        assertTrue(drafts.none { it.details.contains("ghp_") || it.details.contains("nvapi-") })
    }

    @Test fun currentAutopolisBridgeGapIsExplicitlyListed() {
        val request = VyomInboxRequirementPolicy.missingAutopolisLifecycleApi()

        assertEquals(VyomInboxStore.Category.CONFIGURATION, request.category)
        assertEquals("autopolis-secure-task-lifecycle-api", request.dedupeKey)
        assertTrue(request.details.contains("source-task completion"))
        assertTrue(request.details.contains("acceptance criteria"))
        assertTrue(request.details.contains("/claim"))
        assertTrue(request.details.contains("not live"))
        assertTrue(request.details.contains("Vyom Construction"))
    }

    @Test fun missingHermesMissionRunnerIsShownAsDeploymentConfiguration() {
        val request = VyomInboxRequirementPolicy.fromFailure(
            "Autopolis mission",
            "Hermes Autopolis mission runner is not configured or deployed yet."
        )

        assertNotNull(request)
        assertEquals(VyomInboxStore.Category.CONFIGURATION, request!!.category)
        assertNull(request.configKey)
        assertTrue(request.destination.contains("Hermes server"))
    }

    @Test fun backgroundMissionSyncSurfacesServerBlockersAndUnsupportedDeliverables() {
        val mission = JSONObject()
            .put("last_error", "autopolis_vyom_github_token_missing")
            .put("unsupported_tasks", JSONArray().put(
                JSONObject()
                    .put("id", 42)
                    .put("title", "Render launch video")
                    .put("deliverable_type", "video")
            ))

        val drafts = VyomAutopolisInboxSyncPolicy.draftsFromMission(mission)

        assertEquals(2, drafts.size)
        assertEquals("AUTOPOLIS_VYOM_GITHUB_TOKEN", drafts[0].configKey)
        assertEquals(VyomInboxStore.Category.CONFIGURATION, drafts[1].category)
        assertTrue(drafts[1].details.contains("Task #42"))
        assertTrue(drafts[1].details.contains("video"))
    }

    @Test fun backgroundMissionSyncDoesNotCreateAnInboxItemForUnknownTransientErrors() {
        val mission = JSONObject().put("last_error", "temporary_network_timeout")
        assertTrue(VyomAutopolisInboxSyncPolicy.draftsFromMission(mission).isEmpty())
    }

    @Test fun incompleteAndOversizedSourceFilesCreateActionableInboxRequests() {
        val incomplete = VyomInboxRequirementPolicy.fromFailure(
            "Autopolis mission",
            "vyom_source_file_read_incomplete"
        )
        val oversized = VyomInboxRequirementPolicy.fromFailure(
            "Autopolis mission",
            "vyom_source_file_too_large"
        )

        assertNotNull(incomplete)
        assertTrue(incomplete!!.details.contains("stopped before overwriting"))
        assertNotNull(oversized)
        assertTrue(oversized!!.details.contains("did not overwrite"))
        assertEquals(VyomInboxStore.Category.CONFIGURATION, oversized.category)
    }

    @Test fun VyomRepositoryWriteCredentialIsRequestedOnlyOnAutopolisServer() {
        val request = VyomInboxRequirementPolicy.fromFailure(
            "Autopolis mission",
            "autopolis_vyom_github_token_missing"
        )

        assertNotNull(request)
        assertEquals(VyomInboxStore.Category.SECRET, request!!.category)
        assertEquals("AUTOPOLIS_VYOM_GITHUB_TOKEN", request.configKey)
        assertTrue(request.destination.contains("Autopolis server"))
        assertTrue(request.details.contains("never add it to Vyom Android"))
    }

    @Test fun missingLifecycleMigrationAndPendingCiBecomeConfigurationRequests() {
        val migration = VyomInboxRequirementPolicy.fromFailure(
            "Autopolis mission",
            "autopolis_vyom_lifecycle_not_migrated"
        )
        val ci = VyomInboxRequirementPolicy.fromFailure(
            "Autopolis mission",
            "vyom_pull_request_checks_pending"
        )

        assertNotNull(migration)
        assertEquals(VyomInboxStore.Category.CONFIGURATION, migration!!.category)
        assertNull(migration.configKey)
        assertNotNull(ci)
        assertEquals(VyomInboxStore.Category.CONFIGURATION, ci!!.category)
        assertNull(ci.configKey)
        assertTrue(ci.details.contains("CI"))
    }

    @Test fun exhaustedAutopolisTaskCreatesOwnerReviewRequest() {
        val request = VyomInboxRequirementPolicy.unsupportedAutopolisTask(
            "234",
            "Connect Creator Hub",
            "code",
            "retry_limit_reached"
        )

        assertTrue(request.title.contains("owner review"))
        assertTrue(request.details.contains("five-attempt safety limit"))
        assertEquals(VyomInboxStore.Category.CONFIGURATION, request.category)
    }

    @Test fun missingAutopolisRepositoryBindingCreatesServerConfigurationRequest() {
        val request = VyomInboxRequirementPolicy.unsupportedAutopolisTask(
            "230",
            "Connect upstream repository",
            "code",
            "repository_binding_missing",
            "8",
            ""
        )

        assertEquals("AUTOPOLIS_VYOM_REPOSITORY_MAP", request.configKey)
        assertTrue(request.title.contains("repository mapping"))
        assertTrue(request.details.contains("owner/repository"))
        assertTrue(request.destination.contains("Autopolis server"))
    }

    @Test fun invalidAutopolisRepositoryMapCreatesActionableInboxRequest() {
        val request = VyomInboxRequirementPolicy.fromFailure(
            "Autopolis mission",
            "autopolis_vyom_repository_map_invalid"
        )
        assertNotNull(request)
        assertEquals("AUTOPOLIS_VYOM_REPOSITORY_MAP", request!!.configKey)
    }

    @Test fun unsupportedAutopolisDeliverableCreatesOneAdapterRequest() {
        val request = VyomInboxRequirementPolicy.unsupportedAutopolisTask(
            "42",
            "Render launch video",
            "video"
        )

        assertEquals(VyomInboxStore.Category.CONFIGURATION, request.category)
        assertTrue(request.title.contains("adapter"))
        assertTrue(request.details.contains("Task #42"))
        assertTrue(request.details.contains("video"))
        assertTrue(request.details.contains("will not claim"))
        assertEquals("autopolis-unsupported-adapter-video", request.dedupeKey)
    }

    @Test fun unrelatedErrorsDoNotCreateNoisyInboxRequests() {
        assertNull(VyomInboxRequirementPolicy.fromFailure("chat", "Temporary network error."))
    }
}
