package com.example.doyouremember.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.example.doyouremember.MainActivity
import com.example.doyouremember.R
import com.example.doyouremember.data.AlertMode

// Re-posts a persistent notification silently if the user swipes it away before completing the task
class PersistentDismissReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val taskId = intent.getLongExtra(ReminderNotificationHelper.EXTRA_TASK_ID, -1L)
        val title = intent.getStringExtra(ReminderNotificationHelper.EXTRA_TASK_TITLE) ?: return
        if (taskId > 0L) {
            ReminderNotificationHelper.showReminder(
                context = context,
                taskId = taskId,
                title = title,
                isPersistent = true,
                alertMode = AlertMode.DEFAULT,
                isSilentRepost = true
            )
        }
    }
}

// Helper creating notification channels with looped multi-vibrate patterns and posting/clearing reminders
object ReminderNotificationHelper {

    const val CHANNEL_STANDARD_ID = "task_reminders_v2"
    const val CHANNEL_VIBRATE_MULTI_ID = "task_reminders_vibrate_loop_v2"
    const val CHANNEL_SOUND_ID = "task_reminders_sound_v2"
    const val CHANNEL_SOUND_VIBRATE_ID = "task_reminders_sound_vibrate_loop_v2"
    const val CHANNEL_SILENT_REPOST_ID = "task_reminders_silent_repost_v2"

    const val EXTRA_TASK_ID = "extra_task_id"
    const val EXTRA_TASK_TITLE = "extra_task_title"

    // Reuses native notification vibration looped 4 times (450ms vibrate / 250ms pause x 4)
    private val LOOPED_VIBRATE_PATTERN = longArrayOf(
        0L, 450L, 250L, 450L, 250L, 450L, 250L, 450L
    )

    // Registers dedicated channels so Android executes multi-pulse vibration and sound natively even in background
    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(NotificationManager::class.java)
            val defaultSound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            val audioAttrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()

            val standardChannel = NotificationChannel(
                CHANNEL_STANDARD_ID,
                "Task Reminders",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Standard reminders for scheduled tasks"
                setShowBadge(false)
            }

            // Looped vibration-only channel (silent audio, 4 vibration pulses)
            val vibrateLoopChannel = NotificationChannel(
                CHANNEL_VIBRATE_MULTI_ID,
                "Task Reminders (Multiple Vibrates)",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Looped multi-pulse vibration reminders"
                enableVibration(true)
                vibrationPattern = LOOPED_VIBRATE_PATTERN
                setSound(null, null)
                setShowBadge(false)
            }

            // Sound-only channel (default tone, no vibration)
            val soundChannel = NotificationChannel(
                CHANNEL_SOUND_ID,
                "Task Reminders (Sound)",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Sound-only task reminders"
                enableVibration(false)
                setSound(defaultSound, audioAttrs)
                setShowBadge(false)
            }

            // Sound + looped 4-pulse vibration channel
            val soundAndVibrateChannel = NotificationChannel(
                CHANNEL_SOUND_VIBRATE_ID,
                "Task Reminders (Sound + Multiple Vibrates)",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Sound and looped multi-pulse vibration reminders"
                enableVibration(true)
                vibrationPattern = LOOPED_VIBRATE_PATTERN
                setSound(defaultSound, audioAttrs)
                setShowBadge(false)
            }

            // Silent channel used only when re-posting a swiped persistent notification
            val silentRepostChannel = NotificationChannel(
                CHANNEL_SILENT_REPOST_ID,
                "Persistent Task Reminders (Pinned)",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Keeps persistent task notifications pinned without re-vibrating"
                enableVibration(false)
                setSound(null, null)
                setShowBadge(false)
            }

            manager.createNotificationChannel(standardChannel)
            manager.createNotificationChannel(vibrateLoopChannel)
            manager.createNotificationChannel(soundChannel)
            manager.createNotificationChannel(soundAndVibrateChannel)
            manager.createNotificationChannel(silentRepostChannel)
        }
    }

    // Builds and posts a notification using the matching channel so native notification vibration loops reliably
    fun showReminder(
        context: Context,
        taskId: Long,
        title: String,
        isPersistent: Boolean = false,
        alertMode: AlertMode = AlertMode.DEFAULT,
        locationSubtitle: String? = null,
        isSilentRepost: Boolean = false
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

        // Location triggers default to looped vibration + sound unless user picked a specific alert mode
        val effectiveAlertMode = if (!locationSubtitle.isNullOrBlank() && alertMode == AlertMode.DEFAULT) {
            AlertMode.SOUND_AND_VIBRATE
        } else {
            alertMode
        }

        val channelId = when {
            isSilentRepost -> CHANNEL_SILENT_REPOST_ID
            effectiveAlertMode == AlertMode.VIBRATE_MULTIPLE -> CHANNEL_VIBRATE_MULTI_ID
            effectiveAlertMode == AlertMode.SOUND -> CHANNEL_SOUND_ID
            effectiveAlertMode == AlertMode.SOUND_AND_VIBRATE -> CHANNEL_SOUND_VIBRATE_ID
            else -> CHANNEL_STANDARD_ID
        }

        // Priority and vibration on NotificationCompat.Builder act as API 24-25 fallbacks; API 26+ uses the channel
        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setPriority(if (isSilentRepost) NotificationCompat.PRIORITY_LOW else NotificationCompat.PRIORITY_HIGH)
            .setOngoing(isPersistent)
            .setOnlyAlertOnce(isSilentRepost)
            .setAutoCancel(!isPersistent)
            .setContentIntent(contentPendingIntent)

        if (!isSilentRepost &&
            (effectiveAlertMode == AlertMode.VIBRATE_MULTIPLE || effectiveAlertMode == AlertMode.SOUND_AND_VIBRATE)
        ) {
            @Suppress("DEPRECATION")
            builder.setVibrate(LOOPED_VIBRATE_PATTERN)
        }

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

    // Checks whether a notification for this task ID is already visible in the status bar
    fun isNotificationActive(context: Context, taskId: Long): Boolean {
        if (taskId <= 0L) return false
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        return manager.activeNotifications.any { it.id == taskId.toInt() }
    }

    // Removes an active notification when the task is ticked done or deleted in-app
    fun cancelNotification(context: Context, taskId: Long) {
        if (taskId > 0L) {
            NotificationManagerCompat.from(context).cancel(taskId.toInt())
        }
    }
}
