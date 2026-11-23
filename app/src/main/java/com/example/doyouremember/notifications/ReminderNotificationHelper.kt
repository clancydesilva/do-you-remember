package com.example.doyouremember.notifications

import android.Manifest
import android.app.Notification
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

// Helper creating notification channels, building ongoing/silent-updating notifications, and managing active state
object ReminderNotificationHelper {

    const val CHANNEL_STANDARD_ID = "task_reminders"
    const val CHANNEL_PERSISTENT_ID = "task_reminders_persistent"

    // Registers both the standard channel and the high-importance persistent channel
    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(NotificationManager::class.java)

            val standardChannel = NotificationChannel(
                CHANNEL_STANDARD_ID,
                "Task Reminders",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Standard dismissible reminders for scheduled tasks"
            }

            // Replicates Appace high-importance persistent channel with badge disabled
            val persistentChannel = NotificationChannel(
                CHANNEL_PERSISTENT_ID,
                "Persistent Task Reminders",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Ongoing task reminders that remain active until completed in-app"
                setShowBadge(false)
            }

            manager.createNotificationChannel(standardChannel)
            manager.createNotificationChannel(persistentChannel)
        }
    }

    // Builds the Notification object using setOngoing(true) and setOnlyAlertOnce(true) for persistent tasks
    fun buildNotification(
        context: Context,
        taskId: Long,
        title: String,
        isPersistent: Boolean
    ): Notification {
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

        val channelId = if (isPersistent) CHANNEL_PERSISTENT_ID else CHANNEL_STANDARD_ID
        val subtitle = if (isPersistent) {
            context.getString(R.string.notification_persistent_subtitle)
        } else {
            context.getString(R.string.app_name)
        }
        val priority = if (isPersistent) {
            NotificationCompat.PRIORITY_HIGH
        } else {
            NotificationCompat.PRIORITY_DEFAULT
        }

        return NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setPriority(priority)
            // 1. Makes notification ongoing/persistent
            .setOngoing(isPersistent)
            // 2. Prevents sound/vibration on every 1-second re-assertion tick
            .setOnlyAlertOnce(true)
            // 3. Keeps persistent notification active when tapped
            .setAutoCancel(!isPersistent)
            .setContentIntent(pendingIntent)
            .build()
    }

    // Posts a reminder notification and starts the 1-second re-assertion loop if persistent
    fun showReminder(
        context: Context,
        taskId: Long,
        title: String,
        isPersistent: Boolean = false
    ) {
        notifyNow(context, taskId, title, isPersistent)
        if (isPersistent) {
            PersistentReminderService.startTracking(context, taskId, title)
        } else {
            PersistentReminderService.stopTracking(context, taskId)
        }
    }

    // Posts or updates the notification in-place using NotificationManagerCompat
    fun notifyNow(
        context: Context,
        taskId: Long,
        title: String,
        isPersistent: Boolean
    ) {
        val notification = buildNotification(context, taskId, title, isPersistent)
        val hasPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ActivityCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED

        if (hasPermission) {
            NotificationManagerCompat.from(context).notify(taskId.toInt(), notification)
        }
    }

    // Stops the 1-second loop for a task and removes its notification from the status bar
    fun cancelNotification(context: Context, taskId: Long) {
        if (taskId > 0L) {
            PersistentReminderService.stopTracking(context, taskId)
            NotificationManagerCompat.from(context).cancel(taskId.toInt())
        }
    }
}
