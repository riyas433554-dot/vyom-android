package com.hermes.assistant

import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan

object MarkdownRenderer {
    private val headingPattern = Regex("^(#{1,6})\\s+(.+)$")

    fun render(markdown: String): CharSequence {
        val output = SpannableStringBuilder()
        val lines = markdown.split('\n')
        lines.forEachIndexed { index, line ->
            val heading = headingPattern.matchEntire(line)
            if (heading == null) {
                appendInlineBold(output, line)
            } else {
                val start = output.length
                appendInlineBold(output, heading.groupValues[2])
                val end = output.length
                output.setSpan(StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                val scale = when (heading.groupValues[1].length) {
                    1 -> 1.25f
                    2 -> 1.15f
                    else -> 1.08f
                }
                output.setSpan(RelativeSizeSpan(scale), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            if (index < lines.lastIndex) output.append('\n')
        }
        return output
    }

    private fun appendInlineBold(output: SpannableStringBuilder, line: String) {
        var cursor = 0
        while (cursor < line.length) {
            val open = line.indexOf("**", cursor)
            if (open < 0) {
                output.append(line.substring(cursor))
                return
            }
            val close = line.indexOf("**", open + 2)
            if (close < 0) {
                output.append(line.substring(cursor))
                return
            }
            output.append(line.substring(cursor, open))
            val start = output.length
            output.append(line.substring(open + 2, close))
            output.setSpan(StyleSpan(Typeface.BOLD), start, output.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            cursor = close + 2
        }
    }
}
