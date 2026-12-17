package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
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
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.map.ActiveMapRoute
import com.example.map.DarkMapTileLoader
import com.example.map.GeoPoint
import com.example.map.InAppRoutingEngine
import com.example.map.MapLayerStyle
import com.example.map.RouteManeuverStep
import com.example.map.TrackedLocation
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.tan

/**
 * Interactive Web-Mercator Map Canvas supporting Light street, Dark street (GPU hue-preserving
 * dark matrix), and Esri World Imagery satellite tiles, plus multi-route alternative polylines,
 * floating duration pills ("18 phút"), on-route white turn arrows, floating blue road-name callout
 * badges, destination pin, and directional GPS navigation arrow.
 */
@Composable
fun LiveDarkMapCanvas(
    route: ActiveMapRoute?,
    userLocation: TrackedLocation?,
    darkMode: Boolean = true,
    layerStyle: MapLayerStyle? = null,
    alternativeRoutes: List<ActiveMapRoute> = emptyList(),
    showRouteDurationPills: Boolean = false,
    activeStep: RouteManeuverStep? = null,
    isNavigating: Boolean = false,
    is3dPerspective: Boolean = false,
    interactive: Boolean = true,
    overviewMode: Boolean = false,
    recenterTrigger: Int = 0,
    initialZoom: Float = 16.0f,
    onCenterPointChanged: ((GeoPoint) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val resolvedLayer = layerStyle ?: if (darkMode) MapLayerStyle.DARK else MapLayerStyle.LIGHT
    val isDarkStyle = resolvedLayer == MapLayerStyle.DARK

    val context = LocalContext.current
    val tileLoader = remember(context) { DarkMapTileLoader.getInstance(context) }
    val tileRevision by tileLoader.tileRevision.collectAsStateWithLifecycle()

    val defaultCenter = userLocation?.point
        ?: route?.origin
        ?: GeoPoint.DEFAULT_VIETNAM

    var centerPoint by remember { mutableStateOf(defaultCenter) }
    var zoomLevel by remember { mutableFloatStateOf(initialZoom) }
    var manualPanActive by remember { mutableStateOf(false) }

    val targetZoom = if (is3dPerspective) (initialZoom + 0.85f).coerceAtMost(18.2f) else initialZoom

    // Fit bounds when in overview / route preview mode, or follow user GPS when navigating
    LaunchedEffect(recenterTrigger, overviewMode, is3dPerspective, route?.polyline?.size) {
        manualPanActive = false
        if (overviewMode && route != null && route.polyline.size >= 2) {
            val allPoints = buildList {
                addAll(route.polyline)
                alternativeRoutes.forEach { addAll(it.polyline) }
            }
            val bounds = computeBoundsCenterAndZoom(allPoints)
            centerPoint = bounds.first
            zoomLevel = bounds.second
        } else {
            centerPoint = userLocation?.point ?: route?.origin ?: GeoPoint.DEFAULT_VIETNAM
            zoomLevel = targetZoom
        }
        onCenterPointChanged?.invoke(centerPoint)
    }

    LaunchedEffect(userLocation?.point, route?.destinationName) {
        if (!manualPanActive && !overviewMode) {
            centerPoint = userLocation?.point ?: route?.origin ?: centerPoint
            onCenterPointChanged?.invoke(centerPoint)
        } else if (!manualPanActive && overviewMode && route != null) {
            val allPoints = buildList {
                addAll(route.polyline)
                alternativeRoutes.forEach { addAll(it.polyline) }
            }
            val bounds = computeBoundsCenterAndZoom(allPoints)
            centerPoint = bounds.first
            zoomLevel = bounds.second
        }
    }

    val gestureModifier = if (interactive) {
        Modifier.pointerInput(Unit) {
            detectTransformGestures { _, pan, zoom, _ ->
                manualPanActive = true
                val newZoom = (zoomLevel + (zoom - 1f) * 2.2f).coerceIn(10.5f, 18.5f)
                zoomLevel = newZoom

                val scale = 256.0 * 2.0.pow(newZoom.toDouble())
                val centerWorld = latLonToWorldPx(centerPoint.lat, centerPoint.lon, scale)
                val updatedX = (centerWorld.first - pan.x).coerceIn(0.0, scale)
                val updatedY = (centerWorld.second - pan.y).coerceIn(0.0, scale)
                val nextCenter = worldPxToLatLon(updatedX, updatedY, scale)
                centerPoint = nextCenter
                onCenterPointChanged?.invoke(nextCenter)
            }
        }
    } else {
        Modifier
    }

    val bgColor = when (resolvedLayer) {
        MapLayerStyle.DARK -> Color(0xFF1A1D22)
        MapLayerStyle.SATELLITE -> Color(0xFF141B17)
        MapLayerStyle.LIGHT -> Color(0xFFEDEAE2)
    }

    // Hue-preserving dark map matrix (invert + 180° hue-rotate + slate-navy floor)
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

    val pillBgPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    }
    val pillTextPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
    }

    Box(
        modifier = modifier
            .background(bgColor)
            .then(gestureModifier)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            @Suppress("UNUSED_VARIABLE")
            val rev = tileRevision

            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@Canvas

            val intZoom = zoomLevel.roundToInt().coerceIn(10, 18)
            val fractionalScale = 2.0.pow((zoomLevel - intZoom).toDouble()).toFloat()
            val tileDrawSize = 256f * fractionalScale
            val worldScale = 256.0 * 2.0.pow(zoomLevel.toDouble())

            val verticalAnchor = if (isNavigating && !overviewMode && !manualPanActive) {
                if (is3dPerspective) 0.56f else 0.50f
            } else {
                0.50f
            }

            val centerWorld = latLonToWorldPx(centerPoint.lat, centerPoint.lon, worldScale)
            val topLeftWorldX = centerWorld.first - w / 2.0
            val topLeftWorldY = centerWorld.second - h * verticalAnchor

            val startTileX = floor(topLeftWorldX / tileDrawSize).toInt()
            val endTileX = ceil((topLeftWorldX + w) / tileDrawSize).toInt()
            val startTileY = floor(topLeftWorldY / tileDrawSize).toInt()
            val endTileY = ceil((topLeftWorldY + h) / tileDrawSize).toInt()

            drawSubtleGrid(isDarkStyle || resolvedLayer == MapLayerStyle.SATELLITE)

            val activeTileFilter = if (isDarkStyle) darkTileColorFilter else null

            for (tx in startTileX..endTileX) {
                for (ty in startTileY..endTileY) {
                    val bmp: Bitmap? = tileLoader.getTileOrRequest(intZoom, tx, ty, resolvedLayer)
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

            // 1. Draw unselected alternative routes first (slate-gray line + dark outline)
            for (alt in alternativeRoutes) {
                if (alt === route || alt.polyline.size < 2) continue
                val altPath = buildScreenPath(alt.polyline, worldScale, topLeftWorldX, topLeftWorldY)
                drawPath(
                    path = altPath,
                    color = Color(0xFF334155),
                    style = Stroke(width = 10.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
                drawPath(
                    path = altPath,
                    color = Color(0xFF788597),
                    style = Stroke(width = 6.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
            }

            // 2. Draw primary selected route on top (vivid blue + crisp white casing)
            if (route != null && route.polyline.size >= 2) {
                val routePath = buildScreenPath(route.polyline, worldScale, topLeftWorldX, topLeftWorldY)
                drawPath(
                    path = routePath,
                    color = Color(0x30000000),
                    style = Stroke(width = if (isNavigating) 19.dp.toPx() else 15.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
                drawPath(
                    path = routePath,
                    color = Color.White,
                    style = Stroke(width = if (isNavigating) 14.dp.toPx() else 11.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
                drawPath(
                    path = routePath,
                    color = Color(0xFF1D7AFC),
                    style = Stroke(width = if (isNavigating) 10.dp.toPx() else 7.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )

                // Active Navigation overlays: white directional turn arrow on corner + blue road callout pill
                if (isNavigating) {
                    val stepTarget = activeStep?.location ?: route.steps.getOrNull(1)?.location
                    if (stepTarget != null) {
                        val nearestIdx = findNearestPolylineIndex(route.polyline, stepTarget)
                        val prevPt = route.polyline[(nearestIdx - 1).coerceAtLeast(0)]
                        val turnPt = route.polyline[nearestIdx]
                        val nextPt = route.polyline[(nearestIdx + 1).coerceAtMost(route.polyline.lastIndex)]

                        val prevScreen = toScreenOffset(prevPt, worldScale, topLeftWorldX, topLeftWorldY)
                        val turnScreen = toScreenOffset(turnPt, worldScale, topLeftWorldX, topLeftWorldY)
                        val nextScreen = toScreenOffset(nextPt, worldScale, topLeftWorldX, topLeftWorldY)

                        drawOnRouteWhiteTurnArrow(prevScreen, turnScreen, nextScreen)

                        val roadLabel = activeStep?.roadName
                            ?.takeIf { it.isNotBlank() && it != route.destinationName }
                            ?: route.viaRoad
                        if (roadLabel.isNotBlank()) {
                            val anchorScreen = Offset(
                                (turnScreen.x + nextScreen.x) / 2f,
                                (turnScreen.y + nextScreen.y) / 2f
                            )
                            drawRoadCalloutPill(
                                anchor = anchorScreen,
                                roadName = roadLabel,
                                bgPaint = pillBgPaint,
                                textPaint = pillTextPaint
                            )
                        }
                    }
                }

                // Floating duration pills on route preview ("18 phút" blue & gray pills)
                if (showRouteDurationPills) {
                    for (alt in alternativeRoutes) {
                        if (alt === route || alt.polyline.size < 2) continue
                        val midPt = alt.polyline[alt.polyline.size / 2]
                        val midScreen = toScreenOffset(midPt, worldScale, topLeftWorldX, topLeftWorldY)
                        drawRouteDurationPill(
                            center = midScreen,
                            label = InAppRoutingEngine.formatDurationVi(alt.totalDurationSeconds),
                            bgColorArgb = 0xFF475569.toInt(),
                            bgPaint = pillBgPaint,
                            textPaint = pillTextPaint
                        )
                    }
                    val primaryMid = route.polyline[route.polyline.size / 2]
                    val primaryScreen = toScreenOffset(primaryMid, worldScale, topLeftWorldX, topLeftWorldY)
                    drawRouteDurationPill(
                        center = primaryScreen,
                        label = InAppRoutingEngine.formatDurationVi(route.totalDurationSeconds),
                        bgColorArgb = 0xFF1D7AFC.toInt(),
                        bgPaint = pillBgPaint,
                        textPaint = pillTextPaint
                    )
                }

                // Destination marker pin (red circle with white ring)
                val destOffset = toScreenOffset(route.destination, worldScale, topLeftWorldX, topLeftWorldY)
                drawCircle(Color.White, radius = 11.dp.toPx(), center = destOffset)
                drawCircle(Color(0xFFDC2626), radius = 8.dp.toPx(), center = destOffset)
            }

            // 3. Draw live GPS user location puck / directional chevron
            val activePos = userLocation?.point ?: route?.origin ?: GeoPoint.DEFAULT_VIETNAM
            val userOffset = toScreenOffset(activePos, worldScale, topLeftWorldX, topLeftWorldY)
            drawCircle(
                color = Color(0xFF1D7AFC).copy(alpha = 0.22f),
                radius = 24.dp.toPx(),
                center = userOffset
            )
            if (interactive) {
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
                drawCircle(Color.White, radius = 10.dp.toPx(), center = userOffset)
                drawCircle(Color(0xFF1D7AFC), radius = 7.dp.toPx(), center = userOffset)
            }
        }
    }
}

private fun toScreenOffset(
    point: GeoPoint,
    worldScale: Double,
    topLeftWorldX: Double,
    topLeftWorldY: Double
): Offset {
    val wp = latLonToWorldPx(point.lat, point.lon, worldScale)
    return Offset(
        (wp.first - topLeftWorldX).toFloat(),
        (wp.second - topLeftWorldY).toFloat()
    )
}

private fun findNearestPolylineIndex(polyline: List<GeoPoint>, target: GeoPoint): Int {
    var bestIdx = 0
    var bestDist = Double.MAX_VALUE
    for (i in polyline.indices) {
        val d = InAppRoutingEngine.distanceMeters(polyline[i], target)
        if (d < bestDist) {
            bestDist = d
            bestIdx = i
        }
    }
    return bestIdx
}

private fun DrawScope.drawOnRouteWhiteTurnArrow(
    prev: Offset,
    turn: Offset,
    next: Offset
) {
    val segLen = 20.dp.toPx()
    val inDx = turn.x - prev.x
    val inDy = turn.y - prev.y
    val inLen = hypot(inDx.toDouble(), inDy.toDouble()).toFloat()

    val outDx = next.x - turn.x
    val outDy = next.y - turn.y
    val outLen = hypot(outDx.toDouble(), outDy.toDouble()).toFloat()
    if (outLen < 1f) return

    val uxOut = outDx / outLen
    val uyOut = outDy / outLen

    val startPt = if (inLen >= 1f) {
        Offset(turn.x - (inDx / inLen) * segLen, turn.y - (inDy / inLen) * segLen)
    } else {
        Offset(turn.x - uxOut * segLen, turn.y - uyOut * segLen)
    }
    val tipPt = Offset(turn.x + uxOut * segLen, turn.y + uyOut * segLen)

    val stemPath = Path().apply {
        moveTo(startPt.x, startPt.y)
        lineTo(turn.x, turn.y)
        lineTo(tipPt.x, tipPt.y)
    }
    drawPath(
        path = stemPath,
        color = Color(0xFF0F172A).copy(alpha = 0.25f),
        style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
    drawPath(
        path = stemPath,
        color = Color.White,
        style = Stroke(width = 4.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
    )

    val headLen = 10.dp.toPx()
    val angle = atan2(uyOut.toDouble(), uxOut.toDouble())
    val wing1 = Offset(
        tipPt.x - headLen * cos(angle - 0.58).toFloat(),
        tipPt.y - headLen * sin(angle - 0.58).toFloat()
    )
    val wing2 = Offset(
        tipPt.x - headLen * cos(angle + 0.58).toFloat(),
        tipPt.y - headLen * sin(angle + 0.58).toFloat()
    )
    val arrowHead = Path().apply {
        moveTo(tipPt.x, tipPt.y)
        lineTo(wing1.x, wing1.y)
        lineTo(wing2.x, wing2.y)
        close()
    }
    drawPath(path = arrowHead, color = Color.White)
}

private fun DrawScope.drawRoadCalloutPill(
    anchor: Offset,
    roadName: String,
    bgPaint: Paint,
    textPaint: Paint
) {
    val label = if (roadName.length > 26) roadName.take(25) + "…" else roadName
    textPaint.textSize = 12.5.dp.toPx()
    val textW = textPaint.measureText(label)
    val padH = 12.dp.toPx()
    val pillW = textW + padH * 2f
    val pillH = 28.dp.toPx()
    val stemH = 20.dp.toPx()

    val pillCenterX = anchor.x.coerceIn(pillW / 2f + 12.dp.toPx(), size.width - pillW / 2f - 12.dp.toPx())
    val pillCenterY = (anchor.y - stemH - pillH / 2f).coerceAtLeast(pillH + 80.dp.toPx())

    // Stem connecting pill to road anchor
    drawLine(
        color = Color.White,
        start = Offset(anchor.x, anchor.y),
        end = Offset(pillCenterX, pillCenterY + pillH / 2f),
        strokeWidth = 2.5.dp.toPx(),
        cap = StrokeCap.Round
    )
    drawCircle(color = Color.White, radius = 4.5.dp.toPx(), center = anchor)
    drawCircle(color = Color(0xFF1D7AFC), radius = 2.5.dp.toPx(), center = anchor)

    val rect = RectF(
        pillCenterX - pillW / 2f,
        pillCenterY - pillH / 2f,
        pillCenterX + pillW / 2f,
        pillCenterY + pillH / 2f
    )
    drawIntoCanvas { canvas ->
        val native = canvas.nativeCanvas
        bgPaint.color = 0x33000000
        native.drawRoundRect(
            RectF(rect.left, rect.top + 2.dp.toPx(), rect.right, rect.bottom + 2.dp.toPx()),
            pillH / 2f,
            pillH / 2f,
            bgPaint
        )
        bgPaint.color = 0xFF1D7AFC.toInt()
        native.drawRoundRect(rect, pillH / 2f, pillH / 2f, bgPaint)
        val baseline = pillCenterY - (textPaint.descent() + textPaint.ascent()) / 2f
        native.drawText(label, pillCenterX, baseline, textPaint)
    }
}

private fun buildScreenPath(
    points: List<GeoPoint>,
    worldScale: Double,
    topLeftWorldX: Double,
    topLeftWorldY: Double
): Path {
    val path = Path()
    var started = false
    for (pt in points) {
        val wp = latLonToWorldPx(pt.lat, pt.lon, worldScale)
        val sx = (wp.first - topLeftWorldX).toFloat()
        val sy = (wp.second - topLeftWorldY).toFloat()
        if (!started) {
            path.moveTo(sx, sy)
            started = true
        } else {
            path.lineTo(sx, sy)
        }
    }
    return path
}

private fun DrawScope.drawRouteDurationPill(
    center: Offset,
    label: String,
    bgColorArgb: Int,
    bgPaint: Paint,
    textPaint: Paint
) {
    textPaint.textSize = 13.dp.toPx()
    val textWidth = textPaint.measureText(label)
    val padH = 12.dp.toPx()
    val pillW = textWidth + padH * 2f
    val pillH = 28.dp.toPx()
    val rect = RectF(
        center.x - pillW / 2f,
        center.y - pillH / 2f,
        center.x + pillW / 2f,
        center.y + pillH / 2f
    )
    drawIntoCanvas { canvas ->
        val native = canvas.nativeCanvas
        bgPaint.color = 0x33000000
        native.drawRoundRect(
            RectF(rect.left, rect.top + 2.dp.toPx(), rect.right, rect.bottom + 2.dp.toPx()),
            pillH / 2f,
            pillH / 2f,
            bgPaint
        )
        bgPaint.color = bgColorArgb
        native.drawRoundRect(rect, pillH / 2f, pillH / 2f, bgPaint)
        val baseline = center.y - (textPaint.descent() + textPaint.ascent()) / 2f
        native.drawText(label, center.x, baseline, textPaint)
    }
}

private fun DrawScope.drawSubtleGrid(dark: Boolean) {
    val lineColor = if (dark) Color(0xFF262A32) else Color(0xFFD9D6CE)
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
    val latSpan = (maxLat - minLat).coerceAtLeast(0.002)
    val center = GeoPoint(((minLat + maxLat) / 2.0) - latSpan * 0.14, (minLon + maxLon) / 2.0)
    val span = max(latSpan, maxLon - minLon).coerceAtLeast(0.002)
    val approxZoom = (14.2 - ln(span / 0.02) / ln(2.0)).toFloat().coerceIn(11.0f, 16.0f)
    return center to approxZoom
}
