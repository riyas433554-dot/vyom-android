package com.hermes.assistant

import android.content.Context
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

/**
 * On-device English Vosk fallback. The small model is downloaded once on first use,
 * extracted into app-private storage, and then reused offline. No audio leaves the device.
 */
internal class VoskOfflineStt(private val context: Context, private val lang: String = "en") : AutoCloseable {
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

    fun prepare(onStatus: (String) -> Unit): Boolean {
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
                        val connection = (URL(modelUrl).openConnection() as HttpURLConnection).apply {
                            connectTimeout = 15000
                            readTimeout = 60000
                            instanceFollowRedirects = true
                        }
                        try {
                            val code = connection.responseCode
                            require(code in 200..299) { "Model download HTTP $code" }
                            connection.inputStream.use { input -> zip.outputStream().use { input.copyTo(it) } }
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
                        zip.delete()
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

    @Synchronized fun accept(samples: ShortArray, count: Int): String? {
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

    @Synchronized override fun close() {
        try { recognizer?.close() } catch (_: Exception) {}
        recognizer = null
        try { model?.close() } catch (_: Exception) {}
        model = null
    }

    companion object {
        private const val MODEL_URL = "https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip"
    }
}
