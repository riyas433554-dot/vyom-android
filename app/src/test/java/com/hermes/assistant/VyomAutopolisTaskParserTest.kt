package com.hermes.assistant

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class VyomAutopolisTaskParserTest {
    @Test fun parsesOpenTasksAndPreservesSourceIdentityAndAcceptanceContext() {
        val payload = JSONObject().put("tasks", JSONArray()
            .put(task(41, "Repair city dashboard", "Restore the city dashboard and add tests.", "queued", "high", "website"))
            .put(task(42, "Completed item", "Already complete.", "completed", "low", "code"))
            .put(task(43, "Cancelled item", "No longer needed.", "cancelled", "low", "code")))

        val tasks = VyomAutopolisTaskParser.parse(payload)

        assertEquals(1, tasks.size)
        assertEquals("41", tasks.single().id)
        assertEquals("Repair city dashboard", tasks.single().title)
        assertEquals("Restore the city dashboard and add tests.", tasks.single().description)
        assertEquals("high", tasks.single().priority)
        assertEquals("website", tasks.single().deliverableType)
        assertEquals("company-7", tasks.single().companyId)
        assertEquals("team-4", tasks.single().teamId)
        assertEquals("Vyom", tasks.single().companyName)
        assertEquals("Web team", tasks.single().teamName)
        assertEquals("2026-12-08T09:00:00Z", tasks.single().createdAt)
    }

    @Test fun parsesPersistedVyomProgressAndAttemptCounter() {
        val row = task(44, "Resume failed task", "Recover the last verified progress.", "queued", "high", "code")
            .put("progress", 20)
            .put("vyom_last_progress", 80)
            .put("vyom_attempts", 2)

        val parsed = VyomAutopolisTaskParser.parse(JSONObject().put("tasks", JSONArray().put(row))).single()

        assertEquals(20, parsed.progress)
        assertEquals(80, parsed.lastProgress)
        assertEquals(2, parsed.vyomAttempts)
    }

    @Test fun missingTasksArrayFailsClosed() {
        assertThrows(IllegalStateException::class.java) {
            VyomAutopolisTaskParser.parse(JSONObject())
        }
    }

    @Test fun malformedTaskIdentityOrTitleFailsClosed() {
        val invalidId = task("not-an-id", "Valid title", "Description", "queued", "medium", "code")
        assertThrows(IllegalArgumentException::class.java) {
            VyomAutopolisTaskParser.parse(JSONObject().put("tasks", JSONArray().put(invalidId)))
        }

        val invalidTitle = task(7, " ", "Description", "queued", "medium", "code")
        assertThrows(IllegalArgumentException::class.java) {
            VyomAutopolisTaskParser.parse(JSONObject().put("tasks", JSONArray().put(invalidTitle)))
        }
    }

    @Test fun backlogResponseCannotExceedBridgeLimit() {
        val tasks = JSONArray()
        for (id in 1..51) tasks.put(task(id, "Task $id", "Description", "queued", "medium", "code"))

        assertThrows(IllegalArgumentException::class.java) {
            VyomAutopolisTaskParser.parse(JSONObject().put("tasks", tasks))
        }
    }

    private fun task(
        id: Any,
        title: String,
        description: String,
        status: String,
        priority: String,
        deliverableType: String
    ) = JSONObject()
        .put("id", id)
        .put("title", title)
        .put("description", description)
        .put("status", status)
        .put("priority", priority)
        .put("deliverable_type", deliverableType)
        .put("company_id", "company-7")
        .put("team_id", "team-4")
        .put("company_name", "Vyom")
        .put("team_name", "Web team")
        .put("created_at", "2026-12-08T09:00:00Z")
        .put("updated_at", "2026-12-09T09:00:00Z")
}
