package com.hermes.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VyomAutopolisBacklogPresentationTest {
    @Test fun metadataShowsOriginalSourceTaskAndRoutingContext() {
        val task = sampleTask()

        val value = VyomAutopolisBacklogPresentation.metadata(task)

        assertTrue(value.contains("SOURCE TASK #42"))
        assertTrue(value.contains("QUEUED"))
        assertTrue(value.contains("PRIORITY HIGH"))
        assertTrue(value.contains("WEBSITE"))
        assertTrue(value.contains("Autopolis City"))
        assertTrue(value.contains("company-7"))
        assertTrue(value.contains("Platform team"))
        assertTrue(value.contains("team-4"))
    }

    @Test fun descriptionIsBoundedAndNeverReturnsBlank() {
        val task = sampleTask().copy(description = "x".repeat(1_500))

        val value = VyomAutopolisBacklogPresentation.description(task, 120)

        assertEquals(120, value.length)
        assertTrue(value.endsWith("…"))
        assertTrue(VyomAutopolisBacklogPresentation.description(task.copy(description = " ")).isNotBlank())
    }

    private fun sampleTask() = VyomAutopolisTask(
        id = "42",
        title = "Repair dashboard",
        description = "Restore dashboard and add regression tests.",
        status = "queued",
        priority = "high",
        deliverableType = "website",
        companyId = "company-7",
        teamId = "team-4",
        companyName = "Autopolis City",
        teamName = "Platform team",
        createdAt = "2026-12-08T09:00:00Z",
        updatedAt = "2026-12-09T09:00:00Z"
    )
}
