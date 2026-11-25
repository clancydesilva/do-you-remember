package com.example.doyouremember.location

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.doyouremember.data.TaskDatabase
import com.example.doyouremember.notifications.ReminderNotificationHelper
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

// BroadcastReceiver triggered when the device enters or dwells inside any pinned task location radius
class LocationGeofenceReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val event = GeofencingEvent.fromIntent(intent) ?: return
        if (event.hasError()) return

        val transition = event.geofenceTransition
        if (transition != Geofence.GEOFENCE_TRANSITION_ENTER &&
            transition != Geofence.GEOFENCE_TRANSITION_DWELL
        ) {
            return
        }

        val triggeredGeofences = event.triggeringGeofences ?: return
        val taskIds = triggeredGeofences.mapNotNull { geofence ->
            LocationReminderManager.extractTaskIdFromRequestId(geofence.requestId)
        }.distinct()

        if (taskIds.isEmpty()) return

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val taskDao = TaskDatabase.getInstance(context).taskDao()
                for (taskId in taskIds) {
                    val task = taskDao.getTaskById(taskId)
                    if (task != null && !task.isDone) {
                        val label = task.locationQuery?.takeIf { it.isNotBlank() }
                            ?: task.locationPins.firstOrNull()?.name
                            ?: "pinned location"
                        ReminderNotificationHelper.showReminder(
                            context = context,
                            taskId = task.id,
                            title = task.title,
                            isPersistent = task.isPersistent,
                            alertMode = task.alertMode,
                            locationSubtitle = "Near $label (${task.locationRadiusMeters}m)"
                        )
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
