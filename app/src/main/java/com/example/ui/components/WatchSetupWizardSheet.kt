package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothConnected
import androidx.compose.material.icons.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.rounded.Description
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ble.RpkInstallState
import com.example.model.BandScreenProfile
import com.example.model.BleConnectionState
import com.example.model.BleDeviceItem
import com.example.ui.BandNavUiState
import com.example.ui.theme.BadgeGreen
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.XiaomiOrange
import java.util.Locale

@Composable
fun WatchSetupWizardContent(
    uiState: BandNavUiState,
    onRequestBlePermissions: () -> Unit,
    onRequestEnableBluetooth: () -> Unit,
    onOpenNotificationAccess: () -> Unit,
    onRequestPostNotificationPermission: () -> Unit,
    onToggleScan: () -> Unit,
    onToggleXiaomiFilter: (Boolean) -> Unit,
    onConnectDevice: (BleDeviceItem) -> Unit,
    onConnectViaMiFitnessBridge: (String, String) -> Unit,
    onSelectScreenProfile: (BandScreenProfile) -> Unit,
    onInstallRpkToBand: (String) -> Unit,
    onExportRpkFile: () -> Unit,
    onOpenMiFitness: () -> Unit,
    onOpenMiFitnessLogGuide: () -> Unit,
    onRenderAndSendTest: () -> Unit,
    onLaunchGoogleMaps: () -> Unit,
    onFinish: () -> Unit
) {
    val readiness = uiState.readiness
    val step1Done = readiness.bluetoothPermissionsGranted &&
        readiness.bluetoothEnabled &&
        readiness.notificationListenerGranted &&
        readiness.postNotificationGranted
    val step2Done = uiState.connectionState is BleConnectionState.Connected ||
        uiState.connectionState is BleConnectionState.CompanionBridge
    val step3Done = uiState.rpkInstallState is RpkInstallState.Completed

    var currentStep by remember {
        mutableIntStateOf(
            when {
                !step1Done -> 0
                !step2Done -> 1
                !step3Done -> 2
                else -> 3
            }
        )
    }

    var authKeyDraft by remember { mutableStateOf(uiState.preferences.xiaomiAuthKey) }
    var showKeyPlain by remember { mutableStateOf(false) }

    LaunchedEffect(uiState.preferences.xiaomiAuthKey) {
        if (uiState.preferences.xiaomiAuthKey.isNotBlank() &&
            uiState.preferences.xiaomiAuthKey != authKeyDraft
        ) {
            authKeyDraft = uiState.preferences.xiaomiAuthKey
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "Thiết lập BandNav 11 trên điện thoại",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface
        )

        // Interactive 4-Step Progress Strip (concise labels so none truncate)
        val stepLabels = listOf("1. Quyền", "2. Band", "3. Cài", "4. Thử")
        val doneFlags = listOf(step1Done, step2Done, step3Done, uiState.latestRenderedFrame != null)

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            stepLabels.forEachIndexed { idx, label ->
                val isSelected = currentStep == idx
                val isDone = doneFlags[idx]
                Surface(
                    onClick = { currentStep = idx },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("wizard_step_${idx + 1}"),
                    shape = RoundedCornerShape(14.dp),
                    color = when {
                        isSelected -> MaterialTheme.colorScheme.primary
                        isDone -> BadgeGreen.copy(alpha = 0.16f)
                        else -> MaterialTheme.colorScheme.surfaceContainerHigh
                    }
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 4.dp)) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = when {
                                isSelected -> Color.White
                                isDone -> BadgeGreen
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        when (currentStep) {
            0 -> {
                // STEP 1: All Permissions in One Place
                Text(
                    text = "Bật đủ 3 quyền bên dưới để BandNav 11 đọc chỉ dẫn Google Maps và kết nối trực tiếp tới Mi Band 11.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                WizardCheckCard(
                    title = "Bluetooth BLE",
                    status = when {
                        !readiness.bluetoothPermissionsGranted -> "Chưa cấp quyền quét/kết nối"
                        !readiness.bluetoothEnabled -> "Bluetooth đang tắt"
                        else -> "Đã sẵn sàng"
                    },
                    isDone = readiness.bluetoothPermissionsGranted && readiness.bluetoothEnabled,
                    actionLabel = if (!readiness.bluetoothPermissionsGranted) "Cấp quyền" else "Bật BT",
                    onAction = {
                        if (!readiness.bluetoothPermissionsGranted) onRequestBlePermissions()
                        else onRequestEnableBluetooth()
                    }
                )

                WizardCheckCard(
                    title = "Đọc thông báo Google Maps",
                    status = if (readiness.notificationListenerGranted) "Đang bật" else "Cần bật trong Cài đặt hệ thống",
                    isDone = readiness.notificationListenerGranted,
                    actionLabel = "Mở cài đặt",
                    onAction = onOpenNotificationAccess
                )

                WizardCheckCard(
                    title = "Thông báo cầu nối Mi Fitness",
                    status = if (readiness.postNotificationGranted) "Đã cấp quyền" else "Cần cấp quyền thông báo",
                    isDone = readiness.postNotificationGranted,
                    actionLabel = "Cấp quyền",
                    onAction = onRequestPostNotificationPermission
                )

                Button(
                    onClick = { currentStep = 1 },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("wizard_next_step_2"),
                    shape = RoundedCornerShape(50)
                ) {
                    Text("Tiếp tục → Quét Mi Band 11")
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null, modifier = Modifier.size(18.dp))
                }
            }

            1 -> {
                // STEP 2: Scan & Connect Xiaomi Smart Band 11
                val conn = uiState.connectionState
                val devices = (uiState.bondedDevices + uiState.scannedDevices)
                    .distinctBy { it.address }
                    .let { list -> if (uiState.preferences.xiaomiFilterOnly) list.filter { it.isSupportedWatchLikely } else list }
                val primaryBand = devices.firstOrNull { it.isSupportedWatchLikely }
                    ?: uiState.bondedDevices.firstOrNull { it.isSupportedWatchLikely }
                val fallbackBandName = primaryBand?.name
                    ?: uiState.preferences.lastDeviceName
                    ?: "Xiaomi Smart Band 11"
                val fallbackBandAddr = primaryBand?.address
                    ?: uiState.preferences.lastDeviceAddress
                    ?: "Mi Fitness"

                when (conn) {
                    is BleConnectionState.Connected -> {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = BadgeGreen.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, BadgeGreen)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(Icons.Rounded.BluetoothConnected, contentDescription = null, tint = BadgeGreen)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Đã kết nối BLE: ${conn.deviceName}",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "${conn.address} • ${conn.servicesCount} dịch vụ GATT",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    is BleConnectionState.CompanionBridge -> {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = BadgeGreen.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, BadgeGreen)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = BadgeGreen)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Đã liên kết: ${conn.deviceName}",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "Chế độ Cầu nối Mi Fitness • Sẵn sàng đồng bộ Google Maps",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    is BleConnectionState.Connecting -> {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.2.dp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Đang kết nối tới ${conn.deviceName}…",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                    Text(
                                        text = "Đưa vòng tay sát điện thoại và giữ màn hình Band sáng.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                                    )
                                }
                            }
                        }
                    }

                    BleConnectionState.Disconnected -> {
                        if (!uiState.lastBleError.isNullOrBlank()) {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.55f))
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.Top,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.WarningAmber,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = uiState.lastBleError,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                    Button(
                                        onClick = {
                                            onConnectViaMiFitnessBridge(fallbackBandName, fallbackBandAddr)
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .testTag("wizard_use_mi_fitness_bridge_button"),
                                        shape = RoundedCornerShape(50)
                                    ) {
                                        Text(
                                            text = "Dùng Cầu nối Mi Fitness (Khuyên dùng)",
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    FilledTonalButton(
                                        onClick = onOpenMiFitness,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp),
                                        shape = RoundedCornerShape(50)
                                    ) {
                                        Text("Mở Mi Fitness bật thông báo BandNav 11")
                                    }
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = {
                            if (!readiness.bluetoothPermissionsGranted) onRequestBlePermissions()
                            else if (!readiness.bluetoothEnabled) onRequestEnableBluetooth()
                            else onToggleScan()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("wizard_ble_scan_button"),
                        shape = RoundedCornerShape(50)
                    ) {
                        if (uiState.isScanning) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Dừng quét")
                        } else {
                            Icon(Icons.Rounded.BluetoothSearching, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Quét Mi Band 11")
                        }
                    }

                    FilterChip(
                        selected = uiState.preferences.xiaomiFilterOnly,
                        onClick = { onToggleXiaomiFilter(!uiState.preferences.xiaomiFilterOnly) },
                        label = { Text(if (uiState.preferences.xiaomiFilterOnly) "Xiaomi" else "Tất cả") }
                    )
                }

                if (devices.isEmpty()) {
                    Text(
                        text = "Đưa Mi Band 11 lại gần điện thoại và nhấn Quét. Nếu vòng đã ghép với Mi Fitness, bạn có thể nhấn liên kết Cầu nối Mi Fitness ngay.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        devices.take(5).forEach { device ->
                            val isConnectingThis = conn is BleConnectionState.Connecting && conn.address == device.address
                            val isConnectedThis = (conn is BleConnectionState.Connected && conn.address == device.address) ||
                                (conn is BleConnectionState.CompanionBridge && conn.address == device.address)
                            Surface(
                                onClick = { if (!isConnectingThis) onConnectDevice(device) },
                                shape = RoundedCornerShape(16.dp),
                                color = if (isConnectedThis) {
                                    BadgeGreen.copy(alpha = 0.12f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerLow
                                },
                                border = BorderStroke(
                                    width = if (isConnectedThis || isConnectingThis) 1.5.dp else 1.dp,
                                    color = when {
                                        isConnectedThis -> BadgeGreen
                                        isConnectingThis -> MaterialTheme.colorScheme.primary
                                        else -> MaterialTheme.colorScheme.outlineVariant
                                    }
                                )
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(34.dp)
                                                .clip(CircleShape)
                                                .background(if (device.isXiaomiLikely) XiaomiOrange else MaterialTheme.colorScheme.primary),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(Icons.Rounded.Watch, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                                        }
                                        Column {
                                            Text(device.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(
                                                text = device.address,
                                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    when {
                                        isConnectingThis -> {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                                Text("Đang nối…", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                            }
                                        }
                                        isConnectedThis -> {
                                            Text("Đã nối", style = MaterialTheme.typography.labelLarge, color = BadgeGreen)
                                        }
                                        else -> {
                                            Text("Kết nối", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Button(
                    onClick = { currentStep = 2 },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("wizard_next_step_3"),
                    shape = RoundedCornerShape(50)
                ) {
                    Text("Tiếp tục → Cài bandnav11.rpk")
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null, modifier = Modifier.size(18.dp))
                }
            }

            2 -> {
                // STEP 3: Bundled bandnav11.rpk + AuthKey + Direct BLE Install OR 1-tap Export
                val rpk = uiState.bundledRpkInfo
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.InstallMobile, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Gói tích hợp sẵn: ${rpk.fileName}",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (rpk.available) {
                                    "Sẵn sàng (${String.format(Locale.US, "%.1f KB", rpk.sizeBytes / 1024.0)}) • Không cần máy tính"
                                } else {
                                    "Chưa có gói .rpk"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (rpk.available) BadgeGreen else MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    BandScreenProfile.entries.forEach { profile ->
                        FilterChip(
                            selected = uiState.preferences.bandScreenProfile == profile,
                            onClick = { onSelectScreenProfile(profile) },
                            modifier = Modifier.weight(1f),
                            label = { Text(profile.labelVi, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        )
                    }
                }

                FilledTonalButton(
                    onClick = onOpenMiFitnessLogGuide,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("wizard_extract_mifitness_log_button"),
                    shape = RoundedCornerShape(50)
                ) {
                    Icon(Icons.Rounded.Description, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Tự lấy AuthKey từ nhật ký Mi Fitness",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                val clipboardManager = LocalClipboardManager.current
                val cleanedKey = authKeyDraft.trim().replace(" ", "")
                val keyValid = cleanedKey.length == 32 && cleanedKey.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }

                OutlinedTextField(
                    value = authKeyDraft,
                    onValueChange = { authKeyDraft = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("wizard_auth_key_input"),
                    label = { Text("Xiaomi AuthKey (32 ký tự hex)") },
                    supportingText = {
                        Text(
                            text = when {
                                keyValid -> "✓ AuthKey hợp lệ (32 ký tự hex)"
                                cleanedKey.isEmpty() -> "Nhấn nút trên để lấy từ tệp wearablelog/*.zip hoặc dán trực tiếp"
                                else -> "Đã nhập ${cleanedKey.length}/32 ký tự hex"
                            },
                            color = if (keyValid) BadgeGreen else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    singleLine = true,
                    visualTransformation = if (showKeyPlain) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = {
                                    val pasted = clipboardManager.getText()?.text?.trim().orEmpty()
                                    if (pasted.isNotEmpty()) {
                                        authKeyDraft = pasted.replace(" ", "")
                                    }
                                },
                                modifier = Modifier.testTag("wizard_paste_auth_key_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentPaste,
                                    contentDescription = "Dán AuthKey từ bộ nhớ tạm"
                                )
                            }
                            IconButton(onClick = { showKeyPlain = !showKeyPlain }) {
                                Icon(
                                    imageVector = if (showKeyPlain) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = "Hiện/Ẩn AuthKey"
                                )
                            }
                        }
                    },
                    shape = RoundedCornerShape(16.dp)
                )

                Button(
                    onClick = { onInstallRpkToBand(authKeyDraft) },
                    enabled = uiState.rpkInstallState !is RpkInstallState.Authenticating &&
                        uiState.rpkInstallState !is RpkInstallState.Transferring,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("wizard_install_rpk_ble_button"),
                    shape = RoundedCornerShape(50)
                ) {
                    Icon(Icons.Rounded.InstallMobile, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Cài bandnav11.rpk qua BLE",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Live RPK BLE Install Progress / Truthful Status
                when (val st = uiState.rpkInstallState) {
                    is RpkInstallState.Authenticating -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Text(st.stepLabel, style = MaterialTheme.typography.bodySmall)
                        }
                    }

                    is RpkInstallState.Transferring -> {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            LinearProgressIndicator(
                                progress = { st.progress },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(
                                text = "Đang truyền: ${st.sentBytes} / ${st.totalBytes} bytes (${(st.progress * 100).toInt()}%)",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    is RpkInstallState.Completed -> {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = BadgeGreen.copy(alpha = 0.14f)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = BadgeGreen)
                                Text(st.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                            }
                        }
                    }

                    is RpkInstallState.NeedsCompanionFallback -> {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f))
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = st.reason,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }

                    RpkInstallState.Idle -> Unit
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onExportRpkFile,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("wizard_export_rpk_button"),
                        shape = RoundedCornerShape(50)
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Lưu file .rpk", maxLines = 1)
                    }
                    FilledTonalButton(
                        onClick = onOpenMiFitness,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("wizard_open_mi_fitness_button"),
                        shape = RoundedCornerShape(50)
                    ) {
                        Text("Mở Mi Fitness", maxLines = 1)
                    }
                }

                Button(
                    onClick = { currentStep = 3 },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("wizard_next_step_4"),
                    shape = RoundedCornerShape(50)
                ) {
                    Text("Tiếp tục → Kiểm tra dẫn đường")
                    Spacer(modifier = Modifier.width(6.dp))
                    Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null, modifier = Modifier.size(18.dp))
                }
            }

            else -> {
                // STEP 4: Render Dark Map Frame & Verify Live Google Maps Sync
                Text(
                    text = "Nhấn kiểm tra để xuất khung bản đồ tối 212×520, gửi tín hiệu chỉ đường thử sang Mi Band 11 và bắt đầu mở Google Maps.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                uiState.latestRenderedFrame?.let { frame ->
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Image(
                                bitmap = frame.bitmap.asImageBitmap(),
                                contentDescription = "Khung bản đồ tối xuất cho Mi Band 11",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .width(74.dp)
                                    .height(176.dp)
                                    .clip(RoundedCornerShape(37.dp))
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("Khung hình Mi Band 11 đã sẵn sàng", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = "${frame.widthPx} × ${frame.heightPx} px • ${String.format(Locale.US, "%.1f KB", frame.sizeKb)}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = "Đóng gói ${frame.bleChunkCount} gói BLE MTU",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                Button(
                    onClick = onRenderAndSendTest,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("wizard_send_test_frame_button"),
                    shape = RoundedCornerShape(50)
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Xuất khung bản đồ & Gửi thử lên Band")
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = onLaunchGoogleMaps,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("wizard_launch_maps_button"),
                        shape = RoundedCornerShape(50)
                    ) {
                        Icon(Icons.Rounded.Map, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Mở Google Maps", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onFinish,
                        modifier = Modifier
                            .weight(0.8f)
                            .height(48.dp)
                            .testTag("wizard_finish_button"),
                        shape = RoundedCornerShape(50)
                    ) {
                        Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Hoàn tất")
                    }
                }
            }
        }
    }
}

@Composable
private fun WizardCheckCard(
    title: String,
    status: String,
    isDone: Boolean,
    actionLabel: String,
    onAction: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = 1.dp,
            color = if (isDone) BadgeGreen.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = if (isDone) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
                    contentDescription = null,
                    tint = if (isDone) BadgeGreen else MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(22.dp)
                )
                Column {
                    Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                    Text(
                        text = status,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isDone) BadgeGreen else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (!isDone) {
                TextButton(onClick = onAction) {
                    Text(actionLabel)
                }
            }
        }
    }
}
