package com.hermes.assistant

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import java.io.ByteArrayOutputStream

/**
 * Q: MediaProjection video-mode capture. Android 14+ rules followed:
 * the mediaProjection foreground service is started first (with the
 * FGS type declared in the manifest), and only then is the virtual
 * display created. Frames are delivered as JPEG bytes to
 * [frameListener] (owned by MainActivity's sight loop), throttled to
 * ~10 fps so a chatty display cannot flood the handler thread.
 */
internal class VyomProjectionService : Service() {

    companion object {
        @Volatile var frameListener: ((ByteArray) -> Unit)? = null
        const val EXTRA_RESULT_CODE = "projection_result_code"
        const val EXTRA_DATA = "projection_data"
        private const val NOTIF_ID = 4201
        private const val CHANNEL = "vyom_sight"

        fun startIntent(context: Context, resultCode: Int, data: Intent): Intent =
            Intent(context, VyomProjectionService::class.java)
                .putExtra(EXTRA_RESULT_CODE, resultCode)
                .putExtra(EXTRA_DATA, data)
    }

    private var projection: MediaProjection? = null
    private var reader: ImageReader? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var thread: HandlerThread? = null
    @Volatile private var lastDeliverMs = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIF_ID, notification)
        }
        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
            ?: Activity.RESULT_CANCELED
        @Suppress("DEPRECATION")
        val data: Intent? = if (Build.VERSION.SDK_INT >= 33) {
            intent?.getParcelableExtra(EXTRA_DATA, Intent::class.java)
        } else {
            intent?.getParcelableExtra(EXTRA_DATA)
        }
        if (data == null || resultCode != Activity.RESULT_OK) {
            stopSelf()
            return START_NOT_STICKY
        }
        val manager = getSystemService(MediaProjectionManager::class.java)
        if (manager == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        val mp = try {
            manager.getMediaProjection(resultCode, data)
        } catch (_: Exception) {
            null
        }
        if (mp == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        projection = mp
        mp.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                stopSelf()
            }
        }, null)
        startCapture(mp)
        return START_STICKY
    }

    private fun startCapture(mp: MediaProjection) {
        val metrics = resources.displayMetrics
        val longest = maxOf(metrics.widthPixels, metrics.heightPixels)
        val scale = if (longest > ScreenSight.FRAME_MAX_DIM) {
            ScreenSight.FRAME_MAX_DIM.toFloat() / longest.toFloat()
        } else 1f
        val w = (metrics.widthPixels * scale).toInt().coerceAtLeast(2)
        val h = (metrics.heightPixels * scale).toInt().coerceAtLeast(2)
        val dpi = (metrics.densityDpi * scale).toInt().coerceAtLeast(72)
        val worker = HandlerThread("vyom-projection").apply { start() }
        thread = worker
        val handler = Handler(worker.looper)
        val imageReader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 3)
        reader = imageReader
        imageReader.setOnImageAvailableListener({ reader2 ->
            val image = try { reader2.acquireLatestImage() } catch (_: Exception) { null }
            if (image != null) {
                try {
                    val now = System.currentTimeMillis()
                    if (now - lastDeliverMs >= ScreenSight.VIDEO_FRAME_INTERVAL_MS) {
                        val jpeg = imageToJpeg(image)
                        if (jpeg != null) {
                            lastDeliverMs = now
                            frameListener?.invoke(jpeg)
                        }
                    }
                } catch (_: Exception) {
                    // Single bad frame must never kill the stream.
                } finally {
                    try { image.close() } catch (_: Exception) { }
                }
            }
        }, handler)
        virtualDisplay = mp.createVirtualDisplay(
            "vyom-sight", w, h, dpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader.surface, null, null
        )
    }

    private fun imageToJpeg(image: android.media.Image): ByteArray? {
        val plane = image.planes[0]
        val pixelStride = plane.pixelStride
        if (pixelStride == 0) return null
        val rowPadding = plane.rowStride - pixelStride * image.width
        val paddedWidth = image.width + rowPadding / pixelStride
        val padded = Bitmap.createBitmap(paddedWidth, image.height, Bitmap.Config.ARGB_8888)
        try {
            padded.copyPixelsFromBuffer(plane.buffer)
            val bmp = if (rowPadding == 0) padded
                else Bitmap.createBitmap(padded, 0, 0, image.width, image.height)
            try {
                val out = ByteArrayOutputStream()
                return if (bmp.compress(Bitmap.CompressFormat.JPEG, ScreenSight.FRAME_QUALITY, out)) {
                    out.toByteArray()
                } else null
            } finally {
                if (bmp !== padded) {
                    try { bmp.recycle() } catch (_: Exception) { }
                }
            }
        } finally {
            try { padded.recycle() } catch (_: Exception) { }
        }
    }

    override fun onDestroy() {
        try { virtualDisplay?.release() } catch (_: Exception) { }
        virtualDisplay = null
        try { reader?.close() } catch (_: Exception) { }
        reader = null
        try { projection?.stop() } catch (_: Exception) { }
        projection = null
        try { thread?.quitSafely() } catch (_: Exception) { }
        thread = null
        if (frameListener != null) frameListener = null
        super.onDestroy()
    }

    private fun buildNotification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager?.createNotificationChannel(
            NotificationChannel(CHANNEL, "Vyom live screen", NotificationManager.IMPORTANCE_LOW)
        )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_camera)
            .setContentTitle("Vyom live screen chal raha hai")
            .setContentText("Band karne ke liye Vyom me 'screen band karo' bolo")
            .setOngoing(true)
            .build()
    }
}
