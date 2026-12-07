package com.example.offgrid

import kotlin.math.PI
import kotlin.math.floor
import kotlin.math.ceil
import kotlin.math.ln
import kotlin.math.tan
import kotlin.math.cos

internal data class MapTile(val zoom: Int, val x: Int, val y: Int) {
    val key get() = "${zoom}_${x}_$y"
}

internal data class MapTilePlacement(val tile: MapTile, val left: Float, val top: Float)

/** Kafelki wyłącznie widocznego okna; długość geograficzna zawija się na południku 180°. */
internal object LocationMapProjection {
    fun tiles(point: ChatLocation, width: Int, height: Int, tileSize: Float): List<MapTilePlacement> {
        require(width > 0 && height > 0 && tileSize.isFinite() && tileSize > 0)
        val count = 1 shl ZOOM
        val latitude = Math.toRadians(point.latitude.coerceIn(-MAX_LATITUDE, MAX_LATITUDE))
        val centerX = (point.longitude + 180.0) / 360.0 * count
        val centerY = (1.0 - ln(tan(latitude) + 1.0 / cos(latitude)) / PI) / 2.0 * count
        val left = centerX * tileSize - width / 2.0
        val top = centerY * tileSize - height / 2.0
        return buildList {
            for (x in floor(left / tileSize).toInt() until ceil((left + width) / tileSize).toInt()) {
                for (y in floor(top / tileSize).toInt() until ceil((top + height) / tileSize).toInt()) {
                    if (y !in 0 until count) continue
                    add(MapTilePlacement(
                        MapTile(ZOOM, ((x % count) + count) % count, y),
                        (x.toDouble() * tileSize - left).toFloat(), (y.toDouble() * tileSize - top).toFloat()
                    ))
                }
            }
        }
    }

    private const val ZOOM = 15
    private const val MAX_LATITUDE = 85.05112878
}
