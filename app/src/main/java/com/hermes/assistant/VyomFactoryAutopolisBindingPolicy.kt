package com.hermes.assistant

/** Dedicated, owner-approved binding for Autopolis tasks; never aliases the self-update worker. */
internal object VyomFactoryAutopolisBindingPolicy {
    const val SYSTEM_ID = "autopolis"
    const val BASE_BRANCH = "main"
    const val TRUSTED_REPOSITORY_URL = "https://github.com/riyas433554-dot/autopolis-royal-v3"
    val ALLOWED_PATHS = listOf(
        "src", "scripts", "supabase/migrations", "test", "tests", "public",
        "package.json", "package-lock.json", "vite.config.ts", "eslint.config.js",
        "index.html", "tsconfig.json", "tsconfig.app.json", "tsconfig.node.json"
    )

    fun createBinding(baseSha: String, registeredAtEpochMs: Long): VyomFactorySystemRegistry.Binding {
        require(baseSha.matches(Regex("^[a-f0-9]{40}$"))) {
            "Autopolis base SHA must be the exact 40-character lowercase hexadecimal commit"
        }
        require(registeredAtEpochMs > 0L)
        return VyomFactorySystemRegistry.Binding(
            systemId = SYSTEM_ID,
            repositoryUrl = TRUSTED_REPOSITORY_URL,
            commitSha = baseSha,
            allowedPaths = ALLOWED_PATHS,
            registeredAtEpochMs = registeredAtEpochMs
        )
    }

    private val ALLOWED_ROOT_FILES = setOf(
        "package.json", "package-lock.json", "vite.config.ts", "eslint.config.js",
        "index.html", "tsconfig.json", "tsconfig.app.json", "tsconfig.node.json"
    )
    private val ALLOWED_DIRECTORIES = ALLOWED_PATHS.toSet() - ALLOWED_ROOT_FILES

    fun allowsPath(path: String): Boolean {
        if (!isSafeRelativePath(path)) return false
        return path in ALLOWED_ROOT_FILES ||
            ALLOWED_DIRECTORIES.any { root -> path.startsWith("$root/") }
    }

    fun requireAllowedPath(path: String) {
        if (!allowsPath(path)) {
            throw SecurityException("Autopolis path is outside the approved source, scripts, and migration roots")
        }
    }

    fun register(
        registry: VyomFactorySystemRegistry,
        proposed: VyomFactorySystemRegistry.Binding,
        ownerConfirmed: Boolean
    ): VyomFactorySystemRegistry.Binding {
        check(ownerConfirmed) { "Owner confirmation is required to bind Autopolis" }
        require(proposed.systemId == SYSTEM_ID)
        require(proposed.repositoryUrl == TRUSTED_REPOSITORY_URL)
        require(proposed.allowedPaths == ALLOWED_PATHS)
        createBinding(proposed.commitSha, proposed.registeredAtEpochMs)
        val existing = registry.get(SYSTEM_ID)
        if (existing != null) {
            if (existing.repositoryUrl == proposed.repositoryUrl &&
                existing.commitSha == proposed.commitSha &&
                existing.allowedPaths == proposed.allowedPaths
            ) return existing
            throw SecurityException("Autopolis already has a different immutable binding; explicit migration is required")
        }
        return registry.register(proposed, ownerConfirmed = true)
    }

    fun requireBinding(registry: VyomFactorySystemRegistry): VyomFactorySystemRegistry.Binding {
        val binding = registry.get(SYSTEM_ID)
            ?: throw SecurityException("Owner-approved Autopolis repository binding is missing.")
        if (binding.repositoryUrl != TRUSTED_REPOSITORY_URL || binding.allowedPaths != ALLOWED_PATHS) {
            throw SecurityException("Autopolis binding does not match its fixed repository and allowlist.")
        }
        createBinding(binding.commitSha, binding.registeredAtEpochMs)
        return binding
    }

    fun migrate(
        registry: VyomFactorySystemRegistry,
        existing: VyomFactorySystemRegistry.Binding,
        proposed: VyomFactorySystemRegistry.Binding,
        ownerConfirmed: Boolean
    ): VyomFactorySystemRegistry.Binding {
        check(ownerConfirmed) { "Owner confirmation is required to migrate Autopolis" }
        require(existing.systemId == SYSTEM_ID)
        require(proposed.systemId == SYSTEM_ID && proposed.repositoryUrl == TRUSTED_REPOSITORY_URL &&
            proposed.allowedPaths == ALLOWED_PATHS)
        createBinding(proposed.commitSha, proposed.registeredAtEpochMs)
        return registry.migrate(proposed, expectedExisting = existing, ownerConfirmed = true)
    }

    private fun isSafeRelativePath(path: String): Boolean {
        if (path.isBlank() || path.startsWith("/") || path.startsWith("\\") ||
            path.contains("\\") || path.any { it.isISOControl() }) return false
        val parts = path.split("/")
        if (parts.any { it.isBlank() || it == "." || it == ".." }) return false
        if (path.matches(Regex("^[A-Za-z]:.*"))) return false
        return true
    }
}
