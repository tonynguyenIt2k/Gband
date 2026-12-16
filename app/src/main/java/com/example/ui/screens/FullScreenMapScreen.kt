package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DirectionsBike
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LocalGasStation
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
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
import com.example.map.ActiveMapRoute
import com.example.map.InAppRoutingEngine
import com.example.map.MapLayerStyle
import com.example.map.NavTargetOutput
import com.example.map.PlaceSearchResult
import com.example.model.ManeuverType
import com.example.model.TravelMode
import com.example.ui.BandNavUiState
import com.example.ui.components.LiveDarkMapCanvas
import com.example.ui.theme.BadgeGreen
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
    onSelectPreviewRoute: (Int) -> Unit,
    onConfirmStartNavigation: () -> Unit,
    onCancelRoutePreview: () -> Unit,
    onSetTargetOutput: (NavTargetOutput) -> Unit,
    onStopNavigation: () -> Unit,
    onToggleVoiceMute: () -> Unit,
    onCycleMapLayer: () -> Unit,
    onRequestLocationPermission: () -> Unit
) {
    val nav = uiState.inAppNavigation
    var overviewMode by remember { mutableStateOf(false) }
    var recenterTrigger by remember { mutableIntStateOf(0) }

    val effectiveOverview = overviewMode || nav.isPreviewingRoute
    val useDarkControls = nav.isNavigating || nav.mapLayerStyle != MapLayerStyle.LIGHT

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (useDarkControls) Color(0xFF14161A) else Color(0xFFEDEAE2))
    ) {
        // 1. Full-Bleed Interactive Map (Light / Dark / Esri Satellite + Alternative Routes + Duration Pills)
        LiveDarkMapCanvas(
            route = if (nav.isNavigating) nav.route else nav.activePreviewRoute,
            userLocation = nav.currentLocation,
            layerStyle = if (nav.isNavigating && nav.mapLayerStyle == MapLayerStyle.LIGHT) {
                MapLayerStyle.DARK
            } else {
                nav.mapLayerStyle
            },
            alternativeRoutes = if (nav.isPreviewingRoute) nav.previewRoutes else emptyList(),
            showRouteDurationPills = nav.isPreviewingRoute && nav.previewRoutes.isNotEmpty(),
            interactive = true,
            overviewMode = effectiveOverview,
            recenterTrigger = recenterTrigger,
            initialZoom = if (nav.isNavigating) 16.5f else 15.6f,
            modifier = Modifier.fillMaxSize()
        )

        // 2. Top Overlay
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .widthIn(max = 560.dp)
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            when {
                nav.isNavigating && nav.route != null -> {
                    ActiveTurnByTurnBanner(
                        maneuver = nav.currentStep?.maneuver ?: ManeuverType.STRAIGHT,
                        distanceText = InAppRoutingEngine.formatDistanceVi(nav.distanceToNextTurnMeters),
                        instruction = nav.currentStep?.instructionVi ?: "Tiếp tục theo tuyến",
                        nextManeuver = nav.nextStep?.maneuver,
                        nextDistanceText = nav.nextStep?.let { InAppRoutingEngine.formatDistanceVi(it.distanceMeters) },
                        nextInstruction = nav.nextStep?.instructionVi
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        SpeedLimitBadge(limit = nav.speedLimitKmh)
                        LiveSpeedTile(speedKmh = nav.currentLocation?.speedKmh ?: 0)
                    }
                }

                nav.isPreviewingRoute -> {
                    // Route Preview Origin -> Destination Floating White Card (Screenshot 03:39)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        FloatingBackPillButton(
                            dark = false,
                            onClick = onCancelRoutePreview,
                            tag = "map_preview_back_button"
                        )
                        Surface(
                            shape = RoundedCornerShape(22.dp),
                            color = Color.White,
                            shadowElevation = 8.dp,
                            modifier = Modifier.weight(1f)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp)
                                            .clip(CircleShape)
                                            .background(CompanionBlue)
                                    )
                                    Text(
                                        text = "Vị trí của bạn",
                                        color = CompanionBlue,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                HorizontalDivider(color = Color(0xFFE5E7EB))
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp)
                                            .clip(RoundedCornerShape(2.dp))
                                            .background(Color(0xFF0F172A))
                                    )
                                    Text(
                                        text = nav.previewPlace?.shortName ?: uiState.destinationInput,
                                        color = Color(0xFF0F172A),
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    IconButton(
                                        onClick = {
                                            onCancelRoutePreview()
                                            onDestinationInputChange("")
                                        },
                                        modifier = Modifier.testTag("map_preview_clear_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Xóa điểm đến",
                                            tint = Color(0xFF64748B),
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    LiveSpeedTile(speedKmh = nav.currentLocation?.speedKmh ?: 0)
                }

                else -> {
                    // Idle Explore Mode (Screenshot 03:38): Clean floating back pill + GPS prompt if needed
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        FloatingBackPillButton(
                            dark = useDarkControls,
                            onClick = onBack,
                            tag = "map_search_back_button"
                        )
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (useDarkControls) Color(0xCC1E222A) else Color.White.copy(alpha = 0.94f),
                            shadowElevation = 4.dp
                        ) {
                            Text(
                                text = nav.mapLayerStyle.labelVi,
                                color = if (useDarkControls) Color.White else Color(0xFF1E293B),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                            )
                        }
                    }

                    if (!uiState.readiness.locationPermissionGranted) {
                        Surface(
                            onClick = onRequestLocationPermission,
                            shape = RoundedCornerShape(16.dp),
                            color = Color.White,
                            shadowElevation = 6.dp,
                            border = BorderStroke(1.dp, CompanionBlue.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MyLocation,
                                    contentDescription = null,
                                    tint = CompanionBlue,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = "Cấp quyền GPS để dẫn đường từ vị trí thực của bạn",
                                    color = Color(0xFF0F172A),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                }
            }
        }

        // 3. Right-Side Floating Circular Controls (matches Screenshots 03:38, 03:39 & 03:16)
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 14.dp, bottom = if (nav.isPreviewingRoute) 130.dp else 40.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            MapFloatingCircleButton(
                icon = Icons.Rounded.Layers,
                contentDescription = "Chuyển lớp bản đồ (Sáng / Tối / Vệ tinh)",
                highlighted = nav.mapLayerStyle == MapLayerStyle.SATELLITE,
                darkSurface = useDarkControls,
                onClick = onCycleMapLayer,
                tag = "map_toggle_layer"
            )
            MapFloatingCircleButton(
                icon = if (nav.voiceMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                contentDescription = if (nav.voiceMuted) "Bật giọng nói" else "Tắt giọng nói",
                highlighted = false,
                darkSurface = useDarkControls,
                onClick = onToggleVoiceMute,
                tag = "map_toggle_voice"
            )
            if (nav.isNavigating) {
                MapFloatingCircleButton(
                    icon = Icons.Rounded.Route,
                    contentDescription = "Xem toàn tuyến đường",
                    highlighted = overviewMode,
                    darkSurface = useDarkControls,
                    onClick = { overviewMode = !overviewMode },
                    tag = "map_toggle_overview"
                )
            }
            MapFloatingCircleButton(
                icon = Icons.Rounded.MyLocation,
                contentDescription = "Về vị trí hiện tại",
                highlighted = false,
                darkSurface = useDarkControls,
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

        // 4. Bottom Dock: Active Navigation Bar (03:16) | Route Preview Sheet (03:39) | Search & POI Sheet (03:38)
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .widthIn(max = 560.dp)
        ) {
            Text(
                text = "BandNavMap • © OSM",
                color = if (useDarkControls) Color.White.copy(alpha = 0.72f) else Color(0xFF1F2937).copy(alpha = 0.78f),
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(start = 16.dp, bottom = 6.dp)
            )

            when {
                nav.isNavigating && nav.route != null -> {
                    ActiveNavigationBottomBar(
                        etaClock = nav.etaClockText.ifBlank { "--:--" },
                        durationText = InAppRoutingEngine.formatDurationVi(nav.remainingDurationSeconds),
                        distanceText = InAppRoutingEngine.formatDistanceVi(nav.remainingDistanceMeters),
                        onStop = {
                            onStopNavigation()
                            onBack()
                        }
                    )
                }

                nav.isPreviewingRoute -> {
                    RoutePreviewBottomSheet(
                        place = nav.previewPlace!!,
                        routes = nav.previewRoutes,
                        selectedRouteIndex = nav.selectedRouteIndex,
                        selectedMode = uiState.selectedTravelMode,
                        modeDurationsSec = nav.modeDurationsSec,
                        etaClockText = nav.etaClockText,
                        targetOutput = nav.targetOutput,
                        isCalculating = nav.isCalculatingRoute,
                        errorText = nav.routeError,
                        onSelectMode = onSelectTravelMode,
                        onSelectRoute = onSelectPreviewRoute,
                        onSelectTargetOutput = onSetTargetOutput,
                        onStart = onConfirmStartNavigation,
                        onClose = onCancelRoutePreview
                    )
                }

                else -> {
                    IdleSearchBottomSheet(
                        query = uiState.destinationInput,
                        isSearching = nav.isSearchingPlaces || nav.isCalculatingRoute,
                        results = nav.searchResults,
                        errorText = nav.routeError,
                        onQueryChange = onDestinationInputChange,
                        onSearchSubmit = { onSearchNow(uiState.destinationInput) },
                        onSelectPlace = onStartRouteToPlace,
                        onQuickPoiTap = { poiQuery ->
                            onDestinationInputChange(poiQuery)
                            onSearchNow(poiQuery)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun IdleSearchBottomSheet(
    query: String,
    isSearching: Boolean,
    results: List<PlaceSearchResult>,
    errorText: String?,
    onQueryChange: (String) -> Unit,
    onSearchSubmit: () -> Unit,
    onSelectPlace: (PlaceSearchResult) -> Unit,
    onQuickPoiTap: (String) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        color = Color.White,
        shadowElevation = 16.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Search suggestions list above search bar when typing (Photon live autocomplete)
            AnimatedVisibility(visible = results.isNotEmpty()) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height((results.size * 60).coerceAtMost(240).dp)
                ) {
                    items(results) { place ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectPlace(place) }
                                .padding(horizontal = 4.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(CompanionBlue.copy(alpha = 0.12f)),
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
                                    color = Color(0xFF0F172A),
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = place.addressDetail,
                                    color = Color(0xFF64748B),
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        HorizontalDivider(color = Color(0xFFF1F5F9))
                    }
                }
            }

            if (!errorText.isNullOrBlank()) {
                Text(
                    text = errorText,
                    color = Color(0xFFDC2626),
                    fontSize = 12.5.sp
                )
            }

            // Rounded "Tìm địa điểm" Search Pill (Screenshot 03:38)
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                placeholder = {
                    Text(
                        text = "Tìm địa điểm",
                        color = Color(0xFF64748B),
                        fontSize = 15.sp
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = "Tìm địa điểm",
                        tint = Color(0xFF475569)
                    )
                },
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
                                tint = Color(0xFF64748B)
                            )
                        }
                    }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearchSubmit() }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color(0xFF0F172A),
                    unfocusedTextColor = Color(0xFF0F172A),
                    focusedBorderColor = CompanionBlue,
                    unfocusedBorderColor = Color(0xFFE2E8F0),
                    focusedContainerColor = Color(0xFFF8FAFC),
                    unfocusedContainerColor = Color(0xFFF8FAFC),
                    cursorColor = CompanionBlue
                ),
                shape = RoundedCornerShape(50),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("map_destination_input")
            )

            // Quick POI Chips Row (Screenshot 03:38: Trạm xăng | Trạm sạc | Đổi pin)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                QuickPoiChip(
                    icon = Icons.Rounded.LocalGasStation,
                    label = "Trạm xăng",
                    onClick = { onQuickPoiTap("Trạm xăng") },
                    tag = "poi_gas_station"
                )
                QuickPoiChip(
                    icon = Icons.Rounded.Bolt,
                    label = "Trạm sạc",
                    onClick = { onQuickPoiTap("Trạm sạc VinFast") },
                    tag = "poi_ev_charger"
                )
                QuickPoiChip(
                    icon = Icons.Rounded.BatteryChargingFull,
                    label = "Đổi pin",
                    onClick = { onQuickPoiTap("Trạm đổi pin") },
                    tag = "poi_battery_swap"
                )
            }
        }
    }
}

