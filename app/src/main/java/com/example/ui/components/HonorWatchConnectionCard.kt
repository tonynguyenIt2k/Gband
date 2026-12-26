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
import com.example.model.BleConnectionState
import com.example.model.WatchDeviceType
import com.example.ui.SystemReadiness
import com.example.ui.theme.BadgeGreen
import com.example.ui.theme.CompanionBlue
import com.example.ui.theme.XiaomiOrange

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
                        text = "Honor Choice Watch",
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

            // 3-step live Honor Choice Watch setup checklist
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
