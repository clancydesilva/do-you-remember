package com.example.doyouremember

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.doyouremember.data.Recurrence
import com.example.doyouremember.data.Task
import com.example.doyouremember.data.TaskDao
import com.example.doyouremember.data.TaskDatabase
import com.example.doyouremember.data.TimeRange
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException

// Instrumentation tests verifying Room database CRUD operations using an in-memory database
@RunWith(AndroidJUnit4::class)
class TaskDatabaseTest {

    private lateinit var taskDao: TaskDao
    private lateinit var db: TaskDatabase

    @Before
    fun createDb() {
        val context: Context = ApplicationProvider.getApplicationContext()
        // In-memory database cleared automatically when the test process finishes
        db = Room.inMemoryDatabaseBuilder(context, TaskDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        taskDao = db.taskDao()
    }

    @After
    @Throws(IOException::class)
    fun closeDb() {
        db.close()
    }

    @Test
    fun insertAndRetrieveTask() = runBlocking {
        val id = taskDao.insert(
            Task(
                title = "Buy groceries",
                timeRangeName = TimeRange.MORNING.name,
                recurrenceName = Recurrence.WEEKLY.name,
                isPersistent = true
            )
        )
        val loaded = taskDao.getTaskById(id)
        assertNotNull(loaded)
        assertEquals("Buy groceries", loaded?.title)
        assertEquals(TimeRange.MORNING, loaded?.timeRange)
        assertEquals(Recurrence.WEEKLY, loaded?.recurrence)
        assertTrue(loaded?.isPersistent == true)
    }

    @Test
    fun updateAndDeleteTask() = runBlocking {
        val id = taskDao.insert(Task(title = "Read chapter 4"))
        val initial = taskDao.getTaskById(id)!!

        // Mark completed and verify update
        taskDao.update(initial.copy(isDone = true))
        val updated = taskDao.getTaskById(id)!!
        assertTrue(updated.isDone)

        // Delete and verify removal
        taskDao.delete(updated)
        val afterDelete = taskDao.getTaskById(id)
        assertNull(afterDelete)
    }

    @Test
    fun deleteCompletedTasksRemovesOnlyDoneRows() = runBlocking {
        taskDao.insert(Task(title = "Active task", isDone = false))
        taskDao.insert(Task(title = "Completed task 1", isDone = true))
        taskDao.insert(Task(title = "Completed task 2", isDone = true))

        taskDao.deleteCompletedTasks()
        val remaining = taskDao.getAllOnce()
        assertEquals(1, remaining.size)
        assertEquals("Active task", remaining.first().title)
    }
}
