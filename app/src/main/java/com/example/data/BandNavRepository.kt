package com.example.data

import android.content.Context
import android.net.Uri
import com.example.ble.BandMapFrameRenderer
import com.example.ble.BundledRpkInfo
import com.example.ble.MiBandBleManager
import com.example.ble.MiBandSppTransport
import com.example.ble.RenderedBandFrame
import com.example.ble.RpkInstallState
import com.example.ble.VelaQuickAppInstaller
import com.example.ble.WatchAppsState
import com.example.ble.XiaomiVelaProto
import com.example.model.BandDisplayMode
import com.example.model.BandNavPreferences
import com.example.model.BandScreenProfile
import com.example.model.BleConnectionState
import com.example.model.BleDeviceItem
import com.example.model.DeliveryMode
import com.example.model.ManeuverType
import com.example.model.NavigationStep
import com.example.model.SyncLogEntry
import com.example.model.WatchDeviceType
import com.example.service.BandMirrorNotifier
import com.example.service.NavigationBridgeService
import com.example.util.MapsNotificationParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

import com.example.map.GeoPoint
import com.example.map.InAppNavigationState
import com.example.map.InAppRoutingEngine
import com.example.map.LiveLocationTracker
import com.example.map.MapLayerStyle
import com.example.map.NavTargetOutput
import com.example.map.PlaceSearchResult
import com.example.map.TrackedLocation
import com.example.map.VietnameseVoiceGuide
import com.example.model.TravelMode
import java.util.Calendar
import kotlin.math.roundToInt

