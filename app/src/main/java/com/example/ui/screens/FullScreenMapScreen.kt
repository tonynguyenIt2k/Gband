package com.example.ui.screens

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.NorthEast
import androidx.compose.material.icons.rounded.NorthWest
import androidx.compose.material.icons.rounded.RoundaboutRight
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.TurnLeft
import androidx.compose.material.icons.rounded.TurnRight
import androidx.compose.material.icons.rounded.TurnSharpLeft
import androidx.compose.material.icons.rounded.TurnSharpRight
import androidx.compose.material.icons.rounded.UTurnLeft
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.map.GeoPoint
import com.example.map.InAppRoutingEngine
import com.example.map.MapLayerStyle
import com.example.map.NavTargetOutput
import com.example.map.PlaceSearchResult
import com.example.model.ManeuverType
import com.example.model.TravelMode
import com.example.ui.BandNavUiState
import com.example.ui.components.ActiveNavigationExpandableSheet
import com.example.ui.components.ExpandedManeuverStepsOverlay
import com.example.ui.components.FullScreenSearchOverlay
import com.example.ui.components.IdleExploreBottomSheet
import com.example.ui.components.LiveDarkMapCanvas
import com.example.ui.components.RoutePreviewBottomSheet
import com.example.ui.theme.CompanionBlue
import com.example.ui.theme.SpaceGroteskFamily
import kotlinx.coroutines.delay
import java.util.Locale

