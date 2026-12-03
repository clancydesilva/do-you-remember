package com.example.doyouremember.ui

import android.app.TimePickerDialog
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.Fragment
import com.example.doyouremember.R
import com.example.doyouremember.data.TimeRange
import com.example.doyouremember.data.TimeRangePreferences
import com.example.doyouremember.databinding.FragmentSettingsBinding

// Settings screen allowing users to define custom start and end times for each block of the day
class SettingsFragment : Fragment() {

    private var _binding: FragmentSettingsBinding? = null
    private val binding get() = _binding!!

    private lateinit var preferences: TimeRangePreferences

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentSettingsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        preferences = TimeRangePreferences(requireContext())
        refreshLabels()

        // Wire start and end time pickers for each of the four time-of-day blocks
        binding.morningStartButton.setOnClickListener { pickBlockTime(TimeRange.MORNING, isStart = true) }
        binding.morningEndButton.setOnClickListener { pickBlockTime(TimeRange.MORNING, isStart = false) }

        binding.afternoonStartButton.setOnClickListener { pickBlockTime(TimeRange.AFTERNOON, isStart = true) }
        binding.afternoonEndButton.setOnClickListener { pickBlockTime(TimeRange.AFTERNOON, isStart = false) }

        binding.eveningStartButton.setOnClickListener { pickBlockTime(TimeRange.EVENING, isStart = true) }
        binding.eveningEndButton.setOnClickListener { pickBlockTime(TimeRange.EVENING, isStart = false) }

        binding.nightStartButton.setOnClickListener { pickBlockTime(TimeRange.NIGHT, isStart = true) }
        binding.nightEndButton.setOnClickListener { pickBlockTime(TimeRange.NIGHT, isStart = false) }

        binding.resetDefaultsButton.setOnClickListener {
            preferences.resetToDefaults()
            refreshLabels()
        }
    }

    // Launches a 24-hour TimePickerDialog and saves the updated minute offset to SharedPreferences
    private fun pickBlockTime(range: TimeRange, isStart: Boolean) {
        val currentMinutes = if (isStart) {
            preferences.getStartMinutes(range)
        } else {
            preferences.getEndMinutes(range)
        }
        val initialHour = currentMinutes / 60
        val initialMinute = currentMinutes % 60

        TimePickerDialog(
            requireContext(),
            { _, hourOfDay, minute ->
                val updatedMinutes = hourOfDay * 60 + minute
                val otherMinutes = if (isStart) {
                    preferences.getEndMinutes(range)
                } else {
                    preferences.getStartMinutes(range)
                }
                // Reject zero-length blocks where start and end are identical
                if (updatedMinutes == otherMinutes) {
                    Toast.makeText(
                        requireContext(),
                        R.string.error_time_block_same_start_end,
                        Toast.LENGTH_SHORT
                    ).show()
                    return@TimePickerDialog
                }
                if (isStart) {
                    preferences.setStartMinutes(range, updatedMinutes)
                } else {
                    preferences.setEndMinutes(range, updatedMinutes)
                }
                refreshLabels()
            },
            initialHour,
            initialMinute,
            true
        ).show()
    }

    // Updates the displayed time window labels for all four blocks
    private fun refreshLabels() {
        binding.morningSummaryText.text = getString(
            R.string.settings_block_summary_format,
            TimeRange.MORNING.displayName,
            preferences.formatBlockWindow(TimeRange.MORNING)
        )
        binding.afternoonSummaryText.text = getString(
            R.string.settings_block_summary_format,
            TimeRange.AFTERNOON.displayName,
            preferences.formatBlockWindow(TimeRange.AFTERNOON)
        )
        binding.eveningSummaryText.text = getString(
            R.string.settings_block_summary_format,
            TimeRange.EVENING.displayName,
            preferences.formatBlockWindow(TimeRange.EVENING)
        )
        binding.nightSummaryText.text = getString(
            R.string.settings_block_summary_format,
            TimeRange.NIGHT.displayName,
            preferences.formatBlockWindow(TimeRange.NIGHT)
        )
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
