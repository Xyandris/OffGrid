package com.example.offgrid

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import java.util.concurrent.Future

/** Lekki, nieruchomy podgląd mapy. Rysuje wyłącznie punkt zapisany w wiadomości. */
internal class LocationMapView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val density = resources.displayMetrics.density
    private val tileSize = 256f * density
    private var point: ChatLocation? = null
    private var placements = emptyList<MapTilePlacement>()
    private val bitmaps = mutableMapOf<String, android.graphics.Bitmap>()
    private val requests = mutableListOf<Future<*>>()
    private var generation = 0
    private var waiting = 0
    private var failed = false

    fun setLocation(location: ChatLocation) {
        if (point == location) return
        point = location
        loadTiles()
    }

    fun clearLocation() {
        cancelRequests()
        point = null
        placements = emptyList()
        bitmaps.clear()
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        loadTiles()
    }

    override fun onDetachedFromWindow() {
        cancelRequests()
        bitmaps.clear()
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        loadTiles()
    }

    private fun cancelRequests() {
        generation++
        requests.forEach { it.cancel(true) }
        requests.clear()
    }

    private fun loadTiles() {
        cancelRequests()
        bitmaps.clear()
        val location = point ?: return
        if (!isAttachedToWindow || width == 0 || height == 0) return
        placements = LocationMapProjection.tiles(location, width, height, tileSize)
        waiting = placements.size
        failed = false
        val request = generation
        val appContext = context.applicationContext
        for (placement in placements) {
            val tile = placement.tile
            val cached = LocationMapTiles.cached(tile)
            if (cached != null) {
                bitmaps[tile.key] = cached
                waiting--
                continue
            }
            requests += LocationMapTiles.executor.submit {
                val bitmap = LocationMapTiles.load(appContext, tile)
                if (!Thread.currentThread().isInterrupted) post {
                    if (request == generation && isAttachedToWindow) {
                        if (bitmap == null) failed = true else bitmaps[tile.key] = bitmap
                        waiting--
                        invalidate()
                    }
                }
            }
        }
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(ContextCompat.getColor(context, R.color.offgrid_button))
        for (placement in placements) {
            val bitmap = bitmaps[placement.tile.key] ?: continue
            canvas.drawBitmap(bitmap, null, RectF(
                placement.left, placement.top, placement.left + tileSize, placement.top + tileSize
            ), paint)
        }
        if (point == null) return
        // Pin wskazuje środek okna, czyli współrzędne punktu, także przy granicy kafelków.
        val x = width / 2f
        val y = height / 2f
        paint.color = Color.rgb(201, 49, 49)
        val pin = Path().apply {
            moveTo(x, y)
            lineTo(x - 9 * density, y - 16 * density)
            lineTo(x + 9 * density, y - 16 * density)
            close()
        }
        canvas.drawPath(pin, paint)
        canvas.drawCircle(x, y - 17 * density, 11 * density, paint)
        paint.color = Color.WHITE
        canvas.drawCircle(x, y - 17 * density, 4 * density, paint)
        if (failed || (waiting > 0 && bitmaps.isEmpty())) {
            val text = context.getString(if (failed) R.string.chat_location_map_unavailable
                else R.string.chat_location_map_loading)
            paint.color = Color.argb(230, 255, 255, 255)
            canvas.drawRect(0f, 0f, width.toFloat(), 38 * density, paint)
            paint.color = Color.DKGRAY
            paint.textSize = 11 * resources.displayMetrics.scaledDensity
            val lines = if (text.length > 38) text.split(". ", limit = 2) else listOf(text)
            lines.forEachIndexed { index, line ->
                canvas.drawText(line, 6 * density, (15 + index * 14) * density, paint)
            }
        }
    }
}
