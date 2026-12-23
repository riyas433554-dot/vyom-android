package com.hermes.assistant

import android.content.Context
import android.graphics.PixelFormat
import android.opengl.GLSurfaceView

class OrbSurfaceView(context: Context) : GLSurfaceView(context) {
    val orbRenderer = OrbRenderer()

    init {
        setEGLContextClientVersion(2)
        setEGLConfigChooser(8, 8, 8, 8, 16, 0)
        holder.setFormat(PixelFormat.TRANSLUCENT)
        // A3a: media-overlay surfaces composite opaque on many devices — the home
        // orb showed a black box behind the particles. In-layout GL blends normally.
        setRenderer(orbRenderer)
        renderMode = RENDERMODE_CONTINUOUSLY
        isClickable = true
    }

    fun setOrbMode(mode: Int) {
        orbRenderer.mode = mode
    }

    fun setOrbState(mode: Int) {
        orbRenderer.stateMode = mode.coerceIn(0, 5)
    }

    fun clearOrbState() {
        orbRenderer.stateMode = -1
    }

    fun setReduceMotion(enabled: Boolean) {
        orbRenderer.reduceMotion = enabled
    }

    fun setLiteMode(enabled: Boolean) {
        orbRenderer.liteMode = enabled
    }

    fun setAudioLevel(level: Float) {
        orbRenderer.audioLevel = level.coerceIn(0f, 1f)
    }

    override fun onPause() {
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
    }
}
