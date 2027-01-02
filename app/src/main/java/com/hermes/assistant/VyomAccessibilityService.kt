package com.hermes.assistant

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageView
import android.graphics.BitmapFactory
import android.widget.LinearLayout
import android.widget.TextView
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.Executor

/**
 * Optional, explicitly user-enabled local accessibility bridge.
 * It can inspect visible UI nodes and perform a bounded action requested by Vyom.
 * Screenshots are processed locally and never uploaded. Filtered OCR labels may be sent to the configured planner by the app.
 */
class VyomAccessibilityService : AccessibilityService() {
    data class OcrItem(
        val index: Int, val text: String, val left: Int, val top: Int, val right: Int, val bottom: Int,
        val imageWidth: Int, val imageHeight: Int
    ) {
        val fingerprint: String get() = listOf(text, left, top, right, bottom, imageWidth, imageHeight).joinToString("|")
    }

    @Volatile private var screenRevision = 0L
    @Volatile private var lastRelevantEventAt = 0L
    @Volatile private var lastRelevantEventPackage = ""
    @Volatile private var foregroundTransitionEpoch = 0L
    @Volatile private var lastObservedRevision = -1L
    @Volatile private var lastObservedPackage = ""
    @Volatile private var lastOcrRevision = -1L
    @Volatile private var lastOcrPackage = ""
    @Volatile private var lastOcrTargets: List<OcrItem> = emptyList()
    private var agentOverlayRoot: LinearLayout? = null
    private var agentOverlayStatus: TextView? = null
    private var agentOverlayThumb: ImageView? = null
    private val thumbHandler = Handler(Looper.getMainLooper())
    private val thumbRunnable = object : Runnable {
        override fun run() {
            if (agentOverlayRoot == null) return
            try {
                captureFrameJpeg(720, 82) { bytes, _ ->
                    if (bytes != null && agentOverlayRoot != null) {
                        try {
                            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                            if (bmp != null) {
                                val targetW = 360
                                val targetH = (bmp.height * targetW / bmp.width.coerceAtLeast(1)).coerceIn(200, 640)
                                val scaled = Bitmap.createScaledBitmap(bmp, targetW, targetH, true)
                                if (scaled !== bmp) bmp.recycle()
                                agentOverlayThumb?.setImageBitmap(scaled)
                            }
                        } catch (_: Exception) { }
                    }
                }
            } catch (_: Exception) { }
            thumbHandler.postDelayed(this, 450L) // X17: 2s -> ~450ms live preview
        }
    }
    private val agentOverlayTargetMarkers = mutableListOf<View>()

    /**
     * X32 (Claude diagnosis A1/A2): sahi active app window chuno. rootInActiveWindow launch ke
     * turant baad null/stale hota hai aur kabhi keyboard window de deta hai — dono par Vyom
     * "screen unavailable" bol kar ruk jata tha. Ab: TYPE_APPLICATION windows me se active/focused/
     * badi window (apna STOP overlay aur keyboard hamesha bahar), fallback rootInActiveWindow.
     * SystemUI (Quick Settings shade) bhi candidate hai warna QS goals tutenge.
     */
    fun activeRoot(): AccessibilityNodeInfo? {
        try {
            var best: AccessibilityNodeInfo? = null
            var bestScore = Int.MIN_VALUE
            for (w in windows) {
                val r = w.root ?: continue
                val pkg = r.packageName?.toString().orEmpty()
                if (pkg.isBlank() || pkg == packageName) continue
                val isApp = w.type == AccessibilityWindowInfo.TYPE_APPLICATION
                val isSysUiShade = w.type == AccessibilityWindowInfo.TYPE_SYSTEM && pkg == "com.android.systemui"
                if (!isApp && !isSysUiShade) continue
                val bounds = android.graphics.Rect()
                w.getBoundsInScreen(bounds)
                val area = bounds.width().coerceAtLeast(0) * bounds.height().coerceAtLeast(0)
                var score = (area / 100_000).coerceAtMost(50)
                if (w.isActive) score += 1000
                if (w.isFocused) score += 500
                if (score > bestScore) { bestScore = score; best = r }
            }
            if (best != null) return best
        } catch (_: Exception) { }
        return rootInActiveWindow
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        active = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Track window/content transitions across app switches; never retain or forward event text.
        if (event == null) return
        val eventPackage = event.packageName?.toString().orEmpty()
        val relevantType = UiAgentPolicy.isRelevantAccessibilityEvent(event.eventType)
        val activeWindowId = rootInActiveWindow?.windowId ?: -1 // X32: event path halka — windows iteration har event par nahi
        if (relevantType && UiAgentPolicy.shouldTrackAccessibilityEvent(
                eventPackage, packageName, event.windowId, activeWindowId
            )) {
            if (lastRelevantEventPackage.isNotBlank() && lastRelevantEventPackage != eventPackage) {
                foregroundTransitionEpoch++
            }
            screenRevision++
            lastRelevantEventAt = SystemClock.uptimeMillis()
            lastRelevantEventPackage = eventPackage
        }
    }

    data class ScreenObservation(val revision: Long, val foregroundPackage: String, val foregroundEpoch: Long)

    fun isLatestObservationFresh(expectedPackage: String): Boolean {
        val root = activeRoot() ?: return false
        val currentPackage = root.packageName?.toString().orEmpty()
        return UiAgentPolicy.isActionObservationFresh(
            lastObservedRevision, screenRevision, lastObservedPackage, currentPackage
        ) && expectedPackage.isNotBlank() && expectedPackage == currentPackage
    }

    fun screenObservation(): ScreenObservation {
        val foreground = activeRoot()?.packageName?.toString().orEmpty()
        return ScreenObservation(screenRevision, foreground, foregroundTransitionEpoch)
    }

