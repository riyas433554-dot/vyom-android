package com.hermes.assistant

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.json.JSONArray

/**
 * Live Agent Activity panel: SEND TRACE lines + recent audit actions, refreshed
 * while the dialog is open (750ms tick). Read-only; every string is sanitized
 * again before display. Replaces the "only after the fact" diagnostics view for
 * day-to-day watching of what Vyom is doing right now.
 */
internal class VyomActivityDialog(
    private val activity: Activity,
    private val traceProvider: () -> List<String>,
    private val eventsProvider: () -> String,
    private val onNavigate: (String) -> Unit
) {
    private val density = activity.resources.displayMetrics.density
    private fun dp(value: Int): Int = (value * density).toInt()
    private lateinit var dialog: Dialog
    private lateinit var traceList: LinearLayout
    private lateinit var actionsList: LinearLayout
    private val handler = Handler(Looper.getMainLooper())
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)
    private var renderedTraceCount = -1
    private var renderedActionsKey = ""

    private val ticker = object : Runnable {
        override fun run() {
            if (!::dialog.isInitialized || !dialog.isShowing) return
            render()
            handler.postDelayed(this, 750L)
        }
    }

    fun show() {
        dialog = Dialog(activity)
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(14))
            background = GradientDrawable().apply {
                setColor(0xFF111114.toInt())
                cornerRadius = dp(26).toFloat()
                setStroke(dp(1), Color.argb(110, Color.red(VyomDesignSpec.CYAN), Color.green(VyomDesignSpec.CYAN), Color.blue(VyomDesignSpec.CYAN)))
            }
        }
        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(TextView(activity).apply {
            text = "LIVE ACTIVITY"
            textSize = 21f
            letterSpacing = 0.12f
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            setTextColor(VyomDesignSpec.TEXT_PRIMARY)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        header.addView(TextView(activity).apply {
            text = "FULL AUDIT ›"
            textSize = 13f
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            setTextColor(VyomDesignSpec.TEXT_SECONDARY)
            setPadding(dp(12), dp(6), dp(8), dp(6))
            setOnClickListener { dialog.dismiss(); onNavigate("audit") }
        })
        header.addView(TextView(activity).apply {
            text = "CLOSE"
            textSize = 13f
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            setTextColor(VyomDesignSpec.CYAN)
            setPadding(dp(4), dp(6), dp(4), dp(6))
            setOnClickListener { dialog.dismiss() }
        })
        root.addView(header)
        root.addView(TextView(activity).apply {
            text = "SEND TRACE + AUDIT · REFRESHES EVERY 0.75s WHILE OPEN"
            textSize = 11f
            setTextColor(VyomDesignSpec.TEXT_SECONDARY)
            setPadding(0, dp(2), 0, dp(10))
        })

        root.addView(sectionLabel("AGENT TRACE"))
        val traceScroll = ScrollView(activity).apply { isFillViewport = true }
        traceList = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        traceScroll.addView(traceList)
        root.addView(traceScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        root.addView(sectionLabel("RECENT ACTIONS"))
        val actionsScroll = ScrollView(activity).apply { isFillViewport = true }
        actionsList = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        actionsScroll.addView(actionsList)
        root.addView(actionsScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        dialog.setContentView(root)
        dialog.setOnDismissListener { handler.removeCallbacksAndMessages(null) }
        dialog.show()
        dialog.window?.setLayout(
            (activity.resources.displayMetrics.widthPixels * 0.94).toInt(),
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        render()
        handler.postDelayed(ticker, 750L)
    }

    private fun sectionLabel(text: String) = TextView(activity).apply {
        this.text = text
        textSize = 12f
        letterSpacing = 0.14f
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        setTextColor(VyomDesignSpec.TEXT_SECONDARY)
        setPadding(0, dp(8), 0, dp(4))
    }

    private fun render() {
        val trace = traceProvider().takeLast(40)
        if (trace.size != renderedTraceCount) {
            renderedTraceCount = trace.size
            traceList.removeAllViews()
            if (trace.isEmpty()) {
                traceList.addView(emptyLine("No trace yet — lines appear as Vyom acts."))
            } else {
                trace.forEach { line -> traceList.addView(traceLine(line)) }
            }
            traceScrollToBottom()
        }
        val rawEvents = eventsProvider()
        if (rawEvents != renderedActionsKey) {
            renderedActionsKey = rawEvents
            actionsList.removeAllViews()
            val events = parseEvents(rawEvents).takeLast(15).asReversed()
            if (events.isEmpty()) {
                actionsList.addView(emptyLine("No actions recorded yet."))
            } else { events.forEach { e -> actionsList.addView(actionLine(e)) } }
        }
    }

    private fun emptyLine(text: String) = TextView(activity).apply {
        this.text = text
        textSize = 12f
        setTextColor(VyomDesignSpec.TEXT_SECONDARY)
        setPadding(0, dp(4), 0, dp(4))
    }

    private fun traceLine(raw: String): TextView {
        val clean = VyomAuditPolicy.sanitize(raw)
        val parts = clean.split(" ")
        val ts = parts.getOrNull(0)?.toLongOrNull()
        val event = parts.getOrNull(2) ?: clean
        val panel = clean.substringAfter("panel=", "").substringBefore(" ", "")
        val stamp = ts?.let { timeFormat.format(Date(it)) } ?: "--:--:--"
        return TextView(activity).apply {
            text = if (panel.isBlank()) "$stamp  $event" else "$stamp  $event  · $panel"
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(traceAccent(event))
            setPadding(0, dp(2), 0, dp(2))
        }
    }

    private fun actionLine(event: org.json.JSONObject): TextView {
        val at = VyomAuditPolicy.sanitize(event.optString("at"))
        val action = VyomAuditPolicy.sanitize(event.optString("action"))
        val result = VyomAuditPolicy.sanitize(event.optString("result"))
        val stamp = at.substringAfter("T", at).take(8)
        return TextView(activity).apply {
            text = "$stamp  $action → $result"
            textSize = 12f
            setTextColor(resultAccent(result))
            setPadding(0, dp(3), 0, dp(3))
        }
    }

    private fun traceAccent(event: String): Int {
        val e = event.lowercase(Locale.US)
        return when {
            "sent" in e -> VyomDesignSpec.GREEN
            "confirm" in e -> VyomDesignSpec.AMBER
            "blocked" in e || "failed" in e || "denied" in e || "unresolved" in e || "stopped" in e -> VyomDesignSpec.ROSE
            "send" in e -> VyomDesignSpec.CYAN
            else -> VyomDesignSpec.TEXT_SECONDARY
        }
    }

    private fun resultAccent(result: String): Int {
        val r = result.lowercase(Locale.US)
        return when {
            "sent" in r || "placed" in r || "enabled" == r || "completed" in r -> VyomDesignSpec.GREEN
            "blocked" in r || "failed" in r || "cancelled" in r || "denied" in r || "unresolved" in r -> VyomDesignSpec.ROSE
            "confirm" in r || "allow" in r -> VyomDesignSpec.AMBER
            else -> VyomDesignSpec.TEXT_PRIMARY
        }
    }

    private fun traceScrollToBottom() {
        traceList.post {
            val parent = traceList.parent as? ScrollView
            parent?.post { parent.fullScroll(View.FOCUS_DOWN) }
        }
    }

    private fun parseEvents(raw: String): List<org.json.JSONObject> = try {
        val json = JSONArray(raw)
        (0 until json.length()).mapNotNull { json.optJSONObject(it) }
    } catch (_: Exception) { emptyList() }
}
