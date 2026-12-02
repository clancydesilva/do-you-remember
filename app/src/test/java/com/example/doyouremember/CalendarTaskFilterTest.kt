package com.example.doyouremember

import com.example.doyouremember.data.CalendarTaskFilter
import com.example.doyouremember.data.Recurrence
import com.example.doyouremember.data.Task
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

// Unit tests verifying calendar day filtering for one-time, daily repeating, and weekly repeating tasks
class CalendarTaskFilterTest {

    @Test
    fun matchesScheduledOneTimeTaskOnlyOnItsDate() {
        val dec5Millis = CalendarTaskFilter.defaultPresetMillisForDate(2026, Calendar.DECEMBER, 5)
        val task = Task(
            id = 1L,
            title = "Dentist",
            dueAtMillis = dec5Millis,
            createdAtMillis = dec5Millis
        )

        val onDec5 = CalendarTaskFilter.tasksForDate(listOf(task), 2026, Calendar.DECEMBER, 5)
        val onDec6 = CalendarTaskFilter.tasksForDate(listOf(task), 2026, Calendar.DECEMBER, 6)

        assertEquals(1, onDec5.size)
        assertTrue(onDec6.isEmpty())
    }

    @Test
    fun matchesDailyAndWeeklyRecurringTasksOnFutureOccurrences() {
        // Wednesday Dec 2, 2026
        val wedDec2 = CalendarTaskFilter.defaultPresetMillisForDate(2026, Calendar.DECEMBER, 2)
        val dailyTask = Task(
            id = 2L,
            title = "Vitamins",
            dueAtMillis = wedDec2,
            recurrenceName = Recurrence.DAILY.name,
            createdAtMillis = wedDec2
        )
        val weeklyTask = Task(
            id = 3L,
            title = "Bins",
            dueAtMillis = wedDec2,
            recurrenceName = Recurrence.WEEKLY.name,
            createdAtMillis = wedDec2
        )

        // Thursday Dec 3: only Daily matches
        val onThuDec3 = CalendarTaskFilter.tasksForDate(
            listOf(dailyTask, weeklyTask),
            2026,
            Calendar.DECEMBER,
            3
        )
        assertEquals(1, onThuDec3.size)
        assertEquals("Vitamins", onThuDec3.first().title)

        // Next Wednesday Dec 9: both Daily and Weekly match
        val onWedDec9 = CalendarTaskFilter.tasksForDate(
            listOf(dailyTask, weeklyTask),
            2026,
            Calendar.DECEMBER,
            9
        )
        assertEquals(2, onWedDec9.size)
    }
}
