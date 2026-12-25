package com.hermes.assistant

import org.json.JSONObject

/**
 * O: NVIDIA GenAI image generation (research: IMAGE_GEN_RESEARCH.md).
 * Hosted route: POST https://ai.api.nvidia.com/v1/genai/<vendor>/<model>
 * with the same nvapi key the brain uses. The model id lives in the URL
 * path; FLUX response shape: {artifacts:[{base64, finishReason, seed}]}.
 * Pure builders/parsers only - HTTP and file IO live in MainActivity.
 */
internal object ImageGen {
    const val FAST_MODEL = "black-forest-labs/flux.1-schnell"
    const val QUALITY_MODEL = "black-forest-labs/flux.1-dev"
    private val allowedModels = setOf(FAST_MODEL, QUALITY_MODEL)

    fun endpoint(modelPath: String): String? =
        if (modelPath in allowedModels) "https://ai.api.nvidia.com/v1/genai/$modelPath" else null

    private fun esc(value: String): String {
        val sb = StringBuilder()
        for (c in value) {
            when (c) {
                '"' -> sb.append('\\').append('"')
                '\\' -> sb.append('\\').append('\\')
                '\n' -> sb.append('\\').append('n')
                '\r' -> sb.append('\\').append('r')
                '\t' -> sb.append('\\').append('t')
                else -> if (c < ' ') sb.append(String.format("\\u%04x", c.code)) else sb.append(c)
            }
        }
        return sb.toString()
    }

    fun requestBody(prompt: String, width: Int = 1024, height: Int = 1024, steps: Int = 4, seed: Long = 0): String {
        val w = width.coerceIn(512, 1024)
        val h = height.coerceIn(512, 1024)
        val s = steps.coerceIn(1, 4)
        val safePrompt = if (prompt.isBlank()) "a simple landscape" else prompt
        return "{\"prompt\":\"" + esc(safePrompt) + "\",\"width\":" + w +
            ",\"height\":" + h + ",\"steps\":" + s + ",\"cfg_scale\":0.0,\"seed\":" + seed + "}"
    }

    /** base64 of artifacts[0] when the shape matches; null otherwise. */
    fun parseBase64(jsonText: String): String? {
        val root = runCatching { JSONObject(jsonText) }.getOrNull() ?: return null
        val artifacts = root.optJSONArray("artifacts") ?: return null
        if (artifacts.length() == 0) return null
        return artifacts.getJSONObject(0).optString("base64").takeIf { it.length > 100 }
    }

    fun errorDetail(jsonText: String): String {
        val root = runCatching { JSONObject(jsonText) }.getOrNull() ?: return jsonText.take(160)
        return listOf("detail", "message", "error")
            .firstNotNullOfOrNull { key -> root.opt(key)?.toString()?.takeIf { it.isNotBlank() } }
            ?.take(200) ?: jsonText.take(160)
    }
}
