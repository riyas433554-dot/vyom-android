package com.hermes.assistant

import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.Toast

/**
 * O1 floating orb overlay: the launcher logo (indigo disc + carved V + cyan
 * orbit) inside an accent ring that tracks the live orb state (cyan idle /
 * green task running / rose stopped). Drag to move, tap to open Vyom.
 *
 * Grant flow is a hard precondition: [ensureGrant] sends the owner to the
 * system "display over other apps" screen (SYSTEM_ALERT_WINDOW is already
 * declared in the manifest — no new permission). This is a plain started
 * service, deliberately NOT a foreground service: no FGS type, no new
 * FOREGROUND_SERVICE_* permission, no persistent notification. The OS may
 * reclaim it when the app is backgrounded; the Settings row restarts it.
 */
internal class VyomOrbService : Service() {

    private var windowManager: WindowManager? = null
    private var orbRoot: FrameLayout? = null
    private var ring: GradientDrawable? = null
    private var density = 1f

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Overlay permission not granted — orb not started.", Toast.LENGTH_SHORT).show()
            stopSelf()
            return
        }
        density = resources.displayMetrics.density
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        windowManager = wm

        val container = FrameLayout(this)
        val accent = accentColor
        ring = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.argb(36, Color.red(accent), Color.green(accent), Color.blue(accent)))
            setStroke(dp(2), accent)
        }
        container.background = ring
        container.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_launcher_vyom)
            scaleType = ImageView.ScaleType.CENTER_CROP
            setPadding(dp(7), dp(7), dp(7), dp(7))
        }, FrameLayout.LayoutParams(dp(50), dp(50)))

        val params = WindowManager.LayoutParams(
            dp(54), dp(54),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(14)
            y = dp(180)
        }

        var downRawX = 0f
        var downRawY = 0f
        var startParamsX = 0
        var startParamsY = 0
        var dragged = false
        container.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startParamsX = params.x
                    startParamsY = params.y
                    dragged = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (Math.abs(dx) > 8 || Math.abs(dy) > 8) dragged = true
                    params.x = (startParamsX + dx).toInt()
                    params.y = (startParamsY + dy).toInt()
                    wm.updateViewLayout(v, params)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!dragged) {
                        try {
                            val launch = packageManager.getLaunchIntentForPackage(packageName)
                            if (launch != null) {
                                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                startActivity(launch)
                            }
                        } catch (_: Exception) {
                        }
                    }
                    true
                }
                else -> false
            }
        }

        wm.addView(container, params)
        orbRoot = container
        instance = this
        running = true
    }

    override fun onDestroy() {
        running = false
        instance = null
        orbRoot?.let { root ->
            try {
                windowManager?.removeView(root)
            } catch (_: Exception) {
            }
        }
        orbRoot = null
        super.onDestroy()
    }

    private fun dp(value: Int): Int = (value * density).toInt()

    /** Repaint the accent ring from any thread; MainActivity pushes state here. */
    fun repaintAccent(color: Int) {
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            ring?.setStroke(dp(2), color)
            ring?.setColor(Color.argb(36, Color.red(color), Color.green(color), Color.blue(color)))
        }
    }

    companion object {
        @Volatile
        var running: Boolean = false

        @Volatile
        var accentColor: Int = 0  // set by MainActivity before/while running

        @Volatile
        private var instance: VyomOrbService? = null

        /** Grant flow FIRST: true when overlay is allowed, false when the owner must decide in Settings. */
        fun ensureGrant(activity: android.app.Activity): Boolean =
            Settings.canDrawOverlays(activity)

        fun grantIntent(activity: android.app.Activity): Intent =
            Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${activity.packageName}")
            )

        fun pushAccent(color: Int) {
            accentColor = color
            instance?.repaintAccent(color)
        }

        fun start(context: android.content.Context) {
            if (!Settings.canDrawOverlays(context)) return
            context.startService(Intent(context, VyomOrbService::class.java))
        }

        fun stop(context: android.content.Context) {
            context.stopService(Intent(context, VyomOrbService::class.java))
        }
    }
}
