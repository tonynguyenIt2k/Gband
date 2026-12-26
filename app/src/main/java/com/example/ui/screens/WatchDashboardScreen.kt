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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Directions
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.map.InAppRoutingEngine
import com.example.map.PlaceSearchResult
import com.example.model.BandDisplayMode
import com.example.model.BleConnectionState
import com.example.model.ManeuverType
import com.example.ui.BandNavUiState
import com.example.ui.components.LiveDarkMapCanvas
import com.example.ui.components.MiBandMapPillCanvas
import com.example.ui.theme.BadgeBlue
import com.example.ui.theme.BadgeGreen
import com.example.ui.theme.BadgeOrange
import com.example.ui.theme.BadgePurple
import com.example.ui.theme.CompanionBlue
import com.example.ui.theme.SpaceGroteskFamily
import com.example.ui.theme.XiaomiOrange
import com.example.util.GitHubReleaseInfo
import com.example.util.UpdateCheckResult

/**
 * G Navigation–style Home ("Trang chủ") Screen:
 * - Active Navigation Mode: Live dark map card ("Tuyến đường trực tiếp") with (50) & km/h overlays,
 *   "Trên đồng hồ [Chữ | Bản đồ]" instant switch, and "● LIVE / Dừng chỉ dẫn" giant blue turn arrow card.
 * - Idle Mode: Sleek Mi Band 11 live pill preview + Battery / Customize / Watch Apps cards,
 *   "Bạn muốn đi đâu?" live OSM search bar with GPS current address, and 1-tap BandNav Map / Google Maps launch.
 */
