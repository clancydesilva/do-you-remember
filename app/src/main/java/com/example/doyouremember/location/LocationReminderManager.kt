package com.example.doyouremember.location

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.example.doyouremember.data.Task
import com.example.doyouremember.notifications.ReminderNotificationHelper
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingRequest
import com.google.android.gms.location.LocationServices

// Registers circular geofences for all pinned locations on a task and checks immediate proximity
object LocationReminderManager {

    // Registers geofences for all pins on an active task and fires immediately if already inside the radius
    @SuppressLint("MissingPermission")
    fun syncLocationReminders(context: Context, task: Task) {
        val pins = task.locationPins
        if (task.id <= 0L || task.isDone || pins.isEmpty()) {
            cancelLocationReminders(context, task.id)
            return
        }

        val hasFine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasFine) return

        // 1. Check immediate proximity against current FusedLocationProviderClient location
        LocationServices.getFusedLocationProviderClient(context)
            .lastLocation
            .addOnSuccessListener { location ->
                if (location != null) {
                    val matchedPin = LocationSearchHelper.findNearestPinWithinRadius(
                        userLat = location.latitude,
                        userLng = location.longitude,
                        pins = pins,
                        radiusMeters = task.locationRadiusMeters
                    )
                    if (matchedPin != null) {
                        ReminderNotificationHelper.showReminder(
                            context = context,
                            taskId = task.id,
                            title = task.title,
                            isPersistent = task.isPersistent,
                            alertMode = task.alertMode,
                            locationSubtitle = "Near ${matchedPin.name} (${task.locationRadiusMeters}m)"
                        )
                    }
                }
            }

        // 2. Register circular Geofences for all matching pins so entering any pin's radius fires the notification
        val geofences = pins.mapIndexed { index, pin ->
            Geofence.Builder()
                .setRequestId(requestId(task.id, index))
                .setCircularRegion(pin.latitude, pin.longitude, task.locationRadiusMeters.toFloat())
                .setExpirationDuration(Geofence.NEVER_EXPIRE)
                .setTransitionTypes(Geofence.GEOFENCE_TRANSITION_ENTER or Geofence.GEOFENCE_TRANSITION_DWELL)
                .setLoiteringDelay(10_000)
                .build()
        }

        val request = GeofencingRequest.Builder()
            .setInitialTrigger(GeofencingRequest.INITIAL_TRIGGER_ENTER)
            .addGeofences(geofences)
            .build()

        LocationServices.getGeofencingClient(context)
            .addGeofences(request, geofencePendingIntent(context))
    }

    // Removes up to 10 registered pin geofences for a completed or deleted task
    fun cancelLocationReminders(context: Context, taskId: Long) {
        if (taskId <= 0L) return
        val ids = (0 until 10).map { index -> requestId(taskId, index) }
        LocationServices.getGeofencingClient(context).removeGeofences(ids)
    }

    fun extractTaskIdFromRequestId(requestId: String): Long? {
        if (!requestId.startsWith("task_")) return null
        val parts = requestId.split("_")
        return parts.getOrNull(1)?.toLongOrNull()
    }

    private fun requestId(taskId: Long, pinIndex: Int): String = "task_${taskId}_pin_$pinIndex"

    private fun geofencePendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, LocationGeofenceReceiver::class.java)
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        return PendingIntent.getBroadcast(context, 9001, intent, flags)
    }
}
