package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.NorthEast
import androidx.compose.material.icons.rounded.NorthWest
import androidx.compose.material.icons.rounded.RoundaboutRight
import androidx.compose.material.icons.rounded.TurnLeft
import androidx.compose.material.icons.rounded.TurnRight
import androidx.compose.material.icons.rounded.TurnSharpLeft
import androidx.compose.material.icons.rounded.TurnSharpRight
import androidx.compose.material.icons.rounded.UTurnLeft
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.model.BandDisplayMode
import com.example.model.BandInterfaceConfig
import com.example.model.HeaderInfoOption
import com.example.model.ManeuverType
import com.example.model.MapThemeStyle
import com.example.model.NavigationStep
import com.example.model.SpeedDisplayOption
import com.example.model.WatchDeviceType
import com.example.ui.theme.BadgeBlue
import com.example.ui.theme.EmeraldGlow
import com.example.ui.theme.SpaceGroteskFamily
import com.example.util.MapsNotificationParser
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun MiBandMapPillCanvas(
    config: BandInterfaceConfig,
    navigationStep: NavigationStep,
    stripDiacritics: Boolean,
    modifier: Modifier = Modifier,
    watchDeviceType: WatchDeviceType = WatchDeviceType.XIAOMI_BAND_11
) {
    val rotation by animateFloatAsState(
        targetValue = config.wristOrientation.rotationDegrees,
        animationSpec = spring(),
        label = "wrist_rotation"
    )

    val isDarkMap = config.mapThemeStyle == MapThemeStyle.DARK
    val activeManeuver = if (navigationStep.isActive) navigationStep.maneuver else ManeuverType.LEFT
    val rawDistance = if (navigationStep.isActive && navigationStep.distanceText.isNotBlank()) {
        navigationStep.distanceText
    } else {
        if (isDarkMap) "20 m" else "150 m"
    }
    val rawStreet = if (navigationStep.isActive) {
        navigationStep.roadName.ifBlank { navigationStep.instruction.ifBlank { "Đường Nguyễn Trung Trực" } }
    } else {
        if (isDarkMap) "Đường Nguyễn Trung Trực" else "Nguyễn Huệ"
    }
    val streetDisplay = if (stripDiacritics) {
        MapsNotificationParser.stripVietnameseDiacritics(rawStreet)
    } else {
        rawStreet
    }

    val liveClock = remember(navigationStep.timestampMs) {
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
    }
    val etaDisplay = navigationStep.etaText.ifBlank { "8 phút" }

    val headerText = when (config.headerInfo) {
        HeaderInfoOption.CLOCK -> liveClock
        HeaderInfoOption.ETA -> etaDisplay
        HeaderInfoOption.CLOCK_AND_ETA -> "$liveClock · $etaDisplay"
        HeaderInfoOption.HIDDEN -> ""
    }

    val isHonorWatch2Pro = watchDeviceType == WatchDeviceType.HONOR_CHOICE_WATCH
    val outerShape = if (isHonorWatch2Pro) RoundedCornerShape(24.dp) else RoundedCornerShape(percent = 50)
    val innerShape = if (isHonorWatch2Pro) RoundedCornerShape(18.dp) else RoundedCornerShape(percent = 50)
    val watchAspectRatio = if (isHonorWatch2Pro) 390f / 450f else 0.47f

    // Hardware Frame: Honor Choice Watch 2 Pro (1.97" 390x450 + rotating crown) or Mi Band 11 pill
    Box(
        modifier = modifier
            .rotate(rotation),
        contentAlignment = Alignment.Center
    ) {
        if (isHonorWatch2Pro) {
            // Physical rotating crown on the right edge of Honor Choice Watch 2 Pro
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .offset(x = 4.dp, y = (-18).dp)
                    .width(7.dp)
                    .height(26.dp)
                    .clip(RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp))
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color(0xFF9CA3AF), Color(0xFF4B5563), Color(0xFF6B7280))
                        )
                    )
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(watchAspectRatio)
                .shadow(14.dp, outerShape, clip = false)
                .clip(outerShape)
                .background(if (isHonorWatch2Pro) Color(0xFF1A1D24) else Color(0xFF15161A))
                .border(
                    width = if (isHonorWatch2Pro) 2.5.dp else 2.dp,
                    brush = Brush.linearGradient(
                        colors = listOf(Color(0xFF8B95A5), Color(0xFF1F242D), Color(0xFF5A6373))
                    ),
                    shape = outerShape
                )
                .padding(if (isHonorWatch2Pro) 6.dp else 7.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(innerShape)
                    .background(Color(0xFF06080C))
            ) {
                AnimatedContent(
                    targetState = config.displayMode,
                    transitionSpec = { fadeIn(tween(220)).togetherWith(fadeOut(tween(180))) },
                    label = "band_mode_switch"
                ) { mode ->
                    if (mode == BandDisplayMode.MAP) {
                        MapModeBandFace(
                            config = config,
                            isDarkMap = isDarkMap,
                            isWideWatch = isHonorWatch2Pro,
                            maneuver = activeManeuver,
                            distanceText = rawDistance,
                            streetText = streetDisplay,
                            headerText = headerText
                        )
                    } else {
                        TextModeBandFace(
                            config = config,
                            maneuver = activeManeuver,
                            distanceText = rawDistance,
                            streetText = streetDisplay,
                            headerText = headerText
                        )
                    }
                }

                if (config.brightness.dimOverlayAlpha > 0f) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = config.brightness.dimOverlayAlpha))
                    )
                }
            }
        }
    }
}

