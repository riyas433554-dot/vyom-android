package com.hermes.assistant

/** Converts known, actionable runtime blockers into safe Inbox metadata. */
internal object VyomInboxRequirementPolicy {
    fun fromFailure(source: String, message: String?): VyomInboxStore.Draft? {
        val value = message.orEmpty().trim()
        if (value.isBlank()) return null
        val lower = value.lowercase()
        return when {
            "save a github token" in lower || "github token is missing" in lower ->
                draft(
                    VyomInboxStore.Category.SECRET,
                    "GitHub repository access is needed",
                    "Vyom cannot inspect or create a draft pull request until a fine-grained GitHub token is configured. Add it only in Vyom's secure credential settings; never paste the value into chat or Inbox.",
                    "Vyom → Profile → Controlled Self-Modification → SAVE GITHUB TOKEN",
                    source,
                    "github-repository-token",
                    "GITHUB_TOKEN"
                )
            "provider key is not configured" in lower || "save the" in lower && "api key" in lower ->
                draft(
                    VyomInboxStore.Category.SECRET,
                    "AI model credential is missing",
                    "The selected model provider has no saved credential. Add the provider key in Vyom's secure model settings; the Inbox stores only this request, never the key.",
                    "Vyom → Profile → NVIDIA API key (encrypted on device)",
                    source,
                    "selected-model-provider-key",
                    "NVIDIA_API_KEY"
                )
            "github mcp authorization failed" in lower || "token access" in lower ->
                draft(
                    VyomInboxStore.Category.PERMISSION,
                    "GitHub token permissions need attention",
                    "GitHub rejected the configured token. Check that it is limited to the intended repository and has only the required Contents, Pull requests and Actions permissions.",
                    "GitHub → Fine-grained token settings",
                    source,
                    "github-token-permissions",
                    "GITHUB_TOKEN"
                )
            "github mcp is missing" in lower || "enable the repos toolset" in lower ->
                draft(
                    VyomInboxStore.Category.CONFIGURATION,
                    "GitHub MCP repository tools are unavailable",
                    "Enable the repository read/write toolset for the connected GitHub MCP integration, then reconnect Vyom.",
                    "GitHub MCP connection settings",
                    source,
                    "github-mcp-repository-toolset"
                )
            "autopolis_llm_api_key" in lower ->
                draft(
                    VyomInboxStore.Category.CONFIGURATION,
                    "Autopolis-owned model key is not a Vyom prerequisite",
                    "Vyom must use its own configured model provider. AUTOPOLIS_LLM_API_KEY is only for Autopolis's separate agent runtime and is not required for Vyom direct execution. Do not add this key solely for Vyom; if the bridge requires it, the backend is incorrectly coupled to Autopolis agent-run.",
                    "Autopolis backend → inspect bridge/runtime coupling",
                    source,
                    "autopolis-llm-key-not-required-for-vyom"
                )
            "autopolis_github_token" in lower ->
                draft(
                    VyomInboxStore.Category.CONFIGURATION,
                    "Autopolis-owned GitHub key is not a Vyom prerequisite",
                    "Vyom must use its own scoped GitHub credential for its authorized repository work. AUTOPOLIS_GITHUB_TOKEN is only for Autopolis backend-owned GitHub operations and is not required for Vyom direct execution. Do not add it solely for Vyom; if the bridge requires it, fix that backend coupling.",
                    "Autopolis backend → inspect bridge/runtime coupling",
                    source,
                    "autopolis-github-key-not-required-for-vyom"
                )
            "nvidia_api_key" in lower || "gemini_api_key" in lower ->
                draft(
                    VyomInboxStore.Category.SECRET,
                    "Vyom model provider credential is missing",
                    "Add the selected provider credential in Vyom's encrypted Profile settings. The Inbox stores only the configuration name, never the value.",
                    if ("nvidia_api_key" in lower) "Vyom → Profile → NVIDIA API key (encrypted on device)" else "Vyom → Profile → Gemini provider field (not yet implemented)",
                    source,
                    "vyom-model-provider-key",
                    if ("nvidia_api_key" in lower) "NVIDIA_API_KEY" else "GEMINI_API_KEY"
                )
            "autopolis mission runner is not configured" in lower ||
                "autopolis mission status endpoint is not available" in lower ||
                "autopolis mission status is unavailable" in lower ->
                draft(
                    VyomInboxStore.Category.CONFIGURATION,
                    "Hermes Autopolis mission runner is not deployed",
                    "The backlog can be read, but Hermes does not yet expose the permanent Autopolis mission status/runtime. Deploy the reviewed Hermes mission-runner update before expecting autonomous execution.",
                    "Hermes server → reviewed Vyom Autopolis mission update",
                    source,
                    "autopolis-mission-runner-not-deployed"
                )
            "vyom_source_file_read_incomplete" in lower ->
                draft(
                    VyomInboxStore.Category.CONFIGURATION,
                    "Vyom could not safely read the complete source file",
                    "The Autopolis repository returned an incomplete or truncated source file. Vyom stopped before overwriting it. Check repository access and file contents, then retry.",
                    "Autopolis GitHub repository → source file",
                    source,
                    "autopolis-source-read-incomplete"
                )
            "vyom_source_file_too_large" in lower ->
                draft(
                    VyomInboxStore.Category.CONFIGURATION,
                    "Autopolis source file exceeds Vyom's safe editing limit",
                    "This file is larger than Vyom's current 80,000-character / 4,000-line editing limit. Vyom did not overwrite it. Split the repair into smaller source files or provide a narrower task.",
                    "Autopolis GitHub repository → source file",
                    source,
                    "autopolis-source-file-too-large"
                )
            "autopolis_vyom_github_token_missing" in lower ->
                draft(
                    VyomInboxStore.Category.SECRET,
                    "Vyom repository-write credential is missing",
                    "Add AUTOPOLIS_VYOM_GITHUB_TOKEN to the Autopolis server environment with access only to the approved Autopolis repository; never add it to Vyom Android, chat or Inbox.",
                    "Autopolis server → private environment variables",
                    source,
                    "autopolis-vyom-github-token",
                    "AUTOPOLIS_VYOM_GITHUB_TOKEN"
                )
            "autopolis_vyom_repository_binding_missing" in lower ||
                "autopolis_vyom_repository_map" in lower ->
                missingAutopolisRepositoryBinding(source)
            "autopolis_vyom_lifecycle_not_migrated" in lower ->
                draft(
                    VyomInboxStore.Category.CONFIGURATION,
                    "Autopolis task lifecycle migration is not installed",
                    "The source-task claim, lease, verification and completion SQL migration must be applied on the Autopolis database before Vyom can execute original tasks. No secret is needed for this item.",
                    "Autopolis database → reviewed Supabase migration",
                    source,
                    "autopolis-vyom-lifecycle-migration"
                )
            "vyom_pull_request_checks_pending" in lower ->
                draft(
                    VyomInboxStore.Category.CONFIGURATION,
                    "Autopolis draft PR checks are still running",
                    "Vyom will keep the source task leased and retry verification. A task is not marked complete until the Autopolis repository CI checks pass.",
                    "Autopolis GitHub repository → draft PR checks",
                    source,
                    "autopolis-vyom-pr-checks-pending"
                )
            "vyom_pull_request_checks_failed" in lower ->
                draft(
                    VyomInboxStore.Category.CONFIGURATION,
                    "Autopolis draft PR checks failed",
                    "The source task is not complete. Review the draft PR checks; Vyom will retry the task after the failure is addressed.",
                    "Autopolis GitHub repository → draft PR checks",
                    source,
                    "autopolis-vyom-pr-checks-failed"
                )
            "vyom_artifact_evidence_missing" in lower ->
                draft(
                    VyomInboxStore.Category.CONFIGURATION,
                    "Autopolis deliverable artifact was not saved",
                    "Vyom cannot complete this source task because Autopolis has no non-empty private deliverable file recorded for it. Check the bridge artifact storage migration and permissions.",
                    "Autopolis database → private deliverable storage",
                    source,
                    "autopolis-vyom-artifact-storage"
                )
            "autopolis_bridge_unauthorized" in lower ->
                draft(
                    VyomInboxStore.Category.SECRET,
                    "Hermes and Autopolis bridge credentials do not match",
                    "Set the same AUTOPOLIS_VYOM_BRIDGE_TOKEN value in the Hermes and Autopolis server environments. Keep it server-side; never add it to the Android app.",
                    destination.orEmpty().ifBlank { "Hermes + Autopolis servers → private environment variables" },
                    source,
                    "autopolis-vyom-bridge-token",
                    "AUTOPOLIS_VYOM_BRIDGE_TOKEN"
                )
            "autopolis_lifecycle_admin_token" in lower || "owner lifecycle token required" in lower ->
                draft(
                    VyomInboxStore.Category.SECRET,
                    "Autopolis owner authorization is not configured",
                    "Autopolis task execution requires its owner lifecycle token on the Autopolis server. Configure it server-side only; do not put it in the Vyom APK, chat, or Inbox.",
                    "Autopolis server → private environment variables",
                    source,
                    "autopolis-owner-lifecycle-token",
                    "AUTOPOLIS_LIFECYCLE_ADMIN_TOKEN"
                )
            "autopolis_vyom_bridge_token" in lower ->
                draft(
                    VyomInboxStore.Category.SECRET,
                    "Autopolis ↔ Vyom bridge credential is missing",
                    "Configure the bridge credential on the Autopolis and Hermes servers. Keep it server-side; Vyom Android must never contain this service-to-service secret.",
                    "Autopolis + Hermes server → private environment variables",
                    source,
                    "autopolis-vyom-bridge-token",
                    "AUTOPOLIS_VYOM_BRIDGE_TOKEN"
                )
            "autopolis bridge is not configured" in lower ||
                "autopolis bridge timed out" in lower ||
                "autopolis bridge request failed" in lower ->
                draft(
                    VyomInboxStore.Category.CONFIGURATION,
                    "Autopolis backlog bridge is unavailable",
                    "Check AUTOPOLIS_VYOM_BRIDGE_URL and AUTOPOLIS_VYOM_BRIDGE_TOKEN on Hermes, and confirm the Autopolis bridge endpoint is reachable over HTTPS. Keep the token server-side; do not add it to Vyom Android.",
                    "Hermes server → private environment variables and Autopolis bridge endpoint",
                    source,
                    "autopolis-vyom-bridge-configuration"
                )
            "autopolis" in lower && ("completion endpoint" in lower || "claim endpoint" in lower || "artifact endpoint" in lower) ->
                draft(
                    VyomInboxStore.Category.CONFIGURATION,
                    "Autopolis execution bridge needs an API capability",
                    "The current bridge cannot complete this operation. Add authenticated task claim/lease, artifact publication, verification and source-task completion support before Vyom reports a task complete.",
                    "Autopolis backend → Vyom bridge API",
                    source,
                    "autopolis-task-lifecycle-api"
                )
            else -> null
        }
    }

