package com.example.doyouremember.location

import android.content.Context
import android.location.Geocoder
import com.example.doyouremember.R
import com.example.doyouremember.data.LocationPin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

// Searches matching locations around the user and computes proximity distances to pinned coordinates
object LocationSearchHelper {

    // Finds up to 10 matching locations near (centerLat, centerLng) using Places API, Photon, OSM, or Geocoder
    suspend fun searchMatchingLocations(
        context: Context,
        rawQuery: String,
        centerLat: Double,
        centerLng: Double
    ): List<LocationPin> = withContext(Dispatchers.IO) {
        val query = rawQuery.trim()
        if (query.isEmpty()) return@withContext emptyList()

        // 1. Try Google Places Text Search if a Google Maps API key is configured
        val apiKey = runCatching { context.getString(R.string.google_maps_api_key).trim() }.getOrDefault("")
        if (apiKey.isNotEmpty()) {
            val placesResults = searchGooglePlaces(query, centerLat, centerLng, apiKey)
            if (placesResults.isNotEmpty()) return@withContext placesResults
        }

        // 2. Query Komoot Photon location-biased search API (built on OSM data for mobile/web apps)
        val photonResults = searchPhoton(query, centerLat, centerLng)
        if (photonResults.isNotEmpty()) return@withContext photonResults

        // 3. Fallback to OpenStreetMap Nominatim bounded around user coordinates
        val osmResults = searchOpenStreetMap(query, centerLat, centerLng)
        if (osmResults.isNotEmpty()) return@withContext osmResults

        // 4. Fallback to built-in Android Geocoder
        searchAndroidGeocoder(context, query, centerLat, centerLng)
    }

    private fun searchPhoton(
        query: String,
        centerLat: Double,
        centerLng: Double
    ): List<LocationPin> = runCatching {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = URL(
            "https://photon.komoot.io/api/?q=$encoded&lat=$centerLat&lon=$centerLng&limit=10"
        )
        val conn = (url.openConnection() as HttpURLConnection).apply {
            setRequestProperty("User-Agent", "DoYouRememberAndroidApp/1.0 (https://doyouremember.example.com)")
            connectTimeout = 5000
            readTimeout = 5000
        }
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        val features = JSONObject(body).optJSONArray("features") ?: return emptyList()
        val pins = mutableListOf<LocationPin>()
        for (i in 0 until minOf(features.length(), 10)) {
            val feature = features.getJSONObject(i)
            val props = feature.optJSONObject("properties")
            val name = props?.optString("name")?.takeIf { it.isNotBlank() } ?: query
            val street = props?.optString("street") ?: props?.optString("city") ?: ""
            val label = if (street.isNotBlank()) "$name, $street" else name
            val coords = feature.optJSONObject("geometry")?.optJSONArray("coordinates") ?: continue
            if (coords.length() >= 2) {
                val lng = coords.getDouble(0)
                val lat = coords.getDouble(1)
                pins.add(LocationPin(name = label, latitude = lat, longitude = lng))
            }
        }
        pins
    }.getOrDefault(emptyList())

    private fun searchGooglePlaces(
        query: String,
        centerLat: Double,
        centerLng: Double,
        apiKey: String
    ): List<LocationPin> = runCatching {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val url = URL(
            "https://maps.googleapis.com/maps/api/place/textsearch/json" +
                "?query=$encoded&location=$centerLat,$centerLng&radius=5000&key=$apiKey"
        )
        val conn = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = 5000
            readTimeout = 5000
        }
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        val results = JSONObject(body).optJSONArray("results") ?: return emptyList()
        val pins = mutableListOf<LocationPin>()
        for (i in 0 until minOf(results.length(), 10)) {
            val item = results.getJSONObject(i)
            val name = item.optString("name", query)
            val loc = item.optJSONObject("geometry")?.optJSONObject("location") ?: continue
            pins.add(
                LocationPin(
                    name = name,
                    latitude = loc.getDouble("lat"),
                    longitude = loc.getDouble("lng")
                )
            )
        }
        pins
    }.getOrDefault(emptyList())

    private fun searchOpenStreetMap(
        query: String,
        centerLat: Double,
        centerLng: Double
    ): List<LocationPin> = runCatching {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val delta = 0.15
        val left = centerLng - delta
        val right = centerLng + delta
        val top = centerLat + delta
        val bottom = centerLat - delta
        val url = URL(
            "https://nominatim.openstreetmap.org/search?format=json" +
                "&q=$encoded&limit=10&viewbox=$left,$top,$right,$bottom&bounded=0"
        )
        val conn = (url.openConnection() as HttpURLConnection).apply {
            setRequestProperty("User-Agent", "DoYouRememberAndroidApp/1.0 (https://doyouremember.example.com)")
            connectTimeout = 5000
            readTimeout = 5000
        }
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        val array = JSONArray(body)
        val pins = mutableListOf<LocationPin>()
        for (i in 0 until minOf(array.length(), 10)) {
            val obj = array.getJSONObject(i)
            val displayName = obj.optString("display_name", query).split(",").take(2).joinToString(", ")
            val lat = obj.optString("lat").toDoubleOrNull() ?: continue
            val lon = obj.optString("lon").toDoubleOrNull() ?: continue
            pins.add(LocationPin(name = displayName, latitude = lat, longitude = lon))
        }
        pins
    }.getOrDefault(emptyList())

    @Suppress("DEPRECATION")
    private fun searchAndroidGeocoder(
        context: Context,
        query: String,
        centerLat: Double,
        centerLng: Double
    ): List<LocationPin> = runCatching {
        val geocoder = Geocoder(context, Locale.getDefault())
        val delta = 0.2
        val addresses = geocoder.getFromLocationName(
            query,
            10,
            centerLat - delta,
            centerLng - delta,
            centerLat + delta,
            centerLng + delta
        ) ?: emptyList()

        addresses.map { addr ->
            val label = addr.featureName ?: addr.thoroughfare ?: query
            LocationPin(name = label, latitude = addr.latitude, longitude = addr.longitude)
        }
    }.getOrDefault(emptyList())

    // Returns the first pinned location within radiusMeters of (userLat, userLng), or null if outside all
    fun findNearestPinWithinRadius(
        userLat: Double,
        userLng: Double,
        pins: List<LocationPin>,
        radiusMeters: Int
    ): LocationPin? {
        return pins
            .map { pin -> pin to distanceMeters(userLat, userLng, pin.latitude, pin.longitude) }
            .filter { (_, distance) -> distance <= radiusMeters.toDouble() }
            .minByOrNull { (_, distance) -> distance }
            ?.first
    }

    // Computes great-circle distance in meters between two latitude/longitude points (Haversine formula)
    fun distanceMeters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val earthRadiusMeters = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLng / 2) * sin(dLng / 2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return earthRadiusMeters * c
    }
}
