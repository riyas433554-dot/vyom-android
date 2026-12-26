package com.hermes.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class ProactiveReportPolicyTest {
    private fun at(hour: Int, minute: Int): Long =
        Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    @Test fun morningSchedulesSameDay() {
        val next = ReportScheduler.nextTriggerMillis(at(6, 30))
        val cal = Calendar.getInstance().apply { timeInMillis = next }
        assertEquals(9, cal.get(Calendar.HOUR_OF_DAY))
        assertEquals(Calendar.getInstance().get(Calendar.DAY_OF_YEAR), cal.get(Calendar.DAY_OF_YEAR))
    }

    @Test fun eveningRollsToNextDay() {
        val now = at(21, 5)
        val next = ReportScheduler.nextTriggerMillis(now)
        assertTrue(next > now)
        val cal = Calendar.getInstance().apply { timeInMillis = next }
        assertEquals(9, cal.get(Calendar.HOUR_OF_DAY))
        val deltaHours = (next - now) / 3600_000L
        assertTrue("delta=$deltaHours", deltaHours in 2L..26L)
    }

    @Test fun exactNineOClockRolls() {
        val now = at(9, 0)
        val next = ReportScheduler.nextTriggerMillis(now)
        assertTrue(next > now + 23 * 3600_000L)
    }

    @Test fun customHourClamped() {
        val next = ReportScheduler.nextTriggerMillis(at(25 - 24, 0), hour = 99)
        val cal = Calendar.getInstance().apply { timeInMillis = next }
        assertEquals(23, cal.get(Calendar.HOUR_OF_DAY))
    }
}