    /**
     * Waits for a post-action accessibility transition to become quiet.
     * The bounded timeout always releases the caller so it can re-observe; it is not success evidence.
     */
    fun awaitScreenSettled(
        baseline: ScreenObservation,
        timeoutMs: Long = 1200L,
        quietMs: Long = 220L,
        onSettled: (changed: Boolean, timedOut: Boolean, observation: ScreenObservation) -> Unit
    ) {
        val handler = Handler(Looper.getMainLooper())
        val startedAt = SystemClock.uptimeMillis()
        val deadline = startedAt + timeoutMs.coerceIn(250L, 2500L)
        val poll = object : Runnable {
            override fun run() {
                val observation = screenObservation()
                val changed = observation.revision > baseline.revision ||
                    (observation.foregroundPackage.isNotBlank() &&
                        observation.foregroundPackage != baseline.foregroundPackage)
                val now = SystemClock.uptimeMillis()
                val quiet = changed && now - lastRelevantEventAt >= quietMs.coerceIn(80L, 600L)
                if (quiet) {
                    onSettled(true, false, observation)
                } else if (now >= deadline) {
                    onSettled(changed, true, observation)
                } else {
                    handler.postDelayed(this, 50L)
                }
            }
        }
        handler.post(poll)
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        hideAgentOverlay()
        if (active === this) active = null
        super.onDestroy()
    }

    fun showAgentProgress(message: String, onStop: () -> Unit): Boolean =
        showAgentOverlay(message, listOf("STOP" to onStop))

    fun updateAgentProgress(message: String) {
        agentOverlayStatus?.text = message
    }

    fun showAgentConfirmation(message: String, onConfirm: () -> Unit, onCancel: () -> Unit): Boolean =
        showAgentOverlay(message, listOf("CANCEL" to onCancel, "CONFIRM" to onConfirm))

    /** Draws a non-touchable target marker so the user can inspect the exact point before approval. */
    fun showAgentConfirmationWithPoints(
        message: String, points: List<Pair<Int, Int>>, onConfirm: () -> Unit, onCancel: () -> Unit
    ): Boolean {
        if (points.isEmpty() || points.size > 2 || !showAgentConfirmation(message, onConfirm, onCancel)) return false
        val labels = if (points.size == 1) listOf("•") else listOf("A", "B")
        points.forEachIndexed { index, point ->
            if (!addAgentTargetMarker(point.first, point.second, labels[index])) {
                hideAgentOverlay()
                return false
            }
        }
        return true
    }

    fun showAgentFinished(message: String): Boolean =
        showAgentOverlay(message, listOf("CLOSE" to { hideAgentOverlay() }))

    /** M: proactive report panel - Vyom surfaces a finding over whatever screen
     *  the owner is on. The action button is owner-tapped; nothing runs silently. */
    fun showReportPanel(message: String, actionLabel: String, onAction: () -> Unit): Boolean =
        showAgentOverlay(message, listOf(actionLabel to onAction, "CLOSE" to { hideAgentOverlay() }))

