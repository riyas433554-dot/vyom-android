package com.hermes.assistant

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AgentPlannerTest {
    private val screen = AgentScreen("pkg:1", mapOf(1 to "Keep", 2 to "Remove", 3 to "Old"), 1)

    @Test fun onlyChangesForSameWindow() {
        val next = AgentScreen("pkg:1", mapOf(1 to "Keep", 3 to "New", 4 to "Add"), 1)
        val diff = ScreenReflector.diff(screen, next)
        assertFalse(diff.contains("Keep"))
        assertTrue(diff.contains("CHANGED [3] New"))
        assertTrue(diff.contains("ADDED [4] Add"))
        assertTrue(diff.contains("REMOVED [2]"))
        assertTrue(ScreenReflector.diff(screen, next.copy(window = "pkg:2")).contains("Keep"))
    }

    @Test fun identicalScreenBlocksBothActionAndCoordinatesAndDenialEndsTask() {
        val p = AgentPlanner("Open YouTube")
        p.observe(screen)
        assertTrue(p.begin(setOf("tap", "point:5:6")))
        val state = p.observe(screen)
        assertEquals(1, state.getJSONArray("failed_attempts").length())
        assertFalse(p.begin(setOf("tap")))
        assertFalse(p.begin(setOf("other", "point:5:6")))
        assertTrue(p.begin(setOf("scroll")))
        p.deny()
        assertFalse(p.begin(setOf("other tool")))
        assertFalse(p.canReplan())
    }

    @Test fun pruneMergesWithoutLeakingGeometry() {
        val tree = JSONArray("""[{"index":0},{"index":1,"parent":0,"clickable":true,"class":"android.widget.Button","bounds":{"left":100}},{"index":2,"parent":1,"text":"Pay"}]""")
        val current = AgentScreen.prune("pkg", tree)
        assertEquals(setOf(1), current.nodes.keys)
        assertTrue(current.nodes.getValue(1).contains("Pay"))
        assertFalse(current.nodes.toString().contains("bounds"))
    }

    @Test fun onlyVerifierMayProposeCompletion() {
        fun response(name: String, args: String): JSONObject {
            val function = JSONObject().put("name", name).put("arguments", args)
            val call = JSONObject().put("type", "function").put("function", function)
            val message = JSONObject().put("tool_calls", JSONArray().put(call))
            val choice = JSONObject().put("finish_reason", "tool_calls").put("message", message)
            return JSONObject().put("choices", JSONArray().put(choice))
        }
        assertTrue(runCatching { AgentDecider.parse(response("act", """{"action":"done"}""")) }.isFailure)
        assertEquals("verify_outcome", AgentDecider.parse(response("verify_outcome", "{}")).getString("action"))
        assertFalse(AgentPlanner("Search YouTube for news").verifyOutcome("other", emptyList(), listOf("Done")))
    }

    // X32: terminal ka lamba contentDescription planner tak poora jaye (pehle 120/160-char cap).
    @Test fun pruneKeepsLongTerminalDescription() {
        val longText = "line ".repeat(400).trim()
        val node = JSONObject().put("index", 0).put("package", "com.termux")
            .put("class", "com.termux.terminal.TerminalView").put("description", longText)
        val current = AgentScreen.prune("com.termux:1", JSONArray().put(node))
        assertTrue(current.nodes.values.any { it.length > 500 })
    }

    // X32: verify_outcome evidence accept + plain-text JSON action repair (Claude B1).
    @Test fun deciderAcceptsEvidencedVerifyAndRawJsonAction() {
        fun response(name: String, args: String): JSONObject {
            val function = JSONObject().put("name", name).put("arguments", args)
            val call = JSONObject().put("type", "function").put("function", function)
            val message = JSONObject().put("tool_calls", JSONArray().put(call))
            val choice = JSONObject().put("finish_reason", "tool_calls").put("message", message)
            return JSONObject().put("choices", JSONArray().put(choice))
        }
        val verified = AgentDecider.parse(response("verify_outcome", "{\"completion_evidence\":\"Liked\"}"))
        assertEquals("verify_outcome", verified.getString("action"))
        assertEquals("Liked", verified.getString("completion_evidence"))
        val rawChoice = JSONObject().put("finish_reason", "stop")
            .put("message", JSONObject().put("content", "Sure! {\"action\":\"wait\",\"wait_ms\":500}"))
        val raw = AgentDecider.parse(JSONObject().put("choices", JSONArray().put(rawChoice)))
        assertEquals("wait", raw.getString("action"))
    }
}
