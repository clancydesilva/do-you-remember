package com.example.doyouremember.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.navigation.fragment.navArgs
import com.example.doyouremember.R
import com.example.doyouremember.data.AlertMode
import com.example.doyouremember.data.LocationPin
import com.example.doyouremember.data.Recurrence
import com.example.doyouremember.data.Subtask
import com.example.doyouremember.data.TimeRange
import com.example.doyouremember.data.TimeRangePreferences
import com.example.doyouremember.databinding.FragmentTaskEditBinding
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Calendar
import java.util.Date

// Compact, uncluttered screen for creating or editing single or grouped tasks
class TaskEditFragment : Fragment() {

    private var _binding: FragmentTaskEditBinding? = null
    private val binding get() = _binding!!

    private val viewModel: TaskViewModel by activityViewModels()
    private val args: TaskEditFragmentArgs by navArgs()

    private var selectedDueAtMillis: Long? = null
    private var selectedLocationQuery: String? = null
    private var selectedLocationPinsSerialized: String = ""
    private var selectedLocationRadiusMeters: Int = 250
    private var draftSubtasks: MutableList<Subtask> = mutableListOf()
    private var initializedDefaults: Boolean = false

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

        bindTimeRangeWindowLabels()

        if (savedInstanceState != null && !initializedDefaults) {
            if (savedInstanceState.containsKey(KEY_DUE_MILLIS)) {
                selectedDueAtMillis = savedInstanceState.getLong(KEY_DUE_MILLIS)
            }
            selectedLocationQuery = savedInstanceState.getString(KEY_LOC_QUERY)
            selectedLocationPinsSerialized = savedInstanceState.getString(KEY_LOC_PINS, "")
            selectedLocationRadiusMeters = savedInstanceState.getInt(KEY_LOC_RADIUS, 250)
            draftSubtasks = Subtask.deserializeList(
                savedInstanceState.getString(KEY_SUBTASKS, "")
            ).toMutableList()
            initializedDefaults = savedInstanceState.getBoolean(KEY_INITIALIZED, false)
        }

        if (!initializedDefaults) {
            initializedDefaults = true
            if (args.taskId > 0L) {
                lifecycleScope.launch {
                    val task = viewModel.getTaskById(args.taskId)
                    if (task != null && _binding != null) {
                        binding.editTaskTitle.setText(task.title)
                        selectedDueAtMillis = task.dueAtMillis
                        selectedLocationQuery = task.locationQuery
                        selectedLocationPinsSerialized = task.locationPinsSerialized
                        selectedLocationRadiusMeters = task.locationRadiusMeters
                        draftSubtasks = task.subtasks.toMutableList()
                        updateDateTimeLabel()
                        updateLocationLabel()
                        updateSubtasksDraftLabel()
                        selectTimeRangeChip(task.timeRange)
                        selectRecurrenceChip(task.recurrence)
                        selectAlertModeChip(task.alertMode)
                        binding.persistentNotificationCheckBox.isChecked = task.isPersistent
                    }
                }
            } else if (args.presetDateMillis > 0L) {
                // Pre-populate chosen calendar day when opened from the Calendar tab
                selectedDueAtMillis = args.presetDateMillis
            }
        }

        // Always refresh labels on view creation (including when returning from LocationPickerFragment)
        updateDateTimeLabel()
        updateLocationLabel()
        updateSubtasksDraftLabel()

        val savedStateHandle = findNavController().currentBackStackEntry?.savedStateHandle
        savedStateHandle?.getLiveData<String>(LocationPickerFragment.RESULT_LOCATION_PINS)
            ?.observe(viewLifecycleOwner) { pinsSerialized ->
                if (!pinsSerialized.isNullOrBlank()) {
                    selectedLocationPinsSerialized = pinsSerialized
                    selectedLocationQuery =
                        savedStateHandle.get<String>(LocationPickerFragment.RESULT_LOCATION_QUERY)
                    selectedLocationRadiusMeters =
                        savedStateHandle.get<Int>(LocationPickerFragment.RESULT_LOCATION_RADIUS) ?: 250
                    updateLocationLabel()
                }
            }

