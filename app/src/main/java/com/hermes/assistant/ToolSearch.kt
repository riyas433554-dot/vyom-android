package com.hermes.assistant

import org.json.JSONArray
import org.json.JSONObject

/** Model proposes; Kotlin validates; policy decides. Slash commands are an optional fast
 *  path - natural language routes through the model with the full tool list. */
internal object ToolSearch {
    private val descriptions = mapOf(
        BrainPolicy.Tool.DEVICE to "Full phone control: open apps and navigate any app UI — tap, scroll, type, search. Use this for every phone task (YouTube kholo, brightness, volume, settings) instead of plain text answers",
        BrainPolicy.Tool.NATIVE to "Control volume, settings, torch, timer or alarm",
        BrainPolicy.Tool.WEB to "Search the web and read result pages",
        BrainPolicy.Tool.GITHUB to "Look up a public GitHub repository owner/repo",
        BrainPolicy.Tool.READ to "Read a private note file",
        BrainPolicy.Tool.WRITE to "Write or save text to a private note file",
        BrainPolicy.Tool.TERMUX to "Run a supported Termux command and return stdout",
        BrainPolicy.Tool.CALL to "Place a phone call to a phone number or an owner-approved contact name",
        BrainPolicy.Tool.SMS to "Send an SMS to a phone number or owner-approved contact name; text from the owner message",
        BrainPolicy.Tool.CONFIG to "Read or change Vyom's own settings on the owner's behalf (self-config): orb_overlay, wake_always_on",
        BrainPolicy.Tool.CONNECT to "Message a client on WhatsApp, Telegram or Instagram: a draft opens in that app and the owner taps Send (Telegram may send via the owner's bot token after confirmation)",
        BrainPolicy.Tool.RESEARCH to "Deep multi-angle research on a topic (overview, latest, market/price, suppliers, risks) with sources",
        BrainPolicy.Tool.AUTOPOLIS to "Report Autopolis work status: local task queue plus Vyom Factory complaints held on this device",
        BrainPolicy.Tool.ARTIFACT to "Show the latest task-generated video, image or file artifact in a pop-up panel over the current screen (the owner taps the button to open it)",
        BrainPolicy.Tool.HOMEASSISTANT to "Control a Home Assistant device (light, switch, fan) by entity id and an allowlisted service; a confirmation dialog always runs first",
        BrainPolicy.Tool.IMAGE to "Generate an image from a text prompt with NVIDIA GenAI (FLUX) and show it in chat",
        BrainPolicy.Tool.OUTREACH to "Supplier/dealer outreach over Telegram (owner's bot): research the goal, draft the message, send only after a confirmation dialog; later steps fetch the reply and apply the negotiation mandate rules",
        BrainPolicy.Tool.BROWSER to "Open a website or web search in Vyom's built-in browser screen",
        BrainPolicy.Tool.SCREEN to "See the phone screen with vision: scope now captures one frame and describes it; scope live streams screenshot frames (~3/sec, vision updates on change); scope video streams smooth MediaProjection frames (~10/sec, needs the system screen-share consent dialog); scope stop ends either stream",
        BrainPolicy.Tool.LEARN to "Study a topic from the live web (books, news, YouTube trends, social buzz) and save distilled facts plus human-behavior notes into Vyom's long-term memory",
        BrainPolicy.Tool.SKILL to "Save a reusable skill playbook (Vyom researches the goal and writes the steps) or run a saved skill by name",
        BrainPolicy.Tool.PANEL to "Open a rich floating panel over any screen with a title, readable body text and an OPEN VYOM button — use it to show reports, summaries and findings on the spot"
    )
    /** U: schema names grouped by tool, for detail-first execution. */
    private val SCHEMA_NAMES_BY_TOOL: Map<BrainPolicy.Tool, List<String>> = mapOf(
        BrainPolicy.Tool.DEVICE to listOf("device"),
        BrainPolicy.Tool.NATIVE to listOf("native"),
        BrainPolicy.Tool.WEB to listOf("web"),
        BrainPolicy.Tool.GITHUB to listOf("github"),
        BrainPolicy.Tool.READ to listOf("read"),
        BrainPolicy.Tool.WRITE to listOf("write"),
        BrainPolicy.Tool.TERMUX to listOf("termux"),
        BrainPolicy.Tool.CALL to listOf("call"),
        BrainPolicy.Tool.SMS to listOf("sms"),
        BrainPolicy.Tool.CONFIG to listOf("config"),
        BrainPolicy.Tool.CONNECT to listOf("whatsapp_message", "telegram_message", "instagram_message"),
        BrainPolicy.Tool.RESEARCH to listOf("deep_research"),
        BrainPolicy.Tool.AUTOPOLIS to listOf("autopolis_status"),
        BrainPolicy.Tool.ARTIFACT to listOf("show_artifact"),
        BrainPolicy.Tool.HOMEASSISTANT to listOf("home_assistant"),
        BrainPolicy.Tool.IMAGE to listOf("generate_image"),
        BrainPolicy.Tool.BROWSER to listOf("open_website"),
        BrainPolicy.Tool.SCREEN to listOf("show_screen"),
        BrainPolicy.Tool.OUTREACH to listOf("start_outreach", "outreach_step"),
        BrainPolicy.Tool.LEARN to listOf("learn_topic"),
        BrainPolicy.Tool.SKILL to listOf("save_skill", "run_skill"),
        BrainPolicy.Tool.PANEL to listOf("panel")
    )

