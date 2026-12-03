package com.example.doyouremember.ui

import android.graphics.Paint
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.doyouremember.R
import com.example.doyouremember.data.AlertMode
import com.example.doyouremember.data.Recurrence
import com.example.doyouremember.data.Task
import com.example.doyouremember.data.TimeRange
import com.example.doyouremember.data.TimeRangePreferences
import com.example.doyouremember.databinding.ItemTaskBinding
import java.text.DateFormat
import java.util.Date

// RecyclerView ListAdapter using DiffUtil to efficiently bind and update task rows
class TaskAdapter(
    private val onToggleDone: (Task) -> Unit,
    private val onItemClick: (Task) -> Unit,
    private val onDeleteClick: (Task) -> Unit
) : ListAdapter<Task, TaskAdapter.TaskViewHolder>(TaskDiffCallback) {

    class TaskViewHolder(private val binding: ItemTaskBinding) :
        RecyclerView.ViewHolder(binding.root) {

        private val timeRangePreferences = TimeRangePreferences(binding.root.context)

        // Binds a Task entity to the row views and wires interaction listeners
        fun bind(
            task: Task,
            onToggleDone: (Task) -> Unit,
            onItemClick: (Task) -> Unit,
            onDeleteClick: (Task) -> Unit
        ) {
            binding.taskTitle.text = task.title
            binding.taskTitle.paintFlags = if (task.isDone) {
                binding.taskTitle.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
            } else {
                binding.taskTitle.paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv()
            }

            val summary = formatScheduleSummary(task)
            if (summary.isNotEmpty()) {
                binding.taskScheduleSummary.text = summary
                binding.taskScheduleSummary.visibility = View.VISIBLE
            } else {
                binding.taskScheduleSummary.visibility = View.GONE
            }

            val context = binding.root.context
            binding.taskCheckBox.contentDescription =
                context.getString(R.string.cd_toggle_task_done_named, task.title)
            binding.deleteButton.contentDescription =
                context.getString(R.string.cd_delete_task_named, task.title)

            binding.taskCheckBox.setOnCheckedChangeListener(null)
            binding.taskCheckBox.isChecked = task.isDone
            binding.taskCheckBox.setOnCheckedChangeListener { _, _ -> onToggleDone(task) }

            binding.root.setOnClickListener { onItemClick(task) }
            binding.deleteButton.setOnClickListener { onDeleteClick(task) }
        }

        // Builds a readable subtitle including subtask count, date, location pins, time window, recurrence, and persistence
        private fun formatScheduleSummary(task: Task): String {
            val context = binding.root.context
            val parts = mutableListOf<String>()
            val subtasks = task.subtasks
            if (subtasks.isNotEmpty()) {
                val resolvedCount = subtasks.count { it.state.isResolved }
                parts.add(context.getString(R.string.summary_subtasks_format, resolvedCount, subtasks.size))
            }
            task.dueAtMillis?.let { millis ->
                val formatter = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                parts.add(formatter.format(Date(millis)))
            }
            val pins = task.locationPins
            if (pins.isNotEmpty()) {
                val label = task.locationQuery?.takeIf { it.isNotBlank() } ?: pins.first().name
                parts.add(
                    context.getString(
                        R.string.summary_location_format,
                        label,
                        pins.size,
                        task.locationRadiusMeters
                    )
                )
            }
            if (task.timeRange != TimeRange.NONE) {
                val window = timeRangePreferences.formatBlockWindow(task.timeRange)
                parts.add(
                    context.getString(
                        R.string.summary_time_block_format,
                        task.timeRange.displayName,
                        window
                    )
                )
            }
            if (task.recurrence != Recurrence.NONE) {
                parts.add(task.recurrence.displayName)
            }
            if (task.alertMode != AlertMode.DEFAULT) {
                parts.add(task.alertMode.displayName)
            }
            if (task.isPersistent) {
                parts.add(context.getString(R.string.summary_persistent))
            }
            return parts.joinToString(" | ")
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): TaskViewHolder {
        val binding = ItemTaskBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return TaskViewHolder(binding)
    }

    override fun onBindViewHolder(holder: TaskViewHolder, position: Int) {
        holder.bind(getItem(position), onToggleDone, onItemClick, onDeleteClick)
    }

    private object TaskDiffCallback : DiffUtil.ItemCallback<Task>() {
        override fun areItemsTheSame(oldItem: Task, newItem: Task): Boolean =
            oldItem.id == newItem.id

        override fun areContentsTheSame(oldItem: Task, newItem: Task): Boolean =
            oldItem == newItem
    }
}
