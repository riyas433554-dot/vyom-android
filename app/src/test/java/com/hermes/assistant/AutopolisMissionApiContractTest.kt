package com.hermes.assistant

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

class AutopolisMissionApiContractTest {
    @Test fun usesExistingBacklogEndpointWithoutUnsupportedPaginationParameters() {
        assertEquals("/api/v1/autopolis/tasks", AutopolisMissionApiContract.tasksPath())
    }

    @Test fun requiresMissionObjectInMissionResponse() {
        val mission = JSONObject().put("status", "running").put("completed_count", 3)
        assertEquals(
            mission.toString(),
            AutopolisMissionApiContract.missionFromResponse(JSONObject().put("mission", mission)).toString()
        )
        assertThrows(IllegalStateException::class.java) {
            AutopolisMissionApiContract.missionFromResponse(JSONObject())
        }
    }

    @Test fun parsesAutopolisBacklogAndReportsTruncation() {
        val task = JSONObject().put("id", 42).put("title", "Repair app").put("status", "queued")
        val response = JSONObject()
            .put("source_of_truth", "Autopolis")
            .put("tasks", JSONArray().put(task))
            .put("next_offset", 50)
            .put("truncated", true)
        assertEquals(1, AutopolisMissionApiContract.tasksFromResponse(response).size)
        assertEquals(42, AutopolisMissionApiContract.tasksFromResponse(response).single().optInt("id"))
        assertEquals(50, AutopolisMissionApiContract.nextOffset(response))
        assertTrue(AutopolisMissionApiContract.isTruncated(response))
    }

    @Test fun rejectsMalformedBacklogAndNonAutopolisSource() {
        assertThrows(IllegalStateException::class.java) {
            AutopolisMissionApiContract.tasksFromResponse(JSONObject().put("tasks", JSONObject()))
        }
        assertThrows(IllegalStateException::class.java) {
            AutopolisMissionApiContract.tasksFromResponse(
                JSONObject().put("source_of_truth", "Other").put("tasks", JSONArray())
            )
        }
    }

    @Test fun rejectsInvalidTaskRowsAndOutOfRangeNextOffset() {
        assertThrows(IllegalStateException::class.java) {
            AutopolisMissionApiContract.tasksFromResponse(
                JSONObject().put("source_of_truth", "Autopolis")
                    .put("tasks", JSONArray().put(JSONObject().put("id", 0).put("status", "queued")))
            )
        }
        assertThrows(IllegalStateException::class.java) {
            AutopolisMissionApiContract.nextOffset(JSONObject().put("next_offset", 6000))
        }
    }

    @Test fun absentNextOffsetMeansBacklogIsNotMarkedTruncated() {
        assertEquals(null, AutopolisMissionApiContract.nextOffset(JSONObject()))
        assertTrue(!AutopolisMissionApiContract.isTruncated(JSONObject()))
    }
}
