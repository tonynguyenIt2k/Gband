package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BandNavApplication
import com.example.BuildConfig
import com.example.ble.BundledRpkInfo
import com.example.ble.MiBandSppTransport
import com.example.ble.RenderedBandFrame
import com.example.ble.RpkInstallState
import com.example.ble.WatchAppsState
import com.example.ble.XiaomiVelaProto
import com.example.model.AppThemeMode
import com.example.model.BandDisplayMode
import com.example.model.BandNavPreferences
import com.example.model.BandScreenProfile
import com.example.model.BleConnectionState
import com.example.model.BleDeviceItem
import com.example.model.BrightnessOption
import com.example.model.DeliveryMode
import com.example.model.FontScaleOption
import com.example.model.HeaderInfoOption
import com.example.model.MapQualityZoom
import com.example.model.MapThemeStyle
import com.example.model.NavigationStep
import com.example.model.SpeedDisplayOption
import com.example.model.SyncLogEntry
import com.example.model.TravelMode
import com.example.model.VibrationDistanceOption
import com.example.model.WatchDeviceType
import com.example.model.WristOrientation
import com.example.util.ExtractedMiBandInfo
import com.example.util.GitHubReleaseInfo
import com.example.util.GitHubUpdateChecker
import com.example.util.MapsIntentHelper
import com.example.util.MiFitnessLogExtractor
import com.example.util.MiFitnessLogParseResult
import com.example.util.UpdateCheckResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

import com.example.map.GeoPoint
import com.example.map.InAppNavigationState
import com.example.map.MapLayerStyle
import com.example.map.NavTargetOutput
import com.example.map.PlaceSearchResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

data class SystemReadiness(
    val bluetoothAvailable: Boolean = true,
    val bluetoothEnabled: Boolean = false,
    val bluetoothPermissionsGranted: Boolean = false,
    val locationPermissionGranted: Boolean = false,
    val notificationListenerGranted: Boolean = false,
    val postNotificationGranted: Boolean = false,
    val googleMapsInstalled: Boolean = false,
    val miFitnessInstalled: Boolean = false,
    val honorHealthInstalled: Boolean = false
)

data class BandNavUiState(
    val connectionState: BleConnectionState = BleConnectionState.Disconnected,
    val currentNavigation: NavigationStep = NavigationStep(),
    val inAppNavigation: InAppNavigationState = InAppNavigationState(),
    val preferences: BandNavPreferences = BandNavPreferences(),
    val scannedDevices: List<BleDeviceItem> = emptyList(),
    val bondedDevices: List<BleDeviceItem> = emptyList(),
    val isScanning: Boolean = false,
    val syncLogs: List<SyncLogEntry> = emptyList(),
    val listenerBound: Boolean = false,
    val readiness: SystemReadiness = SystemReadiness(),
    val destinationInput: String = "",
    val selectedTravelMode: TravelMode = TravelMode.MOTORCYCLE,
    val currentAppVersion: String = BuildConfig.VERSION_NAME,
    val updateCheckResult: UpdateCheckResult = UpdateCheckResult.Idle,
    val latestRenderedFrame: RenderedBandFrame? = null,
    val rpkInstallState: RpkInstallState = RpkInstallState.Idle,
    val watchAppsState: WatchAppsState = WatchAppsState.Idle,
    val watchNavLinkState: MiBandSppTransport.WatchNavLinkState = MiBandSppTransport.WatchNavLinkState.Disconnected,
    val bundledRpkInfo: BundledRpkInfo = BundledRpkInfo("bandnav11.rpk", 0, false),
    val lastBleError: String? = null,
    val miFitnessLogResult: MiFitnessLogParseResult = MiFitnessLogParseResult.Idle
)

class BandNavViewModel(application: Application) : AndroidViewModel(application) {

    private val repo = (application as BandNavApplication).repository
    private val appContext = application.applicationContext

