package com.hermes.assistant

import android.app.Activity
import android.app.Dialog
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.telecom.DisconnectCause
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/**
 * S: WhatsApp-style in-app call screen for calls placed through the
 * Vyom Calling self-managed account. Shows the callee, live status /
 * duration timer, and mute / speaker / end controls that act on the
 * real Telecom Connection held by VyomConnectionService. Video is
 * honestly not available yet (placeholder button explains). When the
 * call ends - by button or remotely - the screen shows a summary and
 * reports (durationSec, connected) back so MainActivity can remember
 * the call as part of Vyom's personality learning.
 */
internal class VyomCallScreen(
    private val activity: Activity,
    private val number: String,
    private val onEnded: (durationSec: Long, connected: Boolean) -> Unit
) {
    private var dialog: Dialog? = null
    private val handler = Handler(Looper.getMainLooper())
    private var shownAt = 0L
    private var everConnected = false
    private var finished = false
    private var muted = false
    private var speakerOn = false

    private lateinit var statusView: TextView
    private lateinit var hintView: TextView
    private lateinit var muteButton: TextView
    private lateinit var speakerButton: TextView
    private lateinit var controlsRow: LinearLayout

    private fun dp(value: Int): Int =
        (value * activity.resources.displayMetrics.density).toInt()

    private fun audioManager(): AudioManager? =
        activity.getSystemService(AudioManager::class.java)

    fun show() {
        if (activity.isFinishing || activity.isDestroyed) return
        shownAt = System.currentTimeMillis()
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(VyomDesignSpec.BACKGROUND)
            setPadding(dp(24), dp(48), dp(24), dp(32))
        }
        val initials = number.filter { it.isLetterOrDigit() }.take(2).uppercase().ifBlank { "Vy" }
        val avatar = TextView(activity).apply {
            text = initials
            textSize = 30f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(VyomDesignSpec.TEXT_PRIMARY)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(VyomDesignSpec.VIOLET)
            }
        }
        root.addView(avatar, LinearLayout.LayoutParams(dp(104), dp(104)))
        root.addView(TextView(activity).apply {
            text = number
            textSize = 25f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(VyomDesignSpec.TEXT_PRIMARY)
            setPadding(0, dp(20), 0, dp(4))
        })
        statusView = TextView(activity).apply {
            text = "Calling…"
            textSize = 16f
            setTextColor(VyomDesignSpec.TEXT_SECONDARY)
        }
        root.addView(statusView)
        hintView = TextView(activity).apply {
            text = "Video calling abhi beta me nahi hai - voice call chal rahi hai."
            textSize = 12f
            setTextColor(VyomDesignSpec.AMBER)
            visibility = View.GONE
            setPadding(0, dp(10), 0, 0)
        }
        root.addView(hintView)
        root.addView(View(activity), LinearLayout.LayoutParams(-1, 0, 1f))
        controlsRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        muteButton = roundButton("MUTE", VyomDesignSpec.GLASS, VyomDesignSpec.TEXT_PRIMARY)
        muteButton.setOnClickListener { toggleMute() }
        speakerButton = roundButton("SPEAKER", VyomDesignSpec.GLASS, VyomDesignSpec.TEXT_PRIMARY)
        speakerButton.setOnClickListener { toggleSpeaker() }
        val videoButton = roundButton("VIDEO", VyomDesignSpec.GLASS, VyomDesignSpec.TEXT_PRIMARY)
        videoButton.setOnClickListener {
            if (finished) return@setOnClickListener
            hintView.visibility = View.VISIBLE
            handler.postDelayed({ hintView.visibility = View.GONE }, 2600L)
        }
        controlsRow.addView(muteButton)
        controlsRow.addView(speakerButton)
        controlsRow.addView(videoButton)
        root.addView(controlsRow)
        val endButton = roundButton("END", VyomDesignSpec.ROSE, VyomDesignSpec.TEXT_PRIMARY, 72)
        endButton.setOnClickListener { finishCall(endedByUser = true) }
        root.addView(endButton, LinearLayout.LayoutParams(-2, -2).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            topMargin = dp(22)
        })
        dialog = Dialog(activity).apply {
            setCancelable(false)
            setCanceledOnTouchOutside(false)
            setContentView(root)
            window?.setLayout(-1, -1)
            window?.setBackgroundDrawable(ColorDrawable(VyomDesignSpec.BACKGROUND))
        }
        dialog?.show()
        handler.post(pollRunnable)
    }

    private val pollRunnable = object : Runnable {
        override fun run() {
            if (finished) return
            val connection = VyomConnectionService.activeConnection
            val connectedAt = VyomConnectionService.connectedAtMillis
            if (connection != null) {
                if (connectedAt > 0L) {
                    everConnected = true
                    statusView.text = formatDuration((System.currentTimeMillis() - connectedAt) / 1000)
                } else {
                    statusView.text = "Calling…"
                }
                handler.postDelayed(this, 400L)
                return
            }
            val waitedSec = (System.currentTimeMillis() - shownAt) / 1000
            if (!everConnected && waitedSec < 5) {
                // Telecom may still be binding the service; give it a grace window.
                handler.postDelayed(this, 400L)
            } else {
                finishCall(endedByUser = false)
            }
        }
    }

    private fun finishCall(endedByUser: Boolean) {
        if (finished) return
        finished = true
        handler.removeCallbacks(pollRunnable)
        val connectedAt = VyomConnectionService.connectedAtMillis
        val durationSec = if (connectedAt > 0L) {
            ((System.currentTimeMillis() - connectedAt) / 1000).coerceAtLeast(0)
        } else {
            0L
        }
        val connected = everConnected || connectedAt > 0L
        if (endedByUser) {
            try {
                VyomConnectionService.activeConnection?.setDisconnected(
                    DisconnectCause(DisconnectCause.LOCAL, "Vyom call ended")
                )
            } catch (_: Exception) { }
        }
        restoreAudio()
        controlsRow.alpha = 0.35f
        statusView.text = if (connected) {
            "Call ended · ${formatDuration(durationSec)}"
        } else {
            "Call connect nahi hua"
        }
        handler.postDelayed({
            try { dialog?.dismiss() } catch (_: Exception) { }
            dialog = null
            onEnded(durationSec, connected)
        }, 1200L)
    }

    private fun toggleMute() {
        if (finished) return
        muted = !muted
        try { audioManager()?.setMicrophoneMute(muted) } catch (_: Exception) { }
        styleToggle(muteButton, muted)
        muteButton.text = if (muted) "MUTED" else "MUTE"
    }

    @Suppress("DEPRECATION")
    private fun toggleSpeaker() {
        if (finished) return
        speakerOn = !speakerOn
        try { audioManager()?.setSpeakerphoneOn(speakerOn) } catch (_: Exception) { }
        styleToggle(speakerButton, speakerOn)
    }

    @Suppress("DEPRECATION")
    private fun restoreAudio() {
        try {
            val manager = audioManager() ?: return
            if (muted) manager.setMicrophoneMute(false)
            if (speakerOn) manager.setSpeakerphoneOn(false)
            muted = false
            speakerOn = false
        } catch (_: Exception) { }
    }

    private fun styleToggle(button: TextView, on: Boolean) {
        button.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (on) VyomDesignSpec.CYAN else VyomDesignSpec.GLASS)
        }
        button.setTextColor(if (on) VyomDesignSpec.BACKGROUND else VyomDesignSpec.TEXT_PRIMARY)
    }

    private fun roundButton(label: String, fill: Int, textColor: Int, sizeDp: Int = 64): TextView =
        TextView(activity).apply {
            text = label
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(textColor)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(fill)
            }
            layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)).apply {
                leftMargin = dp(10)
                rightMargin = dp(10)
            }
        }

    private fun formatDuration(totalSec: Long): String {
        val s = totalSec.coerceAtLeast(0)
        val h = s / 3600
        val m = (s % 3600) / 60
        val sec = s % 60
        return if (h > 0) String.format("%d:%02d:%02d", h, m, sec)
        else String.format("%d:%02d", m, sec)
    }
}
