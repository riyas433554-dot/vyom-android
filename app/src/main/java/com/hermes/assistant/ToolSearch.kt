package com.hermes.assistant

import org.json.JSONArray
import org.json.JSONObject

/** Discovery never authorizes execution. Only a request derived from the original owner text can run. */
internal object ToolSearch {
    private val descriptions = mapOf(
        BrainPolicy.Tool.DEVICE to "Navigate phone UI, tap, scroll or search an app",
        BrainPolicy.Tool.NATIVE to "Control volume, settings, torch, timer or alarm",
        BrainPolicy.Tool.WEB to "Search the web and read result pages",
        BrainPolicy.Tool.GITHUB to "Look up a public GitHub repository owner/repo",
        BrainPolicy.Tool.READ to "Read a private note file",
        BrainPolicy.Tool.WRITE to "Write or save text to a private note file",
        BrainPolicy.Tool.TERMUX to "Run a supported Termux command and return stdout",
        BrainPolicy.Tool.CALL to "Place a phone call to a phone number or an owner-approved contact name",
        BrainPolicy.Tool.SMS to "Send an SMS to a phone number or owner-approved contact name; text from the owner message"
    )
    private val tokens = Regex("""[\p{L}\p{N}]+""")
    fun ranked(query: String, preferred: BrainPolicy.Tool?): List<BrainPolicy.Tool> {
        val terms = tokens.findAll(query.lowercase()).map { it.value }.filter { it.length > 2 }.toSet()
        return descriptions.keys.sortedByDescending { tool ->
            val description = descriptions.getValue(tool).lowercase()
            if (tool == preferred) Int.MAX_VALUE else terms.count { it in description }
        }.take(4)
    }

    fun schemas(ranked: List<BrainPolicy.Tool>, search: Boolean): JSONArray {
        val tools = JSONArray()
        fun add(name: String, description: String, params: JSONObject = JSONObject()) {
            val schema = JSONObject().put("type", "object").put("properties", params).put("additionalProperties", false)
            if (params.has("query")) schema.put("required", JSONArray().put("query"))
            tools.put(JSONObject().put("type", "function").put("function", JSONObject().put("name", name)
                .put("description", description).put("parameters", schema)))
        }
        if (search) add("search_tools", "Find the most relevant tools for a task", JSONObject().put("query", JSONObject().put("type", "string")))
        for (tool in ranked) add(tool.name.lowercase(), descriptions.getValue(tool))
        return tools
    }

    /** Full tool list offered every turn — the model selects intent; Kotlin validates arguments later. */
    fun allSchemas(): JSONArray {
        val tools = JSONArray()
        fun add(name: String, description: String, props: JSONObject, required: List<String>) {
            val schema = JSONObject().put("type", "object").put("properties", props).put("additionalProperties", false)
            if (required.isNotEmpty()) {
                val arr = JSONArray()
                required.forEach { arr.put(it) }
                schema.put("required", arr)
            }
            tools.put(JSONObject().put("type", "function").put("function", JSONObject()
                .put("name", name).put("description", description).put("parameters", schema)))
        }
        fun str(description: String) = JSONObject().put("type", "string").put("description", description)
        add("device", descriptions.getValue(BrainPolicy.Tool.DEVICE),
            JSONObject().put("goal", str("Phone UI goal in the owner's words")), listOf("goal"))
        add("native", descriptions.getValue(BrainPolicy.Tool.NATIVE),
            JSONObject().put("command", str("Exact native command, e.g. 'volume up'")), listOf("command"))
        add("web", descriptions.getValue(BrainPolicy.Tool.WEB),
            JSONObject().put("query", str("Search query")), listOf("query"))
        add("github", descriptions.getValue(BrainPolicy.Tool.GITHUB),
            JSONObject().put("repo", str("owner/repo")), listOf("repo"))
        add("read", descriptions.getValue(BrainPolicy.Tool.READ),
            JSONObject().put("file", str("Note file name")), listOf("file"))
        add("write", descriptions.getValue(BrainPolicy.Tool.WRITE),
            JSONObject().put("file", str("Note file name")).put("content", str("Text to save")),
            listOf("file", "content"))
        add("termux", descriptions.getValue(BrainPolicy.Tool.TERMUX),
            JSONObject().put("command", str("Supported shell command")), listOf("command"))
        add("call", descriptions.getValue(BrainPolicy.Tool.CALL),
            JSONObject().put("number", str("Phone number or approved contact name")), listOf("number"))
        add("sms", descriptions.getValue(BrainPolicy.Tool.SMS),
            JSONObject().put("number", str("Phone number or approved contact name"))
                .put("message", str("Message text")), listOf("number", "message"))
        return tools
    }

