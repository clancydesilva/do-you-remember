package com.example.doyouremember.data

import android.content.Context
import java.util.Calendar
import java.util.Locale

// Manages user-defined start and end times for Morning, Afternoon, Evening, and Night blocks
class TimeRangePreferences(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    // Retrieves the configured start time of a block in minutes from midnight
    fun getStartMinutes(range: TimeRange): Int {
        return prefs.getInt(keyStart(range), defaultStartMinutes(range))
    }

    // Retrieves the configured end time of a block in minutes from midnight
    fun getEndMinutes(range: TimeRange): Int {
        return prefs.getInt(keyEnd(range), defaultEndMinutes(range))
    }

    // Persists a custom start time for the specified time-of-day block
    fun setStartMinutes(range: TimeRange, minutesFromMidnight: Int) {
        prefs.edit().putInt(keyStart(range), minutesFromMidnight.coerceIn(0, 23 * 60 + 59)).apply()
    }

    // Persists a custom end time for the specified time-of-day block
    fun setEndMinutes(range: TimeRange, minutesFromMidnight: Int) {
        prefs.edit().putInt(keyEnd(range), minutesFromMidnight.coerceIn(0, 23 * 60 + 59)).apply()
    }

    // Restores all four time-of-day blocks to their default hours
    fun resetToDefaults() {
        prefs.edit().clear().apply()
    }

    // Formats a human-readable range summary such as "07:00 - 11:00"
    fun formatBlockWindow(range: TimeRange): String {
        val start = formatMinutes(getStartMinutes(range))
        val end = formatMinutes(getEndMinutes(range))
        return "$start - $end"
    }

    // Calculates the next notification timestamp for a task from its date/time and time-range block
    fun computeTriggerAtMillis(
        dueAtMillis: Long?,
        timeRange: TimeRange,
        nowMillis: Long = System.currentTimeMillis()
    ): Long? {
        return computeTriggerForWindow(
            dueAtMillis = dueAtMillis,
            timeRange = timeRange,
            startMinutes = getStartMinutes(timeRange),
            endMinutes = getEndMinutes(timeRange),
            nowMillis = nowMillis
        )
    }

    private fun keyStart(range: TimeRange): String = "start_${range.name}"
    private fun keyEnd(range: TimeRange): String = "end_${range.name}"

    companion object {
        private const val PREFS_NAME = "time_range_prefs"

        fun defaultStartMinutes(range: TimeRange): Int = when (range) {
            TimeRange.MORNING -> 7 * 60      // 07:00
            TimeRange.AFTERNOON -> 12 * 60   // 12:00
            TimeRange.EVENING -> 17 * 60     // 17:00
            TimeRange.NIGHT -> 21 * 60       // 21:00
            TimeRange.NONE -> 9 * 60
        }

        fun defaultEndMinutes(range: TimeRange): Int = when (range) {
            TimeRange.MORNING -> 11 * 60     // 11:00
            TimeRange.AFTERNOON -> 17 * 60   // 17:00
            TimeRange.EVENING -> 21 * 60     // 21:00
            TimeRange.NIGHT -> 23 * 60 + 59  // 23:59
            TimeRange.NONE -> 10 * 60
        }

        fun formatMinutes(minutesFromMidnight: Int): String {
            val hours = (minutesFromMidnight / 60).coerceIn(0, 23)
            val minutes = (minutesFromMidnight % 60).coerceIn(0, 59)
            return String.format(Locale.US, "%02d:%02d", hours, minutes)
        }

        // Pure helper computing trigger millis: fires immediately if nowMillis is inside the active block
        fun computeTriggerForWindow(
            dueAtMillis: Long?,
            timeRange: TimeRange,
            startMinutes: Int,
            endMinutes: Int,
            nowMillis: Long
        ): Long? {
            if (timeRange == TimeRange.NONE) {
                return dueAtMillis
            }

            val baseMillis = dueAtMillis ?: nowMillis
            val startCalendar = Calendar.getInstance().apply {
                timeInMillis = baseMillis
                set(Calendar.HOUR_OF_DAY, startMinutes / 60)
                set(Calendar.MINUTE, startMinutes % 60)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }

            val endCalendar = Calendar.getInstance().apply {
                timeInMillis = baseMillis
                set(Calendar.HOUR_OF_DAY, endMinutes / 60)
                set(Calendar.MINUTE, endMinutes % 60)
                set(Calendar.SECOND, 59)
                set(Calendar.MILLISECOND, 999)
                if (endMinutes < startMinutes) {
                    add(Calendar.DAY_OF_YEAR, 1)
                }
            }

            // If we are currently inside the chosen block window (e.g. 08:38 during Morning 07:00-11:00), fire now
            if (nowMillis in startCalendar.timeInMillis..endCalendar.timeInMillis) {
                return nowMillis
            }

            // If no explicit future date was set and today's entire block window has already ended, schedule tomorrow
            if (dueAtMillis == null && nowMillis > endCalendar.timeInMillis) {
                startCalendar.add(Calendar.DAY_OF_YEAR, 1)
            }

            return startCalendar.timeInMillis
        }
    }
}