    private val _readiness = MutableStateFlow(SystemReadiness())
    private val _destinationInput = MutableStateFlow("")
    private val _travelMode = MutableStateFlow(TravelMode.MOTORCYCLE)
    private val _updateCheckResult = MutableStateFlow<UpdateCheckResult>(UpdateCheckResult.Idle)
    private val _miFitnessLogResult = MutableStateFlow<MiFitnessLogParseResult>(MiFitnessLogParseResult.Idle)
    private var searchPlacesJob: Job? = null
    private var refreshStatusJob: Job? = null

    private val coreFlow = combine(
        repo.connectionState,
        repo.currentNavigation,
        repo.preferences,
        repo.scannedDevices,
        repo.bondedDevices
    ) { conn, nav, prefs, scanned, bonded ->
        CoreSnapshot(conn, nav, prefs, scanned, bonded)
    }

    private val secondaryFlow = combine(
        repo.isScanning,
        repo.syncLogs,
        repo.listenerConnected,
        _readiness,
        _destinationInput,
        _travelMode,
        _updateCheckResult,
        repo.latestRenderedFrame,
        repo.rpkInstallState,
        repo.lastBleError,
        _miFitnessLogResult,
        repo.inAppNavigation,
        repo.bundledRpkInfo,
        repo.watchAppsState,
        repo.watchNavLinkState
    ) { values ->
        SecondarySnapshot(
            isScanning = values[0] as Boolean,
            syncLogs = @Suppress("UNCHECKED_CAST") (values[1] as List<SyncLogEntry>),
            listenerBound = values[2] as Boolean,
            readiness = values[3] as SystemReadiness,
            destinationInput = values[4] as String,
            travelMode = values[5] as TravelMode,
            updateCheckResult = values[6] as UpdateCheckResult,
            latestRenderedFrame = values[7] as RenderedBandFrame?,
            rpkInstallState = values[8] as RpkInstallState,
            lastBleError = values[9] as String?,
            miFitnessLogResult = values[10] as MiFitnessLogParseResult,
            inAppNavigation = values[11] as InAppNavigationState,
            bundledRpkInfo = values[12] as BundledRpkInfo,
            watchAppsState = values[13] as WatchAppsState,
            watchNavLinkState = values[14] as MiBandSppTransport.WatchNavLinkState
        )
    }

