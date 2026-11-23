package com.example.doyouremember.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.example.doyouremember.MainActivity
import com.example.doyouremember.R

// Re-posts a persistent notification immediately if the user swipes it away before completing the task
class PersistentDismissReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val taskId = intent.getLongExtra(ReminderNotificationHelper.EXTRA_TASK_ID, -1L)
        val title = intent.getStringExtra(ReminderNotificationHelper.EXTRA_TASK_TITLE) ?: return
        if (taskId > 0L) {
            ReminderNotificationHelper.showReminder(context, taskId, title, isPersistent = true)
        }
    }
}

// Helper creating the notification channel, posting reminders, and clearing them when completed in-app
object ReminderNotificationHelper {

    const val CHANNEL_ID = "task_reminders"
    const val EXTRA_TASK_ID = "extra_task_id"
    const val EXTRA_TASK_TITLE = "extra_task_title"

    // Registers the notification channel on Android 8.0 (API 26) and higher
    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Task Reminders",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Reminders for scheduled tasks"
                setShowBadge(false)
            }
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    // Builds and posts a notification; persistent notifications re-post on swipe until completed in-app
    fun showReminder(
        context: Context,
        taskId: Long,
        title: String,
        isPersistent: Boolean = false
    ) {
        ensureChannel(context)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            context,
            taskId.toInt(),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val subtitle = if (isPersistent) {
            context.getString(R.string.notification_persistent_subtitle)
        } else {
            context.getString(R.string.app_name)
        }

        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setOngoing(isPersistent)
            .setOnlyAlertOnce(true)
            .setAutoCancel(!isPersistent)
            .setContentIntent(contentPendingIntent)

        // Attach deleteIntent so swiping a persistent notification on Android 14+ immediately restores it
        if (isPersistent) {
            val dismissIntent = Intent(context, PersistentDismissReceiver::class.java).apply {
                putExtra(EXTRA_TASK_ID, taskId)
                putExtra(EXTRA_TASK_TITLE, title)
            }
            val deletePendingIntent = PendingIntent.getBroadcast(
                context,
                taskId.toInt(),
                dismissIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.setDeleteIntent(deletePendingIntent)
        }

        val hasPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ActivityCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED

        if (hasPermission) {
            NotificationManagerCompat.from(context).notify(taskId.toInt(), builder.build())
        }
    }

    // Removes an active notification when the task is ticked done or deleted in-app (does not fire deleteIntent)
    fun cancelNotification(context: Context, taskId: Long) {
        if (taskId > 0L) {
            NotificationManagerCompat.from(context).cancel(taskId.toInt())
        }
    }
}
