package com.hermes.assistant

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class NvidiaConfigTest {
    private fun config(calls: Int = 6) = NvidiaConfig(JSONObject().put("callsPerTask", calls).put("requestsPerMinute", 40)
        .put("contextTokens", 262144).put("stepTokens", 3500).put("outputTokens", 4096)
        .put("backoffMs", 500).put("max429Retries", 2).put("superEffortField", "effort_hint").put("fastEffort", "quick"))

    @Test fun boundedBackoffAndPermanentLimitForTask() {
        val delays = mutableListOf<Long>()
        val budget = CallBudget(config()) { delays.add(it) }
        var attempts = 0
        repeat(2) {
            val error = runCatching { budget.run<Unit>({ true }, {}) { attempts++; throw TooManyRequests(0) } }.exceptionOrNull()
            assertTrue(error is NvidiaLimit)
        }
        assertEquals(3, attempts)
        assertEquals(listOf(500L, 1000L), delays)
    }

    @Test fun budgetIncludesRetriesAndContinuation() {
        val budget = CallBudget(config(2)) { }
        var attempts = 0
        val value = budget.run({ true }, {}) { if (++attempts == 1) throw TooManyRequests(0); "ok" }
        assertEquals("ok", value)
        assertTrue(runCatching { budget.run({ true }, {}) { "extra" } }.exceptionOrNull() is NvidiaLimit)
    }

    @Test fun ultraNeverAcceptsImagesOrStructuredOutput() {
        val parts = JSONArray()
        val body = JSONObject().put("model", BrainPolicy.ULTRA).put("tools", AgentDecider.tools())
            .put("messages", JSONArray().put(JSONObject().put("content", parts)))
        NvidiaConfig.validate(body)
        body.put("response_format", "json")
        assertTrue(runCatching { NvidiaConfig.validate(body) }.isFailure)
        body.remove("response_format")
        parts.put(JSONObject().put("type", "image_url"))
        assertTrue(runCatching { NvidiaConfig.validate(body) }.isFailure)
        body.put("model", BrainPolicy.SUPER)
        NvidiaConfig.validate(body)
        parts.put(JSONObject().put("type", "image_url"))
        assertTrue(runCatching { NvidiaConfig.validate(body) }.isFailure)
    }

    @Test fun configurableEffortAndContext() {
        val body = config().configure(JSONObject().put("model", BrainPolicy.SUPER), false, false)
        assertEquals("quick", body.getString("effort_hint"))
        val state = config().fit(JSONObject().put("goal", "Open Maps").put("screen_delta", "x".repeat(30000)))
        assertEquals("Open Maps", state.getString("goal"))
        assertTrue(state.toString().length < 11000)
    }

    @Test fun modalAndVisionExceptions() {
        assertTrue(Perception.modal("com.android.permissioncontroller", JSONArray()))
        assertTrue(Perception.modal("app", JSONArray().put(JSONObject().put("class", "android.app.AlertDialog"))))
        assertFalse(Perception.modal("app", JSONArray()))
        val screen = AgentScreen("app", mapOf(1 to "Button *\"Next\""), 3)
        assertFalse(Perception.needsVision(screen, 0))
        assertTrue(Perception.needsVision(screen, 2))
        assertTrue(Perception.needsVision(screen.copy(interactive = 2), 0))
    }

    @Test fun l2AsksForIrreversibleNotNavigation() {
        fun decide(label: String) = UiAgentPolicy.forOwner(UiAgentPolicy.Verdict.CONFIRM,
            UiAgentPolicy.Action(UiAgentPolicy.Kind.TAP_OCR, label), Autonomy.L2, emptyList(), "edit photo")
        assertEquals(UiAgentPolicy.Verdict.CONFIRM, decide("Delete"))
        assertEquals(UiAgentPolicy.Verdict.ALLOW, decide("Next"))
    }
}
