package com.example.doyouremember.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.DividerItemDecoration
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.doyouremember.data.CalendarTaskFilter
import com.example.doyouremember.data.Task
import com.example.doyouremember.data.TimeRangePreferences
import com.example.doyouremember.databinding.FragmentCalendarBinding
import java.text.DateFormat
import java.util.Calendar
import java.util.Date

// Calendar tab displaying scheduled and repeating tasks for any selected date and creating tasks for that day
class CalendarFragment : Fragment() {

    private var _binding: FragmentCalendarBinding? = null
    private val binding get() = _binding!!

    private val viewModel: TaskViewModel by activityViewModels()

    private var selectedYear: Int = 0
    private var selectedMonth: Int = 0
    private var selectedDay: Int = 0
    private var latestTasks: List<Task> = emptyList()
    private lateinit var adapter: TaskAdapter

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentCalendarBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val today = Calendar.getInstance()
        if (savedInstanceState != null && savedInstanceState.containsKey(KEY_YEAR)) {
            selectedYear = savedInstanceState.getInt(KEY_YEAR)
            selectedMonth = savedInstanceState.getInt(KEY_MONTH)
            selectedDay = savedInstanceState.getInt(KEY_DAY)
        } else if (selectedYear == 0) {
            selectedYear = today.get(Calendar.YEAR)
            selectedMonth = today.get(Calendar.MONTH)
            selectedDay = today.get(Calendar.DAY_OF_MONTH)
        }

        binding.calendarView.date = CalendarTaskFilter.startOfDayMillis(
            selectedYear,
            selectedMonth,
            selectedDay
        )

        adapter = TaskAdapter(
            onToggleDone = { task -> viewModel.toggleTaskDone(task.id) },
            onItemClick = { task ->
                if (task.subtasks.isNotEmpty()) {
                    val action = CalendarFragmentDirections
                        .actionCalendarFragmentToGroupTaskDetailFragment(task.id)
                    findNavController().navigate(action)
                } else {
                    val action = CalendarFragmentDirections
                        .actionCalendarFragmentToTaskEditFragment(taskId = task.id)
                    findNavController().navigate(action)
                }
            },
            onDeleteClick = { task -> viewModel.deleteTask(task) }
        )

        binding.calendarTasksRecyclerView.layoutManager = LinearLayoutManager(requireContext())
        binding.calendarTasksRecyclerView.addItemDecoration(
            DividerItemDecoration(requireContext(), DividerItemDecoration.VERTICAL)
        )
        binding.calendarTasksRecyclerView.adapter = adapter

        binding.calendarView.setOnDateChangeListener { _, year, month, dayOfMonth ->
            selectedYear = year
            selectedMonth = month
            selectedDay = dayOfMonth
            refreshSelectedDayList()
        }

        // Open task creation pre-populated with the currently clicked calendar date
        binding.addForDateButton.setOnClickListener {
            val presetMillis = CalendarTaskFilter.defaultPresetMillisForDate(
                selectedYear,
                selectedMonth,
                selectedDay
            )
            val action = CalendarFragmentDirections.actionCalendarFragmentToTaskEditFragment(
                taskId = -1L,
                presetDateMillis = presetMillis
            )
            findNavController().navigate(action)
        }

        viewModel.tasks.observe(viewLifecycleOwner) { tasks ->
            latestTasks = tasks
            refreshSelectedDayList()
        }
    }

    private fun refreshSelectedDayList() {
        if (_binding == null) return
        val dayMillis = CalendarTaskFilter.startOfDayMillis(selectedYear, selectedMonth, selectedDay)
        binding.selectedDateHeaderText.text =
            DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(dayMillis))

        val prefs = TimeRangePreferences(requireContext())
        val matching = CalendarTaskFilter.tasksForDate(
            tasks = latestTasks,
            year = selectedYear,
            month = selectedMonth,
            dayOfMonth = selectedDay,
            resolveTriggerMillis = { task ->
                prefs.computeTriggerAtMillis(
                    dueAtMillis = task.dueAtMillis,
                    timeRange = task.timeRange,
                    createdAtMillis = task.createdAtMillis
                )
            }
        )
        adapter.submitList(matching)
        binding.calendarEmptyText.visibility = if (matching.isEmpty()) View.VISIBLE else View.GONE
    }

    override fun onResume() {
        super.onResume()
        if (::adapter.isInitialized) {
            adapter.notifyDataSetChanged()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_YEAR, selectedYear)
        outState.putInt(KEY_MONTH, selectedMonth)
        outState.putInt(KEY_DAY, selectedDay)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        private const val KEY_YEAR = "key_year"
        private const val KEY_MONTH = "key_month"
        private const val KEY_DAY = "key_day"
    }
}
