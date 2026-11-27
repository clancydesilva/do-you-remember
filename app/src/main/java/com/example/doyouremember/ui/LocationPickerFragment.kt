package com.example.doyouremember.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.webkit.JavascriptInterface
import android.webkit.WebViewClient
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.example.doyouremember.R
import com.example.doyouremember.data.LocationPin
import com.example.doyouremember.databinding.FragmentLocationPickerBinding
import com.example.doyouremember.location.LocationSearchHelper
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

// Interactive map screen that requests location tracking permissions, searches places, and pins all matches
class LocationPickerFragment : Fragment() {

    private var _binding: FragmentLocationPickerBinding? = null
    private val binding get() = _binding!!

    private var userLat: Double = 53.3498
    private var userLng: Double = -6.2603
    private var hasLiveUserLocation: Boolean = false
    private var currentQuery: String = ""
    private var matchedPins: MutableList<LocationPin> = mutableListOf()
    private var mapLoaded: Boolean = false
    private var waitingForSettingsReturn: Boolean = false

    // Step 1 permission launcher: foreground fine and coarse location
    private val foregroundLocationLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { permissions ->
            val granted = permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                permissions[Manifest.permission.ACCESS_COARSE_LOCATION] == true
            if (granted) {
                fetchUserLocation()
                promptBackgroundLocationIfNeeded()
            } else {
                // User denied permission: show final confirmation to enable or return to Task Details
                showRejectionConfirmationDialog()
            }
        }

    // Step 2 permission launcher: background location ("Allow all the time") for proximity tracking
    private val backgroundLocationLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { _ ->
            // Foreground location is already granted; user may choose "Allow all the time" or "While using app"
        }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentLocationPickerBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        setupInteractiveMap()
        requestLocationPermissionsIfNeeded()

