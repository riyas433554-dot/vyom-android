package com.hermes.assistant

import android.content.Intent
import android.content.pm.PackageManager
import kotlin.math.abs

/**
 * H2a: the offline STT mishears app names ("youbute" for "youtube").
 * Corrects an isolated word to an installed launcher app label when the
 * edit distance is tiny; every other word passes through untouched.
 */
internal object VyomCommandFuzz {
    private var labels: List<String> = emptyList()
    private var labelsAtMs = 0L

    private fun launcherLabels(pm: PackageManager): List<String> {
        val now = System.currentTimeMillis()
        if (labels.isNotEmpty() && now - labelsAtMs < 60_000L) return labels
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        labels = try {
            pm.queryIntentActivities(intent, 0)
                .mapNotNull { it.loadLabel(pm)?.toString()?.trim() }
                .filter { it.length >= 4 }
                .distinct()
        } catch (_: Exception) {
            emptyList()
        }
        labelsAtMs = now
        return labels
    }

    /** Pure core: nearest label within a tight edit distance, or null. */
    fun bestMatch(word: String, known: List<String>): String? {
        val bare = word.lowercase()
        if (bare.length < 4) return null
        if (known.any { it.equals(bare, true) }) return null
        val limit = if (bare.length >= 7) 2 else 1
        var best: String? = null
        var bestDist = Int.MAX_VALUE
        for (label in known) {
            val l = label.lowercase()
            if (abs(l.length - bare.length) > limit) continue
            val d = distance(bare, l)
            if (d in 1..limit && d < bestDist) {
                bestDist = d
                best = label
            }
        }
        return best
    }

    fun correct(text: String, pm: PackageManager): String {
        val known = launcherLabels(pm)
        if (known.isEmpty()) return text
        val tokens = text.split(Regex("(?<=\\s)"))
        return tokens.joinToString("") { token ->
            val word = token.trim()
            if (word.length < 4) token
            else {
                val match = bestMatch(word, known)
                if (match == null) token else token.replace(word, match)
            }
        }
    }

    private fun distance(a: String, b: String): Int {
        if (a == b) return 0
        val m = a.length
        val n = b.length
        var prev = IntArray(n + 1) { it }
        for (i in 1..m) {
            val cur = IntArray(n + 1)
            cur[0] = i
            for (j in 1..n) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(cur[j - 1] + 1, prev[j] + 1, prev[j - 1] + cost)
            }
            prev = cur
        }
        return prev[n]
    }
}
