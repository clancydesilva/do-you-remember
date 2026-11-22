package com.example.doyouremember

import com.example.doyouremember.data.Recurrence
import com.example.doyouremember.data.Task
import com.example.doyouremember.data.TimeRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Local JVM unit tests verifying Task entity defaults and enum resolution
class TaskModelTest {

    @Test
    fun simpleTaskUsesExpectedDefaults() {
        val task = Task(title = "Call dentist")
        assertEquals("Call dentist", task.title)
        assertFalse(task.isDone)
        assertFalse(task.isPersistent)
        assertNull(task.dueAtMillis)
        assertEquals(TimeRange.NONE, task.timeRange)
        assertEquals(Recurrence.NONE, task.recurrence)
    }

    @Test
    fun enumPropertiesAndPersistentFlagResolveCorrectly() {
        val scheduledTask = Task(
            title = "Evening walk",
            timeRangeName = TimeRange.EVENING.name,
            recurrenceName = Recurrence.DAILY.name,
            isPersistent = true
        )
        assertEquals(TimeRange.EVENING, scheduledTask.timeRange)
        assertEquals(Recurrence.DAILY, scheduledTask.recurrence)
        assertTrue(scheduledTask.isPersistent)

        val unknownEnumTask = Task(
            title = "Legacy row",
            timeRangeName = "INVALID_RANGE",
            recurrenceName = "INVALID_RECURRENCE"
        )
        assertEquals(TimeRange.NONE, unknownEnumTask.timeRange)
        assertEquals(Recurrence.NONE, unknownEnumTask.recurrence)
    }
}
