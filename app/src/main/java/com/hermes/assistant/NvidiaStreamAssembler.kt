package com.hermes.assistant

import org.json.JSONArray
import org.json.JSONObject

/**
 * Assembles NVIDIA streaming chat-completion deltas into the same response
 * shape the non-stream endpoint returns, so downstream parsing is unchanged.
 *
 * Content fragments append in order; tool_call fragments are merged per index
 * (id and function name arrive once, `function.arguments` arrives in pieces
 * and must be concatenated before JSON parsing). Usage-only or role-only
 * chunks without `choices` are ignored.
 */
internal class NvidiaStreamAssembler {
    private val content = StringBuilder()
    private val ids = sortedMapOf<Int, String>()
    private val names = sortedMapOf<Int, String>()
    private val args = sortedMapOf<Int, StringBuilder>()
    private var finishReason: String? = null

    /** Accumulated content so far — emitted to onDelta after each content fragment. */
    val partialContent: String get() = content.toString()

    /** Ingest one SSE `data:` payload (a JSON chat-completion chunk). */
    fun feed(payload: String) {
        val event = JSONObject(payload)
        val choice = event.optJSONArray("choices")?.optJSONObject(0) ?: return
        val delta = choice.optJSONObject("delta") ?: return
        val fragment = delta.optString("content")
        if (fragment.isNotEmpty()) content.append(fragment)
        val calls = delta.optJSONArray("tool_calls")
        if (calls != null) {
            for (i in 0 until calls.length()) {
                val call = calls.getJSONObject(i)
                val index = call.optInt("index", i)
                call.optString("id").takeIf { it.isNotEmpty() }?.let { ids[index] = it }
                val fn = call.optJSONObject("function")
                if (fn != null) {
                    fn.optString("name").takeIf { it.isNotEmpty() }?.let { names[index] = it }
                    fn.optString("arguments").takeIf { it.isNotEmpty() }?.let { fragment2 ->
                        args.getOrPut(index) { StringBuilder() }.append(fragment2)
                    }
                }
            }
        }
        choice.optString("finish_reason").takeIf { it.isNotEmpty() }?.let { finishReason = it }
    }

    /** Build the non-stream response envelope the existing brain code parses. */
    fun toResponse(): JSONObject {
        var text = content.toString()
        // A1: NVIDIA streaming occasionally double-delivers the same completion
        // (content == x + x exactly). Collapse one verified duplication only —
        // never touch text that is not an exact half-repeat.
        if (text.length >= 40 && text.length % 2 == 0) {
            val half = text.length / 2
            if (text.substring(0, half) == text.substring(half)) text = text.substring(0, half)
        }
        val message = JSONObject().put("content", text)
        if (ids.isNotEmpty() || names.isNotEmpty()) {
            val calls = JSONArray()
            val indices = (ids.keys + names.keys + args.keys).toSortedSet()
            for (index in indices) {
                calls.put(JSONObject()
                    .put("type", "function")
                    .put("id", ids[index] ?: "")
                    .put("function", JSONObject()
                        .put("name", names[index] ?: "")
                        .put("arguments", args[index]?.toString() ?: "{}")))
            }
            message.put("tool_calls", calls)
        }
        val choice = JSONObject().put("message", message)
        finishReason?.let { choice.put("finish_reason", it) }
        return JSONObject().put("choices", JSONArray().put(choice))
    }
}
