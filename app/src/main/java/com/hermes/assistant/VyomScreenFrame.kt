package com.hermes.assistant

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Shared full-screen frame for the consolidated Vyom screens (Autonomy,
 * Diagnostics, Capabilities). Aurora indigo surface, rounded cards, accent stroke —
 * depth comes from elevation, never gradients. Pure presentation; no policy.
 *
 * Views are built in the constructor so callers can populate [body] before
 * [show()].
 */
internal class VyomScreenFrame(
    private val activity: Activity,
    title: String,
    subtitle: String,
    private val accent: Int = VyomDesignSpec.VIOLET
) {
    private val density = activity.resources.displayMetrics.density
    fun dp(value: Int): Int = (value * density).toInt()

    lateinit var dialog: Dialog
        private set
    val body: LinearLayout
    private var pendingRoot: LinearLayout? = null

    init {
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(16), dp(18), dp(14))
            background = GradientDrawable().apply {
                setColor(VyomDesignSpec.GLASS)
                cornerRadius = dp(30).toFloat()
                setStroke(
                    dp(1),
                    Color.argb(110, Color.red(accent), Color.green(accent), Color.blue(accent))
                )
            }
        }

        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleBlock = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        titleBlock.addView(TextView(activity).apply {
            text = title
            textSize = 21f
            letterSpacing = 0.14f
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
            setTextColor(VyomDesignSpec.TEXT_PRIMARY)
        })
        titleBlock.addView(TextView(activity).apply {
            text = subtitle
            textSize = 8f
            typeface = Typeface.MONOSPACE
            setTextColor(VyomDesignSpec.TEXT_SECONDARY)
        })
        header.addView(titleBlock, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(TextView(activity).apply {
            text = "✕"
            textSize = 20f
            gravity = Gravity.CENTER
            setTextColor(VyomDesignSpec.TEXT_SECONDARY)
            contentDescription = "Close screen"
            setOnClickListener { dialog.dismiss() }
        }, LinearLayout.LayoutParams(dp(42), dp(42)))
        root.addView(header)
        // U: obsidian identity strip - ice-to-violet gradient hairline.
        root.addView(View(activity).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(1).toFloat()
                colors = intArrayOf(VyomDesignSpec.CYAN, VyomDesignSpec.VIOLET)
            }
        }, LinearLayout.LayoutParams(-1, dp(2)).apply {
            topMargin = dp(10)
            bottomMargin = dp(2)
        })

        val scroll = ScrollView(activity).apply { clipToPadding = false }
        body = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(10), 0, dp(4))
        }
        scroll.addView(body, LinearLayout.LayoutParams(-1, -2))
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        pendingRoot = root
    }

    fun show() {
        dialog = Dialog(activity)
        dialog.setContentView(pendingRoot ?: error("frame root missing"))
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.72f)
        }
        dialog.show()
        dialog.window?.setLayout(
            activity.resources.displayMetrics.widthPixels,
            activity.resources.displayMetrics.heightPixels
        )
    }

    /** Rounded graphite card with accent hairline; elevation carries the depth. */
    fun card(strokeAlpha: Int = 70): LinearLayout = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(14), dp(12), dp(14), dp(12))
        background = GradientDrawable().apply {
            setColor(VyomDesignSpec.CARD)
            cornerRadius = dp(20).toFloat()
            setStroke(
                dp(1),
                Color.argb(strokeAlpha, Color.red(accent), Color.green(accent), Color.blue(accent))
            )
        }
        elevation = dp(2).toFloat()
    }

    fun sectionLabel(text: String): TextView = TextView(activity).apply {
        this.text = text
        textSize = 9f
        letterSpacing = 0.16f
        typeface = Typeface.MONOSPACE
        setTextColor(VyomDesignSpec.TEXT_SECONDARY)
        setPadding(0, dp(14), 0, dp(6))
    }

    fun note(text: String): TextView = TextView(activity).apply {
        this.text = text
        textSize = 11f
        setTextColor(VyomDesignSpec.TEXT_SECONDARY)
        setPadding(0, dp(10), 0, dp(2))
    }

    fun addToBody(view: android.view.View, marginAfterDp: Int = 8) {
        body.addView(view, LinearLayout.LayoutParams(-1, -2).apply {
            bottomMargin = dp(marginAfterDp)
        })
    }
}
