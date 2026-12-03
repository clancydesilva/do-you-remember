package com.example.doyouremember.location

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.doyouremember.data.Task
import com.example.doyouremember.notifications.ReminderNotificationHelper
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingRequest
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority

// Manages battery-efficient balanced location updates, circular geofences, and alert cooldowns
object LocationReminderManager {

    private const val TAG = "LocationReminderManager"
    private const val ALERT_PREFS_NAME = "location_alert_prefs"
    private const val ALERT_COOLDOWN_MILLIS = 30L * 60L * 1000L // 30 minutes
    private const val MAX_PINS_PER_TASK = 10

    // Synchronizes geofences and balanced-power location updates for an active task with pins
    @SuppressLint("MissingPermission")
    fun syncLocationReminders(context: Context, task: Task, isExplicitSave: Boolean = false) {
        val pins = task.locationPins.take(MAX_PINS_PER_TASK)
        if (task.id <= 0L || task.isDone || pins.isEmpty()) {
            cancelLocationReminders(context, task.id)
            return
        }

        val hasFine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasFine && !hasCoarse) return

        // Warn in Logcat if background location is missing on Android 10+ so silent OS drops are visible
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val hasBackground = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_BACKGROUND_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasBackground) {
                Log.w(TAG, "ACCESS_BACKGROUND_LOCATION not granted; background geofences may not fire")
            }
        }

        if (isExplicitSave) {
            // Reset cooldown when the user explicitly saves/edits a task's location pins
            clearAlertCooldown(context, task.id)
        }

        val fusedClient = LocationServices.getFusedLocationProviderClient(context)

        // 1. Check immediate proximity only on explicit save so unrelated saves or launches do not re-alert
        if (isExplicitSave) {
            fusedClient.lastLocation
                .addOnSuccessListener { location ->
                    if (location != null) {
                        checkAndNotifyIfInsideRadius(context, task, location.latitude, location.longitude)
                    }
                }
                .addOnFailureListener { e ->
                    Log.e(TAG, "Failed to read cached lastLocation for task ${task.id}", e)
                }
        }

        // 2. Register low-power balanced location updates (only triggers after >=50m movement)
        val locationRequest = LocationRequest.Builder(
            Priority.PRIORITY_BALANCED_POWER_ACCURACY,
            60_000L
        )
            .setMinUpdateIntervalMillis(30_000L)
            .setMinUpdateDistanceMeters(50f)
            .build()
        fusedClient.requestLocationUpdates(locationRequest, locationPendingIntent(context))
            .addOnFailureListener { e ->
                Log.e(TAG, "Failed to register balanced location updates", e)
            }

        // 3. Clear any stale pin geofences first, then register ENTER-only geofences for current pins
        if (hasFine) {
            val geofencingClient = LocationServices.getGeofencingClient(context)
            val staleIds = (0 until MAX_PINS_PER_TASK).map { index -> requestId(task.id, index) }
            val geofences = pins.mapIndexed { index, pin ->
                Geofence.Builder()
                    .setRequestId(requestId(task.id, index))
                    .setCircularRegion(pin.latitude, pin.longitude, task.locationRadiusMeters.toFloat())
                    .setExpirationDuration(Geofence.NEVER_EXPIRE)
                    .setTransitionTypes(Geofence.GEOFENCE_TRANSITION_ENTER)
                    .build()
            }
            val request = GeofencingRequest.Builder()
                .setInitialTrigger(0)
                .addGeofences(geofences)
                .build()

            geofencingClient.removeGeofences(staleIds).addOnCompleteListener {
                geofencingClient.addGeofences(request, locationPendingIntent(context))
                    .addOnFailureListener { e ->
                        Log.e(TAG, "Failed to register geofences for task ${task.id}", e)
                    }
            }
        }
    }

    // Checks distance against pinned locations, enforcing per-task cooldown and clearing it upon exit
    fun checkAndNotifyIfInsideRadius(
        context: Context,
        task: Task,
        userLat: Double,
        userLng: Double
    ) {
        val matchedPin = LocationSearchHelper.findNearestPinWithinRadius(
            userLat = userLat,
            userLng = userLng,
            pins = task.locationPins,
            radiusMeters = task.locationRadiusMeters
        )
        if (matchedPin != null) {
            notifyWithCooldown(
                context = context,
                task = task,
                locationLabel = matchedPin.name
            )
        } else {
            // User is outside all pins for this task; clear cooldown so next entry alerts immediately
            clearAlertCooldown(context, task.id)
        }
    }

    // Posts a location reminder at most once per cooldown window while the user stays inside the radius
    fun notifyWithCooldown(
        context: Context,
        task: Task,
        locationLabel: String,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        val prefs = context.getSharedPreferences(ALERT_PREFS_NAME, Context.MODE_PRIVATE)
        val key = alertKey(task.id)
        val lastAlerted = prefs.getLong(key, 0L)
        if (lastAlerted > 0L && (nowMillis - lastAlerted) < ALERT_COOLDOWN_MILLIS) {
            return
        }
        prefs.edit().putLong(key, nowMillis).apply()
        ReminderNotificationHelper.showReminder(
            context = context,
            taskId = task.id,
            title = task.title,
            isPersistent = task.isPersistent,
            alertMode = task.alertMode,
            locationSubtitle = "Near $locationLabel (${task.locationRadiusMeters}m)"
        )
    }

    // Removes registered pin geofences and clears cooldown state for a completed or deleted task
    fun cancelLocationReminders(context: Context, taskId: Long) {
        if (taskId <= 0L) return
        clearAlertCooldown(context, taskId)
        val ids = (0 until MAX_PINS_PER_TASK).map { index -> requestId(taskId, index) }
        LocationServices.getGeofencingClient(context)
            .removeGeofences(ids)
            .addOnFailureListener { e ->
                Log.e(TAG, "Failed to remove geofences for task $taskId", e)
            }
    }

    // Completely stops background location updates when no active location-pinned tasks remain
    fun stopLocationUpdatesIfNoActiveTasks(context: Context, activeLocationTasksCount: Int) {
        if (activeLocationTasksCount <= 0) {
            LocationServices.getFusedLocationProviderClient(context)
                .removeLocationUpdates(locationPendingIntent(context))
                .addOnFailureListener { e ->
                    Log.e(TAG, "Failed to stop background location updates", e)
                }
        }
    }

    fun clearAlertCooldown(context: Context, taskId: Long) {
        if (taskId <= 0L) return
        context.getSharedPreferences(ALERT_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(alertKey(taskId))
            .apply()
    }

    fun extractTaskIdFromRequestId(requestId: String): Long? {
        if (!requestId.startsWith("task_")) return null
        val parts = requestId.split("_")
        return parts.getOrNull(1)?.toLongOrNull()
    }

    private fun alertKey(taskId: Long): String = "alerted_$taskId"

    private fun requestId(taskId: Long, pinIndex: Int): String = "task_${taskId}_pin_$pinIndex"

    private fun locationPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, LocationGeofenceReceiver::class.java)
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        return PendingIntent.getBroadcast(context, 9001, intent, flags)
    }
}