    fun fromConfigurationRequirement(
        source: String,
        key: String?,
        title: String?,
        instructions: String?,
        destination: String? = null
    ): VyomInboxStore.Draft? {
        val requirementKey = key.orEmpty().trim().uppercase()
        val safeTitle = title.orEmpty().trim().take(120).ifBlank { "Autopolis mission configuration is required" }
        val safeInstructions = instructions.orEmpty().trim().take(1_000)
        return when (requirementKey) {
            "GITHUB_TOKEN" -> draft(
                VyomInboxStore.Category.SECRET,
                "Hermes GitHub repository token is required",
                "$safeTitle. $safeInstructions Grant Contents read/write, Pull requests read/write, Actions read and Metadata read only for mapped repositories. Add the fine-grained token only to the Hermes server environment; never paste it into chat, Inbox or the Android app.",
                destination.orEmpty().ifBlank { "Hermes Render → private environment variable GITHUB_TOKEN" },
                source,
                "hermes-github-repository-token",
                "GITHUB_TOKEN"
            )
            "AUTOPOLIS_VYOM_REPOSITORY_MAP" -> draft(
                VyomInboxStore.Category.CONFIGURATION,
                "Autopolis repository mapping is missing",
                "$safeTitle. $safeInstructions Add the explicit company/team repository map on Autopolis and mirror the exact same map in Hermes. Never route unrelated companies through a shared repository.",
                destination.orEmpty().ifBlank { "Autopolis server + Hermes Render → AUTOPOLIS_VYOM_REPOSITORY_MAP" },
                source,
                "hermes-autopolis-repository-map",
                "AUTOPOLIS_VYOM_REPOSITORY_MAP"
            )
            "AUTOPOLIS_VYOM_GITHUB_TOKEN" -> draft(
                VyomInboxStore.Category.SECRET,
                "Autopolis server GitHub token is required",
                "$safeTitle. $safeInstructions Add the repository-scoped token to the Autopolis server only; never add it to Hermes, Android or chat.",
                destination.orEmpty().ifBlank { "Autopolis server → private environment variable AUTOPOLIS_VYOM_GITHUB_TOKEN" },
                source,
                "autopolis-vyom-github-token",
                "AUTOPOLIS_VYOM_GITHUB_TOKEN"
            )
            "AUTOPOLIS_VYOM_BRIDGE_URL+AUTOPOLIS_VYOM_BRIDGE_TOKEN",
            "AUTOPOLIS_VYOM_BRIDGE_TOKEN" -> draft(
                VyomInboxStore.Category.SECRET,
                "Hermes ↔ Autopolis bridge configuration is required",
                "$safeTitle. $safeInstructions Configure the HTTPS bridge URL and the same service-to-service bearer token on Hermes and Autopolis servers. Keep the token server-side; never add it to Vyom Android.",
                "Hermes + Autopolis servers → private environment variables",
                source,
                "autopolis-vyom-bridge-configuration",
                "AUTOPOLIS_VYOM_BRIDGE_TOKEN"
            )
            "AUTOPOLIS_VYOM_LIFECYCLE_MIGRATION" -> draft(
                VyomInboxStore.Category.CONFIGURATION,
                "Autopolis task lifecycle migration is required",
                "$safeTitle. $safeInstructions Apply and verify the reviewed lifecycle migration on the Autopolis database before enabling task claims. No secret is needed.",
                destination.orEmpty().ifBlank { "Autopolis Supabase → reviewed Vyom lifecycle migration" },
                source,
                "autopolis-vyom-lifecycle-migration"
            )
            else -> fromFailure(source, "$requirementKey is required. $safeTitle. $safeInstructions")
        }
    }

