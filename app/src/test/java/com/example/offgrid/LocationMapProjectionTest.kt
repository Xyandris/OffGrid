package com.example.offgrid

import org.junit.Assert.*
import org.junit.Test

class LocationMapProjectionTest {
    private val point = ChatLocation(52.2297, 21.0122, 1_798_000_000_000L)

    @Test fun onlyVisibleTilesAreRequested() {
        val tiles = LocationMapProjection.tiles(point, 232, 160, 256f)
        assertTrue(tiles.size in 1..4)
        assertEquals(tiles.size, tiles.map { it.tile }.distinct().size)
        for (tile in tiles) {
            assertTrue(tile.left < 232 && tile.left + 256 > 0)
            assertTrue(tile.top < 160 && tile.top + 256 > 0)
        }
    }

    @Test fun mapCoversEveryPartOfThePreviewAtDifferentScreenDensities() {
        for (density in listOf(1f, 1.5f, 2f, 3f, 4f)) {
            val width = (232 * density).toInt()
            val height = (160 * density).toInt()
            val size = 256 * density
            val tiles = LocationMapProjection.tiles(point, width, height, size)
            for (x in 0 until width step 7) for (y in 0 until height step 7) {
                assertTrue("Uncovered pixel $x,$y at density $density", tiles.any {
                    x >= it.left && x < it.left + size && y >= it.top && y < it.top + size
                })
            }
        }
    }

    @Test fun equatorAndPrimeMeridianMeetAtTheCenter() {
        val tiles = LocationMapProjection.tiles(point.copy(latitude = 0.0, longitude = 0.0), 232, 160, 256f)
        val southEast = tiles.single { it.tile.x == 16384 && it.tile.y == 16384 }
        assertEquals(116f, southEast.left, 0.001f)
        assertEquals(80f, southEast.top, 0.001f)
    }

    @Test fun bothSidesOfDateLineRenderTheSameMap() {
        val west = LocationMapProjection.tiles(point.copy(longitude = -180.0), 232, 160, 256f)
        val east = LocationMapProjection.tiles(point.copy(longitude = 180.0), 232, 160, 256f)
        assertEquals(west, east)
        assertEquals(setOf(0, 32767), east.map { it.tile.x }.toSet())
    }

    @Test fun polarCoordinatesNeverRequestTilesOutsideTheWorld() {
        for (latitude in listOf(-90.0, -85.05112878, 85.05112878, 90.0)) {
            val tiles = LocationMapProjection.tiles(point.copy(latitude = latitude), 232, 160, 256f)
            assertTrue(tiles.isNotEmpty())
            for (placement in tiles) {
                assertTrue(placement.left.isFinite() && placement.top.isFinite())
                assertTrue(placement.tile.x in 0..32767)
                assertTrue(placement.tile.y in 0..32767)
            }
        }
    }

    @Test fun projectingTheSnapshotNeverChangesItsCoordinatesOrTimestamp() {
        val original = point.copy()
        LocationMapProjection.tiles(point, 232, 160, 256f)
        assertEquals(original, point)
    }

    @Test(expected = IllegalArgumentException::class)
    fun layoutWithZeroWidthIsRejected() {
        LocationMapProjection.tiles(point, 0, 160, 256f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun invalidTileSizeIsRejected() {
        LocationMapProjection.tiles(point, 232, 160, Float.NaN)
    }
}
