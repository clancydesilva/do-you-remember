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

// Primary general checklist screen with a minimal fast-add row
class TaskListFragment : Fragment() {

    private var _binding: FragmentTaskListBinding? = null
    private val binding get() = _binding!!

    private val viewModel: TaskViewModel by activityViewModels()
    private var requestedNotificationPermissionThisSession: Boolean = false
    private var taskAdapter: TaskAdapter? = null

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { _ ->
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

        ReminderNotificationHelper.ensureChannel(requireContext())
        requestNotificationPermissionIfNeeded()

        val adapter = TaskAdapter(
            onToggleDone = { task -> viewModel.toggleTaskDone(task.id) },
            onItemClick = { task ->
                if (task.subtasks.isNotEmpty()) {
                    val action = TaskListFragmentDirections
                        .actionTaskListFragmentToGroupTaskDetailFragment(task.id)
                    findNavController().navigate(action)
                } else {
                    val action = TaskListFragmentDirections
                        .actionTaskListFragmentToTaskEditFragment(task.id)
                    findNavController().navigate(action)
                }
            },
            onDeleteClick = { task -> viewModel.deleteTask(task) }
        )
        taskAdapter = adapter

        binding.taskRecyclerView.layoutManager = LinearLayoutManager(requireContext())
        binding.taskRecyclerView.addItemDecoration(
            DividerItemDecoration(requireContext(), DividerItemDecoration.VERTICAL)
        )
        binding.taskRecyclerView.adapter = adapter

        binding.quickAddButton.setOnClickListener { submitQuickTask() }
        binding.quickAddEditText.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                submitQuickTask()
                true
            } else {
                false
            }
        }

        binding.openAddDetailsButton.setOnClickListener {
            val action = TaskListFragmentDirections
                .actionTaskListFragmentToTaskEditFragment(-1L)
            findNavController().navigate(action)
        }

        binding.clearCompletedButton.setOnClickListener {
            viewModel.clearCompletedTasks()
        }

        viewModel.tasks.observe(viewLifecycleOwner) { tasks ->
            adapter.submitList(tasks)
            binding.emptyStateText.visibility = if (tasks.isEmpty()) View.VISIBLE else View.GONE
        }

        viewModel.hasCompletedTasks.observe(viewLifecycleOwner) { hasCompleted ->
            binding.clearCompletedButton.visibility = if (hasCompleted) View.VISIBLE else View.GONE
        }
    }

    private fun submitQuickTask() {
        val text = binding.quickAddEditText.text.toString()
        if (text.isNotBlank()) {
            viewModel.addQuickTask(text)
            binding.quickAddEditText.text?.clear()
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (requestedNotificationPermissionThisSession) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                requireContext(),
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            requestedNotificationPermissionThisSession = true
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    override fun onResume() {
        super.onResume()
        // Refresh formatted time-block labels in case the user edited them in Settings
        taskAdapter?.notifyDataSetChanged()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        taskAdapter = null
        _binding = null
    }
}
