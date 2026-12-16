package com.example.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Collections
import java.util.concurrent.atomic.AtomicInteger

/**
 * Lightweight two-tier (LRU RAM + cacheDir disk) map tile loader supporting:
 * - Street tiles: OpenStreetMap Standard primary + Esri World Street Map & OSM-HOT fallbacks
 * - Satellite tiles: Esri World Imagery (ArcGIS World_Imagery, zero API key)
 *
 * Dark street mode is rendered via GPU ColorMatrix over street tiles so toggling Light/Dark is instant.
 */
class DarkMapTileLoader(context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val legacyCacheDir = File(context.cacheDir, "bandnav_map_tiles")
    private val cacheDir = File(context.cacheDir, "bandnav_map_tiles_v2").apply { mkdirs() }

    private val memoryCache = object : LruCache<String, Bitmap>(180) {}
    private val inFlightKeys = Collections.synchronizedSet(HashSet<String>())
    private val revisionCounter = AtomicInteger(0)

    private val _tileRevision = MutableStateFlow(0)
    val tileRevision: StateFlow<Int> = _tileRevision.asStateFlow()

    init {
        if (legacyCacheDir.exists()) {
            scope.launch {
                runCatching { legacyCacheDir.deleteRecursively() }
            }
        }
    }

    fun getTileOrRequest(zoom: Int, x: Int, y: Int, layerStyle: MapLayerStyle): Bitmap? {
        val maxTile = 1 shl zoom
        if (y < 0 || y >= maxTile) return null
        val wrappedX = ((x % maxTile) + maxTile) % maxTile
        val prefix = if (layerStyle == MapLayerStyle.SATELLITE) "sat" else "osm"
        val key = "${prefix}_${zoom}_${wrappedX}_${y}"

        memoryCache.get(key)?.let { return it }

        if (inFlightKeys.add(key)) {
            scope.launch {
                try {
                    val loaded = loadFromDisk(key) ?: downloadWithFallback(key, zoom, wrappedX, y, layerStyle)
                    if (loaded != null) {
                        memoryCache.put(key, loaded)
                        _tileRevision.value = revisionCounter.incrementAndGet()
                    }
                } finally {
                    inFlightKeys.remove(key)
                }
            }
        }
        return null
    }

    fun getTileOrRequest(zoom: Int, x: Int, y: Int, darkStyle: Boolean): Bitmap? {
        return getTileOrRequest(zoom, x, y, if (darkStyle) MapLayerStyle.DARK else MapLayerStyle.LIGHT)
    }

    private fun loadFromDisk(key: String): Bitmap? {
        val file = File(cacheDir, "$key.png")
        if (!file.exists() || file.length() <= 0L) return null
        return try {
            BitmapFactory.decodeFile(file.absolutePath)
        } catch (_: Exception) {
            null
        }
    }

    private fun downloadWithFallback(
        key: String,
        zoom: Int,
        x: Int,
        y: Int,
        layerStyle: MapLayerStyle
    ): Bitmap? {
        val candidates = if (layerStyle == MapLayerStyle.SATELLITE) {
            listOf(
                // Esri, Maxar, Earthstar Geographics — ArcGIS World Imagery (zero API key)
                "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/$zoom/$y/$x",
                "https://server.arcgisonline.com/ArcGIS/rest/services/World_Street_Map/MapServer/tile/$zoom/$y/$x"
            )
        } else {
            val hotSub = if (((x + y) and 1) == 0) "a" else "b"
            listOf(
                "https://tile.openstreetmap.org/$zoom/$x/$y.png",
                "https://server.arcgisonline.com/ArcGIS/rest/services/World_Street_Map/MapServer/tile/$zoom/$y/$x",
                "https://$hotSub.tile.openstreetmap.fr/hot/$zoom/$x/$y.png"
            )
        }

        for (urlStr in candidates) {
            val bmp = fetchTile(urlStr, key)
            if (bmp != null) return bmp
        }
        return null
    }

    private fun fetchTile(urlStr: String, cacheKey: String): Bitmap? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 6_000
                readTimeout = 8_000
                instanceFollowRedirects = true
                setRequestProperty(
                    "User-Agent",
                    "BandNav11/1.4 (Android; com.aistudio.bandnav.mxbvkp)"
                )
                setRequestProperty("Accept", "image/png,image/jpeg,image/*")
            }
            if (conn.responseCode !in 200..299) return null
            val contentType = conn.contentType.orEmpty().lowercase()
            if (contentType.isNotEmpty() && !contentType.startsWith("image/")) {
                return null
            }
            val bytes = conn.inputStream.use { it.readBytes() }
            if (bytes.size < 100) return null
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
            try {
                File(cacheDir, "$cacheKey.png").writeBytes(bytes)
            } catch (_: Exception) {
                // Disk cache write failure is non-fatal
            }
            bmp
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    companion object {
        @Volatile
        private var instance: DarkMapTileLoader? = null

        fun getInstance(context: Context): DarkMapTileLoader {
            return instance ?: synchronized(this) {
                instance ?: DarkMapTileLoader(context.applicationContext).also { instance = it }
            }
        }
    }
}
