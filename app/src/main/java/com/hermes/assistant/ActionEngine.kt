package com.hermes.assistant

import android.provider.Settings

object ActionEngine {
    enum class Risk { SAFE, CONFIRM, BLOCKED }
    enum class Operation { OPEN_SETTINGS, OPEN_APP, VOLUME_DELTA, VOLUME_SET, VOLUME_MUTE, VOLUME_UNMUTE, BRIGHTNESS_SET, BRIGHTNESS_DELTA, TORCH, SET_ALARM, SET_TIMER, DIAL, SMS, SHARE, DELETE, UNINSTALL, INSTALL, INSTALL_PLAY_STORE, BLOCK }
    data class Intent(val name: String, val risk: Risk, val operation: Operation, val target: String = "", val value: Int = 0, val settingsAction: String? = null)
    private val financeTargets = Regex("""\b(bank|banking|payment|pay|upi)\b""", RegexOption.IGNORE_CASE)
    private val credentialTargets = Regex("""\b(otp|password|passcode|pin code)\b""", RegexOption.IGNORE_CASE)
    private val blockedSecurity = Regex("""\b(disable security|security settings|lock screen security)\b""", RegexOption.IGNORE_CASE)
    private val sendTarget = Regex("""\b(send|share)\b.*\b(to|via|with)\b|\bshare\s+(this|it|file|photo|link)\b""", RegexOption.IGNORE_CASE)
    fun looksLikeDeviceAction(text: String): Boolean {
        val s = text.trim()
        if (Regex("""^(how|what|why|when|where|who|explain|can you explain|tell me about|can you help me understand|could you help me understand|i want to know|i am curious|i'm curious|i am wondering|i'm wondering|help me understand)\b""", RegexOption.IGNORE_CASE).containsMatchIn(s)) return false
        val direct = Regex("""\b(open|launch|start|set|turn on|turn off|switch on|switch off|enable|disable|increase|decrease|raise|lower|volume|brightness|torch|flashlight|alarm|timer|call|dial|sms|text|delete|remove|install|get|download|uninstall|wifi|wi-fi|bluetooth|settings|khol|kholo|chalao)\b""", RegexOption.IGNORE_CASE).containsMatchIn(s) || Regex("""\bplay\s*store\b""", RegexOption.IGNORE_CASE).containsMatchIn(s)
        return direct || sendTarget.containsMatchIn(s) || DeviceCommandConfig.matchCommand(s) != null ||
            DeviceCommandConfig.percentValue(s, "volume_set") != null ||
            DeviceCommandConfig.extractAppTarget(s) != null
    }
    fun fallbackMatchesIntent(original: String, normalized: String): Boolean {
        val o = original.lowercase()
        val n = normalized.lowercase()
        val switchVerb = Regex("""\b(enable|disable|turn on|turn off|switch on|switch off)\b""", RegexOption.IGNORE_CASE)
        val originalSwitch = switchVerb.containsMatchIn(o)
        val normalizedSwitch = switchVerb.containsMatchIn(n)
        val radioTarget = Regex("""\b(wi-?fi|wifi|bluetooth|wireless)\b""", RegexOption.IGNORE_CASE).containsMatchIn(o)
        val normalizedOpensPanel = Regex("""\b(open|show)\b""", RegexOption.IGNORE_CASE).containsMatchIn(n) &&
            Regex("""\b(wi-?fi|wifi|bluetooth|wireless)\b""", RegexOption.IGNORE_CASE).containsMatchIn(n)
        if (originalSwitch && !normalizedSwitch && !(radioTarget && normalizedOpensPanel)) return false
        val originalOpens = Regex("""\b(open|launch|start)\b""", RegexOption.IGNORE_CASE).containsMatchIn(o)
        if (originalOpens && normalizedSwitch) return false
        val ignored = setOf("please","the","a","an","my","your","me","to","for","and","on","off","is","it","this","that","do","can","you","could","would","set","open","launch","start","turn","switch","enable","disable","increase","decrease","raise","lower","up","down","mode","settings","setting","app","application")
        val originalWords = Regex("[a-z0-9]+").findAll(o).map { it.value }.filterNot { it in ignored }.toSet()
        val normalizedWords = Regex("[a-z0-9]+").findAll(n).map { it.value }.filterNot { it in ignored }.toSet()
        if (originalWords.intersect(normalizedWords).isNotEmpty()) return true
        val aliases = listOf(setOf("volume","sound","audio"), setOf("brightness","bright","screen","display"), setOf("torch","flashlight"), setOf("wifi","wireless"), setOf("bluetooth","bt"))
        return aliases.any { group -> originalWords.any { it in group } && normalizedWords.any { it in group } }
    }

