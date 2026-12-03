package com.example.doyouremember

import com.example.doyouremember.data.AlertMode
import com.example.doyouremember.data.LocationPin
import com.example.doyouremember.data.Task
import com.example.doyouremember.data.TimeRange
import com.example.doyouremember.notifications.ReminderAction
import com.example.doyouremember.notifications.ReminderScheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Unit tests covering the ReminderScheduler decision table across all task states
class ReminderSchedulerTest {

    @Test
    fun completedTaskCancelsAllReminders() {
        val doneTask = Task(id = 1L, title = "Done", isDone = true, isPersistent = true)
        val action = ReminderScheduler.decideAction(
            task = doneTask,
            triggerAtMillis = 1_000L,
            nowMillis = 500L,
            isExplicitSave = false,
            isNotificationActive = true
        )
        assertEquals(ReminderAction.CancelAll, action)
    }

    @Test
    fun activePersistentNotificationDoesNotReAlertOnLaunchSync() {
        val task = Task(id = 2L, title = "Take meds", isPersistent = true)
        val alreadyShowing = ReminderScheduler.decideAction(
            task = task,
            triggerAtMillis = null,
            nowMillis = 1_000L,
            isExplicitSave = false,
            isNotificationActive = true
        )
        assertEquals(ReminderAction.CancelWorkOnly, alreadyShowing)

        val missingOnLaunch = ReminderScheduler.decideAction(
            task = task,
            triggerAtMillis = null,
            nowMillis = 1_000L,
            isExplicitSave = false,
            isNotificationActive = false
        )
        assertTrue(missingOnLaunch is ReminderAction.ShowNow)
        assertTrue((missingOnLaunch as ReminderAction.ShowNow).isSilentRepost)
    }

    @Test
    fun pastClockDueTimeOnSaveDoesNotFireImmediatelyWhileActiveTimeBlockDoes() {
        val pastClockTask = Task(id = 3L, title = "Past meeting", dueAtMillis = 500L)
        val clockAction = ReminderScheduler.decideAction(
            task = pastClockTask,
            triggerAtMillis = 500L,
            nowMillis = 1_000L,
            isExplicitSave = true,
            isNotificationActive = false
        )
        assertEquals(ReminderAction.CancelWorkOnly, clockAction)

        val activeBlockTask = Task(
            id = 4L,
            title = "Morning chore",
            timeRangeName = TimeRange.MORNING.name,
            alertModeName = AlertMode.VIBRATE_MULTIPLE.name
        )
        val blockAction = ReminderScheduler.decideAction(
            task = activeBlockTask,
            triggerAtMillis = 500L,
            nowMillis = 1_000L,
            isExplicitSave = true,
            isNotificationActive = false
        )
        assertTrue(blockAction is ReminderAction.ShowNow)
        val show = blockAction as ReminderAction.ShowNow
        assertFalse(show.isSilentRepost)
        assertEquals(AlertMode.VIBRATE_MULTIPLE, show.alertMode)
    }

    @Test
    fun futureTaskSchedulesWorkManagerAndPreservesLocationNotification() {
        val pinTask = Task(
            id = 5L,
            title = "Shop",
            locationPinsSerialized = LocationPin.serializeList(listOf(LocationPin("Tesco", 53.3, -6.2)))
        )
        val action = ReminderScheduler.decideAction(
            task = pinTask,
            triggerAtMillis = 2_000L,
            nowMillis = 1_000L,
            isExplicitSave = true,
            isNotificationActive = false
        )
        assertEquals(ReminderAction.ScheduleFuture(2_000L, cancelExistingNotification = false), action)
    }
}
