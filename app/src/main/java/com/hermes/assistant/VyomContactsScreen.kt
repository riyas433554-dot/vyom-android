package com.hermes.assistant

import android.app.Activity
import android.graphics.Typeface
import android.widget.Button
import android.widget.EditText
import android.widget.TextView

/**
 * Owner-only contact manager for [TelecomContactStore]. Only taps on this
 * screen add or remove approved numbers — the brain has no write path.
 */
internal class VyomContactsScreen(
    private val activity: Activity,
    private val store: TelecomContactStore,
    private val onChanged: (String) -> Unit
) {
    private lateinit var frame: VyomScreenFrame
    private lateinit var list: android.widget.LinearLayout
    private lateinit var numberInput: EditText
    private lateinit var labelInput: EditText
    private lateinit var status: TextView

    fun show() {
        frame = VyomScreenFrame(
            activity,
            "CONTACTS",
            "OWNER-APPROVED NUMBERS · THE BRAIN CANNOT ADD",
            VyomDesignSpec.VIOLET
        )

        frame.addToBody(frame.note(
            "Only YOU can add a number to the approved list from the Contacts screen — " +
                "Vyom's brain can never add one itself."
        ))

        val form = frame.card(90)
        numberInput = EditText(activity).apply {
            hint = "Phone number (+91… or 0… or bare)"
            isSingleLine = true
            textSize = 14f
            setTextColor(VyomDesignSpec.TEXT_PRIMARY)
            setHintTextColor(VyomDesignSpec.TEXT_SECONDARY)
            inputType = android.text.InputType.TYPE_CLASS_PHONE
        }
        form.addView(numberInput)
        labelInput = EditText(activity).apply {
            hint = "Label (Home, Office…)"
            isSingleLine = true
            textSize = 14f
            setTextColor(VyomDesignSpec.TEXT_PRIMARY)
            setHintTextColor(VyomDesignSpec.TEXT_SECONDARY)
            setPadding(0, frame.dp(8), 0, 0)
        }
        form.addView(labelInput)
        form.addView(Button(activity).apply {
            text = "＋ ADD TO APPROVED"
            VyomTheme.stylePill(this, activity, "violet", "primary")
            setOnClickListener { addContact() }
        }, android.widget.LinearLayout.LayoutParams(-1, frame.dp(44)).apply {
            topMargin = frame.dp(10)
        })
        frame.addToBody(form, 6)

        status = TextView(activity).apply {
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(VyomDesignSpec.TEXT_SECONDARY)
            setPadding(0, frame.dp(4), 0, frame.dp(4))
        }
        frame.addToBody(status, 2)

        frame.addToBody(frame.sectionLabel("APPROVED"))
        list = android.widget.LinearLayout(activity).apply {
            orientation = android.widget.LinearLayout.VERTICAL
        }
        frame.addToBody(list, 2)

        frame.addToBody(frame.note(
            "New (not listed) numbers always require your confirmation before a call or SMS — " +
                "even at L3. Approved numbers follow your autonomy level. STOP CONTROL blocks all."
        ))

        render()
        frame.show()
    }

    private fun addContact() {
        val number = numberInput.text.toString()
        val label = labelInput.text.toString()
        val canonical = store.add(number, label)
        if (canonical == null) {
            status.text = "NOT ADDED · enter a valid 6-15 digit phone number"
            status.setTextColor(VyomDesignSpec.ROSE)
            return
        }
        numberInput.text.clear()
        labelInput.text.clear()
        status.text = "ADDED · +$canonical"
        status.setTextColor(VyomDesignSpec.GREEN)
        onChanged("added")
        render()
    }

    private fun render() {
        list.removeAllViews()
        val approved = store.all()
        status.text = if (status.text.isNullOrBlank()) "${approved.size} approved" else status.text
        if (approved.isEmpty()) {
            list.addView(TextView(activity).apply {
                text = "No approved numbers yet. Every destination will ask for confirmation."
                textSize = 13f
                setTextColor(VyomDesignSpec.TEXT_SECONDARY)
                setPadding(0, frame.dp(8), 0, frame.dp(16))
            })
            return
        }
        approved.sorted().forEach { canonical ->
            val card = frame.card(70)
            val row = android.widget.LinearLayout(activity).apply {
                orientation = android.widget.LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
            }
            val meta = android.widget.LinearLayout(activity).apply { orientation = android.widget.LinearLayout.VERTICAL }
            meta.addView(TextView(activity).apply {
                text = store.label(canonical)?.takeIf { it.isNotBlank() } ?: "Approved contact"
                textSize = 13f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(VyomDesignSpec.TEXT_PRIMARY)
            })
            meta.addView(TextView(activity).apply {
                text = "+$canonical"
                textSize = 11f
                typeface = Typeface.MONOSPACE
                setTextColor(VyomDesignSpec.TEXT_SECONDARY)
            })
            row.addView(meta, android.widget.LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(TextView(activity).apply {
                text = "REMOVE"
                textSize = 10f
                typeface = Typeface.MONOSPACE
                setTextColor(VyomDesignSpec.ROSE)
                setPadding(frame.dp(12), frame.dp(8), frame.dp(4), frame.dp(8))
                setOnClickListener {
                    store.remove(canonical)
                    status.text = "REMOVED · +$canonical"
                    status.setTextColor(VyomDesignSpec.AMBER)
                    onChanged("removed")
                    render()
                }
            })
            card.addView(row)
            list.addView(card, android.widget.LinearLayout.LayoutParams(-1, -2).apply {
                bottomMargin = frame.dp(8)
            })
        }
    }
}
