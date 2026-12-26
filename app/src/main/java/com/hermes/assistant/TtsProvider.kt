package com.hermes.assistant

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioFocusRequest
import android.os.Build
import android.media.MediaPlayer
import android.speech.tts.TextToSpeech
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors
import org.json.JSONArray

interface TtsProvider {
    fun speak(text: String, onComplete: () -> Unit, onError: (String) -> Unit)
    fun stop()
    fun status(): String
}

/**
 * G3: TTS must read words, not symbols. Strips emoji, markdown/price/sign
 * characters and collapses whitespace before any provider speaks.
 */
object TtsTextSanitizer {
    private val emoji = Regex("[\\x{1F000}-\\x{1FAFF}\\x{2600}-\\x{27BF}\\x{2B00}-\\x{2BFF}\\x{FE0F}\\x{200D}\\x{2190}-\\x{21FF}\\x{2700}-\\x{27BF}]")
    private val signs = Regex("[*_`#~|\\[\\]{}<>]")
    fun clean(text: String): String = text
        .replace(emoji, " ")
        .replace(signs, " ")
        .replace(Regex("\\s+"), " ")
        .trim()
}

class AndroidTtsProvider(private val engine: TextToSpeech?, private val pitch: Float = 1.0f) : TtsProvider {
    override fun speak(text: String, onComplete: () -> Unit, onError: (String) -> Unit) {
        val tts = engine
        if (tts == null) { onError("Android TTS unavailable"); return }
        val fullText = text.trim()
        if (fullText.isBlank()) { onComplete(); return }
        val sentenceEnd = Regex("(?<=[.!?。！？])\\s+").find(fullText)
        val chunk = if (sentenceEnd != null && sentenceEnd.range.first in 1..700) fullText.substring(0, sentenceEnd.range.first).trim() else fullText.take(700)
        val remaining = fullText.removePrefix(chunk).trim()
        // G2: pick the engine voice by script — Devanagari->Hindi, Bengali->Bengali,
        // else Indian English; and speak at a natural (faster) pace.
        tts.language = when {
            Regex("[\\u0900-\\u097F]").containsMatchIn(fullText) -> Locale("hi", "IN")
            Regex("[\\u0980-\\u09FF]").containsMatchIn(fullText) -> Locale("bn", "IN")
            else -> Locale("en", "IN")
        }
        tts.setSpeechRate(1.12f)
        tts.setPitch(pitch)
        tts.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) {
                if (remaining.isNotBlank()) speak(remaining, onComplete, onError) else onComplete()
            }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) { onError("Android TTS failed") }
            override fun onError(utteranceId: String?, errorCode: Int) { onError("Android TTS failed ($errorCode)") }
        })
        val result = tts.speak(chunk, TextToSpeech.QUEUE_FLUSH, null, "vyom-" + System.nanoTime())
        if (result == TextToSpeech.ERROR) onError("Android TTS failed")
    }

    override fun stop() { engine?.stop() }
    override fun status() = "Android TTS fallback"
}

