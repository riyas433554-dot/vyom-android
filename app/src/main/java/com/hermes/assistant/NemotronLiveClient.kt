package com.hermes.assistant

import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

internal class NemotronLiveClient(private val apiKey: String, private val modelId: String) {
    private val executor = Executors.newSingleThreadExecutor()
    @Volatile private var connection: HttpURLConnection? = null
    @Volatile private var active = false

    fun stream(prompt: String, onDelta: (String) -> Unit, onSentence: (String) -> Unit, onComplete: (String) -> Unit, onError: (String) -> Unit) {
        cancel()
        active = true
        executor.execute {
            try {
                require(apiKey.isNotBlank()) { "Add NVIDIA API key in encrypted Profile voice settings to use LIVE lane." }
                require(modelId.isNotBlank()) { "LIVE model ID missing. Open Profile > Settings and tap LOAD MODELS to choose an available model." }
                val reply = try {
                    streamModel(prompt, modelId, onDelta, onSentence)
                } catch (error: ModelHttpException) {
                    val fallback = LiveModelPolicy.fallbackFor(error.statusCode, modelId) ?: throw error
                    streamModel(prompt, fallback, onDelta, onSentence)
                }
                if (active) onComplete(reply)
            } catch (e: Exception) {
                if (active) onError(e.message ?: "LIVE stream failed")
            } finally {
                connection?.disconnect()
                connection = null
                active = false
            }
        }
    }

    private fun streamModel(
        prompt: String,
        requestedModel: String,
        onDelta: (String) -> Unit,
        onSentence: (String) -> Unit
    ): String {
        val conn = (URL("https://integrate.api.nvidia.com/v1/chat/completions").openConnection() as HttpURLConnection).also {
            connection = it
            it.requestMethod = "POST"
            it.connectTimeout = 15000
            it.readTimeout = 90000
            it.doOutput = true
            it.setRequestProperty("Authorization", "Bearer $apiKey")
            it.setRequestProperty("Content-Type", "application/json")
            it.setRequestProperty("Accept", "text/event-stream")
        }
        try {
            val body = JSONObject()
                .put("model", requestedModel)
                .put("stream", true)
                .put("temperature", 0.6)
                .put("max_tokens", 2048)
                .put("messages", org.json.JSONArray()
                    .put(JSONObject().put("role", "system").put("content", VyomIdentityPolicy.systemInstruction(hinglish = prompt.contains("Reply in natural Hinglish using Latin script"), voiceMode = true)))
                    .put(JSONObject().put("role", "user").put("content", prompt)))
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code !in 200..299) {
                val detail = conn.errorStream?.bufferedReader()?.use { it.readText() }?.take(300).orEmpty()
                val message = if (code == 404 || code == 400) {
                    "Selected LIVE model '$requestedModel' is unavailable or not enabled for this NVIDIA API key (HTTP $code). Profile > Settings > LOAD MODELS, then choose an available model. $detail"
                } else {
                    "NVIDIA LIVE HTTP $code: $detail"
                }
                throw ModelHttpException(code, message)
            }

            val full = StringBuilder()
            var pendingSentence = StringBuilder()
            BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
                while (active) {
                    val line = reader.readLine() ?: break
                    if (!line.startsWith("data:")) continue
                    val data = line.removePrefix("data:").trim()
                    if (data == "[DONE]") break
                    val choices = JSONObject(data).optJSONArray("choices") ?: continue
                    val delta = choices.optJSONObject(0)?.optJSONObject("delta")?.optString("content").orEmpty()
                    if (delta.isNotEmpty()) {
                        full.append(delta)
                        pendingSentence.append(delta)
                        onDelta(delta)
                        while (true) {
                            val textNow = pendingSentence.toString()
                            val ready = Regex("(?<=[.!?。！？])\\s+").find(textNow) ?: break
                            val candidate = textNow.substring(0, ready.range.first).trim()
                            // X6 (Claude §5): chhote vakye jodo — "Haan." akela TTS chunk na bane (kam se kam 3 shabd)
                            if (candidate.split(Regex("\\s+")).filter { it.isNotBlank() }.size < 3) break
                            if (candidate.isNotBlank()) onSentence(candidate)
                            pendingSentence = StringBuilder(textNow.substring(ready.range.last + 1))
                        }
                        // X6: bina punctuation ke lamba text 30 shabdon par kaato (TTS chunk had)
                        val pendingWords = pendingSentence.toString().trim().split(Regex("\\s+")).filter { it.isNotBlank() }
                        if (pendingWords.size >= 30) {
                            onSentence(pendingWords.take(30).joinToString(" "))
                            pendingSentence = StringBuilder(pendingWords.drop(30).joinToString(" "))
                        }
                    }
                }
            }
            if (active) {
                val tail = pendingSentence.toString().trim()
                if (tail.isNotBlank()) onSentence(tail)
            }
            return full.toString()
        } finally {
            conn.disconnect()
            if (connection === conn) connection = null
        }
    }

    fun cancel() {
        active = false
        try { connection?.disconnect() } catch (_: Exception) {}
        connection = null
    }

    private class ModelHttpException(val statusCode: Int, message: String) : IllegalStateException(message)
}
