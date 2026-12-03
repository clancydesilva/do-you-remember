package com.example.doyouremember.location

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.doyouremember.data.TaskDatabase
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingEvent
import com.google.android.gms.location.LocationResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

// BroadcastReceiver handling both balanced-power location updates and circular Geofence ENTER events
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

                // 2. Handle OS GeofencingEvent ENTER transitions using the same cooldown gate
                if (geofencingEvent != null) {
                    if (geofencingEvent.hasError()) {
                        Log.e(TAG, "GeofencingEvent error code: ${geofencingEvent.errorCode}")
                    } else if (geofencingEvent.geofenceTransition == Geofence.GEOFENCE_TRANSITION_ENTER) {
                        val taskIds = geofencingEvent.triggeringGeofences.orEmpty()
                            .mapNotNull { LocationReminderManager.extractTaskIdFromRequestId(it.requestId) }
                            .distinct()

                        for (taskId in taskIds) {
                            val task = taskDao.getTaskById(taskId)
                            if (task != null && !task.isDone && task.locationPins.isNotEmpty()) {
                                val label = task.locationQuery?.takeIf { it.isNotBlank() }
                                    ?: task.locationPins.firstOrNull()?.name
                                    ?: "pinned location"
                                LocationReminderManager.notifyWithCooldown(
                                    context = context,
                                    task = task,
                                    locationLabel = label
                                )
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error handling location broadcast", e)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private const val TAG = "LocationGeofenceReceiver"
    }
}