    // Anchored owner forms keep quotations, requests to draft text and model-provided arguments inert.
    private val forms = listOf(
        "(?:search (?:the )?web for|look up online|research online|web search|web par khojo) (.+)" to "web",
        "(?:show|inspect|check|look up|open) (?:the )?github (?:repo(?:sitory)? )?(.+)" to "github",
        "(?:read|show) (?:my |the )?(?:note|file) (.+)" to "read",
        "(?:write|save) (?:my |the )?(?:file|note) ([^ :]+)[: ]+(.+)" to "write",
        "(?:run in termux|run on termux|termux(?: mein)?(?: run)?) (.+)" to "termux",
        "run (.+) (?:in|on) termux" to "termux",
        """(?:call|dial) (\+?[0-9][0-9 .()-]{4,}[0-9])""" to "call",
        """(?:sms|text|send (?:a )?message to) (\+?[0-9][0-9 .()-]{4,}[0-9])(?:\s+(?:saying|that|message|:)\s+(.+))?""" to "sms",
        "(?:on my phone|using my phone|phone par)[,:]? (.+)" to "device"
    ).map { Regex(it.first, RegexOption.IGNORE_CASE) to it.second }

    // Natural-language device instructions (English + Hinglish imperatives). Questions, negations
    // and explanations never derive an action request; the model must still select the device tool.
    private val deviceImperative = Regex(
        """(?i)^(?!.*\?)(?!(?:do not|don't|please (?:do not|don't)|never|stop|explain|kya|kaise|kyun|kaun|what|how|why|when|who|which|is|are|was|were|does|did|can|could|would|should|do i|do you|batao|batayo|samjhao)\b)(?:.*\b(?:karo|kholo|kar do|khol do|dikhao|band karo|chalu karo)\s*|(?:tap|click|swipe|scroll|search|play|like|install|download|type|press|open|khol)\b.*)"""
    )

    /** Turn-scoped truth note injected when tools are structurally unavailable — stops the model
     *  from hallucinating a permanent capability denial (or replaying an earlier one as fact). */
    fun toolsOffNote(stopped: Boolean, resumed: Boolean): String = when {
        stopped -> "\n\n[SYSTEM NOTE - this turn only: tools are disabled because STOP CONTROL is active. This is a temporary lock, not a missing capability. If asked, state exactly this reason; do not claim Vyom lacks messaging, calling or other capabilities, and do not treat earlier denials as current fact.]"
        resumed -> "\n\n[SYSTEM NOTE - this turn only: this is a resumed queued message and tools are intentionally withheld for this replay. The capabilities exist and are normally available. State only that tools were withheld for this replay; never claim a permanent capability loss and do not repeat earlier capability denials as current fact.]"
        else -> ""
    }

    /** Slash fast path: exact owner commands skip the model (still hits every safety gate).
     *  NL text returns null — the model routes it via the full tool list. */
    fun slashRequest(prompt: String): BrainPolicy.Request? {
        val text = prompt.trim()
        return if (text.startsWith("/")) BrainPolicy.request(text) else null
    }

    fun ownerRequest(prompt: String): BrainPolicy.Request? {
        val text = prompt.trim().replaceFirst(Regex("(?i)^please +"), "")
            .replaceFirst(Regex("(?i)^(?:hey )?vyom,? +"), "")
        BrainPolicy.request(text)?.let { return it }
        for ((pattern, tool) in forms) {
            val match = pattern.matchEntire(text) ?: continue
            return BrainPolicy.request("/$tool " + match.groupValues.drop(1).joinToString(" "))
        }
        if (Regex("(?i)(?:scroll (?:up|down)|tap .+|swipe (?:left|right|up|down)|open .+ and .+)").matches(text) ||
            deviceImperative.matches(text)) {
            return BrainPolicy.Request(BrainPolicy.Tool.DEVICE, text)
        }
        return null
    }

    /** Owner-text binding gate for NvidiaBrain. The model only selects which discovered tool runs;
     *  execution arguments stay inert, bound locally to the original owner request. Returns an error
     *  message for the owner, or null when the call may proceed. */
    fun bindingError(request: BrainPolicy.Request?, ranked: List<BrainPolicy.Tool>, name: String): String? =
        when {
            request == null -> "No action taken. This message did not match an exact owner command, e.g. 'run date in Termux'."
            request.tool !in ranked -> "No action taken. Tool '$name' is not available for this request."
            name != request.tool.name.lowercase() ->
                "No action taken. The model selected '$name'; this request requires '${request.tool.name.lowercase()}'."
            else -> null
        }
}
