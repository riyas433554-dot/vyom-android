package com.hermes.assistant

import org.json.JSONObject

/** A model can select a capability but never supply its own permissions or arguments. */
internal enum class Autonomy {
    L1, L2, L3, L4;

    fun asks(irreversible: Boolean) = this == L1 || (this == L2 && irreversible)

    companion object {
        fun restore(value: String?) = entries.singleOrNull { it.name == value } ?: L2
    }
}

internal object BrainPolicy {
    const val ULTRA = "nvidia/nemotron-3-ultra-550b-a55b"
    const val SUPER = "nvidia/nemotron-3.5-super-vl-120b-a12b"
    // P: vision fallback chain - if SUPER is not entitled on this account
    // (HTTP 404), the next VL model is tried instead of failing vision.
    val VISION_MODELS = listOf(SUPER, "qwen/qwen2.5-vl-32b-instruct", "meta/llama-3.2-11b-vision-instruct")
    private val open = Regex("""(?i)open ([\p{L}\p{N}]+(?: [\p{L}\p{N}]+){0,3})""")
    private val complex = Regex("""(?i)\b(debug|architect|implement|compare|analyze|analyse|design|prove|plan|refactor|reason|code|step by step)\b""")
    fun model(prompt: String) = if (prompt.length > 600 || complex.containsMatchIn(prompt)) ULTRA else SUPER

    fun fastPackage(prompt: String, allowed: List<Pair<String, String>>): String? {
        val name = open.matchEntire(prompt.trim())?.groupValues?.get(1) ?: return null
        return allowed.filter { it.second.equals(name, true) }.map { it.first }.distinct().singleOrNull()
    }

    enum class Tool { NATIVE, DEVICE, WEB, GITHUB, READ, WRITE, TERMUX, CALL, SMS, CONFIG, CONNECT, RESEARCH, AUTOPOLIS, ARTIFACT, HOMEASSISTANT, IMAGE, OUTREACH, BROWSER, SCREEN, LEARN, SKILL, PANEL }
    data class Request(val tool: Tool, val target: String, val body: String = "") {
        val irreversible get() = tool == Tool.WRITE || (tool == Tool.TERMUX && target.startsWith("rm ")) ||
            tool == Tool.CALL || tool == Tool.SMS || tool == Tool.CONNECT || tool == Tool.HOMEASSISTANT || tool == Tool.OUTREACH
    }
    private val file = Regex("""[A-Za-z0-9][A-Za-z0-9_.-]{0,79}""")
    private val repo = Regex("""[A-Za-z0-9][A-Za-z0-9-]{0,38}/[A-Za-z0-9_][A-Za-z0-9_.-]{0,99}""")
    private val navigation = Regex("""(?i)(?:open [\p{L}\p{N} ]{1,60} and search for|search (?:youtube|maps) for) .+""")
    private val shell = Regex("""(?:pwd|date|ls|df -h|mkdir [A-Za-z0-9_-]{1,48}|rm [A-Za-z0-9][A-Za-z0-9_.-]{0,79})""")
    private val smsTarget = Regex("""(\+?[0-9][0-9 .()-]{4,}[0-9])\s+(.+)""")
    /** Owner-declared self-config surface: only these keys exist, only these values apply. */
    private val configValues = mapOf(
        "orb_overlay" to setOf("on", "off"),
        "wake_always_on" to setOf("on", "off")
    )

    /**
     * V: canonicalize LLM/user command variants before the exact-match gate
     * ("torch_on", "VOLUME-UP", "please mute karo", "do minute ka timer lagao").
     * The gate stays exact; normalization only folds spelling variants.
     */
    fun normalizeNativeCommand(raw: String): String {
        var s = raw.trim().lowercase().replace('_', ' ').replace('-', ' ')
            .replace(Regex("""\s+"""), " ").trim().trimEnd('.', '!', '?')
        if (s.startsWith("please ")) s = s.removePrefix("please ")
        if (s.endsWith(" please")) s = s.removeSuffix(" please")
        val timerWords = mapOf("ek" to 1, "do" to 2, "teen" to 3, "chaar" to 4, "paanch" to 5,
            "chhah" to 6, "saat" to 7, "aath" to 8, "nau" to 9, "das" to 10)
        fun unitWord(u: String): String = when {
            u.startsWith("gh") || u.startsWith("hour") -> "hours"
            u.startsWith("sec") -> "seconds"
            else -> "minutes"
        }
        Regex("""^(\w+) (minute|minutes|second|seconds|ghanta|ghante|hour|hours|min|mins|sec|secs) ka timer lagao$""").find(s)?.let { m ->
            val n = timerWords[m.groupValues[1]] ?: m.groupValues[1].toIntOrNull()
            if (n != null) s = "set timer for $n ${unitWord(m.groupValues[2])}"
        }
        Regex("""^timer lagao (\w+) (minute|minutes|second|seconds|ghanta|ghante|hour|hours|min|mins|sec|secs)$""").find(s)?.let { m ->
            val n = timerWords[m.groupValues[1]] ?: m.groupValues[1].toIntOrNull()
            if (n != null) s = "set timer for $n ${unitWord(m.groupValues[2])}"
        }
        Regex("""^(?:lagao|set|start) (?:a )?(\w+) (minute|minutes|second|seconds|ghanta|ghante|hour|hours|min|mins|sec|secs) (?:ka )?timer(?: lagao)?$""").find(s)?.let { m ->
            val n = timerWords[m.groupValues[1]] ?: m.groupValues[1].toIntOrNull()
            if (n != null) s = "set timer for $n ${unitWord(m.groupValues[2])}"
        }
        return s.trim()
    }

