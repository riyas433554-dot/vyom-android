package com.hermes.assistant

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/** Coordinates, fingerprints and accessibility objects stay on the handset. */
internal data class AgentScreen(val window: String, val nodes: Map<Int, String>, val interactive: Int) {
    val hash = MessageDigest.getInstance("SHA-256").digest(
        (window + nodes.entries.joinToString { "${it.key}:${it.value.length}:${it.value}" }).toByteArray()
    ).joinToString("") { "%02x".format(it) }

    companion object {
        fun prune(window: String, tree: JSONArray): AgentScreen {
            val rows = (0 until tree.length()).map { tree.getJSONObject(it) }.associateBy { it.optInt("index", -1) }
            val active = rows.filterValues { row ->
                listOf("clickable", "scrollable", "longClickable", "editable").any { row.optBoolean(it) }
            }
            val labels = mutableMapOf<Int, MutableSet<String>>()
            for ((index, row) in rows) {
                if (row.optBoolean("password")) continue
                var owner = index
                if (index !in active) {
                    var parent = row.optInt("parent", -1)
                    while (parent in 0 until index && parent in rows) {
                        val ancestor = rows.getValue(parent)
                        if (ancestor.optBoolean("clickable")) { owner = parent; break }
                        val next = ancestor.optInt("parent", -1)
                        if (next >= parent) break
                        parent = next
                    }
                }
                for (field in listOf("text", "description", "hint")) {
                    val label = row.optString(field).trim().replace('\n', ' ').take(if (field == "hint") 120 else 1000) // X32: terminal text bhi planner tak (pehle 120 par kat jata tha)
                    if (label.isNotBlank() && !label.startsWith("[REDACTED")) labels.getOrPut(owner) { linkedSetOf() }.add(label)
                }
            }
            val nodes = linkedMapOf<Int, String>()
            for ((id, row) in rows) {
                if (id < 0 || (id !in active && id !in labels)) continue
                val role = row.optString("class").substringAfterLast('.').take(32)
                val label = labels[id].orEmpty().joinToString(" ").take(1500) // X32: pehle 160 — terminal-ek-line screen gayab
                nodes[id] = "$role ${if (id in active) "*" else ""}\"$label\""
            }
            return AgentScreen(window, nodes, active.size)
        }
    }
}

internal object ScreenReflector {
    fun diff(before: AgentScreen?, after: AgentScreen): String = buildString {
        if (before == null || before.window != after.window) {
            after.nodes.forEach { (id, value) -> appendLine("[$id] $value") }
        } else {
            after.nodes.forEach { (id, value) ->
                if (id !in before.nodes) appendLine("ADDED [$id] $value")
                else if (before.nodes[id] != value) appendLine("CHANGED [$id] $value")
            }
            for (id in before.nodes.keys - after.nodes.keys) appendLine("REMOVED [$id]")
        }
    }
}

/** Task scoped: never reconstructed from model output, stored in chat, or reused for a new request. */
internal class AgentPlanner(val goal: String) {
    private val completed = mutableListOf<String>()
    private val failures = mutableListOf<String>()
    private val blocked = mutableSetOf<Pair<String, String>>()
    private var pending: Set<String> = emptySet()
    private var current: AgentScreen? = null
    private var replans = 0
    var unchanged = 0
        private set
    var denied = false
        private set
    val verifier = GoalVerifier()
    fun deny() { denied = true; pending = emptySet() }
    fun canReplan() = !denied && ++replans <= 3
    fun begin(keys: Set<String>): Boolean {
        val hash = current?.hash ?: return false
        if (denied || keys.isEmpty() || keys.any { (hash to it) in blocked }) return false
        pending = keys
        return true
    }

    fun observe(screen: AgentScreen): JSONObject {
        val before = current
        val diff = ScreenReflector.diff(before, screen)
        if (pending.isNotEmpty()) {
            if (before?.hash == screen.hash) {
                unchanged++
                pending.forEach { blocked.add(screen.hash to it) }
                failures.add("${pending.first()}: unchanged; use another route")
            } else {
                unchanged = 0
                completed.add("${pending.first()}: transition observed, outcome unverified")
            }
            pending = emptySet()
        }
        current = screen
        return JSONObject().put("goal", goal).put("completed_steps", JSONArray(completed.takeLast(8)))
            .put("failed_attempts", JSONArray(failures.takeLast(6)))
            .put("verification_criteria", "verify_outcome: fresh evidence must establish the original goal: $goal")
            .put("blocked", JSONArray(blocked.filter { it.first == screen.hash }.map { it.second }.filterNot { it.startsWith("point:") || it.startsWith("local:") }))
            .put("before_hash", before?.hash.orEmpty()).put("after_hash", screen.hash)
            .put("window", screen.window).put("screen_delta", diff.take(7500))
    }

    fun verifyOutcome(foreground: String, apps: List<Pair<String,String>>, labels: List<String>): Boolean =
        !denied && (verifier.matches(goal, foreground, apps, labels) ||
            (foreground == AppAccessPolicy.SYSTEM_UI_PACKAGE && UiAgentPolicy.isSystemUiGoalVerified(labels, goal)))

    /** X32: planner ka completion_evidence asal visible label me dikhe tabhi DONE maano (code verifier decisive). */
    fun verifyOutcomeEvidenced(foreground: String, apps: List<Pair<String,String>>, labels: List<String>, evidence: String, completedSteps: Int): Boolean =
        !denied && (verifier.matchesWithEvidence(goal, foreground, apps, labels, evidence, completedSteps) ||
            (foreground == AppAccessPolicy.SYSTEM_UI_PACKAGE && UiAgentPolicy.isSystemUiGoalVerified(labels, goal)))
}
