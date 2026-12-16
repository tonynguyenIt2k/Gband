package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.BatteryFull
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.model.BandScreenProfile
import com.example.model.BleConnectionState
import com.example.model.BleDeviceItem
import com.example.ui.BandNavUiState
import com.example.ui.components.MiFitnessLogGuideSheetContent
import com.example.ui.components.WatchSetupWizardContent
import com.example.ui.theme.BadgeBlue
import com.example.ui.theme.BadgeGray
import com.example.ui.theme.BadgeGreen
import com.example.ui.theme.BadgeIndigo
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.SpaceGroteskFamily
import com.example.ui.theme.XiaomiOrange
import com.example.util.ExtractedMiBandInfo
import com.example.util.GitHubReleaseInfo
import com.example.util.UpdateCheckResult

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WatchDashboardScreen(
    uiState: BandNavUiState,
    onOpenCustomizer: () -> Unit,
    onToggleScan: () -> Unit,
    onToggleXiaomiFilter: (Boolean) -> Unit,
    onConnectDevice: (BleDeviceItem) -> Unit,
    onConnectViaMiFitnessBridge: (String, String) -> Unit,
    onDisconnectDevice: () -> Unit,
    onVibrateTest: () -> Unit,
    onSendTestStep: () -> Unit,
    onRequestBlePermissions: () -> Unit,
    onRequestEnableBluetooth: () -> Unit,
    onOpenNotificationAccess: () -> Unit,
    onRequestPostNotificationPermission: () -> Unit,
    onOpenMiFitness: () -> Unit,
    onDownloadUpdate: (GitHubReleaseInfo) -> Unit,
    onSelectScreenProfile: (BandScreenProfile) -> Unit,
    onInstallRpkToBand: (String) -> Unit,
    onExportRpkFile: () -> Unit,
    onRenderAndSendTest: () -> Unit,
    onLaunchGoogleMaps: () -> Unit,
    onPickMiFitnessLogFile: () -> Unit,
    onSelectExtractedMiBand: (ExtractedMiBandInfo) -> Unit,
    onResetMiFitnessLogResult: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showBandsSheet by remember { mutableStateOf(false) }
    var showGuideSheet by remember { mutableStateOf(false) }
    var showSetupWizard by remember { mutableStateOf(false) }
    var showMiFitnessLogGuide by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }

    val connected = uiState.connectionState as? BleConnectionState.Connected
    val companionBridge = uiState.connectionState as? BleConnectionState.CompanionBridge
    val connecting = uiState.connectionState as? BleConnectionState.Connecting
    val isActiveLink = connected != null || companionBridge != null

    val displayDeviceName = when {
        connected != null -> connected.deviceName
        companionBridge != null -> companionBridge.deviceName
        connecting != null -> connecting.deviceName
        !uiState.preferences.lastDeviceName.isNullOrBlank() -> uiState.preferences.lastDeviceName
        else -> "Xiaomi Smart Band 11"
    }

    val statusText = when (uiState.connectionState) {
        is BleConnectionState.Connected -> stringResource(R.string.status_connected)
        is BleConnectionState.CompanionBridge -> "Cầu nối Mi Fitness • Đang hoạt động"
        is BleConnectionState.Connecting -> stringResource(R.string.status_connecting)
        BleConnectionState.Disconnected -> stringResource(R.string.status_disconnected)
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 108.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column(
                modifier = Modifier
                    .widthIn(max = 620.dp)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Top Header: "Đồng hồ" + Right "B Bands ⌄" selector (matches Screenshot 1)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = stringResource(R.string.watch_title),
                        style = MaterialTheme.typography.displaySmall.copy(
                            fontSize = 32.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = MaterialTheme.colorScheme.onBackground
                    )

                    Surface(
                        onClick = { showBandsSheet = true },
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("bands_picker_button"),
                        shape = RoundedCornerShape(50),
                        color = Color.Transparent
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .background(XiaomiOrange),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "B",
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                            }
                            Text(
                                text = stringResource(R.string.watch_bands_picker),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Icon(
                                imageVector = Icons.Rounded.KeyboardArrowDown,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                // Connected Device Title Row + Blue (...) Action Menu
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = displayDeviceName,
                            style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp),
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (connecting != null) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(12.dp),
                                    strokeWidth = 1.8.dp
                                )
                            }
                            Text(
                                text = statusText,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (isActiveLink) {
                                    BadgeGreen
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    }

                    Box {
                        IconButton(
                            onClick = { showMoreMenu = true },
                            modifier = Modifier.testTag("watch_more_menu_button")
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = Color.Transparent,
                                border = BorderStroke(
                                    width = 1.5.dp,
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                                ),
                                modifier = Modifier.size(28.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.MoreHoriz,
                                        contentDescription = stringResource(R.string.cd_more_actions),
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }

                        DropdownMenu(
                            expanded = showMoreMenu,
                            onDismissRequest = { showMoreMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Quét & chọn Mi Band") },
                                leadingIcon = { Icon(Icons.Rounded.BluetoothSearching, contentDescription = null) },
                                onClick = {
                                    showMoreMenu = false
                                    showBandsSheet = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Rung thử đồng hồ") },
                                leadingIcon = { Icon(Icons.Rounded.Vibration, contentDescription = null) },
                                onClick = {
                                    showMoreMenu = false
                                    onVibrateTest()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Gửi thử chỉ dẫn lên Band") },
                                leadingIcon = { Icon(Icons.Rounded.Watch, contentDescription = null) },
                                onClick = {
                                    showMoreMenu = false
                                    onSendTestStep()
                                }
                            )
                            if (isActiveLink || connecting != null) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.action_disconnect)) },
                                    leadingIcon = { Icon(Icons.Rounded.LinkOff, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        onDisconnectDevice()
                                    }
                                )
                            }
                        }
                    }
                }

                // Auto-detected GitHub APK Update Banner
                val availableUpdate = uiState.updateCheckResult as? UpdateCheckResult.UpdateAvailable
                if (availableUpdate != null) {
                    Surface(
                        onClick = { onDownloadUpdate(availableUpdate.release) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("watch_update_available_banner"),
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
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
                                Icon(
                                    imageVector = Icons.Rounded.SystemUpdate,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Có bản mới ${availableUpdate.release.tagName}",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Text(
                                    text = "Nhấn để tải APK mới nhất từ GitHub",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                                )
                            }
                            Text(
                                text = "Tải APK",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                // Hero Action Card (matches Screenshot 1 card with centered copy + vivid blue pill CTA)
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 22.dp, vertical = 22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.watch_action_card_desc),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center
                        )

                        Button(
                            onClick = { showSetupWizard = true },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("open_setup_wizard_cta"),
                            shape = RoundedCornerShape(50),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = Color.White
                            ),
                            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.InstallMobile,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.watch_setup_cta),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = onOpenCustomizer,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("open_customizer_cta"),
                                shape = RoundedCornerShape(50)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Tune,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.watch_customize_cta),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            if (connected == null) {
                                FilledTonalButton(
                                    onClick = { showBandsSheet = true },
                                    modifier = Modifier
                                        .weight(0.85f)
                                        .height(48.dp)
                                        .testTag("open_ble_scanner_cta"),
                                    shape = RoundedCornerShape(50)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.BluetoothSearching,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "Quét BLE",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }

                // 2x2 Bento Stat Grid (matches Screenshot 1: Pin / Giao diện / Tín hiệu / Phần mềm)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    WatchBentoStatCard(
                        icon = Icons.Rounded.BatteryFull,
                        badgeColor = BadgeGreen,
                        label = stringResource(R.string.watch_stat_battery),
                        value = connected?.batteryPercent?.let { "$it%" } ?: "—",
                        showChevron = false,
                        testTag = "stat_card_battery",
                        onClick = { showBandsSheet = true },
                        modifier = Modifier.weight(1f)
                    )
                    WatchBentoStatCard(
                        icon = Icons.Rounded.GridView,
                        badgeColor = BadgeBlue,
                        label = stringResource(R.string.watch_stat_interface),
                        value = uiState.preferences.interfaceConfig.displayMode.labelVi,
                        showChevron = true,
                        testTag = "stat_card_interface",
                        onClick = onOpenCustomizer,
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    val signalValue = when {
                        connected?.rssi != null -> "${connected.rssi} dBm"
                        connected != null -> "${connected.servicesCount} GATT"
                        companionBridge != null -> "Mi Fitness"
                        else -> "${uiState.syncLogs.size} gói"
                    }
                    WatchBentoStatCard(
                        icon = Icons.Rounded.Memory,
                        badgeColor = BadgeIndigo,
                        label = stringResource(R.string.watch_stat_signal),
                        value = signalValue,
                        showChevron = false,
                        testTag = "stat_card_signal",
                        onClick = { showBandsSheet = true },
                        modifier = Modifier.weight(1f)
                    )

                    val firmwareValue = connected?.firmwareVersion?.takeIf { it.isNotBlank() }
                        ?: when {
                            connected != null -> "${connected.servicesCount} dịch vụ"
                            companionBridge != null -> "HyperOS"
                            else -> "Chưa đọc"
                        }
                    WatchBentoStatCard(
                        icon = Icons.Rounded.Settings,
                        badgeColor = BadgeGray,
                        label = stringResource(R.string.watch_stat_firmware),
                        value = firmwareValue,
                        showChevron = true,
                        testTag = "stat_card_firmware",
                        onClick = { showBandsSheet = true },
                        modifier = Modifier.weight(1f)
                    )
                }

                // "Hướng dẫn kết nối" Pill Row (matches Screenshot 1)
                Surface(
                    onClick = { showGuideSheet = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("connection_guide_button"),
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.HelpOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                        Text(
                            text = stringResource(R.string.watch_guide_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                // Subtle Mi Fitness troubleshooting hint (matches Screenshot 1 footer)
                Text(
                    text = stringResource(R.string.watch_mi_fitness_footer),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )
            }
        }
    }

    // BLE Band Scanner & Picker Bottom Sheet
    if (showBandsSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showBandsSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            BandsScannerSheetContent(
                uiState = uiState,
                onToggleScan = onToggleScan,
                onToggleXiaomiFilter = onToggleXiaomiFilter,
                onConnectDevice = { device ->
                    onConnectDevice(device)
                    showBandsSheet = false
                },
                onRequestBlePermissions = onRequestBlePermissions,
                onRequestEnableBluetooth = onRequestEnableBluetooth,
                onOpenMiFitnessLogGuide = {
                    showBandsSheet = false
                    onResetMiFitnessLogResult()
                    showMiFitnessLogGuide = true
                }
            )
        }
    }

    // All-in-App 4-Step Phone-Only Setup Wizard (Permissions -> Band 11 -> bandnav11.rpk -> Test)
    if (showSetupWizard) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showSetupWizard = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            WatchSetupWizardContent(
                uiState = uiState,
                onRequestBlePermissions = onRequestBlePermissions,
                onRequestEnableBluetooth = onRequestEnableBluetooth,
                onOpenNotificationAccess = onOpenNotificationAccess,
                onRequestPostNotificationPermission = onRequestPostNotificationPermission,
                onToggleScan = onToggleScan,
                onToggleXiaomiFilter = onToggleXiaomiFilter,
                onConnectDevice = onConnectDevice,
                onConnectViaMiFitnessBridge = onConnectViaMiFitnessBridge,
                onSelectScreenProfile = onSelectScreenProfile,
                onInstallRpkToBand = onInstallRpkToBand,
                onExportRpkFile = onExportRpkFile,
                onOpenMiFitness = onOpenMiFitness,
                onOpenMiFitnessLogGuide = {
                    onResetMiFitnessLogResult()
                    showMiFitnessLogGuide = true
                },
                onRenderAndSendTest = onRenderAndSendTest,
                onLaunchGoogleMaps = {
                    showSetupWizard = false
                    onLaunchGoogleMaps()
                },
                onFinish = { showSetupWizard = false }
            )
        }
    }

    // Interactive 5-Step Mi Fitness Log Extractor Sheet (Download/wearablelog/*.zip -> AuthKey + MAC)
    if (showMiFitnessLogGuide) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showMiFitnessLogGuide = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            MiFitnessLogGuideSheetContent(
                parseResult = uiState.miFitnessLogResult,
                onPickLogFile = onPickMiFitnessLogFile,
                onOpenMiFitness = onOpenMiFitness,
                onSelectExtractedDevice = { device ->
                    onSelectExtractedMiBand(device)
                    showMiFitnessLogGuide = false
                },
                onDismiss = { showMiFitnessLogGuide = false }
            )
        }
    }

    // Connection Guide Sheet
    if (showGuideSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showGuideSheet = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 22.dp, end = 22.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = stringResource(R.string.watch_guide_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                GuideStepItem(
                    number = "1",
                    title = "Cấp quyền Bluetooth BLE & ghép nối Mi Band 11",
                    body = "Nhấn 'Bands ⌄' ở góc trên phải để quét và kết nối Bluetooth trực tiếp với Xiaomi Smart Band 11 của bạn."
                )
                GuideStepItem(
                    number = "2",
                    title = "Bật quyền đọc thông báo Google Maps",
                    body = "Cho phép BandNav 11 đọc thông báo hệ thống để tự động lấy mũi tên rẽ, khoảng cách và tên đường từ Google Maps."
                )
                GuideStepItem(
                    number = "3",
                    title = "Bật cầu nối thông báo trong Mi Fitness",
                    body = "Mở Mi Fitness → Thiết bị → Thông báo ứng dụng → Bật cho BandNav 11 để Mi Band 11 HyperOS hiển thị chỉ dẫn tức thì."
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FilledTonalButton(
                        onClick = {
                            showGuideSheet = false
                            onOpenNotificationAccess()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Text("Quyền thông báo")
                    }
                    Button(
                        onClick = {
                            showGuideSheet = false
                            onOpenMiFitness()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                    ) {
                        Text("Mở Mi Fitness")
                    }
                }
            }
        }
    }
}

