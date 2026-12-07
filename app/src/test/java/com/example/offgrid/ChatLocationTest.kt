package com.example.offgrid

import org.junit.Assert.*
import org.junit.Test

class ChatLocationTest {
    private val point = ChatLocation(52.2297, 21.0122, 1_798_000_000_000L, 8.5)

    @Test fun firestoreRoundTripKeepsTheExactConfirmedPoint() {
        assertEquals(point, ChatLocation.fromMap(point.toMap()))
    }

    @Test fun missingAccuracyIsAllowedAndNotReplacedByZero() {
        val unknownAccuracy = point.copy(accuracyMeters = null)
        assertFalse(unknownAccuracy.toMap().containsKey("accuracyMeters"))
        assertEquals(unknownAccuracy, ChatLocation.fromMap(unknownAccuracy.toMap()))
    }

    @Test fun integerCoordinateValuesFromFirestoreAreAccepted() {
        val data = point.toMap() + mapOf("latitude" to 52L, "longitude" to 21L)
        assertEquals(point.copy(latitude = 52.0, longitude = 21.0), ChatLocation.fromMap(data))
    }

    @Test fun malformedRemoteDocumentsAreIgnored() {
        val invalid = listOf(null, "location", emptyMap<String, Any>(),
            point.toMap() - "longitude", point.toMap() + ("latitude" to "52.2"),
            point.toMap() + ("capturedAtMillis" to "yesterday"),
            point.toMap() + ("capturedAtMillis" to 0L),
            point.toMap() + ("accuracyMeters" to "unknown"))
        invalid.forEach { assertNull("Expected invalid document: $it", ChatLocation.fromMap(it)) }
    }

    @Test fun invalidCoordinatesNeverReachTheMap() {
        for (latitude in listOf(Double.NaN, Double.POSITIVE_INFINITY, -90.01, 90.01)) {
            assertNull(ChatLocation.fromMap(point.toMap() + ("latitude" to latitude)))
        }
        for (longitude in listOf(Double.NaN, Double.NEGATIVE_INFINITY, -180.01, 180.01)) {
            assertNull(ChatLocation.fromMap(point.toMap() + ("longitude" to longitude)))
        }
    }

    @Test fun invalidAccuracyIsRejected() {
        for (accuracy in listOf(-1.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertNull(ChatLocation.fromMap(point.toMap() + ("accuracyMeters" to accuracy)))
        }
    }

    @Test fun equatorPolesAndDateLineAreValidLocations() {
        for (latitude in listOf(-90.0, 0.0, 90.0)) {
            for (longitude in listOf(-180.0, 0.0, 180.0)) {
                val location = point.copy(latitude = latitude, longitude = longitude)
                assertEquals(location, ChatLocation.fromMap(location.toMap()))
            }
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun invalidLocalPointFailsBeforeItCanBeSent() {
        point.copy(latitude = Double.NaN)
    }
}
