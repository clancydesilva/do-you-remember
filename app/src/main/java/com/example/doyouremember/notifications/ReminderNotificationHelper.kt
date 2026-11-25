package com.example.doyouremember.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.RingtoneManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.example.doyouremember.MainActivity
import com.example.doyouremember.R
import com.example.doyouremember.data.AlertMode

// Re-posts a persistent notification immediately if the user swipes it away before completing the task
class PersistentDismissReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val taskId = intent.getLongExtra(ReminderNotificationHelper.EXTRA_TASK_ID, -1L)
        val title = intent.getStringExtra(ReminderNotificationHelper.EXTRA_TASK_TITLE) ?: return
        if (taskId > 0L) {
            // Re-post silently without repeating the initial sound or multi-vibrate burst
            ReminderNotificationHelper.showReminder(
                context = context,
                taskId = taskId,
                title = title,
                isPersistent = true,
                alertMode = AlertMode.DEFAULT
            )
        }
    }
}

// Helper creating the notification channel, posting reminders, and executing multi-vibrate or sound alerts
object ReminderNotificationHelper {

    const val CHANNEL_ID = "task_reminders"
    const val EXTRA_TASK_ID = "extra_task_id"
    const val EXTRA_TASK_TITLE = "extra_task_title"

    // 3-pulse vibration waveform pattern: wait 0ms, vibrate 400ms, pause 200ms, vibrate 400ms, pause 200ms, vibrate 400ms
    private val MULTI_VIBRATE_PATTERN = longArrayOf(0L, 400L, 200L, 400L, 200L, 400L)

    // Registers the notification channel on Android 8.0 (API 26) and higher
    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Task Reminders",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Reminders for scheduled and location tasks"
                setShowBadge(false)
            }
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    // Builds and posts a notification and plays the user's selected multiple-vibrate or sound alert
    fun showReminder(
        context: Context,
        taskId: Long,
        title: String,
        isPersistent: Boolean = false,
        alertMode: AlertMode = AlertMode.DEFAULT,
        locationSubtitle: String? = null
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

        val subtitle = when {
            !locationSubtitle.isNullOrBlank() -> locationSubtitle
            isPersistent -> context.getString(R.string.notification_persistent_subtitle)
            else -> context.getString(R.string.app_name)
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
            playCustomAlertMode(context, alertMode)
        }
    }

    // Plays the user's selected multi-vibrate burst and/or notification tone
    private fun playCustomAlertMode(context: Context, alertMode: AlertMode) {
        if (alertMode == AlertMode.VIBRATE_MULTIPLE || alertMode == AlertMode.SOUND_AND_VIBRATE) {
            triggerMultiVibrate(context)
        }
        if (alertMode == AlertMode.SOUND || alertMode == AlertMode.SOUND_AND_VIBRATE) {
            runCatching {
                val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                RingtoneManager.getRingtone(context, uri)?.play()
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun triggerMultiVibrate(context: Context) {
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val manager = context.getSystemService(VibratorManager::class.java)
                manager?.defaultVibrator
            } else {
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (vibrator?.hasVibrator() == true) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator.vibrate(VibrationEffect.createWaveform(MULTI_VIBRATE_PATTERN, -1))
                } else {
                    vibrator.vibrate(MULTI_VIBRATE_PATTERN, -1)
                }
            }
        }
    }

    // Removes an active notification when the task is ticked done or deleted in-app
    fun cancelNotification(context: Context, taskId: Long) {
        if (taskId > 0L) {
            NotificationManagerCompat.from(context).cancel(taskId.toInt())
        }
    }
}
