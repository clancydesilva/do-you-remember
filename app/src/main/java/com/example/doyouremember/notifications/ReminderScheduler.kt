package com.example.doyouremember.notifications

import android.content.Context
import com.example.doyouremember.data.AlertMode
import com.example.doyouremember.data.Task
import com.example.doyouremember.data.TimeRange
import com.example.doyouremember.data.TimeRangePreferences
import com.example.doyouremember.location.LocationReminderManager

// Pure scheduling outcomes produced by ReminderScheduler.decideAction for unit testing
sealed class ReminderAction {
    object CancelAll : ReminderAction()
    object CancelWorkOnly : ReminderAction()
    object CancelWorkAndNotification : ReminderAction()
    data class ShowNow(
        val isPersistent: Boolean,
        val alertMode: AlertMode,
        val isSilentRepost: Boolean
    ) : ReminderAction()
    data class ScheduleFuture(
        val triggerAtMillis: Long,
        val cancelExistingNotification: Boolean
    ) : ReminderAction()
}

// Coordinates time-based WorkManager scheduling, persistent notifications, and location geofences
object ReminderScheduler {

    // Evaluates the reminder decision table for a single task without Android framework dependencies
    fun decideAction(
        task: Task,
        triggerAtMillis: Long?,
        nowMillis: Long,
        isExplicitSave: Boolean,
        isNotificationActive: Boolean
    ): ReminderAction {
        // Branch 0: Completed or unsaved tasks cancel all active reminders and notifications
        if (task.id <= 0L || task.isDone) {
            return ReminderAction.CancelAll
        }

        val hasLocationPins = task.locationPins.isNotEmpty()

        // Branch 1: No time trigger (unscheduled or location-only task)
        if (triggerAtMillis == null) {
            return when {
                // Location-pinned tasks wait for proximity entry; do not pin immediately on save
                hasLocationPins -> ReminderAction.CancelWorkOnly
                // Unscheduled persistent task: show immediately on save, or silently re-pin if missing
                task.isPersistent && (isExplicitSave || !isNotificationActive) -> ReminderAction.ShowNow(
                    isPersistent = true,
                    alertMode = if (isExplicitSave) task.alertMode else AlertMode.DEFAULT,
                    isSilentRepost = !isExplicitSave
                )
                task.isPersistent -> ReminderAction.CancelWorkOnly
                else -> ReminderAction.CancelWorkAndNotification
            }
        }

        // Branch 2: Trigger time is now or in the past (active time block or overdue task)
        if (triggerAtMillis <= nowMillis) {
            return when {
                // Fire immediately on explicit save only for active time-range blocks or persistent tasks
                isExplicitSave && (task.timeRange != TimeRange.NONE || task.isPersistent) ->
                    ReminderAction.ShowNow(
                        isPersistent = task.isPersistent,
                        alertMode = task.alertMode,
                        isSilentRepost = false
                    )
                // Re-pin missing persistent notifications silently on launch/sync without sounding again
                !isExplicitSave && task.isPersistent && !isNotificationActive ->
                    ReminderAction.ShowNow(
                        isPersistent = true,
                        alertMode = AlertMode.DEFAULT,
                        isSilentRepost = true
                    )
                else -> ReminderAction.CancelWorkOnly
            }
        }

        // Branch 3: Trigger time is in the future; enqueue WorkManager job
        return ReminderAction.ScheduleFuture(
            triggerAtMillis = triggerAtMillis,
            cancelExistingNotification = !hasLocationPins
        )
    }

    // Executes location geofence sync and the decided time/notification action for a task
    fun sync(
        context: Context,
        task: Task,
        timeRangePreferences: TimeRangePreferences,
        isExplicitSave: Boolean
    ) {
        if (task.id <= 0L || task.isDone) {
            ReminderWorker.cancel(context, task.id)
            LocationReminderManager.cancelLocationReminders(context, task.id)
            return
        }

        if (task.locationPins.isNotEmpty()) {
            LocationReminderManager.syncLocationReminders(context, task, isExplicitSave = isExplicitSave)
        } else {
            LocationReminderManager.cancelLocationReminders(context, task.id)
        }

        val nowMillis = System.currentTimeMillis()
        val triggerAtMillis = timeRangePreferences.computeTriggerAtMillis(
            dueAtMillis = task.dueAtMillis,
            timeRange = task.timeRange,
            nowMillis = nowMillis,
            createdAtMillis = task.createdAtMillis
        )
        val isActive = ReminderNotificationHelper.isNotificationActive(context, task.id)

        when (val action = decideAction(task, triggerAtMillis, nowMillis, isExplicitSave, isActive)) {
            ReminderAction.CancelAll -> {
                ReminderWorker.cancel(context, task.id)
                LocationReminderManager.cancelLocationReminders(context, task.id)
            }
            ReminderAction.CancelWorkOnly -> {
                ReminderWorker.cancelWorkOnly(context, task.id)
            }
            ReminderAction.CancelWorkAndNotification -> {
                ReminderWorker.cancel(context, task.id)
            }
            is ReminderAction.ShowNow -> {
                ReminderWorker.cancelWorkOnly(context, task.id)
                ReminderNotificationHelper.showReminder(
                    context = context,
                    taskId = task.id,
                    title = task.title,
                    isPersistent = action.isPersistent,
                    alertMode = action.alertMode,
                    isSilentRepost = action.isSilentRepost
                )
            }
            is ReminderAction.ScheduleFuture -> {
                if (action.cancelExistingNotification) {
                    ReminderNotificationHelper.cancelNotification(context, task.id)
                }
                ReminderWorker.schedule(
                    context = context,
                    taskId = task.id,
                    title = task.title,
                    triggerAtMillis = action.triggerAtMillis,
                    isPersistent = task.isPersistent,
                    alertMode = task.alertMode
                )
            }
        }
    }
}
