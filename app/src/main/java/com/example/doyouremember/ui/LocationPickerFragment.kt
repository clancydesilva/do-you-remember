package com.example.doyouremember.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.webkit.JavascriptInterface
import android.webkit.WebViewClient
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.example.doyouremember.R
import com.example.doyouremember.data.LocationPin
import com.example.doyouremember.databinding.FragmentLocationPickerBinding
import com.example.doyouremember.location.LocationSearchHelper
import com.google.android.gms.location.LocationServices
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

// Interactive map screen that searches a query, pins all matching locations, and configures trigger radius
class LocationPickerFragment : Fragment() {

    private var _binding: FragmentLocationPickerBinding? = null
    private val binding get() = _binding!!

    private var userLat: Double = 53.3498
    private var userLng: Double = -6.2603
    private var currentQuery: String = ""
    private var matchedPins: MutableList<LocationPin> = mutableListOf()
    private var mapLoaded: Boolean = false

    private val locationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { _ ->
            fetchUserLocation()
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

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupInteractiveMap() {
        binding.locationMapWebView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            userAgentString = "DoYouRememberAndroidApp/1.0 (https://doyouremember.example.com)"
        }
        binding.locationMapWebView.addJavascriptInterface(MapTapBridge(), "AndroidMapBridge")
        binding.locationMapWebView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: android.webkit.WebView?, url: String?) {
                mapLoaded = true
                binding.locationMapWebView.evaluateJavascript("setCenter($userLat, $userLng);", null)
                renderPinsOnMap()
            }
        }
        binding.locationMapWebView.loadDataWithBaseURL(
            "https://doyouremember.example.com",
            buildLeafletHtml(),
            "text/html",
            "UTF-8",
            null
        )
    }

    private fun requestLocationPermissionsIfNeeded() {
        val hasFine = ContextCompat.checkSelfPermission(
            requireContext(),
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (hasFine) {
            fetchUserLocation()
        } else {
            locationPermissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    @SuppressLint("MissingPermission")
    private fun fetchUserLocation() {
        val hasCoarse = ContextCompat.checkSelfPermission(
            requireContext(),
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasCoarse) return

        LocationServices.getFusedLocationProviderClient(requireContext())
            .lastLocation
            .addOnSuccessListener { loc ->
                if (loc != null && _binding != null) {
                    userLat = loc.latitude
                    userLng = loc.longitude
                    if (mapLoaded && matchedPins.isEmpty()) {
                        binding.locationMapWebView.evaluateJavascript(
                            "setCenter($userLat, $userLng);",
                            null
                        )
                    }
                }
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

    // Allows user to tap directly on the map to drop an additional custom pin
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

    // Uses CartoDB Voyager CDN tiles (built on OSM data without volunteer tile server blocks)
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
                L.tileLayer('https://{s}.basemaps.cartocdn.com/rastertiles/voyager/{z}/{x}/{y}{r}.png', {
                    subdomains: 'abcd',
                    maxZoom: 19,
                    attribution: 'OSM & CARTO'
                }).addTo(map);
                var layerGroup = L.layerGroup().addTo(map);
                function setCenter(lat, lng) {
                    map.setView([lat, lng], 14);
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