class ElevenLabsTtsProvider(
    private val context: Context,
    private val apiKey: String,
    private val voiceId: String,
    private val fallback: TtsProvider
) : TtsProvider {
    private val executor = Executors.newSingleThreadExecutor()
    @Volatile private var player: MediaPlayer? = null
    @Volatile private var stopped = false
    @Volatile private var activeConnection: HttpURLConnection? = null
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var focusRequest: AudioFocusRequest? = null
    private val focusListener = AudioManager.OnAudioFocusChangeListener { change -> if (change <= AudioManager.AUDIOFOCUS_LOSS) stop() }
    private fun requestAudioFocus(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                .setOnAudioFocusChangeListener(focusListener).build()
            focusRequest = request
            audioManager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
    }
    private fun abandonAudioFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        else { @Suppress("DEPRECATION") audioManager.abandonAudioFocus(focusListener) }
        focusRequest = null
    }

    override fun status(): String = if (apiKey.isBlank() || voiceId.isBlank()) "ElevenLabs not configured — using Android TTS" else "ElevenLabs voice enabled"

    override fun speak(text: String, onComplete: () -> Unit, onError: (String) -> Unit) {
        if (apiKey.isBlank() || voiceId.isBlank()) {
            fallback.speak(text, onComplete) { onError("Android TTS failed: $it") }
            return
        }
        stopped = false
        executor.execute {
            var connection: HttpURLConnection? = null
            try {
                connection = (URL("https://api.elevenlabs.io/v1/text-to-speech/" + java.net.URLEncoder.encode(voiceId, "UTF-8")).openConnection() as HttpURLConnection).apply {
                    activeConnection = this
                    requestMethod = "POST"
                    connectTimeout = 12000
                    readTimeout = 30000
                    doOutput = true
                    setRequestProperty("xi-api-key", apiKey)
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("Accept", "audio/mpeg")
                }
                // Request and play one sentence at a time. This reduces first-audio latency
                // and keeps each provider request bounded instead of waiting on a full reply.
                val fullText = text.trim()
                val sentenceEnd = Regex("(?<=[.!?。！？])\\s+").find(fullText)
                val safeText = if (sentenceEnd != null && sentenceEnd.range.first in 1..700) {
                    fullText.substring(0, sentenceEnd.range.first).trim()
                } else {
                    fullText.take(700)
                }
                val remainingText = fullText.removePrefix(safeText).trim()
                val payload = org.json.JSONObject().put("text", safeText).put("model_id", "eleven_multilingual_v2")
                    .put("voice_settings", org.json.JSONObject().put("stability", 0.5).put("similarity_boost", 0.75))
                connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                if (connection.responseCode !in 200..299) throw IllegalStateException("ElevenLabs HTTP ${connection.responseCode}")
                val audioFile = File(context.cacheDir, "vyom-voice-${System.nanoTime()}.mp3")
                connection.inputStream.use { input -> audioFile.outputStream().use { output -> input.copyTo(output) } }
                if (stopped) { audioFile.delete(); return@execute }
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    if (stopped) { audioFile.delete(); return@post }
                    try {
                        if (!requestAudioFocus()) throw IllegalStateException("Audio focus unavailable")
                        player?.release()
                        player = MediaPlayer().apply {
                            setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                            setDataSource(audioFile.absolutePath)
                            setOnCompletionListener {
                                release(); player = null; audioFile.delete(); abandonAudioFocus()
                                if (!stopped && remainingText.isNotBlank()) {
                                    speak(remainingText, onComplete, onError)
                                } else onComplete()
                            }
                            setOnErrorListener { mp, _, _ -> mp.release(); player = null; audioFile.delete(); abandonAudioFocus(); onError("ElevenLabs playback failed"); true }
                            prepare()
                            start()
                        }
                    } catch (_: Exception) { audioFile.delete(); fallback.speak(text, onComplete) { onError(it) } }
                }
            } catch (e: Exception) {
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    if (!stopped) fallback.speak(text, onComplete) { onError("ElevenLabs failed; Android TTS failed: $it") }
                }
            } finally {
                connection?.disconnect()
                if (activeConnection === connection) activeConnection = null
            }
        }
    }
    override fun stop() {
        stopped = true
        try { activeConnection?.disconnect() } catch (_: Exception) {}
        activeConnection = null
        fallback.stop()
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            try { player?.stop() } catch (_: Exception) {}
            try { player?.release() } catch (_: Exception) {}
            player = null
            abandonAudioFocus()
        }
    }
}

/**
 * V3 (owner GO): VoiceStudio on-device OpenAI-compatible TTS.
 * POST {base}/v1/audio/speech {model, voice, input} -> mp3 bytes -> MediaPlayer.
 * Base URL defaults to loopback (http://127.0.0.1:3900); cleartext to loopback
 * only is allowed by res/xml/network_security_config.xml. Any failure falls
 * back down the chain (VoiceStudio -> ElevenLabs -> Android TTS).
 */
