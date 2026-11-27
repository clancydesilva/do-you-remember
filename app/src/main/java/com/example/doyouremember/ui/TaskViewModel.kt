package com.example.doyouremember.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.map
import androidx.lifecycle.viewModelScope
import com.example.doyouremember.data.AlertMode
import com.example.doyouremember.data.Recurrence
import com.example.doyouremember.data.Task
import com.example.doyouremember.data.TaskDao
import com.example.doyouremember.data.TaskDatabase
import com.example.doyouremember.data.TaskRecurrenceHelper
import com.example.doyouremember.data.TimeRange
import com.example.doyouremember.data.TimeRangePreferences
import com.example.doyouremember.location.LocationReminderManager
import com.example.doyouremember.notifications.ReminderNotificationHelper
import com.example.doyouremember.notifications.ReminderWorker
import kotlinx.coroutines.launch

// ViewModel managing UI task state, Room persistence, recurring resets, WorkManager reminders, and location geofences
class TaskViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val taskDao: TaskDao = TaskDatabase.getInstance(appContext).taskDao()
    private val timeRangePreferences = TimeRangePreferences(appContext)

    val tasks: LiveData<List<Task>> = taskDao.getAllTasks()

    val remainingCountText: LiveData<String> = tasks.map { list ->
        val remaining = list.count { !it.isDone }
        if (remaining == 1) "1 task remaining" else "$remaining tasks remaining"
    }

    val hasCompletedTasks: LiveData<Boolean> = tasks.map { list ->
        list.any { it.isDone }
    }

    init {
        viewModelScope.launch {
            val activeTasks = taskDao.getAllOnce().filter { !it.isDone }
            for (task in activeTasks) {
                syncReminderForTask(task, isExplicitSave = false)
            }
            stopLocationTrackingIfIdle()
        }
    }

    fun addQuickTask(rawTitle: String) {
        val cleanTitle = rawTitle.trim()
        if (cleanTitle.isEmpty()) return
        viewModelScope.launch {
            taskDao.insert(Task(title = cleanTitle))
        }
    }

    // Inserts a new task or updates an existing task and synchronizes time and location reminders
    fun saveTask(
        existingId: Long,
        rawTitle: String,
        dueAtMillis: Long?,
        timeRange: TimeRange,
        recurrence: Recurrence,
        isPersistent: Boolean = false,
        locationQuery: String? = null,
        locationPinsSerialized: String = "",
        locationRadiusMeters: Int = 250,
        alertMode: AlertMode = AlertMode.DEFAULT
    ) {
        val cleanTitle = rawTitle.trim()
        if (cleanTitle.isEmpty()) return
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            if (existingId > 0L) {
                val existing = taskDao.getTaskById(existingId)
                if (existing != null) {
                    val updatedCreatedAt = if (existing.timeRange != timeRange) {
                        now
                    } else {
                        existing.createdAtMillis
                    }
                    val updated = existing.copy(
                        title = cleanTitle,
                        dueAtMillis = dueAtMillis,
                        timeRangeName = timeRange.name,
                        recurrenceName = recurrence.name,
                        isPersistent = isPersistent,
                        locationQuery = locationQuery,
                        locationPinsSerialized = locationPinsSerialized,
                        locationRadiusMeters = locationRadiusMeters,
                        alertModeName = alertMode.name,
                        createdAtMillis = updatedCreatedAt
                    )
                    taskDao.update(updated)
                    syncReminderForTask(updated, isExplicitSave = true)
                }
            } else {
                val newTask = Task(
                    title = cleanTitle,
                    dueAtMillis = dueAtMillis,
                    timeRangeName = timeRange.name,
                    recurrenceName = recurrence.name,
                    isPersistent = isPersistent,
                    locationQuery = locationQuery,
                    locationPinsSerialized = locationPinsSerialized,
                    locationRadiusMeters = locationRadiusMeters,
                    alertModeName = alertMode.name,
                    createdAtMillis = now
                )
                val insertedId = taskDao.insert(newTask)
                syncReminderForTask(newTask.copy(id = insertedId), isExplicitSave = true)
            }
            stopLocationTrackingIfIdle()
        }
    }

    fun toggleTaskDone(task: Task) {
        viewModelScope.launch {
            ReminderNotificationHelper.cancelNotification(appContext, task.id)
            LocationReminderManager.cancelLocationReminders(appContext, task.id)
            val updated = TaskRecurrenceHelper.applyCompletionToggle(task)
            taskDao.update(updated)
            syncReminderForTask(updated, isExplicitSave = false)
            stopLocationTrackingIfIdle()
        }
    }

    fun deleteTask(task: Task) {
        viewModelScope.launch {
            ReminderWorker.cancel(appContext, task.id)
            LocationReminderManager.cancelLocationReminders(appContext, task.id)
            taskDao.delete(task)
            stopLocationTrackingIfIdle()
        }
    }

    fun clearCompletedTasks() {
        viewModelScope.launch {
            val completed = taskDao.getAllOnce().filter { it.isDone }
            for (task in completed) {
                ReminderWorker.cancel(appContext, task.id)
                LocationReminderManager.cancelLocationReminders(appContext, task.id)
            }
            taskDao.deleteCompletedTasks()
            stopLocationTrackingIfIdle()
        }
    }

    suspend fun getTaskById(taskId: Long): Task? = taskDao.getTaskById(taskId)

    private suspend fun stopLocationTrackingIfIdle() {
        val activeLocationCount = taskDao.getAllOnce()
            .count { !it.isDone && it.locationPins.isNotEmpty() }
        LocationReminderManager.stopLocationUpdatesIfNoActiveTasks(appContext, activeLocationCount)
    }

    // Coordinates both location geofence registration and time/time-range reminders
    private fun syncReminderForTask(task: Task, isExplicitSave: Boolean) {
        if (task.id <= 0L || task.isDone) {
            ReminderWorker.cancel(appContext, task.id)
            LocationReminderManager.cancelLocationReminders(appContext, task.id)
            return
        }

        val hasLocationPins = task.locationPins.isNotEmpty()
        if (hasLocationPins) {
            LocationReminderManager.syncLocationReminders(appContext, task)
        } else {
            LocationReminderManager.cancelLocationReminders(appContext, task.id)
        }

        val nowMillis = System.currentTimeMillis()
        val triggerAtMillis = timeRangePreferences.computeTriggerAtMillis(
            dueAtMillis = task.dueAtMillis,
            timeRange = task.timeRange,
            nowMillis = nowMillis,
            createdAtMillis = task.createdAtMillis
        )
        if (triggerAtMillis == null) {
            cancelWorkManagerOnly(task.id)
            if (task.isPersistent && !hasLocationPins) {
                ReminderNotificationHelper.showReminder(
                    context = appContext,
                    taskId = task.id,
                    title = task.title,
                    isPersistent = true,
                    alertMode = if (isExplicitSave) task.alertMode else AlertMode.DEFAULT
                )
            } else if (!hasLocationPins) {
                ReminderNotificationHelper.cancelNotification(appContext, task.id)
            }
        } else if (triggerAtMillis <= nowMillis) {
            cancelWorkManagerOnly(task.id)
            if (task.isPersistent || isExplicitSave) {
                ReminderNotificationHelper.showReminder(
                    context = appContext,
                    taskId = task.id,
                    title = task.title,
                    isPersistent = task.isPersistent,
                    alertMode = if (isExplicitSave) task.alertMode else AlertMode.DEFAULT
                )
            }
        } else {
            if (!hasLocationPins) {
                ReminderNotificationHelper.cancelNotification(appContext, task.id)
            }
            ReminderWorker.schedule(
                context = appContext,
                taskId = task.id,
                title = task.title,
                triggerAtMillis = triggerAtMillis,
                isPersistent = task.isPersistent,
                alertMode = task.alertMode
            )
        }
    }

    private fun cancelWorkManagerOnly(taskId: Long) {
        androidx.work.WorkManager.getInstance(appContext)
            .cancelUniqueWork("task_reminder_$taskId")
    }
}
