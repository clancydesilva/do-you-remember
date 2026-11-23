package com.example.doyouremember.notifications

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationManagerCompat
import com.example.doyouremember.data.TaskDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

// Background Service running a 1-second coroutine loop to keep active persistent notifications pinned
class PersistentReminderService : Service() {

    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var loopJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        val taskId = intent?.getLongExtra(EXTRA_TASK_ID, -1L) ?: -1L
        val title = intent?.getStringExtra(EXTRA_TASK_TITLE) ?: ""

        if (action == ACTION_STOP_TASK && taskId > 0L) {
            activePersistentTasks.remove(taskId)
            NotificationManagerCompat.from(applicationContext).cancel(taskId.toInt())
            if (activePersistentTasks.isEmpty()) {
                stopForegroundCompat()
                stopSelf()
                return START_NOT_STICKY
            }
        } else if (action == ACTION_START_TASK && taskId > 0L && title.isNotEmpty()) {
            activePersistentTasks[taskId] = title
            promoteToForeground(taskId, title)
            ensureLoopRunning()
        }

        return START_STICKY
    }

    // Promotes the service with the active persistent task notification so Android 14+ treats it as ongoing
    private fun promoteToForeground(taskId: Long, title: String) {
        val notification = ReminderNotificationHelper.buildNotification(
            context = applicationContext,
            taskId = taskId,
            title = title,
            isPersistent = true
        )
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    taskId.toInt(),
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(taskId.toInt(), notification)
            }
        } catch (_: Exception) {
            // Fallback to direct notification post if foreground promotion is restricted
            ReminderNotificationHelper.notifyNow(applicationContext, taskId, title, isPersistent = true)
        }
    }

    // Runs a 1-second coroutine loop re-asserting active persistent notifications silently in-place
    private fun ensureLoopRunning() {
        if (loopJob?.isActive == true) return
        val taskDao = TaskDatabase.getInstance(applicationContext).taskDao()

        loopJob = serviceScope.launch {
            while (isActive && activePersistentTasks.isNotEmpty()) {
                val snapshot = activePersistentTasks.entries.toList()
                for ((taskId, cachedTitle) in snapshot) {
                    val dbTask = taskDao.getTaskById(taskId)
                    // If the task was completed, deleted, or unmarked persistent, stop tracking it
                    if (dbTask == null || dbTask.isDone || !dbTask.isPersistent) {
                        activePersistentTasks.remove(taskId)
                        NotificationManagerCompat.from(applicationContext).cancel(taskId.toInt())
                    } else {
                        // Re-notify silently (setOnlyAlertOnce = true) so swiped notifications return in 1s
                        activePersistentTasks[taskId] = dbTask.title
                        ReminderNotificationHelper.notifyNow(
                            context = applicationContext,
                            taskId = taskId,
                            title = dbTask.title.ifEmpty { cachedTitle },
                            isPersistent = true
                        )
                    }
                }

                if (activePersistentTasks.isEmpty()) {
                    stopForegroundCompat()
                    stopSelf()
                    break
                }
                delay(1000L)
            }
        }
    }

    private fun stopForegroundCompat() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        } catch (_: Exception) {
        }
    }

    override fun onDestroy() {
        loopJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val ACTION_START_TASK = "com.example.doyouremember.START_PERSISTENT_TASK"
        private const val ACTION_STOP_TASK = "com.example.doyouremember.STOP_PERSISTENT_TASK"
        private const val EXTRA_TASK_ID = "extra_task_id"
        private const val EXTRA_TASK_TITLE = "extra_task_title"

        // Thread-safe map of currently active persistent task notifications (taskId -> title)
        private val activePersistentTasks = ConcurrentHashMap<Long, String>()

        fun startTracking(context: Context, taskId: Long, title: String) {
            if (taskId <= 0L) return
            activePersistentTasks[taskId] = title
            val intent = Intent(context, PersistentReminderService::class.java).apply {
                action = ACTION_START_TASK
                putExtra(EXTRA_TASK_ID, taskId)
                putExtra(EXTRA_TASK_TITLE, title)
            }
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (_: Exception) {
                // If started from background on restricted API levels, still keep in-process loop/notification
            }
        }

        fun stopTracking(context: Context, taskId: Long) {
            if (taskId <= 0L) return
            val wasTracked = activePersistentTasks.remove(taskId) != null
            if (!wasTracked && activePersistentTasks.isEmpty()) return
            val intent = Intent(context, PersistentReminderService::class.java).apply {
                action = ACTION_STOP_TASK
                putExtra(EXTRA_TASK_ID, taskId)
            }
            try {
                context.startService(intent)
            } catch (_: Exception) {
            }
        }
    }
}