@Composable
fun FullScreenMapScreen(
    uiState: BandNavUiState,
    onBack: () -> Unit,
    onDestinationInputChange: (String) -> Unit,
    onSearchNow: (String) -> Unit,
    onSelectTravelMode: (TravelMode) -> Unit,
    onStartRouteToPlace: (PlaceSearchResult) -> Unit,
    onStartRouteToMapPoint: (GeoPoint) -> Unit,
    onResolveAddressAt: suspend (GeoPoint) -> String?,
    onToggleSavePlace: (PlaceSearchResult) -> Unit,
    onSaveHomePlace: (PlaceSearchResult) -> Unit,
    onRemoveRecentPlace: (PlaceSearchResult) -> Unit,
    onClearRecentPlaces: () -> Unit,
    onSelectPreviewRoute: (Int) -> Unit,
    onConfirmStartNavigation: () -> Unit,
    onCancelRoutePreview: () -> Unit,
    onSetTargetOutput: (NavTargetOutput) -> Unit,
    onStopNavigation: () -> Unit,
    onToggleVoiceMute: () -> Unit,
    onCycleMapLayer: () -> Unit,
    onSelectMapLayer: (MapLayerStyle) -> Unit,
    onRequestLocationPermission: () -> Unit
) {
    val context = LocalContext.current
    val nav = uiState.inAppNavigation
    var overviewMode by remember { mutableStateOf(false) }
    var is3dPerspective by remember { mutableStateOf(false) }
    var recenterTrigger by remember { mutableIntStateOf(0) }

    var searchOverlayOpen by remember { mutableStateOf(false) }
    var pinPickerMode by remember { mutableStateOf(false) }
    var pickedMapPoint by remember {
        mutableStateOf(nav.currentLocation?.point ?: GeoPoint.DEFAULT_VIETNAM)
    }
    var pickedAddressLabel by remember { mutableStateOf("Kéo bản đồ để đặt ghim điểm đến") }

    var stepsListExpanded by remember { mutableStateOf(false) }
    var navSheetExpanded by remember { mutableStateOf(false) }

    // Voice recognition launcher (wired to Android RecognizerIntent if supported on device)
    val voiceIntent = remember {
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "vi-VN")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Nói địa điểm bạn muốn đến")
        }
    }
    val voiceSearchAvailable = remember(context) {
        voiceIntent.resolveActivity(context.packageManager) != null
    }
    val voiceLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
            if (!spoken.isNullOrEmpty()) {
                onDestinationInputChange(spoken)
                onSearchNow(spoken)
            }
        }
    }

    // Debounced reverse-geocoding while user moves the pin in "Chọn trên bản đồ" mode
    LaunchedEffect(pinPickerMode, pickedMapPoint) {
        if (!pinPickerMode) return@LaunchedEffect
        pickedAddressLabel = "Đang xác định địa chỉ…"
        delay(350L)
        val resolved = onResolveAddressAt(pickedMapPoint)
        pickedAddressLabel = resolved ?: String.format(
            Locale.US,
            "%.5f, %.5f",
            pickedMapPoint.lat,
            pickedMapPoint.lon
        )
    }

    // Reset expanded overlays when navigation ends
    LaunchedEffect(nav.isNavigating) {
        if (!nav.isNavigating) {
            stepsListExpanded = false
            navSheetExpanded = false
        }
    }

    // Intercept system back button for internal overlays cleanly
    BackHandler(enabled = searchOverlayOpen || pinPickerMode || stepsListExpanded || navSheetExpanded) {
        when {
            searchOverlayOpen -> searchOverlayOpen = false
            pinPickerMode -> pinPickerMode = false
            stepsListExpanded -> stepsListExpanded = false
            navSheetExpanded -> navSheetExpanded = false
        }
    }

    val effectiveOverview = overviewMode || (nav.isPreviewingRoute && !pinPickerMode)
    // Respect the user's selected map layer during BOTH idle and active navigation!
    val darkCards = nav.mapLayerStyle == MapLayerStyle.DARK
    val darkCanvasBg = nav.mapLayerStyle != MapLayerStyle.LIGHT

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (darkCanvasBg) Color(0xFF14161A) else Color(0xFFEDEAE2))
    ) {
        // 1. Full-Bleed Interactive Map Canvas
        LiveDarkMapCanvas(
            route = if (pinPickerMode) null else if (nav.isNavigating) nav.route else nav.activePreviewRoute,
            userLocation = nav.currentLocation,
            layerStyle = nav.mapLayerStyle,
            alternativeRoutes = if (nav.isPreviewingRoute && !pinPickerMode) nav.previewRoutes else emptyList(),
            showRouteDurationPills = nav.isPreviewingRoute && !pinPickerMode && nav.previewRoutes.isNotEmpty(),
            activeStep = nav.nextStep ?: nav.currentStep,
            isNavigating = nav.isNavigating && !pinPickerMode,
            is3dPerspective = is3dPerspective,
            interactive = true,
            overviewMode = effectiveOverview,
            recenterTrigger = recenterTrigger,
            initialZoom = if (nav.isNavigating) 16.8f else 15.6f,
            onCenterPointChanged = { center ->
                if (pinPickerMode) {
                    pickedMapPoint = center
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        // Center Crosshair Pin when in "Chọn trên bản đồ" mode
        if (pinPickerMode) {
            Box(
                modifier = Modifier.align(Alignment.Center),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(14.dp)
                        .clip(CircleShape)
                        .background(Color(0x44000000))
                )
                Icon(
                    imageVector = Icons.Rounded.LocationOn,
                    contentDescription = "Ghim chọn vị trí",
                    tint = Color(0xFFDC2626),
                    modifier = Modifier
                        .size(46.dp)
                        .offset(y = (-20).dp)
                )
            }
        }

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
                pinPickerMode -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        FloatingBackPillButton(
                            dark = darkCards,
                            onClick = { pinPickerMode = false },
                            tag = "pin_picker_back_button"
                        )
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (darkCards) Color(0xFF1E222A) else Color.White,
                            shadowElevation = 6.dp
                        ) {
                            Text(
                                text = "Chọn điểm đến trên bản đồ",
                                color = if (darkCards) Color.White else Color(0xFF0F172A),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                            )
                        }
                    }
                }

                nav.isNavigating && nav.route != null -> {
                    if (stepsListExpanded) {
                        // Expanded stacked turn-by-turn steps list (Screenshot 04:11:32)
                        ExpandedManeuverStepsOverlay(
                            steps = nav.route.steps,
                            currentStepIndex = nav.currentStepIndex,
                            distanceToNextTurnMeters = nav.distanceToNextTurnMeters,
                            darkTheme = darkCards,
                            onCollapse = { stepsListExpanded = false },
                            modifier = Modifier.padding(bottom = 120.dp)
                        )
                    } else {
                        // Compact top Turn Card (clickable -> expands steps list 04:11:32!)
                        ActiveTurnByTurnBanner(
                            maneuver = nav.currentStep?.maneuver ?: ManeuverType.STRAIGHT,
                            distanceText = InAppRoutingEngine.formatDistanceVi(nav.distanceToNextTurnMeters),
                            instruction = nav.currentStep?.instructionVi ?: "Tiếp tục theo tuyến",
                            nextManeuver = nav.nextStep?.maneuver,
                            nextDistanceText = nav.nextStep?.let { InAppRoutingEngine.formatDistanceVi(it.distanceMeters) },
                            nextInstruction = nav.nextStep?.instructionVi,
                            darkTheme = darkCards,
                            onClick = { stepsListExpanded = true }
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            SpeedLimitBadge(limit = nav.speedLimitKmh)
                            LiveSpeedTile(speedKmh = nav.currentLocation?.speedKmh ?: 0)
                        }
                    }
                }

                nav.isPreviewingRoute -> {
                    // Route Preview Origin -> Destination Floating White Card (Screenshot 04:08)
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
                            shape = RoundedCornerShape(24.dp),
                            color = Color.White,
                            shadowElevation = 8.dp,
                            modifier = Modifier.weight(1f)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                // Left visual connector: blue dot -> vertical line -> black square
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(11.dp)
                                            .clip(CircleShape)
                                            .background(CompanionBlue)
                                    )
                                    Box(
                                        modifier = Modifier
                                            .width(2.dp)
                                            .height(18.dp)
                                            .background(Color(0xFFCBD5E1))
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp)
                                            .clip(RoundedCornerShape(2.dp))
                                            .background(Color(0xFF0F172A))
                                    )
                                }

                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { recenterTrigger += 1 }
                                    ) {
                                        Text(
                                            text = "Vị trí của bạn",
                                            color = CompanionBlue,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                            contentDescription = null,
                                            tint = Color(0xFF94A3B8),
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                    HorizontalDivider(color = Color(0xFFE5E7EB))
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { searchOverlayOpen = true }
                                    ) {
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
                                                searchOverlayOpen = true
                                            },
                                            modifier = Modifier.testTag("map_preview_clear_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Close,
                                                contentDescription = "Đổi điểm đến",
                                                tint = Color(0xFF64748B),
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    LiveSpeedTile(speedKmh = nav.currentLocation?.speedKmh ?: 0)
                }

                else -> {
                    // Idle Explore Mode
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        FloatingBackPillButton(
                            dark = darkCards,
                            onClick = onBack,
                            tag = "map_search_back_button"
                        )
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (darkCards) Color(0xCC1E222A) else Color.White.copy(alpha = 0.94f),
                            shadowElevation = 4.dp
                        ) {
                            Text(
                                text = nav.mapLayerStyle.labelVi,
                                color = if (darkCards) Color.White else Color(0xFF1E293B),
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

        // 3. Right-Side Floating Circular Controls (matches Screenshots 04:08 & 04:11)
        if (!stepsListExpanded) {
            Column(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 12.dp, bottom = if (nav.isPreviewingRoute) 115.dp else 30.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                MapFloatingCircleButton(
                    icon = Icons.Rounded.Layers,
                    contentDescription = "Chuyển lớp bản đồ (Sáng / Tối / Vệ tinh)",
                    highlighted = nav.mapLayerStyle == MapLayerStyle.SATELLITE,
                    darkSurface = darkCards,
                    onClick = onCycleMapLayer,
                    tag = "map_toggle_layer"
                )
                MapFloatingCircleButton(
                    icon = if (nav.voiceMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                    contentDescription = if (nav.voiceMuted) "Bật giọng nói" else "Tắt giọng nói",
                    highlighted = false,
                    darkSurface = darkCards,
                    onClick = onToggleVoiceMute,
                    tag = "map_toggle_voice"
                )
                if (nav.isNavigating || nav.isPreviewingRoute) {
                    MapFloatingCircleButton(
                        icon = Icons.Rounded.Route,
                        contentDescription = "Xem toàn tuyến đường",
                        highlighted = overviewMode,
                        darkSurface = darkCards,
                        onClick = { overviewMode = !overviewMode },
                        tag = "map_toggle_overview"
                    )
                    MapFloatingTextCircleButton(
                        text = "3D",
                        contentDescription = "Bật/tắt góc nhìn 3D",
                        highlighted = is3dPerspective,
                        darkSurface = darkCards,
                        onClick = { is3dPerspective = !is3dPerspective },
                        tag = "map_toggle_3d"
                    )
                }
                MapFloatingCircleButton(
                    icon = if (nav.isNavigating || nav.isPreviewingRoute) Icons.Rounded.Explore else Icons.Rounded.MyLocation,
                    contentDescription = "Về vị trí hiện tại",
                    highlighted = false,
                    darkSurface = darkCards,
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
        }

        // 4. Bottom Dock
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .widthIn(max = 560.dp)
        ) {
            if (!stepsListExpanded) {
                Text(
                    text = "BandNavMap • © OSM",
                    color = if (darkCanvasBg) Color.White.copy(alpha = 0.72f) else Color(0xFF1F2937).copy(alpha = 0.78f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(start = 16.dp, bottom = 6.dp)
                )
            }

            when {
                pinPickerMode -> {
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
                                .padding(horizontal = 18.dp, vertical = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.LocationOn,
                                    contentDescription = null,
                                    tint = Color(0xFFDC2626),
                                    modifier = Modifier.size(22.dp)
                                )
                                Text(
                                    text = pickedAddressLabel,
                                    color = Color(0xFF0F172A),
                                    fontSize = 15.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Button(
                                onClick = {
                                    pinPickerMode = false
                                    onStartRouteToMapPoint(pickedMapPoint)
                                },
                                shape = RoundedCornerShape(50),
                                colors = ButtonDefaults.buttonColors(containerColor = CompanionBlue),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp)
                                    .testTag("pin_picker_confirm_button")
                            ) {
                                Text(
                                    text = "Chọn điểm này",
                                    color = Color.White,
                                    fontSize = 15.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                nav.isNavigating && nav.route != null -> {
                    ActiveNavigationExpandableSheet(
                        destinationName = nav.route.destinationName,
                        etaClock = nav.etaClockText.ifBlank { "--:--" },
                        durationText = InAppRoutingEngine.formatDurationVi(nav.remainingDurationSeconds),
                        distanceText = InAppRoutingEngine.formatDistanceVi(nav.remainingDistanceMeters),
                        darkTheme = darkCards,
                        expanded = navSheetExpanded && !stepsListExpanded,
                        mapLayerStyle = nav.mapLayerStyle,
                        voiceMuted = nav.voiceMuted,
                        is3dPerspective = is3dPerspective,
                        onToggleExpanded = {
                            if (stepsListExpanded) stepsListExpanded = false
                            navSheetExpanded = !navSheetExpanded
                        },
                        onSearchAlongRoute = {
                            navSheetExpanded = false
                            searchOverlayOpen = true
                        },
                        onSelectMapLayer = onSelectMapLayer,
                        onToggleVoiceMute = onToggleVoiceMute,
                        onToggle3dPerspective = { is3dPerspective = !is3dPerspective },
                        onStop = {
                            onStopNavigation()
                            onBack()
                        }
                    )
                }

                nav.isPreviewingRoute && nav.previewPlace != null -> {
                    val previewPlace = nav.previewPlace
                    val isSaved = uiState.preferences.savedMapPlaces.any {
                        it.shortName.equals(previewPlace.shortName, ignoreCase = true) ||
                            it.shortName.equals("Nhà • ${previewPlace.shortName}", ignoreCase = true)
                    }
                    RoutePreviewBottomSheet(
                        place = previewPlace,
                        isPlaceSaved = isSaved,
                        routes = nav.previewRoutes,
                        selectedRouteIndex = nav.selectedRouteIndex,
                        selectedMode = uiState.selectedTravelMode,
                        modeDurationsSec = nav.modeDurationsSec,
                        etaClockText = nav.etaClockText,
                        targetOutput = nav.targetOutput,
                        isCalculating = nav.isCalculatingRoute,
                        errorText = nav.routeError,
                        onToggleSavePlace = { onToggleSavePlace(previewPlace) },
                        onSaveHomePlace = { onSaveHomePlace(previewPlace) },
                        onSelectMode = onSelectTravelMode,
                        onSelectRoute = onSelectPreviewRoute,
                        onSelectTargetOutput = onSetTargetOutput,
                        onStart = onConfirmStartNavigation,
                        onClose = onCancelRoutePreview
                    )
                }

                else -> {
                    IdleExploreBottomSheet(
                        query = uiState.destinationInput,
                        errorText = nav.routeError,
                        onOpenSearch = { searchOverlayOpen = true },
                        onQuickPoiTap = { poiQuery ->
                            onDestinationInputChange(poiQuery)
                            onSearchNow(poiQuery)
                            searchOverlayOpen = true
                        }
                    )
                }
            }
        }

        // 5. Full-Screen White Search Destination Overlay (Screenshot 04:07)
        if (searchOverlayOpen) {
            FullScreenSearchOverlay(
                query = uiState.destinationInput,
                isSearching = nav.isSearchingPlaces || nav.isCalculatingRoute,
                results = nav.searchResults,
                savedPlaces = uiState.preferences.savedMapPlaces,
                recentPlaces = uiState.preferences.recentPlaces,
                voiceSearchAvailable = voiceSearchAvailable,
                onQueryChange = onDestinationInputChange,
                onSearchSubmit = { onSearchNow(uiState.destinationInput) },
                onVoiceSearchTap = {
                    try {
                        voiceLauncher.launch(voiceIntent)
                    } catch (_: Exception) {
                        // Device has no speech recognizer handler
                    }
                },
                onSelectPlace = { place ->
                    searchOverlayOpen = false
                    onStartRouteToPlace(place)
                },
                onRemoveSavedPlace = onToggleSavePlace,
                onRemoveRecentPlace = onRemoveRecentPlace,
                onClearAllRecent = onClearRecentPlaces,
                onPickOnMap = {
                    searchOverlayOpen = false
                    pinPickerMode = true
                    pickedMapPoint = nav.currentLocation?.point ?: GeoPoint.DEFAULT_VIETNAM
                },
                onClose = { searchOverlayOpen = false }
            )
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
    nextInstruction: String?,
    darkTheme: Boolean,
    onClick: () -> Unit
) {
    val cardBg = if (darkTheme) Color(0xFF080A0E) else Color.White
    val nextPillBg = if (darkTheme) Color(0xFF101319) else Color.White
    val primaryText = if (darkTheme) Color.White else Color(0xFF0F172A)
    val secondaryText = if (darkTheme) Color(0xFFE5E7EB) else Color(0xFF334155)
    val mutedText = if (darkTheme) Color(0xFF94A3B8) else Color(0xFF64748B)
    val borderStroke = if (darkTheme) BorderStroke(1.dp, Color(0xFF20222A)) else null

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("active_turn_banner")
    ) {
        Surface(
            shape = RoundedCornerShape(
                topStart = 24.dp,
                topEnd = 24.dp,
                bottomStart = if (nextInstruction != null) 4.dp else 24.dp,
                bottomEnd = 24.dp
            ),
            color = cardBg,
            border = borderStroke,
            shadowElevation = 10.dp,
            modifier = Modifier.fillMaxWidth()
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
                    tint = primaryText,
                    modifier = Modifier.size(44.dp)
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = distanceText,
                        color = primaryText,
                        fontFamily = SpaceGroteskFamily,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                    Text(
                        text = instruction,
                        color = secondaryText,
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
                color = nextPillBg,
                border = borderStroke,
                shadowElevation = 8.dp
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Tiếp theo",
                        color = mutedText,
                        fontSize = 13.sp
                    )
                    Icon(
                        imageVector = mapManeuverVector(nextManeuver),
                        contentDescription = null,
                        tint = primaryText,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "$nextDistanceText  $nextInstruction",
                        color = primaryText,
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
        border = BorderStroke(2.dp, Color(0xFF475569)),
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
private fun MapFloatingTextCircleButton(
    text: String,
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
            Text(
                text = text,
                color = when {
                    highlighted -> Color.White
                    darkSurface -> Color.White
                    else -> Color(0xFF0F172A)
                },
                fontSize = 13.5.sp,
                fontWeight = FontWeight.ExtraBold
            )
        }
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