@Composable
private fun MapModeBandFace(
    config: BandInterfaceConfig,
    isDarkMap: Boolean,
    isWideWatch: Boolean,
    maneuver: ManeuverType,
    distanceText: String,
    streetText: String,
    headerText: String
) {
    val zoomScale = config.mapQualityZoom.zoomScale
    val fontScale = config.fontScale.scaleFactor

    Box(modifier = Modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            // Map base background: Deep Matte Charcoal (real Mi Band 11 photo) vs Daylight Cream
            drawRect(color = if (isDarkMap) Color(0xFF1E2126) else Color(0xFFF3F1EC))

            scale(scale = zoomScale, pivot = Offset(w * 0.5f, h * 0.45f)) {
                if (isDarkMap) {
                    // Subtle dark matte urban blocks
                    val blockDark = Color(0xFF252930)
                    drawRoundRect(blockDark, Offset(w * 0.05f, h * 0.12f), Size(w * 0.38f, h * 0.22f), CornerRadius(10f, 10f))
                    drawRoundRect(blockDark, Offset(w * 0.06f, h * 0.52f), Size(w * 0.34f, h * 0.16f), CornerRadius(10f, 10f))

                    // Crisp dark-mode gray intersecting avenues (matching the wrist photo triangle road!)
                    val grayRoad = Color(0xFF4D535F)
                    val trianglePath = Path().apply {
                        moveTo(w * 0.50f, h * 0.45f)
                        lineTo(w * 0.86f, h * 0.33f)
                        lineTo(w * 0.88f, h * 0.72f)
                    }
                    drawPath(
                        path = trianglePath,
                        color = grayRoad,
                        style = Stroke(width = w * 0.048f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                    drawLine(grayRoad, Offset(-w * 0.05f, h * 0.45f), Offset(w * 1.05f, h * 0.45f), strokeWidth = w * 0.075f)
                    drawLine(grayRoad, Offset(w * 0.52f, h * 0.30f), Offset(w * 0.52f, h * 0.85f), strokeWidth = w * 0.078f)
                } else {
                    // Crisp daylight map (Screenshot 2)
                    drawRoundRect(Color(0xFFF6DFE4), Offset(w * 0.60f, h * 0.08f), Size(w * 0.48f, h * 0.62f), CornerRadius(12f, 12f))
                    drawRoundRect(Color(0xFFE3F2E6), Offset(-w * 0.05f, h * 0.06f), Size(w * 0.36f, h * 0.22f), CornerRadius(10f, 10f))
                    val blockLight = Color(0xFFEAE7E0)
                    drawRoundRect(blockLight, Offset(w * 0.06f, h * 0.42f), Size(w * 0.24f, h * 0.14f), CornerRadius(6f, 6f))
                    drawRoundRect(blockLight, Offset(w * 0.08f, h * 0.59f), Size(w * 0.28f, h * 0.12f), CornerRadius(6f, 6f))
                    drawLine(Color.White, Offset(-w * 0.1f, h * 0.45f), Offset(w * 1.1f, h * 0.45f), strokeWidth = w * 0.085f)
                    drawLine(Color.White, Offset(w * 0.52f, -h * 0.05f), Offset(w * 0.52f, h * 1.05f), strokeWidth = w * 0.095f)
                    drawLine(Color.White, Offset(-w * 0.05f, h * 0.60f), Offset(w * 1.05f, h * 0.55f), strokeWidth = w * 0.036f)
                }

                // Active Google Maps Blue Route Line with crisp white outline (matches wrist photo!)
                val routePath = Path().apply {
                    moveTo(w * 0.52f, h * 0.66f)
                    lineTo(w * 0.52f, h * 0.45f)
                    when (maneuver) {
                        ManeuverType.RIGHT, ManeuverType.SLIGHT_RIGHT, ManeuverType.SHARP_RIGHT ->
                            lineTo(w * 1.05f, h * 0.45f)
                        ManeuverType.STRAIGHT, ManeuverType.ARRIVED ->
                            lineTo(w * 0.52f, h * 0.14f)
                        else ->
                            lineTo(-w * 0.05f, h * 0.45f)
                    }
                }
                drawPath(
                    path = routePath,
                    color = if (isDarkMap) Color.White else Color(0xFF1557C0),
                    style = Stroke(width = w * 0.105f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
                drawPath(
                    path = routePath,
                    color = Color(0xFF2563EB),
                    style = Stroke(width = w * 0.075f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                )

                // Crisp white directional turn elbow arrow
                val arrowPath = Path().apply {
                    when (maneuver) {
                        ManeuverType.RIGHT, ManeuverType.SLIGHT_RIGHT, ManeuverType.SHARP_RIGHT -> {
                            moveTo(w * 0.52f, h * 0.53f)
                            lineTo(w * 0.52f, h * 0.45f)
                            lineTo(w * 0.72f, h * 0.45f)
                        }
                        ManeuverType.STRAIGHT, ManeuverType.ARRIVED -> {
                            moveTo(w * 0.52f, h * 0.53f)
                            lineTo(w * 0.52f, h * 0.30f)
                        }
                        else -> {
                            moveTo(w * 0.52f, h * 0.53f)
                            lineTo(w * 0.52f, h * 0.45f)
                            lineTo(w * 0.34f, h * 0.45f)
                        }
                    }
                }
                drawPath(
                    path = arrowPath,
                    color = Color.White,
                    style = Stroke(width = w * 0.036f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                )

                val tipPath = Path().apply {
                    when (maneuver) {
                        ManeuverType.RIGHT, ManeuverType.SLIGHT_RIGHT, ManeuverType.SHARP_RIGHT -> {
                            moveTo(w * 0.80f, h * 0.45f)
                            lineTo(w * 0.69f, h * 0.405f)
                            lineTo(w * 0.69f, h * 0.495f)
                            close()
                        }
                        ManeuverType.STRAIGHT, ManeuverType.ARRIVED -> {
                            moveTo(w * 0.52f, h * 0.25f)
                            lineTo(w * 0.44f, h * 0.33f)
                            lineTo(w * 0.60f, h * 0.33f)
                            close()
                        }
                        else -> {
                            moveTo(w * 0.26f, h * 0.45f)
                            lineTo(w * 0.37f, h * 0.405f)
                            lineTo(w * 0.37f, h * 0.495f)
                            close()
                        }
                    }
                }
                drawPath(path = tipPath, color = Color.White)
            }
        }

        // Subtle vertical side street name on dark map (like "Dương Lịch" in wrist photo)
        if (isDarkMap) {
            Text(
                text = "Dương Lịch",
                color = Color.White.copy(alpha = 0.78f),
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .offset(x = 18.dp, y = 26.dp)
                    .rotate(-90f)
            )
        }

        // Top Clock / ETA
        if (headerText.isNotEmpty()) {
            if (isDarkMap) {
                Text(
                    text = headerText,
                    color = Color.White,
                    fontSize = (13.5f * fontScale).sp,
                    fontFamily = SpaceGroteskFamily,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 10.dp)
                )
            } else {
                Surface(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 6.dp),
                    shape = RoundedCornerShape(50),
                    color = Color(0x9E262629)
                ) {
                    Text(
                        text = headerText,
                        color = Color.White,
                        fontSize = (12.5f * fontScale).sp,
                        fontFamily = SpaceGroteskFamily,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)
                    )
                }
            }
        }

        // Speed Limit Sign (50) + Optional Live Speed Circle
        if (config.speedDisplay != SpeedDisplayOption.OFF) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = 10.dp, top = 40.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .shadow(3.dp, CircleShape)
                        .clip(CircleShape)
                        .background(Color.White)
                        .border(3.dp, Color(0xFFDC2626), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "50",
                        color = Color(0xFF111827),
                        fontSize = 13.sp,
                        fontFamily = SpaceGroteskFamily,
                        fontWeight = FontWeight.Bold
                    )
                }

                if (!isDarkMap) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .shadow(4.dp, CircleShape)
                            .clip(CircleShape)
                            .background(BadgeBlue),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "34",
                                color = Color.White,
                                fontSize = 13.sp,
                                lineHeight = 13.sp,
                                fontFamily = SpaceGroteskFamily,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "km/h",
                                color = Color.White.copy(alpha = 0.9f),
                                fontSize = 7.5.sp,
                                lineHeight = 8.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }

        // White GPS Arrow Puck sitting directly on the blue route
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(
                    bottom = when {
                        isWideWatch -> 64.dp
                        isDarkMap -> 106.dp
                        else -> 86.dp
                    }
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .shadow(4.dp, CircleShape)
                    .clip(CircleShape)
                    .background(Color.White)
                    .border(1.5.dp, Color(0xFFCBD5E1), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Navigation,
                    contentDescription = null,
                    tint = Color(0xFF2563EB),
                    modifier = Modifier.size(18.dp)
                )
            }

            if (!isDarkMap && config.speedDisplay == SpeedDisplayOption.SPEED_AND_CAMERA) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = Color(0xFF111114),
                    border = BorderStroke(1.2.dp, Color(0xFFFACC15))
                ) {
                    Text(
                        text = "Camera 350 m",
                        color = Color.White,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp)
                    )
                }
            }
        }

        // Bottom Pure-Black AMOLED Turn Instruction Vignette (matches wrist photo!)
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        colors = if (isDarkMap) {
                            listOf(
                                Color.Transparent,
                                Color(0xE6050608),
                                Color(0xFF000000)
                            )
                        } else {
                            listOf(
                                Color(0xD6181A1F),
                                Color(0xF20D0F14)
                            )
                        }
                    )
                )
                .padding(start = 10.dp, end = 10.dp, top = if (isDarkMap) 22.dp else 12.dp, bottom = 14.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = bandManeuverIcon(maneuver),
                        contentDescription = stringResource(R.string.cd_maneuver_arrow),
                        tint = Color.White,
                        modifier = Modifier.size((25f * fontScale).dp)
                    )
                    Spacer(modifier = Modifier.size(4.dp))
                    Text(
                        text = distanceText,
                        color = Color.White,
                        fontFamily = SpaceGroteskFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = (19f * fontScale).sp,
                        maxLines = 1
                    )
                }
                Text(
                    text = streetText,
                    color = Color(0xFFE5E7EB),
                    fontSize = (11.5f * fontScale).sp,
                    lineHeight = (14f * fontScale).sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(4.dp))
            }
        }
    }
}

