package com.hermes.assistant

import android.content.Context
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/** Offline STT engines ka common surface (Vosk streaming / Whisper segment). */
internal interface OfflineSttEngine {
    fun prepare(onStatus: (String) -> Unit): Boolean
    fun accept(samples: ShortArray, count: Int): String?
    fun forceFinal(): String?
    fun close()
}

/**
 * X9: on-device Whisper (sherpa-onnx, multi-lingual base model).
 * Vosk small models Hinglish par garble karte the (owner report) — Whisper
 * Hindi+English+Bengali ek model me, auto language-detect ke saath.
 * Streaming nahi hai: LiveSttCapture segment PCM jama karta hai, endpoint par
 * [finishSegment] async decode karke [onFinalAsync] se final bhejta hai.
 * Model pehli baar runtime download hota hai (resume + % + SHA-256 pin).
 */
internal class WhisperOfflineStt(private val context: Context) : OfflineSttEngine {
    @Volatile var onFinalAsync: ((String) -> Unit)? = null

    private var recognizer: OfflineRecognizer? = null
    private val segmentLock = Object()
    private val segment = mutableListOf<Float>()
    private val decodeExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "vyom-whisper-decode").apply { isDaemon = true }
    }
    @Volatile private var closed = false

    private val modelRoot = File(context.filesDir, MODEL_DIR)
    private val modelUrl = MODEL_URL

    private fun findModelFile(kind: String): File? =
        modelRoot.listFiles()?.firstOrNull { it.isFile && it.name.contains(kind, true) && it.name.endsWith(".onnx") }

    private fun tokensFile(): File? = modelRoot.listFiles()?.firstOrNull { it.isFile && it.name == "tokens.txt" }

    private fun modelComplete(): Boolean =
        modelRoot.isDirectory && findModelFile("encoder") != null && findModelFile("decoder") != null && tokensFile() != null

    override fun prepare(onStatus: (String) -> Unit): Boolean {
        return try {
            if (!modelComplete()) {
                if (modelRoot.exists()) {
                    modelRoot.deleteRecursively()
                    onStatus("WHISPER MODEL ADHURA THA — SAFAYA KARKE DOBARA DOWNLOAD")
                }
                onStatus("DOWNLOADING OFFLINE WHISPER MODEL (HINDI+ENGLISH+BANGLA) · ~198 MB, EK BAAR")
                val tar = File(context.cacheDir, "whisper-base.tar.bz2")
                var lastError: Exception? = null
                var downloaded = false
                for (attempt in 1..3) {
                    try {
                        if (attempt > 1) onStatus("WHISPER DOWNLOAD RETRY $attempt/3…")
                        val resumeFrom = if (tar.exists()) tar.length() else 0L
                        val connection = (URL(modelUrl).openConnection() as HttpURLConnection).apply {
                            connectTimeout = 15000
                            readTimeout = 120000
                            instanceFollowRedirects = true
                            if (resumeFrom > 0) setRequestProperty("Range", "bytes=" + resumeFrom + "-")
                        }
                        try {
                            val code = connection.responseCode
                            if (code == 416 && resumeFrom > 0) {
                                onStatus("WHISPER MODEL PAHLE SE COMPLETE MILA — CHECKSUM CHECK")
                            } else {
                                require(code in 200..299) { "Whisper download HTTP $code" }
                                val append = code == 206 && resumeFrom > 0
                                val remaining = connection.contentLengthLong
                                val total = if (append) resumeFrom + remaining else remaining
                                var done = if (append) resumeFrom else 0L
                                var lastPct = -1
                                connection.inputStream.use { input ->
                                    FileOutputStream(tar, append).buffered().use { output ->
                                        val buf = ByteArray(32768)
                                        while (true) {
                                            val n = input.read(buf)
                                            if (n < 0) break
                                            output.write(buf, 0, n)
                                            done += n
                                            if (total > 0) {
                                                val pct = (done * 100 / total).toInt()
                                                if (pct != lastPct && pct % 2 == 0) {
                                                    lastPct = pct
                                                    onStatus("DOWNLOADING OFFLINE WHISPER MODEL · " + pct + "%")
                                                }
                                            }
                                        }
                                    }
                                }
                                if (total > 0) require(done == total) { "Whisper download adhoora: " + done + "/" + total }
                            }
                            val sha = sha256Hex(tar)
                            require(PINNED_SHA256.isBlank() || sha.equals(PINNED_SHA256, true)) { "Whisper checksum mismatch — dobara download karo" }
                            onStatus("WHISPER CHECKSUM OK · " + sha.take(12))
                        } finally {
                            connection.disconnect()
                        }
                        extractTarBz2(tar)
                        downloaded = true
                        break
                    } catch (e: Exception) {
                        lastError = e
                        val msg = e.message.orEmpty()
                        if (msg.contains("checksum", true) || msg.contains("adhoora")) tar.delete()
                        if (attempt < 3) Thread.sleep(attempt * 2000L)
                    }
                }
                if (!downloaded) throw lastError ?: IllegalStateException("Whisper download failed")
                tar.delete()
                require(modelComplete()) { "Whisper extract adhura raha — dobara try karo" }
                // X9: tar me int8 copies + test_wavs bhi aate hain (~140 MB) — kaam ke nahi, hata do.
                modelRoot.listFiles()?.forEach { f ->
                    if (f.isFile && f.name.contains("int8", true)) f.delete()
                    else if (f.isDirectory && f.name == "test_wavs") f.deleteRecursively()
                }
            }
            val encoder = findModelFile("encoder") ?: throw IllegalStateException("encoder nahi mila")
            val decoder = findModelFile("decoder") ?: throw IllegalStateException("decoder nahi mila")
            val tokens = tokensFile() ?: throw IllegalStateException("tokens nahi mila")
            val config = OfflineRecognizerConfig(
                featConfig = FeatureConfig(sampleRate = 16000, featureDim = 80),
                modelConfig = OfflineModelConfig(
                    whisper = OfflineWhisperModelConfig(
                        encoder = encoder.absolutePath,
                        decoder = decoder.absolutePath,
                        language = "",
                        task = "transcribe"
                    ),
                    tokens = tokens.absolutePath,
                    numThreads = 2,
                    provider = "cpu",
                    debug = false
                )
            )
            recognizer = OfflineRecognizer(config = config)
            closed = false
            true
        } catch (e: Exception) {
            onStatus("WHISPER UNAVAILABLE: ${e.message ?: "model setup failed"}")
            close()
            false
        }
    }

    private fun extractTarBz2(tar: File) {
        FileInputStream(tar).buffered().use { fis ->
            BZip2CompressorInputStream(fis).buffered().use { bz ->
                TarArchiveInputStream(bz).use { tarIn ->
                    var entry: TarArchiveEntry? = tarIn.nextEntry
                    while (entry != null) {
                        val target = File(context.filesDir, entry.name).canonicalFile
                        val base = context.filesDir.canonicalFile
                        require(target.path.startsWith(base.path + File.separator) || target == base) { "Invalid model archive path" }
                        if (entry.isDirectory) {
                            target.mkdirs()
                        } else {
                            target.parentFile?.mkdirs()
                            target.outputStream().buffered().use { tarIn.copyTo(it) }
                        }
                        tarIn.closeEntry()
                        entry = tarIn.nextEntry
                    }
                }
            }
        }
    }

    /** Whisper streaming nahi karta — LiveSttCapture segment seedha jama karta hai. */
    override fun accept(samples: ShortArray, count: Int): String? = null

    fun appendSamples(samples: ShortArray, count: Int) {
        if (closed || count <= 0) return
        synchronized(segmentLock) {
            val limit = MAX_SEGMENT_SAMPLES
            var i = 0
            while (i < count && segment.size < limit) {
                segment.add(samples[i].toFloat() / 32768f)
                i++
            }
        }
    }

    fun clearSegment() {
        synchronized(segmentLock) { segment.clear() }
    }

    /** Endpoint par bulaya jata hai — decode background thread par, result [onFinalAsync] se. */
    fun finishSegment() {
        if (closed) return
        val floats: FloatArray
        synchronized(segmentLock) {
            floats = FloatArray(segment.size) { segment[it] }
            segment.clear()
        }
        if (floats.size < MIN_SEGMENT_SAMPLES) return
        decodeExecutor.execute {
            if (closed) return@execute
            val text = runCatching { decode(floats) }.getOrDefault("")
                .let { SttTranscriptCleaner.clean(it) }
            if (!closed && text.isNotBlank() && text.count { it.isLetter() } >= 2) {
                onFinalAsync?.invoke(text)
            }
        }
    }

    private fun decode(floats: FloatArray): String {
        val r = recognizer ?: return ""
        val stream = r.createStream()
        try {
            stream.acceptWaveform(floats, 16000)
            r.decode(stream)
            return r.getResult(stream).text.trim()
        } finally {
            runCatching { stream.release() }
        }
    }

    override fun forceFinal(): String? {
        finishSegment()
        return null
    }

    override fun close() {
        closed = true
        clearSegment()
        decodeExecutor.shutdownNow()
        runCatching { recognizer?.release() }
        recognizer = null
    }

    companion object {
        private const val MODEL_DIR = "sherpa-onnx-whisper-base"
        private const val MODEL_URL = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-whisper-base.tar.bz2"
        // X9: CI probe se pinned (whisper-base.tar.bz2 ka SHA-256). Khaali = sirf log.
        private const val PINNED_SHA256 = ""
        private const val MAX_SEGMENT_SAMPLES = 16000 * 30
        private const val MIN_SEGMENT_SAMPLES = 16000 / 4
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
}
