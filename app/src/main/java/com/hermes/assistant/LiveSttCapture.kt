package com.hermes.assistant

import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AutomaticGainControl
import android.media.audiofx.NoiseSuppressor
import android.util.Base64
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.math.sqrt

/**
 * First-proof capture path: Android AudioRecord -> local RMS VAD -> ElevenLabs realtime STT.
 * API key is supplied by the caller from encrypted device preferences; never persisted here.
 */
internal class LiveSttCapture(
    private val context: Context,
    private val apiKey: String,
    private val languageCode: String = "",
    private val onPartial: (String) -> Unit,
    private val onCommitted: (String) -> Unit,
    private val onStatus: (String) -> Unit
) {
    private val sampleRate = 16_000
    private val silenceMs = 1300L // V: longer endpoint so Hindi phrases are not cut mid-sentence
    private var noiseFloorRms = 140.0
    private val preRollFrames = java.util.ArrayDeque<ByteArray>()
    private var calibrationUntilMs = 0L
    private var calibratedAnnounced = false
    private var lastMeterUpdateMs = 0L
    @Volatile private var running = false
    @Volatile private var socketReady = false
    @Volatile private var offlineReady = false
    @Volatile private var offlineStt: VoskOfflineStt? = null
    @Volatile private var socket: WebSocket? = null
    @Volatile private var recorder: AudioRecord? = null
    private val client = OkHttpClient.Builder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(15, TimeUnit.SECONDS)
        .build()
    private var lastSpeechAt = 0L
    private var segmentActive = false
    private var segmentStartedAt = 0L
    private var segmentPeakRms = 0.0
    private var echoCanceler: AcousticEchoCanceler? = null
    private var noiseSuppressor: NoiseSuppressor? = null
    private var automaticGainControl: AutomaticGainControl? = null

    /** Offline fallback language: Hindi-first for the owner (blank = Auto still means hi offline). */
    private fun offlineLang(): String {
        val l = languageCode.lowercase()
        return when {
            l.startsWith("bn") -> "bn"
            l.startsWith("en") -> "en"
            else -> "hi"
        }
    }

    private fun offlineName(): String = when (offlineLang()) {
        "hi" -> "HINDI"; "bn" -> "BENGALI"; else -> "ENGLISH"
    }

    fun start() {
        if (running) return
        running = true
        if (apiKey.isBlank()) {
            onStatus("NO LIVE STT KEY — PREPARING OFFLINE " + offlineName() + " STT")
            thread(name = "vyom-vosk-prepare") {
                val fallback = VoskOfflineStt(context, offlineLang())
                if (fallback.prepare(onStatus)) {
                    offlineStt?.close()
                    offlineStt = fallback
                    offlineReady = true
                    onStatus("OFFLINE " + offlineName() + " STT READY — AUDIO STAYS ON DEVICE")
                } else {
                    fallback.close()
                    onStatus("OFFLINE STT UNAVAILABLE")
                }
            }
            thread(name = "vyom-audio-vad") { captureLoop() }
            return
        }
        val request = Request.Builder()
            .url("wss://api.elevenlabs.io/v1/speech-to-text/realtime?model_id=scribe_v2_realtime&audio_format=pcm_16000&commit_strategy=manual&keepalive_interval_ms=1000" +
                if (languageCode.isBlank()) "" else "&language_code=" + java.net.URLEncoder.encode(languageCode, "UTF-8"))
            .header("xi-api-key", apiKey)
            .build()
        socket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                socketReady = true
                onStatus(if (languageCode.isBlank()) "LIVE STT CONNECTED — AUTO LANGUAGE" else "LIVE STT CONNECTED — LANGUAGE: $languageCode")
            }
            override fun onMessage(webSocket: WebSocket, text: String) {
                try {
                    val event = JSONObject(text)
                    when (event.optString("message_type")) {
                        "session_started" -> onStatus("LIVE STT READY — SPEAK NOW")
                        "partial_transcript" -> onPartial(cleanTranscript(event.optString("text")))
                        "audio_event" -> onStatus("STT AUDIO EVENT IGNORED")
                        "committed_transcript" -> {
                            val finalText = cleanTranscript(event.optString("text"))
                            // E5: ignore noise fragments — commits need at least two letters.
                            if (finalText.isNotBlank() && finalText.count { it.isLetter() } >= 2) onCommitted(finalText)
                        }
                        "error", "rate_limited" -> onStatus("LIVE STT ERROR: " + (event.optString("error").ifBlank { event.optString("message_type") }))
                    }
                } catch (_: Exception) { onStatus("LIVE STT RESPONSE ERROR") }
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                socketReady = false
                onStatus("LIVE STT FAILED — PREPARING OFFLINE " + offlineName() + " STT")
                thread(name = "vyom-vosk-prepare") {
                    val fallback = VoskOfflineStt(context, offlineLang())
                    if (fallback.prepare(onStatus)) {
                        offlineStt?.close()
                        offlineStt = fallback
                        offlineReady = true
                        onStatus("OFFLINE " + offlineName() + " STT READY — AUDIO STAYS ON DEVICE")
                    } else {
                        fallback.close()
                        onStatus("LIVE AND OFFLINE STT UNAVAILABLE")
                    }
                }
            }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                socketReady = false
                if (running && !offlineReady) prepareOfflineFallback("LIVE STT CONNECTION CLOSED")
            }
        })
        thread(name = "vyom-audio-vad") { captureLoop() }
    }

    private fun prepareOfflineFallback(message: String) {
        if (!running || offlineReady) return
        onStatus("$message — PREPARING OFFLINE " + offlineName() + " STT")
        thread(name = "vyom-vosk-prepare") {
            if (!running || offlineReady) return@thread
            val fallback = VoskOfflineStt(context, offlineLang())
            if (fallback.prepare(onStatus) && running) {
                offlineStt?.close()
                offlineStt = fallback
                offlineReady = true
                onStatus("OFFLINE " + offlineName() + " STT READY — AUDIO STAYS ON DEVICE")
            } else {
                fallback.close()
                if (running) onStatus("LIVE AND OFFLINE STT UNAVAILABLE")
            }
        }
    }

    private fun captureLoop() {
        val minBuffer = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuffer <= 0) {
            onStatus("MIC INIT FAILED")
            stop()
            return
        }
        val bufferSize = maxOf(minBuffer, 3200)
        // X2: source fallback chain — kuch phones VOICE_RECOGNITION reject karte hain,
        // aur bina fallback ke voice detection poori band ho jaati thi (owner report).
        var audio: AudioRecord? = null
        var micSourceUsed = ""
        for (source in intArrayOf(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            MediaRecorder.AudioSource.MIC
        )) {
            try {
                val candidate = AudioRecord(source, sampleRate,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufferSize)
                if (candidate.state == AudioRecord.STATE_INITIALIZED) {
                    audio = candidate
                    micSourceUsed = when (source) {
                        MediaRecorder.AudioSource.VOICE_RECOGNITION -> "VOICE_RECOGNITION"
                        MediaRecorder.AudioSource.VOICE_COMMUNICATION -> "VOICE_COMMUNICATION"
                        else -> "MIC"
                    }
                    break
                }
                try { candidate.release() } catch (_: Exception) { }
            } catch (_: Exception) { }
        }
        if (audio == null) {
            onStatus("MIC INIT FAILED: koi mic source nahi chala")
            stop()
            return
        }
        recorder = audio
        onStatus("MIC SOURCE: " + micSourceUsed)
        try {
            if (AcousticEchoCanceler.isAvailable()) echoCanceler = AcousticEchoCanceler.create(audio.audioSessionId)?.apply { enabled = true }
            // X1: VOICE_RECOGNITION disables AGC/NS/AEC processing by platform design.
            // AGC compresses dynamic range (breaks RMS VAD) and aggressive NS eats the
            // quiet consonants ASR needs — both hurt recognition accuracy badly.
            audio.startRecording()
            calibrationUntilMs = System.currentTimeMillis() + 600L
            onStatus("MIC CALIBRATING NOISE — KEEP QUIET")
            val buffer = ShortArray(1600) // 100 ms PCM frames
            while (running && audio.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                val count = audio.read(buffer, 0, buffer.size)
                if (count <= 0) continue
                var energy = 0.0
                for (i in 0 until count) energy += buffer[i].toDouble() * buffer[i].toDouble()
                val rms = sqrt(energy / count)
                val now = System.currentTimeMillis()
                val bytes = ByteArray(count * 2)
                for (i in 0 until count) {
                    val sample = buffer[i].toInt()
                    bytes[i * 2] = (sample and 0xff).toByte()
                    bytes[i * 2 + 1] = ((sample shr 8) and 0xff).toByte()
                }
                if (now < calibrationUntilMs && !segmentActive) {
                    noiseFloorRms = (noiseFloorRms * 0.82) + (rms * 0.18)
                }
                val calibrating = now < calibrationUntilMs
                // G4: owner's real voice sat under the old 280 floor — hear quiet speech.
                val activeThreshold = (noiseFloorRms * 2.1).coerceIn(180.0, 1450.0)
                if (!calibrating && !calibratedAnnounced) {
                    calibratedAnnounced = true
                    onStatus("MIC CALIBRATED · NOISE ${noiseFloorRms.toInt()} THRESHOLD ${activeThreshold.toInt()}")
                }
                if (!segmentActive) {
                    preRollFrames.addLast(bytes)
                    while (preRollFrames.size > 3) preRollFrames.removeFirst()
                }
                var segmentStartedThisFrame = false
                if (!calibrating && rms >= activeThreshold) {
                    if (!segmentActive) {
                        segmentActive = true
                        segmentStartedAt = now
                        segmentPeakRms = rms
                        segmentStartedThisFrame = true
                        if (socketReady) {
                            preRollFrames.forEach { frame ->
                                socket?.send(JSONObject().put("message_type", "input_audio_chunk")
                                    .put("audio_base_64", Base64.encodeToString(frame, Base64.NO_WRAP))
                                    .put("sample_rate", sampleRate).put("commit", false).toString())
                            }
                        }
                        preRollFrames.clear()
                        onStatus("MIC LISTENING — ADAPTIVE VAD ACTIVE")
                    } else segmentPeakRms = maxOf(segmentPeakRms, rms)
                    lastSpeechAt = now
                }
                if (now - lastMeterUpdateMs >= 300L) {
                    lastMeterUpdateMs = now
                    onStatus("MIC LEVEL ${(rms / 2400.0 * 100.0).toInt().coerceIn(0, 100)}%")
                }
                if (offlineReady) {
                    offlineStt?.accept(buffer, count)?.let { result ->
                        if (result.startsWith("~")) onPartial(result.removePrefix("~")) else onCommitted(result)
                    }
                } else if (socketReady && segmentActive && !segmentStartedThisFrame) {
                    val payload = JSONObject().put("message_type", "input_audio_chunk")
                        .put("audio_base_64", Base64.encodeToString(bytes, Base64.NO_WRAP))
                        .put("sample_rate", sampleRate).put("commit", false)
                    socket?.send(payload.toString())
                    if (now - lastSpeechAt >= silenceMs) {
                        val durationMs = now - segmentStartedAt
                        // W: the fixed 900 RMS peak gate silently dropped the owner's quiet
                        // speech on the live path ("kuch bhi bolu, sun nahi raha"). The gate is
                        // now relative to the calibrated noise floor — same scale as the VAD.
                        val peakGate = (noiseFloorRms * 2.1).coerceIn(180.0, 1450.0) * 1.1
                        if (durationMs >= 250L && segmentPeakRms >= peakGate) {
                            socket?.send(JSONObject().put("message_type", "commit").toString())
                        } else {
                            onStatus("SHORT/LOW-LEVEL AUDIO IGNORED")
                        }
                        segmentActive = false
                        segmentStartedAt = 0L
                        segmentPeakRms = 0.0
                    }
                }
            }
        } catch (e: Exception) {
            if (running) onStatus("MIC CAPTURE ERROR: ${e.message ?: "unknown"}")
        } finally {
            try { audio.stop() } catch (_: Exception) {}
            try { noiseSuppressor?.release() } catch (_: Exception) {}
            try { echoCanceler?.release() } catch (_: Exception) {}
            noiseSuppressor = null; echoCanceler = null
            audio.release()
            if (recorder === audio) recorder = null
        }
    }

    private fun cleanTranscript(raw: String): String = SttTranscriptCleaner.clean(raw)

    fun stop() {
        running = false
        socketReady = false
        offlineReady = false
        offlineStt?.close()
        offlineStt = null
        try { recorder?.stop() } catch (_: Exception) {}
        socket?.close(1000, "Vyom voice stopped")
        socket = null
        client.dispatcher.cancelAll()
        client.connectionPool.evictAll()
    }
}
