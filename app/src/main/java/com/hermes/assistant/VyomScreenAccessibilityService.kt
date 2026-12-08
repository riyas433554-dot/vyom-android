package com.hermes.assistant

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.os.Build
import android.util.Base64
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import java.io.ByteArrayOutputStream

class VyomScreenAccessibilityService : AccessibilityService() {
    companion object {
        @Volatile
        var instance: VyomScreenAccessibilityService? = null
            private set

        private const val MAX_IMAGE_BYTES = 3 * 1024 * 1024
        private const val MAX_WIDTH = 1280
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Intentionally no event harvesting or background observation.
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (instance === this) instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    fun captureScreen(callback: (Result<String>) -> Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            callback(Result.failure(IllegalStateException("Screen vision requires Android 11 or newer.")))
            return
        }

        takeScreenshot(
            Display.DEFAULT_DISPLAY,
            mainExecutor,
            object : TakeScreenshotCallback {
                override fun onSuccess(screenshot: ScreenshotResult) {
                    try {
                        val hardwareBuffer = screenshot.hardwareBuffer
                        val hardwareBitmap = Bitmap.wrapHardwareBuffer(hardwareBuffer, screenshot.colorSpace)
                        val bitmap = hardwareBitmap?.copy(Bitmap.Config.ARGB_8888, false)
                        hardwareBitmap?.recycle()
                        hardwareBuffer.close()
                        if (bitmap == null) throw IllegalStateException("Android could not create a screen bitmap.")

                        val scale = minOf(1f, MAX_WIDTH.toFloat() / bitmap.width.toFloat())
                        val resized = if (scale < 1f) {
                            Bitmap.createScaledBitmap(
                                bitmap,
                                (bitmap.width * scale).toInt().coerceAtLeast(1),
                                (bitmap.height * scale).toInt().coerceAtLeast(1),
                                true
                            )
                        } else bitmap

                        val output = ByteArrayOutputStream()
                        resized.compress(Bitmap.CompressFormat.JPEG, 76, output)
                        val imageBytes = output.toByteArray()
                        if (resized !== bitmap) resized.recycle()
                        bitmap.recycle()

                        if (imageBytes.isEmpty() || imageBytes.size > MAX_IMAGE_BYTES) {
                            throw IllegalStateException("Compressed screenshot exceeds the 3 MB upload limit.")
                        }

                        val encoded = Base64.encodeToString(imageBytes, Base64.NO_WRAP)
                        callback(Result.success("data:image/jpeg;base64,$encoded"))
                    } catch (error: Exception) {
                        callback(Result.failure(error))
                    }
                }

                override fun onFailure(errorCode: Int) {
                    callback(Result.failure(IllegalStateException("Android screen capture failed ($errorCode).")))
                }
            }
        )
    }
}
