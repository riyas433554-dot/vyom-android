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
        val fullText = text.trim()
        if (fullText.isBlank()) { onComplete(); return }
        speakChunk(fullText, 0, onComplete, onError)
    }

    // X19: Android TTS engine init hone me time leta hai — pehle speak turant fail ho jata tha
    // ("Android TTS unavailable") aur owner ko hamesha VOICE ERROR dikhta tha. Ab 3 sec tak har 300ms retry.
    private fun speakChunk(fullText: String, attempt: Int, onComplete: () -> Unit, onError: (String) -> Unit) {
        val tts = engine
        if (tts == null) {
            if (attempt < 10) android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ speakChunk(fullText, attempt + 1, onComplete, onError) }, 300L)
            else onError("Android TTS unavailable")
            return
        }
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
                if (remaining.isNotBlank()) speakChunk(remaining, 0, onComplete, onError) else onComplete()
            }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) { onError("Android TTS failed") }
            override fun onError(utteranceId: String?, errorCode: Int) { onError("Android TTS failed ($errorCode)") }
        })
        val result = tts.speak(chunk, TextToSpeech.QUEUE_FLUSH, null, "vyom-" + System.nanoTime())
        if (result == TextToSpeech.ERROR) {
            if (attempt < 10) android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ speakChunk(fullText, attempt + 1, onComplete, onError) }, 300L)
            else onError("Android TTS failed")
        }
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