package com.example.ui

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Navigation
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Watch
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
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
import com.example.ui.screens.DevicesScreen
import com.example.ui.screens.NavigationHubScreen
import com.example.ui.screens.SettingsScreen
import com.example.util.MapsIntentHelper
import kotlinx.coroutines.launch

object BandNavRoutes {
    const val HUB = "hub"
    const val DEVICES = "devices"
    const val SETTINGS = "settings"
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
        route = BandNavRoutes.HUB,
        labelRes = R.string.nav_hub,
        selectedIcon = Icons.Rounded.Navigation,
        unselectedIcon = Icons.Outlined.Navigation,
        testTag = "nav_tab_hub"
    ),
    NavDestinationItem(
        route = BandNavRoutes.DEVICES,
        labelRes = R.string.nav_devices,
        selectedIcon = Icons.Rounded.Watch,
        unselectedIcon = Icons.Outlined.Watch,
        testTag = "nav_tab_devices"
    ),
    NavDestinationItem(
        route = BandNavRoutes.SETTINGS,
        labelRes = R.string.nav_settings,
        selectedIcon = Icons.Rounded.Tune,
        unselectedIcon = Icons.Outlined.Tune,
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
    val currentRoute = backStackEntry?.destination?.route ?: BandNavRoutes.HUB
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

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
                if (allGranted) "Đã cấp quyền Bluetooth BLE" else "Cần cấp quyền Bluetooth để quét Mi Band 11"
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

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavigationRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!useNavigationRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        topLevelDestinations.forEach { dest ->
                            val selected = currentRoute == dest.route
                            NavigationBarItem(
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
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavigationRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface
                    ) {
                        topLevelDestinations.forEach { dest ->
                            val selected = currentRoute == dest.route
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
                    startDestination = BandNavRoutes.HUB,
                    modifier = Modifier.weight(1f)
                ) {
                    composable(BandNavRoutes.HUB) {
                        NavigationHubScreen(
                            uiState = uiState,
                            onDestinationChange = viewModel::updateDestinationInput,
                            onSelectTravelMode = viewModel::selectTravelMode,
                            onStartGoogleMaps = { destOverride ->
                                val ok = viewModel.startGoogleMaps(destOverride)
                                if (!ok) {
                                    scope.launch {
                                        snackbarHostState.showSnackbar("Không thể mở Google Maps trên thiết bị này")
                                    }
                                }
                            },
                            onSaveDestination = {
                                viewModel.saveCurrentDestination()
                                scope.launch {
                                    snackbarHostState.showSnackbar("Đã lưu điểm đến nhanh")
                                }
                            },
                            onRemoveSavedPlace = viewModel::removeSavedPlace,
                            onSendTestToBand = {
                                viewModel.sendTestNavigationStep()
                                scope.launch {
                                    snackbarHostState.showSnackbar("Đã gửi mẫu chỉ dẫn lên Mi Band 11")
                                }
                            },
                            onOpenDevicesTab = { navigateToTab(BandNavRoutes.DEVICES) },
                            onRequestBlePermissions = ::requestBlePermissions,
                            onRequestEnableBluetooth = ::requestEnableBluetooth,
                            onOpenNotificationAccess = {
                                MapsIntentHelper.openNotificationListenerSettings(context)
                            },
                            onRequestPostNotificationPermission = ::requestPostNotificationPermission
                        )
                    }

                    composable(BandNavRoutes.DEVICES) {
                        DevicesScreen(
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
                            onToggleXiaomiFilter = viewModel::setXiaomiFilterOnly,
                            onConnectDevice = viewModel::connectToDevice,
                            onDisconnectDevice = viewModel::disconnectDevice,
                            onVibrateTest = {
                                viewModel.vibrateBandTest()
                                scope.launch {
                                    snackbarHostState.showSnackbar("Đã gửi tín hiệu rung thử tới vòng tay")
                                }
                            },
                            onSendTestStep = {
                                viewModel.sendTestNavigationStep()
                                scope.launch {
                                    snackbarHostState.showSnackbar("Đã gửi chỉ dẫn thử lên Mi Band 11")
                                }
                            },
                            onRequestBlePermissions = ::requestBlePermissions,
                            onRequestEnableBluetooth = ::requestEnableBluetooth
                        )
                    }

                    composable(BandNavRoutes.SETTINGS) {
                        SettingsScreen(
                            uiState = uiState,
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
                            onClearLogs = viewModel::clearLogs
                        )
                    }
                }
            }
        }
    }
}
