package com.hermes.assistant

import android.app.Activity
import android.os.Bundle
import android.graphics.Color
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private lateinit var orb: OrbSurfaceView
    private lateinit var status: TextView
    private lateinit var pairingInput: EditText
    private lateinit var chatInput: EditText
    private lateinit var transcript: TextView
    private lateinit var transcriptScroll: ScrollView
    private lateinit var pairButton: Button
    private lateinit var sendButton: Button
    private lateinit var api: VyomApiClient
    private val io = Executors.newSingleThreadExecutor()
    private val messageQueue = ChatMessageQueue()
    private var activityDestroyed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        api = VyomApiClient(applicationContext)

        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK

        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            fitsSystemWindows = true
        }

        orb = OrbSurfaceView(this).apply {
            isClickable = false
            isFocusable = false
            setOrbMode(0)
        }

        status = TextView(this).apply {
            text = "VYOM  •  CONNECTING"
            textSize = 9f
            letterSpacing = 0.20f
            setTextColor(Color.rgb(0, 190, 255))
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
        }

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(18))
            setBackgroundColor(Color.argb(225, 8, 12, 20))
        }

        pairingInput = EditText(this).apply {
            hint = "First-time pairing code"
            setSingleLine(true)
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            textSize = 14f
        }
        pairButton = Button(this).apply {
            text = "CONNECT VYOM"
            setOnClickListener { pair() }
        }
        transcript = TextView(this).apply {
            text = "Hermes chat will appear here."
            textSize = 14f
            setTextColor(Color.WHITE)
            setPadding(0, dp(8), 0, dp(8))
        }
        transcriptScroll = ScrollView(this).apply {
            isFillViewport = true
            addView(transcript)
        }
        chatInput = EditText(this).apply {
            hint = "Message Hermes..."
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            textSize = 14f
        }
        sendButton = Button(this).apply {
            text = "SEND"
            isEnabled = false
            setOnClickListener { sendMessage() }
        }

        panel.addView(pairingInput, LinearLayout.LayoutParams(-1, dp(48)))
        panel.addView(pairButton, LinearLayout.LayoutParams(-1, dp(48)))
        panel.addView(transcriptScroll, LinearLayout.LayoutParams(-1, dp(190)))
        panel.addView(chatInput, LinearLayout.LayoutParams(-1, dp(52)))
        panel.addView(sendButton, LinearLayout.LayoutParams(-1, dp(46)))

        root.addView(orb, FrameLayout.LayoutParams(1, 1, Gravity.CENTER))
        root.addView(status, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = dp(12)
        })
        root.addView(panel, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        setContentView(root)

        root.post {
            val size = (minOf(root.width, root.height) * 0.60f).toInt()
            orb.layoutParams = (orb.layoutParams as FrameLayout.LayoutParams).apply {
                width = size
                height = size
                gravity = Gravity.CENTER
            }
        }

        if (api.hasPairingCode()) {
            status.text = "VYOM  •  RECONNECTING"
            io.execute {
                try {
                    api.reconnect()
                    postToUi {
                        status.text = "VYOM  •  READY"
                        sendButton.isEnabled = true
                        pairingInput.visibility = View.GONE
                        pairButton.visibility = View.GONE
                    }
                } catch (error: Exception) {
                    postToUi { status.text = "VYOM  •  PAIRING REQUIRED" }
                }
            }
        }
    }

    private fun pair() {
        val code = pairingInput.text.toString().trim()
        if (code.isBlank()) {
            status.text = "VYOM  •  ENTER PAIRING CODE"
            return
        }
        pairButton.isEnabled = false
        status.text = "VYOM  •  CONNECTING"
        io.execute {
            try {
                api.pair(code)
                postToUi {
                    status.text = "VYOM  •  READY"
                    pairingInput.visibility = View.GONE
                    pairButton.visibility = View.GONE
                    sendButton.isEnabled = true
                    transcript.text = "Connected to Hermes.\n"
                }
            } catch (error: Exception) {
                postToUi {
                    status.text = "VYOM  •  CONNECTION FAILED"
                    transcript.text = error.message ?: "Could not connect to Hermes."
                    pairButton.isEnabled = true
                }
            }
        }
    }

    private fun sendMessage() {
        val message = chatInput.text.toString().trim()
        if (message.isBlank() || !sendButton.isEnabled) return

        messageQueue.enqueue(message)
        chatInput.setText("")
        renderTranscript()
        processNextMessage()
    }

    private fun processNextMessage() {
        val next = messageQueue.startNext() ?: return
        status.text = "VYOM  •  THINKING"
        renderTranscript()

        io.execute {
            try {
                val reply = api.chat(next.text)
                postToUi {
                    messageQueue.complete(next.id, reply)
                    renderTranscript()
                    status.text = if (messageQueue.hasPending()) "VYOM  •  QUEUED" else "VYOM  •  READY"
                    processNextMessage()
                }
            } catch (error: Exception) {
                postToUi {
                    messageQueue.fail(next.id, error.message ?: "Request failed")
                    renderTranscript()
                    status.text = if (messageQueue.hasPending()) "VYOM  •  QUEUED" else "VYOM  •  READY"
                    processNextMessage()
                }
            }
        }
    }

    private fun renderTranscript() {
        val messages = messageQueue.snapshot()
        val output = SpannableStringBuilder()
        if (messages.isEmpty()) {
            output.append("Hermes chat will appear here.")
        } else {
            messages.forEach { message ->
                output.append("You: ").append(message.text).append('\n')
                when (message.status) {
                    ChatMessageStatus.QUEUED -> output.append("Status: queued\n")
                    ChatMessageStatus.RUNNING -> output.append("Status: running\n")
                    ChatMessageStatus.DONE -> {
                        output.append("Status: done\nHermes: ")
                        output.append(MarkdownRenderer.render(message.reply.orEmpty()))
                        output.append('\n')
                    }
                    ChatMessageStatus.ERROR -> {
                        output.append("Status: error\nError: ")
                        output.append(message.error ?: "Request failed")
                        output.append('\n')
                    }
                }
                output.append('\n')
            }
        }
        transcript.text = output
        transcriptScroll.post { transcriptScroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun postToUi(action: () -> Unit) {
        if (activityDestroyed) return
        runOnUiThread {
            if (!activityDestroyed) action()
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    override fun onPause() {
        if (::orb.isInitialized) orb.onPause()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        if (::orb.isInitialized) orb.onResume()
    }

    override fun onDestroy() {
        activityDestroyed = true
        io.shutdownNow()
        super.onDestroy()
    }
}
