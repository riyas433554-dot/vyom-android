package com.hermes.assistant

import android.app.Activity
import android.content.ContentValues
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File
import java.util.Locale

/**
 * SAVE / SHARE file-delivery card (M6): name + size + two actions.
 * SAVE writes to public Downloads via MediaStore on Android 10+ (no permission);
 * older Android gets an honest "use SHARE" message instead of a silent failure.
 * SHARE goes through the app's existing FileProvider — no new provider, no permission.
 */
internal object VyomFileCard {

    fun add(activity: Activity, parent: LinearLayout, file: File, mime: String = "application/json") {
        val density = activity.resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).toInt()

        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = GradientDrawable().apply {
                setColor(VyomDesignSpec.CARD)
                cornerRadius = dp(14).toFloat()
                setStroke(dp(1), android.graphics.Color.argb(90,
                    android.graphics.Color.red(VyomDesignSpec.CYAN),
                    android.graphics.Color.green(VyomDesignSpec.CYAN),
                    android.graphics.Color.blue(VyomDesignSpec.CYAN)))
            }
        }

        card.addView(TextView(activity).apply {
            text = "\uD83D\uDCC4 ${file.name}"
            textSize = 14f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(VyomDesignSpec.TEXT_PRIMARY)
        })
        card.addView(TextView(activity).apply {
            text = formatSize(file.length())
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(VyomDesignSpec.TEXT_SECONDARY)
            setPadding(0, dp(3), 0, dp(8))
        })

        val row = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(actionButton(activity, "SAVE", dp) {
            saveToDownloads(activity, file, mime)
        }, LinearLayout.LayoutParams(0, dp(40), 1f).apply { marginEnd = dp(6) })
        row.addView(actionButton(activity, "SHARE", dp) {
            shareFile(activity, file, mime)
        }, LinearLayout.LayoutParams(0, dp(40), 1f))
        card.addView(row)

        parent.addView(card, LinearLayout.LayoutParams(-1, -2))
    }

    private fun actionButton(activity: Activity, label: String, dp: (Int) -> Int, onClick: () -> Unit): TextView =
        TextView(activity).apply {
            text = label
            textSize = 13f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(VyomDesignSpec.BACKGROUND)
            background = GradientDrawable().apply {
                setColor(VyomDesignSpec.CYAN)
                cornerRadius = dp(999).toFloat()
            }
            setOnClickListener { onClick() }
        }

    private fun saveToDownloads(activity: Activity, file: File, mime: String) {
        if (Build.VERSION.SDK_INT < 29) {
            Toast.makeText(activity, "Saving to Downloads needs Android 10+. Use SHARE instead.", Toast.LENGTH_LONG).show()
            return
        }
        try {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, file.name)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = activity.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Downloads provider refused the entry")
            resolver.openOutputStream(uri)?.use { output ->
                file.inputStream().use { input -> input.copyTo(output) }
            } ?: throw IllegalStateException("Could not open the Downloads stream")
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            Toast.makeText(activity, "Saved to Downloads: ${file.name}", Toast.LENGTH_SHORT).show()
        } catch (error: Exception) {
            Toast.makeText(activity, "Save failed: ${error.message ?: "unknown error"}", Toast.LENGTH_LONG).show()
        }
    }

    private fun shareFile(activity: Activity, file: File, mime: String) {
        try {
            val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.fileprovider", file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            activity.startActivity(Intent.createChooser(send, "Share ${file.name}"))
        } catch (error: Exception) {
            Toast.makeText(activity, "Share failed: ${error.message ?: "unknown error"}", Toast.LENGTH_LONG).show()
        }
    }

    private fun formatSize(bytes: Long): String = when {
        bytes >= 1024 * 1024 -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
        bytes >= 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        else -> "$bytes B"
    }
}
