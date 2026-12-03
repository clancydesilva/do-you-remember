package com.example.doyouremember.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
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

// Interactive map screen supporting street addresses, Eircodes, multi-pin store searches, and tap-to-pin
class LocationPickerFragment : Fragment() {

    private var _binding: FragmentLocationPickerBinding? = null
    private val binding get() = _binding!!

    private var userLat: Double = 53.3498
    private var userLng: Double = -6.2603

    // Volatile because WebView's JavaBridge thread writes these while the main thread reads them
    @Volatile
    private var mapCenterLat: Double = 53.3498
    @Volatile
    private var mapCenterLng: Double = -6.2603
    private var hasLiveUserLocation: Boolean = false
    private var currentQuery: String = ""
    private var matchedPins: MutableList<LocationPin> = mutableListOf()
    private var mapLoaded: Boolean = false
    private var waitingForSettingsReturn: Boolean = false
    private var promptedBackgroundThisSession: Boolean = false

    private val foregroundLocationLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { permissions ->
            val granted = permissions[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                permissions[Manifest.permission.ACCESS_COARSE_LOCATION] == true
            if (granted) {
                fetchUserLocation()
                promptBackgroundLocationIfNeeded()
            } else {
                showRejectionConfirmationDialog()
            }
        }

    private val backgroundLocationLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { _ ->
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
            val summaryLabel = matchedPins.first().name.takeIf { it.isNotBlank() }
                ?: currentQuery.ifBlank { "Location" }
            savedState?.set(RESULT_LOCATION_QUERY, currentQuery.ifBlank { summaryLabel })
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

    // Configures the local Leaflet WebView with file/content access disabled and JS bridge wired
    @SuppressLint("SetJavaScriptEnabled")
    private fun setupInteractiveMap() {
        binding.locationMapWebView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
        }
        binding.locationMapWebView.addJavascriptInterface(MapTapBridge(), JS_BRIDGE_NAME)
        binding.locationMapWebView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: android.webkit.WebView?, url: String?) {
                if (_binding == null) return
                mapLoaded = true
                binding.locationMapWebView.evaluateJavascript(
                    "setCenter($userLat, $userLng, $hasLiveUserLocation);",
                    null
                )
                renderPinsOnMap()
            }
        }
        // Load bundled local Leaflet assets so no third-party JS CDN is executed
        binding.locationMapWebView.loadDataWithBaseURL(
            "file:///android_asset/leaflet/",
            buildLeafletHtml(),
            "text/html",
            "UTF-8",
            null
        )
    }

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

    private fun showRejectionConfirmationDialog() {
        if (!isAdded) return
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.dialog_location_rejected_title)
            .setMessage(R.string.dialog_location_rejected_message)
            .setCancelable(false)
            .setPositiveButton(R.string.action_enable_location) { _, _ ->
                if (shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION) ||
                    shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_COARSE_LOCATION)
                ) {
                    launchForegroundPermissionPrompt()
                } else {
                    openAppLocationSettings()
                }
            }
            .setNegativeButton(R.string.action_reject_location) { _, _ ->
                findNavController().navigateUp()
            }
            .show()
    }

    // Opens system App Settings only if an Activity can handle the implicit intent
    private fun openAppLocationSettings() {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", requireContext().packageName, null)
        )
        if (intent.resolveActivity(requireContext().packageManager) != null) {
            waitingForSettingsReturn = true
            runCatching { startActivity(intent) }.onFailure { error ->
                waitingForSettingsReturn = false
                Log.w(TAG, "Unable to open app location settings", error)
            }
        } else {
            Log.w(TAG, "No settings activity resolved for ACTION_APPLICATION_DETAILS_SETTINGS")
        }
    }

    // Prompts for background location at most once per picker session on Android 10+
    private fun promptBackgroundLocationIfNeeded() {
        if (promptedBackgroundThisSession) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val hasBackground = ContextCompat.checkSelfPermission(
                requireContext(),
                Manifest.permission.ACCESS_BACKGROUND_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasBackground) {
                promptedBackgroundThisSession = true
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
        client.lastLocation.addOnSuccessListener { loc ->
            if (loc != null) {
                updateUserCoordinates(loc.latitude, loc.longitude)
            }
        }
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
        if (!hasLiveUserLocation) {
            mapCenterLat = lat
            mapCenterLng = lng
        }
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
        binding.locationMatchStatusText.visibility = View.VISIBLE
        binding.locationMatchStatusText.text = getString(R.string.location_searching_status)

        lifecycleScope.launch {
            val results = LocationSearchHelper.searchMatchingLocations(
                context = requireContext(),
                rawQuery = query,
                centerLat = mapCenterLat,
                centerLng = mapCenterLng
            )
            if (_binding == null) return@launch
            matchedPins.clear()
            matchedPins.addAll(results)
            if (matchedPins.isEmpty()) {
                binding.locationMatchStatusText.text = getString(R.string.location_no_matches_found)
            } else {
                val preview = if (matchedPins.size == 1) {
                    matchedPins.first().name
                } else {
                    getString(R.string.location_matches_pinned_format, matchedPins.size)
                }
                binding.locationMatchStatusText.text = preview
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
                // Enforce the 10-pin geofence cap per task so all pins remain trackable and removable
                if (matchedPins.size >= MAX_PINS) {
                    binding.locationMatchStatusText.visibility = View.VISIBLE
                    binding.locationMatchStatusText.text = getString(
                        R.string.location_max_pins_reached,
                        MAX_PINS
                    )
                    return@runOnUiThread
                }
                val label = currentQuery.ifBlank { "Pin" }
                matchedPins.add(LocationPin(name = label, latitude = lat, longitude = lng))
                binding.locationMatchStatusText.visibility = View.VISIBLE
                binding.locationMatchStatusText.text = getString(
                    R.string.location_matches_pinned_format,
                    matchedPins.size
                )
                renderPinsOnMap()
            }
        }

        @JavascriptInterface
        fun onMapMoved(lat: Double, lng: Double) {
            mapCenterLat = lat
            mapCenterLng = lng
        }
    }

    private fun buildLeafletHtml(): String = """
        <!DOCTYPE html>
        <html>
        <head>
            <meta name="viewport" content="width=device-width, initial-scale=1.0">
            <link rel="stylesheet" href="leaflet.css" />
            <script src="leaflet.js"></script>
            <style>html, body, #map { height: 100%; margin: 0; padding: 0; }</style>
        </head>
        <body>
            <div id="map"></div>
            <script>
                var map = L.map('map').setView([53.3498, -6.2603], 13);
                L.tileLayer('https://server.arcgisonline.com/ArcGIS/rest/services/World_Street_Map/MapServer/tile/{z}/{y}/{x}', {
                    maxZoom: 19,
                    attribution: 'Tiles &copy; Esri &mdash; Source: Esri, HERE, Garmin, OpenStreetMap'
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
                        }).addTo(userLayer);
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
                        // Use a text node rather than raw HTML to prevent HTML/JS injection from remote place names
                        var popupNode = document.createElement('div');
                        popupNode.textContent = p.name || '';
                        var m = L.marker([p.lat, p.lng]).bindPopup(popupNode).addTo(layerGroup);
                        if (pins.length === 1) { m.openPopup(); }
                        L.circle([p.lat, p.lng], { radius: radiusMeters, color: '#3F51B5' }).addTo(layerGroup);
                        bounds.push([p.lat, p.lng]);
                    }
                    if (bounds.length > 0) {
                        map.fitBounds(bounds, { padding: [30, 30], maxZoom: 16 });
                    }
                }
                map.on('moveend', function() {
                    var c = map.getCenter();
                    if (window.AndroidMapBridge) {
                        window.AndroidMapBridge.onMapMoved(c.lat, c.lng);
                    }
                });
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
        // Release WebView and detach JS bridge to prevent Fragment/Activity leaks
        _binding?.locationMapWebView?.apply {
            removeJavascriptInterface(JS_BRIDGE_NAME)
            stopLoading()
            webViewClient = WebViewClient()
            loadUrl("about:blank")
            clearHistory()
            destroy()
        }
        mapLoaded = false
        super.onDestroyView()
        _binding = null
    }

    companion object {
        private const val TAG = "LocationPickerFragment"
        private const val JS_BRIDGE_NAME = "AndroidMapBridge"
        private const val MAX_PINS = 10
        const val RESULT_LOCATION_QUERY = "result_location_query"
        const val RESULT_LOCATION_PINS = "result_location_pins"
        const val RESULT_LOCATION_RADIUS = "result_location_radius"
    }
}
