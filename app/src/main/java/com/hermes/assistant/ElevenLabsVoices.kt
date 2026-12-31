package com.hermes.assistant

import android.content.Context
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * X11: ElevenLabs voice IDs andaz se NAHI — user ke apne account ki /v1/voices
 * list se naam-match karke cache. Galat ID = HTTP 404 = chupchaap Android
 * robotic fallback (owner: "same robotic voice, bas pitch badli") — yahi
 * asal bimari thi. Resolve hone par id prefs me save, agle speak se asal awaz.
 */
internal object ElevenLabsVoices {
    private const val PREFS = "vyom_el_voices"

    private val MATCH = mapOf(
        "el_rachel" to "rachel",
        "el_adam" to "adam",
        "el_josh" to "josh",
        "el_elli" to "elli",
        "el_antoni" to "antoni",
        "el_ultron" to "ultron",
        "el_madara" to "madara"
    )

    // Sirf fallback guesses — asal ID upar wale resolve se ayega.
    private val GUESSES = mapOf(
        "el_rachel" to "21m00Tcm4TlvDq8ikWAM",
        "el_adam" to "pNInz6obpgDQGcFmaJgB",
        "el_josh" to "TxGEqn83IcHtq56uJMVL",
        "el_elli" to "MF3mGyEYCl7XYWbV9V6O",
        "el_antoni" to "ErXwobaYiN019PkySvjV"
    )

    fun cached(context: Context, preset: String): String =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(preset, null)
            ?: GUESSES[preset].orEmpty()

    fun resolveAsync(context: Context, apiKey: String, preset: String) {
        if (apiKey.isBlank() || preset !in MATCH) return
        val appCtx = context.applicationContext
        val prefs = appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // X14: cache 24h fresh — purani ID par atke mat raho (Claude cloud hardening)
        val cachedId = prefs.getString(preset, null)
        val cachedAt = prefs.getLong(preset + "_ts", 0L)
        if (cachedId != null && System.currentTimeMillis() - cachedAt < 24L * 60 * 60 * 1000) return
        thread(name = "vyom-el-voices") {
            runCatching {
                val conn = (URL("https://api.elevenlabs.io/v1/voices").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 10000
                    readTimeout = 20000
                    setRequestProperty("xi-api-key", apiKey)
                    setRequestProperty("Accept", "application/json")
                }
                try {
                    if (conn.responseCode !in 200..299) return@runCatching
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    val voices = org.json.JSONObject(body).optJSONArray("voices") ?: JSONArray()
                    val wanted = MATCH.getValue(preset)
                    for (i in 0 until voices.length()) {
                        val v = voices.optJSONObject(i) ?: continue
                        val name = v.optString("name").lowercase()
                        val id = v.optString("voice_id")
                        if (id.isNotBlank() && name.contains(wanted)) {
                            appCtx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                                .edit().putString(preset, id).putLong(preset + "_ts", System.currentTimeMillis()).apply()
                            return@runCatching
                        }
                    }
                } finally {
                    conn.disconnect()
                }
            }
        }
    }
}
