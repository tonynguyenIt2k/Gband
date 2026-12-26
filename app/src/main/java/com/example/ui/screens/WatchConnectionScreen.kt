package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothConnected
import androidx.compose.material.icons.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ble.MiBandSppTransport
import com.example.ble.RpkInstallState
import com.example.ble.XiaomiVelaProto
import com.example.model.BleConnectionState
import com.example.model.BleDeviceItem
import com.example.model.WatchBrand
import com.example.model.WatchDeviceType
import com.example.ui.BandNavUiState
import com.example.ui.components.HonorChoiceWatchCard
import com.example.ui.components.MiFitnessLogGuideSheetContent
import com.example.ui.components.WatchAppsManagerCard
import com.example.ui.components.WatchDeviceTypeSelectorPill
import com.example.ui.theme.BadgeBlue
import com.example.ui.theme.BadgeGreen
import com.example.ui.theme.CompanionBlue
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.SpaceGroteskFamily
import com.example.ui.theme.XiaomiOrange
import com.example.util.ExtractedMiBandInfo
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WatchConnectionScreen(
    uiState: BandNavUiState,
    onToggleScan: () -> Unit,
    onSelectWatchDeviceType: (WatchDeviceType) -> Unit,
    onSelectDisplayMode: (com.example.model.BandDisplayMode) -> Unit = {},
    onConnectDevice: (BleDeviceItem) -> Unit,
    onConnectViaMiFitnessBridge: (String, String) -> Unit,
    onDisconnectDevice: () -> Unit,
    onVibrateTest: () -> Unit,
    onSendTestNavToWatch: () -> Unit,
    onToggleLiveWatchNavChannel: () -> Unit,
    onInstallRpkToBand: (String) -> Unit,
    onPickCustomRpkFile: () -> Unit,
    onExportRpkFile: () -> Unit,
    onRefreshWatchApps: () -> Unit,
    onDeleteWatchApp: (XiaomiVelaProto.RpkInstalledApp) -> Unit,
    onPickMiFitnessLogFile: () -> Unit,
    onSelectExtractedMiBand: (ExtractedMiBandInfo) -> Unit,
    onResetMiFitnessLogResult: () -> Unit,
    onOpenMiFitness: () -> Unit,
    onOpenHonorHealth: () -> Unit,
    onRequestBlePermissions: () -> Unit,
    onRequestEnableBluetooth: () -> Unit,
    onRequestLocationPermission: () -> Unit,
    onOpenNotificationAccess: () -> Unit,
    onRequestPostNotificationPermission: () -> Unit
) {
    val context = LocalContext.current
    var showLogGuideSheet by remember { mutableStateOf(false) }
    var copiedSppLogs by remember { mutableStateOf(false) }

    val watchType = uiState.preferences.watchDeviceType
    val isHonorWatch = watchType == WatchDeviceType.HONOR_CHOICE_WATCH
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
        else -> uiState.preferences.lastDeviceName ?: watchType.displayNameVi
    }

    val installState = uiState.rpkInstallState
    val isInstallingOverlay = installState is RpkInstallState.Authenticating ||
        installState is RpkInstallState.Transferring

    val nearbyDevices = remember(
        uiState.bondedDevices,
        uiState.scannedDevices,
        uiState.preferences.xiaomiFilterOnly,
        watchType
    ) {
        val map = LinkedHashMap<String, BleDeviceItem>()
        uiState.bondedDevices.forEach { map[it.address] = it }
        uiState.scannedDevices.forEach { map[it.address] = it }
        val all = map.values.toList()
        val supported = all.filter { it.isSupportedWatchLikely }
        val base = if (supported.isNotEmpty()) supported else all
        val preferredBrand = if (isHonorWatch) WatchBrand.HONOR else WatchBrand.XIAOMI
        base.sortedWith(
            compareByDescending<BleDeviceItem> { it.watchBrand == preferredBrand }
                .thenByDescending { it.isSupportedWatchLikely }
                .thenByDescending { it.isBonded }
        )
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
                .widthIn(max = 600.dp)
                .then(if (isInstallingOverlay) Modifier.blur(14.dp) else Modifier),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 112.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Ứng dụng trên đồng hồ",
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    val statusLabel = when (conn) {
                        is BleConnectionState.Connected -> "Đã kết nối"
                        is BleConnectionState.CompanionBridge -> "Cầu nối"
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

            // Watch Model Selector Pill (Xiaomi Smart Band 11 vs Honor Choice Watch)
            item {
                WatchDeviceTypeSelectorPill(
                    selected = watchType,
                    onSelect = onSelectWatchDeviceType
                )
            }

            if (isHonorWatch) {
                item {
                    HonorChoiceWatchCard(
                        connectionState = conn,
                        readiness = uiState.readiness,
                        activeDeviceName = activeName,
                        activeDeviceAddress = activeMac,
                        interfaceConfig = uiState.preferences.interfaceConfig,
                        currentNavigation = uiState.currentNavigation,
                        stripDiacritics = uiState.preferences.stripDiacritics,
                        onSelectDisplayMode = onSelectDisplayMode,
                        onActivateHonorBridge = {
                            onConnectViaMiFitnessBridge(
                                activeName.ifBlank { "Honor Choice Watch 2 Pro" },
                                activeMac?.takeIf { it.isNotBlank() } ?: "HONOR_HEALTH_BRIDGE"
                            )
                        },
                        onSendTestNavToWatch = onSendTestNavToWatch,
                        onOpenHonorHealth = onOpenHonorHealth,
                        onOpenNotificationAccess = onOpenNotificationAccess,
                        onRequestPostNotificationPermission = onRequestPostNotificationPermission
                    )
                }
            } else {
            // 1. Primary Watch App Card (Exact G Navigation Screenshot 03-05-07 Style!)
            item {
                val rpkInfo = uiState.bundledRpkInfo
                val rpkSizeKb = String.format(Locale.US, "%.1f KB", rpkInfo.sizeBytes / 1024.0)

                Surface(
                    shape = RoundedCornerShape(26.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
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
                                    imageVector = Icons.Rounded.Navigation,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(26.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "BandNav 11",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (installState is RpkInstallState.Completed) {
                                        "Đã cài • Phiên bản ${rpkInfo.versionName} • $rpkSizeKb"
                                    } else {
                                        "Phiên bản ${rpkInfo.versionName} • $rpkSizeKb"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (installState is RpkInstallState.Completed) BadgeGreen else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (rpkInfo.isSingleBlockCompact) {
                                    Text(
                                        text = "Tối ưu 1 khối (< 12 KB) • ${rpkInfo.packageId}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                        color = BadgeGreen,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        // Result / Diagnostic Banner (honest status when completed or fallback needed)
                        when (installState) {
                            is RpkInstallState.Completed -> {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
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
                                    shape = RoundedCornerShape(16.dp),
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
                            else -> Unit
                        }

                        // Full-width Vivid Blue Primary CTA ("Cài lên đồng hồ" — no text clipping!)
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
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("connect_upload_rpk_button")
                        ) {
                            Text(
                                text = "Cài lên đồng hồ",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        // Full-width Tonal Secondary Export CTA ("Lưu file .rpk")
                        FilledTonalButton(
                            onClick = onExportRpkFile,
                            shape = RoundedCornerShape(50),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("connect_export_rpk_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SaveAlt,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Lưu file bandnav11.rpk",
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        // Zero-permission SAF custom .rpk installer (for AIoT-IDE / BandBBS packages)
                        OutlinedButton(
                            onClick = {
                                if (!hasValidKey) {
                                    showLogGuideSheet = true
                                } else {
                                    onPickCustomRpkFile()
                                }
                            },
                            shape = RoundedCornerShape(50),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("install_custom_rpk_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.UploadFile,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Cài tệp .rpk khác từ máy",
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        // Live BandNav 11 SPP channel status & 1-tap handshake button
                        val linkState = uiState.watchNavLinkState
                        val linkActive = linkState is MiBandSppTransport.WatchNavLinkState.SppReady ||
                            linkState is MiBandSppTransport.WatchNavLinkState.WatchAppLinked
                        val linkTitle = when (linkState) {
                            is MiBandSppTransport.WatchNavLinkState.WatchAppLinked ->
                                "HUD BandNav 11 đã bắt tay (${linkState.envelopeSummary})"
                            is MiBandSppTransport.WatchNavLinkState.SppReady ->
                                "Kênh SPP sẵn sàng (${linkState.transportLabel}) — hãy mở BandNav 11 trên đồng hồ"
                            MiBandSppTransport.WatchNavLinkState.Connecting ->
                                "Đang mở kênh SPP dẫn đường trực tiếp…"
                            MiBandSppTransport.WatchNavLinkState.Disconnected ->
                                "Kênh đồng bộ HUD trực tiếp chưa mở — đóng Mi Fitness nếu bị chiếm Bluetooth"
                        }
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = when (linkState) {
                                is MiBandSppTransport.WatchNavLinkState.WatchAppLinked -> BadgeGreen.copy(alpha = 0.14f)
                                is MiBandSppTransport.WatchNavLinkState.SppReady -> CompanionBlue.copy(alpha = 0.14f)
                                else -> MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            border = BorderStroke(
                                1.dp,
                                when (linkState) {
                                    is MiBandSppTransport.WatchNavLinkState.WatchAppLinked -> BadgeGreen.copy(alpha = 0.5f)
                                    is MiBandSppTransport.WatchNavLinkState.SppReady -> CompanionBlue.copy(alpha = 0.45f)
                                    else -> MaterialTheme.colorScheme.outlineVariant
                                }
                            )
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(9.dp)
                                            .clip(CircleShape)
                                            .background(
                                                when (linkState) {
                                                    is MiBandSppTransport.WatchNavLinkState.WatchAppLinked -> BadgeGreen
                                                    is MiBandSppTransport.WatchNavLinkState.SppReady -> CompanionBlue
                                                    else -> XiaomiOrange
                                                }
                                            )
                                    )
                                    Text(
                                        text = linkTitle,
                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                if (linkState is MiBandSppTransport.WatchNavLinkState.Disconnected) {
                                    Text(
                                        text = stringResource(R.string.spp_hint_hyperos_disconnected),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                } else if (linkState is MiBandSppTransport.WatchNavLinkState.SppReady) {
                                    Text(
                                        text = stringResource(R.string.spp_hint_wait_watch_handshake),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                OutlinedButton(
                                    onClick = {
                                        if (!hasValidKey) {
                                            showLogGuideSheet = true
                                        } else {
                                            onToggleLiveWatchNavChannel()
                                        }
                                    },
                                    enabled = linkState !is MiBandSppTransport.WatchNavLinkState.Connecting && !isInstallingOverlay,
                                    shape = RoundedCornerShape(50),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("connect_toggle_live_nav_channel")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Podcasts,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = if (linkActive) "Ngắt kênh SPP dẫn đường" else "Mở kênh SPP chờ BandNav 11",
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        // 1-tap dual-channel test (direct encrypted SPP notification + BandNav HUD)
                        FilledTonalButton(
                            onClick = {
                                if (!hasValidKey && activeMac.isNullOrBlank()) {
                                    showLogGuideSheet = true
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
                                .testTag("connect_send_test_nav_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Navigation,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Gửi thử chỉ đường lên đồng hồ",
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // 1.5 Installed Watch Apps Manager (View & Delete .rpk apps directly on Mi Band 11)
            item {
                WatchAppsManagerCard(
                    watchAppsState = uiState.watchAppsState,
                    hasValidKey = hasValidKey,
                    isBusyInstalling = isInstallingOverlay,
                    onRefreshApps = onRefreshWatchApps,
                    onDeleteApp = onDeleteWatchApp,
                    onNeedAuthKey = { showLogGuideSheet = true }
                )
            }
            }

            // Inline recent watch sync diagnostic logs (Vela SPP for Xiaomi; HONOR Health/BLE for Honor)
            val allRecentWatchLogs = if (isHonorWatch) {
                uiState.syncLogs.filter {
                    it.channel.contains("HONOR", ignoreCase = true) ||
                        it.channel.startsWith("BLE") ||
                        it.channel.startsWith("Google Maps")
                }
            } else {
                uiState.syncLogs.filter { it.channel.startsWith("Vela") }
            }
            val recentVelaLogs = allRecentWatchLogs.take(8)
            if (recentVelaLogs.isNotEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("inline_vela_spp_logs_card")
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Terminal,
                                        contentDescription = null,
                                        tint = CompanionBlue,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = if (isHonorWatch) "Nhật ký Honor Choice gần nhất" else "Nhật ký SPP gần nhất",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                TextButton(
                                    onClick = {
                                        val exportText = allRecentWatchLogs.take(15).joinToString("\n") { e ->
                                            "${e.timestampFormatted} [${e.channel}] ${e.summary}"
                                        }
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                        cm?.setPrimaryClip(ClipData.newPlainText("BandNav SPP Logs", exportText))
                                        copiedSppLogs = true
                                        Toast.makeText(
                                            context,
                                            context.getString(R.string.spp_logs_copied_toast),
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    },
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("copy_vela_spp_logs_button")
                                ) {
                                    Icon(
                                        imageVector = if (copiedSppLogs) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                                        contentDescription = stringResource(R.string.cd_copy_spp_logs),
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(
                                            if (copiedSppLogs) R.string.spp_logs_copied else R.string.spp_copy_logs
                                        ),
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
                                    )
                                }
                            }
                            recentVelaLogs.forEach { entry ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.Top
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .padding(top = 5.dp)
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(if (entry.success) BadgeGreen else XiaomiOrange)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${entry.timestampFormatted} • ${entry.channel}",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                            color = CompanionBlue
                                        )
                                        Text(
                                            text = entry.summary,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 2. "Đồng hồ trong Mi Fitness" Card (Xiaomi Band 11 only)
            if (!isHonorWatch) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Đồng hồ trong Mi Fitness",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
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
                            Text(
                                text = if (hasValidKey) {
                                    "Đã lấy được khóa của đồng hồ. Bấm Cài lên đồng hồ."
                                } else {
                                    "Chọn tệp nhật ký Mi Fitness (/Download/wearablelog/*.zip) để lấy khóa xác thực của đồng hồ."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            if (hasValidKey || !activeMac.isNullOrBlank()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .clickable { showLogGuideSheet = true }
                                        .padding(vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Podcasts,
                                            contentDescription = null,
                                            tint = CompanionBlue,
                                            modifier = Modifier.size(22.dp)
                                        )
                                        Column {
                                            Text(
                                                text = activeName,
                                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (!activeMac.isNullOrBlank()) {
                                                Text(
                                                    text = if (hasValidKey) {
                                                        "$activeMac • AuthKey ${authKey.take(6)}…${authKey.takeLast(4)}"
                                                    } else {
                                                        activeMac
                                                    },
                                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                                                    color = if (hasValidKey) BadgeGreen else MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TextButton(
                                    onClick = { showLogGuideSheet = true },
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("connect_open_mifitness_log_guide")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Description,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (hasValidKey) "Chọn nhật ký khác" else "Lấy nhật ký từ Mi Fitness",
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }

                                TextButton(
                                    onClick = onOpenMiFitness,
                                    modifier = Modifier.height(48.dp)
                                ) {
                                    Text("Mở Mi Fitness")
                                }
                            }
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
                            text = if (isHonorWatch) {
                                "Chưa thấy Honor Choice Watch nào. Hãy bật Bluetooth rồi nhấn Quét, hoặc bấm Kích hoạt Cầu nối HONOR Health ở trên để đồng bộ ngay."
                            } else {
                                "Chưa thấy đồng hồ nào. Hãy bật Bluetooth hoặc chọn tệp nhật ký Mi Fitness ở trên để tự động nạp Mi Band 11."
                            },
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
                                        text = "${device.address}${if (device.isBonded) " • Đã ghép nối" else ""}${if (device.watchBrand != WatchBrand.OTHER) " • ${device.watchBrand.badgeLabel}" else ""}",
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
                                Text(
                                    text = if (isHonorWatch) "Cầu nối HONOR Health" else "Cầu nối Mi Fitness",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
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

        // G Navigation Frosted Circular Progress Overlay ("Đang thiết lập — 30% — Đang cố cài lên đồng hồ…")
        AnimatedVisibility(
            visible = isInstallingOverlay,
            enter = fadeIn(tween(200)),
            exit = fadeOut(tween(180)),
            modifier = Modifier.fillMaxSize()
        ) {
            val targetProgress = when (installState) {
                is RpkInstallState.Authenticating -> installState.progress
                is RpkInstallState.Transferring -> 0.55f + (installState.progress * 0.45f)
                else -> 0f
            }.coerceIn(0f, 1f)

            val subtitleText = when (installState) {
                is RpkInstallState.Authenticating -> installState.stepLabel
                is RpkInstallState.Transferring ->
                    "Đang truyền lên đồng hồ (${installState.sentBytes / 1024}/${(installState.totalBytes / 1024).coerceAtLeast(1)} KB)…"
                else -> "Đang cố cài lên đồng hồ…"
            }

            WatchInstallProgressOverlay(
                progress = targetProgress,
                subtitle = subtitleText
            )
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
private fun WatchInstallProgressOverlay(
    progress: Float,
    subtitle: String
) {
    val animatedProgress by animateFloatAsState(
        targetValue = progress,
        animationSpec = tween(durationMillis = 360),
        label = "watch_install_ring"
    )
    val percent = (animatedProgress * 100f).roundToInt().coerceIn(0, 100)
    val trackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background.copy(alpha = 0.62f))
            .clickable(enabled = false) {},
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(32.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier
                .padding(horizontal = 28.dp)
                .widthIn(max = 330.dp)
                .fillMaxWidth()
                .shadow(20.dp, RoundedCornerShape(32.dp), clip = false)
                .testTag("watch_install_progress_overlay")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 28.dp, vertical = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                Box(
                    modifier = Modifier.size(136.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val strokePx = 11.dp.toPx()
                        drawArc(
                            color = trackColor,
                            startAngle = 0f,
                            sweepAngle = 360f,
                            useCenter = false,
                            style = Stroke(width = strokePx, cap = StrokeCap.Round)
                        )
                        drawArc(
                            color = CompanionBlue,
                            startAngle = -90f,
                            sweepAngle = (animatedProgress * 360f).coerceAtLeast(14f),
                            useCenter = false,
                            style = Stroke(width = strokePx, cap = StrokeCap.Round)
                        )
                    }
                    Text(
                        text = "$percent%",
                        fontFamily = SpaceGroteskFamily,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Đang thiết lập",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }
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
