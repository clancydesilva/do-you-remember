package com.example.doyouremember.ui

import android.graphics.Paint
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.example.doyouremember.R
import com.example.doyouremember.data.Subtask
import com.example.doyouremember.data.SubtaskState
import com.example.doyouremember.databinding.ItemSubtaskBinding

// Indexed wrapper so DiffUtil distinguishes duplicate subtask titles by stable position
data class IndexedSubtask(
    val index: Int,
    val subtask: Subtask
)

// RecyclerView ListAdapter rendering subtasks with standard Android unchecked, checked, and indeterminate (-) icons
class SubtaskAdapter(
    private val onCycleState: (Int) -> Unit,
    private val onDeleteSubtask: (Int) -> Unit
) : ListAdapter<IndexedSubtask, SubtaskAdapter.SubtaskViewHolder>(SubtaskDiffCallback) {

    class SubtaskViewHolder(private val binding: ItemSubtaskBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(
            item: IndexedSubtask,
            onCycleState: (Int) -> Unit,
            onDeleteSubtask: (Int) -> Unit
        ) {
            val subtask = item.subtask
            val iconRes = when (subtask.state) {
                SubtaskState.TODO -> R.drawable.ic_checkbox_unchecked
                SubtaskState.DONE -> R.drawable.ic_checkbox_checked
                SubtaskState.SKIPPED -> R.drawable.ic_checkbox_indeterminate
            }
            binding.subtaskCheckBox.setImageResource(iconRes)
            binding.subtaskTitleText.text = subtask.title

            // Strike through resolved subtasks (ticked or indeterminate -)
            binding.subtaskTitleText.paintFlags = if (subtask.state != SubtaskState.TODO) {
                binding.subtaskTitleText.paintFlags or Paint.STRIKE_THRU_TEXT_FLAG
            } else {
                binding.subtaskTitleText.paintFlags and Paint.STRIKE_THRU_TEXT_FLAG.inv()
            }
            binding.subtaskTitleText.alpha = if (subtask.state == SubtaskState.SKIPPED) 0.6f else 1.0f

            binding.subtaskCheckBox.setOnClickListener {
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

    private object SubtaskDiffCallback : DiffUtil.ItemCallback<IndexedSubtask>() {
        override fun areItemsTheSame(oldItem: IndexedSubtask, newItem: IndexedSubtask): Boolean =
            oldItem.index == newItem.index

        override fun areContentsTheSame(oldItem: IndexedSubtask, newItem: IndexedSubtask): Boolean =
            oldItem == newItem
    }
}