    fun classify(text: String): Intent? {
        val s = text.trim()
        if (s.isEmpty()) return null
        if (Regex("""^(how|what|why|when|where|who|explain|can you explain|tell me about)\b""", RegexOption.IGNORE_CASE).containsMatchIn(s)) return null
        val securityRequest = blockedSecurity.containsMatchIn(s) &&
            (Regex("""\b(open|launch|disable|turn off|change|access)\b""", RegexOption.IGNORE_CASE).containsMatchIn(s) || Regex("""\buninstall\b""", RegexOption.IGNORE_CASE).containsMatchIn(s))
        val financeRequest = financeTargets.containsMatchIn(s) &&
            Regex("""\b(open|launch|start|use|access|pay|transfer|send)\b""", RegexOption.IGNORE_CASE).containsMatchIn(s)
        val credentialRequest = credentialTargets.containsMatchIn(s) &&
            Regex("""\b(read|show|reveal|tell|fetch|get|access|copy|display|enter|send|text|share)\b""", RegexOption.IGNORE_CASE).containsMatchIn(s)
        val protectedUninstall = Regex("""\b(uninstall|remove)\b""", RegexOption.IGNORE_CASE).containsMatchIn(s) &&
            (financeTargets.containsMatchIn(s) || credentialTargets.containsMatchIn(s) ||
                Regex("""\b(authenticator|wallet|banking)\b""", RegexOption.IGNORE_CASE).containsMatchIn(s))
        if (securityRequest || financeRequest || credentialRequest || protectedUninstall) return Intent("Blocked sensitive action", Risk.BLOCKED, Operation.BLOCK)
        val settings = listOf(
            Regex("""\b(open|show)\s+(wi-?fi|wifi)\s+settings\b""", RegexOption.IGNORE_CASE) to Intent("Open Wi-Fi settings", Risk.SAFE, Operation.OPEN_SETTINGS, settingsAction = Settings.ACTION_WIFI_SETTINGS),
            Regex("""\b(open|show)\s+bluetooth\s+settings\b""", RegexOption.IGNORE_CASE) to Intent("Open Bluetooth settings", Risk.SAFE, Operation.OPEN_SETTINGS, settingsAction = Settings.ACTION_BLUETOOTH_SETTINGS),
            Regex("""\b(open|show)\s+(display|brightness)\s+settings\b""", RegexOption.IGNORE_CASE) to Intent("Open display settings", Risk.SAFE, Operation.OPEN_SETTINGS, settingsAction = Settings.ACTION_DISPLAY_SETTINGS),
            Regex("""\b(open|show)\s+(sound|volume)\s+settings\b""", RegexOption.IGNORE_CASE) to Intent("Open sound settings", Risk.SAFE, Operation.OPEN_SETTINGS, settingsAction = Settings.ACTION_SOUND_SETTINGS),
            Regex("""\b(open|show)\s+app(lication)?\s+settings\b""", RegexOption.IGNORE_CASE) to Intent("Open app settings", Risk.SAFE, Operation.OPEN_SETTINGS, settingsAction = Settings.ACTION_APPLICATION_SETTINGS),
            Regex("""\b(open|show)\s+settings\b""", RegexOption.IGNORE_CASE) to Intent("Open Android settings", Risk.SAFE, Operation.OPEN_SETTINGS, settingsAction = Settings.ACTION_SETTINGS)
        )
        settings.firstOrNull { it.first.containsMatchIn(s) }?.let { return it.second }
        DeviceCommandConfig.percentValue(s, "volume_set")?.let { return Intent("Set media volume", Risk.SAFE, Operation.VOLUME_SET, value = it) }
        DeviceCommandConfig.percentValue(s, "brightness_set")?.let { return Intent("Set screen brightness", Risk.SAFE, Operation.BRIGHTNESS_SET, value = it) }
        // Casual brightness deltas ("brightness badha de thoda", "screen kam karo") — no number needed.
        if (Regex("""\b(brightness|screen)\b""", RegexOption.IGNORE_CASE).containsMatchIn(s) &&
            Regex("""\b(kam(?:\s+karo)?|ghatao|decrease|lower|down|dim(?:\s+kar(?:o|do))?)\b""", RegexOption.IGNORE_CASE).containsMatchIn(s))
            return Intent("Decrease brightness", Risk.SAFE, Operation.BRIGHTNESS_DELTA, value = -1)
        // (down-check intentionally first: "thoda kam" must decrease, not increase)
        if (Regex("""\b(brightness|screen)\b""", RegexOption.IGNORE_CASE).containsMatchIn(s) &&
            Regex("""\b(badha(?:o|do|de)?|badhao|increase|raise|up|zyada|thoda)\b""", RegexOption.IGNORE_CASE).containsMatchIn(s))
            return Intent("Increase brightness", Risk.SAFE, Operation.BRIGHTNESS_DELTA, value = 1)
        // Compatibility aliases keep common Hinglish commands deterministic even if an older on-device vocabulary is loaded.
        if (Regex("""\b(awaaz|sound|volume)\s+(band|mute)\b|^mute(?:\s+(?:karo|kar\s+do|ho\s+jao))?$""", RegexOption.IGNORE_CASE).containsMatchIn(s))
            return Intent("Mute media volume", Risk.SAFE, Operation.VOLUME_MUTE)
        if (Regex("""\b(awaaz|sound|volume)\s+(chalu|unmute)\b|^unmute(?:\s+(?:karo|kar\s+do))?$""", RegexOption.IGNORE_CASE).containsMatchIn(s))
            return Intent("Unmute media volume", Risk.SAFE, Operation.VOLUME_UNMUTE)
        // Compatibility guard for legacy controls; JSON phrase rules remain primary.
        if (Regex("""\b(volume up|increase (?:the )?volume|raise (?:the )?volume|turn (?:the )?volume up|volume badhao|awaaz badhao|sound badhao)\b""", RegexOption.IGNORE_CASE).containsMatchIn(s))
            return Intent("Increase media volume", Risk.SAFE, Operation.VOLUME_DELTA, value = 1)
        if (Regex("""\b(volume down|decrease (?:the )?volume|lower (?:the )?volume|turn (?:the )?volume down|volume kam karo|awaaz kam karo|sound kam karo|volume ghatao)\b""", RegexOption.IGNORE_CASE).containsMatchIn(s))
            return Intent("Decrease media volume", Risk.SAFE, Operation.VOLUME_DELTA, value = -1)
        if (Regex("""\b(turn on|switch on|enable)\s+(?:the\s+)?(torch|flashlight)\b""", RegexOption.IGNORE_CASE).containsMatchIn(s))
            return Intent("Turn torch on", Risk.SAFE, Operation.TORCH, value = 1)
        if (Regex("""\b(turn off|switch off|disable)\s+(?:the\s+)?(torch|flashlight)\b""", RegexOption.IGNORE_CASE).containsMatchIn(s))
            return Intent("Turn torch off", Risk.SAFE, Operation.TORCH, value = 0)
        if (Regex("""\b(torch|flashlight)\s+(on|chalu|jalao|khol)\b""", RegexOption.IGNORE_CASE).containsMatchIn(s))
            return Intent("Turn torch on", Risk.SAFE, Operation.TORCH, value = 1)
        if (Regex("""\b(torch|flashlight)\s+(off|band|bujha)\b""", RegexOption.IGNORE_CASE).containsMatchIn(s))
            return Intent("Turn torch off", Risk.SAFE, Operation.TORCH, value = 0)
        when (DeviceCommandConfig.matchCommand(s)) {
            "volume_up" -> return Intent("Increase media volume", Risk.SAFE, Operation.VOLUME_DELTA, value = 1)
            "volume_down" -> return Intent("Decrease media volume", Risk.SAFE, Operation.VOLUME_DELTA, value = -1)
            "volume_mute" -> return Intent("Mute media volume", Risk.SAFE, Operation.VOLUME_MUTE)
            "volume_unmute" -> return Intent("Unmute media volume", Risk.SAFE, Operation.VOLUME_UNMUTE)
            "torch_on" -> return Intent("Turn torch on", Risk.SAFE, Operation.TORCH, value = 1)
            "torch_off" -> return Intent("Turn torch off", Risk.SAFE, Operation.TORCH, value = 0)
        }
        Regex("""\b(?:set|create)\s+(?:an?\s+)?alarm\s+(?:for\s+)?(\d{1,2})(?::(\d{2}))?\b""", RegexOption.IGNORE_CASE).find(s)?.let {
            val h = it.groupValues[1].toIntOrNull() ?: -1
            val m = it.groupValues[2].ifBlank { "0" }.toIntOrNull() ?: -1
            if (h !in 0..23 || m !in 0..59) return Intent("Alarm time invalid", Risk.BLOCKED, Operation.BLOCK)
            return Intent("Set alarm", Risk.SAFE, Operation.SET_ALARM, target = "%02d:%02d".format(h,m))
        }
        Regex("""\b(?:set|start)\s+(?:a\s+)?timer\s+(?:for\s+)?(\d+)\s*(seconds?|secs?|minutes?|mins?|hours?|hrs?)\b""", RegexOption.IGNORE_CASE).find(s)?.let {
            val n = it.groupValues[1].toIntOrNull()?.coerceIn(1,86400) ?: return Intent("Timer invalid", Risk.BLOCKED, Operation.BLOCK)
            val u = it.groupValues[2].lowercase()
            val sec = when { u.startsWith("hour") || u.startsWith("hr") -> (n*3600).coerceAtMost(86400); u.startsWith("min") -> n*60; else -> n }
            return Intent("Set timer", Risk.SAFE, Operation.SET_TIMER, value = sec.coerceAtMost(86400))
        }
        Regex("""\b(?:call|dial)\s+(\+?[0-9][0-9 .()-]{4,}[0-9])\b""", RegexOption.IGNORE_CASE).find(s)?.let { return Intent("Call " + it.groupValues[1].trim(), Risk.CONFIRM, Operation.DIAL, target = it.groupValues[1].filter { c -> c.isDigit() || c=='+' }) }
        if (Regex("""\b(call|dial)\b""", RegexOption.IGNORE_CASE).containsMatchIn(s)) return Intent("Open dialer for contact", Risk.CONFIRM, Operation.DIAL)
        Regex("""\b(?:sms|text|send (?:a )?message to)\s+(\+?[0-9][0-9 .()-]{4,}[0-9])(?:\s+(?:saying|that|message)\s+(.+))?$""", RegexOption.IGNORE_CASE).find(s)?.let { return Intent("Compose SMS", Risk.CONFIRM, Operation.SMS, target = it.groupValues[1].filter { c -> c.isDigit() || c=='+' } + "\u0000" + it.groupValues[2].trim()) }
        if (Regex("""\b(sms|text)\b""", RegexOption.IGNORE_CASE).containsMatchIn(s)) {
            val body = Regex("""\b(saying|that|message)\s+(.+)$""", RegexOption.IGNORE_CASE).find(s)?.groupValues?.get(2).orEmpty()
            return Intent("Compose SMS", Risk.CONFIRM, Operation.SMS, target = "\u0000" + body)
        }
        Regex("""\buninstall\s+(.+)$""", RegexOption.IGNORE_CASE).find(s)?.let {
            val target = it.groupValues[1].trim().removePrefix("the ").removeSuffix(" app").trim()
            if (target.isNotBlank()) return Intent("Uninstall $target", Risk.CONFIRM, Operation.UNINSTALL, target = target)
        }
        if (Regex("""\b(delete|remove)\b""", RegexOption.IGNORE_CASE).containsMatchIn(s)) return Intent("Delete request", Risk.CONFIRM, Operation.DELETE, target=s)
        val mentionsPlayStore = Regex("""\bplay\s*store\b""", RegexOption.IGNORE_CASE).containsMatchIn(s)
        val requestsInstall = Regex("""\b(?:install|get|download)\b""", RegexOption.IGNORE_CASE).containsMatchIn(s)
        Regex("""\b(?:install|get|download)\s+(.+?)\s+(?:from\s+)?(?:google\s+)?play\s*store\b""", RegexOption.IGNORE_CASE).find(s)?.let {
            val app = it.groupValues[1].trim().removeSurrounding("\\\"").removeSurrounding("'")
            val instructionNoise = Regex("""\b(from|going|search|confirm|then|install|phone|time)\b""", RegexOption.IGNORE_CASE)
                .containsMatchIn(app)
            if (app.isNotBlank() && !instructionNoise) {
                return Intent("Search Play Store for $app", Risk.CONFIRM, Operation.INSTALL_PLAY_STORE, target=app)
            }
            return Intent("Ambiguous Play Store install request", Risk.BLOCKED, Operation.BLOCK, target=app)
        }
        if (mentionsPlayStore && requestsInstall) {
            return Intent("Ambiguous Play Store install request", Risk.BLOCKED, Operation.BLOCK, target=s)
        }
        if (Regex("""\binstall\b""", RegexOption.IGNORE_CASE).containsMatchIn(s)) return Intent("Install request", Risk.CONFIRM, Operation.INSTALL, target=s)
        if (sendTarget.containsMatchIn(s)) return Intent("Open share sheet", Risk.CONFIRM, Operation.SHARE, target=s)
        val appTarget = DeviceCommandConfig.extractAppTarget(s)
        if (!appTarget.isNullOrBlank()) return Intent("Open $appTarget", Risk.SAFE, Operation.OPEN_APP, target = appTarget)
        if (Regex("""\b(call|dial|sms|text|delete|remove|install|uninstall)\b""", RegexOption.IGNORE_CASE).containsMatchIn(s)) return Intent("Unsupported consequential action", Risk.BLOCKED, Operation.BLOCK)
        return null
    }
}