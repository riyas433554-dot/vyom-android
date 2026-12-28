package com.hermes.assistant

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** X3: owner-supplied vision API keys (Settings me daale jaate hain, device par encrypted prefs me). */
internal object VisionKeys {
    @Volatile var groq: String = ""
    @Volatile var openrouter: String = ""
}

/**
 * X3: screenshot vision — NVIDIA Super VL har screenshot ko upstream
 * "content safety screening" bolkar reject karta tha (documented bug),
 * isliye vision ab Qwen3.8-27B par hai: Groq primary, OpenRouter fallback.
 * Text brain NVIDIA hi rehta hai. Keys na hon ya dono fail hon to caller
 * purane NVIDIA vision path par girta hai (galati surface hoti hai).
 */
internal object VisionBrain {
    private const val MODEL = "qwen/qwen3.8-27b"

    fun hasKeys(): Boolean =
        VisionKeys.groq.isNotBlank() || VisionKeys.openrouter.isNotBlank()

    /** Full chat-completions envelope deta hai (NvidiaBrain.post() jaisa shape). */
    fun complete(messages: JSONArray, tools: JSONArray, required: Boolean): JSONObject {
        var lastError: Exception? = null
        if (VisionKeys.groq.isNotBlank()) {
            try {
                return post("https://api.groq.com/openai/v1/chat/completions", VisionKeys.groq, messages, tools, required, true)
            } catch (e: Exception) {
                lastError = e
            }
        }
        if (VisionKeys.openrouter.isNotBlank()) {
            try {
                return post("https://openrouter.ai/api/v1/chat/completions", VisionKeys.openrouter, messages, tools, required, false)
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw lastError ?: IllegalStateException("Vision keys missing")
    }

    private fun post(
        url: String, key: String, messages: JSONArray, tools: JSONArray,
        required: Boolean, groqStyle: Boolean
    ): JSONObject {
        val body = JSONObject()
            .put("model", MODEL)
            .put("stream", false)
            .put("max_tokens", 2048)
            .put("messages", messages)
        if (groqStyle) {
            body.put("reasoning_effort", "none") // X3: thinking off — tez step, saaf JSON action
        } else {
            body.put("reasoning", JSONObject().put("effort", "none"))
        }
        if (tools.length() > 0) {
            body.put("tools", tools)
            body.put("tool_choice", if (required) "required" else "auto")
        }
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 12000
            connection.readTimeout = 90000
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setRequestProperty("Authorization", "Bearer " + key)
            connection.setRequestProperty("Content-Type", "application/json")
            connection.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = connection.responseCode
            if (code !in 200..299) {
                val raw = runCatching {
                    connection.errorStream?.bufferedReader()?.use { r -> r.readText() }
                }.getOrNull().orEmpty()
                throw IllegalStateException(
                    "Vision HTTP " + code + ": " + raw.replace(Regex("\\s+"), " ").trim().take(200)
                )
            }
            return JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        } finally {
            connection.disconnect()
        }
    }
}
