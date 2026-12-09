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
                    "Vyom → Profile → Secure credentials",
                    source,
                    "github-repository-token",
                    "GITHUB_TOKEN"
                )
            "provider key is not configured" in lower || "save the" in lower && "api key" in lower ->
                draft(
                    VyomInboxStore.Category.SECRET,
                    "AI model credential is missing",
                    "The selected model provider has no saved credential. Add the provider key in Vyom's secure model settings; the Inbox stores only this request, never the key.",
                    "Vyom → Profile → Model provider settings",
                    source,
                    "selected-model-provider-key",
                    "MODEL_PROVIDER_API_KEY"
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
            "autopolis_vyom_bridge_token" in lower || "autopolis bridge is not configured" in lower ->
                draft(
                    VyomInboxStore.Category.SECRET,
                    "Autopolis ↔ Vyom bridge credential is missing",
                    "Configure the bridge credential on the Autopolis and Hermes servers. Keep it server-side; Vyom Android must never contain this service-to-service secret.",
                    "Autopolis + Hermes server → private environment variables",
                    source,
                    "autopolis-vyom-bridge-token",
                    "AUTOPOLIS_VYOM_BRIDGE_TOKEN"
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

    fun missingAutopolisLifecycleApi(source: String = "Autopolis mission"): VyomInboxStore.Draft =
        draft(
            VyomInboxStore.Category.CONFIGURATION,
            "Autopolis needs a secure Vyom execution bridge",
            "The existing bridge can read backlog data but its write path creates a Vyom Construction task. Vyom needs authenticated source-task claim/lease, heartbeat, artifact upload, independent verification and source-task completion endpoints. Until those exist, Vyom must not claim an Autopolis task is completed.",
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
