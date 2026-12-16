package com.example.data

import android.content.Context
import android.net.Uri
import com.example.ble.BandMapFrameRenderer
import com.example.ble.BundledRpkInfo
import com.example.ble.MiBandBleManager
import com.example.ble.RenderedBandFrame
import com.example.ble.RpkInstallState
import com.example.ble.VelaQuickAppInstaller
import com.example.model.BandNavPreferences
import com.example.model.BleConnectionState
import com.example.model.BleDeviceItem
import com.example.model.DeliveryMode
import com.example.model.ManeuverType
import com.example.model.NavigationStep
import com.example.model.SyncLogEntry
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
import java.util.concurrent.atomic.AtomicLong

class BandNavRepository(private val appContext: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val logIdGen = AtomicLong(1L)
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    val preferencesRepository = PreferencesRepository(appContext)
    val mirrorNotifier = BandMirrorNotifier(appContext)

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
    val bundledRpkInfo: BundledRpkInfo = velaInstaller.inspectBundledRpk()

    val connectionState: StateFlow<BleConnectionState> = bleManager.connectionState
    val lastBleError: StateFlow<String?> = bleManager.lastConnectionError
    val scannedDevices: StateFlow<List<BleDeviceItem>> = bleManager.scannedDevices
    val bondedDevices: StateFlow<List<BleDeviceItem>> = bleManager.bondedDevices
    val isScanning: StateFlow<Boolean> = bleManager.isScanning

    private val _currentNavigation = MutableStateFlow(NavigationStep(isActive = false))
    val currentNavigation: StateFlow<NavigationStep> = _currentNavigation.asStateFlow()

    private val _listenerConnected = MutableStateFlow(false)
    val listenerConnected: StateFlow<Boolean> = _listenerConnected.asStateFlow()

    private val _latestRenderedFrame = MutableStateFlow<RenderedBandFrame?>(null)
    val latestRenderedFrame: StateFlow<RenderedBandFrame?> = _latestRenderedFrame.asStateFlow()

    private var lastForwardedKey: String = ""
    private var lastForwardedTimeMs: Long = 0L

    fun setListenerServiceBound(bound: Boolean) {
        _listenerConnected.value = bound
        if (bound) {
            appendLog("Maps Listener", "Dịch vụ đọc thông báo Google Maps đã sẵn sàng", true)
        }
    }

    fun onGoogleMapsNavigationUpdate(step: NavigationStep) {
        _currentNavigation.value = step

        val prefs = preferences.value
        val dedupKey = "${step.maneuver.name}|${step.distanceText}|${step.instruction}"
        val now = System.currentTimeMillis()
        // Throttle identical updates within 4 seconds so the Mi Band 11 doesn't buzz repeatedly
        if (!step.isTestPayload && dedupKey == lastForwardedKey && (now - lastForwardedTimeMs) < 4000L) {
            return
        }
        lastForwardedKey = dedupKey
        lastForwardedTimeMs = now

        dispatchStepToBand(step, prefs)
    }

    fun onGoogleMapsNavigationEnded() {
        val current = _currentNavigation.value
        if (current.isActive && !current.isTestPayload) {
            _currentNavigation.value = NavigationStep(isActive = false)
            mirrorNotifier.clearMirrorNotification()
            lastForwardedKey = ""
            appendLog("Google Maps", "Đã kết thúc phiên dẫn đường", true)
        }
    }

    fun sendTestNavigationStep() {
        val sampleSteps = listOf(
            NavigationStep(
                maneuver = ManeuverType.RIGHT,
                distanceText = "120 m",
                distanceMeters = 120,
                instruction = "Rẽ phải vào đường Lê Lợi",
                roadName = "Lê Lợi",
                etaText = "8 phút",
                remainingDistance = "2,4 km",
                isActive = true,
                isTestPayload = true
            ),
            NavigationStep(
                maneuver = ManeuverType.LEFT,
                distanceText = "80 m",
                distanceMeters = 80,
                instruction = "Rẽ trái vào Nguyễn Huệ",
                roadName = "Nguyễn Huệ",
                etaText = "5 phút",
                remainingDistance = "1,1 km",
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
                isActive = true,
                isTestPayload = true
            ),
            NavigationStep(
                maneuver = ManeuverType.STRAIGHT,
                distanceText = "450 m",
                distanceMeters = 450,
                instruction = "Tiếp tục đi thẳng trên Hai Bà Trưng",
                roadName = "Hai Bà Trưng",
                etaText = "6 phút",
                remainingDistance = "1,8 km",
                isActive = true,
                isTestPayload = true
            )
        )
        val nextIndex = ((_syncLogs.value.size) % sampleSteps.size)
        val step = sampleSteps[nextIndex]
        _currentNavigation.value = step
        dispatchStepToBand(step, preferences.value)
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

    private fun dispatchStepToBand(step: NavigationStep, prefs: BandNavPreferences) {
        val (title, body) = MapsNotificationParser.formatForBand(
            step = step,
            stripDiacritics = prefs.stripDiacritics
        )

        // Render live bitmap frame for Vela QuickApp (.rpk) display
        val frame = BandMapFrameRenderer.renderFrame(
            step = step,
            config = prefs.interfaceConfig,
            profile = prefs.bandScreenProfile,
            stripDiacritics = prefs.stripDiacritics
        )
        _latestRenderedFrame.value = frame

        val vibThreshold = prefs.interfaceConfig.vibrationDistance.thresholdMeters
        val shouldVibrateStrong = prefs.vibrateOnTurn &&
            vibThreshold > 0 &&
            (step.distanceMeters == null || step.distanceMeters <= vibThreshold)

        var bleSent = false
        var mirrorSent = false

        when (prefs.deliveryMode) {
            DeliveryMode.AUTO_HYBRID -> {
                if (connectionState.value is BleConnectionState.Connected) {
                    bleSent = bleManager.sendDirectNavigationAlert(title, body, shouldVibrateStrong)
                }
                mirrorSent = mirrorNotifier.postMirrorNavigationNotification(title, body)
                if (mirrorSent) {
                    appendLog("Mi Fitness Bridge", "Đã phát: $title — $body", true)
                } else if (!bleSent) {
                    appendLog("Cầu nối", "Cần bật quyền thông báo hoặc kết nối BLE để truyền chỉ dẫn", false)
                }
            }

            DeliveryMode.BLE_DIRECT_ONLY -> {
                if (connectionState.value is BleConnectionState.Connected) {
                    bleSent = bleManager.sendDirectNavigationAlert(title, body, shouldVibrateStrong)
                    if (!bleSent) {
                        appendLog("BLE GATT", "Vòng tay không mở đặc tính ANS 0x2A46 — hãy thử chế độ Tự động", false)
                    }
                } else {
                    appendLog("BLE GATT", "Chưa kết nối Mi Band 11 qua BLE", false)
                }
            }

            DeliveryMode.MI_FITNESS_MIRROR -> {
                mirrorSent = mirrorNotifier.postMirrorNavigationNotification(title, body)
                appendLog(
                    "Mi Fitness Bridge",
                    if (mirrorSent) "Đã gửi tới Mi Fitness: $title" else "Thiếu quyền POST_NOTIFICATIONS",
                    mirrorSent
                )
            }
        }

        if (prefs.foregroundBridgeEnabled) {
            NavigationBridgeService.updateIfRunning(appContext, "$title • $body")
        }
    }

    fun connectToDevice(device: BleDeviceItem) {
        val prefs = preferences.value
        val initiated = bleManager.connect(
            address = device.address,
            displayName = device.name,
            autoReconnect = prefs.autoReconnect
        )
        if (initiated) {
            scope.launch {
                preferencesRepository.saveLastDevice(device.name, device.address)
            }
            if (prefs.foregroundBridgeEnabled) {
                NavigationBridgeService.start(appContext, "Đang kết nối ${device.name}…")
            }
        }
    }

    fun connectViaMiFitnessBridge(deviceName: String, address: String) {
        val prefs = preferences.value
        bleManager.activateCompanionBridge(address, deviceName)
        scope.launch {
            preferencesRepository.saveLastDevice(deviceName, address)
            if (prefs.deliveryMode == DeliveryMode.BLE_DIRECT_ONLY) {
                preferencesRepository.setDeliveryMode(DeliveryMode.AUTO_HYBRID)
            }
        }
        if (prefs.foregroundBridgeEnabled) {
            NavigationBridgeService.start(appContext, "Cầu nối Mi Fitness → $deviceName")
        }
    }

    fun disconnectDevice() {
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
        velaInstaller.installBundledRpkOverBle(authKeyHex)
    }

    suspend fun exportBundledRpk(uri: Uri): Boolean {
        return velaInstaller.exportBundledRpkToUri(uri)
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
