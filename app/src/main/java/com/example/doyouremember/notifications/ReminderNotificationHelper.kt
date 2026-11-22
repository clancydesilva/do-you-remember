package com.example.doyouremember.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.example.doyouremember.MainActivity
import com.example.doyouremember.R

// Helper responsible for creating the notification channel, posting reminders, and clearing them on completion
object ReminderNotificationHelper {

    const val CHANNEL_ID = "task_reminders"

    // Creates the notification channel on Android 8.0 (API 26) and higher
    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Task Reminders",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Reminders for scheduled tasks"
            }
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    // Builds and posts a task notification; persistent notifications use setOngoing(true) until completed in-app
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
        val pendingIntent = PendingIntent.getActivity(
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

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            // Persistent notifications stay active when tapped and mark themselves ongoing
            .setOngoing(isPersistent)
            .setAutoCancel(!isPersistent)
            .setContentIntent(pendingIntent)
            .build()

        val hasPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ActivityCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED

        if (hasPermission) {
            NotificationManagerCompat.from(context).notify(taskId.toInt(), notification)
        }
    }

    // Explicitly removes an active notification when its task is completed or deleted in-app
    fun cancelNotification(context: Context, taskId: Long) {
        if (taskId > 0L) {
            NotificationManagerCompat.from(context).cancel(taskId.toInt())
        }
    }
}
