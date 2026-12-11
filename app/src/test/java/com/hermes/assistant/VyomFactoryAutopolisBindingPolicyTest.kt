package com.hermes.assistant

import org.junit.Assert.*
import org.junit.Test

internal class VyomFactoryAutopolisBindingPolicyTest {
    @Test fun createsDedicatedAutopolisBindingWithoutReusingWorkerIdentity() {
        val binding = VyomFactoryAutopolisBindingPolicy.createBinding("a".repeat(40), 1_000L)
        assertEquals("autopolis", binding.systemId)
        assertEquals(VyomFactoryAutopolisBindingPolicy.TRUSTED_REPOSITORY_URL, binding.repositoryUrl)
        assertEquals("a".repeat(40), binding.commitSha)
        assertEquals(VyomFactoryAutopolisBindingPolicy.ALLOWED_PATHS, binding.allowedPaths)
        assertNotEquals(VyomFactoryWorkerBindingPolicy.SYSTEM_ID, binding.systemId)
    }

    @Test fun allowsOnlyExplicitAutopolisSourceScriptAndMigrationRoots() {
        assertTrue(VyomFactoryAutopolisBindingPolicy.allowsPath("src/App.tsx"))
        assertTrue(VyomFactoryAutopolisBindingPolicy.allowsPath("scripts/free_media_smoke.py"))
        assertTrue(VyomFactoryAutopolisBindingPolicy.allowsPath("supabase/migrations/20261201000000_change.sql"))
        assertTrue(VyomFactoryAutopolisBindingPolicy.allowsPath("package.json"))
        assertTrue(VyomFactoryAutopolisBindingPolicy.allowsPath("package-lock.json"))
        assertTrue(VyomFactoryAutopolisBindingPolicy.allowsPath("vite.config.ts"))
        assertTrue(VyomFactoryAutopolisBindingPolicy.allowsPath("tsconfig.app.json"))
        assertTrue(VyomFactoryAutopolisBindingPolicy.allowsPath("tests/unit/App.test.tsx"))
        assertTrue(VyomFactoryAutopolisBindingPolicy.allowsPath("public/logo.svg"))
        for (path in listOf(
            "Dockerfile", "server.js", "api/handler.ts", "render-worker/index.js",
            ".github/workflows/ci.yml", "supabase/config.toml", "../README.md",
            "/src/App.tsx", "src/../package.json", "src\\App.tsx", "src",
            "package.json/child", "index.html/child", "tsconfig.json/child"
        )) assertFalse(path, VyomFactoryAutopolisBindingPolicy.allowsPath(path))
    }

    @Test fun ownerConfirmationIsRequiredAndBindingIsImmutable() {
        val root = createTempDir(prefix = "autopolis-binding-")
        try {
            val registry = VyomFactorySystemRegistry(root)
            val proposed = VyomFactoryAutopolisBindingPolicy.createBinding("b".repeat(40), 1_000L)
            assertThrows(IllegalStateException::class.java) {
                VyomFactoryAutopolisBindingPolicy.register(registry, proposed, ownerConfirmed = false)
            }
            assertNull(registry.get("autopolis"))
            assertEquals(proposed, VyomFactoryAutopolisBindingPolicy.register(
                registry, proposed, ownerConfirmed = true
            ))
            assertThrows(SecurityException::class.java) {
                VyomFactoryAutopolisBindingPolicy.register(
                    registry, proposed.copy(commitSha = "c".repeat(40)), ownerConfirmed = true
                )
            }
            assertEquals(proposed, registry.get("autopolis"))
        } finally { root.deleteRecursively() }
    }

    @Test fun runtimeRequiresAnExplicitOwnerApprovedAutopolisBinding() {
        val root = createTempDir(prefix = "autopolis-required-binding-")
        try {
            val registry = VyomFactorySystemRegistry(root)
            assertThrows(SecurityException::class.java) {
                VyomFactoryAutopolisBindingPolicy.requireBinding(registry)
            }
            val proposed = VyomFactoryAutopolisBindingPolicy.createBinding("f".repeat(40), 1_000L)
            VyomFactoryAutopolisBindingPolicy.register(registry, proposed, ownerConfirmed = true)
            assertEquals(proposed, VyomFactoryAutopolisBindingPolicy.requireBinding(registry))
        } finally { root.deleteRecursively() }
    }

    @Test fun runtimeRejectsARegistryEntryOutsideTheFixedAutopolisRepository() {
        val root = createTempDir(prefix = "autopolis-invalid-binding-")
        try {
            val registry = VyomFactorySystemRegistry(root)
            val invalid = VyomFactorySystemRegistry.Binding(
                systemId = "autopolis",
                repositoryUrl = "https://github.com/attacker/untrusted",
                commitSha = "a".repeat(40),
                allowedPaths = VyomFactoryAutopolisBindingPolicy.ALLOWED_PATHS,
                registeredAtEpochMs = 1_000L
            )
            registry.register(invalid, ownerConfirmed = true)
            assertThrows(SecurityException::class.java) {
                VyomFactoryAutopolisBindingPolicy.requireBinding(registry)
            }
        } finally { root.deleteRecursively() }
    }

    @Test fun migrationRequiresOwnerConfirmationAndCompareAndSwap() {
        val root = createTempDir(prefix = "autopolis-binding-migration-")
        try {
            val registry = VyomFactorySystemRegistry(root)
            val original = VyomFactoryAutopolisBindingPolicy.createBinding("a".repeat(40), 1_000L)
            VyomFactoryAutopolisBindingPolicy.register(registry, original, ownerConfirmed = true)
            val replacement = VyomFactoryAutopolisBindingPolicy.createBinding("b".repeat(40), 2_000L)
            assertThrows(IllegalStateException::class.java) {
                VyomFactoryAutopolisBindingPolicy.migrate(registry, original, replacement, ownerConfirmed = false)
            }
            assertEquals(original, registry.get("autopolis"))
            assertEquals(replacement, VyomFactoryAutopolisBindingPolicy.migrate(
                registry, original, replacement, ownerConfirmed = true
            ))
            assertThrows(SecurityException::class.java) {
                VyomFactoryAutopolisBindingPolicy.migrate(registry, original, replacement, ownerConfirmed = true)
            }
        } finally { root.deleteRecursively() }
    }

    @Test fun existingWorkerBindingRemainsSeparate() {
        val root = createTempDir(prefix = "autopolis-worker-isolation-")
        try {
            val registry = VyomFactorySystemRegistry(root)
            val worker = VyomFactoryWorkerBindingPolicy.createBinding(
                VyomFactoryWorkerBindingPolicy.TRUSTED_REPOSITORY_URL, "d".repeat(40), 1_000L
            )
            VyomFactoryWorkerBindingPolicy.register(registry, worker, ownerConfirmed = true)
            val autopolis = VyomFactoryAutopolisBindingPolicy.createBinding("e".repeat(40), 2_000L)
            VyomFactoryAutopolisBindingPolicy.register(registry, autopolis, ownerConfirmed = true)
            assertEquals(worker, registry.get("worker"))
            assertEquals(autopolis, registry.get("autopolis"))
        } finally { root.deleteRecursively() }
    }
}
