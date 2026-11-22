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

    // Quickly inserts a simple text-only task with no schedule required
    fun addQuickTask(rawTitle: String) {
        val cleanTitle = rawTitle.trim()
        if (cleanTitle.isEmpty()) return
        viewModelScope.launch {
            taskDao.insert(Task(title = cleanTitle))
        }
    }

    // Inserts a new task or updates an existing task and schedules or cancels its notification
    fun saveTask(
        existingId: Long,
        rawTitle: String,
        dueAtMillis: Long?,
        timeRange: TimeRange,
        recurrence: Recurrence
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
                        recurrenceName = recurrence.name
                    )
                    taskDao.update(updated)
                    syncReminderForTask(updated)
                }
            } else {
                val newTask = Task(
                    title = cleanTitle,
                    dueAtMillis = dueAtMillis,
                    timeRangeName = timeRange.name,
                    recurrenceName = recurrence.name
                )
                val insertedId = taskDao.insert(newTask)
                syncReminderForTask(newTask.copy(id = insertedId))
            }
        }
    }

    // Toggles completion state, automatically resetting and advancing daily or weekly recurring tasks
    fun toggleTaskDone(task: Task) {
        viewModelScope.launch {
            val updated = TaskRecurrenceHelper.applyCompletionToggle(task)
            taskDao.update(updated)
            syncReminderForTask(updated)
        }
    }

    // Permanently removes a task from Room storage and cancels any pending reminder
    fun deleteTask(task: Task) {
        viewModelScope.launch {
            ReminderWorker.cancel(appContext, task.id)
            taskDao.delete(task)
        }
    }

    // Deletes all completed tasks from the database in one action
    fun clearCompletedTasks() {
        viewModelScope.launch {
            taskDao.deleteCompletedTasks()
        }
    }

    // Loads a single task by ID for populating the edit screen
    suspend fun getTaskById(taskId: Long): Task? = taskDao.getTaskById(taskId)

    // Schedules a background notification if the task is active and has a future trigger time
    private fun syncReminderForTask(task: Task) {
        if (task.id <= 0L || task.isDone) {
            ReminderWorker.cancel(appContext, task.id)
            return
        }
        val triggerAtMillis = timeRangePreferences.computeTriggerAtMillis(
            dueAtMillis = task.dueAtMillis,
            timeRange = task.timeRange
        )
        if (triggerAtMillis != null) {
            ReminderWorker.schedule(appContext, task.id, task.title, triggerAtMillis)
        } else {
            ReminderWorker.cancel(appContext, task.id)
        }
    }
}
