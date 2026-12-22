package com.hermes.assistant

/**
 * Owner-approved telecom contact book.
 *
 * Only the owner's own UI actions may add or remove entries — the brain never
 * writes here, it only reads [all] for the safety decision. Persistence is
 * injected as plain lambdas so this class stays pure Kotlin and unit-testable;
 * the A2 integration wires encrypted Android storage behind them.
 *
 * Persisted line format: "<canonical-number>\t<label>".
 */
internal class TelecomContactStore(
    private val load: () -> String,
    private val save: (String) -> Unit
) {
    private val labels = LinkedHashMap<String, String>()

    init {
        parse(load())
    }

    private fun parse(raw: String) {
        labels.clear()
        raw.lineSequence().forEach { line ->
            if (line.isBlank()) return@forEach
            val parts = line.split('\t', limit = 2)
            val canonical = TelecomSafetyPolicy.canonical(parts[0]) ?: return@forEach
            labels[canonical] = parts.getOrElse(1) { "" }.trim()
        }
    }

    /** Canonical numbers currently approved by the owner. */
    @Synchronized
    fun all(): Set<String> = labels.keys.toSet()

    @Synchronized
    fun label(canonical: String): String? = labels[canonical]

    @Synchronized
    fun isApproved(rawNumber: String): Boolean {
        val canonical = TelecomSafetyPolicy.canonical(rawNumber) ?: return false
        return canonical in labels
    }

    /** Owner-approved entries only: exact (trimmed, case-insensitive) label → canonical number.
     *  Names never resolve outside this store — no system contacts are read. */
    @Synchronized
    fun findCanonicalByName(name: String): String? {
        val needle = name.trim()
        if (needle.isEmpty()) return null
        return labels.entries.firstOrNull { it.value.trim().equals(needle, ignoreCase = true) }?.key
    }

    /**
     * Owner-driven add. Returns the canonical number, or null when the input
     * is not dialable — nothing is stored in that case.
     */
    @Synchronized
    fun add(rawNumber: String, label: String = ""): String? {
        val canonical = TelecomSafetyPolicy.canonical(rawNumber) ?: return null
        labels[canonical] = label.trim()
        persist()
        return canonical
    }

    @Synchronized
    fun remove(rawNumber: String): Boolean {
        val canonical = TelecomSafetyPolicy.canonical(rawNumber) ?: return false
        if (!labels.containsKey(canonical)) return false
        labels.remove(canonical)
        persist()
        return true
    }

    @Synchronized
    fun clear() {
        if (labels.isEmpty()) return
        labels.clear()
        persist()
    }

    private fun persist() {
        save(labels.entries.joinToString("\n") { (canonical, label) -> "$canonical\t$label" })
    }
}
