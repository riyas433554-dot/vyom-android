package com.hermes.assistant

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.widget.Button

/**
 * Vyom Design System v2 tokens.
 * Palette and component geometry follow the supplied "Vyom — Design System v2 + screens" reference.
 */
internal object VyomTheme {
    // Vyom Obsidian tokens (Batch U redesign) - mirrors VyomDesignSpec values.
    const val BACKGROUND: Int = 0xFF050507.toInt()
    const val SURFACE_GLASS: Int = 0xE60C0C11.toInt()
    const val SURFACE_GLASS_SOFT: Int = 0xB80C0C11.toInt()
    const val SURFACE_USER_BUBBLE: Int = 0xFF0E3A55.toInt()
    const val SURFACE_ASSISTANT_BUBBLE: Int = 0xE60C0C11.toInt()
    const val SURFACE_TASK_CARD: Int = 0xC70C0C11.toInt()
    const val TEXT_PRIMARY: Int = 0xFFF5F7FA.toInt()
    const val TEXT_SECONDARY: Int = 0xFF9BA3B4.toInt()
    const val ACCENT_CYAN: Int = 0xFF38BDF8.toInt()
    const val ACCENT_TEAL: Int = ACCENT_CYAN
    const val ACCENT_VIOLET: Int = 0xFF8B5CF6.toInt()
    const val ACCENT_MAGENTA: Int = 0xFFD946EF.toInt()
    const val ACCENT_AMBER: Int = 0xFFFBBF24.toInt()
    const val ACCENT_GREEN: Int = 0xFF34D399.toInt()
    const val ACCENT_DANGER: Int = 0xFFFF5C7A.toInt()
    const val BORDER_SUBTLE: Int = 0x503E4A63
    const val BORDER_GLASS: Int = 0x483E4A63
    const val RADIUS_SMALL_DP = 12
    const val RADIUS_LARGE_DP = 22
    const val RADIUS_CHAT_DP = 20
    const val RADIUS_XL_DP = 28
    const val RADIUS_PILL_DP = 999
    const val SPACE_XS_DP = 4
    const val SPACE_SM_DP = 8
    const val SPACE_MD_DP = 12
    const val SPACE_LG_DP = 16
    const val SPACE_XL_DP = 24
    const val SPACE_2XL_DP = 32
    const val SPACE_3XL_DP = 48
    const val TYPE_CAPTION_SP = 10
    const val TYPE_SMALL_SP = 12
    const val TYPE_LABEL_SP = 14
    const val TYPE_BODY_SP = 16
    const val TYPE_SUBTITLE_SP = 18
    const val TYPE_TITLE_SP = 24
    const val TYPE_HERO_SP = 32
    const val TYPE_DISPLAY_SP = 40
    const val GLASS_BLUR_MIN_DP = 20
    const val GLASS_BLUR_MAX_DP = 40

    fun accent(context: Context, theme: String = "cyan"): Int = when (theme.lowercase()) {
        "amber" -> ACCENT_AMBER
        "violet" -> ACCENT_VIOLET
        "green" -> ACCENT_GREEN
        "danger", "red" -> ACCENT_DANGER
        else -> ACCENT_CYAN
    }

    fun panel(context: Context, theme: String = "cyan"): GradientDrawable {
        val color = accent(context, theme)
        return GradientDrawable().apply {
            setColor(0xFF0C0C11.toInt())
            cornerRadius = RADIUS_LARGE_DP * context.resources.displayMetrics.density
            setStroke((context.resources.displayMetrics.density).toInt().coerceAtLeast(1),
                Color.argb(105, Color.red(color), Color.green(color), Color.blue(color)))
        }
    }

    fun glass(context: Context, radiusDp: Int = RADIUS_LARGE_DP, accent: Int = ACCENT_CYAN): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(SURFACE_GLASS)
            cornerRadius = radiusDp * context.resources.displayMetrics.density
            setStroke((context.resources.displayMetrics.density).toInt().coerceAtLeast(1),
                Color.argb(110, Color.red(accent), Color.green(accent), Color.blue(accent)))
        }

    fun stylePill(button: Button, context: Context, theme: String = "cyan", variant: String = "primary") {
        val color = when (variant.lowercase()) {
            "danger" -> ACCENT_DANGER
            "secondary" -> accent(context, theme)
            "amber" -> ACCENT_AMBER
            "violet" -> ACCENT_VIOLET
            "green" -> ACCENT_GREEN
            else -> accent(context, theme)
        }
        val density = context.resources.displayMetrics.density
        button.background = when (variant.lowercase()) {
            "secondary" -> GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(Color.argb(24, Color.red(color), Color.green(color), Color.blue(color)))
                cornerRadius = 999f * density
                setStroke((density).toInt().coerceAtLeast(1),
                    Color.argb(150, Color.red(color), Color.green(color), Color.blue(color)))
            }
            "danger" -> GradientDrawable().apply {
                setColor(ACCENT_DANGER)
                cornerRadius = 999f * density
            }
            else -> {
                GradientDrawable().apply {
                    setColor(color)
                    cornerRadius = 999f * density
                    setStroke((density).toInt().coerceAtLeast(1), color)
                }
            }
        }
        button.setTextColor(if (variant.lowercase() == "secondary") color else Color.rgb(4, 20, 30))
        button.isAllCaps = false
        button.textSize = 14f
        button.minHeight = (44f * density).toInt()
        button.setPadding((16f * density).toInt(), 0, (16f * density).toInt(), 0)
        button.elevation = if (variant.lowercase() == "secondary") 0f else 3f * density
    }
}
