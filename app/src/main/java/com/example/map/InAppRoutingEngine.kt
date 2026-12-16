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
 * Open-source place search & turn-by-turn routing engine with zero API keys required:
 * - Search: Photon (Komoot/OSM) primary for ultra-fast Vietnamese street & POI autocomplete,
 *   with OpenStreetMap Nominatim automatic fallback.
 * - Routing: OSRM multi-alternative turn-by-turn routing with Vietnamese maneuver generation.
 */
object InAppRoutingEngine {

    private const val USER_AGENT = "BandNav11/1.4 (Android; com.aistudio.bandnav.mxbvkp)"
    private const val CONNECT_TIMEOUT_MS = 7_500
    private const val READ_TIMEOUT_MS = 9_500

    suspend fun searchPlaces(
        query: String,
        biasLocation: GeoPoint? = null
    ): List<PlaceSearchResult> = withContext(Dispatchers.IO) {
        val cleaned = query.trim()
        if (cleaned.length < 2) return@withContext emptyList()

        // Primary: Photon (fast OpenStreetMap autocomplete biased to user GPS)
        val photonResults = searchPhoton(cleaned, biasLocation)
        if (photonResults.isNotEmpty()) return@withContext photonResults

        // Fallback: OpenStreetMap Nominatim
        searchNominatim(cleaned, biasLocation)
    }