    val uiState: StateFlow<BandNavUiState> = combine(coreFlow, secondaryFlow) { core, sec ->
        BandNavUiState(
            connectionState = core.connectionState,
            currentNavigation = core.currentNavigation,
            inAppNavigation = sec.inAppNavigation,
            preferences = core.preferences,
            scannedDevices = core.scannedDevices,
            bondedDevices = core.bondedDevices,
            isScanning = sec.isScanning,
            syncLogs = sec.syncLogs,
            listenerBound = sec.listenerBound,
            readiness = sec.readiness,
            destinationInput = sec.destinationInput,
            selectedTravelMode = sec.travelMode,
            currentAppVersion = BuildConfig.VERSION_NAME,
            updateCheckResult = sec.updateCheckResult,
            latestRenderedFrame = sec.latestRenderedFrame,
            rpkInstallState = sec.rpkInstallState,
            watchAppsState = sec.watchAppsState,
            watchNavLinkState = sec.watchNavLinkState,
            bundledRpkInfo = sec.bundledRpkInfo,
            lastBleError = sec.lastBleError,
            miFitnessLogResult = sec.miFitnessLogResult
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = BandNavUiState(
            readiness = _readiness.value,
            bundledRpkInfo = repo.bundledRpkInfo.value
        )
    )

    private data class CoreSnapshot(
        val connectionState: BleConnectionState,
        val currentNavigation: NavigationStep,
        val preferences: BandNavPreferences,
        val scannedDevices: List<BleDeviceItem>,
        val bondedDevices: List<BleDeviceItem>
    )

    private data class SecondarySnapshot(
        val isScanning: Boolean,
        val syncLogs: List<SyncLogEntry>,
        val listenerBound: Boolean,
        val readiness: SystemReadiness,
        val destinationInput: String,
        val travelMode: TravelMode,
        val updateCheckResult: UpdateCheckResult,
        val latestRenderedFrame: RenderedBandFrame?,
        val rpkInstallState: RpkInstallState,
        val lastBleError: String?,
        val miFitnessLogResult: MiFitnessLogParseResult,
        val inAppNavigation: InAppNavigationState,
        val bundledRpkInfo: BundledRpkInfo,
        val watchAppsState: WatchAppsState,
        val watchNavLinkState: MiBandSppTransport.WatchNavLinkState
    )

    init {
        viewModelScope.launch {
            val prefs = repo.preferencesRepository.preferencesFlow.first()
            if (prefs.autoCheckUpdates && GitHubUpdateChecker.isValidRepoSlug(prefs.githubRepoSlug)) {
                checkForUpdatesNow(prefs.githubRepoSlug)
            }
        }
    }

    fun refreshSystemStatus() {
        refreshStatusJob?.cancel()
        refreshStatusJob = viewModelScope.launch(Dispatchers.IO) {
            val snapshot = computeReadiness()
            _readiness.value = snapshot
            repo.bleManager.refreshBondedDevices()
            if (snapshot.locationPermissionGranted) {
                withContext(Dispatchers.Main.immediate) {
                    repo.startLocationTrackingIfPermitted()
                }
            }
            if (snapshot.bluetoothEnabled && snapshot.bluetoothPermissionsGranted) {
                repo.autoConnectWatchNavIfReady()
            }
        }
    }

    private fun computeReadiness(): SystemReadiness {
        return SystemReadiness(
            bluetoothAvailable = repo.bleManager.isBluetoothAvailable(),
            bluetoothEnabled = repo.bleManager.isBluetoothEnabled(),
            bluetoothPermissionsGranted = repo.bleManager.hasScanPermission() &&
                repo.bleManager.hasConnectPermission(),
            locationPermissionGranted = repo.locationTracker.hasLocationPermission(),
            notificationListenerGranted = MapsIntentHelper.isNotificationListenerEnabled(appContext),
            postNotificationGranted = repo.mirrorNotifier.hasPostNotificationPermission(),
            googleMapsInstalled = MapsIntentHelper.isGoogleMapsInstalled(appContext),
            miFitnessInstalled = MapsIntentHelper.isMiFitnessInstalled(appContext),
            honorHealthInstalled = MapsIntentHelper.isHonorHealthInstalled(appContext)
        )
    }

    fun updateDestinationInput(value: String) {
        _destinationInput.value = value
        searchPlacesJob?.cancel()
        if (value.trim().length >= 2) {
            searchPlacesJob = viewModelScope.launch {
                delay(380L)
                repo.searchPlaces(value)
            }
        } else {
            repo.clearSearchResults()
        }
    }

    fun searchPlacesNow(query: String) {
        searchPlacesJob?.cancel()
        searchPlacesJob = viewModelScope.launch {
            repo.searchPlaces(query)
        }
    }

    fun clearPlaceSearch() {
        searchPlacesJob?.cancel()
        repo.clearSearchResults()
    }

    fun startInAppNavigation(place: PlaceSearchResult, onResult: (Boolean) -> Unit = {}) {
        _destinationInput.value = place.shortName
        viewModelScope.launch {
            val ok = repo.previewRoutesTo(place, _travelMode.value)
            onResult(ok)
        }
    }

    fun selectPreviewRoute(index: Int) {
        repo.selectPreviewRoute(index)
    }

    fun confirmStartNavigation(): Boolean {
        return repo.confirmStartNavigation()
    }

    fun cancelRoutePreview() {
        repo.cancelRoutePreview()
    }

    fun stopInAppNavigation() {
        repo.stopInAppNavigation()
    }

    fun toggleMapVoiceMuted() {
        repo.toggleMapVoiceMuted()
    }

    fun cycleMapLayerStyle() {
        repo.cycleMapLayerStyle()
    }

    fun setMapLayerStyle(style: MapLayerStyle) {
        repo.setMapLayerStyle(style)
    }

    fun setTargetOutput(target: NavTargetOutput) {
        repo.setTargetOutput(target)
    }

    fun startRouteToMapPoint(point: GeoPoint, onResult: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val ok = repo.previewRouteToPoint(point, _travelMode.value)
            onResult(ok)
        }
    }

    suspend fun resolveAddressAt(point: GeoPoint): String? {
        return repo.reverseGeocodePoint(point)
    }

