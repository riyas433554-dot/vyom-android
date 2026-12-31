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
import com.github.csukuangfj.piper.phonemize.piperPhonemizeInitialize
import com.github.csukuangfj.piper.phonemize.piperPhonemizeText

interface TtsProvider {
    fun speak(text: String, onComplete: () -> Unit, onError: (String) -> Unit)
    fun stop()
    fun status(): String
    /** X6 (Claude §5): agla vakya playback ke dauran pehle se bana lo taaki vakyon me gap na aaye. Default: kuch nahi. */
    fun prepareAhead(text: String) {}
}

/**
 * G3: TTS must read words, not symbols. Strips emoji, markdown/price/sign
 * characters and collapses whitespace before any provider speaks.
 */
object TtsTextSanitizer {
    private val emoji = Regex("[\\x{1F000}-\\x{1FAFF}\\x{2600}-\\x{27BF}\\x{2B00}-\\x{2BFF}\\x{FE0F}\\x{200C}\\x{200D}\\x{20E3}\\x{2190}-\\x{21FF}\\x{2700}-\\x{27BF}]")
    private val signs = Regex("[*_`#~|\\[\\]{}<>]")
    private val emoticons = Regex("(?i)(^|\\s)(:-?\\)|:-?\\(|:-?d|:-?p|;-?\\)|;-?d|;-?p|:-?\\||:\\*|<3|xd+)(?=\\s|$)")
    private val asteriskSpan = Regex("\\*[^*\\n]{1,40}\\*")
    private val bracketSpan = Regex("[\\[(][^()\\[\\]\\n]{1,40}[])]")
    private val actionStem = Regex("(?i)(hasi|hasna|hanste|hansi|muskura|muskur|smile|smiling|laugh|giggle|chuckl|cry|rona|rote|sob|happy|khush|sad|angry|हँस|हस|मुस्कुरा|मुस्कान|रोना|रोते|खुश|गुस्सा)")