    /**
     * V: rich content panel that Vyom opens itself (brain `panel` tool) over any
     * app — title, readable body, optional image file, primary action. Replaces
     * the old status-only stub for report-style surfaces.
     */
    fun showRichPanel(title: String, body: String, imagePath: String?, primaryLabel: String, onPrimary: () -> Unit): Boolean {
        hideAgentOverlay()
        val density = resources.displayMetrics.density
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((18 * density).toInt(), (12 * density).toInt(), (18 * density).toInt(), (14 * density).toInt())
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 26 * density
                gradientType = GradientDrawable.LINEAR_GRADIENT
                orientation = GradientDrawable.Orientation.TOP_BOTTOM
                colors = intArrayOf(0xFF1B142E.toInt(), 0xF0050508.toInt())
                setStroke((1.5f * density).toInt(), 0xFF8B5CF6.toInt())
            }
            elevation = 10 * density
        }
        root.addView(View(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(0xFF38BDF8.toInt(), 0xFF8B5CF6.toInt(), 0xFFFBBF24.toInt())).apply {
                cornerRadius = 3 * density
            }
        }, LinearLayout.LayoutParams(-1, (4 * density).toInt()).apply { bottomMargin = (10 * density).toInt() })
        root.addView(TextView(this).apply {
            text = title
            textSize = 17f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, (8 * density).toInt())
        }, LinearLayout.LayoutParams(-1, -2))
        if (!imagePath.isNullOrBlank()) {
            val bmp = runCatching {
                android.graphics.BitmapFactory.decodeFile(imagePath)
            }.getOrNull()
            if (bmp != null) {
                root.addView(ImageView(this).apply {
                    setImageBitmap(bmp)
                    scaleType = ImageView.ScaleType.CENTER_CROP
                }, LinearLayout.LayoutParams(-1, (180 * density).toInt()).apply {
                    bottomMargin = (10 * density).toInt()
                })
            }
        }
        val scroll = android.widget.ScrollView(this)
        scroll.addView(TextView(this).apply {
            text = body
            textSize = 14f
            setTextColor(0xFFE8ECF5.toInt())
            setLineSpacing(0f, 1.25f)
        })
        root.addView(scroll, LinearLayout.LayoutParams(-1, -2).apply {
            bottomMargin = (12 * density).toInt()
            height = (resources.displayMetrics.heightPixels * 0.42f).toInt()
        })
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        val primary = Button(this).apply {
            text = primaryLabel
            isAllCaps = false
            textSize = 14f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 24 * density
                colors = intArrayOf(0xFF38BDF8.toInt(), 0xFF8B5CF6.toInt())
                gradientType = GradientDrawable.LINEAR_GRADIENT
                orientation = GradientDrawable.Orientation.LEFT_RIGHT
            }
            setPadding((18 * density).toInt(), (10 * density).toInt(), (18 * density).toInt(), (10 * density).toInt())
            setOnClickListener {
                hideAgentOverlay()
                onPrimary()
            }
        }
        buttons.addView(primary, LinearLayout.LayoutParams(-2, -2))
        val close = Button(this).apply {
            text = "CLOSE"
            isAllCaps = false
            textSize = 14f
            setTextColor(0xFF9BA3B4.toInt())
            setBackgroundColor(Color.TRANSPARENT)
            setPadding((14 * density).toInt(), (10 * density).toInt(), (14 * density).toInt(), (10 * density).toInt())
            setOnClickListener { hideAgentOverlay() }
        }
        buttons.addView(close, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = (8 * density).toInt() })
        root.addView(buttons, LinearLayout.LayoutParams(-1, -2))
        val availableWidth = (resources.displayMetrics.widthPixels - (28 * density).toInt()).coerceAtLeast((260 * density).toInt())
        val params = WindowManager.LayoutParams(
            availableWidth.coerceAtMost((430 * density).toInt()),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = (40 * density).toInt()
        }
        return try {
            (getSystemService(WINDOW_SERVICE) as WindowManager).addView(root, params)
            agentOverlayRoot = root
            true
        } catch (_: Exception) {
            false
        }
    }

    fun hideAgentOverlay() {
        val manager = getSystemService(WINDOW_SERVICE) as WindowManager
        agentOverlayTargetMarkers.toList().forEach { marker ->
            try { manager.removeView(marker) } catch (_: Exception) { }
        }
        agentOverlayTargetMarkers.clear()
        val root = agentOverlayRoot
        if (root != null) {
            try { manager.removeView(root) } catch (_: Exception) { }
        }
        agentOverlayRoot = null
        agentOverlayStatus = null
        agentOverlayThumb = null
        thumbHandler.removeCallbacks(thumbRunnable)
    }

    private fun addAgentTargetMarker(x: Int, y: Int, label: String): Boolean {
        val density = resources.displayMetrics.density
        val size = (34 * density).toInt().coerceAtLeast(24)
        val marker = TextView(this).apply {
            text = label
            textSize = if (label == "•") 24f else 14f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                setShape(GradientDrawable.OVAL)
                setColor(0xE638BDF8.toInt())
                setStroke((2 * density).toInt().coerceAtLeast(1), Color.WHITE)
            }
            elevation = 12 * density
        }
        val params = WindowManager.LayoutParams(
            size, size, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            this.x = (x - size / 2).coerceAtLeast(0)
            this.y = (y - size / 2).coerceAtLeast(0)
        }
        return try {
            (getSystemService(WINDOW_SERVICE) as WindowManager).addView(marker, params)
            agentOverlayTargetMarkers.add(marker)
            true
        } catch (_: Exception) { false }
    }

    private fun showAgentOverlay(message: String, actions: List<Pair<String, () -> Unit>>): Boolean {
        hideAgentOverlay()
        val density = resources.displayMetrics.density
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((14 * density).toInt(), (10 * density).toInt(), (14 * density).toInt(), (10 * density).toInt())
            background = GradientDrawable().apply {
                setColor(0xF0050508.toInt())
                cornerRadius = 18 * density
                setStroke((1 * density).toInt(), 0xFF38BDF8.toInt())
            }
            elevation = 8 * density
        }
        val status = TextView(this).apply {
            text = message
            textSize = 13f
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, (8 * density).toInt())
        }
        root.addView(status, LinearLayout.LayoutParams(-1, -2))
        // X22 (owner order): screen-mirror preview BAND by default — control time par owner asli app
        // full-screen dekhega; upar sirf chhota status + STOP pill. Preview sirf purani setting
        // (control_bubble) on ho tabhi dikhega.
        val showPreview = getSharedPreferences("vyom_settings", MODE_PRIVATE).getBoolean("control_bubble", false)
        val thumb = ImageView(this).apply {
            setBackgroundColor(0xFF0C0C11.toInt())
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        if (showPreview) {
            root.addView(thumb, LinearLayout.LayoutParams(-1, (280 * density).toInt()).apply {
                bottomMargin = (8 * density).toInt()
            })
        }
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        actions.forEach { (label, action) ->
            val button = Button(this).apply {
                text = label
                isAllCaps = false
                setOnClickListener { action() }
            }
            buttons.addView(button, LinearLayout.LayoutParams(-2, (40 * density).toInt()).apply {
                leftMargin = (6 * density).toInt()
            })
        }
        root.addView(buttons, LinearLayout.LayoutParams(-1, -2))
        val availableWidth = (resources.displayMetrics.widthPixels - (32 * density).toInt()).coerceAtLeast((220 * density).toInt())
        val params = WindowManager.LayoutParams(
            availableWidth.coerceAtMost((340 * density).toInt()),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = (48 * density).toInt()
        }
        return try {
            (getSystemService(WINDOW_SERVICE) as WindowManager).addView(root, params)
            agentOverlayRoot = root
            agentOverlayStatus = status
            agentOverlayThumb = if (showPreview) thumb else null
            if (showPreview) thumbHandler.post(thumbRunnable)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun describeVisibleTree(maxNodes: Int = 180): JSONArray {
        val result = JSONArray()
        val root = activeRoot() ?: return result
        if (!isCurrentAppAllowed(root)) return result
        lastObservedRevision = screenRevision
        lastObservedPackage = root.packageName?.toString().orEmpty()
        var count = 0
        fun visit(node: AccessibilityNodeInfo?, parentIndex: Int) {
            if (node == null || count >= maxNodes) return
            val index = count++
            val password = node.isPassword
            val row = JSONObject()
                .put("index", index)
                .put("package", node.packageName?.toString().orEmpty())
                .put("parent", parentIndex)
                .put("class", node.className?.toString().orEmpty().take(100))
                .put("clickable", node.isClickable)
                .put("longClickable", node.isLongClickable)
                .put("editable", node.isEditable)
                .put("scrollable", node.isScrollable)
                .put("password", password)
                .put("bounds", JSONObject().also { b ->
                    val rect = android.graphics.Rect()
                    node.getBoundsInScreen(rect)
                    b.put("left", rect.left).put("top", rect.top).put("right", rect.right).put("bottom", rect.bottom)
                })
                .put("fingerprint", nodeFingerprint(node, root.packageName?.toString().orEmpty()))
            if (!password && !node.isEditable) {
                // X32 (Claude A3): Termux apna poora terminal text contentDescription me deta hai —
                // pehle 160-char cap se planner ko sirf screen ka upar wala hissa milta tha.
                val descRaw = node.contentDescription?.toString().orEmpty()
                val descCap = if (descRaw.length > 160 && (node.className?.toString()?.contains("Terminal", true) == true || root.packageName?.toString() == "com.termux")) 4000 else 300
                row.put("text", node.text?.toString()?.take(240).orEmpty())
                row.put("description", descRaw.take(descCap))
            } else {
                row.put("text", "").put("description", if (password) "[REDACTED PASSWORD FIELD]" else "[REDACTED EDITABLE FIELD]")
            }
            if (!password) row.put("hint", node.hintText?.toString()?.take(120).orEmpty())
            result.put(row)
            for (i in 0 until node.childCount) visit(node.getChild(i), index)
        }
        visit(root, -1)
        return result
    }

    fun clickVisibleText(target: String, expectedPackage: String = ""): Boolean {
        if (target.isBlank() || target.length > 100) return false
        val root = activeRoot() ?: return false
        if (!isCurrentAppAllowed(root) || (expectedPackage.isNotBlank() && root.packageName?.toString() != expectedPackage) ||
            !UiAgentPolicy.isFreshScreen(lastObservedRevision, screenRevision, lastObservedPackage, root.packageName?.toString().orEmpty())) return false
        val node = findNode(root, target) ?: return false
        if (node.isPassword || node.isEditable) return false
        var candidate: AccessibilityNodeInfo? = node
        while (candidate != null) {
            if (candidate.isClickable && safeGestureBounds(candidate) != null) {
                return candidate.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
            candidate = candidate.parent
        }
        val rect = safeGestureBounds(node) ?: return false
        return dispatchPath(rect.centerX().toFloat(), rect.centerY().toFloat(), rect.centerX().toFloat(), rect.centerY().toFloat(), 90L)
    }

    fun longPress(x: Float, y: Float, durationMs: Long = 650L): Boolean {
        val root = activeRoot() ?: return false
        val packageName = root.packageName?.toString().orEmpty()
        if (!isCurrentAppAllowed(root) ||
            !UiAgentPolicy.isFreshScreen(lastObservedRevision, screenRevision, lastObservedPackage, packageName) ||
            !UiAgentPolicy.isGestureWithinDisplay(x, y, x, y, resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels)) return false
        return dispatchPath(x, y, x, y, durationMs.coerceIn(500L, 1500L))
    }

    fun dragNode(index: Int, expectedFingerprint: String, fromAnchor: String, toAnchor: String): Boolean {
        val anchors = setOf("left", "right", "top", "bottom", "center")
        if (fromAnchor.lowercase() !in anchors || toAnchor.lowercase() !in anchors ||
            fromAnchor.equals(toAnchor, ignoreCase = true)) return false
        val root = activeRoot() ?: return false
        if (!isCurrentAppAllowed(root) || !UiAgentPolicy.isFreshScreen(lastObservedRevision, screenRevision, lastObservedPackage, root.packageName?.toString().orEmpty())) return false
        val node = findNodeByIndex(root, index) ?: return false
        if (node.isPassword || node.isEditable || nodeFingerprint(node, root.packageName?.toString().orEmpty()) != expectedFingerprint) return false
        val rect = safeGestureBounds(node) ?: return false
        fun point(anchor: String): Pair<Float, Float> = when (anchor.lowercase()) {
            "left" -> (rect.left + rect.width() * 0.12f) to rect.centerY().toFloat()
            "right" -> (rect.right - rect.width() * 0.12f) to rect.centerY().toFloat()
            "top" -> rect.centerX().toFloat() to (rect.top + rect.height() * 0.12f)
            "bottom" -> rect.centerX().toFloat() to (rect.bottom - rect.height() * 0.12f)
            else -> rect.centerX().toFloat() to rect.centerY().toFloat()
        }
        val start = point(fromAnchor)
        val end = point(toAnchor)
        val dx = start.first - end.first
        val dy = start.second - end.second
        if (kotlin.math.sqrt(dx * dx + dy * dy) < 12 * resources.displayMetrics.density) return false
        return dispatchPath(start.first, start.second, end.first, end.second, 450L)
    }

    fun clickNode(index: Int, expectedFingerprint: String): Boolean = performNodeAction(index, expectedFingerprint, AccessibilityNodeInfo.ACTION_CLICK, requireClickable = true)

    fun longPressNode(index: Int, expectedFingerprint: String): Boolean = performNodeAction(index, expectedFingerprint, AccessibilityNodeInfo.ACTION_LONG_CLICK, requireLongClickable = true)

    fun swipeNode(index: Int, expectedFingerprint: String, direction: String): Boolean {
        if (direction.lowercase() !in setOf("left", "right", "up", "down")) return false
        val root = activeRoot() ?: return false
        if (!isCurrentAppAllowed(root) || !UiAgentPolicy.isFreshScreen(lastObservedRevision, screenRevision, lastObservedPackage, root.packageName?.toString().orEmpty())) return false
        val node = findNodeByIndex(root, index) ?: return false
        if (node.isPassword || node.isEditable || nodeFingerprint(node, root.packageName?.toString().orEmpty()) != expectedFingerprint) return false
        val rect = safeGestureBounds(node) ?: return false
        val x1: Float
        val y1: Float
        val x2: Float
        val y2: Float
        when (direction.lowercase()) {
            "left" -> { y1 = rect.centerY().toFloat(); y2 = y1; x1 = rect.right - rect.width() * 0.08f; x2 = rect.left + rect.width() * 0.08f }
            "right" -> { y1 = rect.centerY().toFloat(); y2 = y1; x1 = rect.left + rect.width() * 0.08f; x2 = rect.right - rect.width() * 0.08f }
            "up" -> { x1 = rect.centerX().toFloat(); x2 = x1; y1 = rect.bottom - rect.height() * 0.08f; y2 = rect.top + rect.height() * 0.08f }
            else -> { x1 = rect.centerX().toFloat(); x2 = x1; y1 = rect.top + rect.height() * 0.08f; y2 = rect.bottom - rect.height() * 0.08f }
        }
        return dispatchPath(x1, y1, x2, y2, 350L)
    }

    fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long = 350L): Boolean {
        val root = activeRoot() ?: return false
        val packageName = root.packageName?.toString().orEmpty()
        if (!isCurrentAppAllowed(root) ||
            !UiAgentPolicy.isFreshScreen(lastObservedRevision, screenRevision, lastObservedPackage, packageName) ||
            !UiAgentPolicy.isGestureWithinDisplay(x1, y1, x2, y2, resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels)) return false
        return dispatchPath(x1, y1, x2, y2, durationMs.coerceIn(100L, 1200L))
    }

    fun scroll(direction: String, expectedPackage: String = ""): Boolean {
        val root = activeRoot() ?: return false
        if (!isCurrentAppAllowed(root) || (expectedPackage.isNotBlank() && root.packageName?.toString() != expectedPackage) ||
            !UiAgentPolicy.isFreshScreen(lastObservedRevision, screenRevision, lastObservedPackage, root.packageName?.toString().orEmpty())) return false
        val action = when (direction.lowercase()) {
            "up", "forward", "down-page" -> AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
            "down", "backward", "up-page" -> AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            else -> return false
        }
        val node = findScrollable(root) ?: root
        return node.performAction(action)
    }

    fun typeIntoNode(index: Int, expectedFingerprint: String, text: String): Boolean {
        if (index !in 0 until 180 || text.length > 500 || containsCredentialPattern(text)) return false
        val root = activeRoot() ?: return false
        if (!isCurrentAppAllowed(root) || !UiAgentPolicy.isFreshScreen(lastObservedRevision, screenRevision, lastObservedPackage, root.packageName?.toString().orEmpty())) return false
        val node = findNodeByIndex(root, index) ?: return false
        if (!node.isEditable || node.isPassword || nodeFingerprint(node, root.packageName?.toString().orEmpty()) != expectedFingerprint) return false
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
        return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    fun typeIntoFocusedField(text: String): Boolean {
        if (text.length > 2000 || containsCredentialPattern(text)) return false
        val root = activeRoot() ?: return false
        val packageName = root.packageName?.toString().orEmpty()
        if (!isCurrentAppAllowed(root) ||
            !UiAgentPolicy.isFreshScreen(lastObservedRevision, screenRevision, lastObservedPackage, packageName)) return false
        val node = findFocusedEditable(root) ?: return false
        if (node.isPassword || !node.isEditable) return false
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
        return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    fun global(action: String, expectedPackage: String = ""): Boolean {
        val root = activeRoot() ?: return false
        if (!isCurrentAppAllowed(root) || (expectedPackage.isNotBlank() && root.packageName?.toString() != expectedPackage) ||
            !UiAgentPolicy.isFreshScreen(lastObservedRevision, screenRevision, lastObservedPackage, root.packageName?.toString().orEmpty())) return false
        return when (action.lowercase()) {
        "back" -> performGlobalAction(GLOBAL_ACTION_BACK)
        "home" -> performGlobalAction(GLOBAL_ACTION_HOME)
        "recents" -> performGlobalAction(GLOBAL_ACTION_RECENTS)
        "notifications" -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
        "quick_settings" -> performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
        "screenshot" -> performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
        "lock_screen" -> performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
        else -> false
        }
    }

    fun captureVisibleOcr(onResult: (List<OcrItem>, String?) -> Unit) {
        if (!isCurrentAppAllowed()) { onResult(emptyList(), "App access is OFF or STOP CONTROL is ON."); return }
        if (Build.VERSION.SDK_INT < 30) { onResult(emptyList(), "OCR screenshot requires Android 11 or newer."); return }
        val rootAtCapture = activeRoot()
        if (!isCurrentAppAllowed(rootAtCapture)) { onResult(emptyList(), "Current app is not enabled."); return }
        val packageAtCapture = rootAtCapture?.packageName?.toString().orEmpty()
        lastOcrPackage = packageAtCapture
        val revisionAtCapture = screenRevision
        val screenshotCallback = object : TakeScreenshotCallback {
            override fun onSuccess(screenshot: ScreenshotResult) {
                var hardware: Bitmap? = null
                val bitmap = try {
                    hardware = Bitmap.wrapHardwareBuffer(screenshot.hardwareBuffer, screenshot.colorSpace)
                        ?: throw IllegalStateException("Screenshot buffer unavailable")
                    hardware!!.copy(Bitmap.Config.ARGB_8888, false)
                        ?: throw IllegalStateException("Could not copy screenshot for local OCR")
                } catch (e: Exception) {
                    onResult(emptyList(), e.message ?: "OCR screenshot unavailable.")
                    return
                } finally {
                    try { hardware?.recycle() } catch (_: Exception) { }
                    try { screenshot.hardwareBuffer.close() } catch (_: Exception) { }
                }
                val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                recognizer.process(InputImage.fromBitmap(bitmap, 0))
                    .addOnSuccessListener(mainExecutor) { visionText ->
                        val targets = mutableListOf<OcrItem>()
                        for (block in visionText.textBlocks) {
                            for (line in block.lines) {
                                val value = line.text.trim()
                                val rect = line.boundingBox ?: continue
                                if (value.length !in 2..64 || isSensitiveOcrText(value)) continue
                                if (rect.left < 0 || rect.top < 0 || rect.right > bitmap.width || rect.bottom > bitmap.height) continue
                                targets.add(OcrItem(targets.size, value, rect.left, rect.top, rect.right, rect.bottom, bitmap.width, bitmap.height))
                                if (targets.size >= 80) break
                            }
                            if (targets.size >= 80) break
                        }
                        lastOcrTargets = targets
                        lastOcrPackage = packageAtCapture
                        lastOcrRevision = revisionAtCapture
                        onResult(targets, null)
                    }
                    .addOnFailureListener(mainExecutor) { error ->
                        lastOcrTargets = emptyList()
                        lastOcrPackage = packageAtCapture
                        lastOcrRevision = revisionAtCapture
                        onResult(emptyList(), error.message ?: "Local OCR failed.")
                    }
                    .addOnCompleteListener(mainExecutor) {
                        recognizer.close()
                        bitmap.recycle()
                    }
            }

            override fun onFailure(errorCode: Int) {
                lastOcrTargets = emptyList()
                lastOcrPackage = packageAtCapture
                lastOcrRevision = revisionAtCapture
                onResult(emptyList(), "OCR screenshot failed (code $errorCode).")
            }
        }
        takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, screenshotCallback)
    }

    private fun freshSafeOcrBounds(expectedFingerprint: String): android.graphics.Rect? {
        if (expectedFingerprint.isBlank()) return null
        val root = activeRoot() ?: return null
        val packageName = root.packageName?.toString().orEmpty()
        if (packageName.isBlank() || packageName != lastOcrPackage || !isCurrentAppAllowed(root) ||
            !UiAgentPolicy.isFreshScreen(lastOcrRevision, screenRevision, lastOcrPackage, packageName)) return null
        val target = lastOcrTargets.firstOrNull { it.fingerprint == expectedFingerprint } ?: return null
        if (isSensitiveOcrText(target.text)) return null
        val width = resources.displayMetrics.widthPixels
        val height = resources.displayMetrics.heightPixels
        val mapped = UiAgentPolicy.mapOcrBoundsToScreen(
            target.left, target.top, target.right, target.bottom,
            target.imageWidth, target.imageHeight, width, height
        ) ?: return null
        val rect = android.graphics.Rect(mapped.left, mapped.top, mapped.right, mapped.bottom)
        val area = rect.width().toLong() * rect.height().toLong()
        val screenArea = width.toLong() * height.toLong()
        if (rect.width() < (8 * resources.displayMetrics.density).toInt() ||
            rect.height() < (8 * resources.displayMetrics.density).toInt() ||
            area <= 0 || area > screenArea * 10L / 100L) return null
        return rect
    }

    /**
     * T: joined visible text (capped traversal) for the lock-screen
     * privacy gate in the sight loops. Best-effort: any failure returns
     * null and the caller proceeds - this is a safety net, not a wall.
     */
    fun visibleTextSample(): String? {
        return try {
            val root = activeRoot() ?: return null
            val out = StringBuilder()
            val queue = ArrayDeque<android.view.accessibility.AccessibilityNodeInfo>()
            queue.add(root)
            var visited = 0
            while (queue.isNotEmpty() && visited < 200 && out.length < 4000) {
                val node = queue.removeFirst()
                visited++
                if (node.isPassword) out.append("[password] ")
                val nodeText = node.text?.toString()?.trim().orEmpty()
                if (nodeText.isNotEmpty()) out.append(nodeText).append('\n')
                val desc = node.contentDescription?.toString()?.trim().orEmpty()
                if (desc.isNotEmpty()) out.append(desc).append('\n')
                for (i in 0 until node.childCount) {
                    val child = node.getChild(i) ?: continue
                    queue.add(child)
                }
            }
            out.toString().take(4000).ifBlank { null }
        } catch (_: Exception) {
            null
        }
    }

    fun swipeOcrTarget(expectedFingerprint: String, direction: String, durationMs: Long = 350L): Boolean {
        val rect = freshSafeOcrBounds(expectedFingerprint) ?: return false
        val insetX = rect.width() * 0.12f
        val insetY = rect.height() * 0.12f
        val (x1, y1, x2, y2) = when (direction.lowercase()) {
            "left" -> listOf(rect.right - insetX, rect.exactCenterY(), rect.left + insetX, rect.exactCenterY())
            "right" -> listOf(rect.left + insetX, rect.exactCenterY(), rect.right - insetX, rect.exactCenterY())
            "up" -> listOf(rect.exactCenterX(), rect.bottom - insetY, rect.exactCenterX(), rect.top + insetY)
            "down" -> listOf(rect.exactCenterX(), rect.top + insetY, rect.exactCenterX(), rect.bottom - insetY)
            else -> return false
        }
        val distance = kotlin.math.sqrt((x2 - x1).toDouble() * (x2 - x1).toDouble() + (y2 - y1).toDouble() * (y2 - y1))
        if (distance < (12f * resources.displayMetrics.density).toDouble()) return false
        return dispatchPath(x1, y1, x2, y2, durationMs.coerceIn(100L, 1200L))
    }

    fun dragOcrTarget(expectedFingerprint: String, fromAnchor: String, toAnchor: String, durationMs: Long = 450L): Boolean {
        val rect = freshSafeOcrBounds(expectedFingerprint) ?: return false
        val anchors = setOf("left", "right", "top", "bottom", "center")
        if (fromAnchor.lowercase() !in anchors || toAnchor.lowercase() !in anchors ||
            fromAnchor.equals(toAnchor, ignoreCase = true)) return false
        fun point(anchor: String): Pair<Float, Float> = when (anchor.lowercase()) {
            "left" -> (rect.left + rect.width() * 0.12f) to rect.exactCenterY()
            "right" -> (rect.right - rect.width() * 0.12f) to rect.exactCenterY()
            "top" -> rect.exactCenterX() to (rect.top + rect.height() * 0.12f)
            "bottom" -> rect.exactCenterX() to (rect.bottom - rect.height() * 0.12f)
            else -> rect.exactCenterX() to rect.exactCenterY()
        }
        val start = point(fromAnchor)
        val end = point(toAnchor)
        if (kotlin.math.sqrt((end.first - start.first).toDouble() * (end.first - start.first).toDouble() + (end.second - start.second).toDouble() * (end.second - start.second).toDouble()) <
            (12f * resources.displayMetrics.density).toDouble()) return false
        return dispatchPath(start.first, start.second, end.first, end.second, durationMs.coerceIn(150L, 1200L))
    }

    fun tapOcrTarget(expectedFingerprint: String): Boolean {
        val rect = freshSafeOcrBounds(expectedFingerprint) ?: return false
        return dispatchPath(rect.exactCenterX(), rect.exactCenterY(), rect.exactCenterX(), rect.exactCenterY(), 90L)
    }

    fun longPressOcrTarget(expectedFingerprint: String): Boolean {
        val rect = freshSafeOcrBounds(expectedFingerprint) ?: return false
        return dispatchPath(rect.exactCenterX(), rect.exactCenterY(), rect.exactCenterX(), rect.exactCenterY(), 650L)
    }

    private fun isSensitiveOcrText(value: String): Boolean =
        Regex("(?i)(password|passcode|otp|cvv|api[_ -]?key|access[_ -]?token|account number|card number)").containsMatchIn(value) ||
            Regex("""\b\d{4,12}\b""").containsMatchIn(value) ||
            Regex("""\b(?:\d[ -]*?){13,19}\b""").containsMatchIn(value) ||
            Regex("""\+?\d[\d\s().-]{7,}\d""").containsMatchIn(value) ||
            Regex("""[A-Z0-9._%+-]+@[A-Z0-9.-]+\.[A-Z]{2,}""", RegexOption.IGNORE_CASE).containsMatchIn(value) ||
            Regex("""\b[A-Za-z0-9_-]{24,}\b""").containsMatchIn(value)


    /**
     * Executes a screenshot-derived gesture only against the exact foreground observation
     * used by the planner. Point actions are always confirmation-gated by UiAgentPolicy.
     */
    fun performVisionGesture(
        kind: String, expectedPackage: String, expectedRevision: Long, expectedForegroundEpoch: Long,
        x1: Int, y1: Int, x2: Int, y2: Int
    ): Boolean {
        val root = activeRoot() ?: return false
        val observation = screenObservation()
        val packageName = root.packageName?.toString().orEmpty()
        if (expectedPackage.isBlank() || observation.revision != expectedRevision ||
            observation.foregroundPackage != expectedPackage || packageName != expectedPackage ||
            observation.foregroundEpoch != expectedForegroundEpoch || !isCurrentAppAllowed(root)) return false
        val visibleLabels = mutableListOf<String>()
        var hasPasswordField = false
        var visited = 0
        fun inspect(node: AccessibilityNodeInfo?) {
            if (node == null || visited >= 180) return
            visited++
            if (node.isPassword || node.isEditable) hasPasswordField = true
            if (!node.isPassword) {
                node.text?.toString()?.takeIf { it.isNotBlank() }?.let(visibleLabels::add)
                node.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let(visibleLabels::add)
            }
            for (index in 0 until node.childCount) inspect(node.getChild(index))
        }
        inspect(root)
        if (!UiAgentVisionPolicy.isSafeGesture(
                kind, x1, y1, x2, y2, resources.displayMetrics.widthPixels,
                resources.displayMetrics.heightPixels, resources.displayMetrics.density,
                UiAgentVisionPolicy.hasSensitiveContext(visibleLabels, hasPasswordField)
            )) return false
        val duration = when (kind.lowercase()) {
            "tap" -> 90L
            "long_press" -> 650L
            "swipe" -> 350L
            "drag" -> 450L
            else -> return false
        }
        return dispatchPath(x1.toFloat(), y1.toFloat(), x2.toFloat(), y2.toFloat(), duration)
    }

    /**
     * P: fast single-frame JPEG capture for the live ScreenSight loop.
     * Same app/STOP gates as captureLocalScreenshot, but returns scaled
     * JPEG bytes directly (no PNG file IO) so ~3 fps is sustainable.
     */
    // X14 (Claude plan §5): banking/payment apps par screenshot hi nahi — package pehle check.
    // FLAG_SECURE par akela bharosa nahi; pehle foreground package dekho.
    private fun isSensitiveForeground(): Boolean {
        val pkg = runCatching { activeRoot()?.packageName?.toString()?.lowercase() }.getOrNull() ?: return false
        if (pkg in SENSITIVE_PKGS) return true
        return SENSITIVE_PKG_PARTS.any { pkg.contains(it) }
    }

    private val SENSITIVE_PKGS = setOf(
        "com.google.android.apps.wallet", "com.google.android.apps.nbu.paisa.user",
        "com.phonepe.app", "net.one97.paytm"
    )
    private val SENSITIVE_PKG_PARTS = listOf(
        "bank", "phonepe", "paytm", "wallet", "upi", "crypto", "binance",
        "zerodha", "groww", "cred", "hdfc", "icici", "kotak", "axisbank"
    )

    fun captureFrameJpeg(maxDim: Int, quality: Int, onResult: (ByteArray?, String?) -> Unit) {
        if (isSensitiveForeground()) { onResult(null, null); return }
        if (!isCurrentAppAllowed()) { onResult(null, "App access is OFF or STOP CONTROL is ON."); return }
        if (Build.VERSION.SDK_INT < 30) { onResult(null, "Screenshot requires Android 11 or newer."); return }
        val rootAtCapture = activeRoot()
        if (!isCurrentAppAllowed(rootAtCapture)) { onResult(null, "Current app is not enabled."); return }
        val windowIdAtCapture = rootAtCapture?.windowId ?: -1
        val activeWindowBounds = if (Build.VERSION.SDK_INT >= 34 && windowIdAtCapture >= 0) {
            windows.firstOrNull { it.id == windowIdAtCapture }?.let { window ->
                android.graphics.Rect().also { window.getBoundsInScreen(it) }.takeIf { !it.isEmpty }
            }
        } else null
        val callback = object : TakeScreenshotCallback {
            override fun onSuccess(screenshot: ScreenshotResult) {
                var bitmap: Bitmap? = null
                var scaled: Bitmap? = null
                try {
                    bitmap = Bitmap.wrapHardwareBuffer(screenshot.hardwareBuffer, screenshot.colorSpace)
                        ?: throw IllegalStateException("Screenshot buffer unavailable")
                    val src = bitmap!!
                    val longest = maxOf(src.width, src.height)
                    val frame = if (longest > maxDim) {
                        val scale = maxDim.toFloat() / longest.toFloat()
                        val nw = (src.width * scale).toInt().coerceAtLeast(1)
                        val nh = (src.height * scale).toInt().coerceAtLeast(1)
                        Bitmap.createScaledBitmap(src, nw, nh, true).also { scaled = it }
                    } else src
                    val out = java.io.ByteArrayOutputStream()
                    val ok = frame.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(10, 95), out)
                    if (!ok) throw IllegalStateException("JPEG encode failed")
                    onResult(out.toByteArray(), null)
                } catch (e: Exception) {
                    onResult(null, e.message ?: "Frame capture failed.")
                } finally {
                    try { scaled?.recycle() } catch (_: Exception) { }
                    try { bitmap?.recycle() } catch (_: Exception) { }
                    try { screenshot.hardwareBuffer.close() } catch (_: Exception) { }
                }
            }
            override fun onFailure(errorCode: Int) {
                onResult(null, if (errorCode == ERROR_TAKE_SCREENSHOT_SECURE_WINDOW) "Secure window screenshot blocked by Android." else "Frame capture failed (code $errorCode).")
            }
        }
        if (Build.VERSION.SDK_INT >= 34 && windowIdAtCapture >= 0 && activeWindowBounds != null) {
            takeScreenshotOfWindow(windowIdAtCapture, mainExecutor, callback)
        } else {
            takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, callback)
        }
    }

    fun captureLocalScreenshot(onResult: (File?, android.graphics.Rect?, String?) -> Unit) {
        if (isSensitiveForeground()) { onResult(null, null, null); return }
        if (!isCurrentAppAllowed()) { onResult(null, null, "App access is OFF or STOP CONTROL is ON."); return }
        if (Build.VERSION.SDK_INT < 30) { onResult(null, null, "Screenshot requires Android 11 or newer."); return }
        val rootAtCapture = activeRoot()
        if (!isCurrentAppAllowed(rootAtCapture)) { onResult(null, null, "Current app is not enabled."); return }
        cacheDir.listFiles()?.filter { it.name.startsWith("vyom-screen-") }?.forEach { it.delete() }
        val windowIdAtCapture = rootAtCapture?.windowId ?: -1
        val displayBounds = android.graphics.Rect(0, 0, resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels)
        val activeWindowBounds = if (Build.VERSION.SDK_INT >= 34 && windowIdAtCapture >= 0) {
            windows.firstOrNull { it.id == windowIdAtCapture }?.let { window ->
                android.graphics.Rect().also { window.getBoundsInScreen(it) }.takeIf { !it.isEmpty }
            }
        } else null
        val captureBounds = activeWindowBounds ?: displayBounds
        val screenshotCallback = object : TakeScreenshotCallback {
            override fun onSuccess(screenshot: ScreenshotResult) {
                var bitmap: Bitmap? = null
                try {
                    bitmap = Bitmap.wrapHardwareBuffer(screenshot.hardwareBuffer, screenshot.colorSpace)
                        ?: throw IllegalStateException("Screenshot buffer unavailable")
                    val file = File(cacheDir, "vyom-screen-${System.currentTimeMillis()}.png")
                    val copy = bitmap.copy(Bitmap.Config.ARGB_8888, false)
                        ?: throw IllegalStateException("Could not copy screenshot")
                    try {
                        FileOutputStream(file).use { copy.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    } finally {
                        copy.recycle()
                    }
                    onResult(file, android.graphics.Rect(captureBounds), null)
                } catch (e: Exception) {
                    onResult(null, null, e.message ?: "Could not save screenshot.")
                } finally {
                    try { bitmap?.recycle() } catch (_: Exception) { }
                    try { screenshot.hardwareBuffer.close() } catch (_: Exception) { }
                }
            }
            override fun onFailure(errorCode: Int) {
                onResult(null, null, if (errorCode == ERROR_TAKE_SCREENSHOT_SECURE_WINDOW) "Secure window screenshot blocked by Android." else "Screenshot failed (code $errorCode).")
            }
        }
        if (Build.VERSION.SDK_INT >= 34 && windowIdAtCapture >= 0 && activeWindowBounds != null) {
            takeScreenshotOfWindow(windowIdAtCapture, mainExecutor, screenshotCallback)
        } else {
            takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, screenshotCallback)
        }
    }

    private fun performNodeAction(index: Int, expectedFingerprint: String, action: Int, requireClickable: Boolean = false, requireLongClickable: Boolean = false): Boolean {
        if (index !in 0 until 180 || expectedFingerprint.isBlank()) return false
        val root = activeRoot() ?: return false
        if (!isCurrentAppAllowed(root) || !UiAgentPolicy.isFreshScreen(lastObservedRevision, screenRevision, lastObservedPackage, root.packageName?.toString().orEmpty())) return false
        val node = findNodeByIndex(root, index) ?: return false
        if (node.isPassword || node.isEditable || nodeFingerprint(node, root.packageName?.toString().orEmpty()) != expectedFingerprint || safeGestureBounds(node) == null) return false
        if (requireClickable && !node.isClickable) {
            val rect = safeGestureBounds(node) ?: return false
            return dispatchPath(rect.centerX().toFloat(), rect.centerY().toFloat(), rect.centerX().toFloat(), rect.centerY().toFloat(), 90L)
        }
        if (requireLongClickable && !node.isLongClickable) {
            val rect = safeGestureBounds(node) ?: return false
            return dispatchPath(rect.centerX().toFloat(), rect.centerY().toFloat(), rect.centerX().toFloat(), rect.centerY().toFloat(), 650L)
        }
        return node.performAction(action)
    }

    private fun findNodeByIndex(root: AccessibilityNodeInfo, targetIndex: Int): AccessibilityNodeInfo? {
        var count = 0
        fun visit(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
            if (node == null || count >= 180) return null
            val index = count++
            if (index == targetIndex) return node
            for (i in 0 until node.childCount) visit(node.getChild(i))?.let { return it }
            return null
        }
        return visit(root)
    }

    private fun safeGestureBounds(node: AccessibilityNodeInfo): android.graphics.Rect? {
        val rect = android.graphics.Rect()
        node.getBoundsInScreen(rect)
        val width = resources.displayMetrics.widthPixels
        val height = resources.displayMetrics.heightPixels
        val area = rect.width().toLong() * rect.height().toLong()
        val screenArea = width.toLong() * height.toLong()
        if (rect.left < 0 || rect.top < 0 || rect.right > width || rect.bottom > height ||
            rect.width() < (24 * resources.displayMetrics.density).toInt() ||
            rect.height() < (24 * resources.displayMetrics.density).toInt() ||
            area <= 0 || area > screenArea * 35L / 100L) return null
        return rect
    }

    private fun nodeFingerprint(node: AccessibilityNodeInfo, packageName: String): String {
        val rect = android.graphics.Rect()
        node.getBoundsInScreen(rect)
        val visibleLabel = if (!node.isPassword) {
            if (node.isEditable) node.hintText?.toString().orEmpty()
            else node.text?.toString().orEmpty() + "|" + node.contentDescription?.toString().orEmpty()
        } else ""
        val digest = MessageDigest.getInstance("SHA-256").digest(visibleLabel.toByteArray(Charsets.UTF_8))
        val labelHash = digest.take(8).joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
        return listOf(packageName, node.className?.toString().orEmpty(), rect.left, rect.top, rect.right, rect.bottom,
            node.isClickable, node.isLongClickable, node.isPassword, node.isEditable, labelHash).joinToString("|")
    }

    private fun isCurrentAppAllowed(root: AccessibilityNodeInfo? = activeRoot()): Boolean {
        if (ControlLock.stoppedFromPrefs(getSharedPreferences("vyom_control_audit", MODE_PRIVATE))) return false
        val packageName = root?.packageName?.toString().orEmpty()
        return AppAccessPolicy.isAllowed(this, packageName)
    }

    private fun dispatchPath(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long): Boolean {
        val path = Path().apply { moveTo(x1, y1); lineTo(x2, y2) }
        return dispatchGesture(GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0L, durationMs)).build(), null, null)
    }

    private fun findNode(root: AccessibilityNodeInfo, target: String): AccessibilityNodeInfo? {
        val nodes = root.findAccessibilityNodeInfosByText(target)
        return nodes.firstOrNull { !it.isPassword && (it.text?.toString()?.equals(target, true) == true ||
            it.contentDescription?.toString()?.equals(target, true) == true) }
    }

    private fun findScrollable(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (node.isScrollable) return node
        for (i in 0 until node.childCount) findScrollable(node.getChild(i))?.let { return it }
        return null
    }

    private fun findFocusedEditable(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (node.isFocused && node.isEditable) return node
        for (i in 0 until node.childCount) findFocusedEditable(node.getChild(i))?.let { return it }
        return null
    }

    private fun containsCredentialPattern(text: String): Boolean =
        Regex("(?i)(password|passcode|otp|cvv|api[_ -]?key|access[_ -]?token)").containsMatchIn(text) ||
            Regex("\\b(?:\\d[ -]*?){13,19}\\b").containsMatchIn(text)

    companion object {
        @Volatile private var active: VyomAccessibilityService? = null
        fun current(): VyomAccessibilityService? = active
    }
}
