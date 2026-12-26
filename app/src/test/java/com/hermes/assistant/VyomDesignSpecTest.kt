package com.hermes.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VyomDesignSpecTest {
    @Test fun designTokensMatchTheAuroraPalette() {
        assertEquals(0xFF050507.toInt(), VyomDesignSpec.BACKGROUND)
        assertEquals(0xFF0C0C11.toInt(), VyomDesignSpec.GLASS)
        assertEquals(0xFF38BDF8.toInt(), VyomDesignSpec.CYAN)
        assertEquals(0xFF8B5CF6.toInt(), VyomDesignSpec.VIOLET)
        assertEquals(0xFFFBBF24.toInt(), VyomDesignSpec.AMBER)
        assertEquals(0xFF34D399.toInt(), VyomDesignSpec.GREEN)
        assertEquals(0xFFFF5C7A.toInt(), VyomDesignSpec.ROSE)
        assertEquals(0xFFF5F7FA.toInt(), VyomDesignSpec.TEXT_PRIMARY)
        assertEquals(0xFF9BA3B4.toInt(), VyomDesignSpec.TEXT_SECONDARY)
        assertEquals(0xFFD946EF.toInt(), VyomDesignSpec.MAGENTA_FLARE)
        assertEquals(0xFFA78BFA.toInt(), VyomDesignSpec.LAVENDER)
        assertEquals(VyomDesignSpec.CYAN, VyomDesignSpec.AURORA_TEAL)
        assertEquals(VyomDesignSpec.VIOLET, VyomDesignSpec.NEBULA_VIOLET)
        assertEquals(VyomDesignSpec.AMBER, VyomDesignSpec.SOLAR_AMBER)
    }

    @Test fun spacingAndTypeGridsAreEightPointBased() {
        assertEquals(listOf(4, 8, 16, 24, 32, 48), VyomDesignSpec.spacingGridDp)
        VyomDesignSpec.spacingGridDp.forEach { step ->
            assertTrue("spacing step must be a multiple of 4: $step", step % 4 == 0)
        }
        listOf(8, 16, 24, 32, 48).forEach { step ->
            assertTrue("major step missing from grid: $step", VyomDesignSpec.spacingGridDp.contains(step))
        }
        assertEquals(listOf(10, 12, 14, 16, 18, 24, 32, 40), VyomDesignSpec.typeScaleSp)
    }

    @Test fun settingsHubGroupsRouteOnlyToExistingDestinations() {
        val ids = VyomDesignSpec.drawerItems.map { it.id }.toSet()
        assertEquals(listOf("assistant", "brain", "safety", "system"),
            VyomDesignSpec.settingsHubGroups.map { it.id })
        VyomDesignSpec.settingsHubGroups.forEach { group ->
            assertTrue("${group.id} group must not be empty", group.destinations.isNotEmpty())
            group.destinations.forEach { id ->
                assertTrue("${group.id} -> unknown destination $id", ids.contains(id))
                assertTrue("hub must not self-route: $id", id != "settings")
            }
        }
        val flat = VyomDesignSpec.settingsHubGroups.flatMap { it.destinations }
        assertEquals("hub destinations must be unique", flat.size, flat.distinct().size)
    }

    @Test fun liveActivityDestinationIsExposedAndEnabled() {
        val item = VyomDesignSpec.drawerItems.firstOrNull { it.id == "activity" }
        assertTrue("activity drawer destination missing", item != null && item.enabled)
        assertEquals("Assistant", item!!.section)
        assertTrue(VyomDesignSpec.visibleDrawerItems().any { it.id == "activity" })
    }

    @Test fun bottomNavigationMatchesFivePrimaryDestinations() {
        assertEquals(
            listOf("home", "chat", "live", "tasks", "profile"),
            VyomDesignSpec.bottomNavigation.map { it.id }
        )
    }

    @Test fun drawerExposesExistingAndDesignedWorkspaceDestinations() {
        val ids = VyomDesignSpec.drawerItems.map { it.id }
        listOf(
            "home", "automations", "animations", "videos", "images", "vfx", "cgi", "sfx",
            "tasks", "control", "assistant_control", "skills", "connections", "audit", "permissions", "memory",
            "instructions", "voice", "system", "icons", "settings"
        ).forEach { assertTrue("Missing drawer destination: $it", ids.contains(it)) }
        assertEquals(ids.size, ids.distinct().size)
    }

    @Test fun orbStatesHaveExplicitVisualSemantics() {
        assertEquals(VyomDesignSpec.VIOLET, VyomDesignSpec.orbAccent(VyomDesignSpec.OrbState.READY))
        assertEquals(VyomDesignSpec.CYAN, VyomDesignSpec.orbAccent(VyomDesignSpec.OrbState.LISTENING))
        assertEquals(VyomDesignSpec.LAVENDER, VyomDesignSpec.orbAccent(VyomDesignSpec.OrbState.THINKING))
        assertEquals(VyomDesignSpec.AMBER, VyomDesignSpec.orbAccent(VyomDesignSpec.OrbState.SPEAKING))
        assertEquals(VyomDesignSpec.MAGENTA_FLARE, VyomDesignSpec.orbAccent(VyomDesignSpec.OrbState.TASK_RUNNING))
        assertEquals(VyomDesignSpec.MAGENTA_FLARE, VyomDesignSpec.orbAccent(VyomDesignSpec.OrbState.CONTROL_ACTIVE))
        assertEquals(VyomDesignSpec.AMBER, VyomDesignSpec.orbAccent(VyomDesignSpec.OrbState.CONFIRM_NEEDED))
        assertEquals(VyomDesignSpec.ROSE, VyomDesignSpec.orbAccent(VyomDesignSpec.OrbState.ERROR))
        assertEquals(VyomDesignSpec.TEXT_SECONDARY, VyomDesignSpec.orbAccent(VyomDesignSpec.OrbState.OFFLINE))
    }

    @Test fun orbStatesMapToRendererModesWithoutChangingThemePreferences() {
        assertEquals(0, VyomDesignSpec.orbMode(VyomDesignSpec.OrbState.READY))
        assertEquals(0, VyomDesignSpec.orbMode(VyomDesignSpec.OrbState.LISTENING))
        assertEquals(2, VyomDesignSpec.orbMode(VyomDesignSpec.OrbState.THINKING))
        assertEquals(2, VyomDesignSpec.orbMode(VyomDesignSpec.OrbState.SPEAKING))
        assertEquals(1, VyomDesignSpec.orbMode(VyomDesignSpec.OrbState.TASK_RUNNING))
        assertEquals(1, VyomDesignSpec.orbMode(VyomDesignSpec.OrbState.CONTROL_ACTIVE))
        assertEquals(4, VyomDesignSpec.orbMode(VyomDesignSpec.OrbState.MUTED))
        assertEquals(4, VyomDesignSpec.orbMode(VyomDesignSpec.OrbState.OFFLINE))
        assertEquals(5, VyomDesignSpec.orbMode(VyomDesignSpec.OrbState.ERROR))
    }


    @Test fun skillCatalogExposesBoundedUiAutomationAsAConfirmationGatedSkill() {
        assertEquals(
            listOf("open_app", "volume", "torch", "settings", "ui_agent"),
            VyomDesignSpec.deviceSkills.map { it.id }
        )
        assertTrue(VyomDesignSpec.deviceSkills.filter { it.id != "ui_agent" }.all { it.risk == "SAFE" })
        assertEquals("CONFIRM", VyomDesignSpec.deviceSkills.first { it.id == "ui_agent" }.risk)
    }


    @Test fun taskStatusPillsUseDistinctHonestStates() {
        assertEquals(VyomDesignSpec.MAGENTA_FLARE, VyomDesignSpec.taskStatusAccent("queued"))
        assertEquals(VyomDesignSpec.MAGENTA_FLARE, VyomDesignSpec.taskStatusAccent("pending"))
        assertEquals(VyomDesignSpec.MAGENTA_FLARE, VyomDesignSpec.taskStatusAccent("running"))
        assertEquals(VyomDesignSpec.GREEN, VyomDesignSpec.taskStatusAccent("completed"))
        assertEquals(VyomDesignSpec.ROSE, VyomDesignSpec.taskStatusAccent("failed"))
        assertEquals(VyomDesignSpec.TEXT_SECONDARY, VyomDesignSpec.taskStatusAccent("unknown"))
    }


    @Test fun drawerShowsOnlyImplementedDestinationsAndNeverRendersSoonPlaceholders() {
        val visibleIds = VyomDesignSpec.visibleDrawerItems().map { it.id }
        // automations left the drawer in the owner-approved prune (A3b); the Settings
        // hub still routes to it, so the destination itself remains reachable.
        assertTrue(visibleIds.containsAll(listOf("home", "tasks", "control", "skills", "memory")))
        assertFalse(visibleIds.any { it in setOf("animations", "videos", "images", "vfx", "cgi", "sfx", "icons") })
        assertEquals(visibleIds.size, visibleIds.distinct().size)
    }

    @Test fun drawerSearchOnlyReturnsEnabledDestinations() {
        val results = VyomDesignSpec.visibleDrawerItems("vfx")
        assertTrue(results.isEmpty())
        assertTrue(VyomDesignSpec.visibleDrawerItems("memory").any { it.id == "memory" })
    }
}
