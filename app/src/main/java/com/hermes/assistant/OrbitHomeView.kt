package com.hermes.assistant

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Orbit cards show compact snapshots from the authenticated Vyom task API.
 * The Tasks panel remains the canonical detailed task view.
 */
internal class OrbitHomeView(context: Context) : View(context) {
    private val orbitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(27, 61, 102)
        style = Paint.Style.STROKE
        strokeWidth = dp(1f)
        pathEffect = android.graphics.DashPathEffect(floatArrayOf(dp(4f), dp(5f)), 0f)
    }
    private val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = VyomTheme.SURFACE_ASSISTANT_BUBBLE }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1f)
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(207, 232, 255)
        textSize = dp(11f)
        typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
    }
    private var rotation = 0f
    private var downX = 0f
    private var dragging = false
    private var tasks: List<Pair<String, String>> = emptyList()
    private var accentColor: Int = Color.rgb(56, 189, 248)
    private var liteMode: Boolean = false
    private val colors = intArrayOf(
        Color.rgb(56, 189, 248), Color.rgb(167, 139, 250), Color.rgb(251, 191, 36),
        Color.rgb(244, 114, 182), Color.rgb(52, 211, 153)
    )

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        // B2 clean home: dashed orbit ring + task cards removed — tasks live in
        // the Tasks screen; the canvas stays clear behind the orb.
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                dragging = true
                return true
            }
            MotionEvent.ACTION_MOVE -> if (dragging) {
                rotation += (event.x - downX) * 0.35f
                downX = event.x
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = false
                return true
            }
        }
        return true
    }

    fun setAccentColor(color: Int) {
        accentColor = color
        invalidate()
    }

    fun setLiteMode(enabled: Boolean) {
        liteMode = enabled
        invalidate()
    }

    fun setTaskSnapshots(items: List<Pair<String, String>>) {
        tasks = items
        invalidate()
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}
