package com.hermes.assistant

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Typeface
import android.widget.Button
import android.widget.TextView

/**
 * Diagnostics screen: SEND TRACE (tool-help + recent sends) and TEST NVIDIA
 * (text + image probes). Presentation only — probe execution stays in
 * MainActivity via [runProbes], reusing the existing NvidiaBrain.probe path.
 */
internal class VyomDiagnosticsScreen(
    private val activity: Activity,
    private val traceProvider: () -> List<String>,
    private val helpText: String,
    private val runProbes: ((String) -> Unit) -> Unit
) {
    private lateinit var frame: VyomScreenFrame
    private lateinit var traceView: TextView
    private lateinit var probeStatus: TextView
    private lateinit var probeOutput: TextView
    private lateinit var runButton: Button

    fun show() {
        frame = VyomScreenFrame(
            activity,
            "DIAGNOSTICS",
            "SEND TRACE · NVIDIA TEXT + IMAGE TEST",
            VyomDesignSpec.VIOLET
        )

        frame.addToBody(frame.sectionLabel("SEND TRACE · TOOL HELP"))
        val traceCard = frame.card()
        traceView = TextView(activity).apply {
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(VyomDesignSpec.TEXT_PRIMARY)
            setTextIsSelectable(true)
            text = buildTrace()
        }
        traceCard.addView(traceView)
        frame.addToBody(traceCard)
        frame.addToBody(buttonRow(
            "REFRESH" to {
                traceView.text = buildTrace()
            },
            "COPY" to {
                copy("Vyom send trace", traceView.text.toString())
                toast("Trace copied")
            }
        ))

        frame.addToBody(frame.sectionLabel("TEST NVIDIA · ULTRA TEXT + SUPER VL IMAGE"))
        val probeCard = frame.card()
        probeStatus = TextView(activity).apply {
            text = "IDLE · runs real probes against your configured NVIDIA key"
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(VyomDesignSpec.TEXT_SECONDARY)
        }
        probeCard.addView(probeStatus)
        probeOutput = TextView(activity).apply {
            text = ""
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(VyomDesignSpec.TEXT_PRIMARY)
            setTextIsSelectable(true)
            setPadding(0, frame.dp(8), 0, 0)
        }
        probeCard.addView(probeOutput)
        frame.addToBody(probeCard)

        runButton = Button(activity).apply {
            text = "RUN TEXT + IMAGE PROBES"
            VyomTheme.stylePill(this, activity, "violet", "primary")
            setOnClickListener { runProbe() }
        }
        frame.addToBody(runButton, 6)
        frame.addToBody(buttonRow(
            "COPY OUTPUT" to {
                copy("Vyom NVIDIA probe", probeOutput.text.toString())
                toast("Probe output copied")
            }
        ))

        frame.addToBody(frame.note(
            "Probes use the same NvidiaBrain.probe path as the brain: Ultra text (no image) then " +
                "Super VL with a test PNG. HTTP status and errors are reported verbatim."
        ))
        frame.show()
    }

    private fun buildTrace(): String =
        (helpText + "\n\n" + traceProvider().joinToString("\n"))
            .ifBlank { "No sends recorded yet." }

    private fun runProbe() {
        runButton.isEnabled = false
        probeStatus.text = "RUNNING · Ultra text, then Super VL image…"
        probeOutput.text = ""
        runProbes { report ->
            if (!::runButton.isInitialized) return@runProbes
            runButton.isEnabled = true
            probeStatus.text = "DONE · copy the output to share exact HTTP results"
            probeOutput.text = report
        }
    }

    private fun buttonRow(vararg actions: Pair<String, () -> Unit>): android.widget.LinearLayout =
        android.widget.LinearLayout(activity).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            actions.forEach { (label, action) ->
                addView(Button(activity).apply {
                    text = label
                    VyomTheme.stylePill(this, activity, "violet", "secondary")
                    setOnClickListener { action() }
                }, android.widget.LinearLayout.LayoutParams(0, frame.dp(44), 1f).apply {
                    marginEnd = frame.dp(6)
                })
            }
        }

    private fun copy(label: String, text: String) {
        activity.getSystemService(ClipboardManager::class.java)
            ?.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    private fun toast(message: String) {
        android.widget.Toast.makeText(activity, message, android.widget.Toast.LENGTH_SHORT).show()
    }
}
