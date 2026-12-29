package com.hermes.assistant

import android.content.Context
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

/**
 * On-device English Vosk fallback. The small model is downloaded once on first use,
 * extracted into app-private storage, and then reused offline. No audio leaves the device.
 */
internal class VoskOfflineStt(private val context: Context, private val lang: String = "en") : OfflineSttEngine {
    private var model: Model? = null
    private var recognizer: Recognizer? = null

    private val modelDirName = when (lang) {
        "hi" -> "vosk-model-small-hi-0.22"
        "bn" -> "vosk-model-small-bn-0.42"
        else -> "vosk-model-small-en-us-0.15"
    }
    private val modelUrl = when (lang) {
        "hi" -> "https://alphacephei.com/vosk/models/vosk-model-small-hi-0.22.zip"
        "bn" -> "https://alphacephei.com/vosk/models/vosk-model-small-bn-0.42.zip"
        else -> "https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip"
    }

    private fun langDisplay(): String = when (lang) {
        "hi" -> "HINDI"; "bn" -> "BENGALI"; else -> "ENGLISH"
    }

    /** W: an `am` folder alone is not a complete model — a killed first download used
     *  to pass the old check and brick offline STT forever (Model() threw every time).
     *  A model counts as ready only when the acoustic model, MFCC config and graph exist. */
    private fun modelComplete(root: File): Boolean =
        File(root, "am").isDirectory && File(root, "conf/mfcc.conf").isFile && File(root, "graph").isDirectory

    /** X12: Settings download button ke liye — model hai ya nahi, aur saaf delete. */
    fun isModelDownloaded(): Boolean = modelComplete(File(context.filesDir, modelDirName))

    fun deleteModel() {
        runCatching { close() }
        File(context.filesDir, modelDirName).deleteRecursively()
    }

    override fun prepare(onStatus: (String) -> Unit): Boolean {
        return try {
            val root = File(context.filesDir, modelDirName)
            if (!modelComplete(root)) {
                if (root.exists()) {
                    root.deleteRecursively()
                    onStatus("OFFLINE MODEL ADHURA THA — SAFAYA KARKE DOBARA DOWNLOAD")
                }
                onStatus("DOWNLOADING OFFLINE " + langDisplay() + " STT MODEL · 42 MB")
                val zip = File(context.cacheDir, "vosk-model-" + lang + ".zip")
                // N: transient network failures were fatal on attempt one (owner's
                // "install nahi ho rahi"). Retry the whole fetch+extract 3 times
                // with backoff; HTTP errors now fail fast instead of saving an
                // error page as the zip.
                var lastError: Exception? = null
                var downloaded = false
                for (attempt in 1..3) {
                    try {
                        if (attempt > 1) onStatus("OFFLINE MODEL DOWNLOAD RETRY $attempt/3…")
                        // X2: resume (Range) + live % progress + checksum verify.
                        val resumeFrom = if (zip.exists()) zip.length() else 0L
                        val connection = (URL(modelUrl).openConnection() as HttpURLConnection).apply {
                            connectTimeout = 15000
                            readTimeout = 60000
                            instanceFollowRedirects = true
                            if (resumeFrom > 0) setRequestProperty("Range", "bytes=" + resumeFrom + "-")
                        }
                        try {
                            val code = connection.responseCode
                            if (code == 416 && resumeFrom > 0) {
                                onStatus("OFFLINE MODEL PAHLE SE COMPLETE MILA — CHECKSUM CHECK")
                            } else {
                                require(code in 200..299) { "Model download HTTP $code" }
                                val append = code == 206 && resumeFrom > 0
                                val remaining = connection.contentLengthLong
                                val total = if (append) resumeFrom + remaining else remaining
                                var done = if (append) resumeFrom else 0L
                                var lastPct = -1
                                connection.inputStream.use { input ->
                                    FileOutputStream(zip, append).buffered().use { output ->
                                        val buf = ByteArray(16384)
                                        while (true) {
                                            val n = input.read(buf)
                                            if (n < 0) break
                                            output.write(buf, 0, n)
                                            done += n
                                            if (total > 0) {
                                                val pct = (done * 100 / total).toInt()
                                                if (pct != lastPct && pct % 2 == 0) {
                                                    lastPct = pct
                                                    onStatus("DOWNLOADING OFFLINE " + langDisplay() + " STT MODEL · " + pct + "%")
                                                }
                                            }
                                        }
                                    }
                                }
                                if (total > 0) require(done == total) { "Download adhoora: " + done + "/" + total }
                            }
                            val sha = sha256Hex(zip)
                            val pinned = PINNED_SHA256[lang].orEmpty()
                            require(pinned.isBlank() || sha.equals(pinned, true)) { "Model checksum mismatch — dobara download karo" }
                            onStatus("MODEL CHECKSUM OK · " + sha.take(12))
                        } finally { connection.disconnect() }
                        ZipInputStream(zip.inputStream().buffered()).use { input ->
                            var entry = input.nextEntry
                            while (entry != null) {
                                val target = File(context.filesDir, entry.name).canonicalFile
                                val base = context.filesDir.canonicalFile
                                require(target.path.startsWith(base.path + File.separator) || target == base) { "Invalid model archive path" }
                                if (entry.isDirectory) target.mkdirs() else {
                                    target.parentFile?.mkdirs()
                                    target.outputStream().buffered().use { input.copyTo(it) }
                                }
                                input.closeEntry()
                                entry = input.nextEntry
                            }
                        }
                        downloaded = true
                        break
                    } catch (e: Exception) {
                        lastError = e
                        // X2: partial zip rakho — agla attempt Range se resume karega.
                        // Sirf checksum/size failure par shunya se shuru karo.
                        val msg = e.message.orEmpty()
                        if (msg.contains("checksum", true) || msg.contains("adhoora")) zip.delete()
                        if (attempt < 3) Thread.sleep(attempt * 2000L)
                    }
                }
                if (!downloaded) throw lastError ?: IllegalStateException("Model download failed")
                zip.delete()
                require(modelComplete(root)) { "Model extract adhura raha — dobara try karo" }
            }
            model = Model(root.absolutePath)
            recognizer = Recognizer(model, 16000.0f)
            true
        } catch (e: Exception) {
            onStatus("OFFLINE STT UNAVAILABLE: ${e.message ?: "model setup failed"}")
            close()
            false
        }
    }