    private fun searchPhoton(query: String, biasLocation: GeoPoint?): List<PlaceSearchResult> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val biasParam = if (biasLocation != null) {
            String.format(Locale.US, "&lat=%.5f&lon=%.5f", biasLocation.lat, biasLocation.lon)
        } else {
            ""
        }
        val urlStr = "https://photon.komoot.io/api/?q=$encoded&limit=8$biasParam"
        val body = httpGetText(urlStr) ?: return emptyList()
        return try {
            val features = JSONObject(body).optJSONArray("features") ?: return emptyList()
            val results = mutableListOf<PlaceSearchResult>()
            val seen = HashSet<String>()
            for (i in 0 until features.length()) {
                val feat = features.optJSONObject(i) ?: continue
                val coords = feat.optJSONObject("geometry")?.optJSONArray("coordinates") ?: continue
                if (coords.length() < 2) continue
                val lon = coords.optDouble(0)
                val lat = coords.optDouble(1)
                val props = feat.optJSONObject("properties") ?: continue

                val name = props.optString("name").trim()
                val house = props.optString("housenumber").trim()
                val street = props.optString("street").trim()
                val locality = props.optString("locality").ifBlank { props.optString("district") }.trim()
                val city = props.optString("city").ifBlank { props.optString("county") }.trim()
                val state = props.optString("state").trim()
                val country = props.optString("country").trim()

                val shortName = when {
                    name.isNotBlank() -> name
                    house.isNotBlank() && street.isNotBlank() -> "$house $street"
                    street.isNotBlank() -> street
                    locality.isNotBlank() -> locality
                    else -> query
                }
                val detailParts = listOf(
                    if (name.isNotBlank() && street.isNotBlank()) {
                        if (house.isNotBlank()) "$house $street" else street
                    } else {
                        ""
                    },
                    locality,
                    city,
                    state,
                    country
                ).filter { it.isNotBlank() && !it.equals(shortName, ignoreCase = true) }
                    .distinct()
                    .take(4)

                val addressDetail = detailParts.joinToString(", ").ifBlank { shortName }
                val dedupKey = "${shortName.lowercase()}|${addressDetail.lowercase()}"
                if (seen.add(dedupKey)) {
                    results += PlaceSearchResult(
                        displayName = if (addressDetail != shortName) "$shortName, $addressDetail" else shortName,
                        shortName = shortName,
                        addressDetail = addressDetail,
                        point = GeoPoint(lat, lon)
                    )
                }
            }
            results
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun searchNominatim(query: String, biasLocation: GeoPoint?): List<PlaceSearchResult> {
        val encoded = URLEncoder.encode(query, "UTF-8")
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
        val body = httpGetText(urlStr) ?: return emptyList()
        return try {
            val array = JSONArray(body)
            val results = mutableListOf<PlaceSearchResult>()
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val lat = obj.optString("lat").toDoubleOrNull() ?: continue
                val lon = obj.optString("lon").toDoubleOrNull() ?: continue
                val fullDisplay = obj.optString("display_name").trim()
                val nameField = obj.optString("name").trim()
                val parts = fullDisplay.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                val shortName = nameField.ifBlank { parts.firstOrNull() ?: query }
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

    /**
     * Computes up to 3 real alternative routes via OSRM for the selected travel mode.
     */
    suspend fun computeAlternativeRoutes(
        origin: GeoPoint,
        destination: GeoPoint,
        destinationName: String,
        destinationSubtitle: String,
        travelMode: TravelMode
    ): Result<List<ActiveMapRoute>> = withContext(Dispatchers.IO) {
        val profile = when (travelMode) {
            TravelMode.WALKING -> "foot"
            TravelMode.BICYCLING -> "bike"
            TravelMode.DRIVING, TravelMode.MOTORCYCLE -> "driving"
        }
        val urlStr = String.format(
            Locale.US,
            "https://router.project-osrm.org/route/v1/%s/%.6f,%.6f;%.6f,%.6f?alternatives=3&overview=full&geometries=geojson&steps=true",
            profile,
            origin.lon,
            origin.lat,
            destination.lon,
            destination.lat
        )

        val body = httpGetText(urlStr)
            ?: return@withContext Result.failure(IllegalStateException("Không kết nối được máy chủ tuyến đường"))

        try {
            val root = JSONObject(body)
            if (root.optString("code") != "Ok") {
                val msg = root.optString("message").ifBlank { "Không tìm thấy đường đi phù hợp" }
                return@withContext Result.failure(IllegalStateException(msg))
            }
            val routesArr = root.optJSONArray("routes")
            if (routesArr == null || routesArr.length() == 0) {
                return@withContext Result.failure(IllegalStateException("Không có tuyến đường trả về"))
            }

            val parsedRoutes = mutableListOf<ActiveMapRoute>()
            for (rIdx in 0 until minOf(3, routesArr.length())) {
                val routeObj = routesArr.optJSONObject(rIdx) ?: continue
                parsedRoutes += parseSingleOsrmRoute(
                    routeObj = routeObj,
                    origin = origin,
                    destination = destination,
                    destinationName = destinationName,
                    destinationSubtitle = destinationSubtitle,
                    travelMode = travelMode
                )
            }
            if (parsedRoutes.isEmpty()) {
                return@withContext Result.failure(IllegalStateException("Không phân tích được tuyến đường"))
            }

            val minDuration = parsedRoutes.minOf { it.totalDurationSeconds }
            val marked = parsedRoutes.mapIndexed { idx, r ->
                val fastest = r.totalDurationSeconds == minDuration &&
                    (idx == parsedRoutes.indexOfFirst { it.totalDurationSeconds == minDuration })
                r.copy(isFastest = fastest)
            }
            Result.success(marked)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun parseSingleOsrmRoute(
        routeObj: JSONObject,
        origin: GeoPoint,
        destination: GeoPoint,
        destinationName: String,
        destinationSubtitle: String,
        travelMode: TravelMode
    ): ActiveMapRoute {
        val totalDistance = routeObj.optDouble("distance", 0.0).roundToInt().coerceAtLeast(0)
        val rawDuration = routeObj.optDouble("duration", 0.0)
        // Adjust duration realistically for Vietnam motorbike / urban traffic speeds
        val adjustedDuration = when (travelMode) {
            TravelMode.MOTORCYCLE -> rawDuration * 0.92
            TravelMode.BICYCLING -> (totalDistance / 4.2).coerceAtLeast(rawDuration * 0.85)
            TravelMode.WALKING -> (totalDistance / 1.35).coerceAtLeast(rawDuration * 0.85)
            TravelMode.DRIVING -> rawDuration
        }.roundToInt().coerceAtLeast(60)

        val polyline = mutableListOf<GeoPoint>()
        val coords = routeObj.optJSONObject("geometry")?.optJSONArray("coordinates")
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
        val roadDistances = LinkedHashMap<String, Int>()
        val legs = routeObj.optJSONArray("legs")
        val firstLeg = legs?.optJSONObject(0)
        val legSummary = firstLeg?.optString("summary")?.trim().orEmpty()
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
                if (roadName.isNotBlank()) {
                    roadDistances[roadName] = (roadDistances[roadName] ?: 0) + stepDist
                }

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
                durationSeconds = adjustedDuration,
                location = destination
            )
        }

        val dominantRoad = legSummary.ifBlank {
            roadDistances.entries.maxByOrNull { it.value }?.key.orEmpty()
        }

        return ActiveMapRoute(
            destinationName = destinationName,
            destinationSubtitle = destinationSubtitle,
            viaRoad = dominantRoad,
            origin = origin,
            destination = destination,
            polyline = polyline,
            steps = parsedSteps,
            totalDistanceMeters = totalDistance,
            totalDurationSeconds = adjustedDuration
        )
    }

    /**
     * Estimates realistic per-mode durations from the primary route distance/duration so
     * all 4 mode chips (Ô tô, Xe máy, Xe đạp, Đi bộ) show live ETAs instantly without 4× network calls.
     */
    fun estimateModeDurations(primaryRoute: ActiveMapRoute, activeMode: TravelMode): Map<TravelMode, Int> {
        val dist = primaryRoute.totalDistanceMeters.coerceAtLeast(100)
        val carBase = when (activeMode) {
            TravelMode.DRIVING -> primaryRoute.totalDurationSeconds
            TravelMode.MOTORCYCLE -> (primaryRoute.totalDurationSeconds / 0.92).roundToInt()
            else -> (dist / 8.5).roundToInt().coerceAtLeast(60)
        }
        return mapOf(
            TravelMode.DRIVING to carBase.coerceAtLeast(60),
            TravelMode.MOTORCYCLE to (carBase * 0.92).roundToInt().coerceAtLeast(60),
            TravelMode.BICYCLING to (dist / 4.5).roundToInt().coerceAtLeast(60),
            TravelMode.WALKING to (dist / 1.35).roundToInt().coerceAtLeast(60)
        )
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
                instanceFollowRedirects = true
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