    fun unsupportedAutopolisTask(
        taskId: String,
        title: String,
        deliverableType: String,
        reason: String? = null,
        companyId: String? = null,
        teamId: String? = null
    ): VyomInboxStore.Draft {
        if (reason == "repository_binding_missing") {
            return missingAutopolisRepositoryBinding(
                "Autopolis task #${taskId.take(32)} (${title.take(120)}) needs an approved repository binding. Company: ${companyId.orEmpty()}, team: ${teamId.orEmpty()}."
            )
        }
        if (reason == "retry_limit_reached") {
            return draft(
                VyomInboxStore.Category.CONFIGURATION,
                "Autopolis task needs owner review after five attempts",
                "Task #${taskId.take(32)} (${title.take(120)}) reached Vyom's five-attempt safety limit. Vyom stopped retrying and did not mark the task complete. Inspect the saved draft/artifacts and task error before manually authorizing another attempt.",
                "Autopolis → source task and saved artifacts",
                "Autopolis mission",
                "autopolis-task-retry-limit-${taskId.take(32)}"
            )
        }
        val safeType = deliverableType.trim().lowercase().take(40).ifBlank { "unknown" }
        val safeTitle = title.trim().take(120).ifBlank { "Untitled Autopolis task" }
        val safeId = taskId.trim().take(32)
        return draft(
            VyomInboxStore.Category.CONFIGURATION,
            "Autopolis deliverable adapter is not available",
            "Task #$safeId ($safeTitle) requires the '$safeType' deliverable type. Vyom does not yet have a verified adapter for this type, so it will not claim or mark the task complete. Add and test the matching adapter in Hermes before retrying.",
            "Hermes → Vyom Autopolis mission adapters",
            "Autopolis mission",
            "autopolis-unsupported-adapter-$safeType"
        )
    }