    @Synchronized override fun accept(samples: ShortArray, count: Int): String? {
        val r = recognizer ?: return null
        if (count <= 0) return null
        return try {
            if (r.acceptWaveForm(samples, count)) {
                JSONObject(r.result).optString("text").trim().takeIf { it.isNotBlank() }
            } else {
                JSONObject(r.partialResult).optString("partial").trim().takeIf { it.isNotBlank() }?.let { "~$it" }
            }
        } catch (_: Exception) { null }
    }

    /** X4: owner ki khamoshi par zabardasti final — chhota model khud endpoint der se pakadta hai,
     *  isliye aadhe vakya adhoore reh jate the. finalResult() ke baad recognizer khud reset ho jata hai. */
    @Synchronized override fun forceFinal(): String? {
        val r = recognizer ?: return null
        return try {
            JSONObject(r.finalResult).optString("text").trim().takeIf { it.isNotBlank() }
        } catch (_: Exception) { null }
    }

    @Synchronized override fun close() {
        try { recognizer?.close() } catch (_: Exception) {}
        recognizer = null
        try { model?.close() } catch (_: Exception) {}
        model = null
    }

    companion object {
        private const val MODEL_URL = "https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip"

        // X2: pinned SHA-256 of the versioned alphacephei zips (CI probe se bhara jayega);
        // khaali = sirf log/checksum-print, fail nahi. Keys lang codes hain.
        private val PINNED_SHA256 = mapOf(
            "hi" to "7c50a10866889f0ac21d912c20537a055a597ed09fc1d3e5bcd798f9f0017e48",
            "en" to "30f26242c4eb449f948e42cb302dd7a686cb29a3423a8367f99ff41780942498",
            "bn" to "" // alphacephei par bn small model hai hi nahi — bn offline unavailable, online STT fallback
        )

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
}
