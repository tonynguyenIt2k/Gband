package com.example.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.BluetoothConnected
import androidx.compose.material.icons.rounded.BluetoothDisabled
import androidx.compose.material.icons.rounded.Explore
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.model.BleConnectionState
import com.example.model.ManeuverType
import com.example.model.NavigationStep
import com.example.ui.theme.BleCyan
import com.example.ui.theme.EmeraldGlow
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.SpaceGroteskFamily
import com.example.ui.theme.XiaomiOrange
import com.example.util.MapsNotificationParser

@Composable
fun MiBandPillPreviewCard(
    navigationStep: NavigationStep,
    connectionState: BleConnectionState,
    stripDiacritics: Boolean,
    modifier: Modifier = Modifier
) {
    val formattedPair = if (navigationStep.isActive) {
        MapsNotificationParser.formatForBand(navigationStep, stripDiacritics)
    } else {
        null
    }

    val pulseTransition = rememberInfiniteTransition(label = "band_pulse")
    val glowAlpha by pulseTransition.animateFloat(
        initialValue = 0.22f,
        targetValue = 0.48f,
        animationSpec = infiniteRepeatable(
            animation = tween(1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "glow_alpha"
    )

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            EmeraldGlow.copy(alpha = if (navigationStep.isActive) 0.14f else 0.06f),
                            Color.Transparent
                        ),
                        center = Offset(180f, 160f),
                        radius = 520f
                    )
                )
                .padding(20.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                // Realistic Mi Band 11 Pill-Shaped AMOLED Hardware Frame
                MiBandHardwarePill(
                    navigationStep = navigationStep,
                    connectionState = connectionState,
                    stripDiacritics = stripDiacritics,
                    glowAlpha = glowAlpha
                )

                // Live Telemetry & Band Output Mirror Panel
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(
                                    if (navigationStep.isActive) EmeraldGlow else XiaomiOrange
                                )
                        )
                        Text(
                            text = if (navigationStep.isActive) {
                                if (navigationStep.isTestPayload) "MẪU ĐỒNG BỘ THỬ" else "GOOGLE MAPS LIVE"
                            } else {
                                "CHẾ ĐỘ CHỜ"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (navigationStep.isActive) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.secondary
                            }
                        )
                    }

                    Text(
                        text = if (navigationStep.isActive) {
                            navigationStep.maneuver.vietnameseLabel
                        } else {
                            stringResource(R.string.hub_waiting_maps)
                        },
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    if (navigationStep.isActive && formattedPair != null) {
                        Text(
                            text = formattedPair.second,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )

                        // Formatted BLE / Mi Fitness Packet Chip
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = "GÓI TIN GỬI LÊN BAND",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "${formattedPair.first}  |  ${navigationStep.etaText.ifBlank { "Đang tính ETA" }}",
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontFamily = JetBrainsMonoFamily
                                    ),
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    } else {
                        Text(
                            text = stringResource(R.string.hub_waiting_maps_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MiBandHardwarePill(
    navigationStep: NavigationStep,
    connectionState: BleConnectionState,
    stripDiacritics: Boolean,
    glowAlpha: Float
) {
    val accentColor = when {
        navigationStep.maneuver == ManeuverType.ARRIVED -> XiaomiOrange
        navigationStep.isActive -> EmeraldGlow
        else -> BleCyan
    }

    // Outer metallic graphite capsule bezel
    Box(
        modifier = Modifier
            .width(126.dp)
            .height(238.dp)
            .clip(RoundedCornerShape(63.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        Color(0xFF475569),
                        Color(0xFF1E293B),
                        Color(0xFF334155)
                    )
                )
            )
            .padding(4.dp)
    ) {
        // Pure true-black AMOLED screen inside bezel
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(59.dp))
                .background(Color(0xFF04070D))
        ) {
            // Subtle OLED radial glow behind the arrow
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            accentColor.copy(alpha = if (navigationStep.isActive) glowAlpha else 0.16f),
                            Color.Transparent
                        ),
                        center = Offset(size.width / 2f, size.height * 0.42f),
                        radius = size.width * 0.65f
                    ),
                    radius = size.width * 0.65f,
                    center = Offset(size.width / 2f, size.height * 0.42f)
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 10.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // Top Band Status Bar
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val isConnected = connectionState is BleConnectionState.Connected
                    Icon(
                        imageVector = if (isConnected) {
                            Icons.Rounded.BluetoothConnected
                        } else {
                            Icons.Rounded.BluetoothDisabled
                        },
                        contentDescription = null,
                        tint = if (isConnected) BleCyan else Color(0xFF64748B),
                        modifier = Modifier.size(13.dp)
                    )
                    val batteryText = (connectionState as? BleConnectionState.Connected)
                        ?.batteryPercent?.let { "$it%" } ?: "MB11"
                    Text(
                        text = batteryText,
                        color = Color(0xFFCBD5E1),
                        fontSize = 10.sp,
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.Medium
                    )
                }

                // Center Turn-By-Turn Arrow + Distance
                AnimatedContent(
                    targetState = navigationStep,
                    transitionSpec = {
                        (fadeIn(tween(220)) + scaleIn(initialScale = 0.88f, animationSpec = spring()))
                            .togetherWith(fadeOut(tween(160)))
                    },
                    label = "band_maneuver_anim"
                ) { step ->
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = maneuverIcon(step.maneuver, step.isActive),
                            contentDescription = stringResource(R.string.cd_maneuver_arrow),
                            tint = accentColor,
                            modifier = Modifier.size(54.dp)
                        )
                        Text(
                            text = if (step.isActive) {
                                step.distanceText.ifBlank { "GO" }
                            } else {
                                "READY"
                            },
                            color = Color.White,
                            fontFamily = SpaceGroteskFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = if (step.isActive) 22.sp else 16.sp,
                            maxLines = 1
                        )
                        val streetRaw = if (step.isActive) {
                            step.roadName.ifBlank { step.instruction }
                        } else {
                            "Google Maps"
                        }
                        val streetDisplay = if (stripDiacritics) {
                            MapsNotificationParser.stripVietnameseDiacritics(streetRaw)
                        } else {
                            streetRaw
                        }
                        Text(
                            text = streetDisplay,
                            color = Color(0xFF94A3B8),
                            fontSize = 11.sp,
                            lineHeight = 14.sp,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Bottom ETA Pill on OLED
                Surface(
                    shape = RoundedCornerShape(50),
                    color = accentColor.copy(alpha = 0.16f)
                ) {
                    Text(
                        text = if (navigationStep.isActive && navigationStep.etaText.isNotBlank()) {
                            navigationStep.etaText
                        } else {
                            "BandNav"
                        },
                        color = accentColor,
                        fontSize = 10.sp,
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                        maxLines = 1
                    )
                }
            }
        }
    }
}

private fun maneuverIcon(type: ManeuverType, isActive: Boolean): ImageVector {
    if (!isActive) return Icons.Rounded.Explore
    return when (type) {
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
}