@Composable
private fun QuickPoiChip(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    tag: String
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = Color.Transparent,
        modifier = Modifier
            .height(48.dp)
            .testTag(tag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = Color(0xFF1E293B),
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = label,
                color = Color(0xFF0F172A),
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun RoutePreviewBottomSheet(
    place: PlaceSearchResult,
    routes: List<ActiveMapRoute>,
    selectedRouteIndex: Int,
    selectedMode: TravelMode,
    modeDurationsSec: Map<TravelMode, Int>,
    etaClockText: String,
    targetOutput: NavTargetOutput,
    isCalculating: Boolean,
    errorText: String?,
    onSelectMode: (TravelMode) -> Unit,
    onSelectRoute: (Int) -> Unit,
    onSelectTargetOutput: (NavTargetOutput) -> Unit,
    onStart: () -> Unit,
    onClose: () -> Unit
) {
    val activeRoute = routes.getOrNull(selectedRouteIndex) ?: routes.firstOrNull()

    Surface(
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        color = Color.White,
        shadowElevation = 18.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Destination header + close button (Screenshot 03:39)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = place.shortName,
                        color = Color(0xFF0F172A),
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = place.addressDetail,
                        color = Color(0xFF64748B),
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("route_preview_close_button")
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFF1F5F9)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Đóng",
                            tint = Color(0xFF334155),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            // Transport Mode Row with Live Duration (Ô tô | Xe máy | Xe đạp | Đi bộ — Screenshot 03:39)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val modes = listOf(
                    TravelMode.DRIVING to Icons.Rounded.DirectionsCar,
                    TravelMode.MOTORCYCLE to Icons.Rounded.TwoWheeler,
                    TravelMode.BICYCLING to Icons.Rounded.DirectionsBike,
                    TravelMode.WALKING to Icons.Rounded.DirectionsWalk
                )
                modes.forEach { (mode, icon) ->
                    val selected = selectedMode == mode
                    val durSec = modeDurationsSec[mode]
                    val label = if (durSec != null) InAppRoutingEngine.formatDurationVi(durSec) else mode.labelVi
                    Surface(
                        onClick = { onSelectMode(mode) },
                        shape = RoundedCornerShape(50),
                        color = if (selected) CompanionBlue.copy(alpha = 0.14f) else Color.Transparent,
                        modifier = Modifier
                            .height(40.dp)
                            .testTag("preview_mode_${mode.name.lowercase()}")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = mode.labelVi,
                                tint = if (selected) CompanionBlue else Color(0xFF64748B),
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = label,
                                color = if (selected) CompanionBlue else Color(0xFF475569),
                                fontSize = 13.5.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1
                            )
                        }
                    }
                }
            }

            // Selectable Alternative Route Cards (Screenshot 03:39: "18 phút / 8,4 km", "Nhanh nhất")
            if (isCalculating) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.5.dp,
                        color = CompanionBlue
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = "Đang tìm các tuyến đường tối ưu…",
                        color = Color(0xFF475569),
                        fontSize = 13.5.sp
                    )
                }
            } else if (!errorText.isNullOrBlank()) {
                Text(
                    text = errorText,
                    color = Color(0xFFDC2626),
                    fontSize = 13.sp
                )
            } else if (routes.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    routes.forEachIndexed { idx, route ->
                        val isSelected = idx == selectedRouteIndex
                        Surface(
                            onClick = { onSelectRoute(idx) },
                            shape = RoundedCornerShape(16.dp),
                            color = if (isSelected) CompanionBlue.copy(alpha = 0.08f) else Color(0xFFF1F5F9),
                            border = if (isSelected) BorderStroke(1.5.dp, CompanionBlue) else null,
                            modifier = Modifier.testTag("route_option_card_$idx")
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = InAppRoutingEngine.formatDurationVi(route.totalDurationSeconds),
                                    color = if (isSelected) CompanionBlue else Color(0xFF0F172A),
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Text(
                                        text = InAppRoutingEngine.formatDistanceVi(route.totalDistanceMeters),
                                        color = Color(0xFF64748B),
                                        fontSize = 12.5.sp
                                    )
                                    if (route.isFastest) {
                                        Text(
                                            text = "Nhanh nhất",
                                            color = BadgeGreen,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (activeRoute != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        if (activeRoute.viaRoad.isNotBlank()) {
                            Text(
                                text = "qua ${activeRoute.viaRoad}",
                                color = Color(0xFF475569),
                                fontSize = 13.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (etaClockText.isNotBlank()) {
                            Text(
                                text = "Dự kiến đến lúc $etaClockText",
                                color = Color(0xFF475569),
                                fontSize = 13.5.sp
                            )
                        }
                    }
                }
            }

            // Segmented "Điện thoại | Đồng hồ" Output Toggle (Screenshot 03:39)
            Surface(
                shape = RoundedCornerShape(50),
                color = Color(0xFFF1F5F9),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    NavTargetOutput.entries.forEach { target ->
                        val selected = targetOutput == target
                        Surface(
                            onClick = { onSelectTargetOutput(target) },
                            shape = RoundedCornerShape(50),
                            color = if (selected) Color.White else Color.Transparent,
                            shadowElevation = if (selected) 2.dp else 0.dp,
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp)
                                .testTag("nav_target_${target.name.lowercase()}")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = target.labelVi,
                                    color = if (selected) Color(0xFF0F172A) else Color(0xFF475569),
                                    fontSize = 14.5.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                )
                            }
                        }
                    }
                }
            }

            // Bottom Action Row: Hủy | Bắt đầu (Vivid Blue CTA — Screenshot 03:39)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onClose,
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                    modifier = Modifier
                        .weight(0.9f)
                        .height(50.dp)
                        .testTag("route_preview_cancel_button")
                ) {
                    Text(
                        text = "Hủy tuyến",
                        color = Color(0xFF0F172A),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
                Button(
                    onClick = onStart,
                    enabled = activeRoute != null && !isCalculating,
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(containerColor = CompanionBlue),
                    modifier = Modifier
                        .weight(1.2f)
                        .height(50.dp)
                        .testTag("route_preview_start_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Navigation,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Bắt đầu",
                        color = Color.White,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun ActiveNavigationBottomBar(
    etaClock: String,
    durationText: String,
    distanceText: String,
    onStop: () -> Unit
) {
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
            EtaMetricColumn(value = etaClock, label = "Giờ đến")
            EtaMetricColumn(value = durationText, label = "Thời gian")
            EtaMetricColumn(value = distanceText, label = "Quãng đường")
            IconButton(
                onClick = onStop,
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
}

@Composable
private fun FloatingBackPillButton(
    dark: Boolean,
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
                .background(if (dark) Color(0xCC272A32) else Color.White),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "Quay lại",
                tint = if (dark) Color.White else Color(0xFF0F172A),
                modifier = Modifier.size(22.dp)
            )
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
        border = BorderStroke(2.dp, Color(0xFF64748B)),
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
    darkSurface: Boolean,
    onClick: () -> Unit,
    tag: String
) {
    IconButton(
        onClick = onClick,
        modifier = Modifier.testTag(tag)
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .shadow(6.dp, CircleShape)
                .clip(CircleShape)
                .background(
                    when {
                        highlighted -> CompanionBlue
                        darkSurface -> Color(0xCC272A32)
                        else -> Color.White
                    }
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = when {
                    highlighted -> Color.White
                    darkSurface -> Color.White
                    else -> Color(0xFF0F172A)
                },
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
