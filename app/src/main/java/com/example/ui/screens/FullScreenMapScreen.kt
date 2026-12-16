package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DirectionsBike
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.NorthEast
import androidx.compose.material.icons.rounded.NorthWest
import androidx.compose.material.icons.rounded.RoundaboutRight
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.TurnLeft
import androidx.compose.material.icons.rounded.TurnRight
import androidx.compose.material.icons.rounded.TurnSharpLeft
import androidx.compose.material.icons.rounded.TurnSharpRight
import androidx.compose.material.icons.rounded.TwoWheeler
import androidx.compose.material.icons.rounded.UTurnLeft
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.map.InAppRoutingEngine
import com.example.map.PlaceSearchResult
import com.example.model.ManeuverType
import com.example.model.TravelMode
import com.example.ui.BandNavUiState
import com.example.ui.components.LiveDarkMapCanvas
import com.example.ui.theme.CompanionBlue
import com.example.ui.theme.SpaceGroteskFamily

@Composable
fun FullScreenMapScreen(
    uiState: BandNavUiState,
    onBack: () -> Unit,
    onDestinationInputChange: (String) -> Unit,
    onSearchNow: (String) -> Unit,
    onSelectTravelMode: (TravelMode) -> Unit,
    onStartRouteToPlace: (PlaceSearchResult) -> Unit,
    onStopNavigation: () -> Unit,
    onToggleVoiceMute: () -> Unit,
    onToggleMapDarkMode: () -> Unit,
    onRequestLocationPermission: () -> Unit
) {
    val nav = uiState.inAppNavigation
    var overviewMode by remember { mutableStateOf(false) }
    var recenterTrigger by remember { mutableIntStateOf(0) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF14161A))
    ) {
        // 1. Full-Bleed Interactive Dark/Light Street Map
        LiveDarkMapCanvas(
            route = nav.route,
            userLocation = nav.currentLocation,
            darkMode = nav.mapDarkMode,
            interactive = true,
            overviewMode = overviewMode,
            recenterTrigger = recenterTrigger,
            initialZoom = if (nav.isNavigating) 16.5f else 15.2f,
            modifier = Modifier.fillMaxSize()
        )

        // 2. Top Overlay: Active Turn-by-Turn Card (Screenshot 02-14-49) OR Destination Search Bar
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .widthIn(max = 560.dp)
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (nav.isNavigating && nav.route != null) {
                ActiveTurnByTurnBanner(
                    maneuver = nav.currentStep?.maneuver ?: ManeuverType.STRAIGHT,
                    distanceText = InAppRoutingEngine.formatDistanceVi(nav.distanceToNextTurnMeters),
                    instruction = nav.currentStep?.instructionVi ?: "Tiếp tục theo tuyến",
                    nextManeuver = nav.nextStep?.maneuver,
                    nextDistanceText = nav.nextStep?.let { InAppRoutingEngine.formatDistanceVi(it.distanceMeters) },
                    nextInstruction = nav.nextStep?.instructionVi
                )

                // Speed limit (50) + Live GPS Speed Tile (0 km/h)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SpeedLimitBadge(limit = nav.speedLimitKmh)
                    LiveSpeedTile(speedKmh = nav.currentLocation?.speedKmh ?: 0)
                }
            } else {
                // Search & Travel Mode Header when exploring the map
                MapSearchHeaderCard(
                    query = uiState.destinationInput,
                    isSearching = nav.isSearchingPlaces || nav.isCalculatingRoute,
                    selectedMode = uiState.selectedTravelMode,
                    results = nav.searchResults,
                    errorText = nav.routeError,
                    locationGranted = uiState.readiness.locationPermissionGranted,
                    onBack = onBack,
                    onQueryChange = onDestinationInputChange,
                    onSearchSubmit = { onSearchNow(uiState.destinationInput) },
                    onSelectMode = onSelectTravelMode,
                    onSelectPlace = onStartRouteToPlace,
                    onRequestLocation = onRequestLocationPermission
                )
            }
        }

        // 3. Right-Side Floating Circular Controls (matches Screenshot 02-14-49)
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 14.dp, top = 70.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            MapFloatingCircleButton(
                icon = if (nav.voiceMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                contentDescription = if (nav.voiceMuted) "Bật âm thanh" else "Tắt âm thanh",
                highlighted = false,
                onClick = onToggleVoiceMute,
                tag = "map_toggle_voice"
            )
            MapFloatingCircleButton(
                icon = Icons.Rounded.Layers,
                contentDescription = "Chuyển bản đồ tối/sáng",
                highlighted = !nav.mapDarkMode,
                onClick = onToggleMapDarkMode,
                tag = "map_toggle_layer"
            )
            MapFloatingCircleButton(
                icon = Icons.Rounded.Route,
                contentDescription = "Xem toàn tuyến đường",
                highlighted = overviewMode,
                onClick = { overviewMode = !overviewMode },
                tag = "map_toggle_overview"
            )
            MapFloatingCircleButton(
                icon = Icons.Rounded.MyLocation,
                contentDescription = "Về vị trí hiện tại",
                highlighted = false,
                onClick = {
                    if (!uiState.readiness.locationPermissionGranted) {
                        onRequestLocationPermission()
                    }
                    overviewMode = false
                    recenterTrigger += 1
                },
                tag = "map_recenter_gps"
            )
        }

        // 4. Watermark + Bottom Pure-Black ETA Bar (matches Screenshot 02-14-49)
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .widthIn(max = 560.dp)
        ) {
            Text(
                text = "BandNavMap",
                color = if (nav.mapDarkMode) Color.White.copy(alpha = 0.72f) else Color(0xFF1F2937).copy(alpha = 0.75f),
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(start = 16.dp, bottom = 8.dp)
            )

            if (nav.isNavigating && nav.route != null) {
                Surface(
                    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                    color = Color(0xFF050507),
                    border = BorderStroke(1.dp, Color(0xFF1F222A)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 20.dp, vertical = 18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        EtaMetricColumn(
                            value = nav.etaClockText.ifBlank { "--:--" },
                            label = "Giờ đến"
                        )
                        EtaMetricColumn(
                            value = InAppRoutingEngine.formatDurationVi(nav.remainingDurationSeconds),
                            label = "Thời gian"
                        )
                        EtaMetricColumn(
                            value = InAppRoutingEngine.formatDistanceVi(nav.remainingDistanceMeters),
                            label = "Quãng đường"
                        )
                        IconButton(
                            onClick = {
                                onStopNavigation()
                                onBack()
                            },
                            modifier = Modifier.testTag("map_stop_and_close_button")
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF1D1F24)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Dừng chỉ dẫn",
                                    tint = Color.White,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                    }
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
                    color = Color(0xFF0B0C10).copy(alpha = 0.96f),
                    border = BorderStroke(1.dp, Color(0xFF232630)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "Vị trí hiện tại",
                                color = Color(0xFF94A3B8),
                                fontSize = 12.sp
                            )
                            Text(
                                text = nav.currentAddressText.ifBlank {
                                    if (uiState.readiness.locationPermissionGranted) {
                                        "Đang xác định tọa độ GPS…"
                                    } else {
                                        "Nhấn biểu tượng GPS để định vị vị trí của bạn"
                                    }
                                },
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Surface(
                            onClick = onBack,
                            shape = RoundedCornerShape(50),
                            color = Color(0xFF1E222B),
                            modifier = Modifier.testTag("map_return_home_button")
                        ) {
                            Text(
                                text = "Trang chủ",
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ActiveTurnByTurnBanner(
    maneuver: ManeuverType,
    distanceText: String,
    instruction: String,
    nextManeuver: ManeuverType?,
    nextDistanceText: String?,
    nextInstruction: String?
) {
    Column {
        Surface(
            shape = RoundedCornerShape(
                topStart = 24.dp,
                topEnd = 24.dp,
                bottomStart = if (nextInstruction != null) 8.dp else 24.dp,
                bottomEnd = 24.dp
            ),
            color = Color(0xFF040406),
            border = BorderStroke(1.dp, Color(0xFF20222A)),
            modifier = Modifier
                .fillMaxWidth()
                .shadow(12.dp, RoundedCornerShape(24.dp))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Icon(
                    imageVector = mapManeuverVector(maneuver),
                    contentDescription = maneuver.vietnameseLabel,
                    tint = Color.White,
                    modifier = Modifier.size(46.dp)
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = distanceText,
                        color = Color.White,
                        fontFamily = SpaceGroteskFamily,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                    Text(
                        text = instruction,
                        color = Color(0xFFE5E7EB),
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        if (nextManeuver != null && nextDistanceText != null && nextInstruction != null) {
            Surface(
                shape = RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp),
                color = Color(0xFF0B0C10),
                border = BorderStroke(1.dp, Color(0xFF1F222A))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Tiếp theo",
                        color = Color(0xFF94A3B8),
                        fontSize = 13.sp
                    )
                    Icon(
                        imageVector = mapManeuverVector(nextManeuver),
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "$nextDistanceText  $nextInstruction",
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun MapSearchHeaderCard(
    query: String,
    isSearching: Boolean,
    selectedMode: TravelMode,
    results: List<PlaceSearchResult>,
    errorText: String?,
    locationGranted: Boolean,
    onBack: () -> Unit,
    onQueryChange: (String) -> Unit,
    onSearchSubmit: () -> Unit,
    onSelectMode: (TravelMode) -> Unit,
    onSelectPlace: (PlaceSearchResult) -> Unit,
    onRequestLocation: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = Color(0xFF0C0D11).copy(alpha = 0.96f),
        border = BorderStroke(1.dp, Color(0xFF252834)),
        modifier = Modifier
            .fillMaxWidth()
            .shadow(14.dp, RoundedCornerShape(24.dp))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("map_search_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Quay lại",
                        tint = Color.White
                    )
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    placeholder = {
                        Text(
                            text = "Bạn muốn đi đâu?",
                            color = Color(0xFF94A3B8),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSearchSubmit() }),
                    trailingIcon = {
                        if (isSearching) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = CompanionBlue
                            )
                        } else if (query.isNotEmpty()) {
                            IconButton(onClick = { onQueryChange("") }) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Xóa",
                                    tint = Color(0xFF94A3B8)
                                )
                            }
                        } else {
                            IconButton(onClick = onSearchSubmit) {
                                Icon(
                                    imageVector = Icons.Rounded.Search,
                                    contentDescription = "Tìm kiếm",
                                    tint = CompanionBlue
                                )
                            }
                        }
                    },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = CompanionBlue,
                        unfocusedBorderColor = Color(0xFF2B2E3A),
                        focusedContainerColor = Color(0xFF15171F),
                        unfocusedContainerColor = Color(0xFF15171F),
                        cursorColor = CompanionBlue
                    ),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("map_destination_input")
                )
            }

            // Travel mode compact pills
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val modes = listOf(
                    TravelMode.MOTORCYCLE to Icons.Rounded.TwoWheeler,
                    TravelMode.DRIVING to Icons.Rounded.DirectionsCar,
                    TravelMode.WALKING to Icons.Rounded.DirectionsWalk,
                    TravelMode.BICYCLING to Icons.Rounded.DirectionsBike
                )
                modes.forEach { (mode, icon) ->
                    val selected = selectedMode == mode
                    Surface(
                        onClick = { onSelectMode(mode) },
                        shape = RoundedCornerShape(50),
                        color = if (selected) CompanionBlue else Color(0xFF1B1E26),
                        modifier = Modifier
                            .weight(1f)
                            .height(40.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center,
                            modifier = Modifier.padding(horizontal = 6.dp)
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = mode.labelVi,
                                tint = Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = mode.labelVi,
                                color = Color.White,
                                fontSize = 11.5.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            if (!locationGranted) {
                Surface(
                    onClick = onRequestLocation,
                    shape = RoundedCornerShape(14.dp),
                    color = CompanionBlue.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, CompanionBlue.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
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
                            text = "Cấp quyền GPS để dẫn đường từ vị trí thực của bạn",
                            color = Color.White,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            if (!errorText.isNullOrBlank()) {
                Text(
                    text = errorText,
                    color = Color(0xFFFF6B81),
                    fontSize = 12.5.sp,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }

            AnimatedVisibility(visible = results.isNotEmpty()) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height((results.size * 62).coerceAtMost(240).dp)
                ) {
                    items(results) { place ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectPlace(place) }
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(CompanionBlue.copy(alpha = 0.18f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.LocationOn,
                                    contentDescription = null,
                                    tint = CompanionBlue,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = place.shortName,
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = place.addressDetail,
                                    color = Color(0xFF94A3B8),
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        HorizontalDivider(color = Color(0xFF222530))
                    }
                }
            }
        }
    }
}

@Composable
fun SpeedLimitBadge(limit: Int, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(54.dp)
            .shadow(6.dp, CircleShape)
            .clip(CircleShape)
            .background(Color.White)
            .border(5.dp, Color(0xFFDC2626), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = limit.toString(),
            color = Color(0xFF0F172A),
            fontFamily = SpaceGroteskFamily,
            fontSize = 20.sp,
            fontWeight = FontWeight.ExtraBold
        )
    }
}

@Composable
private fun LiveSpeedTile(speedKmh: Int) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Color.White,
        border = BorderStroke(2.dp, Color(0xFF94A3B8)),
        modifier = Modifier
            .size(width = 56.dp, height = 56.dp)
            .shadow(6.dp, RoundedCornerShape(14.dp))
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = speedKmh.toString(),
                color = Color(0xFF0F172A),
                fontFamily = SpaceGroteskFamily,
                fontSize = 21.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "km/h",
                color = Color(0xFF475569),
                fontSize = 10.sp,
                lineHeight = 11.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun MapFloatingCircleButton(
    icon: ImageVector,
    contentDescription: String,
    highlighted: Boolean,
    onClick: () -> Unit,
    tag: String
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.testTag(tag)
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .shadow(6.dp, CircleShape)
                .clip(CircleShape)
                .background(if (highlighted) CompanionBlue else Color(0xCC272A32)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = Color.White,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
private fun EtaMetricColumn(
    value: String,
    label: String
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            color = Color.White,
            fontFamily = SpaceGroteskFamily,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = label,
            color = Color(0xFF94A3B8),
            fontSize = 12.sp
        )
    }
}

fun mapManeuverVector(type: ManeuverType): ImageVector = when (type) {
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
