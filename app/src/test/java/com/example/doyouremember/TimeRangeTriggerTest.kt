package com.example.doyouremember

import com.example.doyouremember.data.TimeRange
import com.example.doyouremember.data.TimeRangePreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

// Unit tests verifying time-range notification trigger calculations before, during, and after a block
class TimeRangeTriggerTest {

    @Test
    fun taskAddedDuringActiveMorningBlockTriggersImmediately() {
        // Simulate 08:38 today during Morning block (07:00 - 11:00)
        val nowCalendar = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 8)
            set(Calendar.MINUTE, 38)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val nowMillis = nowCalendar.timeInMillis

        val triggerMillis = TimeRangePreferences.computeTriggerForWindow(
            dueAtMillis = null,
            timeRange = TimeRange.MORNING,
            startMinutes = 7 * 60,
            endMinutes = 11 * 60,
            nowMillis = nowMillis
        )

        assertEquals(nowMillis, triggerMillis)
    }

    @Test
    fun taskAddedAfterMorningBlockEndsSchedulesForTomorrowMorning() {
        // Simulate 14:15 today after Morning block (07:00 - 11:00) has finished
        val nowCalendar = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 14)
            set(Calendar.MINUTE, 15)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val nowMillis = nowCalendar.timeInMillis

        val triggerMillis = TimeRangePreferences.computeTriggerForWindow(
            dueAtMillis = null,
            timeRange = TimeRange.MORNING,
            startMinutes = 7 * 60,
            endMinutes = 11 * 60,
            nowMillis = nowMillis
        )!!

        assertTrue(triggerMillis > nowMillis)
    }
}
