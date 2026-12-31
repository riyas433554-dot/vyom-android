package com.hermes.assistant

import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * V floating orb overlay (owner-directed rebuild of the static F-rank orb):
 * an animated Canvas orb — pulsing glow, rotating dashed ring, two tilted
 * satellite orbits, waveform bars — whose speed and colors follow the voice
 * state modes pushed from MainActivity (0 ready/listening, 1 task running,
 * 2 thinking/speaking, 4 muted/offline, 5 error). Tap toggles a quick-action
 * panel (Bolo / Chat / STOP) so the owner controls Vyom from the overlay
 * itself; long-press opens Vyom; drag moves the orb. The launcher logo is
 * untouched — the overlay draws its own living orb with the logo disc center.
 *
 * Grant flow unchanged (SYSTEM_ALERT_WINDOW already declared): a plain started
 * service, deliberately NOT a foreground service. The OS may reclaim it when
 * the app is backgrounded; the Settings row restarts it.
 */
internal class VyomOrbService : Service() {

    private var windowManager: WindowManager? = null
    private var root: LinearLayout? = null
    private var orbView: OrbView? = null
    private var quickPanel: LinearLayout? = null
    private var chatRow: LinearLayout? = null
    private var chatInputOrb: EditText? = null
    private var expanded = false
    private var density = 1f
    private lateinit var orbParams: WindowManager.LayoutParams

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

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val orb = OrbView(this)
        orbView = orb
        container.addView(orb, LinearLayout.LayoutParams(dp(64), dp(64)))

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            visibility = View.GONE
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(30).toFloat()
                setColor(0xE60C0C11.toInt())
                setStroke(dp(1), 0xFF8B5CF6.toInt())
            }
            setPadding(dp(6), dp(6), dp(6), dp(6))
        }
        quickPanel = panel
        fun quickButton(label: String, action: () -> Unit): Button = Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 12f
            setTextColor(Color.WHITE)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(30).toFloat()
                setColor(0x2638BDF8)
            }
            setPadding(dp(12), dp(9), dp(12), dp(9))
            setOnClickListener { action() }
        }
        panel.addView(quickButton("\uD83C\uDFA4 Bolo") {
            if (!MainActivity.orbStartVoice()) launchBridge("voice", "")
            setExpanded(false)
        }, LinearLayout.LayoutParams(-2, -2))
        panel.addView(quickButton("\uD83D\uDCAC Chat") { showChatRow() },
            LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(6) })
        panel.addView(quickButton("\u23F9 STOP") { orbStopEverything() },
            LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(6) })
        container.addView(panel, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(8) })

        // X2: in-place chat row — jahan ho wahi se likho, Vyom app nahi khulega.
        val chat = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            visibility = View.GONE
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(30).toFloat()
                setColor(0xE61B1030.toInt())
                setStroke(dp(1), 0xFF38BDF8.toInt())
            }
            setPadding(dp(6), dp(6), dp(6), dp(6))
        }
        val chatEdit = EditText(this).apply {
            hint = "Vyom ko likho…"
            setHintTextColor(Color.parseColor("#9A8FB5"))
            setTextColor(Color.WHITE)
            textSize = 14f
            isSingleLine = true
            background = null
            setPadding(dp(10), dp(6), dp(10), dp(6))
        }
        chatInputOrb = chatEdit
        chat.addView(chatEdit, LinearLayout.LayoutParams(0, -2, 1f))
        chat.addView(quickButton("BHEJ") {
            val text = chatEdit.text.toString().trim()
            if (text.isNotBlank()) {
                chatEdit.setText("")
                hideChatRow()
                if (!MainActivity.orbSendChat(text)) launchBridge("chat", text)
            }
        }, LinearLayout.LayoutParams(-2, -2).apply { leftMargin = dp(6) })
        chatRow = chat
        container.addView(chat, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(8) })

        orbParams = WindowManager.LayoutParams(
            dp(64), dp(64),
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
        var downAt = 0L
        orb.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startParamsX = orbParams.x
                    startParamsY = orbParams.y
                    dragged = false
                    downAt = System.currentTimeMillis()
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (Math.abs(dx) > dp(4) || Math.abs(dy) > dp(4)) dragged = true
                    if (dragged) {
                        orbParams.x = (startParamsX + dx).toInt()
                        orbParams.y = (startParamsY + dy).toInt()
                        wm.updateViewLayout(v.rootView, orbParams)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!dragged) {
                        val heldMs = System.currentTimeMillis() - downAt
                        if (heldMs >= 600L) launchMain(null) else setExpanded(!expanded)
                    }
                    true
                }
                else -> false
            }
        }

        wm.addView(container, orbParams)
        root = container
        instance = this
        running = true
    }

    /** X2: STOP = turant band — kill-switch/voice/TTS (activity se) + orb gayab. Hamesha local. */
    private fun orbStopEverything() {
        if (!MainActivity.orbStopAll()) {
            try {
                val nowMs = System.currentTimeMillis()
                getSharedPreferences("vyom_control_audit", MODE_PRIVATE).edit().putBoolean("kill_switch", true)
                    .putLong("kill_switch_since", nowMs).putLong("kill_switch_until", nowMs + 120_000L).apply()
            } catch (_: Exception) { }
        }
        setExpanded(false)
        root?.let { r -> try { windowManager?.removeView(r) } catch (_: Exception) { } }
        root = null
        stopSelf()
    }

    /** X2: app instance mar gaya ho to transparent bridge se MainActivity jagao (ek baar). */
    private fun launchBridge(mode: String, text: String) {
        try {
            val intent = Intent(this, VoiceBridgeActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
                putExtra("vyom_bridge_mode", mode)
                if (text.isNotBlank()) putExtra("vyom_bridge_text", text)
            }
            startActivity(intent)
        } catch (_: Exception) { }
    }

    /** X2: chat row kholo — keyboard ke liye window focusable karo. */
    private fun showChatRow() {
        val row = chatRow ?: return
        quickPanel?.visibility = View.GONE
        row.visibility = View.VISIBLE
        val wm = windowManager ?: return
        orbParams.flags = orbParams.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
        orbParams.width = dp(330)
        orbParams.height = WindowManager.LayoutParams.WRAP_CONTENT
        root?.let { runCatching { wm.updateViewLayout(it, orbParams) } }
        chatInputOrb?.requestFocus()
        try {
            val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
            chatInputOrb?.let { imm.showSoftInput(it, InputMethodManager.SHOW_IMPLICIT) }
        } catch (_: Exception) { }
    }

    private fun hideChatRow() {
        val row = chatRow ?: return
        if (row.visibility == View.GONE) return
        row.visibility = View.GONE
        orbParams.flags = orbParams.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        try {
            (getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager)
                ?.hideSoftInputFromWindow(chatInputOrb?.windowToken, 0)
        } catch (_: Exception) { }
        setExpanded(false)
    }

    private fun setExpanded(exp: Boolean) {
        expanded = exp
        if (!exp) {
            chatRow?.visibility = View.GONE
            orbParams.flags = orbParams.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        }
        quickPanel?.visibility = if (exp) View.VISIBLE else View.GONE
        val wm = windowManager ?: return
        if (exp) {
            orbParams.width = dp(330)
            orbParams.height = WindowManager.LayoutParams.WRAP_CONTENT
            val maxY = (resources.displayMetrics.heightPixels - dp(170)).coerceAtLeast(0)
            if (orbParams.y > maxY) orbParams.y = maxY
        } else {
            orbParams.width = dp(64)
            orbParams.height = dp(64)
        }
        root?.let { runCatching { wm.updateViewLayout(it, orbParams) } }
        orbView?.invalidate()
    }

    private fun launchMain(extra: String?) {
        try {
            val intent = Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                if (extra != null) putExtra(extra, true)
            }
            startActivity(intent)
        } catch (_: Exception) {
        }
    }

    override fun onDestroy() {
        running = false
        instance = null
        root?.let { r ->
            try { windowManager?.removeView(r) } catch (_: Exception) { }
        }
        root = null
        super.onDestroy()
    }

    private fun dp(value: Int): Int = (value * density).toInt()

    /** Animated orb face: glow pulse, dashed ring, satellite orbits, waveform bars. */
    private class OrbView(context: Context) : View(context) {
        private val handler = Handler(Looper.getMainLooper())
        private var animating = false
        private var logo: Bitmap? = null
        private var musicCacheAt = 0L
        private var musicCache = false

        // X10: gaana baj raha hai to chibi dance karega (1s cache — har frame binder call nahi)
        private fun musicPlayingCached(): Boolean {
            val now = System.currentTimeMillis()
            if (now - musicCacheAt > 1000L) {
                musicCacheAt = now
                musicCache = runCatching {
                    val am = context.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager
                    am.isMusicActive
                }.getOrDefault(false)
            }
            return musicCache
        }
        private val loop = object : Runnable {
            override fun run() {
                if (animating) {
                    invalidate()
                    handler.postDelayed(this, if (VyomOrbService.mode == 5) 250L else 33L)
                }
            }
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            if (logo == null) {
                logo = runCatching { BitmapFactory.decodeResource(resources, R.drawable.ic_launcher_vyom) }.getOrNull()
            }
            animating = true
            handler.post(loop)
        }

        override fun onDetachedFromWindow() {
            animating = false
            handler.removeCallbacks(loop)
            super.onDetachedFromWindow()
        }

        private fun accent(): Int = when (VyomOrbService.mode) {
            1 -> 0xFFD946EF.toInt()
            2 -> 0xFFA78BFA.toInt()
            4 -> 0xFF9BA3B4.toInt()
            5 -> 0xFFFF5C7A.toInt()
            else -> 0xFF8B5CF6.toInt()
        }

        private fun speedMul(): Float = when (VyomOrbService.mode) {
            1 -> 2.2f
            2 -> 1.6f
            4 -> 0.35f
            5 -> 0f
            else -> 1f
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            val cx = w / 2f
            val cy = h / 2f
            val r = min(w, h) / 2f
            val t = System.currentTimeMillis() / 1000f * speedMul()
            val accent = accent()
            val pulse = 1f + 0.06f * sin(t * 2.1f)
            // outer glow
            val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    cx, cy, r * 1.3f * pulse,
                    intArrayOf(Color.argb(95, Color.red(accent), Color.green(accent), Color.blue(accent)), Color.TRANSPARENT),
                    null, Shader.TileMode.CLAMP
                )
            }
            canvas.drawCircle(cx, cy, r * 1.3f * pulse, glowPaint)
            // rotating dashed ring
            val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = r * 0.055f
                color = accent
                pathEffect = DashPathEffect(floatArrayOf(r * 0.16f, r * 0.10f), -t * r * 0.35f)
            }
            canvas.drawCircle(cx, cy, r * 0.94f, ringPaint)
            // tilted satellite orbits
            val orbitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = r * 0.03f
                color = Color.argb(120, Color.red(accent), Color.green(accent), Color.blue(accent))
            }
            val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
            for (k in 0..1) {
                val orbitR = r * (0.82f - k * 0.12f)
                canvas.save()
                canvas.translate(cx, cy)
                canvas.rotate(Math.toDegrees(0.35f + k * 0.55).toFloat())
                canvas.scale(1f, 0.42f)
                canvas.drawCircle(0f, 0f, orbitR, orbitPaint)
                val a = t * (1.1f + k * 0.7f) + k * 2.2f
                canvas.drawCircle(cos(a) * orbitR, sin(a) * orbitR, r * 0.07f, dotPaint)
                canvas.restore()
            }
            // obsidian disc
            val discPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    cx - r * 0.3f, cy - r * 0.35f, r * 1.3f,
                    intArrayOf(0xFF2A2140.toInt(), 0xFF0C0C11.toInt()), null, Shader.TileMode.CLAMP
                )
            }
            canvas.drawCircle(cx, cy, r * 0.78f * pulse, discPaint)
            // waveform bars in calm/thinking modes
            if (VyomOrbService.mode == 0 || VyomOrbService.mode == 2) {
                val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
                val bars = 5
                val bw = r * 0.07f
                val gap = r * 0.09f
                var x = cx - (bars * bw + (bars - 1) * gap) / 2f
                val baseY = cy + r * 0.52f
                for (i in 0 until bars) {
                    val bh = r * (0.10f + 0.16f * (0.5f + 0.5f * sin(t * 3f + i * 1.3f)))
                    canvas.drawRoundRect(RectF(x, baseY - bh, x + bw, baseY + bh * 0.4f), bw / 2, bw / 2, barPaint)
                    x += bw + gap
                }
            }
            // X10: center me chibi character — launcher logo asset untouched, orb me character rehta hai
            drawChibi(canvas, cx, cy, r, t, accent)
        }

        /** X10: chibi character — orb ke beech me zinda mascot. Mood: mode + override + music se. */
        private fun drawChibi(canvas: Canvas, cx: Float, cy: Float, r: Float, t: Float, accent: Int) {
            val mode = VyomOrbService.mode
            val override = if (System.currentTimeMillis() < VyomOrbService.moodUntil) VyomOrbService.moodOverride else 0
            val music = musicPlayingCached()
            // mood: 1 happy, 2 speaking, 3 sad, 4 sleepy, 5 cheer, 6 dance
            val mood = when {
                override == 2 -> 5
                override == 3 -> 3
                mode == 5 -> 3
                mode == 4 -> 4
                mode == 2 -> 2
                music && mode == 0 -> 6
                else -> 1
            }
            val discR = r * 0.78f
            val bounce = sin(t * if (mood == 6) 6.0f else 2.2f) * (if (mood == 6) r * 0.075f else r * 0.028f)
            val headR = discR * 0.60f
            val headCx = cx
            val headCy = cy - discR * 0.10f + bounce
            val skin = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFE3C9.toInt() }
            val hairPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
            val darkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF2B2438.toInt() }
            val strokeDark = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = headR * 0.10f
                strokeCap = Paint.Cap.ROUND
                color = 0xFF2B2438.toInt()
            }
            canvas.save()
            // X11: squash-stretch — uchhal ke saath dabaav aur phailav
            val squash = 1f + sin(t * (if (mood == 6) 6.0f else 2.2f)) * 0.05f
            canvas.scale(2f - squash, squash, cx, cy)
            if (mood == 6) {
                canvas.translate(cx, cy)
                canvas.rotate(sin(t * 4f) * 6f)
                canvas.translate(-cx, -cy)
            }
            // hoodie body
            val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb((Color.red(accent) * 0.45f).toInt(), (Color.green(accent) * 0.45f).toInt(), (Color.blue(accent) * 0.55f).toInt())
            }
            canvas.drawRoundRect(RectF(cx - discR * 0.40f, headCy + headR * 0.55f, cx + discR * 0.40f, headCy + headR * 1.38f), discR * 0.18f, discR * 0.18f, bodyPaint)
            // ears + head
            canvas.drawCircle(headCx - headR * 0.98f, headCy + headR * 0.08f, headR * 0.20f, skin)
            canvas.drawCircle(headCx + headR * 0.98f, headCy + headR * 0.08f, headR * 0.20f, skin)
            canvas.drawCircle(headCx, headCy, headR, skin)
            // X11: cartoon outline — sticker jaisi saaf kinari
            canvas.drawCircle(headCx, headCy, headR, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; strokeWidth = headR * 0.045f; color = 0xFF2B2438.toInt()
            })
            // hair cap + tuft
            canvas.drawArc(RectF(headCx - headR, headCy - headR, headCx + headR, headCy + headR), 180f, 180f, true, hairPaint)
            val tuft = Path().apply {
                // X11: anime spikes — teen nukeele baal
                moveTo(headCx - headR * 0.55f, headCy - headR * 0.72f)
                lineTo(headCx - headR * 0.62f, headCy - headR * 1.18f)
                lineTo(headCx - headR * 0.28f, headCy - headR * 0.95f)
                lineTo(headCx - headR * 0.10f, headCy - headR * 1.30f)
                lineTo(headCx + headR * 0.14f, headCy - headR * 0.98f)
                lineTo(headCx + headR * 0.34f, headCy - headR * 1.22f)
                lineTo(headCx + headR * 0.52f, headCy - headR * 0.92f)
                quadTo(headCx, headCy - headR * 0.78f, headCx - headR * 0.55f, headCy - headR * 0.72f)
                close()
            }
            canvas.drawPath(tuft, hairPaint)
            // blush
            val blush = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(115, 255, 130, 150) }
            canvas.drawOval(RectF(headCx - headR * 0.74f, headCy + headR * 0.16f, headCx - headR * 0.38f, headCy + headR * 0.40f), blush)
            canvas.drawOval(RectF(headCx + headR * 0.38f, headCy + headR * 0.16f, headCx + headR * 0.74f, headCy + headR * 0.40f), blush)
            // eyes
            val eyeY = headCy - headR * 0.08f
            val eyeDx = headR * 0.36f
            val blink = ((t * 0.9f) % 3.4f) < 0.10f
            fun eyeArc(ex: Float, topHalf: Boolean) {
                val rect = RectF(ex - headR * 0.13f, eyeY - headR * 0.11f, ex + headR * 0.13f, eyeY + headR * 0.11f)
                canvas.drawArc(rect, if (topHalf) 180f else 0f, 180f, false, strokeDark)
            }
            fun eyeOpen(ex: Float, small: Boolean) {
                val ew = headR * (if (small) 0.09f else 0.115f)
                val eh = headR * (if (small) 0.12f else 0.17f)
                canvas.drawOval(RectF(ex - ew, eyeY - eh, ex + ew, eyeY + eh), darkPaint)
                val hi = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
                canvas.drawCircle(ex + ew * 0.35f, eyeY - eh * 0.4f, ew * 0.38f, hi)
                canvas.drawCircle(ex - ew * 0.30f, eyeY + eh * 0.45f, ew * 0.20f, hi)
            }
            when (mood) {
                5, 6 -> { eyeArc(headCx - eyeDx, true); eyeArc(headCx + eyeDx, true) }
                4 -> { eyeArc(headCx - eyeDx, false); eyeArc(headCx + eyeDx, false) }
                3 -> {
                    eyeOpen(headCx - eyeDx, true); eyeOpen(headCx + eyeDx, true)
                    val browPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.STROKE; strokeWidth = headR * 0.08f; strokeCap = Paint.Cap.ROUND; color = 0xFF2B2438.toInt()
                    }
                    canvas.drawLine(headCx - eyeDx - headR * 0.14f, eyeY - headR * 0.34f, headCx - eyeDx + headR * 0.12f, eyeY - headR * 0.20f, browPaint)
                    canvas.drawLine(headCx + eyeDx + headR * 0.14f, eyeY - headR * 0.34f, headCx + eyeDx - headR * 0.12f, eyeY - headR * 0.20f, browPaint)
                }
                else -> {
                    if (mood == 1 && blink) { eyeArc(headCx - eyeDx, false); eyeArc(headCx + eyeDx, false) }
                    else { eyeOpen(headCx - eyeDx, false); eyeOpen(headCx + eyeDx, false) }
                }
            }
            // mouth
            val mouthY = headCy + headR * 0.30f
            when (mood) {
                2 -> {
                    val mh = headR * (0.05f + 0.11f * (0.5f + 0.5f * sin(t * 9f)))
                    val mouthPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF7A3B47.toInt() }
                    canvas.drawOval(RectF(headCx - headR * 0.13f, mouthY - mh, headCx + headR * 0.13f, mouthY + mh), mouthPaint)
                }
                5 -> {
                    val mouthPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF7A3B47.toInt() }
                    canvas.drawArc(RectF(headCx - headR * 0.20f, mouthY - headR * 0.10f, headCx + headR * 0.20f, mouthY + headR * 0.26f), 0f, 180f, true, mouthPaint)
                    val tongue = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFF8FA3.toInt() }
                    canvas.drawOval(RectF(headCx - headR * 0.11f, mouthY + headR * 0.10f, headCx + headR * 0.11f, mouthY + headR * 0.24f), tongue)
                    // X11: cheer par haath wave karega
                    val handA = sin(t * 8f) * 0.7f
                    val handPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFE3C9.toInt() }
                    canvas.drawCircle(headCx + headR * 1.02f + cos(handA) * headR * 0.10f, headCy + headR * 0.18f - sin(handA) * headR * 0.12f, headR * 0.14f, handPaint)
                }
                3 -> {
                    val rect = RectF(headCx - headR * 0.16f, mouthY - headR * 0.16f, headCx + headR * 0.16f, mouthY + headR * 0.05f)
                    canvas.drawArc(rect, 200f, 140f, false, strokeDark)
                }
                4 -> {
                    val yawn = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF7A3B47.toInt() }
                    canvas.drawOval(RectF(headCx - headR * 0.08f, mouthY - headR * 0.09f, headCx + headR * 0.08f, mouthY + headR * 0.09f), yawn)
                    val zPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Color.argb(190, 255, 255, 255)
                        typeface = android.graphics.Typeface.DEFAULT_BOLD
                        textSize = headR * 0.34f
                    }
                    canvas.drawText("Z", headCx + headR * 0.55f, headCy - headR * 0.70f, zPaint)
                    zPaint.textSize = headR * 0.24f
                    zPaint.alpha = 130
                    canvas.drawText("Z", headCx + headR * 0.80f, headCy - headR * 0.95f, zPaint)
                }
                else -> {
                    val rect = RectF(headCx - headR * 0.18f, mouthY - headR * 0.14f, headCx + headR * 0.18f, mouthY + headR * 0.10f)
                    canvas.drawArc(rect, 25f, 130f, false, strokeDark)
                }
            }
            // X11: cheer par sunehre sparkles, dance par music notes
            if (mood == 5 || mood == 6) {
                val sparkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFD93D.toInt() }
                val sparkles = listOf(0.30f to 0.55f, 2.4f to 0.78f, 4.2f to 0.45f, 5.5f to 0.88f)
                for ((phase, dist) in sparkles) {
                    val sx = headCx + cos(t * 2f + phase) * headR * dist * 1.30f
                    val sy = headCy - headR * 0.60f + sin(t * 2f + phase) * headR * 0.28f
                    val ss = headR * 0.10f * (0.6f + 0.4f * sin(t * 5f + phase * 2f))
                    val star = Path().apply {
                        moveTo(sx, sy - ss); lineTo(sx + ss * 0.28f, sy - ss * 0.28f); lineTo(sx + ss, sy)
                        lineTo(sx + ss * 0.28f, sy + ss * 0.28f); lineTo(sx, sy + ss); lineTo(sx - ss * 0.28f, sy + ss * 0.28f)
                        lineTo(sx - ss, sy); lineTo(sx - ss * 0.28f, sy - ss * 0.28f); close()
                    }
                    canvas.drawPath(star, sparkPaint)
                }
            }
            if (mood == 6) {
                val notePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accent }
                for (i in 0..1) {
                    val nx = headCx + (if (i == 0) -headR * 1.08f else headR * 0.98f) + sin(t * 3f + i * 2f) * headR * 0.08f
                    val ny = headCy - headR * 0.78f - i * headR * 0.30f + cos(t * 4f + i) * headR * 0.10f
                    canvas.drawOval(RectF(nx - headR * 0.11f, ny, nx + headR * 0.11f, ny + headR * 0.09f), notePaint)
                    canvas.drawRect(RectF(nx + headR * 0.09f, ny - headR * 0.34f, nx + headR * 0.14f, ny + headR * 0.02f), notePaint)
                    canvas.drawRect(RectF(nx + headR * 0.09f, ny - headR * 0.34f, nx + headR * 0.24f, ny - headR * 0.26f), notePaint)
                }
            }
            canvas.restore()
        }
    }

    companion object {
        @Volatile
        var running: Boolean = false

        @Volatile
        var accentColor: Int = 0 // set by MainActivity before/while running

        /** VyomDesignSpec orbMode ints: 0 ready/listening, 1 task, 2 thinking/speaking, 4 muted, 5 error. */
        @Volatile
        var mode: Int = 0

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
            instance?.orbView?.invalidate()
        }

        fun pushMode(m: Int) {
            mode = m
            instance?.orbView?.invalidate()
        }

        /** X10: chibi mood override — 2 cheer, 3 sad. Duration ke baad mood wapas mode par. */
        @Volatile
        var moodOverride: Int = 0

        @Volatile
        var moodUntil: Long = 0L

        fun pushMood(m: Int, durationMs: Long) {
            moodOverride = m
            moodUntil = System.currentTimeMillis() + durationMs
            instance?.orbView?.invalidate()
        }

        fun start(context: Context) {
            if (!Settings.canDrawOverlays(context)) return
            context.startService(Intent(context, VyomOrbService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, VyomOrbService::class.java))
        }
    }
}
