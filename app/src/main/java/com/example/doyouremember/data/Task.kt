package com.example.doyouremember.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

// Represents an optional broad block of the day for a task instead of an exact clock time
enum class TimeRange(val displayName: String) {
    NONE("No time block"),
    MORNING("Morning"),
    AFTERNOON("Afternoon"),
    EVENING("Evening"),
    NIGHT("Night")
}

// Defines whether a task repeats automatically once completed
enum class Recurrence(val displayName: String) {
    NONE("One-time"),
    DAILY("Daily"),
    WEEKLY("Weekly")
}

// User-configurable notification feedback style (multiple vibrates, sound, or both)
enum class AlertMode(val displayName: String) {
    DEFAULT("Standard"),
    VIBRATE_MULTIPLE("Multiple Vibrates"),
    SOUND("Sound"),
    SOUND_AND_VIBRATE("Sound + Multiple Vibrates")
}

// Represents a single pinned map location matched by a location search
data class LocationPin(
    val name: String,
    val latitude: Double,
    val longitude: Double
) {
    companion object {
        // Serializes a list of pins into a single compact Room text column ("name|lat|lng;...")
        fun serializeList(pins: List<LocationPin>): String {
            return pins.joinToString(";") { pin ->
                val cleanName = pin.name.replace("|", " ").replace(";", " ").trim()
                "$cleanName|${pin.latitude}|${pin.longitude}"
            }
        }

        // Deserializes a compact string back into strongly-typed LocationPin instances
        fun deserializeList(serialized: String): List<LocationPin> {
            if (serialized.isBlank()) return emptyList()
            return serialized.split(";").mapNotNull { entry ->
                val parts = entry.split("|")
                if (parts.size == 3) {
                    val lat = parts[1].toDoubleOrNull()
                    val lng = parts[2].toDoubleOrNull()
                    if (lat != null && lng != null) {
                        LocationPin(name = parts[0], latitude = lat, longitude = lng)
                    } else {
                        null
                    }
                } else {
                    null
                }
            }
        }
    }
}

// Room database entity representing a single to-do item in the "tasks" SQLite table
@Entity(tableName = "tasks")
data class Task(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,

    val title: String,

    @ColumnInfo(name = "is_done")
    val isDone: Boolean = false,

    @ColumnInfo(name = "due_at_millis")
    val dueAtMillis: Long? = null,

    @ColumnInfo(name = "time_range_name")
    val timeRangeName: String = TimeRange.NONE.name,

    @ColumnInfo(name = "recurrence_name")
    val recurrenceName: String = Recurrence.NONE.name,

    @ColumnInfo(name = "is_persistent")
    val isPersistent: Boolean = false,

    @ColumnInfo(name = "location_query")
    val locationQuery: String? = null,

    @ColumnInfo(name = "location_pins")
    val locationPinsSerialized: String = "",

    @ColumnInfo(name = "location_radius_meters")
    val locationRadiusMeters: Int = 250,

    @ColumnInfo(name = "alert_mode_name")
    val alertModeName: String = AlertMode.DEFAULT.name,

    @ColumnInfo(name = "created_at_millis")
    val createdAtMillis: Long = System.currentTimeMillis()
) {
    // Resolves the persisted time range string into its strongly-typed TimeRange enum
    val timeRange: TimeRange
        get() = TimeRange.values().firstOrNull { it.name == timeRangeName } ?: TimeRange.NONE

    // Resolves the persisted recurrence string into its strongly-typed Recurrence enum
    val recurrence: Recurrence
        get() = Recurrence.values().firstOrNull { it.name == recurrenceName } ?: Recurrence.NONE

    // Resolves the persisted alert mode string into its strongly-typed AlertMode enum
    val alertMode: AlertMode
        get() = AlertMode.values().firstOrNull { it.name == alertModeName } ?: AlertMode.DEFAULT

    // Parses all stored matching map pins for this task
    val locationPins: List<LocationPin>
        get() = LocationPin.deserializeList(locationPinsSerialized)
}
