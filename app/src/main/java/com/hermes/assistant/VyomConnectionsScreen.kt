package com.hermes.assistant

import android.app.Activity
import android.content.SharedPreferences
import android.graphics.Typeface
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * M: Connections screen — client channels (call/SMS contacts, WhatsApp,
 * Telegram, Instagram), the Home Assistant link, and an Autopolis
 * pop-up-panel demo. Tokens save only into secureVoicePrefs (on-device);
 * this screen itself can never send a message.
 */
internal class VyomConnectionsScreen(
    private val activity: Activity,
    private val prefs: SharedPreferences,
    private val onOpenContacts: () -> Unit,
    private val onOpenPackage: (String) -> Unit,
    private val autopolisSummary: () -> String,
    private val onShowPanel: (String) -> Unit
) {
    private lateinit var frame: VyomScreenFrame
    private lateinit var status: TextView

    fun show() {
        frame = VyomScreenFrame(
            activity, "CONNECTIONS",
            "CLIENT CHANNELS · HOME ASSISTANT · AUTOPOLIS PANEL",
            VyomDesignSpec.CYAN
        )
        frame.addToBody(frame.note(
            "Vyom inhi channels se clients se baat karta hai. STOP CONTROL sab rokta hai. " +
                "WhatsApp/Instagram me draft khulta hai — Send tum dabate ho. " +
                "Telegram bot send sirf confirmation dialog ke baad jata hai."
        ))

        status = TextView(activity).apply {
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(VyomDesignSpec.TEXT_SECONDARY)
            setPadding(0, frame.dp(4), 0, frame.dp(4))
        }
        frame.addToBody(status, 2)

        channelCard(
            "PHONE CALL + SMS",
            "Owner-approved contacts hi use hote hain (Contacts screen). Naye numbers par hamesha tumhari confirmation mangi jati hai — L3 par bhi.",
            "OPEN CONTACTS"
        ) { onOpenContacts() }

        channelCard(
            "WHATSAPP",
            "Number ya approved contact ka naam bolo, Vyom wa.me chat draft ke saath khol dega. Bhejne ke liye WhatsApp me Send tum dabao.",
            "OPEN WHATSAPP"
        ) { onOpenPackage(ClientConnectors.Channel.WHATSAPP.packageName!!) }

        telegramCard()

        channelCard(
            "INSTAGRAM",
            "Instagram DM ka official auto-send API nahi hai. Vyom app/profile kholega aur message clipboard me copy kar dega.",
            "OPEN INSTAGRAM"
        ) { onOpenPackage(ClientConnectors.Channel.INSTAGRAM.packageName!!) }

        socialSection()
        remoteSkillsSection()
        vyomCallingSection()

        homeAssistantCard()
        autopolisCard()
        frame.show()
    }

    private fun setStatus(text: String, color: Int = VyomDesignSpec.TEXT_SECONDARY) {
        status.text = text
        status.setTextColor(color)
    }

    private fun pill(label: String, primary: Boolean): Button = Button(activity).apply {
        text = label
        VyomTheme.stylePill(this, activity, "cyan", if (primary) "primary" else "secondary")
    }

    private fun input(hint: String, password: Boolean = false, prefill: String = ""): EditText =
        EditText(activity).apply {
            this.hint = hint
            if (prefill.isNotBlank()) setText(prefill)
            isSingleLine = true
            textSize = 14f
            setTextColor(VyomDesignSpec.TEXT_PRIMARY)
            setHintTextColor(VyomDesignSpec.TEXT_SECONDARY)
            inputType = if (password) {
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD or
                    InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            } else {
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            }
            setPadding(0, frame.dp(8), 0, 0)
        }

    private fun bodyText(text: String): TextView = TextView(activity).apply {
        this.text = text
        textSize = 12f
        setTextColor(VyomDesignSpec.TEXT_SECONDARY)
        setPadding(0, frame.dp(4), 0, frame.dp(8))
    }

    private fun channelCard(title: String, body: String, button: String, onClick: () -> Unit) {
        frame.addToBody(frame.sectionLabel(title))
        val card = frame.card(90)
        card.addView(bodyText(body))
        card.addView(pill(button, true).apply { setOnClickListener { onClick() } },
            LinearLayout.LayoutParams(-1, frame.dp(44)))
        frame.addToBody(card, 6)
    }

    private fun telegramCard() {
        frame.addToBody(frame.sectionLabel("TELEGRAM"))
        val card = frame.card(90)
        val tokenState = TextView(activity).apply {
            textSize = 11f
            typeface = Typeface.MONOSPACE
        }
        fun refreshTokenState() {
            val saved = prefs.getString(ClientConnectors.TELEGRAM_TOKEN_PREF, "").orEmpty()
            tokenState.text = if (saved.isBlank()) "BOT TOKEN · NOT SAVED" else "BOT TOKEN · SAVED (${saved.length} chars)"
            tokenState.setTextColor(if (saved.isBlank()) VyomDesignSpec.AMBER else VyomDesignSpec.GREEN)
        }
        refreshTokenState()
        card.addView(tokenState)
        card.addView(bodyText("BotFather se bot token yahan save karo. Numeric chat id par Vyom confirmation ke baad khud bhej sakta hai; @username par chat + clipboard draft khulta hai."))
        val tokenInput = input("Bot token paste karo", password = true)
        card.addView(tokenInput)
        card.addView(pill("SAVE TOKEN", false).apply {
            setOnClickListener {
                val value = tokenInput.text.toString().trim()
                prefs.edit().putString(ClientConnectors.TELEGRAM_TOKEN_PREF, value).apply()
                tokenInput.text.clear()
                refreshTokenState()
                setStatus("TELEGRAM TOKEN SAVED on-device", VyomDesignSpec.GREEN)
            }
        }, LinearLayout.LayoutParams(-1, frame.dp(44)).apply { topMargin = frame.dp(10) })
        card.addView(pill("OPEN TELEGRAM", true).apply {
            setOnClickListener { onOpenPackage(ClientConnectors.Channel.TELEGRAM.packageName!!) }
        }, LinearLayout.LayoutParams(-1, frame.dp(44)).apply { topMargin = frame.dp(8) })
        frame.addToBody(card, 6)
    }

    private fun openWeb(url: String) {
        val target = BrowserUrl.normalize(url) ?: return
        VyomBrowserScreen(activity, target).show()
    }

    private fun socialSection() {
        channelCard(
            "X (TWITTER)",
            "X par trending aur public posts Vyom browser me khol kar padh sakta hai (login tum browser me karoge). Seekhne ke liye bolo: 'X par <topic> trending kya hai' - Vyom web se padh kar memory me save karega.",
            "OPEN X"
        ) { openWeb("https://x.com") }

        channelCard(
            "LINKEDIN",
            "LinkedIn feed/profile browser me khulta hai - login tumhara apna hoga. Vyom bina tumhari confirmation ke kuch post nahi karega.",
            "OPEN LINKEDIN"
        ) { openWeb("https://www.linkedin.com/feed") }

        channelCard(
            "FACEBOOK",
            "Facebook browser me khulta hai - login tumhara apna hoga. Vyom bina confirmation ke kuch post/message nahi karega.",
            "OPEN FACEBOOK"
        ) { openWeb("https://www.facebook.com") }
    }

    private fun remoteSkillsSection() {
        frame.addToBody(frame.sectionLabel("REMOTE SKILLS — NVIDIA · HUGGING FACE"))
        val card = frame.card(90)
        card.addView(bodyText("Ye skills Vyom ke andar install nahi hoti - Vyom inhe dekh kar use karta hai. NVIDIA ke models same saved API key se call hote hain (chat/vision/image tools pehle se inhi par chalte hain). Hugging Face par hazaron free models/spaces hain - browser me kholo, model ka page dekh kar Vyom ko batao, Vyom vahi tareeka istemal karega."))
        fun skillRow(label: String, url: String) {
            card.addView(pill(label, false).apply {
                setOnClickListener { openWeb(url) }
            }, LinearLayout.LayoutParams(-1, frame.dp(44)).apply { topMargin = frame.dp(8) })
        }
        skillRow("NVIDIA MODELS KHOLO", "https://build.nvidia.com/models")
        skillRow("HUGGING FACE MODELS KHOLO", "https://huggingface.co/models")
        skillRow("HUGGING FACE SPACES KHOLO", "https://huggingface.co/spaces")
        frame.addToBody(card, 6)
    }

    private fun vyomCallingSection() {
        frame.addToBody(frame.sectionLabel("VYOM CALLING (BETA)"))
        val card = frame.card(90)
        val state = TextView(activity).apply {
            textSize = 11f
            typeface = Typeface.MONOSPACE
        }
        val lastCallView = TextView(activity).apply {
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(VyomDesignSpec.TEXT_SECONDARY)
        }
        fun settings(): SharedPreferences =
            activity.getSharedPreferences("vyom_settings", android.content.Context.MODE_PRIVATE)
        fun refresh() {
            val on = settings().getBoolean("vyom_calling", false)
            val reg = VyomCalling.isRegistered(activity)
            state.text = "VYOM CALLING · " + if (on && reg) "ON (registered)" else if (on) "ON hai par registered NAHI — phone permission do" else if (reg) "REGISTERED hai, toggle OFF hai" else "OFF (registered nahi)"
            state.setTextColor(if (on && reg) VyomDesignSpec.GREEN else VyomDesignSpec.TEXT_SECONDARY)
            val lastNum = settings().getString("last_call_number", "").orEmpty()
            val lastDur = settings().getLong("last_call_duration", 0L)
            lastCallView.text = if (lastNum.isBlank()) "LAST CALL · abhi tak koi nahi"
                else "LAST CALL · $lastNum · ${lastDur}s"
        }
        refresh()
        card.addView(state)
        card.addView(lastCallView)
        card.addView(bodyText("ON karne par Vyom apna khud ka calling account register karega aur calls Vyom Calling se lagengi (system dialer fallback hamesha maujood hai). Incoming calls abhi supported nahi hain - beta hai, device par test karke batao. Call lagte hi WhatsApp-jaisi in-app call screen khulegi (timer, mute, speaker, END) - bilkul WhatsApp wala feel."))
        card.addView(pill("TOGGLE VYOM CALLING", true).apply {
            setOnClickListener {
                val prefs = settings()
                val turningOn = !prefs.getBoolean("vyom_calling", false)
                if (turningOn) {
                    val hasPhonePerm = activity.checkSelfPermission(android.Manifest.permission.MANAGE_OWN_CALLS) == android.content.pm.PackageManager.PERMISSION_GRANTED
                    if (!hasPhonePerm) {
                        // V: register() needs MANAGE_OWN_CALLS; ask first instead of silently failing.
                        activity.requestPermissions(arrayOf(android.Manifest.permission.MANAGE_OWN_CALLS, android.Manifest.permission.CALL_PHONE), 9107)
                        setStatus("Phone permission maang rahe hain — Allow karo, Vyom Calling khud ON ho jayega.", VyomDesignSpec.AMBER)
                        return@setOnClickListener
                    }
                    val msg = VyomCalling.register(activity)
                    if (msg.startsWith("Vyom Calling registered")) prefs.edit().putBoolean("vyom_calling", true).apply()
                    setStatus(msg, VyomDesignSpec.TEXT_PRIMARY)
                    android.widget.Toast.makeText(activity, msg, android.widget.Toast.LENGTH_LONG).show()
                } else {
                    val msg = VyomCalling.unregister(activity)
                    prefs.edit().putBoolean("vyom_calling", false).apply()
                    setStatus(msg, VyomDesignSpec.TEXT_PRIMARY)
                    android.widget.Toast.makeText(activity, msg, android.widget.Toast.LENGTH_LONG).show()
                }
                refresh()
            }
        }, LinearLayout.LayoutParams(-1, frame.dp(44)).apply { topMargin = frame.dp(8) })
        frame.addToBody(card, 6)
    }

    private fun homeAssistantCard() {
        frame.addToBody(frame.sectionLabel("HOME ASSISTANT"))
        val card = frame.card(90)
        card.addView(bodyText("Perfect home role ke liye apna HA link do — jaise http://192.168.1.50:8123 — aur Profile > Security se bana long-lived token. Vyom /api/ se status check karega; token sirf is phone par save hota hai."))
        val urlInput = input("HA URL", prefill = prefs.getString(ClientConnectors.HA_URL_PREF, "").orEmpty())
        val tokenInput = input("Long-lived access token", password = true,
            prefill = prefs.getString(ClientConnectors.HA_TOKEN_PREF, "").orEmpty())
        card.addView(urlInput)
        card.addView(tokenInput)
        card.addView(pill("SAVE HA LINK", false).apply {
            setOnClickListener {
                prefs.edit()
                    .putString(ClientConnectors.HA_URL_PREF, urlInput.text.toString().trim())
                    .putString(ClientConnectors.HA_TOKEN_PREF, tokenInput.text.toString().trim())
                    .apply()
                setStatus("HOME ASSISTANT LINK SAVED", VyomDesignSpec.GREEN)
            }
        }, LinearLayout.LayoutParams(-1, frame.dp(44)).apply { topMargin = frame.dp(10) })
        card.addView(pill("TEST CONNECTION", true).apply {
            setOnClickListener { testHomeAssistant(urlInput.text.toString(), tokenInput.text.toString()) }
        }, LinearLayout.LayoutParams(-1, frame.dp(44)).apply { topMargin = frame.dp(8) })
        frame.addToBody(card, 6)
    }

    private fun testHomeAssistant(url: String, token: String) {
        setStatus("HOME ASSISTANT check ho raha hai...")
        Thread {
            val reply = try {
                val full = ClientConnectors.homeAssistantUrl(url, "/api/")
                if (full == null) {
                    "URL valid nahi hai - http:// ya https:// se shuru karo (jaise http://192.168.1.50:8123)."
                } else {
                    val conn = (URL(full).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 8000
                        readTimeout = 8000
                        if (token.isNotBlank()) {
                            setRequestProperty("Authorization", "Bearer ${token.trim()}")
                        }
                        setRequestProperty("Content-Type", "application/json")
                    }
                    val code = conn.responseCode
                    val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                        ?.bufferedReader()?.use { it.readText() }.orEmpty()
                    conn.disconnect()
                    if (code in 200..299) {
                        val msg = runCatching { JSONObject(text).optString("message", "OK") }.getOrDefault("OK")
                        "HOME ASSISTANT OK - $msg"
                    } else {
                        "HA fail (HTTP $code): ${text.take(140)}"
                    }
                }
            } catch (e: Exception) {
                "HA connect fail: ${e.message ?: e.javaClass.simpleName}"
            }
            activity.runOnUiThread {
                if (!activity.isDestroyed) {
                    setStatus(reply, if (reply.startsWith("HOME ASSISTANT OK")) VyomDesignSpec.GREEN else VyomDesignSpec.ROSE)
                }
            }
        }.start()
    }

    private fun autopolisCard() {
        frame.addToBody(frame.sectionLabel("AUTOPOLIS"))
        val card = frame.card(90)
        card.addView(bodyText(autopolisSummary()))
        card.addView(pill("POP-UP PANEL DIKHAO — KISI BHI SCREEN PAR", true).apply {
            setOnClickListener { onShowPanel(autopolisSummary()) }
        }, LinearLayout.LayoutParams(-1, frame.dp(44)))
        frame.addToBody(card, 6)
    }
}
