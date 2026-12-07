package com.example.offgrid

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/** Ograniczony cache mapy: HTTPS, własny User-Agent i co najmniej 7 dni cache na dysku. */
internal object LocationMapTiles {
    private const val CACHE_MILLIS = 7L * 24 * 60 * 60 * 1000L
    val executor = Executors.newFixedThreadPool(2)
    private val cache = object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    fun cached(tile: MapTile): Bitmap? = cache.get(tile.key)

    // Serializacja zapobiega pobraniu tego samego kafelka równocześnie przez dwa bąbelki.
    @Synchronized
    fun load(context: Context, tile: MapTile): Bitmap? {
        cached(tile)?.let { return it }
        if (Thread.currentThread().isInterrupted) return null
        val directory = File(context.cacheDir, "location_map_tiles").apply { mkdirs() }
        val file = File(directory, "${tile.key}.png")
        val stale = if (file.isFile) BitmapFactory.decodeFile(file.path) else null
        val age = System.currentTimeMillis() - file.lastModified()
        if (stale != null && age in 0 until CACHE_MILLIS) {
            cache.put(tile.key, stale)
            return stale
        }

        var connection: HttpURLConnection? = null
        try {
            connection = URL("https://tile.openstreetmap.org/${tile.zoom}/${tile.x}/${tile.y}.png")
                .openConnection() as HttpURLConnection
            connection.connectTimeout = 5_000
            connection.readTimeout = 5_000
            connection.setRequestProperty("User-Agent", "OffGrid/1.0 (Android; com.example.offgrid)")
            if (stale != null) connection.ifModifiedSince = file.lastModified()
            val bitmap = when (connection.responseCode) {
                HttpURLConnection.HTTP_NOT_MODIFIED -> {
                    file.setLastModified(System.currentTimeMillis())
                    stale
                }
                HttpURLConnection.HTTP_OK -> {
                    val bytes = connection.inputStream.use { it.readBytes() }
                    val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    if (decoded != null) {
                        val temporary = File(directory, "${tile.key}.tmp")
                        temporary.writeBytes(bytes)
                        if (!temporary.renameTo(file)) temporary.delete()
                    }
                    decoded
                }
                else -> stale
            }
            bitmap?.let { cache.put(tile.key, it) }
            return bitmap
        } catch (_: IOException) {
            // Już obejrzana mapa może pozostać dostępna bez sieci.
            stale?.let { cache.put(tile.key, it) }
            return stale
        } finally {
            connection?.disconnect()
        }
    }
}