        binding.locationSearchButton.setOnClickListener { performSearch() }
        binding.locationSearchEditText.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                performSearch()
                true
            } else {
                false
            }
        }

        binding.radiusRadioGroup.setOnCheckedChangeListener { _, _ ->
            renderPinsOnMap()
        }

        binding.confirmLocationButton.setOnClickListener {
            if (matchedPins.isEmpty()) {
                binding.locationSearchEditText.error = getString(R.string.error_no_pins_selected)
                return@setOnClickListener
            }
            val savedState = findNavController().previousBackStackEntry?.savedStateHandle
            savedState?.set(RESULT_LOCATION_QUERY, currentQuery.ifBlank { matchedPins.first().name })
            savedState?.set(RESULT_LOCATION_PINS, LocationPin.serializeList(matchedPins))
            savedState?.set(RESULT_LOCATION_RADIUS, readSelectedRadiusMeters())
            findNavController().navigateUp()
        }

        binding.cancelLocationButton.setOnClickListener {
            findNavController().navigateUp()
        }
    }

    override fun onResume() {
        super.onResume()
        // If returning from the system App Settings screen, re-verify whether permission was granted
        if (waitingForSettingsReturn) {
            waitingForSettingsReturn = false
            if (hasLocationPermission()) {
                fetchUserLocation()
                promptBackgroundLocationIfNeeded()
            } else {
                showRejectionConfirmationDialog()
            }
        }
    }

    private fun hasLocationPermission(): Boolean {
        val hasFine = ContextCompat.checkSelfPermission(
            requireContext(),
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(
            requireContext(),
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return hasFine || hasCoarse
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupInteractiveMap() {
        binding.locationMapWebView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
        }
        binding.locationMapWebView.addJavascriptInterface(MapTapBridge(), "AndroidMapBridge")
        binding.locationMapWebView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: android.webkit.WebView?, url: String?) {
                mapLoaded = true
                binding.locationMapWebView.evaluateJavascript(
                    "setCenter($userLat, $userLng, $hasLiveUserLocation);",
                    null
                )
                renderPinsOnMap()
            }
        }
        binding.locationMapWebView.loadDataWithBaseURL(
            "https://arcgisonline.com",
            buildLeafletHtml(),
            "text/html",
            "UTF-8",
            null
        )
    }

    // Requests foreground location permission, or confirms rejection if declined
    private fun requestLocationPermissionsIfNeeded() {
        if (hasLocationPermission()) {
            fetchUserLocation()
            promptBackgroundLocationIfNeeded()
        } else {
            AlertDialog.Builder(requireContext())
                .setTitle(R.string.dialog_location_permission_title)
                .setMessage(R.string.dialog_location_permission_message)
                .setCancelable(false)
                .setPositiveButton(R.string.action_allow_location) { _, _ ->
                    launchForegroundPermissionPrompt()
                }
                .setNegativeButton(R.string.action_cancel) { _, _ ->
                    showRejectionConfirmationDialog()
                }
                .show()
        }
    }

    private fun launchForegroundPermissionPrompt() {
        foregroundLocationLauncher.launch(
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
        )
    }

    // Warns the user that location reminders require permission; "Reject" returns to TaskEditFragment
    private fun showRejectionConfirmationDialog() {
        if (!isAdded) return
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.dialog_location_rejected_title)
            .setMessage(R.string.dialog_location_rejected_message)
            .setCancelable(false)
            .setPositiveButton(R.string.action_enable_location) { _, _ ->
                // If Android permits showing the runtime prompt, launch it; otherwise open App Settings
                if (shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION) ||
                    shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_COARSE_LOCATION)
                ) {
                    launchForegroundPermissionPrompt()
                } else {
                    openAppLocationSettings()
                }
            }
            .setNegativeButton(R.string.action_reject_location) { _, _ ->
                // Final rejection: kick user back out to the normal Task Details creation screen
                findNavController().navigateUp()
            }
            .show()
    }

    private fun openAppLocationSettings() {
        waitingForSettingsReturn = true
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", requireContext().packageName, null)
        )
        startActivity(intent)
    }

    // On Android 10+ (API 29+), asks the user to grant background location so tracking works when app is closed
    private fun promptBackgroundLocationIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val hasBackground = ContextCompat.checkSelfPermission(
                requireContext(),
                Manifest.permission.ACCESS_BACKGROUND_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasBackground) {
                AlertDialog.Builder(requireContext())
                    .setTitle(R.string.dialog_bg_location_title)
                    .setMessage(R.string.dialog_bg_location_message)
                    .setPositiveButton(R.string.action_allow_location) { _, _ ->
                        backgroundLocationLauncher.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                    }
                    .setNegativeButton(R.string.action_cancel, null)
                    .show()
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun fetchUserLocation() {
        if (!hasLocationPermission()) return

        val client = LocationServices.getFusedLocationProviderClient(requireContext())
        // 1. Immediate cached fix if available
        client.lastLocation.addOnSuccessListener { loc ->
            if (loc != null) {
                updateUserCoordinates(loc.latitude, loc.longitude)
            }
        }
        // 2. Single one-shot high-accuracy GPS fix only while the Map Picker screen is open
        client.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null)
            .addOnSuccessListener { loc ->
                if (loc != null) {
                    updateUserCoordinates(loc.latitude, loc.longitude)
                }
            }
    }

    private fun updateUserCoordinates(lat: Double, lng: Double) {
        if (_binding == null) return
        userLat = lat
        userLng = lng
        hasLiveUserLocation = true
        if (mapLoaded) {
            binding.locationMapWebView.evaluateJavascript(
                "setCenter($userLat, $userLng, true);",
                null
            )
        }
    }

    private fun performSearch() {
        val query = binding.locationSearchEditText.text.toString().trim()
        if (query.isEmpty()) return
        currentQuery = query
        binding.locationMatchStatusText.text = getString(R.string.location_searching_status)

        lifecycleScope.launch {
            val results = LocationSearchHelper.searchMatchingLocations(
                context = requireContext(),
                rawQuery = query,
                centerLat = userLat,
                centerLng = userLng
            )
            if (_binding == null) return@launch
            matchedPins.clear()
            matchedPins.addAll(results)
            if (matchedPins.isEmpty()) {
                binding.locationMatchStatusText.text = getString(R.string.location_no_matches_found)
            } else {
                binding.locationMatchStatusText.text = getString(
                    R.string.location_matches_pinned_format,
                    matchedPins.size,
                    query
                )
            }
            renderPinsOnMap()
        }
    }

    private fun renderPinsOnMap() {
        if (!mapLoaded || _binding == null) return
        val radius = readSelectedRadiusMeters()
        val array = JSONArray()
        for (pin in matchedPins) {
            array.put(
                JSONObject().apply {
                    put("name", pin.name)
                    put("lat", pin.latitude)
                    put("lng", pin.longitude)
                }
            )
        }
        binding.locationMapWebView.evaluateJavascript(
            "renderPins(${array}, $radius);",
            null
        )
    }

    private fun readSelectedRadiusMeters(): Int = when (binding.radiusRadioGroup.checkedRadioButtonId) {
        R.id.radioRadius100 -> 100
        R.id.radioRadius500 -> 500
        else -> 250
    }

    inner class MapTapBridge {
        @JavascriptInterface
        fun onMapTapped(lat: Double, lng: Double) {
            activity?.runOnUiThread {
                if (_binding == null) return@runOnUiThread
                val label = currentQuery.ifBlank { "Pinned Location" }
                matchedPins.add(LocationPin(name = label, latitude = lat, longitude = lng))
                binding.locationMatchStatusText.text = getString(
                    R.string.location_matches_pinned_format,
                    matchedPins.size,
                    label
                )
                renderPinsOnMap()
            }
        }
    }

    private fun buildLeafletHtml(): String = """
        <!DOCTYPE html>
        <html>
        <head>
            <meta name="viewport" content="width=device-width, initial-scale=1.0">
            <link rel="stylesheet" href="https://unpkg.com/leaflet@1.9.4/dist/leaflet.css" />
            <script src="https://unpkg.com/leaflet@1.9.4/dist/leaflet.js"></script>
            <style>html, body, #map { height: 100%; margin: 0; padding: 0; }</style>
        </head>
        <body>
            <div id="map"></div>
            <script>
                var map = L.map('map').setView([53.3498, -6.2603], 13);
                L.tileLayer('https://server.arcgisonline.com/ArcGIS/rest/services/World_Street_Map/MapServer/tile/{z}/{y}/{x}', {
                    maxZoom: 19,
                    attribution: 'Esri'
                }).addTo(map);
                var userLayer = L.layerGroup().addTo(map);
                var layerGroup = L.layerGroup().addTo(map);
                function setCenter(lat, lng, showUserDot) {
                    userLayer.clearLayers();
                    if (showUserDot) {
                        L.circleMarker([lat, lng], {
                            radius: 8,
                            color: '#FFFFFF',
                            weight: 2,
                            fillColor: '#1976D2',
                            fillOpacity: 1.0
                        }).bindPopup('Your Current Location').addTo(userLayer);
                    }
                    if (layerGroup.getLayers().length === 0) {
                        map.setView([lat, lng], 14);
                    }
                }
                function renderPins(pins, radiusMeters) {
                    layerGroup.clearLayers();
                    if (!pins || pins.length === 0) return;
                    var bounds = [];
                    for (var i = 0; i < pins.length; i++) {
                        var p = pins[i];
                        L.marker([p.lat, p.lng]).bindPopup(p.name).addTo(layerGroup);
                        L.circle([p.lat, p.lng], { radius: radiusMeters, color: '#3F51B5' }).addTo(layerGroup);
                        bounds.push([p.lat, p.lng]);
                    }
                    if (bounds.length > 0) {
                        map.fitBounds(bounds, { padding: [30, 30], maxZoom: 15 });
                    }
                }
                map.on('click', function(e) {
                    if (window.AndroidMapBridge) {
                        window.AndroidMapBridge.onMapTapped(e.latlng.lat, e.latlng.lng);
                    }
                });
            </script>
        </body>
        </html>
    """.trimIndent()

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        const val RESULT_LOCATION_QUERY = "result_location_query"
        const val RESULT_LOCATION_PINS = "result_location_pins"
        const val RESULT_LOCATION_RADIUS = "result_location_radius"
    }
}