    // Exact native operations only. Legacy substring matching never sees conversation text.
    fun nativeAction(prompt: String): ActionEngine.Intent? {
        val normalized = normalizeNativeCommand(prompt)
        if (!nativeCommand.matches(normalized)) return null
        return ActionEngine.classify(normalized)?.takeIf { it.operation in setOf(
            ActionEngine.Operation.VOLUME_DELTA, ActionEngine.Operation.VOLUME_MUTE, ActionEngine.Operation.VOLUME_UNMUTE,
            ActionEngine.Operation.TORCH, ActionEngine.Operation.SET_TIMER, ActionEngine.Operation.SET_ALARM,
            ActionEngine.Operation.OPEN_SETTINGS, ActionEngine.Operation.BRIGHTNESS_SET,
            ActionEngine.Operation.BRIGHTNESS_DELTA
        ) }
    }

    private val nativeCommand = Regex(
        """(?i)(?:volume (?:up|down|badhao|badha do|badha de|kam karo|kam kar do|ghatao|zyada karo)|awaaz (?:badhao|kam karo|zyada karo|band|chalu)|sound (?:up|down)|brightness (?:up|down|badhao|badha de|badha do|kam karo|ghatao)|increase brightness|decrease brightness|mute(?: karo| kar do| ho jao)?|unmute(?: karo| kar do)?|(?:turn|switch) (?:on|off) (?:the )?(?:torch|flashlight)|(?:torch|flashlight) (?:on|off|chalu|band|jalao|bujha)(?: karo| kar do)?|open (?:wi-fi |display |bluetooth )?settings|set (?:a )?timer for [1-9]\d{0,3} (?:seconds?|minutes?|hours?)|set (?:an )?alarm for \d{1,2}:\d{2})"""
    )

    private val chainAllowed = setOf(
        ActionEngine.Operation.VOLUME_DELTA, ActionEngine.Operation.VOLUME_MUTE, ActionEngine.Operation.VOLUME_UNMUTE,
        ActionEngine.Operation.TORCH, ActionEngine.Operation.SET_TIMER, ActionEngine.Operation.SET_ALARM,
        ActionEngine.Operation.OPEN_SETTINGS, ActionEngine.Operation.BRIGHTNESS_SET,
        ActionEngine.Operation.BRIGHTNESS_DELTA
    )
    private val chainSplit = Regex("""(?i)\s+(?:and|aur|then|phir)\s+|\s*,\s*""")

    /**
     * Multi-step natural chains stay on the validated fast path only when EVERY
     * segment is a recognized native command ("brightness badha de thoda aur
     * volume up kar do"). Any unrecognized segment rejects the whole chain -
     * partial execution never happens.
     */
    fun nativeChain(prompt: String): List<ActionEngine.Intent>? {
        val text = prompt.trim().trimEnd('.')
        if (text.length !in 8..300) return null
        val segments = chainSplit.split(text).map { it.trim() }.filter { it.isNotEmpty() }
        if (segments.size !in 2..4) return null
        return segments.map { seg ->
            if (seg.length > 90) return null
            nativeAction(seg) ?: ActionEngine.classify(normalizeNativeCommand(seg))?.takeIf { it.operation in chainAllowed }
                ?: return null
        }
    }

