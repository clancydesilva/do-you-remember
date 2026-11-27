package com.example.doyouremember.ui

import android.graphics.Paint
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.doyouremember.data.Subtask
import com.example.doyouremember.data.SubtaskState
import com.example.doyouremember.databinding.ItemSubtaskBinding

// RecyclerView ListAdapter rendering subtasks with a 3-click cycle box: Tick -> Hyphen (-) -> Untick
class SubtaskAdapter(
    private val onCycleState: (Int) -> Unit,
    private val onDeleteSubtask: (Int) -> Unit
) : ListAdapter<Subtask, SubtaskAdapter.SubtaskViewHolder>(SubtaskDiffCallback) {

    class SubtaskViewHolder(private val binding: ItemSubtaskBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(
            subtask: Subtask,
            onCycleState: (Int) -> Unit,
            onDeleteSubtask: (Int) -> Unit
        ) {
            binding.subtaskStateButton.text = subtask.state.symbol
            binding.subtaskTitleText.text = subtask.title
            binding.subtaskStateSubtitle.text = subtask.state.statusLabel

            // Apply strike-through when resolved (either DONE tick or SKIPPED hyphen)
            binding.subtaskTitleText.paintFlags = if (subtask.state != SubtaskState.TODO) {
                binding.subtaskTitleText.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
            } else {
                binding.subtaskTitleText.paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv()
            }

            binding.subtaskStateButton.setOnClickListener {
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) onCycleState(pos)
            }
            binding.root.setOnClickListener {
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) onCycleState(pos)
            }
            binding.deleteSubtaskButton.setOnClickListener {
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) onDeleteSubtask(pos)
            }
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SubtaskViewHolder {
        val binding = ItemSubtaskBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return SubtaskViewHolder(binding)
    }

    override fun onBindViewHolder(holder: SubtaskViewHolder, position: Int) {
        holder.bind(getItem(position), onCycleState, onDeleteSubtask)
    }

    private object SubtaskDiffCallback : DiffUtil.ItemCallback<Subtask>() {
        override fun areItemsTheSame(oldItem: Subtask, newItem: Subtask): Boolean =
            oldItem.title == newItem.title

        override fun areContentsTheSame(oldItem: Subtask, newItem: Subtask): Boolean =
            oldItem == newItem
    }
}
