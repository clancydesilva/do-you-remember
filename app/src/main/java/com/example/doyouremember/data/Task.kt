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

    @ColumnInfo(name = "created_at_millis")
    val createdAtMillis: Long = System.currentTimeMillis()
) {
    // Resolves the persisted time range string into its strongly-typed TimeRange enum
    val timeRange: TimeRange
        get() = TimeRange.values().firstOrNull { it.name == timeRangeName } ?: TimeRange.NONE

    // Resolves the persisted recurrence string into its strongly-typed Recurrence enum
    val recurrence: Recurrence
        get() = Recurrence.values().firstOrNull { it.name == recurrenceName } ?: Recurrence.NONE
}
