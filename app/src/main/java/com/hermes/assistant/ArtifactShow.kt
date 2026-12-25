package com.hermes.assistant

/**
 * N: pop-up artifact picker behind "agents ne kaisi video banayi, dikhao".
 * Pure logic: given (title, bodyText) task rows - latest first - it extracts
 * HTTPS links and picks one by kind ("video"/"image") or title/URL word.
 * The executor shows it in the pop-up panel; this object never opens URLs.
 */
internal object ArtifactShow {

    data class Artifact(val title: String, val url: String, val kind: String)

    private val linkPattern = Regex("""https://[^\s<>"']+""", RegexOption.IGNORE_CASE)

    fun extractLinks(text: String): List<String> =
        linkPattern.findAll(text).map { it.value.trimEnd('.', ',', ')', ']', '}') }.distinct().toList()

    fun kindOf(url: String): String {
        val u = url.lowercase().substringBefore('?')
        return when {
            u.endsWith(".mp4") || u.endsWith(".webm") || u.endsWith(".mov") ||
                u.contains("youtube.com") || u.contains("youtu.be") || u.contains("vimeo.com") -> "video"
            u.endsWith(".png") || u.endsWith(".jpg") || u.endsWith(".jpeg") ||
                u.endsWith(".gif") || u.endsWith(".webp") -> "image"
            else -> "file"
        }
    }

    /**
     * [tasks] must be latest-first. Blank query returns the newest artifact;
     * "video"/"image" filter by kind; any other word matches title or URL.
     */
    fun pick(tasks: List<Pair<String, String>>, queryRaw: String): Artifact? {
        val all = tasks.flatMap { (title, body) ->
            extractLinks(body).map { Artifact(title, it, kindOf(it)) }
        }
        if (all.isEmpty()) return null
        val query = queryRaw.trim().lowercase()
        if (query.isBlank()) return all.first()
        val wantedKind = when (query) {
            "video", "videos" -> "video"
            "image", "images", "photo", "screenshot" -> "image"
            else -> null
        }
        if (wantedKind != null) return all.firstOrNull { it.kind == wantedKind }
        return all.firstOrNull {
            it.title.lowercase().contains(query) || it.url.lowercase().contains(query)
        }
    }
}
