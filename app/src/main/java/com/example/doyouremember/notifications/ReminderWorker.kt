package com.example.doyouremember.notifications

import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit

// Background Worker firing a standard or persistent notification when a task's scheduled time arrives
class ReminderWorker(
    context: Context,
    params: WorkerParameters
) : Worker(context, params) {

    override fun doWork(): Result {
        val taskId = inputData.getLong(KEY_TASK_ID, -1L)
        val title = inputData.getString(KEY_TASK_TITLE) ?: return Result.failure()
        val isPersistent = inputData.getBoolean(KEY_IS_PERSISTENT, false)
        if (taskId <= 0L) return Result.failure()

        ReminderNotificationHelper.showReminder(
            context = applicationContext,
            taskId = taskId,
            title = title,
            isPersistent = isPersistent
        )
        return Result.success()
    }

    companion object {
        const val KEY_TASK_ID = "task_id"
        const val KEY_TASK_TITLE = "task_title"
        const val KEY_IS_PERSISTENT = "is_persistent"

        // Enqueues or replaces a delayed one-time reminder job for a specific task ID
        fun schedule(
            context: Context,
            taskId: Long,
            title: String,
            triggerAtMillis: Long,
            isPersistent: Boolean = false
        ) {
            val delayMillis = (triggerAtMillis - System.currentTimeMillis()).coerceAtLeast(0L)
            val request = OneTimeWorkRequestBuilder<ReminderWorker>()
                .setInitialDelay(delayMillis, TimeUnit.MILLISECONDS)
                .setInputData(
                    workDataOf(
                        KEY_TASK_ID to taskId,
                        KEY_TASK_TITLE to title,
                        KEY_IS_PERSISTENT to isPersistent
                    )
                )
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                uniqueWorkName(taskId),
                ExistingWorkPolicy.REPLACE,
                request
            )
        }

        // Cancels any pending background reminder and clears any displayed notification for the task
        fun cancel(context: Context, taskId: Long) {
            WorkManager.getInstance(context).cancelUniqueWork(uniqueWorkName(taskId))
            ReminderNotificationHelper.cancelNotification(context, taskId)
        }

        private fun uniqueWorkName(taskId: Long): String = "task_reminder_$taskId"
    }
}