    // Restrict side effects to explicit owner requests. Questions, quotes and drafts have no tools.
    fun request(prompt: String): Request? {
        val verb = prompt.substringBefore(' ').lowercase()
        val target = prompt.substringAfter(' ', "").trim()
        if (target.isEmpty() && verb != "/autopolis" && verb != "/show" && verb != "/screen") return null
        return when (verb) {
            "/device" -> Request(Tool.DEVICE, target)
            "/web" -> Request(Tool.WEB, target).takeIf { target.length <= 500 }
            "/github" -> Request(Tool.GITHUB, target).takeIf { repo.matches(target) }
            "/read" -> Request(Tool.READ, target).takeIf { file.matches(target) }
            "/write" -> {
                val name = target.substringBefore(' ')
                val body = target.substringAfter(' ', "")
                if (file.matches(name) && body.length in 1..32768) Request(Tool.WRITE, name, body) else null
            }
            "/termux" -> Request(Tool.TERMUX, target).takeIf { shell.matches(target) }
            "/call" -> Request(Tool.CALL, target).takeIf { TelecomSafetyPolicy.canonical(it.target) != null }
            "/sms" -> {
                val match = smsTarget.matchEntire(target)
                val number = match?.groupValues?.get(1).orEmpty()
                val message = match?.groupValues?.get(2).orEmpty()
                if (match != null && message.length in 1..1600) Request(Tool.SMS, number, message) else null
            }
            "/whatsapp" -> connectorSlash("whatsapp", target)
            "/telegram" -> connectorSlash("telegram", target)
            "/instagram" -> connectorSlash("instagram", target)
            "/research" -> Request(Tool.RESEARCH, target).takeIf { target.length in 3..500 }
            "/autopolis" -> Request(Tool.AUTOPOLIS, "status")
            "/show" -> Request(Tool.ARTIFACT, "show", target.lowercase().take(40))
            "/image" -> Request(Tool.IMAGE, target).takeIf { target.length in 3..500 }
            "/learn" -> Request(Tool.LEARN, target).takeIf { target.length in 3..300 }
            "/skill" -> {
                val text = target.trim()
                if (text.startsWith("save ", true)) {
                    val rest = text.drop(5)
                    val skillName = rest.substringBefore(":").trim()
                    val skillGoal = rest.substringAfter(":", "").trim()
                    if (skillName.length in 2..40 && skillGoal.length >= 10) Request(Tool.SKILL, "save:$skillName", skillGoal) else null
                } else if (text.length in 2..60) Request(Tool.SKILL, "run:$text") else null
            }
            "/wacall" -> if (target.isNotBlank())
                Request(Tool.DEVICE, "WhatsApp app kholo, $target ki chat kholo, voice call button dabao") else null
            "/wadm" -> {
                val chatName = target.substringBefore('|').trim()
                val chatMsg = target.substringAfter('|', "").trim()
                if (chatName.isNotBlank() && chatMsg.isNotBlank())
                    Request(Tool.DEVICE, "WhatsApp app kholo, $chatName ki chat kholo, ye message type karke send karo: $chatMsg") else null
            }
            "/screen" -> Request(Tool.SCREEN, when {
                target.contains("video") -> "video"
                target.contains("live") -> "live"
                target.contains("stop") || target.contains("band") -> "stop"
                else -> "now"
            })
            else -> when {
                navigation.matches(prompt) -> Request(Tool.DEVICE, prompt)
                nativeAction(prompt) != null -> Request(Tool.NATIVE, prompt)
                nativeChain(prompt) != null -> Request(Tool.NATIVE, prompt)
                else -> null
            }
        }
    }

    /** Slash fast path for client channels: "<destination> <message...>". */
    private fun connectorSlash(channel: String, rest: String): Request? {
        val dest = rest.substringBefore(' ').trim()
        val message = rest.substringAfter(' ', "").trim()
        if (dest.isBlank() || message.length !in 1..1600) return null
        val ok = when (channel) {
            "whatsapp" -> TelecomSafetyPolicy.canonical(dest) != null || isContactName(dest)
            "telegram" -> ClientConnectors.telegramUserUrl(dest) != null || ClientConnectors.isTelegramChatId(dest)
            "instagram" -> ClientConnectors.isInstagramUsername(dest.removePrefix("@"))
            else -> false
        }
        return if (ok) Request(Tool.CONNECT, "$channel:$dest", message) else null
    }

    /** A plausible contact NAME target (resolved against owner-approved contacts at execution). */
    fun isContactName(raw: String): Boolean {
        val t = raw.trim()
        return t.length in 2..60 && t.any { it.isLetter() } && t.all { it.isLetter() || it in " .'-," }
    }

