package com.hermes.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeepResearchPlannerTest {

    @Test fun fiveDistinctAnglesAllCarryTheTopic() {
        val angles = DeepResearchPlanner.angles("bulk oil wholesale suppliers")
        assertEquals(5, angles.size)
        assertEquals("bulk oil wholesale suppliers", angles[0].query)
        assertTrue(angles.all { it.query.contains("bulk oil wholesale suppliers") })
        assertEquals(5, angles.map { it.label }.distinct().size)
        assertEquals(5, angles.map { it.query }.distinct().size)
    }

    @Test fun blankTopicHasNoAngles() {
        assertTrue(DeepResearchPlanner.angles("  ").isEmpty())
        assertTrue(DeepResearchPlanner.angles("...").isEmpty())
    }

    @Test fun anglesCoverMarketSuppliersAndRisks() {
        val labels = DeepResearchPlanner.angles("EV charging stations").map { it.label }
        assertTrue(labels.contains("market and price"))
        assertTrue(labels.contains("suppliers and players"))
        assertTrue(labels.contains("risks and comparison"))
        assertTrue(labels.contains("latest"))
    }
}
