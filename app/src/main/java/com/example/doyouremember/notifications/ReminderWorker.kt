package com.example.doyouremember.notifications

import android.content.Context
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit

// Background Worker firing a standard dismissible notification when a task's time arrives
class ReminderWorker(
    context: Context,
    params: WorkerParameters
) : Worker(context, params) {

    override fun doWork(): Result {
        val taskId = inputData.getLong(KEY_TASK_ID, -1L)
        val title = inputData.getString(KEY_TASK_TITLE) ?: return Result.failure()
        if (taskId <= 0L) return Result.failure()

        ReminderNotificationHelper.showReminder(applicationContext, taskId, title)
        return Result.success()
    }

    companion object {
        const val KEY_TASK_ID = "task_id"
        const val KEY_TASK_TITLE = "task_title"

        // Enqueues or replaces a delayed one-time reminder job for a specific task ID
        fun schedule(context: Context, taskId: Long, title: String, triggerAtMillis: Long) {
            val delayMillis = (triggerAtMillis - System.currentTimeMillis()).coerceAtLeast(0L)
            val request = OneTimeWorkRequestBuilder<ReminderWorker>()
                .setInitialDelay(delayMillis, TimeUnit.MILLISECONDS)
                .setInputData(
                    workDataOf(
                        KEY_TASK_ID to taskId,
                        KEY_TASK_TITLE to title
                    )
                )
                .build()

            WorkManager.getInstance(context).enqueueUniqueWork(
                uniqueWorkName(taskId),
                ExistingWorkPolicy.REPLACE,
                request
            )
        }

        // Cancels any pending background reminder associated with the given task ID
        fun cancel(context: Context, taskId: Long) {
            WorkManager.getInstance(context).cancelUniqueWork(uniqueWorkName(taskId))
        }

        private fun uniqueWorkName(taskId: Long): String = "task_reminder_$taskId"
    }
}
