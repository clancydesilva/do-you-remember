package com.example.doyouremember.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.DividerItemDecoration
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.doyouremember.databinding.FragmentTaskListBinding

// Primary screen displaying the fast-add bar and the RecyclerView checklist
class TaskListFragment : Fragment() {

    private var _binding: FragmentTaskListBinding? = null
    // Valid only between onCreateView and onDestroyView
    private val binding get() = _binding!!

    private val viewModel: TaskViewModel by activityViewModels()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentTaskListBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        // Initialize RecyclerView with ListAdapter and vertical LinearLayoutManager
        val adapter = TaskAdapter(
            onToggleDone = { task -> viewModel.toggleTaskDone(task) },
            onItemClick = { task ->
                val action = TaskListFragmentDirections
                    .actionTaskListFragmentToTaskEditFragment(task.id)
                findNavController().navigate(action)
            },
            onDeleteClick = { task -> viewModel.deleteTask(task) }
        )

        binding.taskRecyclerView.layoutManager = LinearLayoutManager(requireContext())
        binding.taskRecyclerView.addItemDecoration(
            DividerItemDecoration(requireContext(), DividerItemDecoration.VERTICAL)
        )
        binding.taskRecyclerView.adapter = adapter

        // Fast-add task via button tap or keyboard Done action
        binding.quickAddButton.setOnClickListener { submitQuickTask() }
        binding.quickAddEditText.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                submitQuickTask()
                true
            } else {
                false
            }
        }

        // Open detailed Add/Edit screen for optional scheduling
        binding.openAddDetailsButton.setOnClickListener {
            val action = TaskListFragmentDirections
                .actionTaskListFragmentToTaskEditFragment(-1L)
            findNavController().navigate(action)
        }

        // Observe LiveData streams from the ViewModel
        viewModel.tasks.observe(viewLifecycleOwner) { tasks ->
            adapter.submitList(tasks)
            binding.emptyStateText.visibility = if (tasks.isEmpty()) View.VISIBLE else View.GONE
        }

        viewModel.remainingCountText.observe(viewLifecycleOwner) { countText ->
            binding.remainingTasksText.text = countText
        }
    }

    // Reads quick-add text, delegates insertion to ViewModel, and clears input
    private fun submitQuickTask() {
        val text = binding.quickAddEditText.text.toString()
        if (text.isNotBlank()) {
            viewModel.addQuickTask(text)
            binding.quickAddEditText.text?.clear()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        // Clear binding reference to prevent view hierarchy memory leaks
        _binding = null
    }
}
