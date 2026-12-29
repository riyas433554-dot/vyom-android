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
    private val sttEngine: String = "auto",
    private val onPartial: (String) -> Unit,
    private val onCommitted: (String) -> Unit,
    private val onStatus: (String) -> Unit,
    // X4: jab Vyom khud bol raha ho (TTS), mic frames recognizer ko mat bhejo —
    // VOICE_RECOGNITION source par AEC ki guarantee nahi hoti, Vyom apni awaaz
    // sunke apne jawab ko beech me rok deta tha (owner: "voice me jawab nahi aya").
    private val ttsActive: () -> Boolean = { false },
    // X5: barge-in classification ke liye — Vyom abhi kya bol raha hai aur kab se
    private val ttsTextProvider: () -> String = { "" },
    private val ttsStartedAtProvider: () -> Long = { 0L }
) {
    private val sampleRate = 16_000
    private val silenceMs = 1300L // V: longer endpoint so Hindi phrases are not cut mid-sentence
    private var noiseFloorRms = 140.0
    private val preRollFrames = java.util.ArrayDeque<ByteArray>()
    private var calibrationUntilMs = 0L
    private var calibratedAnnounced = false
    private var lastMeterUpdateMs = 0L
    private var lastFinalText = ""
    private var lastFinalAt = 0L
    // X5 (GPT spec): do-stage endpointing + smoothed gain + echo-barge tracking
    private val endpointDetector = EndpointDetector()
    private var smoothedGain = 1.0f
    @Volatile private var lastPartialText = ""
    private var bargeText = ""
    private var bargeStable = 0
    private var bargeSince = 0L
    private val bargeStopWords = setOf("ruk", "ruko", "band", "bas", "stop", "chup")
    @Volatile private var running = false
    @Volatile private var socketReady = false
    @Volatile private var offlineReady = false
    @Volatile private var offlineStt: OfflineSttEngine? = null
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
        if (apiKey.isBlank() || sttEngine == "whisper") {
            onStatus(if (sttEngine == "whisper") "WHISPER OFFLINE STT — TAIYAAR HO RAHA HAI" else "NO LIVE STT KEY — PREPARING OFFLINE " + offlineName() + " STT")
            thread(name = "vyom-offline-prepare") {
                val engine = prepareBestOffline(onStatus)
                if (engine != null) {
                    offlineStt?.close()
                    offlineStt = engine
                    offlineReady = true
                    onStatus("OFFLINE " + offlineName() + " STT READY — AUDIO STAYS ON DEVICE")
                } else {
                    onStatus("OFFLINE STT UNAVAILABLE")
                }
            }
            thread(name = "vyom-audio-vad") { captureLoop() }
            return
        }
        val request = Request.Builder()
            // X6 (Claude §3): Scribe v3 Live — server turn prediction, manual commit nahi bhejna.
            .url("wss://api.elevenlabs.io/v1/speech-to-text/realtime?model_id=scribe_v3_live&audio_format=pcm_16000&commit_strategy=turn_prediction&end_of_turn_threshold=0.85&eager_end_of_turn_threshold=0.6&end_of_turn_silence_ms=500&vad_silence_threshold_secs=2.0&keepalive_interval_ms=1000" +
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
                        "partial_transcript" -> {
                            val p = cleanTranscript(event.optString("text"))
                            lastPartialText = p
                            onPartial(p)
                        }
                        "audio_event" -> onStatus("STT AUDIO EVENT IGNORED")
                        "eager_end_of_turn" -> onStatus("STT: server ko turn khatm lag raha hai")
                        "turn_resumed" -> onStatus("STT: user phir bola, draft band")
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
                thread(name = "vyom-offline-prepare") {
                    val engine = prepareBestOffline(onStatus)
                    if (engine != null) {
                        offlineStt?.close()
                        offlineStt = engine
                        offlineReady = true
                        onStatus("OFFLINE " + offlineName() + " STT READY — AUDIO STAYS ON DEVICE")
                    } else {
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

    /** X9: pehle Whisper (Hinglish/Bangla zyada sahi), fail ho to Vosk streaming fallback. */
    private fun prepareBestOffline(onStatus: (String) -> Unit): OfflineSttEngine? {
        val whisper = WhisperOfflineStt(context)
        whisper.onFinalAsync = { text -> if (running) emitFinal(text) }
        if (whisper.prepare(onStatus)) return whisper
        whisper.close()
        val vosk = VoskOfflineStt(context, offlineLang())
        return if (vosk.prepare(onStatus)) vosk else { vosk.close(); null }
    }

    private fun prepareOfflineFallback(message: String) {
        if (!running || offlineReady) return
        onStatus("$message — PREPARING OFFLINE " + offlineName() + " STT")
        thread(name = "vyom-offline-prepare") {
            if (!running || offlineReady) return@thread
            val engine = prepareBestOffline(onStatus)
            if (engine != null && running) {
                offlineStt?.close()
                offlineStt = engine
                offlineReady = true
                onStatus("OFFLINE " + offlineName() + " STT READY — AUDIO STAYS ON DEVICE")
            } else {
                engine?.close()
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
        // X6 (Claude §2): VOICE_COMMUNICATION pehle — is source par platform AEC/NS/AGC asal me
        // lagta hai (VOICE_RECOGNITION par AEC band rehta hai, isliye echo recognizer me jaata tha).
        // MODE_IN_COMMUNICATION jaanboojh kar nahi lagaya (output routing earpiece par khisak sakti hai).
        for (source in intArrayOf(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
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
                // X5: endpointing har frame — 700ms stable+pura vakya / 1800ms pakka (GPT spec §3)
                val detectorCommit = endpointDetector.onFrame(now, !calibrating && rms >= activeThreshold, lastPartialText, false)
                if (offlineReady) {
                    // X5: smoothed RMS gain — khamoshi par 1.0 (noise mat badhao), boli par target RMS 3000, max x3
                    // X6 (Claude §4): jaldi ghatao (0.5), dheere badhao (0.05); peak -3dBFS se upar clip nahi
                    val targetGain = if (rms > noiseFloorRms * 1.5 && rms > 0.0) (3277.0 / rms).toFloat().coerceIn(1f, 3f) else 1f
                    smoothedGain += (targetGain - smoothedGain) * if (targetGain < smoothedGain) 0.5f else 0.05f
                    var framePeak = 0
                    for (i in 0 until count) { val a = kotlin.math.abs(buffer[i].toInt()); if (a > framePeak) framePeak = a }
                    val safeGain = if (framePeak > 0) minOf(smoothedGain, 23170f / framePeak) else smoothedGain
                    // X7: vakya eager-pakka ho gaya to recognizer ko khamoshi bhejo — baad ke
                    // extra shabd (kamra/TV/murmure) transcript me nahi judenge.
                    val feedBuf: ShortArray = when {
                        endpointDetector.eagerCandidate && segmentActive -> ShortArray(count)
                        safeGain > 1.05f -> ShortArray(count) { (buffer[it] * safeGain).toInt().coerceIn(-32768, 32767).toShort() }
                        else -> buffer
                    }
                    val engine = offlineStt
                    if (engine is WhisperOfflineStt && !ttsActive() && segmentActive && !endpointDetector.eagerCandidate) {
                        engine.appendSamples(feedBuf, count)
                    }
                    val acceptResult = if (engine is WhisperOfflineStt) null else engine?.accept(feedBuf, count)
                    if (ttsActive()) {
                        // X5: Vyom bol raha hai — frames recognizer me jaate rahenge taaki user ke
                        // barge-in shabd buffer me rahein, lekin echo pehchan kar suppress karo:
                        // partial ka text Vyom ke current vakya se 70%+ match = echo (kuch mat karo).
                        // Naya stable vakya (>=2 shabd, >=250ms, 2x stable) = asli interruption.
                        if (acceptResult != null && acceptResult.startsWith("~")) {
                            val p = acceptResult.removePrefix("~")
                            lastPartialText = p
                            if (!isEchoLike(p) && considerBarge(p, now)) onPartial(p)
                        }
                        (offlineStt as? WhisperOfflineStt)?.clearSegment()
                        endpointDetector.reset()
                        segmentActive = false
                    } else {
                        if (acceptResult != null) {
                            if (acceptResult.startsWith("~")) {
                                val p = acceptResult.removePrefix("~")
                                lastPartialText = p
                                onPartial(p)
                            } else {
                                lastPartialText = acceptResult
                                emitFinal(acceptResult)
                            }
                        }
                        if (detectorCommit && segmentActive) {
                            segmentActive = false
                            val eng = offlineStt
                            if (eng is WhisperOfflineStt) eng.finishSegment() else eng?.forceFinal()?.let { emitFinal(it) }
                        }
                    }
                } else if (socketReady && segmentActive && endpointDetector.eagerCandidate) {
                    // X7: vakya pakka — aage ka audio server ko mat bhejo (extra shabd band); server commit karega
                    segmentActive = false
                    segmentStartedAt = 0L
                    segmentPeakRms = 0.0
                    endpointDetector.reset()
                } else if (socketReady && segmentActive && !segmentStartedThisFrame) {
                    val payload = JSONObject().put("message_type", "input_audio_chunk")
                        .put("audio_base_64", Base64.encodeToString(bytes, Base64.NO_WRAP))
                        .put("sample_rate", sampleRate).put("commit", false)
                    socket?.send(payload.toString())
                    if (detectorCommit) {
                        val durationMs = now - segmentStartedAt
                        // W: the fixed 900 RMS peak gate silently dropped the owner's quiet
                        // speech on the live path ("kuch bhi bolu, sun nahi raha"). The gate is
                        // now relative to the calibrated noise floor — same scale as the VAD.
                        val peakGate = (noiseFloorRms * 2.1).coerceIn(180.0, 1450.0) * 1.1
                        if (durationMs >= 250L && segmentPeakRms >= peakGate) {
                            // X6: v3 turn_prediction — server khud committed_transcript bhejega, manual commit nahi
                        } else {
                            onStatus("SHORT/LOW-LEVEL AUDIO IGNORED")
                        }
                        segmentActive = false
                        segmentStartedAt = 0L
                        segmentPeakRms = 0.0
                        endpointDetector.reset()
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

    /** X4: ek hi vakya do baar commit na ho (Vosk final + forceFinal takra sakte hain). */
    private fun emitFinal(text: String) {
        val t = text.trim()
        if (t.isBlank()) return
        val now = System.currentTimeMillis()
        if (t == lastFinalText && now - lastFinalAt < 3000L) return
        lastFinalText = t
        lastFinalAt = now
        endpointDetector.reset()
        onCommitted(t)
    }

    private fun echoTokens(text: String): Set<String> = EndpointDetector.normalize(text)
        .split(' ').filter { it.length >= 2 }.toSet()

    /** X5: partial Vyom ke bolte hue vakya ki guanj hai? (70%+ shabd match = echo) */
    private fun isEchoLike(partial: String): Boolean {
        val ttsTokens = echoTokens(ttsTextProvider())
        if (ttsTokens.isEmpty()) return false
        val pTokens = echoTokens(partial)
        if (pTokens.isEmpty()) return true
        val matched = pTokens.count { it in ttsTokens }
        return matched * 100 >= pTokens.size * 70
    }

    /** X5: asli barge-in? Pakka naya vakya (stable>=2, >=2 shabd, >=250ms sustean) ya stop-shabd. */
    private fun considerBarge(partial: String, now: Long): Boolean {
        val words = EndpointDetector.normalize(partial).split(' ').filter { it.isNotBlank() }
        if (words.isEmpty()) { bargeText = ""; bargeStable = 0; return false }
        if (words.any { it in bargeStopWords }) return true
        val trimmed = partial.trim()
        if (trimmed == bargeText) bargeStable++ else { bargeText = trimmed; bargeStable = 1; bargeSince = now }
        if (words.size < 2) return false
        if (now - ttsStartedAtProvider() < 250L) return false
        if (now - bargeSince < 250L) return false
        return bargeStable >= 2
    }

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
