package com.hermes.assistant

import android.content.Context
import android.content.SharedPreferences
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * X8 (Claude/GPT proactive blueprint §2): Vyom kab bole, kab chup rahe.
 * decide() pure hai (unit-testable); ProactivityStore prefs me din-band counts,
 * snooze, ignore-learning aur type-blocks rakhta hai. Saare number [T] start values.
 */
internal object ProactivityPolicy {
    enum class Channel { DROP, CARD, VOICE }
    enum class Type { BRIEFING, CASUAL, BATTERY, TASK_FOLLOWUP, REPORT, REMINDER }

    data class Signals(
        val muted: Boolean = false,
        val inCall: Boolean = false,
        val dnd: Boolean = false,
        val mediaPlaying: Boolean = false,
        val screenOn: Boolean = true,
        val quietHours: Boolean = false,
        val canSpeak: Boolean = true,
    )

    data class Candidate(
        val type: Type,
        val value: Float = 0.85f,
        val urgency: Float = 0.75f,
        val ownerScheduled: Boolean = false,
    )

    data class History(
        val voiceToday: Int = 0,
        val casualToday: Int = 0,
        val lastSpokeAt: Long = 0L,
        val snoozeUntil: Long = 0L,
        val weights: Map<Type, Float> = emptyMap(),
        val blocked: Map<Type, Long> = emptyMap(),
    )

    const val MAX_VOICE_PER_DAY = 4        // [T] unsolicited voice/din
    const val MAX_CASUAL_PER_DAY = 2       // [T] blueprint 1; in-session check-in ke liye 2
    const val MIN_GAP_MS = 45 * 60_000L    // [T] blueprint 90 min; session check-in 45 min
    const val VOICE_THRESHOLD = 0.6f
    const val CARD_THRESHOLD = 0.3f

    /** Quiet hours 22:30–07:30 (minute-aware). Owner ke apne reminders isse exempt (ownerScheduled). */
    fun quietNow(cal: Calendar = Calendar.getInstance()): Boolean {
        val mins = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        return mins >= 22 * 60 + 30 || mins < 7 * 60 + 30
    }

    fun decide(c: Candidate, s: Signals, h: History, now: Long): Channel {
        if (s.muted || now < h.snoozeUntil) return Channel.DROP
        if (now < (h.blocked[c.type] ?: 0L)) return Channel.DROP
        if (c.ownerScheduled) return if (s.canSpeak && !s.inCall) Channel.VOICE else Channel.CARD
        if (s.inCall || s.dnd || s.mediaPlaying || s.quietHours) return Channel.CARD
        val score = c.value * c.urgency * (h.weights[c.type] ?: 1.0f)
        if (score < CARD_THRESHOLD) return Channel.DROP
        val voiceOk = score >= VOICE_THRESHOLD && s.screenOn && s.canSpeak &&
            h.voiceToday < MAX_VOICE_PER_DAY &&
            now - h.lastSpokeAt >= MIN_GAP_MS &&
            (c.type != Type.CASUAL || h.casualToday < MAX_CASUAL_PER_DAY)
        return if (voiceOk) Channel.VOICE else Channel.CARD
    }
}

internal class ProactivityStore(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("vyom_proactivity", Context.MODE_PRIVATE)

    private fun dayKey(now: Long): String = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date(now))

    fun snapshot(now: Long = System.currentTimeMillis()): ProactivityPolicy.History {
        val day = dayKey(now)
        val weights = mutableMapOf<ProactivityPolicy.Type, Float>()
        val blocked = mutableMapOf<ProactivityPolicy.Type, Long>()
        for (t in ProactivityPolicy.Type.values()) {
            val until = prefs.getLong("weight_${t.name}_until", 0L)
            if (until > now) weights[t] = prefs.getFloat("weight_${t.name}", 1.0f)
            val bUntil = prefs.getLong("blocked_${t.name}", 0L)
            if (bUntil > now) blocked[t] = bUntil
        }
        return ProactivityPolicy.History(
            voiceToday = prefs.getInt("vt_$day", 0),
            casualToday = prefs.getInt("vc_${ProactivityPolicy.Type.CASUAL.name}_$day", 0),
            lastSpokeAt = prefs.getLong("last_spoke", 0L),
            snoozeUntil = prefs.getLong("snooze_until", 0L),
            weights = weights,
            blocked = blocked,
        )
    }

    fun recordSpoken(type: ProactivityPolicy.Type, now: Long = System.currentTimeMillis()) {
        val day = dayKey(now)
        val e = prefs.edit()
            .putInt("vt_$day", prefs.getInt("vt_$day", 0) + 1)
            .putInt("vc_${type.name}_$day", prefs.getInt("vc_${type.name}_$day", 0) + 1)
            .putLong("last_spoke", now)
        e.apply()
    }

    /** 3 baar ignore → us type ka weight 7 din aadha (blueprint §2 feedback). */
    fun noteIgnored(type: ProactivityPolicy.Type, now: Long = System.currentTimeMillis()) {
        val key = "ignore_${type.name}_${dayKey(now)}"
        val n = prefs.getInt(key, 0) + 1
        val e = prefs.edit()
        if (n >= 3) {
            e.putInt(key, 0)
                .putFloat("weight_${type.name}", 0.5f)
                .putLong("weight_${type.name}_until", now + 7L * 24 * 3600 * 1000)
        } else {
            e.putInt(key, n)
        }
        e.apply()
    }

    /** "Ye bakwaas hai" jaisa seedha feedback → type 7 din band. */
    fun blockType(type: ProactivityPolicy.Type, days: Long = 7, now: Long = System.currentTimeMillis()) {
        prefs.edit().putLong("blocked_${type.name}", now + days * 24 * 3600 * 1000).apply()
    }

    fun snooze(now: Long = System.currentTimeMillis(), hours: Float = 2f) {
        prefs.edit().putLong("snooze_until", now + (hours * 3600_000).toLong()).apply()
    }

    fun briefingDoneToday(now: Long = System.currentTimeMillis()): Boolean =
        prefs.getBoolean("briefing_${dayKey(now)}", false)

    fun markBriefingDone(now: Long = System.currentTimeMillis()) {
        prefs.edit().putBoolean("briefing_${dayKey(now)}", true).apply()
    }

    fun batteryWarnedToday(now: Long = System.currentTimeMillis()): Boolean =
        prefs.getBoolean("batt_${dayKey(now)}", false)

    fun markBatteryWarned(now: Long = System.currentTimeMillis()) {
        prefs.edit().putBoolean("batt_${dayKey(now)}", true).apply()
    }

    fun diaryText(now: Long = System.currentTimeMillis()): String? =
        prefs.getString("diary_${dayKey(now)}", null)

    fun saveDiary(text: String, now: Long = System.currentTimeMillis()) {
        prefs.edit().putString("diary_${dayKey(now)}", text).apply()
    }
}