    fun clean(text: String): String {
        // X10 (owner report): emoji padhna ("hasne ka emoji") aur stage-direction
        // (*hasi*, (rote hue)) TTS tak kabhi na pahunche. Asli content barkarar.
        var out = asteriskSpan.replace(text) { m -> if (actionStem.containsMatchIn(m.value)) "" else m.value }
        out = bracketSpan.replace(out) { m -> if (actionStem.containsMatchIn(m.value)) "" else m.value }
        out = emoticons.replace(out) { m -> m.groupValues[1] }
        out = out.replace(emoji, " ")
            .replace(signs, " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        return expandNumbers(out)
    }

    private val devanagariScript = Regex("[\u0900-\u097F]")
    private val timeRe = Regex("\\b(\\d{1,2}):(\\d{2})\\b")
    private val percentRe = Regex("(\\d+)\\s*%")
    private val rupeeRe = Regex("₹\\s*([\\d,]+)")
    private val intRe = Regex("\\b(\\d{1,5})\\b")

    /** X8 (blueprint §6 #2): Devanagari vakyon me ank, time, percent aur ₹ ke shabd —
     *  "7:30" → "साढ़े सात", "15%" → "पंद्रह प्रतिशत". Latin text jaisa hai waisa rehta hai. */
    private fun expandNumbers(text: String): String {
        if (!devanagariScript.containsMatchIn(text)) return text
        var out = timeRe.replace(text) { m ->
            val h = m.groupValues[1].toIntOrNull() ?: 0
            val min = m.groupValues[2].toIntOrNull() ?: 0
            hindiTime(h, min)
        }
        out = percentRe.replace(out) { m ->
            val n = m.groupValues[1].toIntOrNull()
            if (n == null) m.value else hindiNumber(n) + " प्रतिशत"
        }
        out = rupeeRe.replace(out) { m ->
            val n = m.groupValues[1].replace(",", "").toIntOrNull()
            if (n == null) m.value else hindiNumber(n) + " रुपये"
        }
        out = intRe.replace(out) { m ->
            val n = m.groupValues[1].toIntOrNull()
            if (n == null) m.value else hindiNumber(n)
        }
        return out
    }

    private fun hindiTime(hour: Int, minute: Int): String {
        val h = hour % 24
        return when (minute) {
            0 -> "${hindiNumber(h)} बजे"
            15 -> "सवा ${hindiNumber(h)}"
            30 -> "साढ़े ${hindiNumber(h)}"
            45 -> "पौने ${hindiNumber((h + 1) % 24)}"
            else -> "${hindiNumber(h)} बजकर ${hindiNumber(minute)} मिनट"
        }
    }

    private val hindiWords100 = arrayOf(
        "शून्य", "एक", "दो", "तीन", "चार", "पाँच", "छह", "सात", "आठ", "नौ",
        "दस", "ग्यारह", "बारह", "तेरह", "चौदह", "पंद्रह", "सोलह", "सत्रह", "अठारह", "उन्नीस",
        "बीस", "इक्कीस", "बाईस", "तेईस", "चौबीस", "पच्चीस", "छब्बीस", "सत्ताईस", "अट्ठाइस", "उनतीस",
        "तीस", "इकतीस", "बत्तीस", "तैंतीस", "चौंतीस", "पैंतीस", "छत्तीस", "सैंतीस", "अड़तीस", "उनचालीस",
        "चालीस", "इकतालीस", "बयालीस", "तैंतालीस", "चवालीस", "पैंतालीस", "छियालीस", "सैंतालीस", "अड़तालीस", "उनचास",
        "पचास", "इक्यावन", "बावन", "तिरपन", "चौवन", "पचपन", "छप्पन", "सत्तावन", "अठावन", "उनसठ",
        "साठ", "इकसठ", "बासठ", "तिरसठ", "चौंसठ", "पैंसठ", "छियासठ", "सड़सठ", "अड़सठ", "उनहत्तर",
        "सत्तर", "इकहत्तर", "बहत्तर", "तिहत्तर", "चौहत्तर", "पचहत्तर", "छिहत्तर", "सतहत्तर", "अठहत्तर", "उनासी",
        "अस्सी", "इक्यासी", "बयासी", "तिरासी", "चौरासी", "पचासी", "छियासी", "सत्तासी", "अठासी", "उननवे",
        "नब्बे", "इक्यानवे", "बानवे", "तिरानवे", "चौरानवे", "पचानवे", "छियानवे", "सत्तानवे", "अठानवे", "निन्यानवे"
    )

    private fun hindiNumber(n: Int): String {
        if (n < 0) return hindiWords100[0]
        if (n < 100) return hindiWords100[n]
        if (n < 1000) {
            val h = n / 100
            val r = n % 100
            val head = if (h == 1) "सौ" else "${hindiWords100[h]} सौ"
            return if (r == 0) head else "$head ${hindiWords100[r]}"
        }
        if (n < 100000) {
            val t = n / 1000
            val r = n % 1000
            val head = if (t == 1) "हज़ार" else "${hindiWords100[t]} हज़ार"
            return if (r == 0) head else "$head ${hindiNumber(r)}"
        }
        return n.toString()
    }
}

class AndroidTtsProvider(private val engine: TextToSpeech?, private val pitch: Float = 1.0f, private val rate: Float = 1.12f, private val forcedLocale: Locale? = null) : TtsProvider {
    override fun speak(text: String, onComplete: () -> Unit, onError: (String) -> Unit) {
        val tts = engine
        if (tts == null) { onError("Android TTS unavailable"); return }
        val fullText = text.trim()
        if (fullText.isBlank()) { onComplete(); return }
        val sentenceEnd = Regex("(?<=[.!?।。！？])\\s+").find(fullText)
        val chunk = if (sentenceEnd != null && sentenceEnd.range.first in 1..700) fullText.substring(0, sentenceEnd.range.first).trim() else fullText.take(700)
        val remaining = fullText.removePrefix(chunk).trim()
        // G2: pick the engine voice by script — Devanagari->Hindi, Bengali->Bengali,
        // else Indian English; and speak at a natural (faster) pace.
        tts.language = forcedLocale ?: when {
            Regex("[\\u0900-\\u097F]").containsMatchIn(fullText) -> Locale("hi", "IN")
            Regex("[\\u0980-\\u09FF]").containsMatchIn(fullText) -> Locale("bn", "IN")
            else -> Locale("en", "IN")
        }
        tts.setSpeechRate(rate)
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
    private val prefetchLock = Any()
    private var prefetchedFor: String? = null
    private var prefetchedFile: File? = null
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

    override fun status(): String = when {
        apiKey.isBlank() -> "ElevenLabs key nahi hai — ROBOTIC Android awaz chal rahi hai (Settings me key SAVE karo)"
        voiceId.isBlank() -> "ElevenLabs key hai par awaz ID nahi mili — preset chuno, account se khoja jayega (abhi robotic Android)"
        else -> "ElevenLabs voice enabled"
    }

    override fun speak(text: String, onComplete: () -> Unit, onError: (String) -> Unit) {
        if (apiKey.isBlank() || voiceId.isBlank()) {
            fallback.speak(text, onComplete) { onError("Android TTS failed: $it") }
            return
        }
        val fullText = text.trim()
        if (fullText.isEmpty()) { onComplete(); return }
        stopped = false
        executor.execute {
            try {
                val segment = firstSegment(fullText)
                val remaining = fullText.removePrefix(segment).trim()
                var file = takePrefetch(fullText)
                if (file == null || !file.exists()) file = generateSegment(segment)
                if (file == null || !file.exists()) throw IllegalStateException("ElevenLabs generate failed")
                if (stopped) { file.delete(); return@execute }
                playSegment(file, remaining, fullText, onComplete, onError)
            } catch (e: Exception) {
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    if (!stopped) fallback.speak(text, onComplete) { onError("ElevenLabs failed; Android TTS failed: $it") }
                }
            }
        }
    }

    // X12: agla vakya pehle se bana kar rakho — beech me gap nahi aayega, baat live lagegi
    override fun prepareAhead(text: String) {
        val t = text.trim()
        if (t.isEmpty() || apiKey.isBlank() || voiceId.isBlank()) return
        synchronized(prefetchLock) {
            if (prefetchedFor == t) return
            prefetchedFor = t
            prefetchedFile?.delete()
            prefetchedFile = null
        }
        executor.execute {
            val file = generateSegment(firstSegment(t)) ?: return@execute
            synchronized(prefetchLock) {
                if (prefetchedFor == t && !stopped) { prefetchedFile?.delete(); prefetchedFile = file }
                else file.delete()
            }
        }
    }

    private fun firstSegment(t: String): String {
        val end = Regex("(?<=[.!?।。！？])\\s+").find(t)
        return if (end != null && end.range.first in 1..700) t.substring(0, end.range.first).trim() else t.take(700)
    }

    private fun takePrefetch(fullText: String): File? = synchronized(prefetchLock) {
        if (prefetchedFor == fullText.trim()) {
            val f = prefetchedFile
            prefetchedFile = null
            prefetchedFor = null
            f
        } else null
    }