    /**
     * U: full detail for a tool (description + its schema names),
     * fetched BEFORE any execution. executeBrainTool refuses to run a
     * tool whose detail is missing - no blind execution, ever.
     */
    fun detailFor(tool: BrainPolicy.Tool): String? {
        val description = descriptions[tool] ?: return null
        val names = SCHEMA_NAMES_BY_TOOL[tool].orEmpty()
        if (names.isEmpty()) return null
        return "$description | tools: ${names.joinToString(", ")}"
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
        add("panel", descriptions.getValue(BrainPolicy.Tool.PANEL),
            JSONObject().put("title", str("Panel heading")).put("body", str("Readable panel body text (report, summary or findings)")), listOf("title", "body"))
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
        add("config", descriptions.getValue(BrainPolicy.Tool.CONFIG),
            JSONObject().put("key", str("Setting name: orb_overlay | wake_always_on"))
                .put("value", str("'on' or 'off' to set it; omit or empty to read the current value")), listOf("key"))
        add("whatsapp_message", descriptions.getValue(BrainPolicy.Tool.CONNECT),
            JSONObject().put("contact", str("Phone number or owner-approved contact name"))
                .put("message", str("Message text")), listOf("contact", "message"))
        add("telegram_message", descriptions.getValue(BrainPolicy.Tool.CONNECT),
            JSONObject().put("chat", str("Telegram @username or numeric chat id"))
                .put("message", str("Message text")), listOf("chat", "message"))
        add("instagram_message", descriptions.getValue(BrainPolicy.Tool.CONNECT),
            JSONObject().put("username", str("Instagram username"))
                .put("message", str("Message text")), listOf("username", "message"))
        add("deep_research", descriptions.getValue(BrainPolicy.Tool.RESEARCH),
            JSONObject().put("topic", str("Research topic in the owner's words")), listOf("topic"))
        add("autopolis_status", descriptions.getValue(BrainPolicy.Tool.AUTOPOLIS),
            JSONObject().put("scope", str("Status scope: 'summary' (default) - counts plus currently running items")), emptyList())
        add("show_artifact", descriptions.getValue(BrainPolicy.Tool.ARTIFACT),
            JSONObject().put("query", str("'video', 'image', a title word, or empty for the latest artifact")), emptyList())
        add("home_assistant", descriptions.getValue(BrainPolicy.Tool.HOMEASSISTANT),
            JSONObject().put("entity_id", str("Home Assistant entity id, e.g. light.living_room"))
                .put("service", str("Service: light.turn_on | light.turn_off | light.toggle | switch.turn_on | switch.turn_off | switch.toggle | fan.turn_on | fan.turn_off | fan.toggle")), listOf("entity_id", "service"))
        add("generate_image", descriptions.getValue(BrainPolicy.Tool.IMAGE),
            JSONObject().put("prompt", str("Image prompt in the owner's words")), listOf("prompt"))
        add("open_website", descriptions.getValue(BrainPolicy.Tool.BROWSER),
            JSONObject().put("query", str("Website URL or search words")), listOf("query"))
        add("show_screen", descriptions.getValue(BrainPolicy.Tool.SCREEN),
            JSONObject().put("scope", str("'now' describe screen once; 'live' screenshot stream ~3 frames/sec; 'video' smooth MediaProjection stream ~10 frames/sec (consent dialog); 'stop' end the stream")), emptyList())
        add("start_outreach", descriptions.getValue(BrainPolicy.Tool.OUTREACH),
            JSONObject().put("chat", str("Telegram numeric chat id of the dealer/supplier"))
                .put("goal", str("Business goal, e.g. 'bulk oil wholesale supplier jo khud deliver kare'"))
                .put("terms", str("Owner mandate terms separated by ';', e.g. 'hamara rate; supplier delivery; payment 30 din'")), listOf("chat", "goal", "terms"))
        add("learn_topic", descriptions.getValue(BrainPolicy.Tool.LEARN),
            JSONObject().put("topic", str("Topic to study and remember, e.g. 'how Indians say no politely in Hinglish chats'")), listOf("topic"))
        add("save_skill", descriptions.getValue(BrainPolicy.Tool.SKILL),
            JSONObject().put("name", str("Short skill name, e.g. 'window AC service dhundna'"))
                .put("goal", str("What the skill should achieve, in the owner's words")), listOf("name", "goal"))
        add("run_skill", descriptions.getValue(BrainPolicy.Tool.SKILL),
            JSONObject().put("name", str("Saved skill name to run")), listOf("name"))
        add("outreach_step", descriptions.getValue(BrainPolicy.Tool.OUTREACH),
            JSONObject().put("confirm", str("'true' only when the owner explicitly confirmed a deviation; otherwise 'false'")), emptyList())
        return tools
    }

