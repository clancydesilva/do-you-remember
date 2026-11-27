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

// Tri-state status for a subtask inside a grouped checklist: Unticked -> Ticked -> Hyphen/Skipped -> Unticked
enum class SubtaskState(val symbol: String, val statusLabel: String) {
    TODO("[ ]", "Tap box to tick"),
    DONE("[v]", "Ticked (tap box for -)"),
    SKIPPED("[-]", "Skipped / not needed (tap to untick)");

    // Both DONE (ticked) and SKIPPED (hyphen) count as resolved toward completing the group
    val isResolved: Boolean
        get() = this == DONE || this == SKIPPED

    // Cycles through the 3 states on each box click: TODO -> DONE -> SKIPPED -> TODO
    fun nextState(): SubtaskState = when (this) {
        TODO -> DONE
        DONE -> SKIPPED
        SKIPPED -> TODO
    }
}

// Represents a single child checklist item inside a grouped parent task (e.g. an item on a shopping list)
data class Subtask(
    val title: String,
    val state: SubtaskState = SubtaskState.TODO
) {
    companion object {
        // Serializes subtasks into a compact Room column ("title|STATE;...")
        fun serializeList(subtasks: List<Subtask>): String {
            return subtasks.joinToString(";") { item ->
                val cleanTitle = item.title.replace("|", " ").replace(";", " ").trim()
                "$cleanTitle|${item.state.name}"
            }
        }

        // Deserializes the stored Room column back into a list of Subtask items
        fun deserializeList(serialized: String): List<Subtask> {
            if (serialized.isBlank()) return emptyList()
            return serialized.split(";").mapNotNull { entry ->
                val parts = entry.split("|")
                if (parts.isNotEmpty() && parts[0].isNotBlank()) {
                    val stateName = parts.getOrNull(1) ?: SubtaskState.TODO.name
                    val state = SubtaskState.values().firstOrNull { it.name == stateName }
                        ?: SubtaskState.TODO
                    Subtask(title = parts[0], state = state)
                } else {
                    null
                }
            }
        }

        // Returns true when a group has at least one subtask and all are either DONE (tick) or SKIPPED (-)
        fun areAllResolved(subtasks: List<Subtask>): Boolean {
            return subtasks.isNotEmpty() && subtasks.all { it.state.isResolved }
        }

        // Resets all subtasks back to TODO when a recurring grouped task advances to its next cycle
        fun resetAllToTodo(subtasks: List<Subtask>): List<Subtask> {
            return subtasks.map { it.copy(state = SubtaskState.TODO) }
        }
    }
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

// Room database entity representing a single or grouped to-do item in the "tasks" SQLite table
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

    @ColumnInfo(name = "subtasks")
    val subtasksSerialized: String = "",

    @ColumnInfo(name = "created_at_millis")
    val createdAtMillis: Long = System.currentTimeMillis()
) {
    val timeRange: TimeRange
        get() = TimeRange.values().firstOrNull { it.name == timeRangeName } ?: TimeRange.NONE

    val recurrence: Recurrence
        get() = Recurrence.values().firstOrNull { it.name == recurrenceName } ?: Recurrence.NONE

    val alertMode: AlertMode
        get() = AlertMode.values().firstOrNull { it.name == alertModeName } ?: AlertMode.DEFAULT

    val locationPins: List<LocationPin>
        get() = LocationPin.deserializeList(locationPinsSerialized)

    val subtasks: List<Subtask>
        get() = Subtask.deserializeList(subtasksSerialized)
}
