package com.hermes.assistant

import android.content.Context
import org.json.JSONObject
import java.io.IOException

/** Gateway hints are optional, never authority. Empty effort fields disable the corresponding hint. */
internal class NvidiaConfig(private val data: JSONObject) {
    val calls = data.getInt("callsPerTask").coerceIn(1, 40)
    val rpm = data.getInt("requestsPerMinute").coerceIn(1, 120)
    val backoff = data.getLong("backoffMs").coerceIn(250L, 10000L)
    val retries = data.getInt("max429Retries").coerceIn(0, 2)
    val context = data.getInt("contextTokens").coerceIn(8192, 1048576)
    val output = data.getInt("outputTokens").coerceIn(256, context / 2)
    val step = data.getInt("stepTokens").coerceIn(2500, minOf(4000, context - output))
    /** Opt-in SSE streaming for chat answers; false keeps the exact non-stream path. */
    val streamEnabled = data.optBoolean("stream_enabled", false)

    fun configure(body: JSONObject, vision: Boolean, deep: Boolean): JSONObject {
        val ultra = body.getString("model") == BrainPolicy.ULTRA
        val name = data.optString(if (ultra) "ultraEffortField" else "superEffortField")
        val value = data.optString(when {
            ultra -> "ultraEffort"
            deep -> "deepEffort"
            vision -> "visionEffort"
            else -> "fastEffort"
        })
        if (name.isNotBlank() && value.isNotBlank()) {
            require(name.matches(Regex("[a-zA-Z_][a-zA-Z0-9_]{0,63}")) && !body.has(name) &&
                name !in setOf("response_format", "parallel_tool_calls", "tool_choice", "tools", "messages"))
            body.put(name, value)
        }
        return body
    }

    // Character proxy, not a vendor tokenizer. Preserve pinned state before allocating delta space.
    fun fit(state: JSONObject): JSONObject {
        val delta = state.optString("screen_delta")
        state.remove("screen_delta")
        val budget = (step - 650) * 3
        while (state.toString().length > budget - 900) {
            val apps = state.optJSONArray("allowed_apps")
            val past = state.optJSONArray("completed_steps")
            val ocr = state.optJSONArray("ocr_targets")
            val memory = state.optString("memory_untrusted_data")
            when {
                apps != null && apps.length() > 1 -> apps.remove(apps.length() - 1)
                ocr != null && ocr.length() > 1 -> ocr.remove(ocr.length() - 1)
                memory.length > 250 -> state.put("memory_untrusted_data", memory.take(250))
                past != null && past.length() > 1 -> past.remove(0)
                else -> break
            }
        }
        state.put("screen_delta", "")
        var size = minOf(delta.length, (budget - state.toString().length).coerceAtLeast(0))
        while (size > 0) {
            state.put("screen_delta", delta.take(size))
            val excess = state.toString().length - budget
            if (excess <= 0) return state
            size -= excess
        }
        return state.put("screen_delta", "")
    }

    companion object {
        /**
         * Char-proxy weight for the context-budget guard. ASCII runs ~3 chars/token, but many
         * scripts (Bengali, Devanagari) run near 1 token/char and an emoji costs several tokens
         * from one code point — undercounting those let oversized prompts reach NVIDIA as HTTP 400.
         */
        fun weightedChars(text: String): Int {
            var weight = 0
            var i = 0
            while (i < text.length) {
                val c = text[i]
                if (c.code < 128) {
                    weight += 1
                    i += 1
                } else if (Character.isHighSurrogate(c) && i + 1 < text.length && Character.isLowSurrogate(text[i + 1])) {
                    weight += 4
                    i += 2
                } else {
                    weight += 3
                    i += 1
                }
            }
            return weight
        }

        fun load(context: Context) = NvidiaConfig(JSONObject(context.assets.open("nvidia_brain.json").bufferedReader().use { it.readText() }))
        fun validate(body: JSONObject) {
            val messages = body.getJSONArray("messages")
            var images = 0
            for (i in 0 until messages.length()) {
                val parts = messages.getJSONObject(i).optJSONArray("content") ?: continue
                for (j in 0 until parts.length()) if (parts.getJSONObject(j).optString("type") == "image_url") images++
            }
            require(images <= 1 && (images == 0 || body.getString("model") == BrainPolicy.SUPER))
            if (body.getString("model") == BrainPolicy.ULTRA) require(!body.has("response_format") && body.has("tools"))
        }
    }
}

internal class NvidiaLimit : IOException("NVIDIA limit reached. Paused without repeating any device action.")
internal class TooManyRequests(val retryMs: Long) : IOException()

/** One budget per request including discovery, UI steps, retries and result interpretation. */
internal class CallBudget(private val config: NvidiaConfig, private val sleep: (Long) -> Unit = { Thread.sleep(it) }) {
    private var remaining = config.calls
    fun <T> run(active: () -> Boolean, onLimit: () -> Unit, attempt: () -> T): T {
        for (retry in 0..config.retries) {
            check(active()) { "Task cancelled" }
            if (remaining <= 0) throw NvidiaLimit()
            remaining--
            try { return attempt() } catch (limit: TooManyRequests) {
                onLimit()
                if (retry == config.retries || remaining <= 0 || limit.retryMs > 15000) {
                    remaining = 0
                    throw NvidiaLimit()
                }
                sleep(maxOf(limit.retryMs, config.backoff * (1L shl retry)))
            }
        }
        throw NvidiaLimit()
    }
}

internal object NvidiaPacing {
    private var nextMs = 0L
    @Synchronized fun await(rpm: Int) {
        val wait = nextMs - android.os.SystemClock.elapsedRealtime()
        if (wait > 0) Thread.sleep(wait)
        nextMs = android.os.SystemClock.elapsedRealtime() + (60000L + rpm - 1) / rpm
    }
}
