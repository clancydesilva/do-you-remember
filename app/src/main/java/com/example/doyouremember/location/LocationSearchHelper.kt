package com.example.doyouremember.location

import android.content.Context
import android.location.Address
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

// Resolves exact street addresses, Irish Eircodes, and nearby multi-pin store chains
object LocationSearchHelper {

    // Matches Irish Eircodes with or without space (including D6W routing key)
    private val EIRCODE_REGEX = Regex("^[A-Za-z][0-9][0-9Ww]\\s?[0-9A-Za-z]{4}$")

    suspend fun searchMatchingLocations(
        context: Context,
        rawQuery: String,
        centerLat: Double,
        centerLng: Double
    ): List<LocationPin> = withContext(Dispatchers.IO) {
        val query = rawQuery.trim()
        if (query.isEmpty()) return@withContext emptyList()

        // 1. Google Places API if optional key is present
        val apiKey = runCatching { context.getString(R.string.google_maps_api_key).trim() }.getOrDefault("")
        if (apiKey.isNotEmpty()) {
            val placesResults = searchGooglePlaces(query, centerLat, centerLng, apiKey)
            if (placesResults.isNotEmpty()) return@withContext placesResults
        }

        // 2. Exact Eircode or street address (e.g. "D02 X285", "14 Main Street, Swords")
        val normalizedEircode = formatEircodeIfApplicable(query)
        val looksLikeAddress = normalizedEircode != null ||
            query.first().isDigit() ||
            query.contains(",")

        if (looksLikeAddress) {
            val searchTarget = normalizedEircode ?: query
            // Android's built-in Geocoder uses Google's backend on phones, supporting exact Eircodes & addresses
            val geocoded = searchAndroidGeocoder(context, searchTarget, centerLat, centerLng, bounded = false)
            if (geocoded.isNotEmpty()) return@withContext deduplicatePins(geocoded)

            val nominatimUnbounded = searchOpenStreetMap(searchTarget, centerLat, centerLng, bounded = false)
            if (nominatimUnbounded.isNotEmpty()) return@withContext deduplicatePins(nominatimUnbounded)
        }

        // 3. Place / store chain search (e.g. "Dunnes", "Tesco", "Pharmacy") bounded near map center
        val combinedLocal = mutableListOf<LocationPin>()
        combinedLocal.addAll(searchOpenStreetMap(query, centerLat, centerLng, bounded = true))
        combinedLocal.addAll(
            searchPhoton(query, centerLat, centerLng).filter { pin ->
                distanceMeters(centerLat, centerLng, pin.latitude, pin.longitude) <= 30_000.0
            }
        )
        combinedLocal.addAll(searchAndroidGeocoder(context, query, centerLat, centerLng, bounded = true))

        val uniqueLocal = deduplicatePins(combinedLocal)
            .sortedBy { distanceMeters(centerLat, centerLng, it.latitude, it.longitude) }
            .take(10)
        if (uniqueLocal.isNotEmpty()) return@withContext uniqueLocal

        // 4. Nationwide / global fallback when searching a town or address far from the current map view
        val fallback = mutableListOf<LocationPin>()
        fallback.addAll(searchAndroidGeocoder(context, query, centerLat, centerLng, bounded = false))
        if (fallback.isEmpty()) {
            fallback.addAll(searchOpenStreetMap(query, centerLat, centerLng, bounded = false))
        }
        deduplicatePins(fallback).take(10)
    }

    // Normalizes "D02X285" or "d02 x285" into "D02 X285, Ireland" for accurate Geocoder lookup
    fun formatEircodeIfApplicable(rawQuery: String): String? {
        val compact = rawQuery.replace(",", "").trim()
        if (!EIRCODE_REGEX.matches(compact)) return null
        val alnum = compact.replace(" ", "").uppercase(Locale.US)
        return "${alnum.substring(0, 3)} ${alnum.substring(3)}, Ireland"
    }

