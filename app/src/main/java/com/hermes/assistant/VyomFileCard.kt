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

/**
 * SAVE / SHARE file-delivery card (M6): name + size + two actions.
 * SAVE writes to public Downloads via MediaStore on Android 10+ (no permission);
 * older Android gets an honest "use SHARE" message instead of a silent failure.
 * SHARE goes through the app's existing FileProvider — no new provider, no permission.
 */
internal object VyomFileCard {

    fun add(activity: Activity, parent: LinearLayout, file: File, mime: String = "application/json") {
        val density = activity.resources.displayMetrics.density

        val card = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((14 * density).toInt(), (12 * density).toInt(), (14 * density).toInt(), (12 * density).toInt())
            background = GradientDrawable().apply {
                setColor(VyomDesignSpec.CARD)
                cornerRadius = (14 * density).toFloat()
                setStroke(
                    density.toInt(),
                    android.graphics.Color.argb(
                        90,
                        android.graphics.Color.red(VyomDesignSpec.CYAN),
                        android.graphics.Color.green(VyomDesignSpec.CYAN),
                        android.graphics.Color.blue(VyomDesignSpec.CYAN)
                    )
                )
            }
        }

        card.addView(TextView(activity).apply {
            text = file.name
            textSize = 14f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(VyomDesignSpec.TEXT_PRIMARY)
        })
        card.addView(TextView(activity).apply {
            text = formatSize(file.length())
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextColor(VyomDesignSpec.TEXT_SECONDARY)
            setPadding(0, (3 * density).toInt(), 0, (8 * density).toInt())
        })

        val row = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        val saveButton = actionButton(activity, "SAVE", density)
        saveButton.setOnClickListener { saveToDownloads(activity, file, mime) }
        row.addView(saveButton, LinearLayout.LayoutParams(0, (40 * density).toInt(), 1f).apply {
            setMargins((6 * density).toInt(), 0, 0, 0)
        })
        val shareButton = actionButton(activity, "SHARE", density)
        shareButton.setOnClickListener { shareFile(activity, file, mime) }
        row.addView(shareButton, LinearLayout.LayoutParams(0, (40 * density).toInt(), 1f))
        card.addView(row)

        parent.addView(card, LinearLayout.LayoutParams(-1, -2))
    }

    private fun actionButton(activity: Activity, label: String, density: Float): TextView {
        return TextView(activity).apply {
            text = label
            textSize = 13f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(VyomDesignSpec.BACKGROUND)
            background = GradientDrawable().apply {
                setColor(VyomDesignSpec.CYAN)
                cornerRadius = (999 * density).toFloat()
            }
        }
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
            val output = resolver.openOutputStream(uri)
                ?: throw IllegalStateException("Could not open the Downloads stream")
            output.use { stream ->
                file.inputStream().use { input -> input.copyTo(stream) }
            }
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            Toast.makeText(activity, "Saved to Downloads: " + file.name, Toast.LENGTH_SHORT).show()
        } catch (error: Exception) {
            Toast.makeText(activity, "Save failed: " + (error.message ?: "unknown error"), Toast.LENGTH_LONG).show()
        }
    }

    private fun shareFile(activity: Activity, file: File, mime: String) {
        try {
            val uri = FileProvider.getUriForFile(activity, activity.packageName + ".fileprovider", file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            activity.startActivity(Intent.createChooser(send, "Share " + file.name))
        } catch (error: Exception) {
            Toast.makeText(activity, "Share failed: " + (error.message ?: "unknown error"), Toast.LENGTH_LONG).show()
        }
    }

    private fun formatSize(bytes: Long): String {
        return when {
            bytes >= 1048576L -> (bytes / 1048576.0).toString().take(4) + " MB"
            bytes >= 1024L -> (bytes / 1024.0).toString().take(4) + " KB"
            else -> bytes.toString() + " B"
        }
    }
}