    fun toggleSavedMapPlace(place: PlaceSearchResult, onToggled: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            val saved = repo.preferencesRepository.toggleSavedMapPlace(place)
            onToggled(saved)
        }
    }

    fun saveHomeMapPlace(place: PlaceSearchResult, onSaved: () -> Unit = {}) {
        viewModelScope.launch {
            repo.preferencesRepository.saveHomeMapPlace(place)
            onSaved()
        }
    }

    fun removeRecentPlace(place: PlaceSearchResult) {
        viewModelScope.launch {
            repo.preferencesRepository.removeRecentPlace(place)
        }
    }

    fun clearRecentPlaces() {
        viewModelScope.launch {
            repo.preferencesRepository.clearRecentPlaces()
        }
    }

    fun selectTravelMode(mode: TravelMode) {
        _travelMode.value = mode
        val previewPlace = repo.inAppNavigation.value.previewPlace
        if (previewPlace != null && !repo.inAppNavigation.value.isNavigating) {
            viewModelScope.launch {
                repo.previewRoutesTo(previewPlace, mode)
            }
        }
    }

    fun startGoogleMaps(destinationOverride: String? = null): Boolean {
        val target = (destinationOverride ?: _destinationInput.value).trim()
        val launched = MapsIntentHelper.launchGoogleMapsNavigation(
            context = appContext,
            destination = target,
            travelMode = _travelMode.value
        )
        if (launched) {
            repo.appendLog(
                "Google Maps",
                if (target.isNotEmpty()) "Đã mở dẫn đường tới \"$target\"" else "Đã mở ứng dụng Google Maps",
                true
            )
        }
        return launched
    }

    fun saveCurrentDestination() {
        val place = _destinationInput.value.trim()
        if (place.isEmpty()) return
        viewModelScope.launch {
            repo.preferencesRepository.addSavedPlace(place)
        }
    }

    fun removeSavedPlace(place: String) {
        viewModelScope.launch {
            repo.preferencesRepository.removeSavedPlace(place)
        }
    }

    fun startBleScan(): Boolean {
        refreshSystemStatus()
        return repo.bleManager.startScan()
    }

    fun stopBleScan() {
        repo.bleManager.stopScan()
    }

    fun connectToDevice(device: BleDeviceItem) {
        repo.connectToDevice(device)
    }

    fun connectViaMiFitnessBridge(deviceName: String, address: String) {
        repo.connectViaMiFitnessBridge(deviceName, address)
    }

    fun connectViaCompanionBridge(deviceName: String, address: String, companionAppName: String) {
        repo.connectViaCompanionBridge(deviceName, address, companionAppName)
    }

    fun selectWatchDeviceType(type: WatchDeviceType) {
        repo.selectWatchDeviceType(type)
    }

    fun disconnectDevice() {
        repo.disconnectDevice()
    }

    fun vibrateBandTest() {
        val ok = repo.bleManager.sendVibrationAlert(highIntensity = true)
        if (!ok) {
            repo.appendLog("BLE Rung", "Cần kết nối BLE hỗ trợ dịch vụ Immediate Alert (0x1802)", false)
        }
    }

    fun sendTestNavigationStep() {
        repo.sendTestNavigationStep()
    }

    fun toggleLiveWatchNavChannel(onResult: (Boolean) -> Unit = {}) {
        val current = uiState.value.watchNavLinkState
        if (current is MiBandSppTransport.WatchNavLinkState.SppReady ||
            current is MiBandSppTransport.WatchNavLinkState.WatchAppLinked
        ) {
            repo.disconnectWatchNavChannel()
            onResult(false)
        } else {
            viewModelScope.launch {
                val ok = repo.connectWatchNavChannel()
                onResult(ok)
            }
        }
    }

    fun setDeliveryMode(mode: DeliveryMode) {
        viewModelScope.launch { repo.preferencesRepository.setDeliveryMode(mode) }
    }

    fun setThemeMode(mode: AppThemeMode) {
        viewModelScope.launch { repo.preferencesRepository.setThemeMode(mode) }
    }

    fun setStripDiacritics(enabled: Boolean) {
        viewModelScope.launch { repo.preferencesRepository.setStripDiacritics(enabled) }
    }

    fun setVibrateOnTurn(enabled: Boolean) {
        viewModelScope.launch { repo.preferencesRepository.setVibrateOnTurn(enabled) }
    }

    fun setAutoReconnect(enabled: Boolean) {
        viewModelScope.launch { repo.preferencesRepository.setAutoReconnect(enabled) }
    }

    fun setForegroundBridge(enabled: Boolean) {
        viewModelScope.launch { repo.preferencesRepository.setForegroundBridgeEnabled(enabled) }
    }

    fun setXiaomiFilterOnly(enabled: Boolean) {
        viewModelScope.launch { repo.preferencesRepository.setXiaomiFilterOnly(enabled) }
    }

    // Watch Interface Customizer actions
    fun setDisplayMode(mode: BandDisplayMode) {
        viewModelScope.launch {
            repo.preferencesRepository.setDisplayMode(mode)
            delay(80L)
            repo.redispatchCurrentStepIfActive()
        }
    }

    fun setMapThemeStyle(style: MapThemeStyle) {
        viewModelScope.launch {
            repo.preferencesRepository.setMapThemeStyle(style)
            delay(80L)
            repo.redispatchCurrentStepIfActive()
        }
    }

    fun setXiaomiAuthKey(key: String) {
        viewModelScope.launch { repo.preferencesRepository.setXiaomiAuthKey(key) }
    }

    fun setBandScreenProfile(profile: BandScreenProfile) {
        viewModelScope.launch { repo.preferencesRepository.setBandScreenProfile(profile) }
    }

    fun renderPreviewFrameNow() {
        repo.renderPreviewFrameNow()
    }

    fun installRpkToBand(authKeyDraft: String) {
        viewModelScope.launch {
            repo.preferencesRepository.setXiaomiAuthKey(authKeyDraft)
            repo.installBundledRpk(authKeyDraft)
        }
    }

    fun installCustomRpkToBand(uri: Uri) {
        val currentKey = uiState.value.preferences.xiaomiAuthKey
        viewModelScope.launch {
            repo.installCustomRpk(uri, currentKey)
        }
    }

    fun exportBundledRpkToUri(uri: Uri, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            val ok = repo.exportBundledRpk(uri)
            onResult(ok)
        }
    }

    fun refreshInstalledWatchApps() {
        val currentKey = uiState.value.preferences.xiaomiAuthKey
        viewModelScope.launch {
            repo.refreshInstalledWatchApps(currentKey)
        }
    }

    fun deleteInstalledWatchApp(app: XiaomiVelaProto.RpkInstalledApp) {
        val currentKey = uiState.value.preferences.xiaomiAuthKey
        viewModelScope.launch {
            repo.deleteInstalledWatchApp(app, currentKey)
        }
    }

    fun resetRpkInstallState() {
        repo.resetRpkInstallState()
    }

    fun parseMiFitnessLogUri(uri: Uri) {
        viewModelScope.launch {
            _miFitnessLogResult.value = MiFitnessLogParseResult.Parsing
            val result = MiFitnessLogExtractor.parseLogUri(appContext, uri)
            _miFitnessLogResult.value = result
            when (result) {
                is MiFitnessLogParseResult.Success -> {
                    val keyCount = result.devices.count { !it.authKeyHex.isNullOrBlank() }
                    repo.appendLog(
                        "Mi Fitness Log",
                        "Tìm thấy ${result.devices.size} đồng hồ ($keyCount AuthKey) từ ${result.scannedEntriesCount} tệp nhật ký",
                        true
                    )
                }
                is MiFitnessLogParseResult.Error -> {
                    repo.appendLog("Mi Fitness Log", result.message, false)
                }
                else -> Unit
            }
        }
    }

    fun applyExtractedMiBand(device: ExtractedMiBandInfo) {
        viewModelScope.launch {
            if (!device.authKeyHex.isNullOrBlank()) {
                repo.preferencesRepository.setXiaomiAuthKey(device.authKeyHex)
            }
            val mac = device.macAddress
            if (!mac.isNullOrBlank()) {
                repo.preferencesRepository.saveLastDevice(device.deviceName, mac)
                if (!device.authKeyHex.isNullOrBlank() && device.authKeyHex.length == 32) {
                    repo.connectWatchNavChannel()
                } else {
                    repo.connectToDevice(
                        BleDeviceItem(
                            name = device.deviceName,
                            address = mac,
                            rssi = 0,
                            isXiaomiLikely = true,
                            isBonded = true
                        )
                    )
                }
            }
            repo.appendLog(
                "Mi Fitness Log",
                buildString {
                    append("Đã nạp ${device.deviceName}")
                    if (!device.macAddress.isNullOrBlank()) append(" (${device.macAddress})")
                    if (!device.authKeyHex.isNullOrBlank()) append(" • AuthKey tự động")
                },
                true
            )
        }
    }

    fun resetMiFitnessLogResult() {
        _miFitnessLogResult.value = MiFitnessLogParseResult.Idle
    }

    fun setMapQualityZoom(option: MapQualityZoom) {
        viewModelScope.launch { repo.preferencesRepository.setMapQualityZoom(option) }
    }

    fun setFontScale(option: FontScaleOption) {
        viewModelScope.launch { repo.preferencesRepository.setFontScale(option) }
    }

    fun setHeaderInfo(option: HeaderInfoOption) {
        viewModelScope.launch { repo.preferencesRepository.setHeaderInfo(option) }
    }

    fun setSpeedDisplay(option: SpeedDisplayOption) {
        viewModelScope.launch { repo.preferencesRepository.setSpeedDisplay(option) }
    }

    fun setBrightness(option: BrightnessOption) {
        viewModelScope.launch { repo.preferencesRepository.setBrightness(option) }
    }

    fun setVibrationDistance(option: VibrationDistanceOption) {
        viewModelScope.launch { repo.preferencesRepository.setVibrationDistance(option) }
    }

    fun setWristOrientation(option: WristOrientation) {
        viewModelScope.launch { repo.preferencesRepository.setWristOrientation(option) }
    }

    fun resetInterfaceConfig() {
        viewModelScope.launch { repo.preferencesRepository.resetInterfaceConfig() }
    }

    fun clearLogs() {
        repo.clearLogs()
    }

    // GitHub Auto-Update actions
    fun saveGitHubRepoSlug(rawSlug: String) {
        val normalized = GitHubUpdateChecker.normalizeRepoSlug(rawSlug)
        viewModelScope.launch {
            repo.preferencesRepository.setGitHubRepoSlug(normalized)
            if (GitHubUpdateChecker.isValidRepoSlug(normalized)) {
                checkForUpdatesNow(normalized)
            }
        }
    }

    fun setAutoCheckUpdates(enabled: Boolean) {
        viewModelScope.launch { repo.preferencesRepository.setAutoCheckUpdates(enabled) }
    }

    fun checkForUpdatesNow(repoOverride: String? = null) {
        val slug = (repoOverride ?: uiState.value.preferences.githubRepoSlug).trim()
        viewModelScope.launch {
            _updateCheckResult.value = UpdateCheckResult.Checking
            val result = GitHubUpdateChecker.checkLatestRelease(
                repoInput = slug,
                currentVersionName = BuildConfig.VERSION_NAME
            )
            _updateCheckResult.value = result
            when (result) {
                is UpdateCheckResult.UpdateAvailable -> {
                    repo.appendLog("GitHub Update", "Có bản mới ${result.release.tagName}", true)
                }
                is UpdateCheckResult.UpToDate -> {
                    repo.appendLog("GitHub Update", "Đang dùng bản mới nhất v${result.currentVersion}", true)
                }
                is UpdateCheckResult.Error -> {
                    repo.appendLog("GitHub Update", result.message, false)
                }
                else -> Unit
            }
        }
    }

    fun openUpdateDownload(release: GitHubReleaseInfo): Boolean {
        return GitHubUpdateChecker.openDownloadInBrowser(appContext, release)
    }

    override fun onCleared() {
        repo.bleManager.stopScan()
        super.onCleared()
    }
}
