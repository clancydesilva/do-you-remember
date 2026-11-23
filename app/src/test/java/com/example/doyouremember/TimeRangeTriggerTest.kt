package com.example.doyouremember

import com.example.doyouremember.data.TimeRange
import com.example.doyouremember.data.TimeRangePreferences
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

// Unit tests verifying time-range notification start times before, during, and after a block window
class TimeRangeTriggerTest {

    @Test
    fun taskCreatedDuringMorningBlockStaysPastDueDuringAndAfterWindow() {
        // Task created at 08:38 today for Morning block (07:00 - 11:00)
        val createdCalendar = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 8)
            set(Calendar.MINUTE, 38)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val createdAtMillis = createdCalendar.timeInMillis

        // 1. At 08:38 (inside the Morning window), triggerAtMillis <= nowMillis
        val triggerDuringWindow = TimeRangePreferences.computeTriggerForWindow(
            dueAtMillis = null,
            timeRange = TimeRange.MORNING,
            startMinutes = 7 * 60,
            endMinutes = 11 * 60,
            nowMillis = createdAtMillis,
            createdAtMillis = createdAtMillis
        )!!
        assertTrue(triggerDuringWindow <= createdAtMillis)

        // 2. At 14:59 (after the Morning window has ended), triggerAtMillis is STILL <= nowMillis
        // so an incomplete persistent task stays active in the notification shade until ticked off
        val afternoonCalendar = Calendar.getInstance().apply {
            timeInMillis = createdAtMillis
            set(Calendar.HOUR_OF_DAY, 14)
            set(Calendar.MINUTE, 59)
        }
        val afternoonMillis = afternoonCalendar.timeInMillis
        val triggerAfterWindow = TimeRangePreferences.computeTriggerForWindow(
            dueAtMillis = null,
            timeRange = TimeRange.MORNING,
            startMinutes = 7 * 60,
            endMinutes = 11 * 60,
            nowMillis = afternoonMillis,
            createdAtMillis = createdAtMillis
        )!!
        assertTrue(triggerAfterWindow <= afternoonMillis)
    }

    @Test
    fun taskCreatedAfterMorningBlockEndsSchedulesForTomorrowMorning() {
        // Task newly created at 14:15 today for Morning block (07:00 - 11:00)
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
            nowMillis = nowMillis,
            createdAtMillis = nowMillis
        )!!

        assertTrue(triggerMillis > nowMillis)
    }
}