    private fun generateSegment(segment: String): File? {
        var connection: HttpURLConnection? = null
        return try {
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
            // X12: stability 0.42 — thoda zyada expression/emotion, flat robotic kam
            val payload = org.json.JSONObject().put("text", segment).put("model_id", "eleven_multilingual_v2")
                .put("voice_settings", org.json.JSONObject().put("stability", 0.42).put("similarity_boost", 0.75))
            connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
            if (connection.responseCode !in 200..299) null else {
                val audioFile = File(context.cacheDir, "vyom-voice-" + System.nanoTime() + ".mp3")
                connection.inputStream.use { input -> audioFile.outputStream().use { output -> input.copyTo(output) } }
                audioFile
            }
        } catch (_: Exception) { null }
        finally {
            connection?.disconnect()
            if (activeConnection === connection) activeConnection = null
        }
    }

    private fun playSegment(file: File, remaining: String, fullText: String, onComplete: () -> Unit, onError: (String) -> Unit) {
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            if (stopped) { file.delete(); return@post }
            try {
                if (!requestAudioFocus()) throw IllegalStateException("Audio focus unavailable")
                player?.release()
                player = MediaPlayer().apply {
                    setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                    setDataSource(file.absolutePath)
                    setOnCompletionListener {
                        release(); player = null; file.delete(); abandonAudioFocus()
                        if (!stopped && remaining.isNotBlank()) speak(remaining, onComplete, onError)
                        else onComplete()
                    }
                    setOnErrorListener { mp, _, _ -> mp.release(); player = null; file.delete(); abandonAudioFocus(); onError("ElevenLabs playback failed"); true }
                    prepare()
                    start()
                }
            } catch (_: Exception) {
                file.delete()
                fallback.speak(fullText, onComplete) { onError(it) }
            }
        }
    }

