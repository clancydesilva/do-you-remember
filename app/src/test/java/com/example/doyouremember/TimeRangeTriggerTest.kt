package com.example.doyouremember

import com.example.doyouremember.data.TimeRange
import com.example.doyouremember.data.TimeRangePreferences
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

// Unit tests verifying time-range notification start times on a fixed non-DST date
class TimeRangeTriggerTest {

    private fun fixedTimeMillis(hour: Int, minute: Int): Long {
        return Calendar.getInstance().apply {
            set(2026, Calendar.JUNE, 15, hour, minute, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    @Test
    fun taskCreatedDuringMorningBlockStaysPastDueDuringAndAfterWindow() {
        val createdAtMillis = fixedTimeMillis(8, 38)
        val triggerAtCreation = TimeRangePreferences.computeTriggerForWindow(
            dueAtMillis = null,
            timeRange = TimeRange.MORNING,
            startMinutes = 7 * 60,
            endMinutes = 11 * 60,
            nowMillis = createdAtMillis,
            createdAtMillis = createdAtMillis
        )!!
        assertTrue(triggerAtCreation <= createdAtMillis)

        val afternoonMillis = fixedTimeMillis(14, 59)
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
        val nowMillis = fixedTimeMillis(14, 15)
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
