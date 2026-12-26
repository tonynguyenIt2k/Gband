package com.example.ui

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Podcasts
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Podcasts
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.R
import com.example.model.AppThemeMode
import com.example.ui.screens.FullScreenMapScreen
import com.example.ui.screens.InterfaceCustomizerScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.WatchConnectionScreen
import com.example.ui.screens.WatchDashboardScreen
import com.example.ui.theme.BandNavTheme
import com.example.util.MapsIntentHelper
import kotlinx.coroutines.launch

object BandNavRoutes {
    const val HOME = "home"
    const val CONNECT = "connect"
    const val SETTINGS = "settings"
    const val CUSTOMIZER = "customizer"
    const val FULL_MAP = "full_map"
}

private data class NavDestinationItem(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val topLevelDestinations = listOf(
    NavDestinationItem(
        route = BandNavRoutes.HOME,
        labelRes = R.string.nav_home,
        selectedIcon = Icons.Rounded.Home,
        unselectedIcon = Icons.Outlined.Home,
        testTag = "nav_tab_home"
    ),
    NavDestinationItem(
        route = BandNavRoutes.CONNECT,
        labelRes = R.string.nav_connect,
        selectedIcon = Icons.Rounded.Podcasts,
        unselectedIcon = Icons.Outlined.Podcasts,
        testTag = "nav_tab_connect"
    ),
    NavDestinationItem(
        route = BandNavRoutes.SETTINGS,
        labelRes = R.string.nav_settings,
        selectedIcon = Icons.Rounded.Settings,
        unselectedIcon = Icons.Outlined.Settings,
        testTag = "nav_tab_settings"
    )
)

@Composable
fun BandNavApp(
    viewModel: BandNavViewModel = viewModel()
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: BandNavRoutes.HOME
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val isDarkTheme = when (uiState.preferences.themeMode) {
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
    }

    val isFullScreenMap = currentRoute == BandNavRoutes.FULL_MAP

    val view = LocalView.current
    val mapUsesDarkBars =
        uiState.inAppNavigation.mapLayerStyle != com.example.map.MapLayerStyle.LIGHT
    val darkBars = if (isFullScreenMap) mapUsesDarkBars else isDarkTheme
    if (!view.isInEditMode) {
        LaunchedEffect(darkBars) {
            val window = (view.context as? Activity)?.window ?: return@LaunchedEffect
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = !darkBars
            insetsController.isAppearanceLightNavigationBars = !darkBars
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.refreshSystemStatus()
    }

    val blePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        viewModel.refreshSystemStatus()
        val allGranted = results.values.all { it }
        scope.launch {
            snackbarHostState.showSnackbar(
                if (allGranted) "Đã cấp quyền Bluetooth BLE" else "Cần cấp quyền Bluetooth để kết nối Mi Band 11"
            )
        }
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        viewModel.refreshSystemStatus()
        val granted = results.values.any { it }
        scope.launch {
            snackbarHostState.showSnackbar(
                if (granted) "Đã bật định vị GPS cho bản đồ BandNav" else "Cần quyền vị trí để định vị bản đồ trực tiếp"
            )
        }
    }

    val postNotifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        viewModel.refreshSystemStatus()
        scope.launch {
            snackbarHostState.showSnackbar(
                if (granted) "Đã bật quyền thông báo cầu nối Mi Fitness" else "Chưa bật quyền gửi thông báo"
            )
        }
    }

    val enableBluetoothLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        viewModel.refreshSystemStatus()
    }

    val exportRpkLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri != null) {
            viewModel.exportBundledRpkToUri(uri) { ok ->
                scope.launch {
                    snackbarHostState.showSnackbar(
                        if (ok) "Đã lưu file bandnav11.rpk vào bộ nhớ máy" else "Không thể lưu file bandnav11.rpk"
                    )
                }
            }
        }
    }

    val pickMiFitnessLogLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.parseMiFitnessLogUri(uri)
        }
    }

    val pickCustomRpkLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.installCustomRpkToBand(uri)
        }
    }

    fun requestBlePermissions() {
        val permissions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_CONNECT
            )
        } else {
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
        }
        blePermissionLauncher.launch(permissions)
    }

    fun requestLocationPermission() {
        locationPermissionLauncher.launch(
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
        )
    }

    fun requestPostNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            postNotifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            viewModel.refreshSystemStatus()
        }
    }

    fun requestEnableBluetooth() {
        try {
            enableBluetoothLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
        } catch (_: Exception) {
            scope.launch {
                snackbarHostState.showSnackbar("Hãy bật Bluetooth trong Cài đặt thiết bị")
            }
        }
    }

    fun navigateToTab(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    fun openFullScreenMap() {
        navController.navigate(BandNavRoutes.FULL_MAP) {
            launchSingleTop = true
        }
    }

    BandNavTheme(darkTheme = isDarkTheme) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        ) {
            val useNavigationRail = maxWidth >= 600.dp

            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                snackbarHost = {
                    SnackbarHost(
                        hostState = snackbarHostState,
                        modifier = Modifier
                            .navigationBarsPadding()
                            .padding(bottom = if (useNavigationRail || isFullScreenMap) 12.dp else 88.dp)
                    )
                }
            ) { innerPadding ->
                val topPaddingMod = if (isFullScreenMap) Modifier else Modifier.statusBarsPadding()
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .then(topPaddingMod)
                ) {
                    Row(modifier = Modifier.fillMaxSize()) {
                        if (useNavigationRail && !isFullScreenMap) {
                            NavigationRail(
                                containerColor = MaterialTheme.colorScheme.surface
                            ) {
                                topLevelDestinations.forEach { dest ->
                                    val selected = isDestinationSelected(currentRoute, dest.route)
                                    NavigationRailItem(
                                        selected = selected,
                                        onClick = { navigateToTab(dest.route) },
                                        modifier = Modifier.testTag(dest.testTag),
                                        icon = {
                                            Icon(
                                                imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                                contentDescription = stringResource(dest.labelRes)
                                            )
                                        },
                                        label = { Text(stringResource(dest.labelRes)) }
                                    )
                                }
                            }
                        }

                        NavHost(
                            navController = navController,
                            startDestination = BandNavRoutes.HOME,
                            modifier = Modifier.weight(1f)
                        ) {
                            composable(BandNavRoutes.HOME) {
                                WatchDashboardScreen(
                                    uiState = uiState,
                                    onOpenFullMap = ::openFullScreenMap,
                                    onOpenCustomizer = {
                                        navController.navigate(BandNavRoutes.CUSTOMIZER) {
                                            launchSingleTop = true
                                        }
                                    },
                                    onOpenConnectTab = { navigateToTab(BandNavRoutes.CONNECT) },
                                    onSelectDisplayMode = viewModel::setDisplayMode,
                                    onDestinationInputChange = viewModel::updateDestinationInput,
                                    onSearchPlacesNow = viewModel::searchPlacesNow,
                                    onStartInAppRoute = { place ->
                                        viewModel.startInAppNavigation(place) { ok ->
                                            if (ok) {
                                                openFullScreenMap()
                                            } else {
                                                scope.launch {
                                                    snackbarHostState.showSnackbar("Không thể tính tuyến đường đến ${place.shortName}")
                                                }
                                            }
                                        }
                                    },
                                    onStopNavigation = viewModel::stopInAppNavigation,
                                    onLaunchGoogleMaps = {
                                        val ok = viewModel.startGoogleMaps(null)
                                        if (!ok) {
                                            scope.launch {
                                                snackbarHostState.showSnackbar("Không thể mở Google Maps trên thiết bị này")
                                            }
                                        }
                                    },
                                    onSendTestStep = {
                                        viewModel.sendTestNavigationStep()
                                        val watchLabel = uiState.preferences.watchDeviceType.displayNameVi
                                        scope.launch {
                                            snackbarHostState.showSnackbar("Đã gửi mẫu chỉ dẫn lên $watchLabel")
                                        }
                                    },
                                    onOpenNotificationAccess = {
                                        MapsIntentHelper.openNotificationListenerSettings(context)
                                    },
                                    onRequestLocationPermission = ::requestLocationPermission,
                                    onDownloadUpdate = { release ->
                                        val opened = viewModel.openUpdateDownload(release)
                                        if (!opened) {
                                            scope.launch {
                                                snackbarHostState.showSnackbar("Không thể mở liên kết tải APK")
                                            }
                                        }
                                    }
                                )
                            }

                            composable(BandNavRoutes.FULL_MAP) {
                                FullScreenMapScreen(
                                    uiState = uiState,
                                    onBack = { navController.popBackStack() },
                                    onDestinationInputChange = viewModel::updateDestinationInput,
                                    onSearchNow = viewModel::searchPlacesNow,
                                    onSelectTravelMode = viewModel::selectTravelMode,
                                    onStartRouteToPlace = { place ->
                                        viewModel.startInAppNavigation(place) { ok ->
                                            if (!ok) {
                                                scope.launch {
                                                    snackbarHostState.showSnackbar("Không tìm được tuyến đường đến ${place.shortName}")
                                                }
                                            }
                                        }
                                    },
                                    onStartRouteToMapPoint = { point ->
                                        viewModel.startRouteToMapPoint(point) { ok ->
                                            if (!ok) {
                                                scope.launch {
                                                    snackbarHostState.showSnackbar("Không tìm được tuyến đường đến vị trí đã chọn")
                                                }
                                            }
                                        }
                                    },
                                    onResolveAddressAt = viewModel::resolveAddressAt,
                                    onToggleSavePlace = { place ->
                                        viewModel.toggleSavedMapPlace(place) { saved ->
                                            scope.launch {
                                                snackbarHostState.showSnackbar(
                                                    if (saved) "Đã lưu ${place.shortName}" else "Đã bỏ lưu ${place.shortName}"
                                                )
                                            }
                                        }
                                    },
                                    onSaveHomePlace = { place ->
                                        viewModel.saveHomeMapPlace(place) {
                                            scope.launch {
                                                snackbarHostState.showSnackbar("Đã đặt ${place.shortName} làm địa chỉ Nhà")
                                            }
                                        }
                                    },
                                    onRemoveRecentPlace = viewModel::removeRecentPlace,
                                    onClearRecentPlaces = viewModel::clearRecentPlaces,
                                    onSelectPreviewRoute = viewModel::selectPreviewRoute,
                                    onConfirmStartNavigation = {
                                        viewModel.confirmStartNavigation()
                                    },
                                    onCancelRoutePreview = viewModel::cancelRoutePreview,
                                    onSetTargetOutput = viewModel::setTargetOutput,
                                    onStopNavigation = viewModel::stopInAppNavigation,
                                    onToggleVoiceMute = viewModel::toggleMapVoiceMuted,
                                    onCycleMapLayer = viewModel::cycleMapLayerStyle,
                                    onSelectMapLayer = viewModel::setMapLayerStyle,
                                    onRequestLocationPermission = ::requestLocationPermission
                                )
                            }

                            composable(BandNavRoutes.CONNECT) {
                                WatchConnectionScreen(
                                    uiState = uiState,
                                    onToggleScan = {
                                        if (uiState.isScanning) {
                                            viewModel.stopBleScan()
                                        } else {
                                            val started = viewModel.startBleScan()
                                            if (!started) {
                                                scope.launch {
                                                    snackbarHostState.showSnackbar("Kiểm tra Bluetooth và quyền quét BLE")
                                                }
                                            }
                                        }
                                    },
                                    onSelectWatchDeviceType = viewModel::selectWatchDeviceType,
                                    onSelectDisplayMode = viewModel::setDisplayMode,
                                    onConnectDevice = viewModel::connectToDevice,
                                    onConnectViaMiFitnessBridge = { name, addr ->
                                        val isHonor = uiState.preferences.watchDeviceType == com.example.model.WatchDeviceType.HONOR_CHOICE_WATCH
                                        val companionLabel = if (isHonor) "HONOR Health" else "Mi Fitness"
                                        viewModel.connectViaCompanionBridge(name, addr, companionLabel)
                                        scope.launch {
                                            snackbarHostState.showSnackbar("Đã liên kết $name qua Cầu nối $companionLabel")
                                        }
                                    },
                                    onDisconnectDevice = viewModel::disconnectDevice,
                                    onVibrateTest = {
                                        viewModel.vibrateBandTest()
                                        scope.launch {
                                            snackbarHostState.showSnackbar("Đã gửi tín hiệu rung thử tới đồng hồ")
                                        }
                                    },
                                    onSendTestNavToWatch = {
                                        viewModel.sendTestNavigationStep()
                                        val msg = if (uiState.preferences.watchDeviceType == com.example.model.WatchDeviceType.HONOR_CHOICE_WATCH) {
                                            "Đã đẩy thẻ bản đồ 390×450 + sơ đồ rẽ sang Honor Choice Watch 2 Pro"
                                        } else {
                                            "Đã đẩy chỉ dẫn thử qua SPP & HUD BandNav 11"
                                        }
                                        scope.launch {
                                            snackbarHostState.showSnackbar(msg)
                                        }
                                    },
                                    onToggleLiveWatchNavChannel = {
                                        viewModel.toggleLiveWatchNavChannel { opened ->
                                            scope.launch {
                                                snackbarHostState.showSnackbar(
                                                    if (opened) {
                                                        "Đã mở kênh SPP — mở BandNav 11 trên đồng hồ để bắt tay"
                                                    } else {
                                                        "Đã đóng kênh SPP dẫn đường trực tiếp"
                                                    }
                                                )
                                            }
                                        }
                                    },
                                    onInstallRpkToBand = viewModel::installRpkToBand,
                                    onPickCustomRpkFile = {
                                        pickCustomRpkLauncher.launch(
                                            arrayOf(
                                                "application/octet-stream",
                                                "application/zip",
                                                "*/*"
                                            )
                                        )
                                    },
                                    onExportRpkFile = { exportRpkLauncher.launch("bandnav11.rpk") },
                                    onRefreshWatchApps = viewModel::refreshInstalledWatchApps,
                                    onDeleteWatchApp = viewModel::deleteInstalledWatchApp,
                                    onPickMiFitnessLogFile = {
                                        pickMiFitnessLogLauncher.launch(
                                            arrayOf(
                                                "application/zip",
                                                "application/x-zip-compressed",
                                                "application/octet-stream",
                                                "text/plain",
                                                "*/*"
                                            )
                                        )
                                    },
                                    onSelectExtractedMiBand = { device ->
                                        viewModel.applyExtractedMiBand(device)
                                        scope.launch {
                                            val suffix = if (!device.authKeyHex.isNullOrBlank()) {
                                                " & đã tự điền AuthKey"
                                            } else {
                                                ""
                                            }
                                            snackbarHostState.showSnackbar("Đã chọn ${device.deviceName}$suffix")
                                        }
                                    },
                                    onResetMiFitnessLogResult = viewModel::resetMiFitnessLogResult,
                                    onOpenMiFitness = {
                                        val opened = MapsIntentHelper.openMiFitnessApp(context)
                                        if (!opened) {
                                            scope.launch {
                                                snackbarHostState.showSnackbar("Chưa cài đặt Mi Fitness trên thiết bị")
                                            }
                                        }
                                    },
                                    onOpenHonorHealth = {
                                        val opened = MapsIntentHelper.openHonorHealthApp(context)
                                        if (!opened) {
                                            scope.launch {
                                                snackbarHostState.showSnackbar("Không thể mở HONOR Health trên thiết bị")
                                            }
                                        }
                                    },
                                    onRequestBlePermissions = ::requestBlePermissions,
                                    onRequestEnableBluetooth = ::requestEnableBluetooth,
                                    onRequestLocationPermission = ::requestLocationPermission,
                                    onOpenNotificationAccess = {
                                        MapsIntentHelper.openNotificationListenerSettings(context)
                                    },
                                    onRequestPostNotificationPermission = ::requestPostNotificationPermission
                                )
                            }

                            composable(BandNavRoutes.CUSTOMIZER) {
                                InterfaceCustomizerScreen(
                                    uiState = uiState,
                                    onBack = { navController.popBackStack() },
                                    onSelectDisplayMode = viewModel::setDisplayMode,
                                    onSelectMapThemeStyle = viewModel::setMapThemeStyle,
                                    onSelectMapQualityZoom = viewModel::setMapQualityZoom,
                                    onSelectFontScale = viewModel::setFontScale,
                                    onSelectHeaderInfo = viewModel::setHeaderInfo,
                                    onSelectSpeedDisplay = viewModel::setSpeedDisplay,
                                    onSelectBrightness = viewModel::setBrightness,
                                    onSelectVibrationDistance = viewModel::setVibrationDistance,
                                    onSelectWristOrientation = viewModel::setWristOrientation,
                                    onResetDefaults = {
                                        viewModel.resetInterfaceConfig()
                                        scope.launch {
                                            snackbarHostState.showSnackbar("Đã khôi phục giao diện mặc định")
                                        }
                                    }
                                )
                            }

                            composable(BandNavRoutes.SETTINGS) {
                                SettingsScreen(
                                    uiState = uiState,
                                    onSelectThemeMode = viewModel::setThemeMode,
                                    onSelectDeliveryMode = viewModel::setDeliveryMode,
                                    onToggleStripDiacritics = viewModel::setStripDiacritics,
                                    onToggleVibrateOnTurn = viewModel::setVibrateOnTurn,
                                    onToggleAutoReconnect = viewModel::setAutoReconnect,
                                    onToggleForegroundBridge = viewModel::setForegroundBridge,
                                    onOpenMiFitness = {
                                        val opened = MapsIntentHelper.openMiFitnessApp(context)
                                        if (!opened) {
                                            scope.launch {
                                                snackbarHostState.showSnackbar("Chưa cài đặt Mi Fitness trên thiết bị")
                                            }
                                        }
                                    },
                                    onOpenHonorHealth = {
                                        val opened = MapsIntentHelper.openHonorHealthApp(context)
                                        if (!opened) {
                                            scope.launch {
                                                snackbarHostState.showSnackbar("Không thể mở HONOR Health trên thiết bị")
                                            }
                                        }
                                    },
                                    onClearLogs = viewModel::clearLogs,
                                    onSaveGitHubRepo = { slug ->
                                        viewModel.saveGitHubRepoSlug(slug)
                                        scope.launch {
                                            snackbarHostState.showSnackbar("Đã lưu GitHub repo và kiểm tra bản mới")
                                        }
                                    },
                                    onToggleAutoCheckUpdates = viewModel::setAutoCheckUpdates,
                                    onCheckUpdatesNow = viewModel::checkForUpdatesNow,
                                    onDownloadUpdate = { release ->
                                        val opened = viewModel.openUpdateDownload(release)
                                        if (!opened) {
                                            scope.launch {
                                                snackbarHostState.showSnackbar("Không thể mở liên kết tải APK")
                                            }
                                        }
                                    },
                                    onOpenDownloads = {
                                        val opened = com.example.util.GitHubUpdateChecker.openSystemDownloadsFolder(context)
                                        if (!opened) {
                                            scope.launch {
                                                snackbarHostState.showSnackbar("Hãy mở ứng dụng Quản lý tệp → Tải xuống")
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    }

                    // Floating Capsule 3-Tab Bottom Bar (Trang chủ · Kết nối · Cài đặt — matches G Navigation)
                    if (!useNavigationRail && !isFullScreenMap) {
                        FloatingPillBottomBar(
                            currentRoute = currentRoute,
                            onSelectTab = ::navigateToTab,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .navigationBarsPadding()
                                .padding(horizontal = 24.dp, vertical = 10.dp)
                        )
                    }
                }
            }
        }
    }
}

private fun isDestinationSelected(currentRoute: String, tabRoute: String): Boolean {
    return currentRoute == tabRoute ||
        (tabRoute == BandNavRoutes.HOME && currentRoute == BandNavRoutes.CUSTOMIZER)
}

@Composable
private fun FloatingPillBottomBar(
    currentRoute: String,
    onSelectTab: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .widthIn(max = 360.dp)
            .shadow(14.dp, RoundedCornerShape(50), clip = false),
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            topLevelDestinations.forEach { dest ->
                val selected = isDestinationSelected(currentRoute, dest.route)
                val pillColor = if (selected) {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                } else {
                    Color.Transparent
                }
                val contentColor = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(54.dp)
                        .clip(RoundedCornerShape(50))
                        .background(pillColor)
                        .clickable { onSelectTab(dest.route) }
                        .testTag(dest.testTag),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Icon(
                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                            contentDescription = stringResource(dest.labelRes),
                            tint = contentColor,
                            modifier = Modifier.size(22.dp)
                        )
                        Text(
                            text = stringResource(dest.labelRes),
                            color = contentColor,
                            fontSize = 11.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}