        binding.addSubtaskDraftButton.setOnClickListener { appendDraftSubtask() }
        binding.newSubtaskInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                appendDraftSubtask()
                true
            } else {
                false
            }
        }
        binding.clearSubtasksDraftButton.setOnClickListener {
            draftSubtasks.clear()
            updateSubtasksDraftLabel()
        }

        binding.pickDateButton.setOnClickListener { showDatePicker() }
        binding.pickTimeButton.setOnClickListener { showTimePicker() }
        binding.clearDateTimeButton.setOnClickListener {
            selectedDueAtMillis = null
            updateDateTimeLabel()
        }

        binding.pickLocationButton.setOnClickListener {
            val action = TaskEditFragmentDirections.actionTaskEditFragmentToLocationPickerFragment()
            findNavController().navigate(action)
        }
        binding.clearLocationButton.setOnClickListener {
            selectedLocationQuery = null
            selectedLocationPinsSerialized = ""
            savedStateHandle?.remove<String>(LocationPickerFragment.RESULT_LOCATION_PINS)
            updateLocationLabel()
        }

        binding.saveTaskButton.setOnClickListener { saveAndReturn() }
        binding.cancelTaskButton.setOnClickListener { findNavController().navigateUp() }
    }

    private fun appendDraftSubtask() {
        val itemTitle = binding.newSubtaskInput.text.toString().trim()
        if (itemTitle.isNotEmpty()) {
            draftSubtasks.add(Subtask(title = itemTitle))
            binding.newSubtaskInput.text?.clear()
            updateSubtasksDraftLabel()
        }
    }

    private fun updateSubtasksDraftLabel() {
        if (draftSubtasks.isEmpty()) {
            binding.draftSubtasksListText.visibility = View.GONE
            binding.clearSubtasksDraftButton.visibility = View.GONE
        } else {
            binding.draftSubtasksListText.text = draftSubtasks.joinToString("\n") { "- ${it.title}" }
            binding.draftSubtasksListText.visibility = View.VISIBLE
            binding.clearSubtasksDraftButton.visibility = View.VISIBLE
        }
    }

    private fun bindTimeRangeWindowLabels() {
        val prefs = TimeRangePreferences(requireContext())
        binding.chipRangeMorning.text = getString(
            R.string.summary_time_block_format,
            TimeRange.MORNING.displayName,
            prefs.formatBlockWindow(TimeRange.MORNING)
        )
        binding.chipRangeAfternoon.text = getString(
            R.string.summary_time_block_format,
            TimeRange.AFTERNOON.displayName,
            prefs.formatBlockWindow(TimeRange.AFTERNOON)
        )
        binding.chipRangeEvening.text = getString(
            R.string.summary_time_block_format,
            TimeRange.EVENING.displayName,
            prefs.formatBlockWindow(TimeRange.EVENING)
        )
        binding.chipRangeNight.text = getString(
            R.string.summary_time_block_format,
            TimeRange.NIGHT.displayName,
            prefs.formatBlockWindow(TimeRange.NIGHT)
        )
    }

    private fun showDatePicker() {
        val hadExistingDue = selectedDueAtMillis != null
        val calendar = Calendar.getInstance().apply {
            selectedDueAtMillis?.let { timeInMillis = it }
        }
        DatePickerDialog(
            requireContext(),
            { _, year, month, dayOfMonth ->
                calendar.set(Calendar.YEAR, year)
                calendar.set(Calendar.MONTH, month)
                calendar.set(Calendar.DAY_OF_MONTH, dayOfMonth)
                // Default new date-only selections to 09:00 instead of inheriting the current wall-clock minute
                if (!hadExistingDue) {
                    calendar.set(Calendar.HOUR_OF_DAY, 9)
                    calendar.set(Calendar.MINUTE, 0)
                }
                calendar.set(Calendar.SECOND, 0)
                calendar.set(Calendar.MILLISECOND, 0)
                selectedDueAtMillis = calendar.timeInMillis
                updateDateTimeLabel()
            },
            calendar.get(Calendar.YEAR),
            calendar.get(Calendar.MONTH),
            calendar.get(Calendar.DAY_OF_MONTH)
        ).show()
    }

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
                calendar.set(Calendar.MILLISECOND, 0)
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
        if (millis != null) {
            binding.selectedDateTimeText.text =
                DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(millis))
            binding.clearDateTimeButton.visibility = View.VISIBLE
        } else {
            binding.selectedDateTimeText.text = getString(R.string.no_date_time_selected)
            binding.clearDateTimeButton.visibility = View.GONE
        }
    }

    private fun updateLocationLabel() {
        val pins = LocationPin.deserializeList(selectedLocationPinsSerialized)
        if (pins.isNotEmpty()) {
            val label = selectedLocationQuery?.takeIf { it.isNotBlank() } ?: pins.first().name
            binding.selectedLocationText.text = getString(
                R.string.location_selected_summary_format,
                label,
                pins.size,
                selectedLocationRadiusMeters
            )
            binding.clearLocationButton.visibility = View.VISIBLE
        } else {
            binding.selectedLocationText.text = getString(R.string.no_location_selected)
            binding.clearLocationButton.visibility = View.GONE
        }
    }

    private fun saveAndReturn() {
        val title = binding.editTaskTitle.text.toString().trim()
        if (title.isEmpty()) {
            binding.editTaskTitle.error = getString(R.string.error_title_required)
            return
        }
        val pendingSubtask = binding.newSubtaskInput.text.toString().trim()
        if (pendingSubtask.isNotEmpty()) {
            draftSubtasks.add(Subtask(title = pendingSubtask))
        }
        viewModel.saveTask(
            existingId = args.taskId,
            rawTitle = title,
            dueAtMillis = selectedDueAtMillis,
            timeRange = readSelectedTimeRange(),
            recurrence = readSelectedRecurrence(),
            isPersistent = binding.persistentNotificationCheckBox.isChecked,
            locationQuery = selectedLocationQuery,
            locationPinsSerialized = selectedLocationPinsSerialized,
            locationRadiusMeters = selectedLocationRadiusMeters,
            alertMode = readSelectedAlertMode(),
            subtasksSerialized = Subtask.serializeList(draftSubtasks)
        )
        findNavController().navigateUp()
    }

    private fun readSelectedTimeRange(): TimeRange = when (binding.timeRangeChipGroup.checkedChipId) {
        R.id.chipRangeMorning -> TimeRange.MORNING
        R.id.chipRangeAfternoon -> TimeRange.AFTERNOON
        R.id.chipRangeEvening -> TimeRange.EVENING
        R.id.chipRangeNight -> TimeRange.NIGHT
        else -> TimeRange.NONE
    }

    private fun selectTimeRangeChip(range: TimeRange) {
        val id = when (range) {
            TimeRange.MORNING -> R.id.chipRangeMorning
            TimeRange.AFTERNOON -> R.id.chipRangeAfternoon
            TimeRange.EVENING -> R.id.chipRangeEvening
            TimeRange.NIGHT -> R.id.chipRangeNight
            TimeRange.NONE -> R.id.chipRangeNone
        }
        binding.timeRangeChipGroup.check(id)
    }

    private fun readSelectedRecurrence(): Recurrence = when (binding.recurrenceChipGroup.checkedChipId) {
        R.id.chipRecurrenceDaily -> Recurrence.DAILY
        R.id.chipRecurrenceWeekly -> Recurrence.WEEKLY
        else -> Recurrence.NONE
    }

    private fun selectRecurrenceChip(recurrence: Recurrence) {
        val id = when (recurrence) {
            Recurrence.DAILY -> R.id.chipRecurrenceDaily
            Recurrence.WEEKLY -> R.id.chipRecurrenceWeekly
            Recurrence.NONE -> R.id.chipRecurrenceNone
        }
        binding.recurrenceChipGroup.check(id)
    }

    private fun readSelectedAlertMode(): AlertMode = when (binding.alertModeChipGroup.checkedChipId) {
        R.id.chipAlertVibrateMultiple -> AlertMode.VIBRATE_MULTIPLE
        R.id.chipAlertSound -> AlertMode.SOUND
        R.id.chipAlertSoundAndVibrate -> AlertMode.SOUND_AND_VIBRATE
        else -> AlertMode.DEFAULT
    }

    private fun selectAlertModeChip(mode: AlertMode) {
        val id = when (mode) {
            AlertMode.VIBRATE_MULTIPLE -> R.id.chipAlertVibrateMultiple
            AlertMode.SOUND -> R.id.chipAlertSound
            AlertMode.SOUND_AND_VIBRATE -> R.id.chipAlertSoundAndVibrate
            AlertMode.DEFAULT -> R.id.chipAlertDefault
        }
        binding.alertModeChipGroup.check(id)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        selectedDueAtMillis?.let { outState.putLong(KEY_DUE_MILLIS, it) }
        outState.putString(KEY_LOC_QUERY, selectedLocationQuery)
        outState.putString(KEY_LOC_PINS, selectedLocationPinsSerialized)
        outState.putInt(KEY_LOC_RADIUS, selectedLocationRadiusMeters)
        outState.putString(KEY_SUBTASKS, Subtask.serializeList(draftSubtasks))
        outState.putBoolean(KEY_INITIALIZED, initializedDefaults)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        private const val KEY_DUE_MILLIS = "key_due_millis"
        private const val KEY_LOC_QUERY = "key_loc_query"
        private const val KEY_LOC_PINS = "key_loc_pins"
        private const val KEY_LOC_RADIUS = "key_loc_radius"
        private const val KEY_SUBTASKS = "key_subtasks"
        private const val KEY_INITIALIZED = "key_initialized"
    }
}
