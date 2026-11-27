package com.example.doyouremember.data

import androidx.lifecycle.LiveData
import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update

// Data Access Object defining SQLite operations for the tasks table
@Dao
interface TaskDao {

    // Observes all tasks ordered with incomplete items first, then earliest due date, then newest
    @Query(
        """
        SELECT * FROM tasks
        ORDER BY is_done ASC,
                 CASE WHEN due_at_millis IS NULL THEN 1 ELSE 0 END ASC,
                 due_at_millis ASC,
                 created_at_millis DESC
        """
    )
    fun getAllTasks(): LiveData<List<Task>>

    // Observes a single task by ID so the grouped task detail screen updates live as subtasks cycle
    @Query("SELECT * FROM tasks WHERE id = :taskId LIMIT 1")
    fun observeTaskById(taskId: Long): LiveData<Task?>

    // Fetches a snapshot of all tasks once for testing and background operations
    @Query("SELECT * FROM tasks ORDER BY is_done ASC, created_at_millis DESC")
    suspend fun getAllOnce(): List<Task>

    // Retrieves a single task by primary key ID, or null if not found
    @Query("SELECT * FROM tasks WHERE id = :taskId LIMIT 1")
    suspend fun getTaskById(taskId: Long): Task?

    // Inserts a new task row and returns its newly generated row ID
    @Insert
    suspend fun insert(task: Task): Long

    // Updates an existing task row matched by its primary key ID
    @Update
    suspend fun update(task: Task)

    // Deletes a specific task row from the database
    @Delete
    suspend fun delete(task: Task)

    // Removes all completed tasks in a single batch SQLite statement
    @Query("DELETE FROM tasks WHERE is_done = 1")
    suspend fun deleteCompletedTasks()
}