@Composable
private fun WatchBentoStatCard(
    icon: ImageVector,
    badgeColor: Color,
    label: String,
    value: String,
    showChevron: Boolean,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        modifier = modifier
            .height(142.dp)
            .testTag(testTag),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(badgeColor),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
                if (showChevron) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = value,
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontFamily = SpaceGroteskFamily,
                        fontWeight = FontWeight.Bold
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun GuideStepItem(number: String, title: String, body: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = number,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun BandsScannerSheetContent(
    uiState: BandNavUiState,
    onToggleScan: () -> Unit,
    onToggleXiaomiFilter: (Boolean) -> Unit,
    onConnectDevice: (BleDeviceItem) -> Unit,
    onRequestBlePermissions: () -> Unit,
    onRequestEnableBluetooth: () -> Unit,
    onOpenMiFitnessLogGuide: () -> Unit
) {
    val filterXiaomi = uiState.preferences.xiaomiFilterOnly
    val allDevices = (uiState.bondedDevices + uiState.scannedDevices)
        .distinctBy { it.address }
        .let { list -> if (filterXiaomi) list.filter { it.isXiaomiLikely } else list }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Chọn Xiaomi Smart Band",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface
        )

        FilledTonalButton(
            onClick = onOpenMiFitnessLogGuide,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("sheet_mifitness_log_extract_button"),
            shape = RoundedCornerShape(50)
        ) {
            Text(
                text = "Lấy nhật ký từ Mi Fitness (Tự lấy AuthKey)",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (!uiState.readiness.bluetoothPermissionsGranted) {
            Button(
                onClick = onRequestBlePermissions,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("sheet_grant_ble_button"),
                shape = RoundedCornerShape(50)
            ) {
                Icon(Icons.Rounded.Bluetooth, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Cấp quyền Bluetooth BLE")
            }
        } else if (!uiState.readiness.bluetoothEnabled) {
            Button(
                onClick = onRequestEnableBluetooth,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(50)
            ) {
                Text(stringResource(R.string.action_turn_on_bt))
            }
        } else {
            Button(
                onClick = onToggleScan,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("sheet_ble_scan_button"),
                shape = RoundedCornerShape(50)
            ) {
                if (uiState.isScanning) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = Color.White
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.devices_scan_stop))
                } else {
                    Icon(Icons.Rounded.BluetoothSearching, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.devices_scan_start))
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = filterXiaomi,
                onClick = { onToggleXiaomiFilter(true) },
                label = { Text("Chỉ Xiaomi / Band") }
            )
            FilterChip(
                selected = !filterXiaomi,
                onClick = { onToggleXiaomiFilter(false) },
                label = { Text("Tất cả BLE") }
            )
        }

        if (allDevices.isEmpty()) {
            Text(
                text = "Chưa tìm thấy vòng tay nào. Hãy bật Bluetooth, đưa Mi Band 11 lại gần và nhấn Quét.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 12.dp)
            )
        } else {
            LazyColumn(
                modifier = Modifier.height(260.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(allDevices, key = { it.address }) { device ->
                    Surface(
                        onClick = { onConnectDevice(device) },
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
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
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (device.isXiaomiLikely) XiaomiOrange else BadgeBlue
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Watch,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Column {
                                    Text(
                                        text = device.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = device.address + if (device.rssi != 0) " • ${device.rssi} dBm" else " • Đã ghép nối",
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFamily = JetBrainsMonoFamily
                                        ),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Text(
                                text = stringResource(R.string.action_connect),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    }
}