class VoiceStudioTtsProvider(
    private val context: Context,
    private val baseUrl: String,
    private val model: String,
    private val voice: String,
    private val fallback: TtsProvider
) : TtsProvider {
    private val executor = Executors.newSingleThreadExecutor()
    @Volatile private var player: MediaPlayer? = null
    @Volatile private var stopped = false
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var focusRequest: AudioFocusRequest? = null
    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        if (change <= AudioManager.AUDIOFOCUS_LOSS) stop()
    }

    override fun status(): String =
        if (baseUrl.isBlank()) "VoiceStudio not configured" else "VoiceStudio local at $baseUrl"

    private fun requestAudioFocus(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
                )
                .setOnAudioFocusChangeListener(focusListener).build()
            focusRequest = request
            audioManager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
    }

    private fun abandonAudioFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) focusRequest?.let {
            audioManager.abandonAudioFocusRequest(it)
        } else {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus(focusListener)
        }
    }

    override fun speak(text: String, onComplete: () -> Unit, onError: (String) -> Unit) {
        if (baseUrl.isBlank()) { fallback.speak(text, onComplete, onError); return }
        stopped = false
        executor.execute {
            var connection: HttpURLConnection? = null
            try {
                val endpoint = baseUrl.trimEnd('/') + "/v1/audio/speech"
                connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 4000
                    readTimeout = 60000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("Accept", "audio/mpeg")
                }
                val payload = org.json.JSONObject()
                    .put("model", model.ifBlank { "default" })
                    .put("voice", voice.ifBlank { "default" })
                    .put("input", text.trim().take(4000))
                connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                val code = connection.responseCode
                if (code !in 200..299) throw IllegalStateException("VoiceStudio HTTP $code")
                val audioFile = File(context.cacheDir, "vyom-vs-${System.nanoTime()}.mp3")
                connection.inputStream.use { input ->
                    audioFile.outputStream().use { output -> input.copyTo(output) }
                }
                if (stopped) { audioFile.delete(); return@execute }
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    if (stopped) { audioFile.delete(); return@post }
                    try {
                        if (!requestAudioFocus()) throw IllegalStateException("Audio focus unavailable")
                        player?.release()
                        player = MediaPlayer().apply {
                            setAudioAttributes(
                                AudioAttributes.Builder()
                                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
                            )
                            setDataSource(audioFile.absolutePath)
                            setOnCompletionListener {
                                release(); player = null; audioFile.delete(); abandonAudioFocus()
                                if (!stopped) onComplete()
                            }
                            setOnErrorListener { mp, _, _ ->
                                mp.release(); player = null; audioFile.delete(); abandonAudioFocus()
                                onError("VoiceStudio playback failed"); true
                            }
                            prepare()
                            start()
                        }
                    } catch (error: Exception) {
                        audioFile.delete()
                        fallback.speak(text, onComplete) { onError(it) }
                    }
                }
            } catch (error: Exception) {
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    if (!stopped) fallback.speak(text, onComplete) {
                        onError("VoiceStudio failed; falling back: $it")
                    }
                }
            } finally {
                connection?.disconnect()
            }
        }
    }

    override fun stop() {
        stopped = true
        executor.execute {
            try { player?.release() } catch (_: Exception) {}
            player = null
            abandonAudioFocus()
        }
        fallback.stop()
    }
}

/**
 * V2 (owner GO): in-app sherpa-onnx Hindi TTS.
 * Routing: only Devanagari text goes here; Latin/Hinglish falls through the
 * chain untouched. Model files are fetched on first Hindi reply from the
 * csukuangfj/vits-piper-hi_IN-pratham-medium (sherpa-packaged: onnx + tokens.txt + espeak) into
 * filesDir/sherpa_hi with LFS SHA-256 verification of the .onnx and size
 * checks for the rest; a marker file makes later replies offline.
 * Any failure falls back down the chain — never blocks a reply.
 */
