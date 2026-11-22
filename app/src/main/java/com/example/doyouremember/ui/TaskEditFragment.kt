package com.example.doyouremember.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.navigation.fragment.navArgs
import com.example.doyouremember.R
import com.example.doyouremember.data.Recurrence
import com.example.doyouremember.data.TimeRange
import com.example.doyouremember.data.TimeRangePreferences
import com.example.doyouremember.databinding.FragmentTaskEditBinding
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Calendar
import java.util.Date

// Screen for creating or editing a task with optional date/time, time-range, recurrence, and persistence
class TaskEditFragment : Fragment() {

    private var _binding: FragmentTaskEditBinding? = null
    private val binding get() = _binding!!

    private val viewModel: TaskViewModel by activityViewModels()
    private val args: TaskEditFragmentArgs by navArgs()

    // Holds the currently selected optional timestamp in milliseconds
    private var selectedDueAtMillis: Long? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentTaskEditBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        // Populate radio button labels with the user's configured time windows
        bindTimeRangeWindowLabels()

        // Restore saved timestamp across screen rotations if present
        if (savedInstanceState != null && savedInstanceState.containsKey(KEY_DUE_MILLIS)) {
            selectedDueAtMillis = savedInstanceState.getLong(KEY_DUE_MILLIS)
            updateDateTimeLabel()
        } else if (args.taskId > 0L) {
            // Load existing task details when editing
            lifecycleScope.launch {
                val task = viewModel.getTaskById(args.taskId)
                if (task != null && _binding != null) {
                    binding.editTaskTitle.setText(task.title)
                    selectedDueAtMillis = task.dueAtMillis
                    updateDateTimeLabel()
                    selectTimeRangeRadio(task.timeRange)
                    selectRecurrenceRadio(task.recurrence)
                    binding.persistentNotificationCheckBox.isChecked = task.isPersistent
                }
            }
        }

        binding.pickDateButton.setOnClickListener { showDatePicker() }
        binding.pickTimeButton.setOnClickListener { showTimePicker() }
        binding.clearDateTimeButton.setOnClickListener {
            selectedDueAtMillis = null
            updateDateTimeLabel()
        }

        binding.saveTaskButton.setOnClickListener { saveAndReturn() }
        binding.cancelTaskButton.setOnClickListener { findNavController().navigateUp() }
    }

    // Displays configured start and end times next to Morning, Afternoon, Evening, and Night options
    private fun bindTimeRangeWindowLabels() {
        val prefs = TimeRangePreferences(requireContext())
        binding.radioRangeMorning.text =
            "${TimeRange.MORNING.displayName} (${prefs.formatBlockWindow(TimeRange.MORNING)})"
        binding.radioRangeAfternoon.text =
            "${TimeRange.AFTERNOON.displayName} (${prefs.formatBlockWindow(TimeRange.AFTERNOON)})"
        binding.radioRangeEvening.text =
            "${TimeRange.EVENING.displayName} (${prefs.formatBlockWindow(TimeRange.EVENING)})"
        binding.radioRangeNight.text =
            "${TimeRange.NIGHT.displayName} (${prefs.formatBlockWindow(TimeRange.NIGHT)})"
    }

    // Opens a DatePickerDialog preserving any previously chosen clock time
    private fun showDatePicker() {
        val calendar = Calendar.getInstance().apply {
            selectedDueAtMillis?.let { timeInMillis = it }
        }
        DatePickerDialog(
            requireContext(),
            { _, year, month, dayOfMonth ->
                calendar.set(Calendar.YEAR, year)
                calendar.set(Calendar.MONTH, month)
                calendar.set(Calendar.DAY_OF_MONTH, dayOfMonth)
                calendar.set(Calendar.SECOND, 0)
                selectedDueAtMillis = calendar.timeInMillis
                updateDateTimeLabel()
            },
            calendar.get(Calendar.YEAR),
            calendar.get(Calendar.MONTH),
            calendar.get(Calendar.DAY_OF_MONTH)
        ).show()
    }

    // Opens a TimePickerDialog preserving any previously chosen calendar date
    private fun showTimePicker() {
        val calendar = Calendar.getInstance().apply {
            selectedDueAtMillis?.let { timeInMillis = it }
        }
        TimePickerDialog(
            requireContext(),
            { _, hourOfDay, minute ->
                calendar.set(Calendar.HOUR_OF_DAY, hourOfDay)
                calendar.set(Calendar.MINUTE, minute)
                calendar.set(Calendar.SECOND, 0)
                selectedDueAtMillis = calendar.timeInMillis
                updateDateTimeLabel()
            },
            calendar.get(Calendar.HOUR_OF_DAY),
            calendar.get(Calendar.MINUTE),
            true
        ).show()
    }

    private fun updateDateTimeLabel() {
        val millis = selectedDueAtMillis
        binding.selectedDateTimeText.text = if (millis != null) {
            DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(millis))
        } else {
            getString(R.string.no_date_time_selected)
        }
    }

    // Validates the title, persists the task via ViewModel, and returns to the list
    private fun saveAndReturn() {
        val title = binding.editTaskTitle.text.toString().trim()
        if (title.isEmpty()) {
            binding.editTaskTitle.error = getString(R.string.error_title_required)
            return
        }
        viewModel.saveTask(
            existingId = args.taskId,
            rawTitle = title,
            dueAtMillis = selectedDueAtMillis,
            timeRange = readSelectedTimeRange(),
            recurrence = readSelectedRecurrence(),
            isPersistent = binding.persistentNotificationCheckBox.isChecked
        )
        findNavController().navigateUp()
    }

    private fun readSelectedTimeRange(): TimeRange = when (binding.timeRangeRadioGroup.checkedRadioButtonId) {
        R.id.radioRangeMorning -> TimeRange.MORNING
        R.id.radioRangeAfternoon -> TimeRange.AFTERNOON
        R.id.radioRangeEvening -> TimeRange.EVENING
        R.id.radioRangeNight -> TimeRange.NIGHT
        else -> TimeRange.NONE
    }

    private fun selectTimeRangeRadio(range: TimeRange) {
        val id = when (range) {
            TimeRange.MORNING -> R.id.radioRangeMorning
            TimeRange.AFTERNOON -> R.id.radioRangeAfternoon
            TimeRange.EVENING -> R.id.radioRangeEvening
            TimeRange.NIGHT -> R.id.radioRangeNight
            TimeRange.NONE -> R.id.radioRangeNone
        }
        binding.timeRangeRadioGroup.check(id)
    }

    private fun readSelectedRecurrence(): Recurrence = when (binding.recurrenceRadioGroup.checkedRadioButtonId) {
        R.id.radioRecurrenceDaily -> Recurrence.DAILY
        R.id.radioRecurrenceWeekly -> Recurrence.WEEKLY
        else -> Recurrence.NONE
    }

    private fun selectRecurrenceRadio(recurrence: Recurrence) {
        val id = when (recurrence) {
            Recurrence.DAILY -> R.id.radioRecurrenceDaily
            Recurrence.WEEKLY -> R.id.radioRecurrenceWeekly
            Recurrence.NONE -> R.id.radioRecurrenceNone
        }
        binding.recurrenceRadioGroup.check(id)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        selectedDueAtMillis?.let { outState.putLong(KEY_DUE_MILLIS, it) }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        private const val KEY_DUE_MILLIS = "key_due_millis"
    }
}
