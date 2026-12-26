package com.example.ble

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import com.example.model.BleConnectionState
import com.example.model.BleDeviceItem
import com.example.model.WatchBrand
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.UUID

class MiBandBleManager(
    private val context: Context,
    private val onLog: (channel: String, summary: String, success: Boolean) -> Unit
) {
    companion object {
        // Standard BLE GATT Services & Characteristics supported by Xiaomi / Mi Band series
        val SERVICE_BATTERY: UUID = UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb")
        val CHAR_BATTERY_LEVEL: UUID = UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb")

        val SERVICE_DEVICE_INFO: UUID = UUID.fromString("0000180a-0000-1000-8000-00805f9b34fb")
        val CHAR_FIRMWARE_REV: UUID = UUID.fromString("00002a26-0000-1000-8000-00805f9b34fb")

        val SERVICE_IMMEDIATE_ALERT: UUID = UUID.fromString("00001802-0000-1000-8000-00805f9b34fb")
        val CHAR_ALERT_LEVEL: UUID = UUID.fromString("00002a06-0000-1000-8000-00805f9b34fb")

        val SERVICE_ALERT_NOTIFICATION: UUID = UUID.fromString("00001811-0000-1000-8000-00805f9b34fb")
        val CHAR_NEW_ALERT: UUID = UUID.fromString("00002a46-0000-1000-8000-00805f9b34fb")

        // Xiaomi / Huami proprietary wearable service UUIDs
        val SERVICE_XIAOMI_FEE0: UUID = UUID.fromString("0000fee0-0000-1000-8000-00805f9b34fb")
        val SERVICE_XIAOMI_FEE1: UUID = UUID.fromString("0000fee1-0000-1000-8000-00805f9b34fb")
        val SERVICE_XIAOMI_FE95: UUID = UUID.fromString("0000fe95-0000-1000-8000-00805f9b34fb")
        val SERVICE_XIAOMI_FDAB: UUID = UUID.fromString("0000fdab-0000-1000-8000-00805f9b34fb")
        // Honor / Honor Choice Watch common BLE service UUIDs
        val SERVICE_HONOR_FE86: UUID = UUID.fromString("0000fe86-0000-1000-8000-00805f9b34fb")
        val SERVICE_HONOR_FEEA: UUID = UUID.fromString("0000feea-0000-1000-8000-00805f9b34fb")
        val SERVICE_HONOR_3802: UUID = UUID.fromString("00003802-0000-1000-8000-00805f9b34fb")
        val CHAR_XIAOMI_ALERT_FALLBACK: UUID = UUID.fromString("00000003-0000-3512-2118-0009af100700")
        val CHAR_XIAOMI_AUTH: UUID = UUID.fromString("00000009-0000-3512-2118-0009af100700")
        val SERVICE_XIAOMI_OTA: UUID = UUID.fromString("00001530-0000-3512-2118-0009af100700")
        val CHAR_XIAOMI_OTA_CTRL: UUID = UUID.fromString("00001531-0000-3512-2118-0009af100700")
        val CHAR_XIAOMI_OTA_DATA: UUID = UUID.fromString("00001532-0000-3512-2118-0009af100700")

        // Xiaomi Vela / HyperOS (Mi Band 8/9/10/11) Wear Protobuf & Mass-Data characteristics (under 0xFE95 ONLY)
        val CHAR_VELA_AUTH_STD: UUID = UUID.fromString("00000019-0000-1000-8000-00805f9b34fb")
        val CHAR_VELA_AUTH_ALT: UUID = UUID.fromString("00000010-0000-1000-8000-00805f9b34fb")
        val CHAR_VELA_CMD_WRITE: UUID = UUID.fromString("00000051-0000-1000-8000-00805f9b34fb")
        val CHAR_VELA_DATA_WRITE: UUID = UUID.fromString("00000053-0000-1000-8000-00805f9b34fb")
        val CHAR_VELA_V2_WRITE: UUID = UUID.fromString("0000005e-0000-1000-8000-00805f9b34fb")
        val CHAR_VELA_V2_DATA: UUID = UUID.fromString("0000005f-0000-1000-8000-00805f9b34fb")

        private const val SCAN_TIMEOUT_MS = 15_000L
        private const val CONNECT_TIMEOUT_MS = 7_000L
        private const val RSSI_POLL_INTERVAL_MS = 6_000L
    }

    data class VelaBleChannel(
        val protocolName: String,
        val authServiceUuid: UUID,
        val authCharUuid: UUID,
        val ctrlServiceUuid: UUID,
        val ctrlCharUuid: UUID,
        val dataServiceUuid: UUID,
        val dataCharUuid: UUID
    )

    private val bluetoothManager: BluetoothManager? =
        context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val bluetoothAdapter: BluetoothAdapter?
        get() = bluetoothManager?.adapter

    private val mainHandler = Handler(Looper.getMainLooper())
    private var activeGatt: BluetoothGatt? = null
    private var newAlertChar: BluetoothGattCharacteristic? = null
    private var immediateAlertChar: BluetoothGattCharacteristic? = null
    private var batteryChar: BluetoothGattCharacteristic? = null
    private var firmwareChar: BluetoothGattCharacteristic? = null
    private var connectedDeviceName: String = ""
    private var connectedDeviceAddress: String = ""
    private var connectAttemptIndex: Int = 0
    private var pendingConnectRunnable: Runnable? = null
    private var connectTimeoutRunnable: Runnable? = null
    @Volatile
    private var pausedForSpp: Boolean = false
    private var suspendedDeviceForSpp: Pair<String, String>? = null

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _scannedDevices = MutableStateFlow<List<BleDeviceItem>>(emptyList())
    val scannedDevices: StateFlow<List<BleDeviceItem>> = _scannedDevices.asStateFlow()

    private val _bondedDevices = MutableStateFlow<List<BleDeviceItem>>(emptyList())
    val bondedDevices: StateFlow<List<BleDeviceItem>> = _bondedDevices.asStateFlow()

    private val _connectionState = MutableStateFlow<BleConnectionState>(BleConnectionState.Disconnected)
    val connectionState: StateFlow<BleConnectionState> = _connectionState.asStateFlow()

    private val _lastConnectionError = MutableStateFlow<String?>(null)
    val lastConnectionError: StateFlow<String?> = _lastConnectionError.asStateFlow()

    private val discoveredMap = LinkedHashMap<String, BleDeviceItem>()

    private val stopScanRunnable = Runnable { stopScan() }
    private val rssiPollRunnable = object : Runnable {
        @SuppressLint("MissingPermission")
        override fun run() {
            val gatt = activeGatt
            if (gatt != null && hasConnectPermission()) {
                try {
                    gatt.readRemoteRssi()
                } catch (_: SecurityException) {
                    // Ignored
                }
                mainHandler.postDelayed(this, RSSI_POLL_INTERVAL_MS)
            }
        }
    }

    fun isBluetoothAvailable(): Boolean = bluetoothAdapter != null

    fun isBluetoothEnabled(): Boolean = bluetoothAdapter?.isEnabled == true

    fun hasScanPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_SCAN
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun hasConnectPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    @SuppressLint("MissingPermission")
    fun refreshBondedDevices() {
        val adapter = bluetoothAdapter ?: return
        if (!hasConnectPermission() || !adapter.isEnabled) {
            _bondedDevices.value = emptyList()
            return
        }
        try {
            val combined = LinkedHashMap<String, BleDeviceItem>()

            // 1. Include BLE devices already connected at the OS GATT layer (e.g., Mi Band 11 via Mi Fitness)
            val osConnected = try {
                bluetoothManager?.getConnectedDevices(BluetoothProfile.GATT).orEmpty()
            } catch (_: Exception) {
                emptyList()
            }
            osConnected.forEach { device ->
                val address = device.address ?: return@forEach
                val name = device.name?.takeIf { it.isNotBlank() } ?: "Thiết bị BLE ($address)"
                val brand = detectWatchBrand(name, emptyList())
                combined[address] = BleDeviceItem(
                    name = name,
                    address = address,
                    rssi = -40,
                    isXiaomiLikely = brand == WatchBrand.XIAOMI,
                    isBonded = true,
                    watchBrand = brand
                )
            }

            // 2. Include paired/bonded system Bluetooth devices
            adapter.bondedDevices.orEmpty().forEach { device ->
                val address = device.address ?: return@forEach
                if (combined.containsKey(address)) return@forEach
                val name = device.name?.takeIf { it.isNotBlank() } ?: "Thiết bị Bluetooth"
                val brand = detectWatchBrand(name, emptyList())
                combined[address] = BleDeviceItem(
                    name = name,
                    address = address,
                    rssi = 0,
                    isXiaomiLikely = brand == WatchBrand.XIAOMI,
                    isBonded = true,
                    watchBrand = brand
                )
            }

            _bondedDevices.value = combined.values.sortedWith(
                compareByDescending<BleDeviceItem> { it.isSupportedWatchLikely }
                    .thenByDescending { it.rssi != 0 }
                    .thenBy { it.name }
            )
        } catch (_: SecurityException) {
            _bondedDevices.value = emptyList()
        }
    }

    @SuppressLint("MissingPermission")
    fun startScan(): Boolean {
        val adapter = bluetoothAdapter
        if (adapter == null || !adapter.isEnabled) {
            onLog("BLE", "Bluetooth đang tắt hoặc không khả dụng", false)
            return false
        }
        if (!hasScanPermission() || !hasConnectPermission()) {
            onLog("BLE", "Chưa có quyền quét Bluetooth BLE", false)
            return false
        }
        val scanner = adapter.bluetoothLeScanner
        if (scanner == null) {
            onLog("BLE", "Không thể khởi động bộ quét BLE", false)
            return false
        }

        stopScan()
        refreshBondedDevices()
        discoveredMap.clear()
        _scannedDevices.value = emptyList()

        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        return try {
            scanner.startScan(null, settings, scanCallback)
            _isScanning.value = true
            mainHandler.removeCallbacks(stopScanRunnable)
            mainHandler.postDelayed(stopScanRunnable, SCAN_TIMEOUT_MS)
            onLog("BLE", "Đang quét Mi Band 11 & Honor Choice Watch gần đây…", true)
            true
        } catch (e: SecurityException) {
            _isScanning.value = false
            onLog("BLE", "Lỗi quyền khi quét BLE: ${e.message}", false)
            false
        } catch (e: Exception) {
            _isScanning.value = false
            onLog("BLE", "Không thể bắt đầu quét BLE: ${e.message}", false)
            false
        }
    }

    @SuppressLint("MissingPermission")
    fun stopScan() {
        mainHandler.removeCallbacks(stopScanRunnable)
        if (!_isScanning.value) return
        _isScanning.value = false
        try {
            if (hasScanPermission() && isBluetoothEnabled()) {
                bluetoothAdapter?.bluetoothLeScanner?.stopScan(scanCallback)
            }
        } catch (_: Exception) {
            // Safe cleanup
        }
    }

    private val scanCallback = object : ScanCallback() {
        @SuppressLint("MissingPermission")
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val device = result.device ?: return
            val address = device.address ?: return
            val advName = result.scanRecord?.deviceName
            val deviceName = if (hasConnectPermission()) {
                advName?.takeIf { it.isNotBlank() }
                    ?: device.name?.takeIf { it.isNotBlank() }
                    ?: "Thiết bị BLE (${address.takeLast(5)})"
            } else {
                advName?.takeIf { it.isNotBlank() } ?: "Thiết bị BLE"
            }

            val serviceUuids = result.scanRecord?.serviceUuids?.map { it.uuid }.orEmpty()
            val brand = detectWatchBrand(deviceName, serviceUuids)
            val isBonded = try {
                hasConnectPermission() && device.bondState == BluetoothDevice.BOND_BONDED
            } catch (_: SecurityException) {
                false
            }

            val item = BleDeviceItem(
                name = deviceName,
                address = address,
                rssi = result.rssi,
                isXiaomiLikely = brand == WatchBrand.XIAOMI,
                isBonded = isBonded,
                lastSeenMs = System.currentTimeMillis(),
                watchBrand = brand
            )
            discoveredMap[address] = item
            _scannedDevices.value = discoveredMap.values
                .sortedWith(compareByDescending<BleDeviceItem> { it.isSupportedWatchLikely }.thenByDescending { it.rssi })
        }

        override fun onScanFailed(errorCode: Int) {
            _isScanning.value = false
            onLog("BLE", "Quét BLE thất bại (mã $errorCode)", false)
        }
    }

    fun detectWatchBrand(name: String, serviceUuids: List<UUID>): WatchBrand {
        val lower = name.lowercase(Locale.ROOT)
        // Always exclude headphones, earbuds, speakers, and TVs (including Honor Choice Earbuds)
        val audioAndNonWatchExclusions = listOf(
            "sound", "speaker", "buds", "airdots", "earbuds", "earphone",
            "headphone", "headset", "tv", "soundbar", "boom", "pod", "pencil", "keyboard", "mouse"
        )
        if (audioAndNonWatchExclusions.any { lower.contains(it) }) return WatchBrand.OTHER

        val honorHints = listOf(
            "honor choice watch", "honor choice", "choice watch",
            "honor watch", "honor band", "honor-watch", "honor_watch",
            "hihonor watch", "bot-b", "bot-", "mns-b", "haylou watch"
        )
        if (honorHints.any { lower.contains(it) }) return WatchBrand.HONOR
        if (lower.contains("honor") && (lower.contains("watch") || lower.contains("band") || lower.contains("choice"))) {
            return WatchBrand.HONOR
        }
        if (serviceUuids.any {
                it == SERVICE_HONOR_FE86 || it == SERVICE_HONOR_FEEA || it == SERVICE_HONOR_3802
            }
        ) {
            return WatchBrand.HONOR
        }

        val otherBrandExclusions = listOf("huawei", "galaxy", "garmin", "fitbit", "apple", "oppo", "coros")
        if (otherBrandExclusions.any { lower.contains(it) }) return WatchBrand.OTHER

        val xiaomiHints = listOf(
            "xiaomi smart band", "mi smart band", "mi band", "miband",
            "redmi band", "xiaomi watch", "redmi watch", "amazfit",
            "smart band 11", "smart band 10", "smart band 9", "smart band 8"
        )
        if (xiaomiHints.any { lower.contains(it) }) return WatchBrand.XIAOMI
        if (serviceUuids.any { it == SERVICE_XIAOMI_FEE0 || it == SERVICE_XIAOMI_FE95 }) return WatchBrand.XIAOMI
        return WatchBrand.OTHER
    }

    @SuppressLint("MissingPermission")
    fun connect(address: String, displayName: String, autoReconnect: Boolean): Boolean {
        val adapter = bluetoothAdapter
        if (adapter == null || !adapter.isEnabled) {
            val msg = "Hãy bật Bluetooth trước khi kết nối"
            _lastConnectionError.value = msg
            onLog("BLE", msg, false)
            return false
        }
        if (!hasConnectPermission()) {
            val msg = "Chưa cấp quyền BLUETOOTH_CONNECT"
            _lastConnectionError.value = msg
            onLog("BLE", msg, false)
            return false
        }

        stopScan()
        disconnectInternal(logEvent = false)

        _lastConnectionError.value = null
        connectedDeviceName = displayName
        connectedDeviceAddress = address
        connectAttemptIndex = 0
        _connectionState.value = BleConnectionState.Connecting(displayName, address)
        onLog("BLE", "Đang kết nối trực tiếp GATT tới $displayName ($address)…", true)

        // Delay 150ms after stopScan/close so Android BLE stack avoids GATT 133 race
        val startRunnable = Runnable {
            openGattAttempt(
                address = address,
                displayName = displayName,
                useAutoConnect = false
            )
        }
        pendingConnectRunnable = startRunnable
        mainHandler.postDelayed(startRunnable, 150L)
        return true
    }

    @SuppressLint("MissingPermission")
    private fun openGattAttempt(address: String, displayName: String, useAutoConnect: Boolean) {
        val adapter = bluetoothAdapter ?: return
        if (!hasConnectPermission() || !adapter.isEnabled) return

        cancelConnectTimers()
        try {
            activeGatt?.disconnect()
            activeGatt?.close()
        } catch (_: Exception) {
            // Safe close
        }
        activeGatt = null

        try {
            val remoteDevice = adapter.getRemoteDevice(address)
            val deviceType = try {
                remoteDevice.type
            } catch (_: SecurityException) {
                BluetoothDevice.DEVICE_TYPE_UNKNOWN
            }
            val transport = if (!useAutoConnect && deviceType != BluetoothDevice.DEVICE_TYPE_LE) {
                BluetoothDevice.TRANSPORT_AUTO
            } else {
                BluetoothDevice.TRANSPORT_LE
            }

            activeGatt = remoteDevice.connectGatt(
                context,
                useAutoConnect,
                gattCallback,
                transport
            )

            if (activeGatt == null) {
                handleConnectFailure(address, displayName, statusCode = -1, timedOut = false)
                return
            }

            val watchdog = Runnable {
                if (_connectionState.value is BleConnectionState.Connecting) {
                    handleConnectFailure(address, displayName, statusCode = 8, timedOut = true)
                }
            }
            connectTimeoutRunnable = watchdog
            mainHandler.postDelayed(watchdog, CONNECT_TIMEOUT_MS)
        } catch (e: Exception) {
            _connectionState.value = BleConnectionState.Disconnected
            val msg = "Kết nối thất bại: ${e.message ?: "Lỗi BLE"}"
            _lastConnectionError.value = msg
            onLog("BLE", msg, false)
        }
    }

    @SuppressLint("MissingPermission")
    fun activateCompanionBridge(
        address: String,
        displayName: String,
        companionAppName: String? = null
    ): Boolean {
        stopScan()
        disconnectInternal(logEvent = false)
        val adapter = bluetoothAdapter
        val isBonded = try {
            hasConnectPermission() && adapter?.bondedDevices?.any { it.address.equals(address, ignoreCase = true) } == true
        } catch (_: SecurityException) {
            false
        }
        val resolvedCompanion = companionAppName ?: if (detectWatchBrand(displayName, emptyList()) == WatchBrand.HONOR) {
            "HONOR Health"
        } else {
            "Mi Fitness"
        }
        _lastConnectionError.value = null
        connectedDeviceName = displayName
        connectedDeviceAddress = address
        _connectionState.value = BleConnectionState.CompanionBridge(
            deviceName = displayName,
            address = address,
            isBonded = isBonded,
            companionAppName = resolvedCompanion
        )
        onLog(
            "$resolvedCompanion Bridge",
            "Đã liên kết $displayName ($address) qua Cầu nối $resolvedCompanion — sẵn sàng đồng bộ Google Maps",
            true
        )
        return true
    }

    @SuppressLint("MissingPermission")
    private fun handleConnectFailure(
        address: String,
        displayName: String,
        statusCode: Int,
        timedOut: Boolean
    ) {
        cancelConnectTimers()
        try {
            if (hasConnectPermission()) {
                activeGatt?.disconnect()
                activeGatt?.close()
            }
        } catch (_: Exception) {
            // Safe cleanup
        }
        activeGatt = null

        // Retry once with autoConnect=true (helps on some Xiaomi HyperOS phones when direct paging collides with Mi Fitness)
        if (connectAttemptIndex == 0 && _connectionState.value is BleConnectionState.Connecting) {
            connectAttemptIndex = 1
            onLog(
                "BLE",
                "Thử lại kết nối GATT chế độ ghép nối nền với $displayName (lần 2)…",
                true
            )
            val retryRunnable = Runnable {
                openGattAttempt(
                    address = address,
                    displayName = displayName,
                    useAutoConnect = true
                )
            }
            pendingConnectRunnable = retryRunnable
            mainHandler.postDelayed(retryRunnable, 250L)
            return
        }

        _connectionState.value = BleConnectionState.Disconnected
        val isHonor = detectWatchBrand(displayName, emptyList()) == WatchBrand.HONOR
        val companionLabel = if (isHonor) "HONOR Health" else "Mi Fitness"
        val errorMsg = if (timedOut) {
            "$displayName đang được $companionLabel giữ kênh BLE mã hóa. Hãy nhấn \"Cầu nối $companionLabel\" để đồng bộ chỉ đường Google Maps ngay lập tức!"
        } else {
            "GATT trực tiếp bị từ chối (mã $statusCode) do $companionLabel đang giữ kết nối. Nhấn \"Cầu nối $companionLabel\" để đồng bộ chỉ đường sang $displayName."
        }
        _lastConnectionError.value = errorMsg
        onLog("BLE", errorMsg, false)
    }

    private fun cancelConnectTimers() {
        pendingConnectRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingConnectRunnable = null
        connectTimeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        connectTimeoutRunnable = null
    }

    fun disconnect() {
        pausedForSpp = false
        suspendedDeviceForSpp = null
        disconnectInternal(logEvent = true)
    }

    /**
     * Cleanly suspends BLE scanning, RSSI polling, and any active BluetoothGatt link before
     * opening a Bluetooth Classic RFCOMM/SPP socket to the same Mi Band 11, preventing the
     * wearable radio from terminating the session with GATT status 19 / SPP Broken pipe.
     */
    @SuppressLint("MissingPermission")
    fun pauseBleForSpp(): Boolean {
        stopScan()
        cancelConnectTimers()
        mainHandler.removeCallbacks(rssiPollRunnable)

        val hadActiveGatt = activeGatt != null
        val currentState = _connectionState.value
        if (currentState is BleConnectionState.Connected) {
            suspendedDeviceForSpp = currentState.address to currentState.deviceName
        } else {
            suspendedDeviceForSpp = null
        }

        if (!hadActiveGatt) return false

        pausedForSpp = true
        newAlertChar = null
        immediateAlertChar = null
        batteryChar = null
        firmwareChar = null
        try {
            if (hasConnectPermission()) {
                activeGatt?.disconnect()
                activeGatt?.close()
            }
        } catch (_: Exception) {
            // Safe close
        }
        activeGatt = null
        onLog("BLE", "Tạm ngắt phiên BLE GATT để tránh xung đột với kênh RFCOMM/SPP", true)
        return true
    }

    fun resumeBleAfterSpp(autoReconnect: Boolean = true) {
        val previous = suspendedDeviceForSpp
        pausedForSpp = false
        suspendedDeviceForSpp = null
        if (previous != null && autoReconnect && _connectionState.value !is BleConnectionState.CompanionBridge) {
            val (addr, name) = previous
            mainHandler.postDelayed({
                if (!pausedForSpp && activeGatt == null) {
                    connect(address = addr, displayName = name, autoReconnect = true)
                }
            }, 600L)
        }
    }

    @SuppressLint("MissingPermission")
    private fun disconnectInternal(logEvent: Boolean) {
        cancelConnectTimers()
        mainHandler.removeCallbacks(rssiPollRunnable)
        val prevName = connectedDeviceName
        newAlertChar = null
        immediateAlertChar = null
        batteryChar = null
        firmwareChar = null
        try {
            if (hasConnectPermission()) {
                activeGatt?.disconnect()
                activeGatt?.close()
            }
        } catch (_: Exception) {
            // Safe close
        }
        activeGatt = null
        _connectionState.value = BleConnectionState.Disconnected
        if (logEvent && prevName.isNotBlank()) {
            onLog("BLE", "Đã ngắt kết nối $prevName", true)
        }
    }

    @SuppressLint("MissingPermission")
    fun sendDirectNavigationAlert(title: String, body: String, vibrateStrong: Boolean): Boolean {
        val gatt = activeGatt ?: return false
        if (!hasConnectPermission()) return false

        val alertChar = newAlertChar
        var wroteAlert = false

        if (alertChar != null) {
            val combinedText = "$title\n$body"
            val textBytes = combinedText.toByteArray(StandardCharsets.UTF_8)
            val truncated = if (textBytes.size > 110) textBytes.copyOf(110) else textBytes
            // BLE Alert Notification Service New Alert format: [CategoryID (0x05 = Simple Alert), AlertCount (0x01), UTF-8 payload]
            val packet = ByteArray(truncated.size + 2)
            packet[0] = 0x05
            packet[1] = 0x01
            System.arraycopy(truncated, 0, packet, 2, truncated.size)

            wroteAlert = writeCharacteristicBytes(gatt, alertChar, packet)
            if (wroteAlert) {
                onLog("BLE GATT", "Đã ghi Alert (0x2A46): $title", true)
            }
        }

        if (vibrateStrong) {
            sendVibrationAlert(highIntensity = true)
        } else if (!wroteAlert && immediateAlertChar != null) {
            // If band only exposes Immediate Alert without open ANS, still nudge wrist
            wroteAlert = sendVibrationAlert(highIntensity = false)
        }

        return wroteAlert
    }

    @SuppressLint("MissingPermission")
    fun sendVibrationAlert(highIntensity: Boolean): Boolean {
        val gatt = activeGatt ?: return false
        val char = immediateAlertChar ?: return false
        if (!hasConnectPermission()) return false

        val levelByte = if (highIntensity) byteArrayOf(0x02) else byteArrayOf(0x01)
        val success = writeCharacteristicBytes(gatt, char, levelByte)
        onLog(
            "BLE Rung",
            if (success) {
                if (highIntensity) "Đã kích hoạt rung mạnh trên đồng hồ" else "Đã kích hoạt rung nhẹ trên đồng hồ"
            } else {
                "Không thể ghi tín hiệu rung Immediate Alert"
            },
            success
        )
        return success
    }

    @SuppressLint("MissingPermission")
    fun hasXiaomiAuthCharacteristic(): Boolean {
        return findVelaTransferChannel() != null
    }

    @SuppressLint("MissingPermission")
    fun hasXiaomiOtaDataCharacteristic(): Boolean {
        return findVelaTransferChannel() != null
    }

    @SuppressLint("MissingPermission")
    fun findVelaTransferChannel(): VelaBleChannel? {
        val gatt = activeGatt ?: return null
        if (!hasConnectPermission()) return null

        // 1. Xiaomi Vela / HyperOS (Mi Band 8/9/10/11): Service 0xFE95 ONLY.
        // IMPORTANT: Never write to 0xFDAB — on Xiaomi Smart Band 11, 0xFDAB is Xiaomi's
        // Bluetooth Phone Unlock service and writing to it triggers "Cho phép vòng đeo tay mở khóa điện thoại?".
        val fe95 = gatt.getService(SERVICE_XIAOMI_FE95)
        if (fe95 != null) {
            val writableChars = fe95.characteristics.orEmpty().filter { ch ->
                val p = ch.properties
                (p and BluetoothGattCharacteristic.PROPERTY_WRITE != 0) ||
                    (p and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0)
            }
            val authChar = fe95.getCharacteristic(CHAR_VELA_V2_WRITE)
                ?: fe95.getCharacteristic(CHAR_VELA_AUTH_STD)
                ?: fe95.getCharacteristic(CHAR_VELA_AUTH_ALT)
                ?: fe95.getCharacteristic(CHAR_VELA_CMD_WRITE)
                ?: writableChars.firstOrNull()
            val cmdChar = fe95.getCharacteristic(CHAR_VELA_V2_WRITE)
                ?: fe95.getCharacteristic(CHAR_VELA_CMD_WRITE)
                ?: authChar
            val dataChar = fe95.getCharacteristic(CHAR_VELA_V2_DATA)
                ?: fe95.getCharacteristic(CHAR_VELA_DATA_WRITE)
                ?: writableChars.lastOrNull()
                ?: cmdChar

            if (authChar != null && cmdChar != null && dataChar != null) {
                return VelaBleChannel(
                    protocolName = "Xiaomi Vela (${shortUuid(fe95.uuid)})",
                    authServiceUuid = fe95.uuid,
                    authCharUuid = authChar.uuid,
                    ctrlServiceUuid = fe95.uuid,
                    ctrlCharUuid = cmdChar.uuid,
                    dataServiceUuid = dataChar.service.uuid,
                    dataCharUuid = dataChar.uuid
                )
            }
        }

        // 2. Legacy Huami / Zepp OS (Mi Band 4-7): 0xFEE1 + 0x1530
        val legacyAuth = gatt.getService(SERVICE_XIAOMI_FEE1)?.getCharacteristic(CHAR_XIAOMI_AUTH)
        val legacyCtrl = gatt.getService(SERVICE_XIAOMI_OTA)?.getCharacteristic(CHAR_XIAOMI_OTA_CTRL)
        val legacyData = gatt.getService(SERVICE_XIAOMI_OTA)?.getCharacteristic(CHAR_XIAOMI_OTA_DATA)
        if (legacyAuth != null && legacyCtrl != null && legacyData != null) {
            return VelaBleChannel(
                protocolName = "Huami OTA (FEE1/1530)",
                authServiceUuid = SERVICE_XIAOMI_FEE1,
                authCharUuid = CHAR_XIAOMI_AUTH,
                ctrlServiceUuid = SERVICE_XIAOMI_OTA,
                ctrlCharUuid = CHAR_XIAOMI_OTA_CTRL,
                dataServiceUuid = SERVICE_XIAOMI_OTA,
                dataCharUuid = CHAR_XIAOMI_OTA_DATA
            )
        }

        return null
    }

    @SuppressLint("MissingPermission")
    fun getDiscoveredGattSummary(): String {
        val gatt = activeGatt ?: return "chưa kết nối"
        if (!hasConnectPermission()) return "thiếu quyền BLE"
        val services = gatt.services.orEmpty()
        if (services.isEmpty()) return "0 dịch vụ"
        return services.joinToString(", ") { svc ->
            val shortSvc = shortUuid(svc.uuid)
            val writable = svc.characteristics.orEmpty().filter { ch ->
                val p = ch.properties
                (p and BluetoothGattCharacteristic.PROPERTY_WRITE != 0) ||
                    (p and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0)
            }.map { shortUuid(it.uuid) }
            if (writable.isNotEmpty()) "$shortSvc[W:${writable.joinToString("/")}]" else shortSvc
        }
    }

    private fun shortUuid(uuid: UUID): String {
        val s = uuid.toString().uppercase(Locale.ROOT)
        return if (s.endsWith("-0000-1000-8000-00805F9B34FB") && s.startsWith("0000")) {
            s.substring(4, 8)
        } else {
            s.take(8)
        }
    }

    @SuppressLint("MissingPermission")
    fun writeRawCharacteristic(serviceUuid: UUID, charUuid: UUID, payload: ByteArray): Boolean {
        val gatt = activeGatt ?: return false
        if (!hasConnectPermission()) return false
        val characteristic = gatt.getService(serviceUuid)?.getCharacteristic(charUuid) ?: return false
        return writeCharacteristicBytes(gatt, characteristic, payload)
    }

    @SuppressLint("MissingPermission")
    private fun writeCharacteristicBytes(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        payload: ByteArray
    ): Boolean {
        val props = characteristic.properties
        val writeType = if (props and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0) {
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        } else {
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        }
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                gatt.writeCharacteristic(characteristic, payload, writeType) == BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                characteristic.writeType = writeType
                @Suppress("DEPRECATION")
                characteristic.value = payload
                @Suppress("DEPRECATION")
                gatt.writeCharacteristic(characteristic)
            }
        } catch (_: Exception) {
            false
        }
    }

    private val gattCallback = object : BluetoothGattCallback() {
        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                cancelConnectTimers()
                _lastConnectionError.value = null
                _connectionState.value = BleConnectionState.Connected(
                    deviceName = connectedDeviceName,
                    address = connectedDeviceAddress
                )
                onLog("BLE", "Đã kết nối $connectedDeviceName — đang đọc dịch vụ GATT…", true)
                mainHandler.postDelayed({
                    try {
                        if (hasConnectPermission() && activeGatt == gatt) {
                            gatt.requestConnectionPriority(BluetoothGatt.CONNECTION_PRIORITY_HIGH)
                            gatt.discoverServices()
                            mainHandler.removeCallbacks(rssiPollRunnable)
                            mainHandler.postDelayed(rssiPollRunnable, 1500L)
                        }
                    } catch (_: SecurityException) {
                        // Ignored
                    }
                }, 250L)
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED || status != BluetoothGatt.GATT_SUCCESS) {
                mainHandler.removeCallbacks(rssiPollRunnable)
                newAlertChar = null
                immediateAlertChar = null
                batteryChar = null
                firmwareChar = null

                // If we failed while trying to connect, invoke smart retry / error reporting
                if (_connectionState.value is BleConnectionState.Connecting && activeGatt == gatt) {
                    mainHandler.post {
                        handleConnectFailure(
                            address = connectedDeviceAddress,
                            displayName = connectedDeviceName,
                            statusCode = status,
                            timedOut = false
                        )
                    }
                    return
                }

                cancelConnectTimers()
                if (!pausedForSpp) {
                    _connectionState.value = BleConnectionState.Disconnected
                    onLog("BLE", "Mất kết nối $connectedDeviceName (mã $status)", false)
                }
                try {
                    if (hasConnectPermission()) {
                        gatt.close()
                    }
                } catch (_: Exception) {
                    // Safe close
                }
                if (activeGatt == gatt) {
                    activeGatt = null
                }
            }
        }

        @SuppressLint("MissingPermission")
        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                onLog("BLE GATT", "Không thể đọc dịch vụ GATT (mã $status)", false)
                return
            }
            val services = gatt.services.orEmpty()
            batteryChar = gatt.getService(SERVICE_BATTERY)?.getCharacteristic(CHAR_BATTERY_LEVEL)
            firmwareChar = gatt.getService(SERVICE_DEVICE_INFO)?.getCharacteristic(CHAR_FIRMWARE_REV)
            immediateAlertChar = gatt.getService(SERVICE_IMMEDIATE_ALERT)?.getCharacteristic(CHAR_ALERT_LEVEL)
            newAlertChar = gatt.getService(SERVICE_ALERT_NOTIFICATION)?.getCharacteristic(CHAR_NEW_ALERT)
                ?: gatt.getService(SERVICE_XIAOMI_FEE0)?.getCharacteristic(CHAR_XIAOMI_ALERT_FALLBACK)

            val current = _connectionState.value
            if (current is BleConnectionState.Connected) {
                _connectionState.value = current.copy(
                    servicesCount = services.size,
                    hasAlertService = newAlertChar != null,
                    hasImmediateAlert = immediateAlertChar != null
                )
            }

            val gattSummary = getDiscoveredGattSummary()
            onLog(
                "BLE GATT",
                "Tìm thấy ${services.size} dịch vụ ($gattSummary)",
                true
            )

            // Read battery level first if exposed
            try {
                if (hasConnectPermission()) {
                    batteryChar?.let { gatt.readCharacteristic(it) }
                        ?: firmwareChar?.let { gatt.readCharacteristic(it) }
                }
            } catch (_: SecurityException) {
                // Ignored
            }
        }

        override fun onCharacteristicRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
            status: Int
        ) {
            handleCharacteristicValue(gatt, characteristic, value, status)
        }

        @Deprecated("Deprecated in API 33")
        override fun onCharacteristicRead(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int
        ) {
            @Suppress("DEPRECATION")
            val bytes = characteristic.value ?: return
            handleCharacteristicValue(gatt, characteristic, bytes, status)
        }

        @SuppressLint("MissingPermission")
        private fun handleCharacteristicValue(
            gatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
            status: Int
        ) {
            if (status != BluetoothGatt.GATT_SUCCESS || value.isEmpty()) return
            val current = _connectionState.value as? BleConnectionState.Connected ?: return

            when (characteristic.uuid) {
                CHAR_BATTERY_LEVEL -> {
                    val level = value[0].toInt() and 0xFF
                    _connectionState.value = current.copy(batteryPercent = level.coerceIn(0, 100))
                    // Chain firmware read
                    try {
                        if (hasConnectPermission()) {
                            firmwareChar?.let { gatt.readCharacteristic(it) }
                        }
                    } catch (_: SecurityException) {
                        // Ignored
                    }
                }

                CHAR_FIRMWARE_REV -> {
                    val fw = String(value, StandardCharsets.UTF_8).trim()
                    if (fw.isNotEmpty()) {
                        _connectionState.value = current.copy(firmwareVersion = fw)
                    }
                }
            }
        }

        override fun onReadRemoteRssi(gatt: BluetoothGatt, rssi: Int, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) {
                val current = _connectionState.value as? BleConnectionState.Connected ?: return
                _connectionState.value = current.copy(rssi = rssi)
            }
        }
    }
}
