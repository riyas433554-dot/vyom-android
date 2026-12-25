package com.hermes.assistant

import java.net.URLEncoder

/**
 * M: client-channel registry — one place defines how Vyom reaches people.
 *
 * - Phone call / SMS stay on the existing telecom executor under
 *   [TelecomSafetyPolicy] (STOP CONTROL, owner-approved contacts, quotas).
 * - WhatsApp / Instagram use official deep links only: the owner's message
 *   opens pre-filled as a draft and the OWNER taps Send inside that app.
 *   No unofficial API, no silent auto-send (none exists for personal
 *   WhatsApp/Instagram accounts).
 * - Telegram can deep-link to a user, or — with the owner's own Bot API
 *   token saved on-device — send for real, but only behind an explicit
 *   confirmation dialog in the executor.
 * - Home Assistant is reached over its local REST API with the owner's
 *   long-lived token (status reads in this batch).
 *
 * Pure builders/validators only (no Android types) so every URL shape is
 * unit-testable. Execution lives in MainActivity behind the same gates.
 */
internal object ClientConnectors {

    const val TELEGRAM_TOKEN_PREF = "telegram_bot_token"
    const val HA_URL_PREF = "ha_base_url"
    const val HA_TOKEN_PREF = "ha_token"

    enum class Channel(val id: String, val title: String, val packageName: String?) {
        CALL("call", "Phone call", null),
        SMS("sms", "SMS", null),
        WHATSAPP("whatsapp", "WhatsApp", "com.whatsapp"),
        TELEGRAM("telegram", "Telegram", "org.telegram.messenger"),
        INSTAGRAM("instagram", "Instagram", "com.instagram.android"),
        HOME_ASSISTANT("homeNow", "Home Assistant", null);

        companion object {
            fun byId(id: String): Channel? = entries.singleOrNull { it.id == id.lowercase() }
        }
    }

    /** How a send is authorized before anything leaves the device. */
    enum class SendGate {
        /** Decide via TelecomSafetyPolicy (calls/SMS). */
        TELECOM_POLICY,

        /** Target app opens with the draft; the owner taps Send there. */
        OWNER_TAPS_SEND,

        /** Real API send — an explicit owner confirmation dialog runs first. */
        CONFIRM_DIALOG_FIRST,

        /** Opens the app/profile only (no DM API exists); message goes to the clipboard. */
        OPEN_ONLY
    }

    fun gateFor(channel: Channel): SendGate = when (channel) {
        Channel.CALL, Channel.SMS -> SendGate.TELECOM_POLICY
        Channel.WHATSAPP -> SendGate.OWNER_TAPS_SEND
        Channel.TELEGRAM -> SendGate.CONFIRM_DIALOG_FIRST
        Channel.INSTAGRAM -> SendGate.OPEN_ONLY
        Channel.HOME_ASSISTANT -> SendGate.OPEN_ONLY // status reads only in this batch
    }

