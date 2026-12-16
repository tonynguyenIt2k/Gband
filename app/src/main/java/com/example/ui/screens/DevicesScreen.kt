package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothConnected
import androidx.compose.material.icons.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.SignalCellularAlt
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.BleConnectionState
import com.example.model.BleDeviceItem
import com.example.ui.BandNavUiState
import com.example.ui.theme.EmeraldGlow
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.XiaomiOrange

@Composable
fun DevicesScreen(
    uiState: BandNavUiState,
    onToggleScan: () -> Unit,
    onToggleXiaomiFilter: (Boolean) -> Unit,
    onConnectDevice: (BleDeviceItem) -> Unit,
    onDisconnectDevice: () -> Unit,
    onVibrateTest: () -> Unit,
    onSendTestStep: () -> Unit,
    onRequestBlePermissions: () -> Unit,
    onRequestEnableBluetooth: () -> Unit,
    modifier: Modifier = Modifier
) {
    val filterXiaomi = uiState.preferences.xiaomiFilterOnly
    val visibleBonded = if (filterXiaomi) {
        uiState.bondedDevices.filter { it.isXiaomiLikely }
    } else {
        uiState.bondedDevices
    }
    val visibleScanned = if (filterXiaomi) {
        uiState.scannedDevices.filter { it.isXiaomiLikely }
    } else {
        uiState.scannedDevices
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Hero Banner Artwork Card
        item {
            Box(
                modifier = Modifier
                    .widthIn(max = 680.dp)
                    .fillMaxWidth()
                    .height(176.dp)
                    .clip(MaterialTheme.shapes.large)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.img_band_hero_1797418037978),
                    contentDescription = stringResource(R.string.cd_band_hero),
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color(0x330B0F17),
                                    Color(0xDD0B0F17)
                                )
                            )
                        )
                )
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = stringResource(R.string.devices_title),
                        style = MaterialTheme.typography.headlineSmall,
                        color = Color.White
                    )
                    Text(
                        text = stringResource(R.string.devices_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFFCBD5E1)
                    )
                }
            }
        }

        // Active Connected / Connecting Telemetry Card
        item {
            AnimatedVisibility(
                visible = uiState.connectionState !is BleConnectionState.Disconnected,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                ConnectedDeviceTelemetryCard(
                    connectionState = uiState.connectionState,
                    onVibrateTest = onVibrateTest,
                    onSendTestStep = onSendTestStep,
                    onDisconnect = onDisconnectDevice,
                    modifier = Modifier.widthIn(max = 680.dp)
                )
            }
        }

        // BLE Scan Controls & Filter
        item {
            Column(
                modifier = Modifier
                    .widthIn(max = 680.dp)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (!uiState.readiness.bluetoothPermissionsGranted) {
                    Button(
                        onClick = onRequestBlePermissions,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("devices_request_ble_permission"),
                        shape = MaterialTheme.shapes.medium
                    ) {
                        Icon(Icons.Rounded.Bluetooth, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Cấp quyền Bluetooth BLE để quét Mi Band 11")
                    }
                } else if (!uiState.readiness.bluetoothEnabled) {
                    Button(
                        onClick = onRequestEnableBluetooth,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("devices_enable_bluetooth"),
                        shape = MaterialTheme.shapes.medium,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondary,
                            contentColor = MaterialTheme.colorScheme.onSecondary
                        )
                    ) {
                        Icon(Icons.Rounded.Bluetooth, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.action_turn_on_bt))
                    }
                } else {
                    Button(
                        onClick = onToggleScan,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("ble_scan_toggle_button"),
                        shape = MaterialTheme.shapes.medium,
                        colors = if (uiState.isScanning) {
                            ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        } else {
                            ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            )
                        }
                    ) {
                        if (uiState.isScanning) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(stringResource(R.string.devices_scan_stop))
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.BluetoothSearching,
                                contentDescription = stringResource(R.string.cd_scan_bluetooth)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.devices_scan_start))
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = filterXiaomi,
                        onClick = { onToggleXiaomiFilter(true) },
                        modifier = Modifier.testTag("filter_xiaomi_chip"),
                        label = { Text(stringResource(R.string.devices_filter_xiaomi)) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Watch,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    )
                    FilterChip(
                        selected = !filterXiaomi,
                        onClick = { onToggleXiaomiFilter(false) },
                        modifier = Modifier.testTag("filter_all_ble_chip"),
                        label = { Text(stringResource(R.string.devices_filter_all)) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.FilterList,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    )
                }
            }
        }

        // Bonded Devices Section
        if (visibleBonded.isNotEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.devices_bonded_section),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .widthIn(max = 680.dp)
                        .fillMaxWidth()
                        .padding(top = 4.dp)
                )
            }
            items(visibleBonded, key = { "bonded_${it.address}" }) { device ->
                BleDeviceCard(
                    device = device,
                    isConnected = (uiState.connectionState as? BleConnectionState.Connected)?.address == device.address,
                    isConnecting = (uiState.connectionState as? BleConnectionState.Connecting)?.address == device.address,
                    onConnect = { onConnectDevice(device) },
                    modifier = Modifier.widthIn(max = 680.dp)
                )
            }
        }

        // Scanned BLE Devices Section
        if (visibleScanned.isNotEmpty()) {
            item {
                Text(
                    text = stringResource(R.string.devices_scanned_section),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .widthIn(max = 680.dp)
                        .fillMaxWidth()
                        .padding(top = 4.dp)
                )
            }
            items(visibleScanned, key = { "scan_${it.address}" }) { device ->
                BleDeviceCard(
                    device = device,
                    isConnected = (uiState.connectionState as? BleConnectionState.Connected)?.address == device.address,
                    isConnecting = (uiState.connectionState as? BleConnectionState.Connecting)?.address == device.address,
                    onConnect = { onConnectDevice(device) },
                    modifier = Modifier.widthIn(max = 680.dp)
                )
            }
        }

        // Empty State
        if (visibleBonded.isEmpty() && visibleScanned.isEmpty()) {
            item {
                Surface(
                    modifier = Modifier
                        .widthIn(max = 680.dp)
                        .fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(56.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Watch,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                        }
                        Text(
                            text = stringResource(R.string.devices_empty_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.devices_empty_body),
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
private fun ConnectedDeviceTelemetryCard(
    connectionState: BleConnectionState,
    onVibrateTest: () -> Unit,
    onSendTestStep: () -> Unit,
    onDisconnect: () -> Unit,
    modifier: Modifier = Modifier
) {
    val name = when (connectionState) {
        is BleConnectionState.Connected -> connectionState.deviceName
        is BleConnectionState.Connecting -> connectionState.deviceName
        BleConnectionState.Disconnected -> ""
    }
    val address = when (connectionState) {
        is BleConnectionState.Connected -> connectionState.address
        is BleConnectionState.Connecting -> connectionState.address
        BleConnectionState.Disconnected -> ""
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        border = BorderStroke(
            width = 1.5.dp,
            color = if (connectionState is BleConnectionState.Connected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.tertiary
            }
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(44.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (connectionState is BleConnectionState.Connecting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.BluetoothConnected,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                    }
                    Column {
                        Text(
                            text = name,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = address,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                OutlinedButton(
                    onClick = onDisconnect,
                    modifier = Modifier.testTag("disconnect_band_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.LinkOff,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.action_disconnect))
                }
            }

            if (connectionState is BleConnectionState.Connected) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TelemetryMiniStat(
                        icon = Icons.Rounded.BatteryStd,
                        label = stringResource(R.string.devices_telemetry_battery),
                        value = connectionState.batteryPercent?.let { "$it%" } ?: "—",
                        modifier = Modifier.weight(1f)
                    )
                    TelemetryMiniStat(
                        icon = Icons.Rounded.SignalCellularAlt,
                        label = stringResource(R.string.devices_telemetry_signal),
                        value = connectionState.rssi?.let { "$it dBm" } ?: "—",
                        modifier = Modifier.weight(1f)
                    )
                    TelemetryMiniStat(
                        icon = Icons.Rounded.Memory,
                        label = stringResource(R.string.devices_telemetry_gatt),
                        value = "${connectionState.servicesCount} svc",
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FilledTonalButton(
                        onClick = onVibrateTest,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("vibrate_band_test_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Vibration,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.devices_vibrate_test),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Button(
                        onClick = onSendTestStep,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("devices_send_sample_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.devices_send_sample),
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
private fun TelemetryMiniStat(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontFamily = JetBrainsMonoFamily,
                    fontWeight = FontWeight.Bold
                ),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun BleDeviceCard(
    device: BleDeviceItem,
    isConnected: Boolean,
    isConnecting: Boolean,
    onConnect: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(
            width = 1.dp,
            color = if (device.isXiaomiLikely) {
                XiaomiOrange.copy(alpha = 0.45f)
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = if (device.isXiaomiLikely) {
                    MaterialTheme.colorScheme.secondaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
                modifier = Modifier.size(44.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (device.isXiaomiLikely) Icons.Rounded.Watch else Icons.Rounded.Bluetooth,
                        contentDescription = null,
                        tint = if (device.isXiaomiLikely) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = device.name,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (device.isXiaomiLikely) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = XiaomiOrange.copy(alpha = 0.16f)
                        ) {
                            Text(
                                text = "XIAOMI",
                                style = MaterialTheme.typography.labelSmall,
                                color = XiaomiOrange,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                val signalInfo = if (device.rssi != 0) " • ${device.rssi} dBm" else " • Đã ghép nối"
                Text(
                    text = "${device.address}$signalInfo",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            FilledTonalButton(
                onClick = onConnect,
                enabled = !isConnected && !isConnecting,
                modifier = Modifier.testTag("connect_device_${device.address}")
            ) {
                Text(
                    text = when {
                        isConnected -> stringResource(R.string.status_connected)
                        isConnecting -> "…"
                        else -> stringResource(R.string.action_connect)
                    }
                )
            }
        }
    }
}
