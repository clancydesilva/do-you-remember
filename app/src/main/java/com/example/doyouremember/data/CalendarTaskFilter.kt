package com.example.doyouremember.data

import java.util.Calendar

// Pure date-matching helper filtering scheduled and repeating tasks for a selected calendar day
object CalendarTaskFilter {

    // Returns tasks scheduled on (year, month, dayOfMonth) plus matching DAILY and WEEKLY recurring tasks
    fun tasksForDate(
        tasks: List<Task>,
        year: Int,
        month: Int,
        dayOfMonth: Int,
        resolveTriggerMillis: ((Task) -> Long?)? = null
    ): List<Task> {
        val dayStart = startOfDayMillis(year, month, dayOfMonth)
        val dayEnd = endOfDayMillis(year, month, dayOfMonth)
        val selectedDayOfWeek = dayOfWeek(dayStart)

        return tasks.filter { task ->
            matchesSelectedDay(task, dayStart, dayEnd, selectedDayOfWeek, resolveTriggerMillis)
        }
    }

    private fun matchesSelectedDay(
        task: Task,
        dayStart: Long,
        dayEnd: Long,
        selectedDayOfWeek: Int,
        resolveTriggerMillis: ((Task) -> Long?)?
    ): Boolean {
        val due = task.dueAtMillis

        // 1. Exact date match on dueAtMillis
        if (due != null && due in dayStart..dayEnd) {
            return true
        }

        // 2. Undated time-block task: match its effective scheduled trigger day when available
        if (due == null && task.timeRange != TimeRange.NONE) {
            val effectiveDayMillis = resolveTriggerMillis?.invoke(task) ?: task.createdAtMillis
            if (effectiveDayMillis in dayStart..dayEnd) {
                return true
            }
        }

        // 3. Repeating DAILY or WEEKLY tasks on or after their initial start date
        if (task.recurrence != Recurrence.NONE && !task.isDone) {
            val anchorMillis = due ?: task.createdAtMillis
            val earliestAnchorDay = startOfTimestampDay(minOf(anchorMillis, task.createdAtMillis))
            if (dayStart < earliestAnchorDay) return false

            return when (task.recurrence) {
                Recurrence.DAILY -> true
                Recurrence.WEEKLY -> dayOfWeek(anchorMillis) == selectedDayOfWeek
                Recurrence.NONE -> false
            }
        }

        return false
    }

    // Default 09:00 timestamp on the chosen calendar day, bumped to next hour if today's 09:00 has passed
    fun defaultPresetMillisForDate(
        year: Int,
        month: Int,
        dayOfMonth: Int,
        nowMillis: Long = System.currentTimeMillis()
    ): Long {
        val preset = Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month)
            set(Calendar.DAY_OF_MONTH, dayOfMonth)
            set(Calendar.HOUR_OF_DAY, 9)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val nowCal = Calendar.getInstance().apply { timeInMillis = nowMillis }
        val isToday = nowCal.get(Calendar.YEAR) == year &&
            nowCal.get(Calendar.MONTH) == month &&
            nowCal.get(Calendar.DAY_OF_MONTH) == dayOfMonth
        if (isToday && preset.timeInMillis <= nowMillis) {
            val nextHour = nowCal.get(Calendar.HOUR_OF_DAY) + 1
            if (nextHour <= 23) {
                preset.set(Calendar.HOUR_OF_DAY, nextHour)
                preset.set(Calendar.MINUTE, 0)
            } else {
                preset.set(Calendar.HOUR_OF_DAY, 23)
                preset.set(Calendar.MINUTE, 59)
            }
        }
        return preset.timeInMillis
    }

    fun startOfDayMillis(year: Int, month: Int, dayOfMonth: Int): Long {
        return Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month)
            set(Calendar.DAY_OF_MONTH, dayOfMonth)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    private fun endOfDayMillis(year: Int, month: Int, dayOfMonth: Int): Long {
        return Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month)
            set(Calendar.DAY_OF_MONTH, dayOfMonth)
            set(Calendar.HOUR_OF_DAY, 23)
            set(Calendar.MINUTE, 59)
            set(Calendar.SECOND, 59)
            set(Calendar.MILLISECOND, 999)
        }.timeInMillis
    }

    private fun startOfTimestampDay(millis: Long): Long {
        val cal = Calendar.getInstance().apply { timeInMillis = millis }
        return startOfDayMillis(
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH),
            cal.get(Calendar.DAY_OF_MONTH)
        )
    }

    private fun dayOfWeek(millis: Long): Int {
        return Calendar.getInstance().apply { timeInMillis = millis }.get(Calendar.DAY_OF_WEEK)
    }
}
