package com.example.map

import com.example.model.ManeuverType
import com.example.model.TravelMode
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
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Real OpenStreetMap Nominatim place search / reverse geocoding and OSRM turn-by-turn routing engine.
 * Requires zero API keys and translates every OSRM maneuver cleanly into natural Vietnamese.
 */
object InAppRoutingEngine {

    private const val USER_AGENT = "BandNav11/1.2 (Android MiBand11 Navigation)"
    private const val CONNECT_TIMEOUT_MS = 8_000
    private const val READ_TIMEOUT_MS = 10_000

    suspend fun searchPlaces(
        query: String,
        biasLocation: GeoPoint? = null
    ): List<PlaceSearchResult> = withContext(Dispatchers.IO) {
        val cleaned = query.trim()
        if (cleaned.length < 2) return@withContext emptyList()

        val encoded = URLEncoder.encode(cleaned, "UTF-8")
        val viewBoxParam = if (biasLocation != null) {
            val d = 0.25
            String.format(
                Locale.US,
                "&viewbox=%.5f,%.5f,%.5f,%.5f",
                biasLocation.lon - d,
                biasLocation.lat + d,
                biasLocation.lon + d,
                biasLocation.lat - d
            )
        } else {
            ""
        }
        val urlStr = "https://nominatim.openstreetmap.org/search?format=jsonv2&addressdetails=1" +
            "&accept-language=vi&limit=6&q=$encoded$viewBoxParam"

        val body = httpGetText(urlStr) ?: return@withContext emptyList()
        try {
            val array = JSONArray(body)
            val results = mutableListOf<PlaceSearchResult>()
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val lat = obj.optString("lat").toDoubleOrNull() ?: continue
                val lon = obj.optString("lon").toDoubleOrNull() ?: continue
                val fullDisplay = obj.optString("display_name").trim()
                val nameField = obj.optString("name").trim()
                val parts = fullDisplay.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                val shortName = nameField.ifBlank { parts.firstOrNull() ?: cleaned }
                val detail = if (parts.size > 1) {
                    parts.drop(if (parts.first().equals(shortName, ignoreCase = true)) 1 else 0)
                        .take(3)
                        .joinToString(", ")
                } else {
                    fullDisplay
                }
                results += PlaceSearchResult(
                    displayName = fullDisplay.ifBlank { shortName },
                    shortName = shortName,
                    addressDetail = detail.ifBlank { fullDisplay },
                    point = GeoPoint(lat, lon)
                )
            }
            results
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun reverseGeocode(point: GeoPoint): String? = withContext(Dispatchers.IO) {
        val urlStr = String.format(
            Locale.US,
            "https://nominatim.openstreetmap.org/reverse?format=jsonv2&accept-language=vi&zoom=16&lat=%.6f&lon=%.6f",
            point.lat,
            point.lon
        )
        val body = httpGetText(urlStr) ?: return@withContext null
        try {
            val obj = JSONObject(body)
            val addr = obj.optJSONObject("address")
            if (addr != null) {
                val road = addr.optString("road").ifBlank { addr.optString("pedestrian") }
                val suburb = addr.optString("suburb")
                    .ifBlank { addr.optString("village") }
                    .ifBlank { addr.optString("quarter") }
                val district = addr.optString("city_district")
                    .ifBlank { addr.optString("county") }
                    .ifBlank { addr.optString("town") }
                val city = addr.optString("city").ifBlank { addr.optString("state") }
                val compact = listOf(road, suburb, district, city)
                    .filter { it.isNotBlank() }
                    .distinct()
                    .take(3)
                    .joinToString(", ")
                if (compact.isNotBlank()) return@withContext compact
            }
            obj.optString("display_name")
                .split(",")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .take(3)
                .joinToString(", ")
                .ifBlank { null }
        } catch (_: Exception) {
            null
        }
    }

    suspend fun computeRoute(
        origin: GeoPoint,
        destination: GeoPoint,
        destinationName: String,
        travelMode: TravelMode
    ): Result<ActiveMapRoute> = withContext(Dispatchers.IO) {
        val profile = when (travelMode) {
            TravelMode.WALKING -> "foot"
            TravelMode.BICYCLING -> "bike"
            TravelMode.DRIVING, TravelMode.MOTORCYCLE -> "driving"
        }
        val urlStr = String.format(
            Locale.US,
            "https://router.project-osrm.org/route/v1/%s/%.6f,%.6f;%.6f,%.6f?overview=full&geometries=geojson&steps=true",
            profile,
            origin.lon,
            origin.lat,
            destination.lon,
            destination.lat
        )

        val body = httpGetText(urlStr)
            ?: return@withContext Result.failure(IllegalStateException("Không kết nối được máy chủ tuyến đường OSRM"))

        try {
            val root = JSONObject(body)
            if (root.optString("code") != "Ok") {
                val msg = root.optString("message").ifBlank { "Không tìm thấy đường đi phù hợp" }
                return@withContext Result.failure(IllegalStateException(msg))
            }
            val routes = root.optJSONArray("routes")
            val firstRoute = routes?.optJSONObject(0)
                ?: return@withContext Result.failure(IllegalStateException("Không có tuyến đường trả về"))

            val totalDistance = firstRoute.optDouble("distance", 0.0).roundToInt().coerceAtLeast(0)
            // Slightly adjust motorcycle ETA (~12% faster in urban Vietnam traffic than car OSRM estimate)
            val rawDuration = firstRoute.optDouble("duration", 0.0)
            val totalDuration = (if (travelMode == TravelMode.MOTORCYCLE) rawDuration * 0.90 else rawDuration)
                .roundToInt()
                .coerceAtLeast(30)

            val polyline = mutableListOf<GeoPoint>()
            val coords = firstRoute.optJSONObject("geometry")?.optJSONArray("coordinates")
            if (coords != null) {
                for (i in 0 until coords.length()) {
                    val pair = coords.optJSONArray(i) ?: continue
                    if (pair.length() >= 2) {
                        polyline += GeoPoint(lat = pair.optDouble(1), lon = pair.optDouble(0))
                    }
                }
            }
            if (polyline.size < 2) {
                polyline.clear()
                polyline += origin
                polyline += destination
            }

            val parsedSteps = mutableListOf<RouteManeuverStep>()
            val legs = firstRoute.optJSONArray("legs")
            val firstLeg = legs?.optJSONObject(0)
            val stepsArray = firstLeg?.optJSONArray("steps")
            if (stepsArray != null) {
                for (i in 0 until stepsArray.length()) {
                    val stepObj = stepsArray.optJSONObject(i) ?: continue
                    val maneuverObj = stepObj.optJSONObject("maneuver") ?: continue
                    val mType = maneuverObj.optString("type")
                    val modifier = maneuverObj.optString("modifier")
                    val exitNum = maneuverObj.optInt("exit", 0)
                    val locArr = maneuverObj.optJSONArray("location")
                    val stepPoint = if (locArr != null && locArr.length() >= 2) {
                        GeoPoint(lat = locArr.optDouble(1), lon = locArr.optDouble(0))
                    } else {
                        origin
                    }
                    val roadName = stepObj.optString("name").trim()
                    val stepDist = stepObj.optDouble("distance", 0.0).roundToInt().coerceAtLeast(0)
                    val stepDur = stepObj.optDouble("duration", 0.0).roundToInt().coerceAtLeast(0)

                    val mappedManeuver = mapOsrmManeuver(mType, modifier)
                    val instructionVi = buildVietnameseInstruction(
                        maneuverType = mappedManeuver,
                        osrmType = mType,
                        roadName = roadName,
                        exitNumber = exitNum,
                        destinationName = destinationName
                    )

                    parsedSteps += RouteManeuverStep(
                        index = i,
                        maneuver = mappedManeuver,
                        instructionVi = instructionVi,
                        roadName = roadName.ifBlank { destinationName },
                        distanceMeters = stepDist,
                        durationSeconds = stepDur,
                        location = stepPoint
                    )
                }
            }

            if (parsedSteps.isEmpty()) {
                parsedSteps += RouteManeuverStep(
                    index = 0,
                    maneuver = ManeuverType.STRAIGHT,
                    instructionVi = "Tiếp tục theo tuyến đến $destinationName",
                    roadName = destinationName,
                    distanceMeters = totalDistance,
                    durationSeconds = totalDuration,
                    location = destination
                )
            }

            Result.success(
                ActiveMapRoute(
                    destinationName = destinationName,
                    origin = origin,
                    destination = destination,
                    polyline = polyline,
                    steps = parsedSteps,
                    totalDistanceMeters = totalDistance,
                    totalDurationSeconds = totalDuration
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun mapOsrmManeuver(type: String, modifier: String): ManeuverType {
        return when (type.lowercase(Locale.ROOT)) {
            "arrive" -> ManeuverType.ARRIVED
            "roundabout", "rotary", "roundabout turn" -> ManeuverType.ROUNDABOUT
            "depart", "continue", "new name" -> when (modifier.lowercase(Locale.ROOT)) {
                "left" -> ManeuverType.LEFT
                "right" -> ManeuverType.RIGHT
                "slight left" -> ManeuverType.SLIGHT_LEFT
                "slight right" -> ManeuverType.SLIGHT_RIGHT
                "sharp left" -> ManeuverType.SHARP_LEFT
                "sharp right" -> ManeuverType.SHARP_RIGHT
                "uturn" -> ManeuverType.U_TURN
                else -> ManeuverType.STRAIGHT
            }
            else -> when (modifier.lowercase(Locale.ROOT)) {
                "left" -> ManeuverType.LEFT
                "right" -> ManeuverType.RIGHT
                "slight left" -> ManeuverType.SLIGHT_LEFT
                "slight right" -> ManeuverType.SLIGHT_RIGHT
                "sharp left" -> ManeuverType.SHARP_LEFT
                "sharp right" -> ManeuverType.SHARP_RIGHT
                "uturn" -> ManeuverType.U_TURN
                "straight" -> ManeuverType.STRAIGHT
                else -> ManeuverType.STRAIGHT
            }
        }
    }

    private fun buildVietnameseInstruction(
        maneuverType: ManeuverType,
        osrmType: String,
        roadName: String,
        exitNumber: Int,
        destinationName: String
    ): String {
        val cleanRoad = roadName.trim()
        val hasRoad = cleanRoad.isNotEmpty()
        return when (maneuverType) {
            ManeuverType.ARRIVED -> "Đã đến $destinationName"
            ManeuverType.ROUNDABOUT -> {
                val exitPart = if (exitNumber > 0) ", đi lối ra thứ $exitNumber" else ""
                if (hasRoad) "Vào vòng xuyến$exitPart hướng $cleanRoad" else "Vào vòng xuyến$exitPart"
            }
            ManeuverType.LEFT -> if (hasRoad) "Rẽ trái vào $cleanRoad" else "Rẽ trái"
            ManeuverType.RIGHT -> if (hasRoad) "Rẽ phải vào $cleanRoad" else "Rẽ phải"
            ManeuverType.SLIGHT_LEFT -> if (hasRoad) "Chếch trái vào $cleanRoad" else "Đi chếch sang trái"
            ManeuverType.SLIGHT_RIGHT -> if (hasRoad) "Chếch phải vào $cleanRoad" else "Đi chếch sang phải"
            ManeuverType.SHARP_LEFT -> if (hasRoad) "Rẽ ngoặt trái vào $cleanRoad" else "Rẽ ngoặt trái"
            ManeuverType.SHARP_RIGHT -> if (hasRoad) "Rẽ ngoặt phải vào $cleanRoad" else "Rẽ ngoặt phải"
            ManeuverType.U_TURN -> if (hasRoad) "Quay đầu trên $cleanRoad" else "Quay đầu lại"
            ManeuverType.STRAIGHT, ManeuverType.UNKNOWN -> {
                if (osrmType.equals("depart", ignoreCase = true) && !hasRoad) {
                    "Tiếp tục theo tuyến"
                } else if (hasRoad) {
                    "Tiếp tục trên $cleanRoad"
                } else {
                    "Tiếp tục theo tuyến"
                }
            }
        }
    }

    private fun httpGetText(urlStr: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "application/json")
            }
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    fun distanceMeters(a: GeoPoint, b: GeoPoint): Double {
        val earthRadius = 6_371_000.0
        val dLat = Math.toRadians(b.lat - a.lat)
        val dLon = Math.toRadians(b.lon - a.lon)
        val lat1 = Math.toRadians(a.lat)
        val lat2 = Math.toRadians(b.lat)
        val sinLat = sin(dLat / 2.0).pow(2.0)
        val sinLon = sin(dLon / 2.0).pow(2.0)
        val h = sinLat + cos(lat1) * cos(lat2) * sinLon
        return 2.0 * earthRadius * atan2(sqrt(h), sqrt((1.0 - h).coerceAtLeast(0.0)))
    }

    fun formatDistanceVi(meters: Int): String {
        val clamped = meters.coerceAtLeast(0)
        return when {
            clamped < 1000 -> "${(clamped / 10) * 10} m"
            clamped < 10_000 -> String.format(Locale("vi", "VN"), "%.1f km", clamped / 1000.0)
            else -> "${(clamped / 1000.0).roundToInt()} km"
        }
    }

    fun formatDurationVi(seconds: Int): String {
        val mins = (seconds / 60.0).roundToInt().coerceAtLeast(1)
        return if (mins < 60) {
            "$mins phút"
        } else {
            val h = mins / 60
            val m = mins % 60
            if (m == 0) "$h giờ" else "$h giờ $m phút"
        }
    }
}
