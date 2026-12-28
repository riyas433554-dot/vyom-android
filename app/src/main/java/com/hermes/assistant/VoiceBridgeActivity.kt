package com.hermes.assistant

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/**
 * X2: transparent bridge activity. Jab VyomOrbService ko live MainActivity instance
 * nahi milta (app process band), ye invisible activity MainActivity ko jagati hai
 * voice/chat extra ke saath aur turant finish ho jaati hai — user ko sirf ek baar
 * app dikhega, uske baad orb ke Bolo/Chat in-place kaam karenge.
 */
internal class VoiceBridgeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val mode = intent.getStringExtra("vyom_bridge_mode").orEmpty()
        val text = intent.getStringExtra("vyom_bridge_text").orEmpty()
        when {
            mode == "voice" && MainActivity.orbStartVoice() -> Unit
            mode == "chat" && text.isNotBlank() && MainActivity.orbSendChat(text) -> Unit
            else -> {
                val launch = Intent(this, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    if (mode == "voice") putExtra("vyom_voice", true)
                    if (mode == "chat" && text.isNotBlank()) putExtra("vyom_chat_text", text)
                }
                startActivity(launch)
            }
        }
        finish()
    }
}
