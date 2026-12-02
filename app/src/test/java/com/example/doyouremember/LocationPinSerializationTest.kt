package com.example.doyouremember

import com.example.doyouremember.data.AlertMode
import com.example.doyouremember.data.LocationPin
import com.example.doyouremember.data.Task
import com.example.doyouremember.location.LocationSearchHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

// Unit tests verifying multi-pin serialization, AlertMode resolution, and proximity radius matching
class LocationPinSerializationTest {

    @Test
    fun serializeAndDeserializeMultipleLocationPins() {
        val pins = listOf(
            LocationPin(name = "Tesco Express", latitude = 53.3498, longitude = -6.2603),
            LocationPin(name = "Tesco Superstore", latitude = 53.3550, longitude = -6.2450)
        )
        val serialized = LocationPin.serializeList(pins)
        val task = Task(
            title = "Buy laundry detergent",
            locationQuery = "Tesco",
            locationPinsSerialized = serialized,
            locationRadiusMeters = 250,
            alertModeName = AlertMode.VIBRATE_MULTIPLE.name
        )

        assertEquals(2, task.locationPins.size)
        assertEquals("Tesco Express", task.locationPins[0].name)
        assertEquals(53.3550, task.locationPins[1].latitude, 0.0001)
        assertEquals(AlertMode.VIBRATE_MULTIPLE, task.alertMode)
    }

    @Test
    fun findNearestPinWithinRadiusMatchesInsideAndRejectsOutside() {
        val pins = listOf(
            LocationPin(name = "Branch A", latitude = 53.3498, longitude = -6.2603),
            LocationPin(name = "Branch B", latitude = 53.3900, longitude = -6.3000)
        )

        // ~80 meters away from Branch A -> inside 250m radius
        val nearMatch = LocationSearchHelper.findNearestPinWithinRadius(
            userLat = 53.3504,
            userLng = -6.2603,
            pins = pins,
            radiusMeters = 250
        )
        assertNotNull(nearMatch)
        assertEquals("Branch A", nearMatch?.name)

        // ~5 kilometers away from both -> outside 250m radius
        val farMatch = LocationSearchHelper.findNearestPinWithinRadius(
            userLat = 53.3000,
            userLng = -6.2000,
            pins = pins,
            radiusMeters = 250
        )
        assertNull(farMatch)
    }

    @Test
    fun formatEircodeNormalizesValidCodesAndIgnoresRegularQueries() {
        assertEquals("D02 X285, Ireland", LocationSearchHelper.formatEircodeIfApplicable("d02x285"))
        assertEquals("D6W AB12, Ireland", LocationSearchHelper.formatEircodeIfApplicable("D6W AB12"))
        assertNull(LocationSearchHelper.formatEircodeIfApplicable("Dunnes Stores"))
    }
}
