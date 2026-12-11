package com.hermes.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

internal class VyomFactoryTaskRoutingPolicyTest {
    @Test fun unmarkedLegacyTaskContinuesUsingSelfUpdateWorker() {
        assertEquals("worker", VyomFactoryTaskRoutingPolicy.systemId("Fix Vyom self-update"))
    }

    @Test fun explicitAutopolisMarkerRoutesOnlyToAutopolis() {
        assertEquals(
            "autopolis",
            VyomFactoryTaskRoutingPolicy.systemId("Implement task\n\n<!-- VYOM_FACTORY_SYSTEM:autopolis -->")
        )
    }

    @Test fun rejectsUnknownMalformedAndDuplicateRoutingMarkers() {
        for (body in listOf(
            "<!-- VYOM_FACTORY_SYSTEM:unknown -->",
            "<!-- VYOM_FACTORY_SYSTEM:Autopolis -->",
            "<!-- VYOM_FACTORY_SYSTEM:autopolis",
            "<!-- VYOM_FACTORY_SYSTEM:worker --><!-- VYOM_FACTORY_SYSTEM:autopolis -->"
        )) {
            assertThrows(SecurityException::class.java) { VyomFactoryTaskRoutingPolicy.systemId(body) }
        }
    }
}
