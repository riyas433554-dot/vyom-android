package com.hermes.assistant

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class VyomAutopolisTaskPolicyTest {
    private fun sourceTask(
        status: String = "queued",
        deliverableType: String = "code"
    ) = JSONObject()
        .put("id", "6b4a1a80-8b4a-4b75-8c44-1a2b3c4d5e6f")
        .put("title", "Fix Autopolis task runner")
        .put("description", "Inspect failing worker and add regression tests.")
        .put("status", status)
        .put("progress", 25)
        .put("priority", "high")
        .put("deliverable_type", deliverableType)
        .put("company_name", "Autopolis Engineering")
        .put("team_name", "Platform")

    @Test fun codeTaskIsMappedToVyomConstructionWithSourceEvidence() {
        val request = VyomAutopolisTaskPolicy.delegationRequest(sourceTask())

        assertEquals("[Autopolis] Fix Autopolis task runner", request.title)
        assertEquals("high", request.priority)
        assertEquals("code", request.deliverableType)
        assertTrue(request.description.contains("6b4a1a80-8b4a-4b75-8c44-1a2b3c4d5e6f"))
        assertTrue(request.description.contains("Autopolis Engineering / Platform"))
        assertTrue(request.description.contains("Inspect failing worker"))
    }

    @Test fun completedAndCancelledTasksCannotBeDelegated() {
        assertFalse(VyomAutopolisTaskPolicy.isDelegatable(sourceTask(status = "completed")))
        assertFalse(VyomAutopolisTaskPolicy.isDelegatable(sourceTask(status = "cancelled")))
        assertThrows(IllegalArgumentException::class.java) {
            VyomAutopolisTaskPolicy.delegationRequest(sourceTask(status = "completed"))
        }
    }

    @Test fun nonEngineeringDeliverablesAreNotSentToVyomConstruction() {
        assertFalse(VyomAutopolisTaskPolicy.isDelegatable(sourceTask(deliverableType = "video")))
        assertThrows(IllegalArgumentException::class.java) {
            VyomAutopolisTaskPolicy.delegationRequest(sourceTask(deliverableType = "video"))
        }
    }

    @Test fun numericAutopolisTaskIdsAreAccepted() {
        val task = sourceTask().put("id", 17)
        assertTrue(VyomAutopolisTaskPolicy.isDelegatable(task))
        assertTrue(VyomAutopolisTaskPolicy.delegationRequest(task).description.contains("Source Autopolis task ID: 17"))
    }

    @Test fun delegationRejectsMissingIdentityOrTitle() {
        val missingId = sourceTask().put("id", "")
        val missingTitle = sourceTask().put("title", " ")
        assertThrows(IllegalArgumentException::class.java) {
            VyomAutopolisTaskPolicy.delegationRequest(missingId)
        }
        assertThrows(IllegalArgumentException::class.java) {
            VyomAutopolisTaskPolicy.delegationRequest(missingTitle)
        }
    }
}