    private fun enc(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    /**
     * Digits for wa.me: canonical() strips +91/0 prefixes, so an Indian
     * 10-digit mobile gets 91 restored here (wa.me needs a country code).
     */
    fun whatsappDigits(rawNumber: String): String? {
        val digits = TelecomSafetyPolicy.canonical(rawNumber) ?: return null
        return when {
            digits.length == 10 && digits[0] in '6'..'9' -> "91$digits"
            digits.length in 11..15 -> digits
            else -> null
        }
    }

    /** wa.me click-to-chat URL with the owner's message pre-filled as a draft. */
    fun whatsappChatUrl(rawNumber: String, message: String): String? {
        val digits = whatsappDigits(rawNumber) ?: return null
        if (message.isBlank() || message.length > 1600) return null
        return "https://wa.me/$digits?text=${enc(message)}"
    }

    fun smsUri(rawNumber: String, message: String): String? {
        val digits = TelecomSafetyPolicy.canonical(rawNumber) ?: return null
        if (message.length > 1600) return null
        return "smsto:$digits" + if (message.isBlank()) "" else "?body=${enc(message)}"
    }

    fun callUri(rawNumber: String): String? {
        val digits = TelecomSafetyPolicy.canonical(rawNumber) ?: return null
        return "tel:$digits"
    }

    private val telegramUsername = Regex("""[A-Za-z][A-Za-z0-9_]{4,31}""")
    private val instagramUsername = Regex("""[A-Za-z0-9._]{1,30}""")

    fun telegramUserUrl(raw: String): String? {
        val user = raw.trim().removePrefix("@")
        return if (telegramUsername.matches(user)) "https://t.me/$user" else null
    }

    fun isTelegramChatId(raw: String): Boolean {
        val chat = raw.trim().removePrefix("@")
        return chat.length in 5..15 && chat.all { it.isDigit() }
    }

    fun telegramSendUrl(botToken: String, chatId: String): String? {
        val token = botToken.trim()
        if (token.length !in 20..80 || token.any { it.isWhitespace() }) return null
        if (!isTelegramChatId(chatId)) return null
        return "https://api.telegram.org/bot$token/sendMessage"
    }

    /** Hand-built JSON body (org.json stays out of the pure layer for tests). */
    fun telegramSendBody(chatId: String, message: String): String {
        fun esc(v: String): String = buildString {
            for (c in v) when (c) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (c < ' ') append(String.format("\\u%04x", c.code)) else append(c)
            }
        }
        val chat = chatId.trim().removePrefix("@")
        return "{\"chat_id\":\"${esc(chat)}\",\"text\":\"${esc(message)}\"}"
    }

    fun instagramUserUrl(raw: String): String? {
        val user = raw.trim().removePrefix("@")
        return if (isInstagramUsername(user)) "https://www.instagram.com/$user/" else null
    }

    fun instagramAppUri(raw: String): String? {
        val user = raw.trim().removePrefix("@")
        return if (isInstagramUsername(user)) "instagram://user?username=$user" else null
    }

    fun isInstagramUsername(user: String): Boolean =
        instagramUsername.matches(user) && !user.startsWith(".") && !user.endsWith(".")

    /**
     * Joins a Home Assistant base URL with an API path. LAN http is allowed
     * (typical local hub); credentials never ride inside the URL — the
     * long-lived token goes in the Authorization header instead.
     */
    fun homeAssistantUrl(rawBase: String, path: String): String? {
        val base = rawBase.trim().trimEnd('/')
        if (base.isBlank() || base.any { it.isWhitespace() }) return null
        if (!base.startsWith("https://") && !base.startsWith("http://")) return null
        val host = base.substringAfter("://").substringBefore('/').substringBefore(':')
        if (host.isBlank()) return null
        return base + if (path.startsWith("/")) path else "/$path"
    }

    // N: Home Assistant control - allowlisted services only. The executor still
    // runs an owner confirmation dialog before any of these is called.

    private val haEntity = Regex("""[a-z][a-z0-9_]*\.[a-z0-9_]+""")
    private val haServices = setOf(
        "light.turn_on", "light.turn_off", "light.toggle",
        "switch.turn_on", "switch.turn_off", "switch.toggle",
        "fan.turn_on", "fan.turn_off", "fan.toggle"
    )

    fun isValidHomeAssistantEntity(raw: String): Boolean = haEntity.matches(raw.trim())

    fun isValidHomeAssistantService(raw: String): Boolean = haServices.contains(raw.trim())

    /** REST service-call URL. Null for anything outside the allowlist. */
    fun homeAssistantServiceUrl(rawBase: String, service: String): String? {
        if (!isValidHomeAssistantService(service)) return null
        val domain = service.substringBefore('.')
        val action = service.substringAfter('.')
        return homeAssistantUrl(rawBase, "/api/services/$domain/$action")
    }

    /** service-call JSON body; the entity id is validated by the caller. */
    fun homeAssistantServiceBody(entityId: String): String =
        "{\"entity_id\":\"${entityId.trim()}\"}"
}
