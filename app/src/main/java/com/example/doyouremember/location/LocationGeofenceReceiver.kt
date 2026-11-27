package com.example.doyouremember.location

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.doyouremember.data.TaskDatabase
import com.example.doyouremember.notifications.ReminderNotificationHelper
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingEvent
import com.google.android.gms.location.LocationResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

// BroadcastReceiver handling both balanced-power location updates and circular Geofence transitions
class LocationGeofenceReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val locationResult = LocationResult.extractResult(intent)
        val geofencingEvent = GeofencingEvent.fromIntent(intent)

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val taskDao = TaskDatabase.getInstance(context).taskDao()
                val activeLocationTasks = taskDao.getAllOnce()
                    .filter { !it.isDone && it.locationPins.isNotEmpty() }

                // Automatically stop location updates to save battery if no active location tasks remain
                if (activeLocationTasks.isEmpty()) {
                    LocationReminderManager.stopLocationUpdatesIfNoActiveTasks(context, 0)
                    return@launch
                }

                // 1. Handle balanced-power location updates: check distance against all active tasks with pins
                val latestLocation = locationResult?.lastLocation
                if (latestLocation != null) {
                    for (task in activeLocationTasks) {
                        LocationReminderManager.checkAndNotifyIfInsideRadius(
                            context = context,
                            task = task,
                            userLat = latestLocation.latitude,
                            userLng = latestLocation.longitude
                        )
                    }
                }

                // 2. Handle OS GeofencingEvent transitions
                if (geofencingEvent != null && !geofencingEvent.hasError()) {
                    val transition = geofencingEvent.geofenceTransition
                    if (transition == Geofence.GEOFENCE_TRANSITION_ENTER ||
                        transition == Geofence.GEOFENCE_TRANSITION_DWELL
                    ) {
                        val taskIds = geofencingEvent.triggeringGeofences.orEmpty()
                            .mapNotNull { LocationReminderManager.extractTaskIdFromRequestId(it.requestId) }
                            .distinct()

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
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
