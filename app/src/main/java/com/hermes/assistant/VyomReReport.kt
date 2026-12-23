package com.hermes.assistant

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.widget.TextView
import android.widget.Toast

/**
 * Reverse-engineering report (M4): renders the model's analysis with a mandatory
 * confidence scale and the honest recovery disclaimer — exact prompt, tokens,
 * and time that produced the original build are never recoverable from the
 * artifact. Presentation only; findings come from the model and keep its own
 * confidence labels.
 */
internal class VyomReReport(
    private val activity: Activity,
    private val target: String,
    private val analysis: String
) {

    fun show() {
        val frame = VyomScreenFrame(
            activity, "RE REPORT", "TARGET · " + target.take(24).uppercase(),
            VyomDesignSpec.VIOLET
        )

        frame.body.addView(frame.sectionLabel("CONFIDENCE SCALE"))
        listOf(
            "HIGH — directly visible in the artifact; evidence quoted.",
            "MEDIUM — strong inference from structure, names, or layout.",
            "LOW — hypothesis; needs runtime or more data to confirm."
        ).forEach { line ->
            frame.body.addView(TextView(activity).apply {
                text = line
                textSize = 12f
                setTextColor(VyomDesignSpec.TEXT_SECONDARY)
                setPadding(0, frame.dp(2), 0, frame.dp(2))
            })
        }

        frame.body.addView(frame.sectionLabel("ANALYSIS"))
        frame.body.addView(TextView(activity).apply {
            text = analysis
            textSize = 14f
            setTextColor(VyomDesignSpec.TEXT_PRIMARY)
            setTextIsSelectable(true)
            setPadding(0, frame.dp(4), 0, frame.dp(10))
        })

        // Honesty footer — required by the brief, never removed by edits below.
        frame.body.addView(TextView(activity).apply {
            text = "EXACT PROMPT, TOKENS, AND TIME THAT PRODUCED THE ORIGINAL BUILD ARE NEVER RECOVERABLE FROM THE ARTIFACT."
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(VyomDesignSpec.ROSE)
            setPadding(frame.dp(12), frame.dp(10), frame.dp(12), frame.dp(10))
            background = GradientDrawable().apply {
                setColor(0x22FF3B5C)
                cornerRadius = frame.dp(12).toFloat()
                setStroke(frame.dp(1), VyomDesignSpec.ROSE)
            }
        })

        frame.body.addView(TextView(activity).apply {
            text = "SHARE REPORT"
            textSize = 13f
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            setTextColor(VyomDesignSpec.BACKGROUND)
            gravity = android.view.Gravity.CENTER
            setPadding(0, frame.dp(14), 0, frame.dp(14))
            background = GradientDrawable().apply {
                setColor(VyomDesignSpec.CYAN)
                cornerRadius = frame.dp(999).toFloat()
            }
            setOnClickListener { shareReport() }
        })

        frame.show()
    }

    private fun shareReport() {
        try {
            val text = "RE REPORT — $target\n\n$analysis\n\n" +
                "Exact prompt, tokens, and time that produced the original build are never recoverable from the artifact."
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, "RE report: $target")
                putExtra(Intent.EXTRA_TEXT, text)
            }
            activity.startActivity(Intent.createChooser(send, "Share RE report"))
        } catch (error: Exception) {
            Toast.makeText(activity, "Share failed: ${error.message ?: "unknown error"}", Toast.LENGTH_LONG).show()
        }
    }
}