    private fun deduplicatePins(pins: List<LocationPin>): List<LocationPin> {
        val result = mutableListOf<LocationPin>()
        for (candidate in pins) {
            val duplicate = result.any { existing ->
                distanceMeters(
                    existing.latitude,
                    existing.longitude,
                    candidate.latitude,
                    candidate.longitude
                ) < 35.0
            }
            if (!duplicate) result.add(candidate)
        }
        return result
    }

    @Suppress("DEPRECATION")
    private fun searchAndroidGeocoder(
        context: Context,
        query: String,
        centerLat: Double,
        centerLng: Double,
        bounded: Boolean
    ): List<LocationPin> = runCatching {
        val geocoder = Geocoder(context, Locale.getDefault())
        val addresses: List<Address> = if (bounded) {
            val delta = 0.25 // ~25km around current map center
            geocoder.getFromLocationName(
                query,
                10,
                centerLat - delta,
                centerLng - delta,
                centerLat + delta,
                centerLng + delta
            ).orEmpty()
        } else {
            geocoder.getFromLocationName(query, 8).orEmpty()
        }

        addresses.map { addr ->
            val fullLine = addr.getAddressLine(0)
                ?.removeSuffix(", Ireland")
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
            val label = fullLine ?: addr.featureName ?: addr.thoroughfare ?: query
            LocationPin(name = label, latitude = addr.latitude, longitude = addr.longitude)
        }
    }.getOrDefault(emptyList())

    private fun searchOpenStreetMap(
        query: String,
        centerLat: Double,
        centerLng: Double,
        bounded: Boolean
    ): List<LocationPin> = runCatching {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val delta = 0.20 // ~20km box around current map center
        val left = centerLng - delta
        val right = centerLng + delta
        val top = centerLat + delta
        val bottom = centerLat - delta
        val boundedFlag = if (bounded) 1 else 0
        val url = URL(
            "https://nominatim.openstreetmap.org/search?format=json&addressdetails=1" +
                "&q=$encoded&limit=10&viewbox=$left,$top,$right,$bottom&bounded=$boundedFlag"
        )
        val conn = (url.openConnection() as HttpURLConnection).apply {
            setRequestProperty("User-Agent", "DoYouRememberAndroidApp/0.1 (https://doyouremember.example.com)")
            connectTimeout = 5000
            readTimeout = 5000
        }
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        val array = JSONArray(body)
        val pins = mutableListOf<LocationPin>()
        for (i in 0 until minOf(array.length(), 10)) {
            val obj = array.getJSONObject(i)
            val displayName = obj.optString("display_name", query)
                .split(",")
                .map { it.trim() }
                .take(3)
                .joinToString(", ")
            val lat = obj.optString("lat").toDoubleOrNull() ?: continue
            val lon = obj.optString("lon").toDoubleOrNull() ?: continue
            pins.add(LocationPin(name = displayName, latitude = lat, longitude = lon))
        }
        pins
    }.getOrDefault(emptyList())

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
            setRequestProperty("User-Agent", "DoYouRememberAndroidApp/0.1 (https://doyouremember.example.com)")
            connectTimeout = 5000
            readTimeout = 5000
        }
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        val features = JSONObject(body).optJSONArray("features") ?: return emptyList()
        val pins = mutableListOf<LocationPin>()
        for (i in 0 until minOf(features.length(), 10)) {
            val feature = features.getJSONObject(i)
            val props = feature.optJSONObject("properties")
            val houseNumber = props?.optString("housenumber").orEmpty()
            val street = props?.optString("street").orEmpty()
            val name = props?.optString("name").orEmpty()
            val city = props?.optString("city") ?: props?.optString("locality") ?: ""
            val primary = when {
                name.isNotBlank() -> name
                houseNumber.isNotBlank() && street.isNotBlank() -> "$houseNumber $street"
                street.isNotBlank() -> street
                else -> query
            }
            val label = listOf(primary, street.takeIf { it != primary }, city)
                .filter { !it.isNullOrBlank() }
                .joinToString(", ")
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
