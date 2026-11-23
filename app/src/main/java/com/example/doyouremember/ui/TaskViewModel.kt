package com.example.doyouremember.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.map
import androidx.lifecycle.viewModelScope
import com.example.doyouremember.data.Recurrence
import com.example.doyouremember.data.Task
import com.example.doyouremember.data.TaskDao
import com.example.doyouremember.data.TaskDatabase
import com.example.doyouremember.data.TaskRecurrenceHelper
import com.example.doyouremember.data.TimeRange
import com.example.doyouremember.data.TimeRangePreferences
import com.example.doyouremember.notifications.ReminderNotificationHelper
import com.example.doyouremember.notifications.ReminderWorker
import kotlinx.coroutines.launch

// ViewModel managing UI task state, Room persistence, recurring resets, and WorkManager reminders
class TaskViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val taskDao: TaskDao = TaskDatabase.getInstance(appContext).taskDao()
    private val timeRangePreferences = TimeRangePreferences(appContext)

    // Observable list of tasks automatically updated by Room when table data changes
    val tasks: LiveData<List<Task>> = taskDao.getAllTasks()

    // Transformed LiveData displaying a concise summary of incomplete tasks
    val remainingCountText: LiveData<String> = tasks.map { list ->
        val remaining = list.count { !it.isDone }
        if (remaining == 1) "1 task remaining" else "$remaining tasks remaining"
    }

    // Transformed LiveData indicating whether at least one completed task can be cleared
    val hasCompletedTasks: LiveData<Boolean> = tasks.map { list ->
        list.any { it.isDone }
    }

    init {
        // Synchronize reminders for all existing incomplete tasks on startup
        viewModelScope.launch {
            val activeTasks = taskDao.getAllOnce().filter { !it.isDone }
            for (task in activeTasks) {
                syncReminderForTask(task)
            }
        }
    }

    // Quickly inserts a simple text-only task with no schedule required
    fun addQuickTask(rawTitle: String) {
        val cleanTitle = rawTitle.trim()
        if (cleanTitle.isEmpty()) return
        viewModelScope.launch {
            taskDao.insert(Task(title = cleanTitle))
        }
    }

    // Inserts a new task or updates an existing task and schedules or posts its notification
    fun saveTask(
        existingId: Long,
        rawTitle: String,
        dueAtMillis: Long?,
        timeRange: TimeRange,
        recurrence: Recurrence,
        isPersistent: Boolean = false
    ) {
        val cleanTitle = rawTitle.trim()
        if (cleanTitle.isEmpty()) return
        viewModelScope.launch {
            if (existingId > 0L) {
                val existing = taskDao.getTaskById(existingId)
                if (existing != null) {
                    val updated = existing.copy(
                        title = cleanTitle,
                        dueAtMillis = dueAtMillis,
                        timeRangeName = timeRange.name,
                        recurrenceName = recurrence.name,
                        isPersistent = isPersistent
                    )
                    taskDao.update(updated)
                    syncReminderForTask(updated)
                }
            } else {
                val newTask = Task(
                    title = cleanTitle,
                    dueAtMillis = dueAtMillis,
                    timeRangeName = timeRange.name,
                    recurrenceName = recurrence.name,
                    isPersistent = isPersistent
                )
                val insertedId = taskDao.insert(newTask)
                syncReminderForTask(newTask.copy(id = insertedId))
            }
        }
    }

    // Toggles completion state, clearing active notifications and resetting recurring chores
    fun toggleTaskDone(task: Task) {
        viewModelScope.launch {
            // Completing a task in-app always dismisses any currently active notification
            ReminderNotificationHelper.cancelNotification(appContext, task.id)
            val updated = TaskRecurrenceHelper.applyCompletionToggle(task)
            taskDao.update(updated)
            syncReminderForTask(updated)
        }
    }

    // Permanently removes a task from Room storage and cancels any pending or active reminder
    fun deleteTask(task: Task) {
        viewModelScope.launch {
            ReminderWorker.cancel(appContext, task.id)
            taskDao.delete(task)
        }
    }

    // Deletes all completed tasks from the database and clears their notifications
    fun clearCompletedTasks() {
        viewModelScope.launch {
            val completed = taskDao.getAllOnce().filter { it.isDone }
            for (task in completed) {
                ReminderWorker.cancel(appContext, task.id)
            }
            taskDao.deleteCompletedTasks()
        }
    }

    // Loads a single task by ID for populating the edit screen
    suspend fun getTaskById(taskId: Long): Task? = taskDao.getTaskById(taskId)

    // Posts immediately if the task's block/time is currently active, or schedules for the future
    private fun syncReminderForTask(task: Task) {
        if (task.id <= 0L || task.isDone) {
            ReminderWorker.cancel(appContext, task.id)
            return
        }
        val nowMillis = System.currentTimeMillis()
        val triggerAtMillis = timeRangePreferences.computeTriggerAtMillis(
            dueAtMillis = task.dueAtMillis,
            timeRange = task.timeRange,
            nowMillis = nowMillis
        )
        if (triggerAtMillis == null) {
            ReminderWorker.cancel(appContext, task.id)
        } else if (triggerAtMillis <= nowMillis) {
            // Current time is already within the chosen time block or at due time: post notification now
            WorkManagerCancelOnly(task.id)
            ReminderNotificationHelper.showReminder(
                context = appContext,
                taskId = task.id,
                title = task.title,
                isPersistent = task.isPersistent
            )
        } else {
            ReminderNotificationHelper.cancelNotification(appContext, task.id)
            ReminderWorker.schedule(
                context = appContext,
                taskId = task.id,
                title = task.title,
                triggerAtMillis = triggerAtMillis,
                isPersistent = task.isPersistent
            )
        }
    }

    private fun WorkManagerCancelOnly(taskId: Long) {
        androidx.work.WorkManager.getInstance(appContext)
            .cancelUniqueWork("task_reminder_$taskId")
    }
}
