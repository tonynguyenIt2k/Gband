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
 * Lightweight two-tier (LRU RAM + cacheDir disk) map tile loader supporting CartoDB Dark Matter
 * and Voyager light map tiles with zero API keys required.
 */
class DarkMapTileLoader(context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cacheDir = File(context.cacheDir, "bandnav_map_tiles").apply { mkdirs() }

    private val memoryCache = object : LruCache<String, Bitmap>(120) {}
    private val inFlightKeys = Collections.synchronizedSet(HashSet<String>())
    private val revisionCounter = AtomicInteger(0)

    private val _tileRevision = MutableStateFlow(0)
    val tileRevision: StateFlow<Int> = _tileRevision.asStateFlow()

    private val subdomains = arrayOf("a", "b", "c", "d")

    fun getTileOrRequest(zoom: Int, x: Int, y: Int, darkStyle: Boolean): Bitmap? {
        val maxTile = 1 shl zoom
        if (y < 0 || y >= maxTile) return null
        val wrappedX = ((x % maxTile) + maxTile) % maxTile
        val stylePrefix = if (darkStyle) "dark" else "light"
        val key = "${stylePrefix}_${zoom}_${wrappedX}_${y}"

        memoryCache.get(key)?.let { return it }

        if (inFlightKeys.add(key)) {
            scope.launch {
                try {
                    val loaded = loadFromDisk(key) ?: downloadAndCache(key, zoom, wrappedX, y, darkStyle)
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

    private fun loadFromDisk(key: String): Bitmap? {
        val file = File(cacheDir, "$key.png")
        if (!file.exists() || file.length() <= 0L) return null
        return try {
            BitmapFactory.decodeFile(file.absolutePath)
        } catch (_: Exception) {
            null
        }
    }

    private fun downloadAndCache(
        key: String,
        zoom: Int,
        x: Int,
        y: Int,
        darkStyle: Boolean
    ): Bitmap? {
        val sub = subdomains[(x + y) and 3]
        val urlStr = if (darkStyle) {
            "https://$sub.basemaps.cartocdn.com/dark_all/$zoom/$x/$y.png"
        } else {
            "https://$sub.basemaps.cartocdn.com/rastertiles/voyager/$zoom/$x/$y.png"
        }

        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 6_000
                readTimeout = 8_000
                setRequestProperty("User-Agent", "BandNav11/1.2 (Android Navigation)")
            }
            if (conn.responseCode !in 200..299) return null
            val bytes = conn.inputStream.use { it.readBytes() }
            if (bytes.isEmpty()) return null
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
            try {
                File(cacheDir, "$key.png").writeBytes(bytes)
            } catch (_: Exception) {
                // Cache write failure is non-fatal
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
