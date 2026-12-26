package com.hermes.assistant

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle

/**
 * Q: transparent trampoline that asks Android for screen-capture
 * consent (MediaProjection). The system dialog cannot be bypassed -
 * the owner taps Allow every session. Result is handed to
 * MainActivity through [pendingCallback]; the activity finishes
 * immediately either way.
 */
internal class ProjectionConsentActivity : Activity() {

    companion object {
        const val REQUEST_CODE = 4711
        @Volatile var pendingCallback: ((Int, Intent?) -> Unit)? = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val manager = getSystemService(MediaProjectionManager::class.java)
        if (manager == null) {
            finishWith(Activity.RESULT_CANCELED, null)
            return
        }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(manager.createScreenCaptureIntent(), REQUEST_CODE)
        } catch (_: Exception) {
            finishWith(Activity.RESULT_CANCELED, null)
        }
    }

    @Deprecated("Required by the platform consent flow.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_CODE) {
            finishWith(resultCode, data)
        } else {
            finishWith(Activity.RESULT_CANCELED, null)
        }
    }

    private fun finishWith(code: Int, data: Intent?) {
        val callback = pendingCallback
        pendingCallback = null
        callback?.invoke(code, data)
        finish()
    }
}
