package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothConnected
import androidx.compose.material.icons.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ble.RpkInstallState
import com.example.model.BleConnectionState
import com.example.model.BleDeviceItem
import com.example.ui.BandNavUiState
import com.example.ui.components.MiFitnessLogGuideSheetContent
import com.example.ui.theme.BadgeBlue
import com.example.ui.theme.BadgeGreen
import com.example.ui.theme.CompanionBlue
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.XiaomiOrange
import com.example.util.ExtractedMiBandInfo
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WatchConnectionScreen(
    uiState: BandNavUiState,
    onToggleScan: () -> Unit,
    onConnectDevice: (BleDeviceItem) -> Unit,
    onConnectViaMiFitnessBridge: (String, String) -> Unit,
    onDisconnectDevice: () -> Unit,
    onVibrateTest: () -> Unit,
    onInstallRpkToBand: (String) -> Unit,
    onExportRpkFile: () -> Unit,
    onPickMiFitnessLogFile: () -> Unit,
    onSelectExtractedMiBand: (ExtractedMiBandInfo) -> Unit,
    onResetMiFitnessLogResult: () -> Unit,
    onOpenMiFitness: () -> Unit,
    onRequestBlePermissions: () -> Unit,
    onRequestEnableBluetooth: () -> Unit,
    onRequestLocationPermission: () -> Unit,
    onOpenNotificationAccess: () -> Unit,
    onRequestPostNotificationPermission: () -> Unit
) {
    var showLogGuideSheet by remember { mutableStateOf(false) }

    val conn = uiState.connectionState
    val authKey = uiState.preferences.xiaomiAuthKey
    val hasValidKey = authKey.length == 32
    val activeMac = when (conn) {
        is BleConnectionState.Connected -> conn.address
        is BleConnectionState.CompanionBridge -> conn.address
        else -> uiState.preferences.lastDeviceAddress
    }
    val activeName = when (conn) {
        is BleConnectionState.Connected -> conn.deviceName
        is BleConnectionState.CompanionBridge -> conn.deviceName
        else -> uiState.preferences.lastDeviceName ?: "Xiaomi Smart Band 11"
    }

    val nearbyDevices = remember(uiState.bondedDevices, uiState.scannedDevices, uiState.preferences.xiaomiFilterOnly) {
        val map = LinkedHashMap<String, BleDeviceItem>()
        uiState.bondedDevices.forEach { map[it.address] = it }
        uiState.scannedDevices.forEach { map[it.address] = it }
        val all = map.values.toList()
        val xiaomi = all.filter { it.isXiaomiLikely }
        if (xiaomi.isNotEmpty()) xiaomi else all
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 112.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Kết nối",
                        style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    val statusLabel = when (conn) {
                        is BleConnectionState.Connected -> "Đã kết nối BLE"
                        is BleConnectionState.CompanionBridge -> "Cầu nối Mi Fitness"
                        is BleConnectionState.Connecting -> "Đang kết nối…"
                        BleConnectionState.Disconnected -> "Chưa kết nối"
                    }
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = when (conn) {
                            is BleConnectionState.Connected, is BleConnectionState.CompanionBridge -> BadgeGreen.copy(alpha = 0.16f)
                            else -> MaterialTheme.colorScheme.surfaceContainerHigh
                        }
                    ) {
                        Text(
                            text = statusLabel,
                            color = when (conn) {
                                is BleConnectionState.Connected, is BleConnectionState.CompanionBridge -> BadgeGreen
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            // 1. Mi Fitness Log Extractor Card (Core G Navigation Mechanism)
            item {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(
                        width = 1.dp,
                        color = if (hasValidKey) BadgeGreen.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(CompanionBlue.copy(alpha = 0.16f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Key,
                                    contentDescription = null,
                                    tint = CompanionBlue,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Nhật ký Mi Fitness (wearablelog)",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (hasValidKey) {
                                        "Đã nạp AuthKey & MAC từ tệp nhật ký — sẵn sàng tải app lên đồng hồ"
                                    } else {
                                        "Chọn tệp .zip trong /Download/wearablelog để tự lấy MAC và AuthKey"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        if (!activeMac.isNullOrBlank() || hasValidKey) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Text(
                                        text = activeName,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    if (!activeMac.isNullOrBlank()) {
                                        Text(
                                            text = "MAC: $activeMac",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Text(
                                        text = if (hasValidKey) {
                                            "AuthKey: ${authKey.take(8)}••••••••${authKey.takeLast(6)} (Hợp lệ)"
                                        } else {
                                            "AuthKey: Chưa trích xuất từ nhật ký"
                                        },
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                        color = if (hasValidKey) BadgeGreen else XiaomiOrange
                                    )
                                }
                            }
                        }

                        Button(
                            onClick = { showLogGuideSheet = true },
                            shape = RoundedCornerShape(50),
                            colors = ButtonDefaults.buttonColors(containerColor = CompanionBlue),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("connect_open_mifitness_log_guide")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Description,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (hasValidKey) "Cập nhật tệp nhật ký Mi Fitness" else "Lấy nhật ký từ Mi Fitness (.zip)",
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            // 2. Watch App Card (G Navigation "Ứng dụng" style — Upload .rpk to Watch)
            item {
                val rpkInfo = uiState.bundledRpkInfo
                val rpkSizeKb = String.format(Locale.US, "%.1f KB", rpkInfo.sizeBytes / 1024.0)
                val installState = uiState.rpkInstallState

                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(46.dp)
                                        .clip(RoundedCornerShape(14.dp))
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
                                Column {
                                    Text(
                                        text = "Ứng dụng trên đồng hồ",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = "BandNav 11 • v1.1.0",
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "${rpkInfo.fileName} ($rpkSizeKb) • Mi Band 11",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        // Live RPK transfer status
                        when (installState) {
                            is RpkInstallState.Authenticating -> {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                    Text(
                                        text = installState.stepLabel,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                            is RpkInstallState.Transferring -> {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    LinearProgressIndicator(
                                        progress = { installState.progress },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(6.dp)
                                            .clip(RoundedCornerShape(50))
                                    )
                                    Text(
                                        text = "Đang tải lên đồng hồ: ${(installState.progress * 100).toInt()}% (${installState.sentBytes}/${installState.totalBytes} B)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            is RpkInstallState.Completed -> {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = BadgeGreen.copy(alpha = 0.14f),
                                    border = BorderStroke(1.dp, BadgeGreen.copy(alpha = 0.45f))
                                ) {
                                    Text(
                                        text = installState.message,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(12.dp)
                                    )
                                }
                            }
                            is RpkInstallState.NeedsCompanionFallback -> {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = XiaomiOrange.copy(alpha = 0.12f),
                                    border = BorderStroke(1.dp, XiaomiOrange.copy(alpha = 0.45f))
                                ) {
                                    Text(
                                        text = installState.reason,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(12.dp)
                                    )
                                }
                            }
                            RpkInstallState.Idle -> Unit
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = {
                                    if (!hasValidKey) {
                                        showLogGuideSheet = true
                                    } else {
                                        onInstallRpkToBand(authKey)
                                    }
                                },
                                shape = RoundedCornerShape(50),
                                colors = ButtonDefaults.buttonColors(containerColor = CompanionBlue),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("connect_upload_rpk_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Download,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Tải lên đồng hồ",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            FilledTonalButton(
                                onClick = onExportRpkFile,
                                shape = RoundedCornerShape(50),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("connect_export_rpk_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.SaveAlt,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Lưu file .rpk",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            // 3. Nearby Watches (G Navigation "Đồng hồ ở gần" style)
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Đồng hồ ở gần",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    FilledTonalButton(
                        onClick = {
                            if (!uiState.readiness.bluetoothPermissionsGranted) {
                                onRequestBlePermissions()
                            } else if (!uiState.readiness.bluetoothEnabled) {
                                onRequestEnableBluetooth()
                            } else {
                                onToggleScan()
                            }
                        },
                        shape = RoundedCornerShape(50),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("connect_scan_ble_button")
                    ) {
                        Icon(
                            imageVector = if (uiState.isScanning) Icons.Rounded.BluetoothSearching else Icons.Rounded.Bluetooth,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(if (uiState.isScanning) "Đang quét…" else "Quét Bluetooth")
                    }
                }
            }

            if (nearbyDevices.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Chưa thấy đồng hồ nào. Hãy bật Bluetooth hoặc chọn tệp nhật ký Mi Fitness ở trên để tự động nạp Mi Band 11.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            } else {
                items(nearbyDevices, key = { it.address }) { device ->
                    val isSelected = activeMac.equals(device.address, ignoreCase = true)
                    Surface(
                        onClick = { onConnectDevice(device) },
                        shape = RoundedCornerShape(20.dp),
                        color = if (isSelected) CompanionBlue.copy(alpha = 0.22f) else MaterialTheme.colorScheme.surface,
                        border = BorderStroke(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) CompanionBlue else MaterialTheme.colorScheme.outlineVariant
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("nearby_watch_item_${device.address}")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (isSelected) CompanionBlue else MaterialTheme.colorScheme.surfaceContainerHigh
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = if (isSelected) Icons.Rounded.BluetoothConnected else Icons.Rounded.Watch,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Column {
                                    Text(
                                        text = device.name,
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${device.address}${if (device.isBonded) " • Đã ghép nối" else ""}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = "Đã chọn",
                                    tint = CompanionBlue,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Bridge & Disconnect Quick Controls
            item {
                AnimatedVisibility(visible = !activeMac.isNullOrBlank()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (conn !is BleConnectionState.CompanionBridge && !activeMac.isNullOrBlank()) {
                            FilledTonalButton(
                                onClick = { onConnectViaMiFitnessBridge(activeName, activeMac) },
                                shape = RoundedCornerShape(50),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("connect_use_mifitness_bridge")
                            ) {
                                Text("Cầu nối Mi Fitness", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        if (conn is BleConnectionState.Connected) {
                            OutlinedButton(
                                onClick = onVibrateTest,
                                shape = RoundedCornerShape(50),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("connect_vibrate_test")
                            ) {
                                Icon(Icons.Rounded.Vibration, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Rung")
                            }
                        }
                        if (conn !is BleConnectionState.Disconnected) {
                            OutlinedButton(
                                onClick = onDisconnectDevice,
                                shape = RoundedCornerShape(50),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("connect_disconnect_button")
                            ) {
                                Text("Ngắt")
                            }
                        }
                    }
                }
            }

            // 4. System Permissions Checklist
            item {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Quyền hoạt động",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        PermissionStatusRow(
                            icon = Icons.Rounded.LocationOn,
                            title = "Vị trí GPS (Bản đồ BandNav)",
                            granted = uiState.readiness.locationPermissionGranted,
                            actionLabel = "Cấp quyền",
                            onAction = onRequestLocationPermission
                        )
                        PermissionStatusRow(
                            icon = Icons.Rounded.Bluetooth,
                            title = "Bluetooth kết nối đồng hồ",
                            granted = uiState.readiness.bluetoothPermissionsGranted && uiState.readiness.bluetoothEnabled,
                            actionLabel = if (!uiState.readiness.bluetoothPermissionsGranted) "Cấp quyền" else "Bật BT",
                            onAction = {
                                if (!uiState.readiness.bluetoothPermissionsGranted) onRequestBlePermissions()
                                else onRequestEnableBluetooth()
                            }
                        )
                        PermissionStatusRow(
                            icon = Icons.Rounded.NotificationsActive,
                            title = "Đọc chỉ dẫn Google Maps",
                            granted = uiState.readiness.notificationListenerGranted,
                            actionLabel = "Mở cài đặt",
                            onAction = onOpenNotificationAccess
                        )
                        PermissionStatusRow(
                            icon = Icons.Rounded.NotificationsActive,
                            title = "Gửi thông báo cầu nối Mi Fitness",
                            granted = uiState.readiness.postNotificationGranted,
                            actionLabel = "Cấp quyền",
                            onAction = onRequestPostNotificationPermission
                        )
                    }
                }
            }
        }
    }

    if (showLogGuideSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = {
                showLogGuideSheet = false
                onResetMiFitnessLogResult()
            },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            MiFitnessLogGuideSheetContent(
                parseResult = uiState.miFitnessLogResult,
                onPickLogFile = onPickMiFitnessLogFile,
                onOpenMiFitness = onOpenMiFitness,
                onSelectExtractedDevice = { extracted ->
                    onSelectExtractedMiBand(extracted)
                    showLogGuideSheet = false
                },
                onDismiss = {
                    showLogGuideSheet = false
                    onResetMiFitnessLogResult()
                }
            )
        }
    }
}

@Composable
private fun PermissionStatusRow(
    icon: ImageVector,
    title: String,
    granted: Boolean,
    actionLabel: String,
    onAction: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !granted) { onAction() }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f)
        ) {
            Icon(
                imageVector = if (granted) Icons.Rounded.CheckCircle else icon,
                contentDescription = null,
                tint = if (granted) BadgeGreen else BadgeBlue,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (granted) {
            Text(
                text = "Sẵn sàng",
                style = MaterialTheme.typography.labelMedium,
                color = BadgeGreen,
                fontWeight = FontWeight.SemiBold
            )
        } else {
            Surface(
                onClick = onAction,
                shape = RoundedCornerShape(50),
                color = CompanionBlue.copy(alpha = 0.16f)
            ) {
                Text(
                    text = actionLabel,
                    color = CompanionBlue,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }
    }
}
