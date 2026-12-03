package com.example.doyouremember.data

// Helper calculating the next state of a task when its completion checkbox is toggled
object TaskRecurrenceHelper {

    private const val MILLIS_PER_DAY = 24L * 60L * 60L * 1000L
    private const val MILLIS_PER_WEEK = 7L * MILLIS_PER_DAY

    // Toggles one-time tasks (including syncing their subtasks) or advances/resets recurring tasks
    fun applyCompletionToggle(task: Task, nowMillis: Long = System.currentTimeMillis()): Task {
        val currentSubtasks = task.subtasks

        // Non-recurring tasks toggle between done and not done; preserve SKIPPED subtasks when completing
        if (task.recurrence == Recurrence.NONE) {
            val nextDone = !task.isDone
            val updatedSubtasksSerialized = if (currentSubtasks.isNotEmpty()) {
                val updatedSubtasks = if (nextDone) {
                    currentSubtasks.map { item ->
                        if (item.state == SubtaskState.TODO) item.copy(state = SubtaskState.DONE) else item
                    }
                } else {
                    currentSubtasks.map { it.copy(state = SubtaskState.TODO) }
                }
                Subtask.serializeList(updatedSubtasks)
            } else {
                task.subtasksSerialized
            }
            return task.copy(
                isDone = nextDone,
                subtasksSerialized = updatedSubtasksSerialized
            )
        }

        // Reset any subtasks back to TODO when a recurring task cycles
        val resetSubtasksSerialized = if (currentSubtasks.isNotEmpty()) {
            Subtask.serializeList(Subtask.resetAllToTodo(currentSubtasks))
        } else {
            task.subtasksSerialized
        }

        if (task.isDone) {
            return task.copy(
                isDone = false,
                subtasksSerialized = resetSubtasksSerialized
            )
        }

        val intervalMillis = when (task.recurrence) {
            Recurrence.DAILY -> MILLIS_PER_DAY
            Recurrence.WEEKLY -> MILLIS_PER_WEEK
            Recurrence.NONE -> 0L
        }

        // Preserve original time-of-day by stepping whole intervals forward until past nowMillis
        val nextDueMillis = if (task.dueAtMillis != null && intervalMillis > 0L) {
            var candidate = task.dueAtMillis + intervalMillis
            while (candidate <= nowMillis) {
                candidate += intervalMillis
            }
            candidate
        } else {
            nowMillis + intervalMillis
        }

        return task.copy(
            isDone = false,
            dueAtMillis = nextDueMillis,
            subtasksSerialized = resetSubtasksSerialized
        )
    }
}
