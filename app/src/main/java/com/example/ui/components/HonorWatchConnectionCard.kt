package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.model.BandDisplayMode
import com.example.model.BandInterfaceConfig
import com.example.model.BleConnectionState
import com.example.model.NavigationStep
import com.example.model.WatchDeviceType
import com.example.ui.SystemReadiness
import com.example.ui.theme.BadgeGreen
import com.example.ui.theme.CompanionBlue
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.XiaomiOrange
import com.example.util.MapsNotificationParser

@Composable
fun WatchDeviceTypeSelectorPill(
    selected: WatchDeviceType,
    onSelect: (WatchDeviceType) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            WatchDeviceType.entries.forEach { type ->
                val isSelected = selected == type
                Surface(
                    onClick = { onSelect(type) },
                    shape = RoundedCornerShape(50),
                    color = if (isSelected) CompanionBlue else Color.Transparent,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("watch_type_${type.name.lowercase()}")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Watch,
                            contentDescription = null,
                            tint = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = type.shortLabelVi,
                            color = if (isSelected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun HonorChoiceWatchCard(
    connectionState: BleConnectionState,
    readiness: SystemReadiness,
    activeDeviceName: String,
    activeDeviceAddress: String?,
    interfaceConfig: BandInterfaceConfig = BandInterfaceConfig(),
    currentNavigation: NavigationStep = NavigationStep(),
    stripDiacritics: Boolean = false,
    onSelectDisplayMode: ((BandDisplayMode) -> Unit)? = null,
    onActivateHonorBridge: () -> Unit,
    onSendTestNavToWatch: () -> Unit,
    onOpenHonorHealth: () -> Unit,
    onOpenNotificationAccess: () -> Unit,
    onRequestPostNotificationPermission: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isBridgeActive = connectionState is BleConnectionState.CompanionBridge &&
        connectionState.companionAppName == "HONOR Health"
    val isBleConnected = connectionState is BleConnectionState.Connected
    val isMapMode = interfaceConfig.displayMode == BandDisplayMode.MAP

    val previewStep = if (currentNavigation.isActive) {
        currentNavigation
    } else {
        NavigationStep(
            maneuver = com.example.model.ManeuverType.RIGHT,
            distanceText = "120 m",
            distanceMeters = 120,
            instruction = "Rẽ phải vào đường Lê Lợi",
            roadName = "Đường Lê Lợi",
            etaText = "8 phút",
            remainingDistance = "2,4 km",
            nextManeuver = com.example.model.ManeuverType.LEFT,
            nextDistanceText = "80 m",
            isActive = true
        )
    }
    val (previewTitle, previewBody) = if (isMapMode) {
        MapsNotificationParser.formatForHonorWatchMap(previewStep, stripDiacritics)
    } else {
        MapsNotificationParser.formatForHonorWatch(previewStep, stripDiacritics)
    }

    Surface(
        shape = RoundedCornerShape(26.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 1.dp,
            color = if (isBridgeActive || isBleConnected) BadgeGreen.copy(alpha = 0.55f) else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = modifier
            .fillMaxWidth()
            .testTag("honor_choice_watch_card")
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(CompanionBlue),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Watch,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(26.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.honor_watch2pro_title),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.honor_card_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Live Honor Choice Watch 2 Pro (390x450) Map + Route Schematic Preview
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("honor_watch2pro_map_preview_card")
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MiBandMapPillCanvas(
                            config = interfaceConfig,
                            navigationStep = previewStep,
                            stripDiacritics = stripDiacritics,
                            watchDeviceType = WatchDeviceType.HONOR_CHOICE_WATCH,
                            modifier = Modifier.width(96.dp)
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = if (isMapMode) "Thẻ bản đồ 390×450 + Sơ đồ rẽ" else "Thẻ chỉ đường chữ gọn",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                color = CompanionBlue
                            )
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = Color(0xFF0E131B),
                                border = BorderStroke(1.dp, Color(0xFF283244)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Text(
                                        text = previewTitle,
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        color = Color(0xFF34D399),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = previewBody,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFamily = JetBrainsMonoFamily,
                                            lineHeight = 15.sp
                                        ),
                                        color = Color(0xFFE5E7EB),
                                        maxLines = 4,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    if (onSelectDisplayMode != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            BandDisplayMode.entries.forEach { mode ->
                                val selected = interfaceConfig.displayMode == mode
                                Surface(
                                    onClick = { onSelectDisplayMode(mode) },
                                    shape = RoundedCornerShape(50),
                                    color = if (selected) CompanionBlue else MaterialTheme.colorScheme.surface,
                                    border = BorderStroke(
                                        1.dp,
                                        if (selected) CompanionBlue else MaterialTheme.colorScheme.outlineVariant
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("honor_mode_${mode.name.lowercase()}")
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = if (mode == BandDisplayMode.MAP) "Bản đồ + Sơ đồ" else "Chữ gọn",
                                            color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                                            style = MaterialTheme.typography.labelLarge.copy(
                                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                            ),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Text(
                        text = stringResource(R.string.honor_watch2pro_map_note),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (isBridgeActive || isBleConnected) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = BadgeGreen.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, BadgeGreen.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = BadgeGreen,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = if (isBleConnected) {
                                val bat = connectionState.batteryPercent?.let { " • Pin $it%" }.orEmpty()
                                "Đã kết nối BLE: ${connectionState.deviceName}$bat + Cầu nối HONOR Health"
                            } else {
                                "${stringResource(R.string.honor_bridge_active_badge)} • $activeDeviceName"
                            },
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            // 3-step live Honor Choice Watch 2 Pro setup checklist
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    HonorChecklistRow(
                        label = stringResource(R.string.honor_step_maps_access),
                        done = readiness.notificationListenerGranted,
                        actionLabel = "Cấp quyền",
                        testTag = "honor_step_maps_access_button",
                        onAction = onOpenNotificationAccess
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    HonorChecklistRow(
                        label = stringResource(R.string.honor_step_post_notif),
                        done = readiness.postNotificationGranted,
                        actionLabel = "Cấp quyền",
                        testTag = "honor_step_post_notif_button",
                        onAction = onRequestPostNotificationPermission
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    HonorChecklistRow(
                        label = stringResource(R.string.honor_step_health_toggle),
                        done = readiness.honorHealthInstalled && isBridgeActive,
                        actionLabel = if (readiness.honorHealthInstalled) "Mở" else "Cài đặt",
                        testTag = "honor_step_open_health_inline",
                        onAction = onOpenHonorHealth
                    )
                }
            }

            // Primary CTA: Activate HONOR Health Bridge
            Button(
                onClick = {
                    if (!readiness.postNotificationGranted) {
                        onRequestPostNotificationPermission()
                    } else {
                        onActivateHonorBridge()
                    }
                },
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(containerColor = CompanionBlue),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("honor_activate_bridge_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Podcasts,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (isBridgeActive) {
                        "Cầu nối HONOR Health đang bật"
                    } else {
                        stringResource(R.string.honor_activate_bridge)
                    },
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // 1-tap test turn push to Honor Choice Watch
            FilledTonalButton(
                onClick = {
                    if (!readiness.postNotificationGranted) {
                        onRequestPostNotificationPermission()
                    } else {
                        onSendTestNavToWatch()
                    }
                },
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = BadgeGreen.copy(alpha = 0.16f),
                    contentColor = BadgeGreen
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("honor_send_test_nav_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Navigation,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.honor_test_nav_cta),
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Open HONOR Health app directly
            OutlinedButton(
                onClick = onOpenHonorHealth,
                shape = RoundedCornerShape(50),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("honor_open_health_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.NotificationsActive,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.honor_open_health_cta),
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
            }

            if (!activeDeviceAddress.isNullOrBlank() && activeDeviceAddress != "HONOR_HEALTH_BRIDGE") {
                Text(
                    text = "Thiết bị đã chọn: $activeDeviceName ($activeDeviceAddress)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun HonorChecklistRow(
    label: String,
    done: Boolean,
    actionLabel: String,
    testTag: String,
    onAction: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = if (done) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
            contentDescription = null,
            tint = if (done) BadgeGreen else XiaomiOrange,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        TextButton(
            onClick = onAction,
            modifier = Modifier
                .height(48.dp)
                .testTag(testTag)
        ) {
            Text(
                text = if (done) "Xong" else actionLabel,
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = if (done) BadgeGreen else CompanionBlue
            )
        }
    }
}
