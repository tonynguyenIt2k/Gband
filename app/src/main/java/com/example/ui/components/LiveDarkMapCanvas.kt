package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.map.ActiveMapRoute
import com.example.map.DarkMapTileLoader
import com.example.map.GeoPoint
import com.example.map.TrackedLocation
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sinh
import kotlin.math.tan

/**
 * Interactive Web-Mercator Dark/Light Map Canvas rendering live CartoDB street tiles,
 * vivid G-Navigation-style blue route polyline with crisp white border, destination pin,
 * and directional GPS navigation arrow puck.
 */
@Composable
fun LiveDarkMapCanvas(
    route: ActiveMapRoute?,
    userLocation: TrackedLocation?,
    darkMode: Boolean = true,
    interactive: Boolean = true,
    overviewMode: Boolean = false,
    recenterTrigger: Int = 0,
    initialZoom: Float = 16.0f,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val tileLoader = remember(context) { DarkMapTileLoader.getInstance(context) }
    val tileRevision by tileLoader.tileRevision.collectAsStateWithLifecycle()

    val defaultCenter = userLocation?.point
        ?: route?.origin
        ?: GeoPoint.DEFAULT_VIETNAM

    var centerPoint by remember { mutableStateOf(defaultCenter) }
    var zoomLevel by remember { mutableFloatStateOf(initialZoom) }
    var manualPanActive by remember { mutableStateOf(false) }

    // Recenter when user taps Recenter or when auto-following GPS
    LaunchedEffect(recenterTrigger, overviewMode) {
        manualPanActive = false
        if (overviewMode && route != null && route.polyline.size >= 2) {
            val bounds = computeBoundsCenterAndZoom(route.polyline)
            centerPoint = bounds.first
            zoomLevel = bounds.second
        } else {
            centerPoint = userLocation?.point ?: route?.origin ?: GeoPoint.DEFAULT_VIETNAM
            zoomLevel = initialZoom
        }
    }

    LaunchedEffect(userLocation?.point, route?.destinationName) {
        if (!manualPanActive && !overviewMode) {
            centerPoint = userLocation?.point ?: route?.origin ?: centerPoint
        } else if (!manualPanActive && overviewMode && route != null) {
            val bounds = computeBoundsCenterAndZoom(route.polyline)
            centerPoint = bounds.first
            zoomLevel = bounds.second
        }
    }

    val gestureModifier = if (interactive) {
        Modifier.pointerInput(Unit) {
            detectTransformGestures { _, pan, zoom, _ ->
                manualPanActive = true
                val newZoom = (zoomLevel + (zoom - 1f) * 2.2f).coerceIn(11f, 18.5f)
                zoomLevel = newZoom

                val scale = 256.0 * 2.0.pow(newZoom.toDouble())
                val centerWorld = latLonToWorldPx(centerPoint.lat, centerPoint.lon, scale)
                val updatedX = (centerWorld.first - pan.x).coerceIn(0.0, scale)
                val updatedY = (centerWorld.second - pan.y).coerceIn(0.0, scale)
                centerPoint = worldPxToLatLon(updatedX, updatedY, scale)
            }
        }
    } else {
        Modifier
    }

    val bgColor = if (darkMode) Color(0xFF1A1D22) else Color(0xFFEBE8E1)
    // Hue-preserving dark map matrix (invert + 180° hue-rotate + slate-navy floor):
    // Keeps rivers deep ocean blue, parks forest green, roads crisp, and street names bright white.
    val darkTileColorFilter = remember {
        ColorFilter.colorMatrix(
            ColorMatrix(
                floatArrayOf(
                     0.494f, -1.230f, -0.124f, 0f, 243f,
                    -0.366f, -0.370f, -0.124f, 0f, 246f,
                    -0.366f, -1.230f,  0.736f, 0f, 252f,
                     0.000f,  0.000f,  0.000f, 1f,   0f
                )
            )
        )
    }

    Box(
        modifier = modifier
            .background(bgColor)
            .then(gestureModifier)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            // Read tileRevision so Compose redraws immediately as tiles finish downloading
            @Suppress("UNUSED_VARIABLE")
            val rev = tileRevision

            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@Canvas

            val intZoom = zoomLevel.roundToInt().coerceIn(11, 18)
            val fractionalScale = 2.0.pow((zoomLevel - intZoom).toDouble()).toFloat()
            val tileDrawSize = 256f * fractionalScale
            val worldScale = 256.0 * 2.0.pow(zoomLevel.toDouble())

            val centerWorld = latLonToWorldPx(centerPoint.lat, centerPoint.lon, worldScale)
            val topLeftWorldX = centerWorld.first - w / 2.0
            val topLeftWorldY = centerWorld.second - h / 2.0

            val startTileX = floor(topLeftWorldX / tileDrawSize).toInt()
            val endTileX = ceil((topLeftWorldX + w) / tileDrawSize).toInt()
            val startTileY = floor(topLeftWorldY / tileDrawSize).toInt()
            val endTileY = ceil((topLeftWorldY + h) / tileDrawSize).toInt()

            // Subtle placeholder grid underneath tiles while network loads
            drawSubtleGrid(darkMode)

            val activeTileFilter = if (darkMode) darkTileColorFilter else null

            for (tx in startTileX..endTileX) {
                for (ty in startTileY..endTileY) {
                    val bmp: Bitmap? = tileLoader.getTileOrRequest(intZoom, tx, ty, darkMode)
                    if (bmp != null) {
                        val drawLeft = (tx * tileDrawSize - topLeftWorldX).roundToInt()
                        val drawTop = (ty * tileDrawSize - topLeftWorldY).roundToInt()
                        val tilePx = ceil(tileDrawSize).toInt() + 1
                        drawImage(
                            image = bmp.asImageBitmap(),
                            dstOffset = IntOffset(drawLeft, drawTop),
                            dstSize = IntSize(tilePx, tilePx),
                            colorFilter = activeTileFilter
                        )
                    }
                }
            }

            // Draw active route polyline (vivid blue + crisp white casing, matching G Navigation)
            if (route != null && route.polyline.size >= 2) {
                val routePath = Path()
                var started = false
                for (pt in route.polyline) {
                    val wp = latLonToWorldPx(pt.lat, pt.lon, worldScale)
                    val sx = (wp.first - topLeftWorldX).toFloat()
                    val sy = (wp.second - topLeftWorldY).toFloat()
                    if (!started) {
                        routePath.moveTo(sx, sy)
                        started = true
                    } else {
                        routePath.lineTo(sx, sy)
                    }
                }
                // Subtle shadow halo
                drawPath(
                    path = routePath,
                    color = Color(0x44000000),
                    style = Stroke(width = 16.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
                // Crisp white casing
                drawPath(
                    path = routePath,
                    color = Color.White,
                    style = Stroke(width = 11.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
                // Vivid navigation blue core
                drawPath(
                    path = routePath,
                    color = Color(0xFF1D7AFC),
                    style = Stroke(width = 7.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )

                // Destination marker pin
                val destWp = latLonToWorldPx(route.destination.lat, route.destination.lon, worldScale)
                val destOffset = Offset(
                    (destWp.first - topLeftWorldX).toFloat(),
                    (destWp.second - topLeftWorldY).toFloat()
                )
                drawCircle(Color.White, radius = 11.dp.toPx(), center = destOffset)
                drawCircle(Color(0xFFEF4444), radius = 8.dp.toPx(), center = destOffset)
                drawCircle(Color.White, radius = 3.dp.toPx(), center = destOffset)
            }

            // Draw live GPS user location puck / directional chevron
            val activePos = userLocation?.point ?: route?.origin ?: GeoPoint.DEFAULT_VIETNAM
            val userWp = latLonToWorldPx(activePos.lat, activePos.lon, worldScale)
            val userOffset = Offset(
                (userWp.first - topLeftWorldX).toFloat(),
                (userWp.second - topLeftWorldY).toFloat()
            )
            // Accuracy halo
            drawCircle(
                color = Color(0xFF1D7AFC).copy(alpha = 0.22f),
                radius = 22.dp.toPx(),
                center = userOffset
            )
            if (interactive && route != null) {
                // Navigation directional chevron arrow (matches Screenshot 02-14-49)
                rotate(degrees = userLocation?.bearingDeg ?: 0f, pivot = userOffset) {
                    val chevron = Path().apply {
                        moveTo(userOffset.x, userOffset.y - 15.dp.toPx())
                        lineTo(userOffset.x + 12.dp.toPx(), userOffset.y + 11.dp.toPx())
                        lineTo(userOffset.x, userOffset.y + 5.dp.toPx())
                        lineTo(userOffset.x - 12.dp.toPx(), userOffset.y + 11.dp.toPx())
                        close()
                    }
                    drawPath(
                        path = chevron,
                        color = Color.White,
                        style = Stroke(width = 4.dp.toPx(), join = StrokeJoin.Round)
                    )
                    drawPath(path = chevron, color = Color(0xFF1D7AFC))
                }
            } else {
                // Crisp white-bordered blue dot (matches Home card Screenshot 02-15-19)
                drawCircle(Color.White, radius = 10.dp.toPx(), center = userOffset)
                drawCircle(Color(0xFF1D7AFC), radius = 7.dp.toPx(), center = userOffset)
            }
        }
    }
}

private fun DrawScope.drawSubtleGrid(darkMode: Boolean) {
    val lineColor = if (darkMode) Color(0xFF262A32) else Color(0xFFD9D6CE)
    val step = 48.dp.toPx()
    var x = 0f
    while (x < size.width) {
        drawLine(lineColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
        x += step
    }
    var y = 0f
    while (y < size.height) {
        drawLine(lineColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
        y += step
    }
}

private fun latLonToWorldPx(lat: Double, lon: Double, worldScale: Double): Pair<Double, Double> {
    val clampedLat = lat.coerceIn(-85.05112878, 85.05112878)
    val x = (lon + 180.0) / 360.0 * worldScale
    val latRad = Math.toRadians(clampedLat)
    val y = (1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / PI) / 2.0 * worldScale
    return x to y
}

private fun worldPxToLatLon(x: Double, y: Double, worldScale: Double): GeoPoint {
    val lon = x / worldScale * 360.0 - 180.0
    val n = PI - 2.0 * PI * y / worldScale
    val lat = Math.toDegrees(atan(sinh(n)))
    return GeoPoint(lat.coerceIn(-85.0, 85.0), lon.coerceIn(-180.0, 180.0))
}

private fun computeBoundsCenterAndZoom(points: List<GeoPoint>): Pair<GeoPoint, Float> {
    var minLat = Double.MAX_VALUE
    var maxLat = -Double.MAX_VALUE
    var minLon = Double.MAX_VALUE
    var maxLon = -Double.MAX_VALUE
    for (p in points) {
        minLat = min(minLat, p.lat)
        maxLat = max(maxLat, p.lat)
        minLon = min(minLon, p.lon)
        maxLon = max(maxLon, p.lon)
    }
    val center = GeoPoint((minLat + maxLat) / 2.0, (minLon + maxLon) / 2.0)
    val span = max(maxLat - minLat, maxLon - minLon).coerceAtLeast(0.002)
    val approxZoom = (14.5 - ln(span / 0.02) / ln(2.0)).toFloat().coerceIn(11.5f, 16.5f)
    return center to approxZoom
}
