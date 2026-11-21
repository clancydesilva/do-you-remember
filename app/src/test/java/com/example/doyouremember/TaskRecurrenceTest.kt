package com.example.doyouremember

import com.example.doyouremember.data.Recurrence
import com.example.doyouremember.data.Task
import com.example.doyouremember.data.TaskRecurrenceHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Unit tests verifying one-time toggle vs automatic reset for daily and weekly recurring tasks
class TaskRecurrenceTest {

    @Test
    fun oneTimeTaskTogglesDoneFlag() {
        val task = Task(id = 1L, title = "Submit report", recurrenceName = Recurrence.NONE.name)
        val completed = TaskRecurrenceHelper.applyCompletionToggle(task)
        assertTrue(completed.isDone)

        val reopened = TaskRecurrenceHelper.applyCompletionToggle(completed)
        assertFalse(reopened.isDone)
    }

    @Test
    fun dailyRecurringTaskResetsAndAdvancesOneDay() {
        val now = 1_700_000_000_000L
        val task = Task(
            id = 2L,
            title = "Water plants",
            dueAtMillis = now + 3_600_000L,
            recurrenceName = Recurrence.DAILY.name
        )

        val afterCompletion = TaskRecurrenceHelper.applyCompletionToggle(task, nowMillis = now)
        assertFalse(afterCompletion.isDone)
        assertEquals(task.dueAtMillis!! + 24L * 60L * 60L * 1000L, afterCompletion.dueAtMillis)
    }

    @Test
    fun weeklyRecurringTaskResetsAndAdvancesSevenDays() {
        val now = 1_700_000_000_000L
        val task = Task(
            id = 3L,
            title = "Take out recycling",
            dueAtMillis = null,
            recurrenceName = Recurrence.WEEKLY.name
        )

        val afterCompletion = TaskRecurrenceHelper.applyCompletionToggle(task, nowMillis = now)
        assertFalse(afterCompletion.isDone)
        assertEquals(now + 7L * 24L * 60L * 60L * 1000L, afterCompletion.dueAtMillis)
    }
}
