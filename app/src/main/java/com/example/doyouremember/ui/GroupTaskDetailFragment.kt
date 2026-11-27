package com.example.doyouremember.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.navigation.fragment.findNavController
import androidx.navigation.fragment.navArgs
import androidx.recyclerview.widget.DividerItemDecoration
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.doyouremember.R
import com.example.doyouremember.data.SubtaskState
import com.example.doyouremember.databinding.FragmentGroupTaskDetailBinding

// Checklist screen for a grouped task (such as a Shopping List) with tri-state Tick / Hyphen / Untick items
class GroupTaskDetailFragment : Fragment() {

    private var _binding: FragmentGroupTaskDetailBinding? = null
    private val binding get() = _binding!!

    private val viewModel: TaskViewModel by activityViewModels()
    private val args: GroupTaskDetailFragmentArgs by navArgs()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentGroupTaskDetailBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val adapter = SubtaskAdapter(
            onCycleState = { index -> viewModel.cycleSubtaskState(args.taskId, index) },
            onDeleteSubtask = { index -> viewModel.removeSubtaskFromGroup(args.taskId, index) }
        )

        binding.subtaskRecyclerView.layoutManager = LinearLayoutManager(requireContext())
        binding.subtaskRecyclerView.addItemDecoration(
            DividerItemDecoration(requireContext(), DividerItemDecoration.VERTICAL)
        )
        binding.subtaskRecyclerView.adapter = adapter

        binding.addSubtaskButton.setOnClickListener { submitNewSubtask() }
        binding.addSubtaskEditText.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                submitNewSubtask()
                true
            } else {
                false
            }
        }

        binding.editGroupSettingsButton.setOnClickListener {
            val action = GroupTaskDetailFragmentDirections
                .actionGroupTaskDetailFragmentToTaskEditFragment(args.taskId)
            findNavController().navigate(action)
        }

        viewModel.observeTaskById(args.taskId).observe(viewLifecycleOwner) { task ->
            if (task == null) return@observe
            binding.groupTitleText.text = task.title
            val subtasks = task.subtasks
            adapter.submitList(subtasks)

            val tickedCount = subtasks.count { it.state == SubtaskState.DONE }
            val skippedCount = subtasks.count { it.state == SubtaskState.SKIPPED }
            val resolvedCount = tickedCount + skippedCount
            val statusSuffix = if (task.isDone) {
                getString(R.string.group_status_completed)
            } else {
                getString(R.string.group_status_in_progress)
            }
            binding.groupProgressText.text = getString(
                R.string.group_progress_summary_format,
                resolvedCount,
                subtasks.size,
                tickedCount,
                skippedCount,
                statusSuffix
            )
        }
    }

    private fun submitNewSubtask() {
        val text = binding.addSubtaskEditText.text.toString().trim()
        if (text.isNotEmpty()) {
            viewModel.addSubtaskToGroup(args.taskId, text)
            binding.addSubtaskEditText.text?.clear()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
