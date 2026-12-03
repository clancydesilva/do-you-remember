package com.example.doyouremember.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.map
import androidx.lifecycle.viewModelScope
import com.example.doyouremember.data.AlertMode
import com.example.doyouremember.data.Recurrence
import com.example.doyouremember.data.Subtask
import com.example.doyouremember.data.SubtaskState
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

// ViewModel managing UI task state, Room persistence, subtasks, WorkManager reminders, and location geofences
class TaskViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val taskDao: TaskDao = TaskDatabase.getInstance(appContext).taskDao()
    private val timeRangePreferences = TimeRangePreferences(appContext)

    // Serializes read-modify-write task/subtask mutations so rapid taps cannot drop updates
    private val taskMutationMutex = Mutex()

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

    fun observeTaskById(taskId: Long): LiveData<Task?> = taskDao.observeTaskById(taskId)

    fun addQuickTask(rawTitle: String) {
        val cleanTitle = rawTitle.trim()
        if (cleanTitle.isEmpty()) return
        viewModelScope.launch {
            taskDao.insert(Task(title = cleanTitle))
        }
    }

    // Inserts a new task or updates an existing task and synchronizes time, location, and subtask completion state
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
        alertMode: AlertMode = AlertMode.DEFAULT,
        subtasksSerialized: String = ""
    ) {
        val cleanTitle = rawTitle.trim()
        if (cleanTitle.isEmpty()) return
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val parsedSubtasks = Subtask.deserializeList(subtasksSerialized)
            if (existingId > 0L) {
                val existing = taskDao.getTaskById(existingId)
                if (existing != null) {
                    val computedDone = if (parsedSubtasks.isNotEmpty()) {
                        Subtask.areAllResolved(parsedSubtasks)
                    } else {
                        existing.isDone
                    }
                    // Preserve original createdAtMillis so editing time blocks does not corrupt list sort order
                    val updated = existing.copy(
                        title = cleanTitle,
                        isDone = computedDone,
                        dueAtMillis = dueAtMillis,
                        timeRangeName = timeRange.name,
                        recurrenceName = recurrence.name,
                        isPersistent = isPersistent,
                        locationQuery = locationQuery,
                        locationPinsSerialized = locationPinsSerialized,
                        locationRadiusMeters = locationRadiusMeters,
                        alertModeName = alertMode.name,
                        subtasksSerialized = subtasksSerialized
                    )
                    taskDao.update(updated)
                    syncReminderForTask(updated, isExplicitSave = true)
                }
            } else {
                val computedDone = parsedSubtasks.isNotEmpty() && Subtask.areAllResolved(parsedSubtasks)
                val newTask = Task(
                    title = cleanTitle,
                    isDone = computedDone,
                    dueAtMillis = dueAtMillis,
                    timeRangeName = timeRange.name,
                    recurrenceName = recurrence.name,
                    isPersistent = isPersistent,
                    locationQuery = locationQuery,
                    locationPinsSerialized = locationPinsSerialized,
                    locationRadiusMeters = locationRadiusMeters,
                    alertModeName = alertMode.name,
                    subtasksSerialized = subtasksSerialized,
                    createdAtMillis = now
                )
                val insertedId = taskDao.insert(newTask)
                syncReminderForTask(newTask.copy(id = insertedId), isExplicitSave = true)
            }
            stopLocationTrackingIfIdle()
        }
    }

    // Cycles a subtask through TODO -> DONE (tick) -> SKIPPED (hyphen) -> TODO and auto-completes parent group
    fun cycleSubtaskState(taskId: Long, subtaskIndex: Int) {
        viewModelScope.launch {
            taskMutationMutex.withLock {
                val task = taskDao.getTaskById(taskId) ?: return@withLock
                val currentList = task.subtasks.toMutableList()
                if (subtaskIndex !in currentList.indices) return@withLock

                val target = currentList[subtaskIndex]
                currentList[subtaskIndex] = target.copy(state = target.state.nextState())
                val allResolved = Subtask.areAllResolved(currentList)
                val serialized = Subtask.serializeList(currentList)

                if (allResolved) {
                    ReminderNotificationHelper.cancelNotification(appContext, task.id)
                    LocationReminderManager.cancelLocationReminders(appContext, task.id)
                    val updated = if (task.recurrence != Recurrence.NONE) {
                        TaskRecurrenceHelper.applyCompletionToggle(
                            task.copy(subtasksSerialized = serialized, isDone = false)
                        )
                    } else {
                        task.copy(subtasksSerialized = serialized, isDone = true)
                    }
                    taskDao.update(updated)
                    syncReminderForTask(updated, isExplicitSave = false)
                } else {
                    val updated = task.copy(subtasksSerialized = serialized, isDone = false)
                    taskDao.update(updated)
                    syncReminderForTask(updated, isExplicitSave = false)
                }
                stopLocationTrackingIfIdle()
            }
        }
    }

    // Appends a new TODO subtask to a grouped task and re-opens the group if it was previously completed
    fun addSubtaskToGroup(taskId: Long, rawSubtaskTitle: String) {
        val cleanTitle = rawSubtaskTitle.trim()
        if (cleanTitle.isEmpty()) return
        viewModelScope.launch {
            taskMutationMutex.withLock {
                val task = taskDao.getTaskById(taskId) ?: return@withLock
                val updatedList = task.subtasks + Subtask(title = cleanTitle, state = SubtaskState.TODO)
                val updated = task.copy(
                    subtasksSerialized = Subtask.serializeList(updatedList),
                    isDone = false
                )
                taskDao.update(updated)
                syncReminderForTask(updated, isExplicitSave = false)
                stopLocationTrackingIfIdle()
            }
        }
    }

    // Removes a subtask from a grouped task and recalculates whether the remaining items are all resolved
    fun removeSubtaskFromGroup(taskId: Long, subtaskIndex: Int) {
        viewModelScope.launch {
            taskMutationMutex.withLock {
                val task = taskDao.getTaskById(taskId) ?: return@withLock
                val currentList = task.subtasks.toMutableList()
                if (subtaskIndex !in currentList.indices) return@withLock
                currentList.removeAt(subtaskIndex)
                val allResolved = if (currentList.isNotEmpty()) {
                    Subtask.areAllResolved(currentList)
                } else {
                    task.isDone
                }
                val updated = task.copy(
                    subtasksSerialized = Subtask.serializeList(currentList),
                    isDone = allResolved
                )
                taskDao.update(updated)
                syncReminderForTask(updated, isExplicitSave = false)
                stopLocationTrackingIfIdle()
            }
        }
    }

    // Re-reads the latest Task row by ID before toggling so stale adapter snapshots never overwrite edits
    fun toggleTaskDone(taskId: Long) {
        viewModelScope.launch {
            taskMutationMutex.withLock {
                val freshTask = taskDao.getTaskById(taskId) ?: return@withLock
                ReminderNotificationHelper.cancelNotification(appContext, freshTask.id)
                LocationReminderManager.cancelLocationReminders(appContext, freshTask.id)
                val updated = TaskRecurrenceHelper.applyCompletionToggle(freshTask)
                taskDao.update(updated)
                syncReminderForTask(updated, isExplicitSave = false)
                stopLocationTrackingIfIdle()
            }
        }
    }

    fun deleteTask(task: Task) {
        viewModelScope.launch {
            taskMutationMutex.withLock {
                ReminderWorker.cancel(appContext, task.id)
                LocationReminderManager.cancelLocationReminders(appContext, task.id)
                taskDao.delete(task)
                stopLocationTrackingIfIdle()
            }
        }
    }

    fun clearCompletedTasks() {
        viewModelScope.launch {
            taskMutationMutex.withLock {
                val completed = taskDao.getAllOnce().filter { it.isDone }
                for (task in completed) {
                    ReminderWorker.cancel(appContext, task.id)
                    LocationReminderManager.cancelLocationReminders(appContext, task.id)
                }
                taskDao.deleteCompletedTasks()
                stopLocationTrackingIfIdle()
            }
        }
    }

    suspend fun getTaskById(taskId: Long): Task? = taskDao.getTaskById(taskId)

    private suspend fun stopLocationTrackingIfIdle() {
        val activeLocationCount = taskDao.getAllOnce()
            .count { !it.isDone && it.locationPins.isNotEmpty() }
        LocationReminderManager.stopLocationUpdatesIfNoActiveTasks(appContext, activeLocationCount)
    }

    private fun syncReminderForTask(task: Task, isExplicitSave: Boolean) {
        if (task.id <= 0L || task.isDone) {
            ReminderWorker.cancel(appContext, task.id)
            LocationReminderManager.cancelLocationReminders(appContext, task.id)
            return
        }

        val hasLocationPins = task.locationPins.isNotEmpty()
        if (hasLocationPins) {
            LocationReminderManager.syncLocationReminders(appContext, task, isExplicitSave = isExplicitSave)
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
                if (isExplicitSave || !ReminderNotificationHelper.isNotificationActive(appContext, task.id)) {
                    ReminderNotificationHelper.showReminder(
                        context = appContext,
                        taskId = task.id,
                        title = task.title,
                        isPersistent = true,
                        alertMode = if (isExplicitSave) task.alertMode else AlertMode.DEFAULT,
                        isSilentRepost = !isExplicitSave
                    )
                }
            } else if (!hasLocationPins) {
                ReminderNotificationHelper.cancelNotification(appContext, task.id)
            }
        } else if (triggerAtMillis <= nowMillis) {
            cancelWorkManagerOnly(task.id)
            // Fire immediately on explicit save only for active time-range blocks or persistent tasks
            if (isExplicitSave && (task.timeRange != TimeRange.NONE || task.isPersistent)) {
                ReminderNotificationHelper.showReminder(
                    context = appContext,
                    taskId = task.id,
                    title = task.title,
                    isPersistent = task.isPersistent,
                    alertMode = task.alertMode
                )
            } else if (task.isPersistent && !ReminderNotificationHelper.isNotificationActive(appContext, task.id)) {
                // Re-pin missing persistent notifications silently on launch/sync without sounding again
                ReminderNotificationHelper.showReminder(
                    context = appContext,
                    taskId = task.id,
                    title = task.title,
                    isPersistent = true,
                    alertMode = AlertMode.DEFAULT,
                    isSilentRepost = true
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
