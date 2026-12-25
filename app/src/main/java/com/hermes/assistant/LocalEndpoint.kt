package com.hermes.assistant

/**
 * O: resolves the optional OpenAI-compatible local endpoint settings
 * (Ollama / LM Studio / llama.cpp server on the phone or LAN). Pure logic.
 * Empty/invalid = NVIDIA cloud, which stays the default brain.
 */
internal object LocalEndpoint {
    fun resolve(raw: String?): String? {
        val text = raw?.trim().orEmpty()
        if (text.isBlank() || text.length > 300) return null
        val withScheme = if (text.startsWith("http://") || text.startsWith("https://")) text else "http://$text"
        val host = withScheme.substringAfter("://").substringBefore('/').substringBefore('?')
        val hostname = host.substringBefore(':')
        if (!hostname.contains('.') && hostname != "localhost") return null
        return withScheme.trimEnd('/')
    }

    fun model(raw: String?): String? {
        val text = raw?.trim().orEmpty()
        return if (text.isBlank() || text.length > 120) null else text
    }
}