    override fun stop() {
        stopped = true
        synchronized(prefetchLock) { prefetchedFor = null; prefetchedFile?.delete(); prefetchedFile = null }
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
/** X13: Fish Audio cloud TTS — natural human jaisi awaz, Hindi+English. Key Settings se; koi bhi fail = Android fallback + error surface. */
class FishAudioTtsProvider(
    private val context: Context,
    private val apiKey: String,
    private val voiceId: String,
    private val fallback: TtsProvider
) : TtsProvider {
    private val executor = Executors.newSingleThreadExecutor()
    @Volatile private var player: MediaPlayer? = null
    @Volatile private var stoppedProvider = false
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

    override fun status(): String = if (apiKey.isBlank()) "Fish Audio key nahi hai — robotic fallback chalega. Settings me Fish key SAVE karo." else "Fish Audio natural voice enabled"

    override fun speak(text: String, onComplete: () -> Unit, onError: (String) -> Unit) {
        if (apiKey.isBlank()) {
            fallback.speak(text, onComplete) { onError("Android TTS failed: $it") }
            return
        }
        val fullText = text.trim()
        if (fullText.isEmpty()) { onComplete(); return }
        stoppedProvider = false
        executor.execute {
            try {
                val segEnd = Regex("(?<=[.!?।。！？])\\s+").find(fullText)
                val segment = if (segEnd != null && segEnd.range.first in 1..700) fullText.substring(0, segEnd.range.first).trim() else fullText.take(700)
                val remaining = fullText.removePrefix(segment).trim()
                val file = generate(segment) ?: throw IllegalStateException("Fish Audio generate failed")
                if (stoppedProvider) { file.delete(); return@execute }
                play(file, remaining, fullText, onComplete, onError)
            } catch (e: Exception) {
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    if (!stoppedProvider) fallback.speak(text, onComplete) { onError("Fish Audio failed; Android TTS failed: $it") }
                }
            }
        }
    }

    private fun generate(segment: String): File? {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL("https://api.fish.audio/v1/tts").openConnection() as HttpURLConnection).apply {
                activeConnection = this
                requestMethod = "POST"
                connectTimeout = 12000
                readTimeout = 30000
                doOutput = true
                setRequestProperty("Authorization", "Bearer " + apiKey)
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("model", "s2-pro")
            }
            val body = org.json.JSONObject().put("text", segment).put("format", "mp3").put("latency", "balanced")
            if (voiceId.isNotBlank()) body.put("reference_id", voiceId)
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            if (connection.responseCode !in 200..299) null else {
                val f = File(context.cacheDir, "vyom-fish-" + System.nanoTime() + ".mp3")
                connection.inputStream.use { input -> f.outputStream().use { out -> input.copyTo(out) } }
                f
            }
        } catch (_: Exception) { null }
        finally {
            connection?.disconnect()
            if (activeConnection === connection) activeConnection = null
        }
    }

    private fun play(file: File, remaining: String, fullText: String, onComplete: () -> Unit, onError: (String) -> Unit) {
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            if (stoppedProvider) { file.delete(); return@post }
            try {
                if (!requestAudioFocus()) throw IllegalStateException("Audio focus unavailable")
                player?.release()
                player = MediaPlayer().apply {
                    setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                    setDataSource(file.absolutePath)
                    setOnCompletionListener {
                        release(); player = null; file.delete(); abandonAudioFocus()
                        if (!stoppedProvider && remaining.isNotBlank()) speak(remaining, onComplete, onError)
                        else onComplete()
                    }
                    setOnErrorListener { mp, _, _ -> mp.release(); player = null; file.delete(); abandonAudioFocus(); onError("Fish Audio playback failed"); true }
                    prepare()
                    start()
                }
            } catch (_: Exception) {
                file.delete()
                fallback.speak(fullText, onComplete) { onError(it) }
            }
        }
    }

    override fun stop() {
        stoppedProvider = true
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

/** X15: Supertonic 3 INT8 — sherpa-onnx on-device natural voice (Hindi sahit 31 bhasha).
 *  Pack runtime download (129 MB, SHA-256 pinned), Settings button download ke baad DELETE ban jata hai. */
class SupertonicTtsProvider(
    private val context: Context,
    private val fallback: TtsProvider
) : TtsProvider {

    companion object {
        const val PACK_DIR = "supertonic3"
        const val TAR_URL = "https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/sherpa-onnx-supertonic-3-tts-int8-2026-05-11.tar.bz2"
        const val TAR_SHA256 = "82fa96f91c4ef8abaae3a14a3f4153facf88bed821d1f7331cec2700f432c427"
        const val TAR_BYTES = 128774318L
        val REQUIRED = listOf(
            "text_encoder.int8.onnx", "duration_predictor.int8.onnx", "vector_estimator.int8.onnx",
            "vocoder.int8.onnx", "tts.json", "unicode_indexer.bin", "voice.bin"
        )

        fun isPackReady(context: Context): Boolean {
            val dir = File(context.filesDir, PACK_DIR)
            return REQUIRED.all { File(dir, it).isFile && File(dir, it).length() > 0 }
        }
    }

    private val executor = Executors.newSingleThreadExecutor()
    @Volatile private var player: MediaPlayer? = null
    @Volatile private var stoppedProvider = false
    @Volatile private var engine: com.k2fsa.sherpa.onnx.OfflineTts? = null
    private val prefetchLock = Any()
    private var prefetchedFor: String? = null
    private var prefetchedFile: File? = null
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

    @Volatile var speedFactor: Float = 1.0f

    fun packDir(): File = File(context.filesDir, PACK_DIR)

    fun isReady(): Boolean = isPackReady(context)

    override fun status(): String =
        if (isReady()) "Supertonic 3 natural offline voice ready" else "Supertonic pack nahi hai — Settings se 129 MB download karo (abhi robotic fallback chalega)"

    private fun ensureEngine(): com.k2fsa.sherpa.onnx.OfflineTts {
        engine?.let { return it }
        val dir = packDir()
        val config = com.k2fsa.sherpa.onnx.OfflineTtsConfig(
            model = com.k2fsa.sherpa.onnx.OfflineTtsModelConfig(
                supertonic = com.k2fsa.sherpa.onnx.OfflineTtsSupertonicModelConfig(
                    durationPredictor = File(dir, "duration_predictor.int8.onnx").absolutePath,
                    textEncoder = File(dir, "text_encoder.int8.onnx").absolutePath,
                    vectorEstimator = File(dir, "vector_estimator.int8.onnx").absolutePath,
                    vocoder = File(dir, "vocoder.int8.onnx").absolutePath,
                    ttsJson = File(dir, "tts.json").absolutePath,
                    unicodeIndexer = File(dir, "unicode_indexer.bin").absolutePath,
                    voiceStyle = File(dir, "voice.bin").absolutePath
                ),
                numThreads = 2
            )
        )
        val created = com.k2fsa.sherpa.onnx.OfflineTts(config = config)
        engine = created
        return created
    }

    private fun firstSegment(t: String): String {
        val end = Regex("(?<=[.!?।。！？])\\s+").find(t)
        return if (end != null && end.range.first in 1..700) t.substring(0, end.range.first).trim() else t.take(700)
    }

    private fun generateToWav(segment: String): File? {
        return try {
            if (!isReady()) return null
            val audio = ensureEngine().generateWithConfig(segment, com.k2fsa.sherpa.onnx.GenerationConfig(sid = 0, speed = speedFactor))
            if (audio.samples.isEmpty()) return null
            val f = File(context.cacheDir, "vyom-supertonic-" + System.nanoTime() + ".wav")
            if (!audio.save(f.absolutePath)) { f.delete(); return null }
            f
        } catch (_: Exception) { null }
    }

    private fun takePrefetch(fullText: String): File? = synchronized(prefetchLock) {
        if (prefetchedFor == fullText.trim()) {
            val f = prefetchedFile
            prefetchedFile = null
            prefetchedFor = null
            f
        } else null
    }

    override fun prepareAhead(text: String) {
        val t = text.trim()
        if (t.isEmpty() || !isReady()) return
        synchronized(prefetchLock) {
            if (prefetchedFor == t) return
            prefetchedFor = t
            prefetchedFile?.delete()
            prefetchedFile = null
        }
        executor.execute {
            val file = generateToWav(firstSegment(t)) ?: return@execute
            synchronized(prefetchLock) {
                if (prefetchedFor == t && !stoppedProvider) { prefetchedFile?.delete(); prefetchedFile = file }
                else file.delete()
            }
        }
    }

    override fun speak(text: String, onComplete: () -> Unit, onError: (String) -> Unit) {
        if (!isReady()) {
            fallback.speak(text, onComplete) { onError("Android TTS failed: $it") }
            return
        }
        val fullText = text.trim()
        if (fullText.isEmpty()) { onComplete(); return }
        stoppedProvider = false
        executor.execute {
            try {
                val segment = firstSegment(fullText)
                val remaining = fullText.removePrefix(segment).trim()
                var file = takePrefetch(fullText)
                if (file == null || !file.exists()) file = generateToWav(segment)
                if (file == null || !file.exists()) throw IllegalStateException("Supertonic generate failed")
                if (stoppedProvider) { file.delete(); return@execute }
                play(file, remaining, fullText, onComplete, onError)
            } catch (e: Exception) {
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    if (!stoppedProvider) fallback.speak(text, onComplete) { onError("Supertonic failed; Android TTS failed: $it") }
                }
            }
        }
    }

    private fun play(file: File, remaining: String, fullText: String, onComplete: () -> Unit, onError: (String) -> Unit) {
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            if (stoppedProvider) { file.delete(); return@post }
            try {
                if (!requestAudioFocus()) throw IllegalStateException("Audio focus unavailable")
                player?.release()
                player = MediaPlayer().apply {
                    setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
                    setDataSource(file.absolutePath)
                    setOnCompletionListener {
                        release(); player = null; file.delete(); abandonAudioFocus()
                        if (!stoppedProvider && remaining.isNotBlank()) speak(remaining, onComplete, onError)
                        else onComplete()
                    }
                    setOnErrorListener { mp, _, _ -> mp.release(); player = null; file.delete(); abandonAudioFocus(); onError("Supertonic playback failed"); true }
                    prepare()
                    start()
                }
            } catch (_: Exception) {
                file.delete()
                fallback.speak(fullText, onComplete) { onError(it) }
            }
        }
    }

    override fun stop() {
        stoppedProvider = true
        synchronized(prefetchLock) { prefetchedFor = null; prefetchedFile?.delete(); prefetchedFile = null }
        fallback.stop()
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            try { player?.stop() } catch (_: Exception) {}
            try { player?.release() } catch (_: Exception) {}
            player = null
            abandonAudioFocus()
        }
    }

    /** Runtime download (resume nahi, SHA pin) — Whisper/Vosk downloader wala pattern. */
    fun downloadPack(onStatus: (String) -> Unit, onDone: (Boolean) -> Unit) {
        executor.execute {
            var conn: HttpURLConnection? = null
            try {
                onStatus("SUPERTONIC DOWNLOAD SHURU… 129 MB")
                conn = (URL(TAR_URL).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = true
                    connectTimeout = 15000
                    readTimeout = 60000
                }
                if (conn.responseCode !in 200..299) throw IllegalStateException("HTTP " + conn.responseCode)
                val tar = File(context.cacheDir, "supertonic.tar.bz2")
                val total = conn.contentLengthLong.takeIf { it > 0 } ?: TAR_BYTES
                var doneBytes = 0L
                var lastPct = -1
                conn.inputStream.use { input ->
                    tar.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val r = input.read(buf)
                            if (r < 0) break
                            out.write(buf, 0, r)
                            doneBytes += r
                            val pct = (doneBytes * 100 / total).toInt().coerceIn(0, 100)
                            if (pct != lastPct && pct % 5 == 0) { lastPct = pct; onStatus("SUPERTONIC DOWNLOAD $pct%") }
                        }
                    }
                }
                val digest = java.security.MessageDigest.getInstance("SHA-256")
                tar.inputStream().use { input ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val r = input.read(buf)
                        if (r < 0) break
                        digest.update(buf, 0, r)
                    }
                }
                val actual = digest.digest().joinToString("") { String.format(java.util.Locale.US, "%02x", it) }
                if (!actual.equals(TAR_SHA256, ignoreCase = true)) {
                    tar.delete()
                    onStatus("SUPERTONIC SHA MISMATCH — dobara try karo")
                    onDone(false)
                    return@execute
                }
                onStatus("EXTRACT HO RAHA HAI…")
                val dir = packDir()
                dir.mkdirs()
                java.io.FileInputStream(tar).use { fis ->
                    org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream(fis).use { bzin ->
                        org.apache.commons.compress.archivers.tar.TarArchiveInputStream(bzin).use { tarIn ->
                            var entry = tarIn.nextTarEntry
                            while (entry != null) {
                                if (entry.isFile) {
                                    val name = entry.name.substringAfterLast('/')
                                    if (name.isNotBlank() && !name.contains("..")) {
                                        val dest = File(dir, name)
                                        dest.outputStream().use { out -> tarIn.copyTo(out) }
                                    }
                                }
                                entry = tarIn.nextTarEntry
                            }
                        }
                    }
                }
                tar.delete()
                engine = null
                onDone(isReady())
            } catch (e: Exception) {
                onStatus("SUPERTONIC FAIL: " + (e.message ?: "network"))
                onDone(false)
            } finally {
                conn?.disconnect()
            }
        }
    }

    fun deletePack() {
        engine = null
        runCatching { packDir().deleteRecursively() }
        runCatching { File(context.cacheDir, "supertonic.tar.bz2").delete() }
    }
}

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
 * V: two local Piper packs (Hindi pratham + English lessac) on the sherpa-onnx
 * 1.10.x runtime, whose VITS frontend still uses the bundled espeak-ng-data.
 * The 2.x runtime ignores espeak data entirely, so generation silently
 * produced no audio and every reply fell back to the flat Android voice
 * (owner's "feeki awaz" across all presets). Routing: Devanagari or Roman
 * Hinglish -> Hindi pack (Roman is transliterated first, since Vyom replies
 * in Roman Hinglish); other Latin text -> English pack; Bengali script ->
 * platform fallback (no local Bengali pack in this build).
 */
class SherpaTtsProvider(
    private val context: Context,
    private val fallback: TtsProvider,
    private val speed: Float = 1.0f
) : TtsProvider {
    private val executor = Executors.newSingleThreadExecutor()
    @Volatile private var player: MediaPlayer? = null
    @Volatile private var stopped = false

    private data class Pack(val lang: String, val dirName: String, val repo: String)
    private val packs: Map<String, Pack> = linkedMapOf(
        "hi" to Pack("hi", "sherpa_hi", "csukuangfj/vits-piper-hi_IN-pratham-medium"),
        "en" to Pack("en", "sherpa_en", "csukuangfj/vits-piper-en_US-lessac-medium")
    )
    private val engines = mutableMapOf<String, com.k2fsa.sherpa.onnx.OfflineTts>()
    private val silentPacks = mutableSetOf<String>()
    private val lastSamples = mutableMapOf<String, Int>()
    @Volatile private var phonemizerReady = false
    // X6 (Claude §5): playback ke peeche agla vakya synthesize — beech ka gap (150-500ms) band
    private val pregenLock = Any()
    private val pregenWavs = java.util.ArrayDeque<Pair<String, File>>()
    private val devanagari = Regex("[\u0900-\u097F]")
    private val bengaliScript = Regex("[\u0980-\u09FF]")
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var focusRequest: AudioFocusRequest? = null
    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        if (change <= AudioManager.AUDIOFOCUS_LOSS) stop()
    }

    private fun packDir(pack: Pack): File = File(context.filesDir, pack.dirName)

    private fun packReady(pack: Pack): Boolean =
        File(packDir(pack), ".complete").exists() && pack.lang !in silentPacks

    override fun status(): String {
        val parts = packs.values.map { p ->
            when {
                p.lang in silentPacks -> p.lang.uppercase() + " BROKEN (no audio)"
                packReady(p) -> p.lang.uppercase() + " ready" +
                    (lastSamples[p.lang]?.let { " ($it samples)" } ?: "")
                else -> p.lang.uppercase() + " not downloaded"
            }
        }
        return "Sherpa local: " + parts.joinToString(" \u00b7 ")
    }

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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus(focusListener)
        }
    }

    /** Download both packs on demand (settings button) and probe-speak to verify real audio. */
    fun prefetch(onDone: (String) -> Unit, onProgress: ((Int) -> Unit)? = null) {
        executor.execute {
            val msgs = mutableListOf<String>()
            var lastPct = -1
            for (pack in packs.values) {
                try {
                    // X2: overall % — Hindi pehla aadha, English dusra aadha.
                    ensurePack(pack) { pct ->
                        val overall = if (pack.lang == "hi") pct / 2 else 50 + pct / 2
                        if (overall != lastPct) { lastPct = overall; onProgress?.invoke(overall) }
                    }
                    val probe = generateSpoken(pack, probeText(pack.lang))
                    lastSamples[pack.lang] = probe.samples.size
                    if (probe.samples.isEmpty()) {
                        silentPacks += pack.lang
                        msgs += pack.lang.uppercase() + " voice produced no audio (engine incompatible)"
                    } else {
                        msgs += pack.lang.uppercase() + " voice ready"
                    }
                } catch (error: Exception) {
                    msgs += pack.lang.uppercase() + " voice failed: " + (error.message ?: "network error")
                }
            }
            val message = msgs.joinToString(". ") + ". Ab replies local voice me bolenge (offline)."
            android.os.Handler(android.os.Looper.getMainLooper()).post { onDone(message) }
        }
    }

    private fun probeText(lang: String): String = if (lang == "hi") "\u0928\u092e\u0938\u094d\u0924\u0947" else "Hello"

    /** X6: agla vakya pehle se bana kar cache me rakho. Fail ho to chup — speak() khud banayega. */
    override fun prepareAhead(text: String) {
        synchronized(pregenLock) { if (pregenWavs.any { it.first == text }) return }
        executor.execute {
            try {
                if (stopped) return@execute
                val wav = File(context.cacheDir, "vyom-sherpa-pre-" + System.nanoTime() + ".wav")
                renderToWav(text, wav)
                synchronized(pregenLock) {
                    if (stopped) { wav.delete(); return@execute }
                    pregenWavs.addLast(text to wav)
                    while (pregenWavs.size > 2) pregenWavs.removeFirst().second.delete()
                }
            } catch (_: Exception) { }
        }
    }

    override fun speak(text: String, onComplete: () -> Unit, onError: (String) -> Unit) {
        val routed = route(text)
        if (routed == null) { fallback.speak(text, onComplete, onError); return }
        val lang = routed.first
        val spoken = routed.second
        val pack = packs.getValue(lang)
        stopped = false
        executor.execute {
            try {
                // X6: pehle se banaya wav mile to turant bajao (generation gap khatm)
                val readyWav = synchronized(pregenLock) {
                    val hit = pregenWavs.firstOrNull { it.first == text }
                    if (hit != null) pregenWavs.remove(hit)
                    hit?.second
                }
                if (readyWav != null) {
                    if (stopped) { readyWav.delete(); return@execute }
                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                        if (stopped) { readyWav.delete(); return@post }
                        playWav(readyWav, text, onComplete, onError)
                    }
                    return@execute
                }
                ensurePack(pack)
                val wav = File(context.cacheDir, "vyom-sherpa-" + System.nanoTime() + ".wav")
                // X7: mishrit script (Devanagari + Latin) hisso me bolo — naam saaf uchcharenge
                renderToWav(text, wav)
                if (stopped) { wav.delete(); return@execute }
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    if (stopped) { wav.delete(); return@post }
                    playWav(wav, text, onComplete, onError)
                }
            } catch (error: Exception) {
                silentPacks += lang
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    if (!stopped) fallback.speak(text, onComplete) {
                        onError("Sherpa $lang failed (" + error.message + "); fallback: " + it)
                    }
                }
            }
        }
    }

    /** X7: text ko script-runs me toto — Devanagari hissa Hindi awaaz se, Latin hissa English awaaz se.
     *  Ek hi pack par poora mishrit vakya bolne se English naamo ka uchharan bigadta tha. */
    private fun scriptRuns(text: String): List<Pair<String, String>> {
        val runs = mutableListOf<Pair<String, String>>()
        val cur = StringBuilder()
        var curLang: String? = null
        fun flush() {
            if (cur.isNotBlank()) runs.add((curLang ?: "en") to cur.toString().trim())
            cur.setLength(0)
        }
        for (ch in text) {
            val lang = when {
                ch.code in 0x0900..0x097F -> "hi"
                ch.isLetter() -> "en"
                else -> curLang
            }
            if (curLang != null && lang != null && lang != curLang) flush()
            if (lang != null) curLang = lang
            cur.append(ch)
        }
        flush()
        return runs
    }

    private fun parseWav(bytes: ByteArray): Pair<ByteArray, ByteArray>? {
        if (bytes.size < 44) return null
        val dataTag = bytes.copyOfRange(36, 40)
        if (!dataTag.contentEquals(byteArrayOf(100, 97, 116, 97))) return null // "data"
        return bytes.copyOfRange(0, 44) to bytes.copyOfRange(44, bytes.size)
    }

    private fun renderSingle(text: String, out: File): Int {
        val routed = route(text) ?: throw IllegalStateException("Sherpa: no pack route")
        val audio = generateSpoken(packs.getValue(routed.first), routed.second.take(1000))
        if (audio.samples.isEmpty()) throw IllegalStateException("Sherpa " + routed.first + " produced no audio")
        lastSamples[routed.first] = audio.samples.size
        if (!audio.save(out.absolutePath)) throw IllegalStateException("WAV save failed")
        return audio.samples.size
    }

    /** X7: mishrit text = har hissa apne pack se, WAV jod kar ek file. Fail ho to single-pack rasta. */
    private fun renderToWav(text: String, out: File): Int {
        val runs = scriptRuns(text)
        if (runs.size <= 1) return renderSingle(text, out)
        try {
            val pieces = mutableListOf<ByteArray>()
            var header: ByteArray? = null
            var total = 0
            for ((lang, runText) in runs) {
                val pack = packs.getValue(lang)
                ensurePack(pack)
                val audio = generateSpoken(pack, runText.take(1000))
                if (audio.samples.isEmpty()) throw IllegalStateException("empty run")
                lastSamples[lang] = audio.samples.size
                total += audio.samples.size
                val tmp = File(context.cacheDir, "vyom-sherpa-run-" + System.nanoTime() + ".wav")
                try {
                    if (!audio.save(tmp.absolutePath)) throw IllegalStateException("run WAV save failed")
                    val parsed = parseWav(tmp.readBytes()) ?: throw IllegalStateException("run WAV parse failed")
                    val h = header
                    if (h == null) header = parsed.first
                    else if (!parsed.first.contentEquals(h)) throw IllegalStateException("run WAV format mismatch")
                    pieces.add(parsed.second)
                } finally { tmp.delete() }
            }
            val data = pieces.fold(ByteArray(0)) { acc, p -> acc + p }
            val head = header!!.copyOf()
            fun putLe(off: Int, v: Int) {
                head[off] = (v and 0xFF).toByte()
                head[off + 1] = ((v shr 8) and 0xFF).toByte()
                head[off + 2] = ((v shr 16) and 0xFF).toByte()
                head[off + 3] = ((v shr 24) and 0xFF).toByte()
            }
            putLe(4, 36 + data.size)
            putLe(40, data.size)
            out.outputStream().use { it.write(head); it.write(data) }
            return total
        } catch (e: Exception) {
            return renderSingle(text, out)
        }
    }

    /** (packLang, textToSpeak) or null for the platform fallback voice. */
    private fun route(text: String): Pair<String, String>? = when {
        devanagari.containsMatchIn(text) -> "hi" to text
        bengaliScript.containsMatchIn(text) -> null
        RomanHindi.isHinglish(text) -> "hi" to RomanHindi.toDevanagari(text)
        else -> "en" to text
    }

    private fun engineFor(pack: Pack): com.k2fsa.sherpa.onnx.OfflineTts =
        engines.getOrPut(pack.lang) { createEngine(pack) }

    private fun createEngine(pack: Pack): com.k2fsa.sherpa.onnx.OfflineTts {
        val dir = packDir(pack)
        val lines = File(dir, ".complete").readText().trim().lines()
        require(lines.size >= 2) { "Sherpa model marker incomplete" }
        val onnx = File(dir, lines[0])
        val tokens = File(dir, lines[1])
        // X1: sherpa-onnx v2.x removed espeak/piper-phonemize from its native code, so
        // dataDir does nothing there. Text is phonemized by the piper-phonemize AAR
        // (see generateSpoken) and passed as phonemeCodepoints — the same pattern
        // sherpa's own SherpaOnnxTtsEngine app uses with v2.0.4.
        val config = com.k2fsa.sherpa.onnx.OfflineTtsConfig(
            model = com.k2fsa.sherpa.onnx.OfflineTtsModelConfig(
                vits = com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig(
                    model = onnx.absolutePath,
                    tokens = tokens.absolutePath
                ),
                numThreads = 2
            )
        )
        return com.k2fsa.sherpa.onnx.OfflineTts(config = config)
    }

    /** X1: piper-phonemize ships its own espeak-ng data inside the AAR; init once with the app context. */
    private fun ensurePhonemizer() {
        if (phonemizerReady) return
        synchronized(this) {
            if (!phonemizerReady) {
                piperPhonemizeInitialize(context)
                phonemizerReady = true
            }
        }
    }

    /** X1: phonemize outside sherpa-onnx, then generate from phoneme codepoints (the v2.x way). */
    private fun generateSpoken(pack: Pack, text: String): com.k2fsa.sherpa.onnx.GeneratedAudio {
        ensurePhonemizer()
        val voice = if (pack.lang == "hi") "hi" else "en-us"
        val result = piperPhonemizeText(text, voice)
            ?: throw IllegalStateException("Phonemize failed for " + pack.lang)
        val codepoints = try {
            Array(result.numSentences) { i -> result.getPhonemes(i) }
        } finally {
            result.close()
        }
        val cfg = com.k2fsa.sherpa.onnx.GenerationConfig(sid = 0, speed = speed)
        cfg.phonemeCodepoints = codepoints
        return engineFor(pack).generateWithConfig("", cfg)
    }

    /** One-shot fetch of a sherpa-packaged piper voice (HF tree API + resolve URLs, SHA/size gated). */
    private fun ensurePack(pack: Pack, onProgress: ((Int) -> Unit)? = null) {
        val dir = packDir(pack)
        dir.mkdirs()
        val marker = File(dir, ".complete")
        if (marker.exists()) return
        val baseApi = "https://huggingface.co/api/models/${pack.repo}/tree/main?recursive=1"
        val tree = JSONArray(getUrl(baseApi))
        data class Ent(val rel: String, val size: Long, val oid: String)
        val entries = mutableListOf<Ent>()
        for (i in 0 until tree.length()) {
            val entry = tree.getJSONObject(i)
            if (entry.optString("type") != "file") continue
            val rel = entry.optString("path")
            if (rel.isBlank() || rel.contains("..")) continue
            // X2: espeak-ng-data skip — runtime use nahi karta (piper-phonemize AAR andar hai).
            if (rel.startsWith("espeak-ng-data/")) continue
            if (rel.startsWith(".git") || rel == "MODEL_CARD" || rel.endsWith(".md") || rel.endsWith(".py") || rel.endsWith(".sh") || rel.endsWith(".onnx.json")) continue
            entries.add(Ent(rel, entry.optLong("size", -1L), entry.optJSONObject("lfs")?.optString("oid").orEmpty()))
        }
        var packTotal = 0L
        for (e in entries) {
            if (e.size <= 0) continue
            val dest = File(dir, e.rel)
            if (!dest.exists() || dest.length() != e.size) packTotal += e.size
        }
        var packDone = 0L
        var onnxRel: String? = null
        var onnxSize = -1L
        var tokensRel: String? = null
        for (e in entries) {
            val rel = e.rel
            val dest = File(dir, rel)
            dest.parentFile?.mkdirs()
            if (!dest.exists() || (e.size > 0 && dest.length() != e.size)) {
                val tmp = File(dest.parentFile, dest.name + ".part")
                download("https://huggingface.co/" + pack.repo + "/resolve/main/" + rel, tmp) { fileDone, _ ->
                    if (onProgress != null && packTotal > 0) {
                        onProgress(((packDone + fileDone) * 100 / packTotal).toInt().coerceIn(0, 100))
                    }
                }
                if (e.size > 0 && tmp.length() != e.size) {
                    tmp.delete()
                    throw IllegalStateException("Size mismatch for " + rel)
                }
                if (e.oid.isNotBlank() && e.oid.length == 64) {
                    val actual = sha256Hex(tmp)
                    if (!actual.equals(e.oid, ignoreCase = true)) {
                        tmp.delete()
                        throw IllegalStateException("SHA-256 mismatch for " + rel)
                    }
                }
                if (dest.exists()) dest.delete()
                if (!tmp.renameTo(dest)) throw IllegalStateException("Could not move " + rel)
                packDone += e.size.coerceAtLeast(0)
                if (onProgress != null && packTotal > 0) {
                    onProgress(((packDone * 100) / packTotal).toInt().coerceIn(0, 100))
                }
            }
            if (rel.endsWith(".onnx") && e.size > onnxSize) {
                onnxRel = rel
                onnxSize = e.size
            }
            if (rel.endsWith("tokens.txt") && tokensRel == null) tokensRel = rel
        }
        val onnx = onnxRel ?: throw IllegalStateException("No .onnx in piper tree")
        val tokens = tokensRel ?: throw IllegalStateException("No tokens.txt in piper tree")
        marker.writeText(onnx + "\n" + tokens + "\nespeak-ng-data")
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
                setOnErrorListener { _, _, _ ->
                    player?.release(); player = null; wav.delete(); abandonAudioFocus()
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

    private fun download(url: String, dest: File, onProgress: ((Long, Long) -> Unit)? = null) {
        var lastError: Exception? = null
        for (attempt in 1..3) {
            try {
                // X2: .part resume (Range) + byte progress. Fail par .part rakha rehta hai.
                val resumeFrom = if (dest.exists()) dest.length() else 0L
                val connection = URL(url).openConnection() as HttpURLConnection
                connection.connectTimeout = 15000
                connection.readTimeout = 120000
                if (resumeFrom > 0) connection.setRequestProperty("Range", "bytes=" + resumeFrom + "-")
                try {
                    val code = connection.responseCode
                    if (code == 416 && resumeFrom > 0) return
                    if (code !in 200..299) throw IllegalStateException("HF download HTTP " + code)
                    val append = code == 206 && resumeFrom > 0
                    val remaining = connection.contentLengthLong
                    val total = if (append) resumeFrom + remaining else remaining
                    var done = if (append) resumeFrom else 0L
                    connection.inputStream.use { input ->
                        java.io.FileOutputStream(dest, append).buffered().use { output ->
                            val buf = ByteArray(16384)
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                output.write(buf, 0, n)
                                done += n
                                onProgress?.invoke(done, total)
                            }
                        }
                    }
                } finally {
                    connection.disconnect()
                }
                return
            } catch (e: Exception) {
                lastError = e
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
        synchronized(pregenLock) { while (pregenWavs.isNotEmpty()) pregenWavs.removeFirst().second.delete() }
        executor.execute {
            try { player?.release() } catch (_: Exception) {}
            player = null
            abandonAudioFocus()
        }
        fallback.stop()
    }
}
