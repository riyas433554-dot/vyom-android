package com.hermes.assistant

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.WindowManager
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import java.net.URLEncoder

/** O: URL/search normalization for the built-in browser (R8). Pure + tested. */
internal object BrowserUrl {
    fun normalize(raw: String): String? {
        val text = raw.trim()
        if (text.isBlank() || text.length > 2000) return null
        val lowered = text.lowercase()
        return when {
            lowered.startsWith("http://") || lowered.startsWith("https://") ->
                if (text.substringAfter("://").contains('.')) text else null
            !text.contains(' ') && text.contains('.') -> "https://$text"
            else -> "https://duckduckgo.com/?q=" + URLEncoder.encode(text, "UTF-8")
        }
    }
}

/**
 * O: Vyom's own full-screen browser (research-sheet R8 item). The owner
 * drives it; Vyom opens pages here when asked instead of handing off.
 */
internal class VyomBrowserScreen(private val activity: Activity, private val initialUrl: String) {
    fun show() {
        val density = activity.resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).toInt()
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(VyomDesignSpec.BACKGROUND)
        }
        val address = EditText(activity).apply {
            hint = "Website ya search likho"
            isSingleLine = true
            textSize = 14f
            setText(initialUrl)
            setTextColor(VyomDesignSpec.TEXT_PRIMARY)
            setHintTextColor(VyomDesignSpec.TEXT_SECONDARY)
        }
        val web = WebView(activity).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    if (!url.isNullOrBlank() && address.text.toString() != url) address.setText(url)
                }
            }
            loadUrl(initialUrl)
        }
        val dialog = Dialog(activity)
        val bar = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }
        bar.addView(address, LinearLayout.LayoutParams(0, -2, 1f))
        bar.addView(Button(activity).apply {
            text = "GO"
            setOnClickListener {
                BrowserUrl.normalize(address.text.toString())?.let { web.loadUrl(it) }
            }
        }, LinearLayout.LayoutParams(-2, dp(44)))
        bar.addView(Button(activity).apply {
            text = "X"
            setOnClickListener { dialog.dismiss() }
        }, LinearLayout.LayoutParams(-2, dp(44)))
        root.addView(bar)
        root.addView(web, LinearLayout.LayoutParams(-1, 0, 1f))
        dialog.setContentView(root)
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
}
