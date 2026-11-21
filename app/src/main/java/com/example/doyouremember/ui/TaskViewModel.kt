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
import com.example.doyouremember.data.TimeRange
import kotlinx.coroutines.launch

// ViewModel managing UI task state and coordinating asynchronous Room database operations
class TaskViewModel(application: Application) : AndroidViewModel(application) {

    private val taskDao: TaskDao = TaskDatabase.getInstance(application).taskDao()

    // Observable list of tasks automatically updated by Room when table data changes
    val tasks: LiveData<List<Task>> = taskDao.getAllTasks()

    // Transformed LiveData displaying a concise summary of incomplete tasks
    val remainingCountText: LiveData<String> = tasks.map { list ->
        val remaining = list.count { !it.isDone }
        if (remaining == 1) "1 task remaining" else "$remaining tasks remaining"
    }

    // Quickly inserts a simple text-only task with no schedule required
    fun addQuickTask(rawTitle: String) {
        val cleanTitle = rawTitle.trim()
        if (cleanTitle.isEmpty()) return
        viewModelScope.launch {
            taskDao.insert(Task(title = cleanTitle))
        }
    }

    // Inserts a new task or updates an existing task with optional scheduling fields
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
                }
            } else {
                val newTask = Task(
                    title = cleanTitle,
                    dueAtMillis = dueAtMillis,
                    timeRangeName = timeRange.name,
                    recurrenceName = recurrence.name
                )
                taskDao.insert(newTask)
            }
        }
    }

    // Toggles completion state for a task
    fun toggleTaskDone(task: Task) {
        viewModelScope.launch {
            taskDao.update(task.copy(isDone = !task.isDone))
        }
    }

    // Permanently removes a task from Room storage
    fun deleteTask(task: Task) {
        viewModelScope.launch {
            taskDao.delete(task)
        }
    }

    // Loads a single task by ID for populating the edit screen
    suspend fun getTaskById(taskId: Long): Task? = taskDao.getTaskById(taskId)
}