    fun missingAutopolisRepositoryBinding(source: String = "Autopolis mission"): VyomInboxStore.Draft =
        draft(
            VyomInboxStore.Category.CONFIGURATION,
            "Autopolis repository mapping is missing",
            "Add AUTOPOLIS_VYOM_REPOSITORY_MAP to the Autopolis server as JSON with explicit teams and companies maps, for example: {\"teams\": {\"<team-uuid>\": \"owner/repository\"}, \"companies\": {\"10\": \"owner/repository\"}}. Map only repositories approved for each system; do not point unrelated companies to one shared repository. Keep AUTOPOLIS_VYOM_GITHUB_TOKEN separate and server-side.",
            "Autopolis server → private environment variable AUTOPOLIS_VYOM_REPOSITORY_MAP",
            source,
            "autopolis-vyom-repository-map",
            "AUTOPOLIS_VYOM_REPOSITORY_MAP"
        )

    fun missingAutopolisLifecycleApi(source: String = "Autopolis mission"): VyomInboxStore.Draft =
        draft(
            VyomInboxStore.Category.CONFIGURATION,
            "Autopolis needs a secure Vyom execution bridge",
            "The existing GET /api/v1/autopolis/tasks reads backlog, but its POST path creates a separate Vyom Construction task and must not be used. Proposed routes (not live): POST /api/v1/autopolis/vyom/tasks/:id/claim, /heartbeat, /artifacts, /verify, /complete and /release. The task contract must include acceptance criteria, dependencies, approved repository/path binding and base revision. Keep AUTOPOLIS_VYOM_BRIDGE_URL/TOKEN on Hermes/Autopolis servers and lifecycle authorization server-side. See docs/AUTOPOLIS_VYOM_DIRECT_EXECUTION_API.md. The bridge must support independent verification and source-task completion. Until implemented, Vyom must not claim a task is complete.",
            "Autopolis backend → api/vyom-bridge.js and its server-side policy",
            source,
            "autopolis-secure-task-lifecycle-api"
        )

    private fun draft(
        category: VyomInboxStore.Category,
        title: String,
        details: String,
        destination: String,
        source: String,
        dedupeKey: String,
        configKey: String? = null
    ) = VyomInboxStore.Draft(
        category = category,
        title = title,
        details = details,
        destination = destination,
        source = source.take(80),
        dedupeKey = dedupeKey,
        configKey = configKey
    )
}
