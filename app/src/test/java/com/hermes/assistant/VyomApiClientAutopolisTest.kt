package com.hermes.assistant

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class VyomApiClientAutopolisTest {
    private class MemorySessionStore : VyomSessionStore {
        private val values = mutableMapOf("access_token" to "session-token")
        override fun get(name: String): String? = values[name]
        override fun put(name: String, value: String) { values[name] = value }
        override fun clear(name: String) { values.remove(name) }
    }

    private fun sourceTask() = JSONObject()
        .put("id", "6b4a1a80-8b4a-4b75-8c44-1a2b3c4d5e6f")
        .put("title", "Fix Autopolis task runner")
        .put("description", "Inspect failing worker and add regression tests.")
        .put("status", "queued")
        .put("progress", 25)
        .put("priority", "high")
        .put("deliverable_type", "code")
        .put("company_name", "Autopolis Engineering")
        .put("team_name", "Platform")

    @Test fun backlogUsesSavedHermesBearerAndExistingAutopolisRoute() {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"tasks":[{"id":"task-1","status":"queued"}]}"""))
        server.start()
        try {
            val client = VyomApiClient(MemorySessionStore(), server.url("/").toString().trimEnd('/'))
            val tasks = client.listAutopolisTasks()
            val request = server.takeRequest()

            assertEquals("/api/v1/autopolis/tasks", request.path)
            assertEquals("GET", request.method)
            assertEquals("Bearer session-token", request.getHeader("Authorization"))
            assertEquals(1, tasks.size)
        } finally {
            server.shutdown()
        }
    }

    @Test fun malformedBacklogPayloadIsNotReportedAsAnEmptyQueue() {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"unexpected":[]}"""))
        server.start()
        try {
            val client = VyomApiClient(MemorySessionStore(), server.url("/").toString().trimEnd('/'))
            assertThrows(IllegalStateException::class.java) { client.listAutopolisTasks() }
        } finally {
            server.shutdown()
        }
    }

    @Test fun delegationCreatesOneVyomConstructionTaskAndPersistsSourceMapping() {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(201).setBody(
            """{"task":{"id":"vyom-task-42","status":"queued"}}"""
        ))
        server.start()
        try {
            val client = VyomApiClient(MemorySessionStore(), server.url("/").toString().trimEnd('/'))
            val created = client.delegateAutopolisTask(sourceTask())
            val request = server.takeRequest()
            val body = JSONObject(request.body.readUtf8())

            assertEquals("/api/v1/autopolis/tasks", request.path)
            assertEquals("POST", request.method)
            assertEquals("Bearer session-token", request.getHeader("Authorization"))
            assertEquals("[Autopolis] Fix Autopolis task runner", body.getString("title"))
            assertEquals("high", body.getString("priority"))
            assertEquals("code", body.getString("deliverable_type"))
            assertTrue(body.getString("description").contains("6b4a1a80-8b4a-4b75-8c44-1a2b3c4d5e6f"))
            assertEquals("vyom-task-42", created.optString("id"))
            assertEquals("vyom-task-42", client.delegatedAutopolisTaskId("6b4a1a80-8b4a-4b75-8c44-1a2b3c4d5e6f"))
        } finally {
            server.shutdown()
        }
    }

    @Test fun duplicateDelegationIsBlockedBeforeAnotherNetworkRequest() {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(201).setBody("""{"task":{"id":"vyom-task-42"}}"""))
        server.start()
        try {
            val client = VyomApiClient(MemorySessionStore(), server.url("/").toString().trimEnd('/'))
            client.delegateAutopolisTask(sourceTask())
            assertThrows(AutopolisTaskAlreadyDelegatedException::class.java) {
                client.delegateAutopolisTask(sourceTask())
            }
            assertEquals(1, server.requestCount)
        } finally {
            server.shutdown()
        }
    }

    @Test fun bridgeUnavailableIsReportedAsTaskApiError() {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(503).setBody("""{"error":"autopolis_bridge_unavailable"}"""))
        server.start()
        try {
            val client = VyomApiClient(MemorySessionStore(), server.url("/").toString().trimEnd('/'))
            val error = assertThrows(VyomApiClient.TaskApiException::class.java) {
                client.listAutopolisTasks()
            }
            assertEquals(503, error.statusCode)
        } finally {
            server.shutdown()
        }
    }

    @Test fun bridgeUnauthorizedResponseUsesTaskApiError() {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":"unauthorized"}"""))
        server.start()
        try {
            val client = VyomApiClient(MemorySessionStore(), server.url("/").toString().trimEnd('/'))
            val error = assertThrows(VyomApiClient.TaskApiException::class.java) {
                client.listAutopolisTasks()
            }
            assertEquals(401, error.statusCode)
        } finally {
            server.shutdown()
        }
    }
}