class BandNavRepository(private val appContext: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val logIdGen = AtomicLong(1L)
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    private val etaClockFormat = SimpleDateFormat("H:mm", Locale.getDefault())

    val preferencesRepository = PreferencesRepository(appContext)
    val mirrorNotifier = BandMirrorNotifier(appContext)
    val locationTracker = LiveLocationTracker(appContext)
    private val voiceGuide by lazy { VietnameseVoiceGuide(appContext) }

    val preferences: StateFlow<BandNavPreferences> = preferencesRepository.preferencesFlow
        .stateIn(
            scope = scope,
            started = SharingStarted.Eagerly,
            initialValue = BandNavPreferences()
        )

    private val _syncLogs = MutableStateFlow<List<SyncLogEntry>>(emptyList())
    val syncLogs: StateFlow<List<SyncLogEntry>> = _syncLogs.asStateFlow()

    val bleManager = MiBandBleManager(
        context = appContext,
        onLog = { channel, summary, success -> appendLog(channel, summary, success) }
    )

    val velaInstaller = VelaQuickAppInstaller(
        context = appContext,
        bleManager = bleManager,
        onLog = { channel, summary, success -> appendLog(channel, summary, success) }
    )

    val rpkInstallState: StateFlow<RpkInstallState> = velaInstaller.installState
    val watchAppsState: StateFlow<WatchAppsState> = velaInstaller.watchAppsState
    val watchNavLinkState: StateFlow<MiBandSppTransport.WatchNavLinkState> = velaInstaller.navLinkState
    private val _bundledRpkInfo = MutableStateFlow(
        BundledRpkInfo(VelaQuickAppInstaller.BUNDLED_RPK_ASSET, 0, true)
    )
    val bundledRpkInfo: StateFlow<BundledRpkInfo> = _bundledRpkInfo.asStateFlow()

    val connectionState: StateFlow<BleConnectionState> = bleManager.connectionState
    val lastBleError: StateFlow<String?> = bleManager.lastConnectionError
    val scannedDevices: StateFlow<List<BleDeviceItem>> = bleManager.scannedDevices
    val bondedDevices: StateFlow<List<BleDeviceItem>> = bleManager.bondedDevices
    val isScanning: StateFlow<Boolean> = bleManager.isScanning

    private val _currentNavigation = MutableStateFlow(NavigationStep(isActive = false))
    val currentNavigation: StateFlow<NavigationStep> = _currentNavigation.asStateFlow()

    private val _inAppNavigation = MutableStateFlow(InAppNavigationState())
    val inAppNavigation: StateFlow<InAppNavigationState> = _inAppNavigation.asStateFlow()

    private val _listenerConnected = MutableStateFlow(false)
    val listenerConnected: StateFlow<Boolean> = _listenerConnected.asStateFlow()

    private val _latestRenderedFrame = MutableStateFlow<RenderedBandFrame?>(null)
    val latestRenderedFrame: StateFlow<RenderedBandFrame?> = _latestRenderedFrame.asStateFlow()

    private data class PendingSppNav(
        val title: String,
        val body: String,
        val subTitle: String,
        val authKey: String,
        val targetMac: String,
        val interconnectPackageId: String,
        val interconnectJsonPayload: String,
        val sendNotificationBanner: Boolean
    )

    private var lastForwardedKey: String = ""
    private var lastForwardedTimeMs: Long = 0L
    private var lastForwardedStepDistance: Int = -1
    private var lastMilestoneStepId: String = ""
    private val firedMilestonesForStep = mutableSetOf<Int>()
    private var lastReverseGeocodedPoint: GeoPoint? = null
    private val pendingSppNav = AtomicReference<PendingSppNav?>(null)
    private val sppNavWorkerRunning = AtomicBoolean(false)
    private val lastAutoSppAttemptMs = AtomicLong(0L)
    private val userManuallyClosedNavChannel = AtomicBoolean(false)

    init {
        scope.launch(Dispatchers.IO) {
            mirrorNotifier.ensureChannelsCreated()
            _bundledRpkInfo.value = velaInstaller.inspectBundledRpk()
        }
        scope.launch {
            locationTracker.location.collect { tracked ->
                if (tracked != null) {
                    onLocationUpdated(tracked)
                }
            }
        }
    }

    fun startLocationTrackingIfPermitted() {
        if (locationTracker.hasLocationPermission()) {
            locationTracker.startTracking()
        }
    }

    fun stopLocationTracking() {
        locationTracker.stopTracking()
    }

    private fun onLocationUpdated(tracked: TrackedLocation) {
        val currentState = _inAppNavigation.value
        _inAppNavigation.value = currentState.copy(currentLocation = tracked)

        // Reverse-geocode current address when user moves > 150m or on first GPS lock
        val prevGeo = lastReverseGeocodedPoint
        if (prevGeo == null || InAppRoutingEngine.distanceMeters(prevGeo, tracked.point) > 150.0) {
            lastReverseGeocodedPoint = tracked.point
            scope.launch {
                val addr = InAppRoutingEngine.reverseGeocode(tracked.point)
                if (!addr.isNullOrBlank()) {
                    _inAppNavigation.value = _inAppNavigation.value.copy(currentAddressText = addr)
                }
            }
        }

        // Advance active in-app turn-by-turn route based on real GPS movement
        val route = currentState.route
        if (currentState.isNavigating && route != null && route.steps.isNotEmpty()) {
            var stepIdx = currentState.currentStepIndex.coerceIn(0, route.steps.lastIndex)
            val nextIdx = (stepIdx + 1).coerceAtMost(route.steps.lastIndex)
            val nextTurnTarget = route.steps[nextIdx].location
            val distToNextTurn = InAppRoutingEngine.distanceMeters(tracked.point, nextTurnTarget).roundToInt()

            if (stepIdx < route.steps.lastIndex && distToNextTurn <= 28) {
                stepIdx += 1
            }

            val distToDest = InAppRoutingEngine.distanceMeters(tracked.point, route.destination).roundToInt()
            val remainingDist = distToDest.coerceAtLeast(0)
            val avgSpeedMps = ((tracked.speedKmh ?: 28).coerceAtLeast(10)) / 3.6
            val remainingSec = (remainingDist / avgSpeedMps).roundToInt().coerceAtLeast(60)
            val etaClock = computeEtaClock(remainingSec)

            val updatedStep = route.steps[stepIdx]
            val turnDistDisplay = if (stepIdx < route.steps.lastIndex) {
                InAppRoutingEngine.distanceMeters(tracked.point, route.steps[stepIdx + 1].location).roundToInt()
            } else {
                remainingDist
            }

            val stepAdvanced = stepIdx != currentState.currentStepIndex
            _inAppNavigation.value = _inAppNavigation.value.copy(
                currentStepIndex = stepIdx,
                distanceToNextTurnMeters = turnDistDisplay,
                remainingDistanceMeters = remainingDist,
                remainingDurationSeconds = remainingSec,
                etaClockText = etaClock
            )

            if (stepAdvanced || turnDistDisplay in 45..65 || turnDistDisplay in 190..215) {
                voiceGuide.speakTurn(
                    distanceMeters = turnDistDisplay,
                    instructionVi = updatedStep.instructionVi,
                    muted = _inAppNavigation.value.voiceMuted
                )
            }

            if (_inAppNavigation.value.targetOutput == NavTargetOutput.WATCH_AND_PHONE) {
                val upcoming = route.steps.getOrNull(stepIdx + 1)
                publishInAppStepToBand(
                    stepId = "inapp_$stepIdx",
                    maneuver = updatedStep.maneuver,
                    distanceMeters = turnDistDisplay,
                    instruction = updatedStep.instructionVi,
                    roadName = updatedStep.roadName,
                    remainingDistanceMeters = remainingDist,
                    remainingSeconds = remainingSec,
                    etaClockText = etaClock,
                    nextManeuver = upcoming?.maneuver,
                    nextDistanceMeters = upcoming?.distanceMeters,
                    speedLimitKmh = _inAppNavigation.value.speedLimitKmh,
                    forceDispatch = stepAdvanced
                )
            }
        }
    }

    suspend fun searchPlaces(query: String) {
        val trimmed = query.trim()
        if (trimmed.length < 2) {
            _inAppNavigation.value = _inAppNavigation.value.copy(
                searchResults = emptyList(),
                isSearchingPlaces = false
            )
            return
        }
        _inAppNavigation.value = _inAppNavigation.value.copy(isSearchingPlaces = true)
        val bias = _inAppNavigation.value.currentLocation?.point ?: GeoPoint.DEFAULT_VIETNAM
        val results = InAppRoutingEngine.searchPlaces(trimmed, bias)
        _inAppNavigation.value = _inAppNavigation.value.copy(
            searchResults = results,
            isSearchingPlaces = false
        )
    }

    fun clearSearchResults() {
        _inAppNavigation.value = _inAppNavigation.value.copy(
            searchResults = emptyList(),
            isSearchingPlaces = false
        )
    }

    /**
     * Loads up to 3 alternative routes and opens the G Navigation-style Route Preview sheet
     * (Screenshot 03:39) so the user can inspect routes, switch vehicle mode, or choose Phone vs Watch.
     */
    suspend fun previewRoutesTo(
        place: PlaceSearchResult,
        travelMode: TravelMode
    ): Boolean {
        startLocationTrackingIfPermitted()
        val origin = _inAppNavigation.value.currentLocation?.point ?: GeoPoint.DEFAULT_VIETNAM
        _inAppNavigation.value = _inAppNavigation.value.copy(
            isNavigating = false,
            isCalculatingRoute = true,
            routeError = null,
            previewPlace = place,
            searchResults = emptyList()
        )
        val result = InAppRoutingEngine.computeAlternativeRoutes(
            origin = origin,
            destination = place.point,
            destinationName = place.shortName,
            destinationSubtitle = place.addressDetail,
            travelMode = travelMode
        )
        return result.fold(
            onSuccess = { routes ->
                val primary = routes.first()
                val modeEtas = InAppRoutingEngine.estimateModeDurations(primary, travelMode)
                val etaClock = computeEtaClock(primary.totalDurationSeconds)
                _inAppNavigation.value = _inAppNavigation.value.copy(
                    isCalculatingRoute = false,
                    routeError = null,
                    previewPlace = place,
                    previewRoutes = routes,
                    selectedRouteIndex = 0,
                    modeDurationsSec = modeEtas,
                    route = primary,
                    etaClockText = etaClock
                )
                scope.launch {
                    preferencesRepository.addRecentPlace(place)
                }
                appendLog(
                    "BandNav Map",
                    "Tìm thấy ${routes.size} tuyến đến ${place.shortName} (${InAppRoutingEngine.formatDistanceVi(primary.totalDistanceMeters)})",
                    true
                )
                true
            },
            onFailure = { err ->
                val msg = err.message ?: "Không tìm được tuyến đường"
                _inAppNavigation.value = _inAppNavigation.value.copy(
                    isCalculatingRoute = false,
                    routeError = msg
                )
                appendLog("BandNav Map", msg, false)
                false
            }
        )
    }

    fun selectPreviewRoute(index: Int) {
        val current = _inAppNavigation.value
        val chosen = current.previewRoutes.getOrNull(index) ?: return
        _inAppNavigation.value = current.copy(
            selectedRouteIndex = index,
            route = chosen,
            etaClockText = computeEtaClock(chosen.totalDurationSeconds)
        )
    }

    fun confirmStartNavigation(): Boolean {
        val current = _inAppNavigation.value
        val route = current.activePreviewRoute ?: current.route ?: return false
        val firstStep = route.steps.firstOrNull() ?: return false
        val firstDist = firstStep.distanceMeters
        val etaClock = computeEtaClock(route.totalDurationSeconds)
        _inAppNavigation.value = current.copy(
            isNavigating = true,
            route = route,
            currentStepIndex = 0,
            distanceToNextTurnMeters = firstDist,
            remainingDistanceMeters = route.totalDistanceMeters,
            remainingDurationSeconds = route.totalDurationSeconds,
            etaClockText = etaClock,
            routeError = null
        )
        voiceGuide.speakTurn(firstDist, firstStep.instructionVi, current.voiceMuted)
        lastMilestoneStepId = ""
        firedMilestonesForStep.clear()
        if (current.targetOutput == NavTargetOutput.WATCH_AND_PHONE) {
            val upcoming = route.steps.getOrNull(1)
            publishInAppStepToBand(
                stepId = "inapp_0",
                maneuver = firstStep.maneuver,
                distanceMeters = firstDist,
                instruction = firstStep.instructionVi,
                roadName = firstStep.roadName,
                remainingDistanceMeters = route.totalDistanceMeters,
                remainingSeconds = route.totalDurationSeconds,
                etaClockText = etaClock,
                nextManeuver = upcoming?.maneuver,
                nextDistanceMeters = upcoming?.distanceMeters,
                speedLimitKmh = current.speedLimitKmh,
                forceDispatch = true
            )
        }
        appendLog(
            "BandNav Map",
            "Bắt đầu dẫn đường (${current.targetOutput.labelVi}) đến ${route.destinationName}",
            true
        )
        return true
    }

    fun cancelRoutePreview() {
        _inAppNavigation.value = _inAppNavigation.value.copy(
            previewPlace = null,
            previewRoutes = emptyList(),
            selectedRouteIndex = 0,
            modeDurationsSec = emptyMap(),
            route = null,
            routeError = null,
            isCalculatingRoute = false
        )
    }

    suspend fun startInAppNavigationTo(
        place: PlaceSearchResult,
        travelMode: TravelMode
    ): Boolean {
        return previewRoutesTo(place, travelMode)
    }

    fun stopInAppNavigation() {
        voiceGuide.stopSpeaking()
        _inAppNavigation.value = _inAppNavigation.value.copy(
            isNavigating = false,
            previewPlace = null,
            previewRoutes = emptyList(),
            selectedRouteIndex = 0,
            modeDurationsSec = emptyMap(),
            route = null,
            currentStepIndex = 0,
            distanceToNextTurnMeters = 0,
            remainingDistanceMeters = 0,
            remainingDurationSeconds = 0,
            etaClockText = "",
            routeError = null
        )
        _currentNavigation.value = NavigationStep(isActive = false)
        mirrorNotifier.clearMirrorNotification()
        pendingSppNav.set(null)
        lastForwardedKey = ""
        lastForwardedStepDistance = -1
        lastMilestoneStepId = ""
        firedMilestonesForStep.clear()
        val pkgId = _bundledRpkInfo.value.packageId.ifBlank { "com.aistudio.bandnav.mxbvkp" }
        scope.launch(Dispatchers.IO) {
            velaInstaller.stopNavigationAndCloseSession(pkgId)
        }
        appendLog("BandNav Map", "Đã dừng chỉ dẫn trực tiếp", true)
    }

    fun toggleMapVoiceMuted() {
        val nextMuted = !_inAppNavigation.value.voiceMuted
        if (nextMuted) voiceGuide.stopSpeaking()
        _inAppNavigation.value = _inAppNavigation.value.copy(voiceMuted = nextMuted)
    }

    fun cycleMapLayerStyle() {
        val nextLayer = when (_inAppNavigation.value.mapLayerStyle) {
            MapLayerStyle.LIGHT -> MapLayerStyle.DARK
            MapLayerStyle.DARK -> MapLayerStyle.SATELLITE
            MapLayerStyle.SATELLITE -> MapLayerStyle.LIGHT
        }
        _inAppNavigation.value = _inAppNavigation.value.copy(mapLayerStyle = nextLayer)
    }

    fun setMapLayerStyle(style: MapLayerStyle) {
        _inAppNavigation.value = _inAppNavigation.value.copy(mapLayerStyle = style)
    }

    suspend fun reverseGeocodePoint(point: GeoPoint): String? {
        return InAppRoutingEngine.reverseGeocode(point)
    }

    suspend fun previewRouteToPoint(point: GeoPoint, travelMode: TravelMode): Boolean {
        val resolved = InAppRoutingEngine.reverseGeocode(point)
        val parts = resolved?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()
        val shortName = parts.firstOrNull()
            ?: String.format(Locale.US, "%.4f, %.4f", point.lat, point.lon)
        val detail = if (parts.size > 1) {
            parts.drop(1).joinToString(", ")
        } else {
            resolved ?: "Điểm đã chọn trên bản đồ"
        }
        val place = PlaceSearchResult(
            displayName = resolved ?: shortName,
            shortName = shortName,
            addressDetail = detail,
            point = point
        )
        return previewRoutesTo(place, travelMode)
    }

    fun setTargetOutput(target: NavTargetOutput) {
        _inAppNavigation.value = _inAppNavigation.value.copy(targetOutput = target)
    }

    private fun computeEtaClock(remainingSeconds: Int): String {
        val cal = Calendar.getInstance()
        cal.add(Calendar.SECOND, remainingSeconds.coerceAtLeast(60))
        return etaClockFormat.format(cal.time)
    }

    /**
     * BandNav 3-stage proximity vibration milestones before each turn:
     * - 1 pulse at <= threshold (e.g. 200 m) or when a new turn step begins
     * - 2 pulses at <= 100 m
     * - 3 pulses at <= 50 m
     * Returns 0 if already fired for this step+stage (so distance countdown ticks stay silent).
     */
    private fun computeVibrationPulses(
        stepId: String,
        distanceMeters: Int?,
        prefs: BandNavPreferences,
        isNewStepOrForced: Boolean
    ): Int {
        if (!prefs.vibrateOnTurn) return 0
        val maxThreshold = prefs.interfaceConfig.vibrationDistance.thresholdMeters
        if (maxThreshold <= 0) return 0

        if (stepId != lastMilestoneStepId) {
            lastMilestoneStepId = stepId
            firedMilestonesForStep.clear()
        }
        val d = distanceMeters ?: return if (isNewStepOrForced && firedMilestonesForStep.add(-1)) 1 else 0
        if (d > maxThreshold) {
            return if (isNewStepOrForced && firedMilestonesForStep.add(999)) 1 else 0
        }
        return when {
            d <= 50 && firedMilestonesForStep.add(50) -> 3
            d <= 100 && firedMilestonesForStep.add(100) -> 2
            d <= maxThreshold && firedMilestonesForStep.add(maxThreshold) -> 1
            else -> 0
        }
    }

    private fun publishInAppStepToBand(
        stepId: String,
        maneuver: ManeuverType,
        distanceMeters: Int,
        instruction: String,
        roadName: String,
        remainingDistanceMeters: Int,
        remainingSeconds: Int,
        etaClockText: String,
        nextManeuver: ManeuverType?,
        nextDistanceMeters: Int?,
        speedLimitKmh: Int,
        forceDispatch: Boolean = false
    ) {
        val prefs = preferences.value
        val vibPulses = computeVibrationPulses(stepId, distanceMeters, prefs, forceDispatch)
        val step = NavigationStep(
            maneuver = maneuver,
            distanceText = InAppRoutingEngine.formatDistanceVi(distanceMeters),
            distanceMeters = distanceMeters,
            instruction = instruction,
            roadName = roadName,
            etaText = InAppRoutingEngine.formatDurationVi(remainingSeconds),
            remainingDistance = InAppRoutingEngine.formatDistanceVi(remainingDistanceMeters),
            etaClockText = etaClockText,
            nextManeuver = nextManeuver,
            nextDistanceText = nextDistanceMeters?.let { InAppRoutingEngine.formatDistanceVi(it) }.orEmpty(),
            speedLimitKmh = speedLimitKmh,
            vibrationPulses = vibPulses,
            isActive = true,
            isTestPayload = false
        )
        _currentNavigation.value = step

        val dedupKey = "${step.maneuver.name}|${step.distanceText}|${step.instruction}"
        val now = System.currentTimeMillis()
        val distDelta = if (lastForwardedStepDistance < 0) Int.MAX_VALUE else kotlin.math.abs(distanceMeters - lastForwardedStepDistance)
        val shouldSendNow = forceDispatch ||
            vibPulses > 0 ||
            dedupKey != lastForwardedKey && (now - lastForwardedTimeMs) >= 1_800L ||
            distDelta >= 25 ||
            (now - lastForwardedTimeMs) >= 4_500L
        if (!shouldSendNow) return

        lastForwardedKey = dedupKey
        lastForwardedTimeMs = now
        lastForwardedStepDistance = distanceMeters
        val importantBanner = forceDispatch || vibPulses > 0
        dispatchStepToBand(step, prefs, importantTurnBanner = importantBanner)
    }

    fun setListenerServiceBound(bound: Boolean) {
        _listenerConnected.value = bound
        if (bound) {
            appendLog("Maps Listener", "Dịch vụ đọc thông báo Google Maps đã sẵn sàng", true)
        }
    }

    fun onGoogleMapsNavigationUpdate(rawStep: NavigationStep) {
        val prefs = preferences.value
        val stepId = "gmaps_${rawStep.maneuver.name}_${rawStep.roadName.ifBlank { rawStep.instruction }}"
        val isStepChange = stepId != lastMilestoneStepId
        val vibPulses = computeVibrationPulses(stepId, rawStep.distanceMeters, prefs, isStepChange)
        val step = rawStep.copy(
            vibrationPulses = vibPulses,
            etaClockText = rawStep.etaClockText.ifBlank {
                // Estimate clock if Google Maps ETA text has minutes (e.g., "8 phút" or "12 min")
                val mins = Regex("(\\d+)\\s*(?:phút|phut|min)").find(rawStep.etaText)?.groupValues?.getOrNull(1)?.toIntOrNull()
                if (mins != null) computeEtaClock(mins * 60) else ""
            }
        )
        _currentNavigation.value = step

        val dedupKey = "${step.maneuver.name}|${step.distanceText}|${step.instruction}"
        val now = System.currentTimeMillis()
        // Allow smooth 2s countdown updates while avoiding duplicate identical bursts
        if (!step.isTestPayload && !isStepChange && vibPulses == 0 && dedupKey == lastForwardedKey && (now - lastForwardedTimeMs) < 3_500L) {
            return
        }
        lastForwardedKey = dedupKey
        lastForwardedTimeMs = now

        dispatchStepToBand(step, prefs, importantTurnBanner = isStepChange || vibPulses > 0)
    }

    fun onGoogleMapsNavigationEnded() {
        val current = _currentNavigation.value
        if (current.isActive && !current.isTestPayload && !_inAppNavigation.value.isNavigating) {
            _currentNavigation.value = NavigationStep(isActive = false)
            mirrorNotifier.clearMirrorNotification()
            pendingSppNav.set(null)
            lastForwardedKey = ""
            lastForwardedStepDistance = -1
            lastMilestoneStepId = ""
            firedMilestonesForStep.clear()
            val pkgId = _bundledRpkInfo.value.packageId.ifBlank { "com.aistudio.bandnav.mxbvkp" }
            scope.launch(Dispatchers.IO) {
                velaInstaller.stopNavigationAndCloseSession(pkgId)
            }
            appendLog("Google Maps", "Đã kết thúc phiên dẫn đường", true)
        }
    }

    fun sendTestNavigationStep() {
        val eta8 = computeEtaClock(8 * 60)
        val eta5 = computeEtaClock(5 * 60)
        val eta11 = computeEtaClock(11 * 60)
        val eta6 = computeEtaClock(6 * 60)
        val sampleSteps = listOf(
            NavigationStep(
                maneuver = ManeuverType.RIGHT,
                distanceText = "120 m",
                distanceMeters = 120,
                instruction = "Rẽ phải vào đường Lê Lợi",
                roadName = "Đường Lê Lợi",
                etaText = "8 phút",
                remainingDistance = "2,4 km",
                etaClockText = eta8,
                nextManeuver = ManeuverType.LEFT,
                nextDistanceText = "80 m",
                speedLimitKmh = 50,
                vibrationPulses = 2,
                isActive = true,
                isTestPayload = true
            ),
            NavigationStep(
                maneuver = ManeuverType.LEFT,
                distanceText = "50 m",
                distanceMeters = 50,
                instruction = "Rẽ trái vào Nguyễn Huệ",
                roadName = "Đường Nguyễn Huệ",
                etaText = "5 phút",
                remainingDistance = "1,1 km",
                etaClockText = eta5,
                nextManeuver = ManeuverType.STRAIGHT,
                nextDistanceText = "300 m",
                speedLimitKmh = 40,
                vibrationPulses = 3,
                isActive = true,
                isTestPayload = true
            ),
            NavigationStep(
                maneuver = ManeuverType.ROUNDABOUT,
                distanceText = "200 m",
                distanceMeters = 200,
                instruction = "Vào vòng xuyến, đi lối ra thứ 2",
                roadName = "Vòng xuyến Ngã 6",
                etaText = "11 phút",
                remainingDistance = "3,6 km",
                etaClockText = eta11,
                nextManeuver = ManeuverType.RIGHT,
                nextDistanceText = "150 m",
                speedLimitKmh = 50,
                vibrationPulses = 1,
                isActive = true,
                isTestPayload = true
            ),
            NavigationStep(
                maneuver = ManeuverType.STRAIGHT,
                distanceText = "450 m",
                distanceMeters = 450,
                instruction = "Tiếp tục đi thẳng trên Hai Bà Trưng",
                roadName = "Đường Hai Bà Trưng",
                etaText = "6 phút",
                remainingDistance = "1,8 km",
                etaClockText = eta6,
                nextManeuver = ManeuverType.U_TURN,
                nextDistanceText = "100 m",
                speedLimitKmh = 60,
                vibrationPulses = 1,
                isActive = true,
                isTestPayload = true
            )
        )
        val nextIndex = ((_syncLogs.value.size) % sampleSteps.size)
        val step = sampleSteps[nextIndex]
        _currentNavigation.value = step
        dispatchStepToBand(step, preferences.value, importantTurnBanner = true)
    }

    suspend fun connectWatchNavChannel(): Boolean {
        userManuallyClosedNavChannel.set(false)
        val prefs = preferences.value
        val targetMac = when (val c = connectionState.value) {
            is BleConnectionState.Connected -> c.address
            is BleConnectionState.CompanionBridge -> c.address
            else -> prefs.lastDeviceAddress
        }.orEmpty()
        val ok = velaInstaller.ensureLiveNavConnected(
            authKeyHex = prefs.xiaomiAuthKey,
            targetMacAddress = targetMac
        )
        if (ok && prefs.foregroundBridgeEnabled) {
            val watchLabel = prefs.lastDeviceName?.takeIf { it.isNotBlank() } ?: "Mi Band 11"
            NavigationBridgeService.start(appContext, "Kênh SPP BandNav 11 sẵn sàng → $watchLabel")
        }
        return ok
    }

    /**
     * Automatically opens the persistent Vela-v5 SPP navigation channel when the user already has
     * a valid saved AuthKey + watch MAC and Bluetooth is ready (so BandNav 11 on the wrist links
     * immediately without requiring a manual button tap after reopening the phone app).
     */
    fun autoConnectWatchNavIfReady() {
        if (userManuallyClosedNavChannel.get()) return
        val prefs = preferences.value
        if (prefs.watchDeviceType != WatchDeviceType.XIAOMI_BAND_11) return
        val linkState = watchNavLinkState.value
        if (linkState !is MiBandSppTransport.WatchNavLinkState.Disconnected) return
        val install = rpkInstallState.value
        if (install is RpkInstallState.Authenticating || install is RpkInstallState.Transferring) return
        if (!bleManager.isBluetoothEnabled() || !bleManager.hasConnectPermission()) return

        if (prefs.deliveryMode == DeliveryMode.MI_FITNESS_MIRROR) return
        val targetMac = when (val c = connectionState.value) {
            is BleConnectionState.Connected -> c.address
            is BleConnectionState.CompanionBridge -> c.address
            else -> prefs.lastDeviceAddress
        }.orEmpty()
        if (targetMac.isBlank() || !velaInstaller.isValidAuthKey(prefs.xiaomiAuthKey)) return

        val now = System.currentTimeMillis()
        val prev = lastAutoSppAttemptMs.get()
        if (now - prev < 15_000L) return
        if (!lastAutoSppAttemptMs.compareAndSet(prev, now)) return

        scope.launch(Dispatchers.IO) {
            connectWatchNavChannel()
        }
    }

    fun selectWatchDeviceType(type: WatchDeviceType) {
        scope.launch {
            preferencesRepository.setWatchDeviceType(type)
            if (type == WatchDeviceType.HONOR_CHOICE_WATCH) {
                preferencesRepository.setBandScreenProfile(BandScreenProfile.HONOR_CHOICE_WATCH)
                pendingSppNav.set(null)
                velaInstaller.closeNavigationSession()
                appendLog(
                    "HONOR Health",
                    "Đã chuyển sang chế độ Honor Choice Watch 2 Pro (390×450 • Bản đồ + Cầu nối HONOR Health)",
                    true
                )
            } else {
                if (preferences.value.bandScreenProfile == BandScreenProfile.HONOR_CHOICE_WATCH) {
                    preferencesRepository.setBandScreenProfile(BandScreenProfile.BAND_11)
                }
                userManuallyClosedNavChannel.set(false)
                autoConnectWatchNavIfReady()
            }
        }
    }

    fun redispatchCurrentStepIfActive() {
        val current = _currentNavigation.value
        if (current.isActive) {
            dispatchStepToBand(current, preferences.value, importantTurnBanner = true)
        }
    }

    fun disconnectWatchNavChannel() {
        userManuallyClosedNavChannel.set(true)
        pendingSppNav.set(null)
        velaInstaller.closeNavigationSession()
    }

    fun renderPreviewFrameNow(): RenderedBandFrame {
        val prefs = preferences.value
        val step = _currentNavigation.value
        val frame = BandMapFrameRenderer.renderFrame(
            step = step,
            config = prefs.interfaceConfig,
            profile = prefs.bandScreenProfile,
            stripDiacritics = prefs.stripDiacritics
        )
        _latestRenderedFrame.value = frame
        val kbStr = String.format(Locale.US, "%.1f KB", frame.sizeKb)
        val authHint = if (prefs.xiaomiAuthKey.length >= 16) "AuthKey sẵn sàng" else "Chưa nhập AuthKey"
        appendLog(
            "Vela Frame",
            "Đã xuất khung ${frame.widthPx}×${frame.heightPx} ($kbStr, ${frame.bleChunkCount} gói BLE • $authHint)",
            true
        )
        return frame
    }

    private fun dispatchStepToBand(
        step: NavigationStep,
        prefs: BandNavPreferences,
        importantTurnBanner: Boolean = true
    ) {
        val isHonorWatch = prefs.watchDeviceType == WatchDeviceType.HONOR_CHOICE_WATCH ||
            (connectionState.value as? BleConnectionState.CompanionBridge)?.companionAppName == "HONOR Health"
        val isMapDisplayMode = prefs.interfaceConfig.displayMode == BandDisplayMode.MAP

        val (title, body) = when {
            isHonorWatch && isMapDisplayMode -> MapsNotificationParser.formatForHonorWatchMap(
                step = step,
                stripDiacritics = prefs.stripDiacritics
            )
            isHonorWatch -> MapsNotificationParser.formatForHonorWatch(
                step = step,
                stripDiacritics = prefs.stripDiacritics
            )
            else -> MapsNotificationParser.formatForBand(
                step = step,
                stripDiacritics = prefs.stripDiacritics
            )
        }

        // Render live bitmap frame (390x450 map card for Honor Choice Watch 2 Pro, or Mi Band 11 HUD)
        val effectiveProfile = if (isHonorWatch) {
            BandScreenProfile.HONOR_CHOICE_WATCH
        } else {
            prefs.bandScreenProfile
        }
        val frame = BandMapFrameRenderer.renderFrame(
            step = step,
            config = prefs.interfaceConfig,
            profile = effectiveProfile,
            stripDiacritics = prefs.stripDiacritics
        )
        _latestRenderedFrame.value = frame

        val vibThreshold = prefs.interfaceConfig.vibrationDistance.thresholdMeters
        val shouldVibrateStrong = prefs.vibrateOnTurn &&
            vibThreshold > 0 &&
            (step.vibrationPulses > 0 || step.distanceMeters == null || step.distanceMeters <= vibThreshold)

        // Honor Choice Watch 2 Pro path: HONOR Health burst bridge (390x450 map card + visual mini-map) + optional BLE GATT
        if (isHonorWatch) {
            var bleSent = false
            if (connectionState.value is BleConnectionState.Connected) {
                bleSent = bleManager.sendDirectNavigationAlert(title, body.replace("\n", " • "), shouldVibrateStrong)
            }
            if (prefs.deliveryMode != DeliveryMode.BLE_DIRECT_ONLY) {
                if (importantTurnBanner || step.isTestPayload) {
                    val sent = mirrorNotifier.postMirrorNavigationNotification(
                        title = title,
                        body = body,
                        honorBurstMode = true,
                        mapPreviewBitmap = if (isMapDisplayMode) frame.bitmap else null
                    )
                    val modeTag = if (isMapDisplayMode) "Bản đồ 390×450 + Sơ đồ rẽ" else "Thẻ chữ gọn"
                    appendLog(
                        "HONOR Health",
                        if (sent) {
                            "Đã đẩy sang Watch 2 Pro ($modeTag): $title"
                        } else {
                            "Thiếu quyền gửi thông báo (POST_NOTIFICATIONS) để đồng bộ qua HONOR Health"
                        },
                        sent
                    )
                }
            } else if (!bleSent) {
                appendLog(
                    "BLE GATT",
                    "Honor Choice Watch 2 Pro không mở đặc tính ANS 0x2A46 — hãy dùng chế độ Tự động hoặc Cầu nối HONOR Health",
                    false
                )
            }
            if (prefs.foregroundBridgeEnabled) {
                NavigationBridgeService.updateIfRunning(appContext, "$title • ${body.replace("\n", " • ")}")
            }
            return
        }

        val targetMac = when (val c = connectionState.value) {
            is BleConnectionState.Connected -> c.address
            is BleConnectionState.CompanionBridge -> c.address
            else -> prefs.lastDeviceAddress
        }.orEmpty()
        val canPushVelaSpp = prefs.deliveryMode != DeliveryMode.MI_FITNESS_MIRROR &&
            velaInstaller.isValidAuthKey(prefs.xiaomiAuthKey) &&
            targetMac.isNotBlank()

        val navSubTitle = listOf(step.etaText, step.remainingDistance, step.etaClockText)
            .filter { it.isNotBlank() }
            .joinToString(" • ")

        val isWatchHudHandshaked = watchNavLinkState.value is MiBandSppTransport.WatchNavLinkState.WatchAppLinked
        val sendBannerOverSpp = importantTurnBanner || !isWatchHudHandshaked

        var bleSent = false
        var mirrorSent = false

        val targetPkgId = _bundledRpkInfo.value.packageId.ifBlank { "com.aistudio.bandnav.mxbvkp" }

        when (prefs.deliveryMode) {
            DeliveryMode.AUTO_HYBRID -> {
                if (canPushVelaSpp) {
                    enqueueDirectSppNavPush(
                        PendingSppNav(
                            title = title,
                            body = body,
                            subTitle = navSubTitle,
                            authKey = prefs.xiaomiAuthKey,
                            targetMac = targetMac,
                            interconnectPackageId = targetPkgId,
                            interconnectJsonPayload = frame.compactVelaJson,
                            sendNotificationBanner = sendBannerOverSpp
                        )
                    )
                } else if (importantTurnBanner) {
                    val missing = when {
                        targetMac.isBlank() -> "chưa chọn đồng hồ (MAC)"
                        !velaInstaller.isValidAuthKey(prefs.xiaomiAuthKey) -> "chưa có AuthKey 32 ký tự"
                        else -> "chế độ chỉ dùng cầu nối Mi Fitness"
                    }
                    appendLog("Vela NAV", "Chưa đẩy trực tiếp SPP ($missing) — hãy vào tab Kết nối để kết nối đồng hồ", false)
                }
                if (connectionState.value is BleConnectionState.Connected) {
                    bleSent = bleManager.sendDirectNavigationAlert(title, body, shouldVibrateStrong)
                }
                if (importantTurnBanner) {
                    mirrorSent = mirrorNotifier.postMirrorNavigationNotification(title, body)
                    if (mirrorSent) {
                        appendLog("Mi Fitness Bridge", "Đã phát: $title — $body", true)
                    } else if (!bleSent && !canPushVelaSpp) {
                        appendLog("Cầu nối", "Cần bật quyền thông báo hoặc nạp AuthKey Mi Fitness để truyền chỉ dẫn", false)
                    }
                }
            }

            DeliveryMode.BLE_DIRECT_ONLY -> {
                if (canPushVelaSpp) {
                    enqueueDirectSppNavPush(
                        PendingSppNav(
                            title = title,
                            body = body,
                            subTitle = navSubTitle,
                            authKey = prefs.xiaomiAuthKey,
                            targetMac = targetMac,
                            interconnectPackageId = targetPkgId,
                            interconnectJsonPayload = frame.compactVelaJson,
                            sendNotificationBanner = sendBannerOverSpp
                        )
                    )
                }
                if (connectionState.value is BleConnectionState.Connected) {
                    bleSent = bleManager.sendDirectNavigationAlert(title, body, shouldVibrateStrong)
                    if (!bleSent && !canPushVelaSpp) {
                        appendLog("BLE GATT", "Vòng tay không mở đặc tính ANS 0x2A46 — hãy nạp AuthKey Mi Fitness hoặc dùng chế độ Tự động", false)
                    }
                } else if (!canPushVelaSpp) {
                    appendLog("BLE GATT", "Chưa kết nối Mi Band 11 qua BLE/SPP", false)
                }
            }

            DeliveryMode.MI_FITNESS_MIRROR -> {
                if (importantTurnBanner) {
                    mirrorSent = mirrorNotifier.postMirrorNavigationNotification(title, body)
                    appendLog(
                        "Mi Fitness Bridge",
                        if (mirrorSent) "Đã gửi tới Mi Fitness: $title" else "Thiếu quyền POST_NOTIFICATIONS",
                        mirrorSent
                    )
                }
            }
        }

        if (prefs.foregroundBridgeEnabled) {
            NavigationBridgeService.updateIfRunning(appContext, "$title • $body")
        }
    }

    private fun enqueueDirectSppNavPush(item: PendingSppNav) {
        pendingSppNav.set(item)
        if (!sppNavWorkerRunning.compareAndSet(false, true)) return
        scope.launch(Dispatchers.IO) {
            try {
                while (true) {
                    val next = pendingSppNav.getAndSet(null) ?: break
                    velaInstaller.sendDirectNavigationOverSpp(
                        title = next.title,
                        body = next.body,
                        subTitle = next.subTitle,
                        authKeyHex = next.authKey,
                        targetMacAddress = next.targetMac,
                        interconnectPackageId = next.interconnectPackageId,
                        interconnectJsonPayload = next.interconnectJsonPayload,
                        sendNotificationBanner = next.sendNotificationBanner
                    )
                }
            } finally {
                sppNavWorkerRunning.set(false)
                if (pendingSppNav.get() != null) {
                    pendingSppNav.getAndSet(null)?.let { enqueueDirectSppNavPush(it) }
                }
            }
        }
    }

    fun connectToDevice(device: BleDeviceItem) {
        val prefs = preferences.value
        scope.launch {
            preferencesRepository.saveLastDevice(device.name, device.address)
            if (device.isHonorLikely && prefs.watchDeviceType != WatchDeviceType.HONOR_CHOICE_WATCH) {
                preferencesRepository.setWatchDeviceType(WatchDeviceType.HONOR_CHOICE_WATCH)
                velaInstaller.closeNavigationSession()
            } else if (device.isXiaomiLikely && prefs.watchDeviceType != WatchDeviceType.XIAOMI_BAND_11) {
                preferencesRepository.setWatchDeviceType(WatchDeviceType.XIAOMI_BAND_11)
            }
        }
        val initiated = bleManager.connect(
            address = device.address,
            displayName = device.name,
            autoReconnect = prefs.autoReconnect
        )
        if (initiated && prefs.foregroundBridgeEnabled) {
            NavigationBridgeService.start(appContext, "Đang kết nối ${device.name}…")
        }
    }

    fun connectViaMiFitnessBridge(deviceName: String, address: String) {
        val prefs = preferences.value
        val companionName = if (prefs.watchDeviceType == WatchDeviceType.HONOR_CHOICE_WATCH ||
            bleManager.detectWatchBrand(deviceName, emptyList()) == com.example.model.WatchBrand.HONOR
        ) {
            "HONOR Health"
        } else {
            "Mi Fitness"
        }
        connectViaCompanionBridge(deviceName, address, companionName)
    }

    fun connectViaCompanionBridge(
        deviceName: String,
        address: String,
        companionAppName: String
    ) {
        val prefs = preferences.value
        val resolvedName = deviceName.ifBlank {
            if (companionAppName == "HONOR Health") "Honor Choice Watch" else "Xiaomi Smart Band 11"
        }
        val resolvedAddr = address.ifBlank {
            if (companionAppName == "HONOR Health") "HONOR_HEALTH_BRIDGE" else "MI_FITNESS_BRIDGE"
        }
        bleManager.activateCompanionBridge(resolvedAddr, resolvedName, companionAppName)
        scope.launch {
            preferencesRepository.saveLastDevice(resolvedName, resolvedAddr)
            if (companionAppName == "HONOR Health") {
                preferencesRepository.setWatchDeviceType(WatchDeviceType.HONOR_CHOICE_WATCH)
                velaInstaller.closeNavigationSession()
            }
            if (prefs.deliveryMode == DeliveryMode.BLE_DIRECT_ONLY) {
                preferencesRepository.setDeliveryMode(DeliveryMode.AUTO_HYBRID)
            }
        }
        if (prefs.foregroundBridgeEnabled) {
            NavigationBridgeService.start(appContext, "Cầu nối $companionAppName → $resolvedName")
        }
    }

    fun disconnectDevice() {
        pendingSppNav.set(null)
        velaInstaller.closeNavigationSession()
        bleManager.disconnect()
        NavigationBridgeService.stop(appContext)
    }

    fun appendLog(channel: String, summary: String, success: Boolean) {
        val entry = SyncLogEntry(
            id = logIdGen.getAndIncrement(),
            timestampFormatted = timeFormat.format(Date()),
            channel = channel,
            summary = summary,
            success = success
        )
        _syncLogs.value = (listOf(entry) + _syncLogs.value).take(40)
    }

    suspend fun installBundledRpk(authKeyHex: String) {
        velaInstaller.installBundledRpkOverBle(
            authKeyHex = authKeyHex,
            targetMacAddress = preferences.value.lastDeviceAddress
        )
    }

    suspend fun installCustomRpk(uri: Uri, authKeyHex: String) {
        velaInstaller.installCustomRpkUri(
            sourceUri = uri,
            authKeyHex = authKeyHex,
            targetMacAddress = preferences.value.lastDeviceAddress
        )
    }

    suspend fun exportBundledRpk(uri: Uri): Boolean {
        return velaInstaller.exportBundledRpkToUri(uri)
    }

    suspend fun refreshInstalledWatchApps(authKeyHex: String) {
        velaInstaller.refreshInstalledWatchApps(
            authKeyHex = authKeyHex,
            targetMacAddress = preferences.value.lastDeviceAddress
        )
    }

    suspend fun deleteInstalledWatchApp(app: XiaomiVelaProto.RpkInstalledApp, authKeyHex: String) {
        velaInstaller.deleteWatchApp(
            app = app,
            authKeyHex = authKeyHex,
            targetMacAddress = preferences.value.lastDeviceAddress
        )
    }

    fun resetRpkInstallState() {
        velaInstaller.resetState()
    }

    fun clearLogs() {
        repoClearLogsInternal()
    }

    private fun repoClearLogsInternal() {
        _syncLogs.value = emptyList()
    }
}