@Composable
fun WatchDashboardScreen(
    uiState: BandNavUiState,
    onOpenFullMap: () -> Unit,
    onOpenCustomizer: () -> Unit,
    onOpenConnectTab: () -> Unit,
    onSelectDisplayMode: (BandDisplayMode) -> Unit,
    onDestinationInputChange: (String) -> Unit,
    onSearchPlacesNow: (String) -> Unit,
    onStartInAppRoute: (PlaceSearchResult) -> Unit,
    onStopNavigation: () -> Unit,
    onLaunchGoogleMaps: () -> Unit,
    onSendTestStep: () -> Unit,
    onOpenNotificationAccess: () -> Unit,
    onRequestLocationPermission: () -> Unit,
    onDownloadUpdate: (GitHubReleaseInfo) -> Unit
) {
    val conn = uiState.connectionState
    val inAppNav = uiState.inAppNavigation
    val activeGoogleNav = uiState.currentNavigation
    val isLiveMode = inAppNav.isNavigating || activeGoogleNav.isActive

    val statusText = when (conn) {
        is BleConnectionState.Connected -> "Đã kết nối"
        is BleConnectionState.CompanionBridge -> "Đã kết nối"
        is BleConnectionState.Connecting -> "Đang kết nối…"
        BleConnectionState.Disconnected -> "Chưa kết nối"
    }
    val statusColor = when (conn) {
        is BleConnectionState.Connected, is BleConnectionState.CompanionBridge -> Color(0xFFD1D5DB)
        is BleConnectionState.Connecting -> BadgeOrange
        BleConnectionState.Disconnected -> MaterialTheme.colorScheme.onSurfaceVariant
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
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 112.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 1. G Navigation Top Bar: "BandNav 11" + Sparkle + Notification Bell + "Đã kết nối"
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "BandNav 11",
                            style = MaterialTheme.typography.headlineMedium.copy(
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = (-0.5).sp
                            ),
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = Color(0xFFFACC15),
                            modifier = Modifier.size(16.dp)
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        IconButton(
                            onClick = onOpenNotificationAccess,
                            modifier = Modifier.testTag("home_notification_bell_button")
                        ) {
                            Box {
                                Icon(
                                    imageVector = Icons.Outlined.Notifications,
                                    contentDescription = "Quyền thông báo dẫn đường",
                                    tint = MaterialTheme.colorScheme.onBackground,
                                    modifier = Modifier.size(24.dp)
                                )
                                if (!uiState.readiness.notificationListenerGranted) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .align(Alignment.TopEnd)
                                            .clip(CircleShape)
                                            .background(Color(0xFFEF4444))
                                    )
                                }
                            }
                        }

                        Surface(
                            onClick = onOpenConnectTab,
                            color = Color.Transparent,
                            shape = RoundedCornerShape(50),
                            modifier = Modifier.testTag("home_connection_status_button")
                        ) {
                            Text(
                                text = statusText,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                                color = statusColor,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp)
                            )
                        }
                    }
                }
            }

            // GitHub Update Available Banner (when newer release exists)
            val updateRes = uiState.updateCheckResult
            if (updateRes is UpdateCheckResult.UpdateAvailable) {
                item {
                    Surface(
                        onClick = { onDownloadUpdate(updateRes.release) },
                        shape = RoundedCornerShape(20.dp),
                        color = CompanionBlue.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, CompanionBlue.copy(alpha = 0.5f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("home_update_banner")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SystemUpdate,
                                contentDescription = null,
                                tint = CompanionBlue,
                                modifier = Modifier.size(22.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Có bản cập nhật ${updateRes.release.tagName}",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Nhấn để tải APK & .rpk mới nhất từ GitHub",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                contentDescription = null,
                                tint = CompanionBlue
                            )
                        }
                    }
                }
            }

            if (isLiveMode) {
                // =================================================================
                // ACTIVE LIVE NAVIGATION MODE (Matches Screenshots 02-15-19 & 02-15-21)
                // =================================================================

                // Card 1: "Tuyến đường trực tiếp" embedded dark map preview
                item {
                    val destinationLabel = inAppNav.route?.destinationName
                        ?: activeGoogleNav.roadName.ifBlank { "Đang đồng bộ tuyến đường" }
                    val speedText = inAppNav.currentLocation?.speedKmh?.toString() ?: "--"

                    Surface(
                        onClick = onOpenFullMap,
                        shape = RoundedCornerShape(26.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("home_live_map_card")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Tuyến đường trực tiếp",
                                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = destinationLabel,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = "BandNav Map",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(216.dp)
                                    .clip(RoundedCornerShape(20.dp))
                            ) {
                                LiveDarkMapCanvas(
                                    route = inAppNav.route,
                                    userLocation = inAppNav.currentLocation,
                                    darkMode = inAppNav.mapDarkMode,
                                    interactive = false,
                                    initialZoom = 15.6f,
                                    modifier = Modifier.fillMaxSize()
                                )

                                // Top-Left Red-Ring Speed Limit Badge (50)
                                SpeedLimitBadge(
                                    limit = inAppNav.speedLimitKmh,
                                    modifier = Modifier
                                        .align(Alignment.TopStart)
                                        .padding(12.dp)
                                )

                                // Bottom-Left Live Speed Box (-- km/h)
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = Color(0xDD1C2028),
                                    border = BorderStroke(1.dp, Color(0xFF475569)),
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(12.dp)
                                        .size(width = 58.dp, height = 58.dp)
                                ) {
                                    Column(
                                        modifier = Modifier.fillMaxSize(),
                                        verticalArrangement = Arrangement.Center,
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Text(
                                            text = speedText,
                                            color = Color.White,
                                            fontFamily = SpaceGroteskFamily,
                                            fontSize = 18.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Text(
                                            text = "km/h",
                                            color = Color(0xFFCBD5E1),
                                            fontSize = 11.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Row: "Trên đồng hồ" + Segmented Pill Switch [ Chữ | Bản đồ ]
                item {
                    OnWatchModeToggleRow(
                        selectedMode = uiState.preferences.interfaceConfig.displayMode,
                        onSelectMode = onSelectDisplayMode
                    )
                }

                // Card 2: "● LIVE" + "Dừng chỉ dẫn" + Giant Vivid Blue Maneuver Arrow
                item {
                    val liveManeuver = inAppNav.currentStep?.maneuver ?: activeGoogleNav.maneuver
                    val liveDistance = if (inAppNav.isNavigating) {
                        InAppRoutingEngine.formatDistanceVi(inAppNav.distanceToNextTurnMeters)
                    } else {
                        activeGoogleNav.distanceText.ifBlank { "0 m" }
                    }
                    val liveInstruction = if (inAppNav.isNavigating) {
                        inAppNav.currentStep?.instructionVi ?: "Tiếp tục theo tuyến"
                    } else {
                        activeGoogleNav.instruction.ifBlank { "Tiếp tục theo tuyến" }
                    }

                    Surface(
                        shape = RoundedCornerShape(28.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 18.dp, vertical = 18.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(10.dp)
                                                .clip(CircleShape)
                                                .background(Color(0xFFEF4444))
                                        )
                                        Text(
                                            text = "LIVE",
                                            color = Color(0xFFEF4444),
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }

                                Surface(
                                    onClick = onStopNavigation,
                                    shape = RoundedCornerShape(50),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier.testTag("home_stop_guidance_button")
                                ) {
                                    Text(
                                        text = "Dừng chỉ dẫn",
                                        color = MaterialTheme.colorScheme.onSurface,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(6.dp))

                            Icon(
                                imageVector = mapManeuverVector(liveManeuver),
                                contentDescription = liveManeuver.vietnameseLabel,
                                tint = Color(0xFF4B9BFF),
                                modifier = Modifier.size(84.dp)
                            )

                            Text(
                                text = liveDistance,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontFamily = SpaceGroteskFamily,
                                fontSize = 42.sp,
                                fontWeight = FontWeight.Bold
                            )

                            Text(
                                text = liveInstruction,
                                color = MaterialTheme.colorScheme.onSurface,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )

                            Spacer(modifier = Modifier.height(4.dp))
                        }
                    }
                }
            } else {
                // =================================================================
                // IDLE HOME MODE (G Navigation Home Dashboard + Live Map & Search)
                // =================================================================

                // Card 1: "Bạn muốn đi đâu?" In-App BandNav Map Search Card
                item {
                    Surface(
                        shape = RoundedCornerShape(26.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedTextField(
                                value = uiState.destinationInput,
                                onValueChange = onDestinationInputChange,
                                placeholder = {
                                    Text(
                                        text = "Bạn muốn đi đâu?",
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Search,
                                        contentDescription = null,
                                        tint = CompanionBlue
                                    )
                                },
                                trailingIcon = {
                                    if (inAppNav.isSearchingPlaces || inAppNav.isCalculatingRoute) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp,
                                            color = CompanionBlue
                                        )
                                    } else if (uiState.destinationInput.isNotEmpty()) {
                                        IconButton(onClick = { onDestinationInputChange("") }) {
                                            Icon(
                                                imageVector = Icons.Rounded.Close,
                                                contentDescription = "Xóa",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    } else {
                                        IconButton(
                                            onClick = onOpenFullMap,
                                            modifier = Modifier.testTag("home_open_full_map_icon")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Map,
                                                contentDescription = "Mở bản đồ trực tiếp",
                                                tint = CompanionBlue
                                            )
                                        }
                                    }
                                },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(
                                    onSearch = { onSearchPlacesNow(uiState.destinationInput) }
                                ),
                                shape = RoundedCornerShape(18.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = CompanionBlue,
                                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("home_search_destination_input")
                            )

                            // Live Search Results from Nominatim directly on Home
                            AnimatedVisibility(visible = inAppNav.searchResults.isNotEmpty()) {
                                Column {
                                    inAppNav.searchResults.take(5).forEachIndexed { idx, place ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable { onStartInAppRoute(place) }
                                                .padding(vertical = 10.dp, horizontal = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.LocationOn,
                                                contentDescription = null,
                                                tint = CompanionBlue,
                                                modifier = Modifier.size(20.dp)
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = place.shortName,
                                                    style = MaterialTheme.typography.titleSmall,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = place.addressDetail,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            Icon(
                                                imageVector = Icons.Rounded.Directions,
                                                contentDescription = "Bắt đầu dẫn đường",
                                                tint = CompanionBlue,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                        if (idx < inAppNav.searchResults.take(5).lastIndex) {
                                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                        }
                                    }
                                }
                            }

                            // Current GPS Address row
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable {
                                        if (!uiState.readiness.locationPermissionGranted) {
                                            onRequestLocationPermission()
                                        } else {
                                            onOpenFullMap()
                                        }
                                    }
                                    .padding(horizontal = 6.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MyLocation,
                                    contentDescription = null,
                                    tint = CompanionBlue,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = inAppNav.currentAddressText.ifBlank {
                                        if (uiState.readiness.locationPermissionGranted) {
                                            "Vị trí hiện tại: Đang định vị GPS…"
                                        } else {
                                            "Nhấn để bật GPS & xem bản đồ trực tiếp"
                                        }
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            // Embedded Live Dark Map Preview on Home (tap to open full map!)
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(148.dp)
                                    .clip(RoundedCornerShape(18.dp))
                                    .clickable { onOpenFullMap() }
                                    .testTag("home_idle_map_preview")
                            ) {
                                LiveDarkMapCanvas(
                                    route = null,
                                    userLocation = inAppNav.currentLocation,
                                    darkMode = inAppNav.mapDarkMode,
                                    interactive = false,
                                    initialZoom = 15.0f,
                                    modifier = Modifier.fillMaxSize()
                                )
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = Color(0xCC0D0F14),
                                    border = BorderStroke(1.dp, Color(0xFF334155)),
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(10.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Map,
                                            contentDescription = null,
                                            tint = CompanionBlue,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = "Mở BandNav Map",
                                            color = Color.White,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Row: "Trên đồng hồ" + Segmented Pill Switch [ Chữ | Bản đồ ]
                item {
                    OnWatchModeToggleRow(
                        selectedMode = uiState.preferences.interfaceConfig.displayMode,
                        onSelectMode = onSelectDisplayMode
                    )
                }

                // Card 2: G Navigation Watch Preview + Pin / Tùy chỉnh giao diện / Ứng dụng
                item {
                    val isHonorWatch = uiState.preferences.watchDeviceType == com.example.model.WatchDeviceType.HONOR_CHOICE_WATCH
                    val defaultWatchName = uiState.preferences.watchDeviceType.displayNameVi
                    val batteryText = when (conn) {
                        is BleConnectionState.Connected -> conn.batteryPercent?.let { "Pin $it%" } ?: "Đang kết nối BLE"
                        is BleConnectionState.CompanionBridge -> "Cầu nối ${conn.companionAppName}"
                        is BleConnectionState.Connecting -> "Đang kết nối…"
                        BleConnectionState.Disconnected -> uiState.preferences.lastDeviceName ?: "Chưa ghép nối"
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Left: Realistic Watch Hardware Preview (Mi Band 11 pill or Honor Watch 2 Pro 390x450)
                        MiBandMapPillCanvas(
                            config = uiState.preferences.interfaceConfig,
                            navigationStep = uiState.currentNavigation,
                            stripDiacritics = uiState.preferences.stripDiacritics,
                            watchDeviceType = uiState.preferences.watchDeviceType,
                            modifier = Modifier
                                .width(if (isHonorWatch) 144.dp else 124.dp)
                                .clickable { onOpenCustomizer() }
                                .testTag("home_watch_pill_preview")
                        )

                        // Right: Stacked G Navigation Quick Tiles
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            HomeWatchMiniCard(
                                icon = Icons.Rounded.BatteryChargingFull,
                                iconTint = BadgeGreen,
                                title = batteryText,
                                subtitle = uiState.preferences.lastDeviceName ?: defaultWatchName,
                                onClick = onOpenConnectTab,
                                tag = "home_battery_card"
                            )
                            HomeWatchMiniCard(
                                icon = Icons.Rounded.Palette,
                                iconTint = BadgePurple,
                                title = "Tùy chỉnh giao diện",
                                subtitle = "${uiState.preferences.interfaceConfig.displayMode.labelVi} • ${uiState.preferences.interfaceConfig.mapThemeStyle.labelVi}",
                                onClick = onOpenCustomizer,
                                tag = "home_customizer_card"
                            )
                            HomeWatchMiniCard(
                                icon = Icons.Rounded.Apps,
                                iconTint = BadgeBlue,
                                title = if (isHonorWatch) "Watch 2 Pro (390×450)" else "Ứng dụng đồng hồ",
                                subtitle = if (isHonorWatch) {
                                    "Bản đồ + Sơ đồ rẽ qua HONOR Health"
                                } else if (uiState.preferences.xiaomiAuthKey.length == 32) {
                                    "Sẵn sàng tải BandNav .rpk"
                                } else {
                                    "Nạp từ nhật ký Mi Fitness"
                                },
                                onClick = onOpenConnectTab,
                                tag = "home_watch_apps_card"
                            )
                        }
                    }
                }

                // Card 3: Quick Google Maps Text Navigation & Test Push
                item {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onLaunchGoogleMaps() }
                                    .testTag("home_google_maps_bridge_row"),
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
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(XiaomiOrange.copy(alpha = 0.16f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Directions,
                                            contentDescription = null,
                                            tint = XiaomiOrange,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                    Column {
                                        Text(
                                            text = "Điều hướng bằng Google Maps",
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = "Tự động đồng bộ ngã rẽ sang ${uiState.preferences.watchDeviceType.displayNameVi} khi chạy nền",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Surface(
                                    onClick = onOpenFullMap,
                                    shape = RoundedCornerShape(50),
                                    color = CompanionBlue,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("home_start_bandnav_map_button")
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = "Mở Bản đồ",
                                            color = Color.White,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                                Surface(
                                    onClick = onSendTestStep,
                                    shape = RoundedCornerShape(50),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("home_send_test_step_button")
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = "Gửi thử lên Band",
                                            color = MaterialTheme.colorScheme.onSurface,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OnWatchModeToggleRow(
    selectedMode: BandDisplayMode,
    onSelectMode: (BandDisplayMode) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = "Trên đồng hồ",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Surface(
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.width(216.dp)
        ) {
            Row(
                modifier = Modifier.padding(3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BandDisplayMode.entries.forEach { mode ->
                    val selected = selectedMode == mode
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                            .clip(RoundedCornerShape(50))
                            .background(
                                if (selected) MaterialTheme.colorScheme.surfaceContainerHighest else Color.Transparent
                            )
                            .clickable { onSelectMode(mode) }
                            .testTag("home_watch_mode_${mode.name.lowercase()}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = mode.labelVi,
                            color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 14.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeWatchMiniCard(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    tag: String
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(tag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(iconTint.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}
