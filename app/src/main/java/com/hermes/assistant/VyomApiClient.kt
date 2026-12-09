package com.hermes.assistant

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal interface VyomSessionStore {
    fun put(name: String, value: String)
    fun get(name: String): String?
    fun clear(name: String)
}

internal class VyomSecureStore(context: Context) : VyomSessionStore {
    private val prefs = context.getSharedPreferences("vyom_secure", Context.MODE_PRIVATE)
    private val alias = "vyom_session_key"

    private fun key(): SecretKey {
        val store = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = store.getKey(alias, null) as? SecretKey
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true).build())
        return generator.generateKey()
    }

    override fun put(name: String, value: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        prefs.edit().putString(name, Base64.encodeToString(cipher.iv + encrypted, Base64.NO_WRAP)).apply()
    }

    override fun get(name: String): String? {
        val packed = prefs.getString(name, null) ?: return null
        return try {
            val bytes = Base64.decode(packed, Base64.NO_WRAP)
            if (bytes.size < 13) return null
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
            String(cipher.doFinal(bytes.copyOfRange(12, bytes.size)), Charsets.UTF_8)
        } catch (_: Exception) {
            prefs.edit().remove(name).apply()
            null
        }
    }

    override fun clear(name: String) { prefs.edit().remove(name).apply() }
}

internal class AutopolisTaskAlreadyDelegatedException(val delegatedTaskId: String) :
    IllegalStateException("Autopolis task already delegated")