    /**
     * Model-emitted tool call -> validated Request. The model supplies arguments; Kotlin checks
     * shape and allowlists here (same validators as slash commands). TelecomSafetyPolicy /
     * DeviceActionSafetyPolicy still run downstream unchanged - this never authorizes execution.
     */
    fun requestFromToolCall(name: String, args: JSONObject): Request? {
        fun s(key: String) = args.optString(key, "").trim()
        fun telecomTargetOk(number: String) =
            TelecomSafetyPolicy.canonical(number) != null || isContactName(number)
        return when (name) {
            "device" -> s("goal").takeIf { it.length in 1..500 }?.let { Request(Tool.DEVICE, it) }
            "native" -> {
                val cmd = normalizeNativeCommand(s("command"))
                if (nativeAction(cmd) != null || nativeChain(cmd) != null) Request(Tool.NATIVE, cmd) else null
            }
            "panel" -> {
                val title = s("title").take(120)
                val body = s("body").take(2000)
                if (title.isNotBlank() && body.isNotBlank()) Request(Tool.PANEL, title, body) else null
            }
            "web" -> s("query").takeIf { it.isNotEmpty() && it.length <= 500 }?.let { Request(Tool.WEB, it) }
            "github" -> s("repo").takeIf { repo.matches(it) }?.let { Request(Tool.GITHUB, it) }
            "read" -> s("file").takeIf { file.matches(it) }?.let { Request(Tool.READ, it) }
            "write" -> {
                val target = s("file")
                val content = args.optString("content", "")
                if (file.matches(target) && content.length in 1..32768) Request(Tool.WRITE, target, content) else null
            }
            "termux" -> s("command").takeIf { shell.matches(it) }?.let { Request(Tool.TERMUX, it) }
            "call" -> s("number").takeIf { telecomTargetOk(it) }?.let { Request(Tool.CALL, it) }
            "sms" -> {
                val number = s("number")
                val message = args.optString("message", "")
                if (telecomTargetOk(number) && message.length in 1..1600) Request(Tool.SMS, number, message) else null
            }
            "whatsapp_message" -> {
                val contact = s("contact")
                val message = args.optString("message", "")
                if ((TelecomSafetyPolicy.canonical(contact) != null || isContactName(contact)) && message.length in 1..1600)
                    Request(Tool.CONNECT, "whatsapp:$contact", message) else null
            }
            "telegram_message" -> {
                val chat = s("chat")
                val message = args.optString("message", "")
                if ((ClientConnectors.telegramUserUrl(chat) != null || ClientConnectors.isTelegramChatId(chat)) && message.length in 1..1600)
                    Request(Tool.CONNECT, "telegram:$chat", message) else null
            }
            "instagram_message" -> {
                val user = s("username").removePrefix("@")
                val message = args.optString("message", "")
                if (ClientConnectors.isInstagramUsername(user) && message.length in 1..1600)
                    Request(Tool.CONNECT, "instagram:$user", message) else null
            }
            "deep_research" -> s("topic").takeIf { it.length in 3..500 }?.let { Request(Tool.RESEARCH, it) }
            "autopolis_status" -> Request(Tool.AUTOPOLIS, "status")
            "show_artifact" -> Request(Tool.ARTIFACT, "show", s("query").lowercase().take(40))
            "home_assistant" -> {
                val entity = s("entity_id").lowercase()
                val service = s("service").lowercase()
                if (ClientConnectors.isValidHomeAssistantEntity(entity) && ClientConnectors.isValidHomeAssistantService(service))
                    Request(Tool.HOMEASSISTANT, service, entity) else null
            }
            "generate_image" -> s("prompt").takeIf { it.length in 3..500 }?.let { Request(Tool.IMAGE, it) }
            "open_website" -> s("query").takeIf { it.length in 1..500 }?.let { Request(Tool.BROWSER, it) }
            "show_screen" -> {
                val scope = s("scope").lowercase()
                Request(Tool.SCREEN, when {
                    scope.contains("video") || scope.contains("stream") -> "video"
                    scope.contains("live") -> "live"
                    scope.contains("stop") || scope.contains("band") -> "stop"
                    else -> "now"
                })
            }
            "start_outreach" -> {
                val chat = s("chat")
                val goal = s("goal")
                val terms = s("terms").split(';').map { it.trim() }.filter { it.length in 1..60 }.take(8)
                if (ClientConnectors.isTelegramChatId(chat) && goal.length in 3..300 && terms.isNotEmpty())
                    Request(Tool.OUTREACH, "start:$chat", goal + "|" + terms.joinToString(";")) else null
            }
            "outreach_step" -> Request(
                Tool.OUTREACH, "step",
                if (s("confirm").lowercase() in setOf("true", "yes", "haan", "confirm")) "confirm" else ""
            )
            "learn_topic" -> s("topic").takeIf { it.length in 3..300 }?.let { Request(Tool.LEARN, it) }
            "save_skill" -> {
                val skillName = s("name").trim()
                val skillGoal = s("goal")
                if (skillName.length in 2..40 && skillGoal.length in 10..500) Request(Tool.SKILL, "save:$skillName", skillGoal) else null
            }
            "run_skill" -> s("name").takeIf { it.length in 2..60 }?.let { Request(Tool.SKILL, "run:$it") }
            "config" -> {
                val key = s("key")
                val value = s("value").lowercase()
                if (key in configValues && (value.isEmpty() || value in configValues.getValue(key)))
                    Request(Tool.CONFIG, key, value) else null
            }
            else -> null
        }
    }
}

