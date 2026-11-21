package com.example.doyouremember.data

// Helper calculating the next state of a task when its completion checkbox is toggled
object TaskRecurrenceHelper {

    private const val MILLIS_PER_DAY = 24L * 60L * 60L * 1000L
    private const val MILLIS_PER_WEEK = 7L * MILLIS_PER_DAY

    // Resets recurring tasks and advances their due timestamp instead of leaving them completed
    fun applyCompletionToggle(task: Task, nowMillis: Long = System.currentTimeMillis()): Task {
        // Non-recurring tasks simply toggle between done and not done
        if (task.recurrence == Recurrence.NONE) {
            return task.copy(isDone = !task.isDone)
        }

        // If a recurring task was somehow marked done, unchecking restores it to active
        if (task.isDone) {
            return task.copy(isDone = false)
        }

        // Advance recurring task from its current due time (or from now if none/past)
        val baseMillis = task.dueAtMillis?.takeIf { it > nowMillis } ?: nowMillis
        val intervalMillis = when (task.recurrence) {
            Recurrence.DAILY -> MILLIS_PER_DAY
            Recurrence.WEEKLY -> MILLIS_PER_WEEK
            Recurrence.NONE -> 0L
        }

        return task.copy(
            isDone = false,
            dueAtMillis = baseMillis + intervalMillis
        )
    }
}