internal class VyomApiClient internal constructor(
    private val store: VyomSessionStore,
    private val baseUrl: String
) {
    constructor(context: Context) : this(
        VyomSecureStore(context.applicationContext),
        BuildConfig.HERMES_BASE_URL
    )

    class TaskApiException(val statusCode: Int) : Exception("Tasks API error ($statusCode)")
    class HttpStatusException(val statusCode: Int) : Exception("Hermes API error ($statusCode)")

    fun hasPairingCode(): Boolean = !store.get("pairing_code").isNullOrBlank()

    fun reconnect(): String {
        // Do not re-pair or call a session-validation endpoint at startup.
        // Reuse the saved bearer; the normal chat request handles a real 401.
        return store.get("access_token")
            ?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Session expired. Pair Vyom again.")
    }

    fun pair(pairingCode: String): String {
        val response = request("/api/android/session", JSONObject().put("pairingCode", pairingCode).put("deviceName", "Vyom Android"), null)
        val token = response.optString("accessToken")
        if (token.isBlank()) throw IllegalStateException("Server did not return a session token")
        store.put("pairing_code", pairingCode)
        store.put("access_token", token)
        return token
    }

    fun chat(message: String, rawMessageFallback: String? = null): String {
        val token = store.get("access_token")
            ?.takeIf { it.isNotBlank() }
            ?: throw SessionExpiredException()
        return try {
            try {
                request("/api/android/chat", JSONObject().put("message", message), token)
                    .optString("reply", "No reply received")
            } catch (error: HttpStatusException) {
                val raw = rawMessageFallback.orEmpty()
                if (!ChatContextPolicy.shouldRetryWithRaw(error.statusCode, message, raw)) throw error
                request("/api/android/chat", JSONObject().put("message", raw), token)
                    .optString("reply", "No reply received")
            }
        } catch (_: UnauthorizedSessionException) {
            throw SessionExpiredException()
        }
    }

    class SessionExpiredException : Exception("Session expired. Pair Vyom again.")

    fun listAutopolisTasks(): List<JSONObject> {
        val response = request(AUTOPOLIS_TASKS_PATH, JSONObject(), taskToken(), "GET")
        val tasks = response.optJSONArray("tasks")
            ?: throw IllegalStateException("Invalid Autopolis backlog response")
        return (0 until tasks.length()).mapNotNull { tasks.optJSONObject(it) }
    }

    @Synchronized
    fun delegateAutopolisTask(sourceTask: JSONObject): JSONObject {
        val sourceId = sourceTask.optString("id").trim()
        val existing = delegatedAutopolisTaskId(sourceId)
        if (existing != null) throw AutopolisTaskAlreadyDelegatedException(existing)
        val delegation = VyomAutopolisTaskPolicy.delegationRequest(sourceTask)
        val body = JSONObject()
            .put("title", delegation.title)
            .put("description", delegation.description)
            .put("priority", delegation.priority)
            .put("deliverable_type", delegation.deliverableType)
        val response = request(AUTOPOLIS_TASKS_PATH, body, taskToken(), "POST")
        val created = response.optJSONObject("task")
            ?: throw IllegalStateException("Autopolis bridge returned no created task")
        val createdId = created.optString("id").trim()
        require(createdId.isNotBlank()) { "Autopolis bridge returned a task without an ID" }
        val mappings = readDelegatedAutopolisTaskMappings()
        mappings.put(sourceId, createdId)
        store.put(DELEGATED_AUTOPOLIS_TASKS_KEY, mappings.toString())
        return created
    }

    fun delegatedAutopolisTaskId(sourceTaskId: String): String? {
        if (!VyomAutopolisTaskPolicy.isValidSourceId(sourceTaskId)) return null
        return readDelegatedAutopolisTaskMappings().optString(sourceTaskId).takeIf { it.isNotBlank() }
    }

    private fun readDelegatedAutopolisTaskMappings(): JSONObject =
        runCatching { JSONObject(store.get(DELEGATED_AUTOPOLIS_TASKS_KEY).orEmpty()) }
            .getOrElse { JSONObject() }

    fun createTask(prompt: String): JSONObject {
        val body = JSONObject().put("prompt", prompt).put("clientRequestId", UUID.randomUUID().toString())
        val task = request("/api/v1/tasks", body, taskToken(), "POST").optJSONObject("task")
            ?: throw IllegalStateException("Invalid task response")
        val id = task.optString("id")
        if (id.isBlank()) throw IllegalStateException("Task response did not contain an id")
        val ids = savedTaskIds().toMutableSet()
        ids.add(id)
        store.put(TASK_IDS_KEY, JSONArray(ids.toList()).toString())
        return task
    }

    fun getTask(id: String): JSONObject {
        if (!TASK_ID_RE.matches(id)) throw IllegalArgumentException("Invalid task id")
        return request("/api/v1/tasks/$id", JSONObject(), taskToken(), "GET").optJSONObject("task")
            ?: throw IllegalStateException("Invalid task status response")
    }

    fun cancelTask(id: String): JSONObject {
        if (!TASK_ID_RE.matches(id)) throw IllegalArgumentException("Invalid task id")
        return request("/api/v1/tasks/$id/cancel", JSONObject(), taskToken(), "POST").optJSONObject("task")
            ?: throw IllegalStateException("Invalid task cancellation response")
    }

    fun savedTaskIds(): List<String> {
        val raw = store.get(TASK_IDS_KEY) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { array.optString(it).takeIf { id -> TASK_ID_RE.matches(id) } }
        } catch (_: Exception) { emptyList() }
    }

    private fun taskToken(): String {
        val token = store.get("access_token")
        if (token.isNullOrBlank()) throw TaskApiException(HttpURLConnection.HTTP_UNAUTHORIZED)
        return token
    }

    private fun request(path: String, body: JSONObject, token: String?, method: String = "POST"): JSONObject {
        val connection = (URL(baseUrl + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 12_000
            readTimeout = 120_000
            doInput = true
            if (method != "GET") {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
            setRequestProperty("Accept", "application/json")
            if (token != null) setRequestProperty("Authorization", "Bearer $token")
        }
        try {
            if (method != "GET") connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            if ((path.startsWith("/api/v1/tasks") || path == AUTOPOLIS_TASKS_PATH) &&
                (code == HttpURLConnection.HTTP_UNAUTHORIZED || code == HttpURLConnection.HTTP_UNAVAILABLE)) {
                throw TaskApiException(code)
            }
            if (code == HttpURLConnection.HTTP_UNAUTHORIZED) throw UnauthorizedSessionException()
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            val json = try { JSONObject(text) } catch (_: Exception) { JSONObject() }
            if (code !in 200..299) throw HttpStatusException(code)
            return json
        } finally {
            connection.disconnect()
        }
    }

    private class UnauthorizedSessionException : Exception()

    companion object {
        private const val TASK_IDS_KEY = "vyom_task_ids"
        private const val AUTOPOLIS_TASKS_PATH = "/api/v1/autopolis/tasks"
        private const val DELEGATED_AUTOPOLIS_TASKS_KEY = "vyom_autopolis_delegated_tasks"
        private val TASK_ID_RE = Regex("^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[1-8][0-9a-fA-F]{3}-[89abAB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}$")
    }
}