@Composable
private fun TextModeBandFace(
    config: BandInterfaceConfig,
    maneuver: ManeuverType,
    distanceText: String,
    streetText: String,
    headerText: String
) {
    val fontScale = config.fontScale.scaleFactor

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF04060A))
            .padding(horizontal = 12.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        if (headerText.isNotEmpty()) {
            Text(
                text = headerText,
                color = Color(0xFF94A3B8),
                fontFamily = SpaceGroteskFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = (12f * fontScale).sp,
                maxLines = 1
            )
        } else {
            Spacer(modifier = Modifier.height(10.dp))
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = bandManeuverIcon(maneuver),
                contentDescription = stringResource(R.string.cd_maneuver_arrow),
                tint = EmeraldGlow,
                modifier = Modifier.size((62f * fontScale).dp)
            )
            Text(
                text = distanceText,
                color = Color.White,
                fontFamily = SpaceGroteskFamily,
                fontWeight = FontWeight.Bold,
                fontSize = (24f * fontScale).sp,
                maxLines = 1
            )
            Text(
                text = streetText,
                color = Color(0xFFD1D5DB),
                fontSize = (13f * fontScale).sp,
                fontWeight = FontWeight.Medium,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (config.speedDisplay != SpeedDisplayOption.OFF) {
            Surface(
                shape = RoundedCornerShape(50),
                color = BadgeBlue.copy(alpha = 0.22f)
            ) {
                Text(
                    text = "34 km/h",
                    color = Color(0xFF93C5FD),
                    fontFamily = SpaceGroteskFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                )
            }
        } else {
            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

private fun bandManeuverIcon(type: ManeuverType): ImageVector = when (type) {
    ManeuverType.STRAIGHT -> Icons.Rounded.Navigation
    ManeuverType.LEFT -> Icons.Rounded.TurnLeft
    ManeuverType.RIGHT -> Icons.Rounded.TurnRight
    ManeuverType.SLIGHT_LEFT -> Icons.Rounded.NorthWest
    ManeuverType.SLIGHT_RIGHT -> Icons.Rounded.NorthEast
    ManeuverType.SHARP_LEFT -> Icons.Rounded.TurnSharpLeft
    ManeuverType.SHARP_RIGHT -> Icons.Rounded.TurnSharpRight
    ManeuverType.U_TURN -> Icons.Rounded.UTurnLeft
    ManeuverType.ROUNDABOUT -> Icons.Rounded.RoundaboutRight
    ManeuverType.ARRIVED -> Icons.Rounded.Flag
    ManeuverType.UNKNOWN -> Icons.AutoMirrored.Rounded.ArrowForward
}