/** Re-observation alone never proves completion. Keep a per-task budget, not a global counter. */
internal class GoalVerifier {
    private val attempts = mutableMapOf<Any, Int>()
    fun permitStep(signature: Any, repeatable: Boolean): Boolean {
        val count = attempts.getOrDefault(signature, 0)
        if (count >= (if (repeatable) 4 else 1)) return false
        attempts[signature] = count + 1
        return true
    }

    /** Goal me "open app" ke aage ka kaam hai? (like/search/send/play...) — X22 se; X32 me evidence rules ke liye naam diya. */
    fun isBeyondOpenGoal(goal: String): Boolean {
        val g = goal.lowercase()
        val hinglishBeyond = listOf("like kar", "like karo", "like dabao", "subscribe", "search karo", "dhoondho", "play karo", "play kar", "chalao", "bajao", "send karo", "send kar", "bhej de", "bhejo", "message bhejo", "call karo", "comment karo", "follow karo", "download karo", "share karo", "greeting")
        val englishBeyond = Regex("(?i)\\b(like|subscribe|send|share|follow|download|comment)\\b").containsMatchIn(goal)
        return hinglishBeyond.any { g.contains(it) } || englishBeyond
    }

    fun matches(goal: String, foreground: String, apps: List<Pair<String, String>>, labels: List<String>): Boolean {
        if (foreground.isBlank()) return false
        // X22: sirf app foreground me hona completion nahi hai jab goal me uske aage ka kaam ho
        // (like/search/play/send/call...) — pehle yahi shortcut YouTube khulte hi "Verified" de deta tha.
        val g = goal.lowercase()
        val beyondOpen = isBeyondOpenGoal(goal)
        if (!beyondOpen && BrainPolicy.fastPackage(goal, apps) == foreground) return true
        val match = Regex("""(?i)(?:open (.+?) and search|search (.+?)) for (.+)""").matchEntire(goal)
        if (match != null) {
            val app = match.groupValues[1].ifBlank { match.groupValues[2] }
            if (BrainPolicy.fastPackage("open $app", apps) != foreground) return false
            val query = match.groupValues[3].trim()
            return labels.any { it.trim().equals("Search results for $query", true) || it.trim().equals("Results for $query", true) }
        }
        if (!beyondOpen) return false
        val ls = labels.map { it.lowercase() }
        if (g.contains("like") && ls.any { val t = it.trim(); t == "liked" || t == "unlike" || t.startsWith("liked") }) return true
        if (g.contains("subscribe") && ls.any { it.contains("subscribed") || it.contains("unsubscribe") }) return true
        return false
    }

    /**
     * X32 (Claude §4: code verifier, planner nahi, DONE tay kare): planner ka completion_evidence
     * asal visible label me dikhe tabhi pass. Kam se kam 2 dispatched steps (open + asal action)
     * ho chuke hon, aur evidence sirf action-button ka naam ("Send"/"Like") na ho — wo to action
     * se pehle bhi dikhta hai, wahi jhootha "done" banta tha.
     */
    fun matchesWithEvidence(goal: String, foreground: String, apps: List<Pair<String, String>>, labels: List<String>, evidence: String, completedSteps: Int): Boolean {
        if (matches(goal, foreground, apps, labels)) return true
        val ev = evidence.trim().lowercase()
        if (ev.length < 2 || completedSteps < 2) return false
        if (ev in setOf("send", "like", "subscribe", "call", "follow", "share", "download", "play", "search", "ok", "yes", "allow", "confirm", "cancel", "back", "next", "menu", "home")) return false
        return labels.any { val t = it.trim(); t.equals(ev, true) || t.lowercase().contains(ev) }
    }
}
