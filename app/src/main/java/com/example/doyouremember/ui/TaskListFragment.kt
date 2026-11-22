package com.example.doyouremember.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.DividerItemDecoration
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.doyouremember.databinding.FragmentTaskListBinding
import com.example.doyouremember.notifications.ReminderNotificationHelper

// Primary screen displaying the fast-add bar and the RecyclerView checklist
class TaskListFragment : Fragment() {

    private var _binding: FragmentTaskListBinding? = null
    // Valid only between onCreateView and onDestroyView
    private val binding get() = _binding!!

    private val viewModel: TaskViewModel by activityViewModels()

    // Launcher requesting POST_NOTIFICATIONS runtime permission on Android 13+
    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { _ ->
            // App continues working normally as a checklist even if notifications are declined
        }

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

        // Ensure notification channel exists and prompt for notification permission on Android 13+
        ReminderNotificationHelper.ensureChannel(requireContext())
        requestNotificationPermissionIfNeeded()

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

        // Clear all completed tasks in a single tap
        binding.clearCompletedButton.setOnClickListener {
            viewModel.clearCompletedTasks()
        }

        // Observe LiveData streams from the ViewModel
        viewModel.tasks.observe(viewLifecycleOwner) { tasks ->
            adapter.submitList(tasks)
            binding.emptyStateText.visibility = if (tasks.isEmpty()) View.VISIBLE else View.GONE
        }

        viewModel.remainingCountText.observe(viewLifecycleOwner) { countText ->
            binding.remainingTasksText.text = countText
        }

        viewModel.hasCompletedTasks.observe(viewLifecycleOwner) { hasCompleted ->
            binding.clearCompletedButton.visibility = if (hasCompleted) View.VISIBLE else View.GONE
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

    // Requests POST_NOTIFICATIONS permission once on Android 13 (API 33) and newer
    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                requireContext(),
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        // Clear binding reference to prevent view hierarchy memory leaks
        _binding = null
    }
}
