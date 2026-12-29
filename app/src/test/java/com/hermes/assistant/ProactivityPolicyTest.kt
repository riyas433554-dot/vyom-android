package com.hermes.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class ProactivityPolicyTest {
    private val now = 1_700_000_000_000L
    private val casual = ProactivityPolicy.Candidate(ProactivityPolicy.Type.CASUAL, 0.85f, 0.75f)
    private val briefing = ProactivityPolicy.Candidate(ProactivityPolicy.Type.BRIEFING, 0.9f, 0.8f)

    private fun decide(
        c: ProactivityPolicy.Candidate = casual,
        s: ProactivityPolicy.Signals = ProactivityPolicy.Signals(),
        h: ProactivityPolicy.History = ProactivityPolicy.History(),
    ) = ProactivityPolicy.decide(c, s, h, now)

    @Test fun strongCasualSpeaksWhenAllClear() {
        assertEquals(ProactivityPolicy.Channel.VOICE, decide())
        assertEquals(ProactivityPolicy.Channel.VOICE, decide(c = briefing))
    }

    @Test fun weakScoreDropsOrCards() {
        val weak = ProactivityPolicy.Candidate(ProactivityPolicy.Type.CASUAL, 0.5f, 0.5f) // 0.25
        assertEquals(ProactivityPolicy.Channel.DROP, decide(c = weak))
        val halved = ProactivityPolicy.History(weights = mapOf(ProactivityPolicy.Type.CASUAL to 0.5f)) // 0.32
        assertEquals(ProactivityPolicy.Channel.CARD, decide(h = halved))
    }

    @Test fun hardGatesForceCardNeverVoice() {
        assertEquals(ProactivityPolicy.Channel.CARD, decide(s = ProactivityPolicy.Signals(inCall = true)))
        assertEquals(ProactivityPolicy.Channel.CARD, decide(s = ProactivityPolicy.Signals(dnd = true)))
        assertEquals(ProactivityPolicy.Channel.CARD, decide(s = ProactivityPolicy.Signals(mediaPlaying = true)))
        assertEquals(ProactivityPolicy.Channel.CARD, decide(s = ProactivityPolicy.Signals(quietHours = true)))
    }

    @Test fun mutedSnoozeBlockedDrop() {
        assertEquals(ProactivityPolicy.Channel.DROP, decide(s = ProactivityPolicy.Signals(muted = true)))
        assertEquals(ProactivityPolicy.Channel.DROP, decide(h = ProactivityPolicy.History(snoozeUntil = now + 60_000)))
        val blocked = ProactivityPolicy.History(blocked = mapOf(ProactivityPolicy.Type.CASUAL to now + 86_400_000))
        assertEquals(ProactivityPolicy.Channel.DROP, decide(h = blocked))
        // dusra type blocked se affect nahi hota
        assertEquals(ProactivityPolicy.Channel.VOICE, decide(c = briefing, h = blocked))
    }

    @Test fun budgetsAndGapForceCard() {
        assertEquals(ProactivityPolicy.Channel.CARD, decide(h = ProactivityPolicy.History(voiceToday = 4)))
        assertEquals(ProactivityPolicy.Channel.CARD, decide(h = ProactivityPolicy.History(casualToday = 2)))
        assertEquals(ProactivityPolicy.Channel.VOICE, decide(c = briefing, h = ProactivityPolicy.History(casualToday = 2)))
        assertEquals(ProactivityPolicy.Channel.CARD, decide(c = briefing, h = ProactivityPolicy.History(voiceToday = 4)))
        val recent = ProactivityPolicy.History(lastSpokeAt = now - 10 * 60_000L)
        assertEquals(ProactivityPolicy.Channel.CARD, decide(h = recent))
        assertEquals(ProactivityPolicy.Channel.CARD, decide(s = ProactivityPolicy.Signals(screenOn = false)))
        assertEquals(ProactivityPolicy.Channel.CARD, decide(s = ProactivityPolicy.Signals(canSpeak = false)))
    }

    @Test fun ownerScheduledBypassesBudgetButNotCall() {
        val reminder = ProactivityPolicy.Candidate(ProactivityPolicy.Type.REMINDER, 0.1f, 0.1f, ownerScheduled = true)
        val maxed = ProactivityPolicy.History(voiceToday = 99, snoozeUntil = 0L)
        assertEquals(ProactivityPolicy.Channel.VOICE, decide(c = reminder, h = maxed))
        assertEquals(ProactivityPolicy.Channel.CARD, decide(c = reminder, s = ProactivityPolicy.Signals(inCall = true)))
        assertEquals(ProactivityPolicy.Channel.CARD, decide(c = reminder, s = ProactivityPolicy.Signals(canSpeak = false)))
        assertEquals(ProactivityPolicy.Channel.CARD, decide(c = reminder, s = ProactivityPolicy.Signals(quietHours = true, canSpeak = false)))
    }

    @Test fun quietHoursWindowMinuteAware() {
        fun at(hour: Int, minute: Int): Boolean {
            val cal = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, minute)
                set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }
            return ProactivityPolicy.quietNow(cal)
        }
        assertTrue(at(22, 30)); assertTrue(at(23, 59)); assertTrue(at(0, 0)); assertTrue(at(7, 29))
        assertFalse(at(22, 29)); assertFalse(at(7, 30)); assertFalse(at(12, 0)); assertFalse(at(21, 59))
    }
}
