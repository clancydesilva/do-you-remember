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

    // Calculates the notification start timestamp for a task from its date/time, block, and creation time
    fun computeTriggerAtMillis(
        dueAtMillis: Long?,
        timeRange: TimeRange,
        nowMillis: Long = System.currentTimeMillis(),
        createdAtMillis: Long = nowMillis
    ): Long? {
        return computeTriggerForWindow(
            dueAtMillis = dueAtMillis,
            timeRange = timeRange,
            startMinutes = getStartMinutes(timeRange),
            endMinutes = getEndMinutes(timeRange),
            nowMillis = nowMillis,
            createdAtMillis = createdAtMillis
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

        // Computes when a task's reminder begins appearing; once started, it remains past-due even after the window ends
        fun computeTriggerForWindow(
            dueAtMillis: Long?,
            timeRange: TimeRange,
            startMinutes: Int,
            endMinutes: Int,
            nowMillis: Long,
            createdAtMillis: Long = nowMillis
        ): Long? {
            if (timeRange == TimeRange.NONE) {
                return dueAtMillis
            }

            // Anchor the time block to the explicit due date if chosen, otherwise to when the task was created
            val anchorMillis = dueAtMillis ?: createdAtMillis
            val startCalendar = Calendar.getInstance().apply {
                timeInMillis = anchorMillis
                set(Calendar.HOUR_OF_DAY, startMinutes / 60)
                set(Calendar.MINUTE, startMinutes % 60)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }

            val endCalendar = Calendar.getInstance().apply {
                timeInMillis = anchorMillis
                set(Calendar.HOUR_OF_DAY, endMinutes / 60)
                set(Calendar.MINUTE, endMinutes % 60)
                set(Calendar.SECOND, 59)
                set(Calendar.MILLISECOND, 999)
                if (endMinutes < startMinutes) {
                    add(Calendar.DAY_OF_YEAR, 1)
                }
            }

            // Only schedule for the next day if the task was created after that day's block window had already ended
            if (dueAtMillis == null && createdAtMillis > endCalendar.timeInMillis) {
                startCalendar.add(Calendar.DAY_OF_YEAR, 1)
            }

            return startCalendar.timeInMillis
        }
    }
}
