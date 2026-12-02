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
import com.example.doyouremember.data.Task
import com.example.doyouremember.data.TimeRange
import com.example.doyouremember.data.TimeRangePreferences
import com.example.doyouremember.databinding.FragmentTaskEditBinding
import com.example.doyouremember.location.LocationReminderManager
import com.example.doyouremember.notifications.ReminderNotificationHelper
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Calendar
import java.util.Date

// Screen for creating or editing a single or grouped task with subtasks, date/time, location, and alert mode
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
    private var loadedExistingTask: Boolean = false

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

        if (savedInstanceState != null) {
            if (savedInstanceState.containsKey(KEY_DUE_MILLIS)) {
                selectedDueAtMillis = savedInstanceState.getLong(KEY_DUE_MILLIS)
            }
            selectedLocationQuery = savedInstanceState.getString(KEY_LOC_QUERY)
            selectedLocationPinsSerialized = savedInstanceState.getString(KEY_LOC_PINS, "")
            selectedLocationRadiusMeters = savedInstanceState.getInt(KEY_LOC_RADIUS, 250)
            draftSubtasks = Subtask.deserializeList(
                savedInstanceState.getString(KEY_SUBTASKS, "")
            ).toMutableList()
            loadedExistingTask = savedInstanceState.getBoolean(KEY_LOADED_EXISTING, false)
            updateDateTimeLabel()
            updateLocationLabel()
            updateSubtasksDraftLabel()
        } else if (args.taskId > 0L && !loadedExistingTask) {
            loadedExistingTask = true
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
                    selectTimeRangeRadio(task.timeRange)
                    selectRecurrenceRadio(task.recurrence)
                    selectAlertModeRadio(task.alertMode)
                    binding.persistentNotificationCheckBox.isChecked = task.isPersistent
                }
            }
        }

        // Observe pinned locations returned from LocationPickerFragment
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

        // Subtask draft controls for building grouped tasks such as a Shopping List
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

        binding.simulateProximityPingButton.setOnClickListener { simulateProximityPing() }
        binding.saveTaskButton.setOnClickListener { saveAndReturn() }
        binding.cancelTaskButton.setOnClickListener { findNavController().navigateUp() }
    }

    // Simulates being at a pinned coordinate so LocationReminderManager triggers the exact arrival alert
    private fun simulateProximityPing() {
        val currentPins = LocationPin.deserializeList(selectedLocationPinsSerialized)
        val activePins = currentPins.ifEmpty {
            listOf(LocationPin(name = selectedLocationQuery ?: "Simulated Pin", latitude = 53.3498, longitude = -6.2603))
        }
        val targetPin = activePins.first()
        val taskId = if (args.taskId > 0L) args.taskId else SIMULATED_PING_TASK_ID
        val title = binding.editTaskTitle.text.toString().trim().ifEmpty { "Proximity Test Task" }

        // Clear any existing notification with this ID first so repeated taps re-trigger full vibration
        ReminderNotificationHelper.cancelNotification(requireContext(), taskId)

        val simulatedTask = Task(
            id = taskId,
            title = title,
            isPersistent = args.taskId > 0L && binding.persistentNotificationCheckBox.isChecked,
            locationQuery = selectedLocationQuery ?: targetPin.name,
            locationPinsSerialized = LocationPin.serializeList(activePins),
            locationRadiusMeters = selectedLocationRadiusMeters,
            alertModeName = readSelectedAlertMode().name
        )

        LocationReminderManager.checkAndNotifyIfInsideRadius(
            context = requireContext(),
            task = simulatedTask,
            userLat = targetPin.latitude,
            userLng = targetPin.longitude
        )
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
        binding.draftSubtasksListText.text = if (draftSubtasks.isEmpty()) {
            getString(R.string.no_subtasks_added)
        } else {
            draftSubtasks.mapIndexed { index, item ->
                "${index + 1}. ${item.state.symbol} ${item.title}"
            }.joinToString("\n")
        }
    }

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

    private fun updateLocationLabel() {
        val pins = LocationPin.deserializeList(selectedLocationPinsSerialized)
        binding.selectedLocationText.text = if (pins.isNotEmpty()) {
            val label = selectedLocationQuery?.takeIf { it.isNotBlank() } ?: pins.first().name
            getString(
                R.string.location_selected_summary_format,
                label,
                pins.size,
                selectedLocationRadiusMeters
            )
        } else {
            getString(R.string.no_location_selected)
        }
    }

    private fun saveAndReturn() {
        val title = binding.editTaskTitle.text.toString().trim()
        if (title.isEmpty()) {
            binding.editTaskTitle.error = getString(R.string.error_title_required)
            return
        }
        // Also capture any typed subtask text that the user hadn't pressed "Add Item" on yet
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

    private fun readSelectedAlertMode(): AlertMode = when (binding.alertModeRadioGroup.checkedRadioButtonId) {
        R.id.radioAlertVibrateMultiple -> AlertMode.VIBRATE_MULTIPLE
        R.id.radioAlertSound -> AlertMode.SOUND
        R.id.radioAlertSoundAndVibrate -> AlertMode.SOUND_AND_VIBRATE
        else -> AlertMode.DEFAULT
    }

    private fun selectAlertModeRadio(mode: AlertMode) {
        val id = when (mode) {
            AlertMode.VIBRATE_MULTIPLE -> R.id.radioAlertVibrateMultiple
            AlertMode.SOUND -> R.id.radioAlertSound
            AlertMode.SOUND_AND_VIBRATE -> R.id.radioAlertSoundAndVibrate
            AlertMode.DEFAULT -> R.id.radioAlertDefault
        }
        binding.alertModeRadioGroup.check(id)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        selectedDueAtMillis?.let { outState.putLong(KEY_DUE_MILLIS, it) }
        outState.putString(KEY_LOC_QUERY, selectedLocationQuery)
        outState.putString(KEY_LOC_PINS, selectedLocationPinsSerialized)
        outState.putInt(KEY_LOC_RADIUS, selectedLocationRadiusMeters)
        outState.putString(KEY_SUBTASKS, Subtask.serializeList(draftSubtasks))
        outState.putBoolean(KEY_LOADED_EXISTING, loadedExistingTask)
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
        private const val KEY_LOADED_EXISTING = "key_loaded_existing"
        private const val SIMULATED_PING_TASK_ID = 999_999L
    }
}
