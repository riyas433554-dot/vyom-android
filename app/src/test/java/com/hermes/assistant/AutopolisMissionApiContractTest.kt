package com.hermes.assistant

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class AutopolisMissionApiContractTest {
    @Test fun buildsBoundedBacklogPaginationPath() {
        assertEquals(
            "/api/v1/autopolis/tasks?limit=50&offset=100",
            AutopolisMissionApiContract.tasksPath(limit = 50, offset = 100)
        )
    }

    @Test fun rejectsOutOfRangeBacklogPagination() {
        assertThrows(IllegalArgumentException::class.java) {
            AutopolisMissionApiContract.tasksPath(limit = 0, offset = 0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            AutopolisMissionApiContract.tasksPath(limit = 501, offset = 0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            AutopolisMissionApiContract.tasksPath(limit = 50, offset = -1)
        }
        assertThrows(IllegalArgumentException::class.java) {
            AutopolisMissionApiContract.tasksPath(limit = 50, offset = 5001)
        }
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

    @Test fun parsesAutopolisBacklogAndPaginationMetadata() {
        val task = JSONObject().put("id", 42).put("title", "Repair app").put("status", "queued")
        val response = JSONObject()
            .put("source_of_truth", "Autopolis")
            .put("tasks", JSONArray().put(task))
            .put("next_offset", 50)
        assertEquals(1, AutopolisMissionApiContract.tasksFromResponse(response).size)
        assertEquals(42, AutopolisMissionApiContract.tasksFromResponse(response).single().optInt("id"))
        assertEquals(50, AutopolisMissionApiContract.nextOffset(response))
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

    @Test fun absentNextOffsetMeansBacklogIsFullyLoaded() {
        assertEquals(null, AutopolisMissionApiContract.nextOffset(JSONObject()))
    }
}
