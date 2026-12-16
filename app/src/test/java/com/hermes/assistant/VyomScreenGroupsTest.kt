package com.hermes.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Group 3 guardrails: capability grouping must stay truthful (planned items
 * never presented as working) and the autonomy screen must offer every level.
 */
class VyomScreenGroupsTest {

    @Test
    fun everyCatalogEntryAppearsExactlyOnce() {
        val shown = VyomCapabilityGroups.sections().sumOf { it.second.size }
        assertEquals(VyomCapabilityCatalog.entries.size, shown)
    }

    @Test
    fun plannedSectionIsNeverClaimedAsWorking() {
        val planned = VyomCapabilityGroups.sections().first { (header, entries) ->
            entries.any { it.status == VyomCapabilityCatalog.Status.PLANNED } ||
                header.startsWith("PLANNED")
        }.first
        assertTrue("planned header must say NOT INSTALLED: $planned", planned.contains("NOT INSTALLED"))
    }

    @Test
    fun integratedSectionStatesVerificationGap() {
        val integratedHeader = VyomCapabilityGroups.sections().first { (header, entries) ->
            entries.any { it.status == VyomCapabilityCatalog.Status.INTEGRATED }
        }.first
        assertTrue(
            "integrated header must disclose verification gap: $integratedHeader",
            integratedHeader.contains("NOT FULLY END-TO-END VERIFIED")
        )
        assertEquals(
            1,
            VyomCapabilityGroups.count(VyomCapabilityCatalog.Status.INTEGRATED)
        )
    }

    @Test
    fun autonomyScreenOffersEveryLevelInOrder() {
        assertEquals(Autonomy.entries.toList(), VyomAutonomyScreen.LEVELS.map { it.level })
        assertEquals(Autonomy.L2, Autonomy.restore(null))
    }
}