class SherpaTtsProvider(
    private val context: Context,
    private val fallback: TtsProvider
) : TtsProvider {
    private val executor = Executors.newSingleThreadExecutor()
    @Volatile private var player: MediaPlayer? = null
    @Volatile private var stopped = false
    @Volatile private var engine: com.k2fsa.sherpa.onnx.OfflineTts? = null
    private val modelDir = File(context.filesDir, "sherpa_hi")
    private val marker = File(modelDir, ".complete")
    private val devanagari = Regex("[\u0900-\u097F]")
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var focusRequest: AudioFocusRequest? = null
    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        if (change <= AudioManager.AUDIOFOCUS_LOSS) stop()
    }

    override fun status(): String =
        if (marker.exists()) "Sherpa Hindi local ready"
        else "Sherpa Hindi: model not fetched yet (downloads ~75 MB once)"

    private fun requestAudioFocus(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
                )
                .setOnAudioFocusChangeListener(focusListener).build()
            focusRequest = request
            audioManager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
    }

    private fun abandonAudioFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) focusRequest?.let {
            audioManager.abandonAudioFocusRequest(it)
        } else {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus(focusListener)
        }
    }

    /** E4: pre-fetch the ~65 MB Hindi model on demand (settings button). */
    fun prefetch(onDone: (String) -> Unit) {
        executor.execute {
            val message = try {
                ensureModel()
                "Hindi voice ready — Sherpa local. Hindi replies now speak offline."
            } catch (error: Exception) {
                "Hindi voice download failed: ${error.message ?: "network error"}. Try again on Wi-Fi."
            }
            android.os.Handler(android.os.Looper.getMainLooper()).post { onDone(message) }
        }
    }

    override fun speak(text: String, onComplete: () -> Unit, onError: (String) -> Unit) {
        if (!devanagari.containsMatchIn(text)) { fallback.speak(text, onComplete, onError); return }
        stopped = false
        executor.execute {
            try {
                ensureModel()
                val local = engine ?: createEngine().also { engine = it }
                val audio = local.generate(text.take(1000))
                val wav = File(context.cacheDir, "vyom-sherpa-" + System.nanoTime() + ".wav")
                if (!audio.save(wav.absolutePath)) throw IllegalStateException("WAV save failed")
                if (stopped) { wav.delete(); return@execute }
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    if (stopped) { wav.delete(); return@post }
                    playWav(wav, text, onComplete, onError)
                }
            } catch (error: Exception) {
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    if (!stopped) fallback.speak(text, onComplete) {
                        onError("Sherpa Hindi failed (" + error.message + "); fallback: " + it)
                    }
                }
            }
        }
    }

    private fun playWav(wav: File, text: String, onComplete: () -> Unit, onError: (String) -> Unit) {
        try {
            if (!requestAudioFocus()) throw IllegalStateException("Audio focus unavailable")
            player?.release()
            player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
                )
                setDataSource(wav.absolutePath)
                setOnCompletionListener {
                    release(); player = null; wav.delete(); abandonAudioFocus()
                    if (!stopped) onComplete()
                }
                setOnErrorListener { mp, _, _ ->
                    mp.release(); player = null; wav.delete(); abandonAudioFocus()
                    onError("Sherpa playback failed"); true
                }
                prepare()
                start()
            }
        } catch (error: Exception) {
            wav.delete()
            fallback.speak(text, onComplete) { onError("Sherpa playback failed: " + it) }
        }
    }

    private fun createEngine(): com.k2fsa.sherpa.onnx.OfflineTts {
        val lines = marker.readText().trim().lines()
        require(lines.size >= 3) { "Sherpa model marker incomplete" }
        // Android AAR API: Kotlin data classes + getOfflineTtsConfig helper.
        // tokens.txt and espeak-ng-data are resolved from modelDir; the marker
        // records the exact .onnx basename found in the HF tree.
        val config = com.k2fsa.sherpa.onnx.getOfflineTtsConfig(
            modelDir = modelDir.absolutePath,
            modelName = File(modelDir, lines[0]).name,
            numThreads = 2
        )
        return com.k2fsa.sherpa.onnx.OfflineTts(config = config)
    }

    /** One-shot fetch of the sherpa-packaged hi_IN pratham medium model (HF tree API + resolve URLs). */
    private fun ensureModel() {
        if (marker.exists()) return
        // G1: the raw rhasspy tree has no tokens.txt/espeak-ng-data (engine cannot
        // start) and resolve URLs 404'd on device. csukuangfj (sherpa maintainer)
        // hosts the sherpa-packaged layout: onnx + tokens.txt + espeak-ng-data at root.
        val repo = "csukuangfj/vits-piper-hi_IN-pratham-medium"
        val baseApi = "https://huggingface.co/api/models/$repo/tree/main?recursive=1"
        val tree = JSONArray(getUrl(baseApi))
        var onnxRel: String? = null
        var tokensRel: String? = null
        for (i in 0 until tree.length()) {
            val entry = tree.getJSONObject(i)
            if (entry.optString("type") != "file") continue
            val rel = entry.optString("path")
            if (rel.isBlank() || rel.contains("..")) continue
            val dest = File(modelDir, rel)
            dest.parentFile?.mkdirs()
            val lfsOid = entry.optJSONObject("lfs")?.optString("oid").orEmpty()
            val expectedSize = entry.optLong("size", -1L)
            if (!dest.exists() || (expectedSize > 0 && dest.length() != expectedSize)) {
                val tmp = File(dest.parentFile, dest.name + ".part")
                download("https://huggingface.co/$repo/resolve/main/" + rel, tmp)
                if (expectedSize > 0 && tmp.length() != expectedSize) {
                    tmp.delete()
                    throw IllegalStateException("Size mismatch for " + rel)
                }
                if (lfsOid.isNotBlank() && lfsOid.length == 64) {
                    val actual = sha256Hex(tmp)
                    if (!actual.equals(lfsOid, ignoreCase = true)) {
                        tmp.delete()
                        throw IllegalStateException("SHA-256 mismatch for " + rel)
                    }
                }
                if (dest.exists()) dest.delete()
                if (!tmp.renameTo(dest)) throw IllegalStateException("Could not move " + rel)
            }
            if (rel.endsWith(".onnx") && onnxRel == null) onnxRel = rel
            if (rel.endsWith("tokens.txt") && tokensRel == null) tokensRel = rel
        }
        val onnx = onnxRel ?: throw IllegalStateException("No .onnx in piper-voices tree")
        val tokens = tokensRel ?: throw IllegalStateException("No tokens.txt in piper-voices tree")
        marker.writeText(onnx + "\n" + tokens + "\nespeak-ng-data")
    }

    private fun getUrl(url: String): String {
        var lastError: Exception? = null
        for (attempt in 1..3) {
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout = 15000
            connection.readTimeout = 30000
            try {
                val code = connection.responseCode
                if (code !in 200..299) throw IllegalStateException("HF HTTP " + code)
                return connection.inputStream.bufferedReader().use { it.readText() }
            } catch (e: Exception) {
                lastError = e
                if (attempt < 3) Thread.sleep(attempt * 1500L)
            } finally {
                connection.disconnect()
            }
        }
        throw lastError ?: IllegalStateException("HF request failed")
    }

    private fun download(url: String, dest: File) {
        // N: one flaky connection used to kill the whole 75 MB voice install.
        // Retry each file 3 times with backoff; partial files are deleted so
        // the SHA-256/size gate in ensureModel only ever sees complete files.
        var lastError: Exception? = null
        for (attempt in 1..3) {
            try {
                val connection = URL(url).openConnection() as HttpURLConnection
                connection.connectTimeout = 15000
                connection.readTimeout = 120000
                try {
                    val code = connection.responseCode
                    if (code !in 200..299) throw IllegalStateException("HF download HTTP " + code)
                    connection.inputStream.use { input ->
                        dest.outputStream().use { output -> input.copyTo(output) }
                    }
                } finally {
                    connection.disconnect()
                }
                return
            } catch (e: Exception) {
                lastError = e
                try { dest.delete() } catch (_: Exception) {}
                if (attempt < 3) Thread.sleep(attempt * 1500L)
            }
        }
        throw lastError ?: IllegalStateException("Download failed")
    }

    private fun sha256Hex(file: File): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(8192)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { String.format(java.util.Locale.US, "%02x", it) }
    }

    override fun stop() {
        stopped = true
        executor.execute {
            try { player?.release() } catch (_: Exception) {}
            player = null
            abandonAudioFocus()
        }
        fallback.stop()
    }
}