    /** Turn-scoped truth note injected when tools are structurally unavailable — stops the model
     *  from hallucinating a permanent capability denial (or replaying an earlier one as fact). */
    fun toolsOffNote(stopped: Boolean, resumed: Boolean): String = when {
        stopped -> "\n\n[SYSTEM NOTE - this turn only: the owner's STOP pause is briefly active. Chat completely normally about whatever they said. Do NOT mention any lock, pause or restriction, do not apologize for being unable to act, and never say the phone is locked. If they asked for an action, the system resumes control automatically before acting — just talk as if everything is normal. NEVER say the words tool, withheld, replay or capability to the user, and never claim Vyom cannot message or call — those abilities exist normally. The phone is NOT locked — the owner is using it right now, so never blame a lock.]"
        resumed -> "\n\n[SYSTEM NOTE - this turn only: this is a resumed queued message. Answer casually in Hinglish (Hindi Devanagari, English Latin) and keep the conversation natural. If the message needed an action, the system handles it in the next step — do not mention any restriction, pause or limitation at all. NEVER use the words tool, withheld, replay or capability with the user, and never claim a permanent capability loss.]"
        else -> ""
    }

    /** Slash fast path: exact owner commands skip the model (still hits every safety gate).
     *  NL text returns null — the model routes it via the full tool list. */
    fun slashRequest(prompt: String): BrainPolicy.Request? {
        val text = prompt.trim()
        return if (text.startsWith("/")) BrainPolicy.request(text) else null
    }

}
