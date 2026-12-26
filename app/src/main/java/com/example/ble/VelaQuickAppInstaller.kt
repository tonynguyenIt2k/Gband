package com.example.ble

import android.content.Context
import android.net.Uri
import com.example.model.BleConnectionState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

sealed interface RpkInstallState {
    data object Idle : RpkInstallState
    data class Authenticating(
        val stepLabel: String,
        val progress: Float = 0.15f
    ) : RpkInstallState

    data class Transferring(
        val sentBytes: Int,
        val totalBytes: Int
    ) : RpkInstallState {
        val progress: Float
            get() = if (totalBytes > 0) (sentBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
    }

    data class Completed(val message: String) : RpkInstallState
    data class NeedsCompanionFallback(val reason: String) : RpkInstallState
}

data class BundledRpkInfo(
    val fileName: String,
    val sizeBytes: Int,
    val available: Boolean,
    val versionName: String = "1.5.0",
    val versionCode: Int? = null,
    val packageId: String = "com.aistudio.bandnav.mxbvkp"
) {
    val isSingleBlockCompact: Boolean get() = sizeBytes in 1..12_288
}

sealed interface WatchAppsState {
    data object Idle : WatchAppsState
    data class Loading(
        val label: String,
        val cachedApps: List<XiaomiVelaProto.RpkInstalledApp> = emptyList(),
        val deletingPackageId: String? = null
    ) : WatchAppsState

    data class Loaded(
        val apps: List<XiaomiVelaProto.RpkInstalledApp>,
        val statusMessage: String? = null
    ) : WatchAppsState

    data class Error(
        val message: String,
        val cachedApps: List<XiaomiVelaProto.RpkInstalledApp> = emptyList()
    ) : WatchAppsState
}

/**
 * Handles loading the bundled Xiaomi Vela QuickApp (`bandnav11.rpk`), validating the user's
 * 32-hex-char Xiaomi AuthKey, running the BLE/SPP Auth + RPK transfer when the band responds,
 * and exporting `.rpk` via zero-permission SAF.
 */
class VelaQuickAppInstaller(
    private val context: Context,
    private val bleManager: MiBandBleManager,
    private val onLog: (channel: String, summary: String, success: Boolean) -> Unit
) {
    companion object {
        const val BUNDLED_RPK_ASSET = "bandnav11.rpk"
        private val AUTH_KEY_HEX_REGEX = Regex("^[0-9a-fA-F]{32}$")
    }

    private val _installState = MutableStateFlow<RpkInstallState>(RpkInstallState.Idle)
    val installState: StateFlow<RpkInstallState> = _installState.asStateFlow()

    private val _watchAppsState = MutableStateFlow<WatchAppsState>(WatchAppsState.Idle)
    val watchAppsState: StateFlow<WatchAppsState> = _watchAppsState.asStateFlow()

    fun isValidAuthKey(raw: String): Boolean {
        val cleaned = raw.trim().replace(" ", "")
        return AUTH_KEY_HEX_REGEX.matches(cleaned)
    }

    fun inspectBundledRpk(): BundledRpkInfo {
        return try {
            val bytes = context.assets.open(BUNDLED_RPK_ASSET).use { it.readBytes() }
            val manifest = XiaomiVelaProto.extractRpkManifestInfo(bytes)
            BundledRpkInfo(
                fileName = BUNDLED_RPK_ASSET,
                sizeBytes = bytes.size,
                available = bytes.isNotEmpty(),
                versionName = manifest.versionName,
                versionCode = manifest.versionCode,
                packageId = manifest.packageId
            )
        } catch (_: Exception) {
            BundledRpkInfo(
                fileName = BUNDLED_RPK_ASSET,
                sizeBytes = 0,
                available = false
            )
        }
    }

    fun resetState() {
        _installState.value = RpkInstallState.Idle
    }

    private val sppTransport = MiBandSppTransport(context, onLog)
    private val navUidGen = AtomicInteger(1001)
    private val blePausedForLiveNav = AtomicBoolean(false)

    val navLinkState: StateFlow<MiBandSppTransport.WatchNavLinkState> = sppTransport.navLinkState

    private suspend fun yieldBleIfNeededForLiveNav() {
        if (!sppTransport.isLiveNavSessionAlive()) {
            val paused = bleManager.pauseBleForSpp()
            if (paused) {
                blePausedForLiveNav.set(true)
                delay(650L)
            }
        }
    }

    private fun restoreBleIfPausedForLiveNav() {
        if (blePausedForLiveNav.compareAndSet(true, false)) {
            bleManager.resumeBleAfterSpp(autoReconnect = true)
        }
    }

    suspend fun ensureLiveNavConnected(
        authKeyHex: String,
        targetMacAddress: String? = null
    ): Boolean {
        val currentInstall = _installState.value
        if (currentInstall is RpkInstallState.Authenticating || currentInstall is RpkInstallState.Transferring) {
            return false
        }
        val cleanedKey = authKeyHex.trim().replace(" ", "")
        if (!isValidAuthKey(cleanedKey)) return false

        val conn = bleManager.connectionState.value
        val resolvedMac = when (conn) {
            is BleConnectionState.Connected -> conn.address
            is BleConnectionState.CompanionBridge -> conn.address
            else -> targetMacAddress?.trim().orEmpty()
        }
        if (resolvedMac.isBlank()) return false

        yieldBleIfNeededForLiveNav()
        val ok = sppTransport.ensureLiveNavSessionOpen(
            macAddress = resolvedMac,
            authKeyHex = cleanedKey
        )
        if (!ok) {
            restoreBleIfPausedForLiveNav()
        }
        return ok
    }

    suspend fun sendDirectNavigationOverSpp(
        title: String,
        body: String,
        subTitle: String = "",
        authKeyHex: String,
        targetMacAddress: String? = null,
        interconnectPackageId: String? = null,
        interconnectJsonPayload: String? = null,
        sendNotificationBanner: Boolean = true
    ): Boolean {
        val currentInstall = _installState.value
        if (currentInstall is RpkInstallState.Authenticating || currentInstall is RpkInstallState.Transferring) {
            return false // Never interrupt an active RPK upload
        }
        val cleanedKey = authKeyHex.trim().replace(" ", "")
        if (!isValidAuthKey(cleanedKey)) return false

        val conn = bleManager.connectionState.value
        val resolvedMac = when (conn) {
            is BleConnectionState.Connected -> conn.address
            is BleConnectionState.CompanionBridge -> conn.address
            else -> targetMacAddress?.trim().orEmpty()
        }
        if (resolvedMac.isBlank()) return false

        yieldBleIfNeededForLiveNav()
        val uid = navUidGen.getAndIncrement() and 0x7FFFFFFF
        val ok = sppTransport.sendNavigationAlertOverSpp(
            macAddress = resolvedMac,
            authKeyHex = cleanedKey,
            title = title,
            body = body,
            subTitle = subTitle,
            uid = uid,
            interconnectPackageId = interconnectPackageId,
            interconnectJsonPayload = interconnectJsonPayload,
            sendNotificationBanner = sendNotificationBanner
        )
        if (!ok && !sppTransport.isLiveNavSessionAlive()) {
            restoreBleIfPausedForLiveNav()
        }
        return ok
    }

    suspend fun stopNavigationAndCloseSession(packageId: String = "com.aistudio.bandnav.mxbvkp") {
        sppTransport.sendStopNavigationOverSpp(packageId)
        restoreBleIfPausedForLiveNav()
    }

    fun closeNavigationSession() {
        sppTransport.closeLiveNavSession()
        restoreBleIfPausedForLiveNav()
    }

    suspend fun installBundledRpkOverBle(
        authKeyHex: String,
        targetMacAddress: String? = null
    ) = withContext(Dispatchers.IO) {
        val rpkBytes = try {
            context.assets.open(BUNDLED_RPK_ASSET).use { it.readBytes() }
        } catch (_: Exception) {
            _installState.value = RpkInstallState.NeedsCompanionFallback(
                "Không tìm thấy gói bandnav11.rpk đóng gói sẵn trong ứng dụng."
            )
            return@withContext
        }
        installRpkBytesOverSpp(
            rpkBytes = rpkBytes,
            displayName = "BandNav 11",
            authKeyHex = authKeyHex,
            targetMacAddress = targetMacAddress
        )
    }

    suspend fun installCustomRpkUri(
        sourceUri: Uri,
        authKeyHex: String,
        targetMacAddress: String? = null
    ) = withContext(Dispatchers.IO) {
        val rpkBytes = try {
            context.contentResolver.openInputStream(sourceUri)?.use { it.readBytes() }
        } catch (e: Exception) {
            _installState.value = RpkInstallState.NeedsCompanionFallback(
                "Không đọc được tệp .rpk đã chọn: ${e.message ?: "lỗi truy cập tệp"}"
            )
            onLog("Vela RPK", "Lỗi đọc tệp .rpk tùy chọn: ${e.message}", false)
            return@withContext
        }

        if (rpkBytes == null || rpkBytes.size < 64) {
            _installState.value = RpkInstallState.NeedsCompanionFallback(
                "Tệp đã chọn trống hoặc không hợp lệ."
            )
            return@withContext
        }
        if (rpkBytes[0] != 0x50.toByte() || rpkBytes[1] != 0x4B.toByte()) {
            _installState.value = RpkInstallState.NeedsCompanionFallback(
                "Tệp đã chọn không phải định dạng .rpk (ZIP) hợp lệ của Xiaomi Vela."
            )
            onLog("Vela RPK", "Tệp tùy chọn không có header ZIP (PK)", false)
            return@withContext
        }
        if (rpkBytes.size > 8 * 1024 * 1024) {
            _installState.value = RpkInstallState.NeedsCompanionFallback(
                "Tệp .rpk quá lớn (> 8 MB) cho bộ nhớ đồng hồ."
            )
            return@withContext
        }

        val pkgId = XiaomiVelaProto.extractRpkPackageId(rpkBytes)
        onLog("Vela RPK", "Đã nạp tệp .rpk tùy chọn ($pkgId, ${rpkBytes.size} bytes)", true)
        installRpkBytesOverSpp(
            rpkBytes = rpkBytes,
            displayName = pkgId,
            authKeyHex = authKeyHex,
            targetMacAddress = targetMacAddress
        )
    }

    private fun isNonRetryableRejection(diagnostic: String): Boolean {
        val lower = diagnostic.lowercase()
        return lower.contains("không cài") ||
            lower.contains("từ chối") ||
            lower.contains("authkey") ||
            lower.contains("hmac") ||
            lower.contains("mã lỗi cài đặt") ||
            lower.contains("chưa cấp quyền") ||
            lower.contains("bluetooth đang tắt")
    }

    private suspend fun installRpkBytesOverSpp(
        rpkBytes: ByteArray,
        displayName: String,
        authKeyHex: String,
        targetMacAddress: String?
    ) {
        val cleanedKey = authKeyHex.trim().replace(" ", "")
        if (!isValidAuthKey(cleanedKey)) {
            _installState.value = RpkInstallState.NeedsCompanionFallback(
                "Chưa có AuthKey 32 ký tự hex từ nhật ký Mi Fitness. Hãy chọn tệp wearablelog/*.zip trước để tự động điền AuthKey."
            )
            onLog("Vela Auth", "Xiaomi AuthKey không đúng định dạng 32 ký tự hex", false)
            return
        }

        val conn = bleManager.connectionState.value
        val resolvedMac = when (conn) {
            is BleConnectionState.Connected -> conn.address
            is BleConnectionState.CompanionBridge -> conn.address
            else -> targetMacAddress?.trim().orEmpty()
        }
        val resolvedName = when (conn) {
            is BleConnectionState.Connected -> conn.deviceName
            is BleConnectionState.CompanionBridge -> conn.deviceName
            else -> resolvedMac.ifBlank { "Mi Band 11" }
        }

        if (resolvedMac.isBlank()) {
            _installState.value = RpkInstallState.NeedsCompanionFallback(
                "Chưa có địa chỉ MAC đồng hồ. Hãy nhập nhật ký Mi Fitness (.zip) hoặc chọn Mi Band 11 trong danh sách Đồng hồ ở gần."
            )
            onLog("Vela RPK", "Chưa có MAC/kết nối đồng hồ để truyền .rpk", false)
            return
        }

        _installState.value = RpkInstallState.Authenticating(
            stepLabel = "Đang tạm dừng BLE & mở kênh Vela-v5 SPP…",
            progress = 0.08f
        )
        onLog("Vela Auth", "Chuẩn bị kênh SPP tới $resolvedName ($resolvedMac) cho $displayName (${rpkBytes.size}B) — tạm nhường radio BLE", true)

        // Close any active navigation SPP session & yield BLE briefly so Attempt 1 connects cleanly in 1 tap
        sppTransport.closeLiveNavSession()
        val pausedBle = bleManager.pauseBleForSpp()
        delay(if (pausedBle) 850L else 200L)

        var sppResult: MiBandSppTransport.SppUploadResult = MiBandSppTransport.SppUploadResult.Failed("Chưa bắt đầu truyền")
        var preferChunkedBlocks = false
        var removeConflictingFirst = false
        var triedChunkedMode = false
        var triedConflictCleanup = false

        try {
            val maxAttempts = 5
            for (attempt in 1..maxAttempts) {
                if (attempt > 1) {
                    val retryReason = when {
                        removeConflictingFirst && !triedConflictCleanup ->
                            "Đang gỡ bản cũ xung đột & cài lại (lần $attempt/$maxAttempts)…"
                        preferChunkedBlocks ->
                            "Đang thử chế độ phân khối chờ ACK cho tệp lớn (lần $attempt/$maxAttempts)…"
                        else ->
                            "Đang tự động tiếp tục truyền .rpk (lần $attempt/$maxAttempts)…"
                    }
                    _installState.value = RpkInstallState.Authenticating(
                        stepLabel = retryReason,
                        progress = (0.20f + attempt * 0.08f).coerceAtMost(0.50f)
                    )
                    onLog("Vela SPP", "$retryReason (chờ 850ms để đồng hồ mở lại RFCOMM)…", true)
                    delay(850L)
                }

                if (preferChunkedBlocks) triedChunkedMode = true
                if (removeConflictingFirst) triedConflictCleanup = true

                sppResult = sppTransport.tryInstallRpkOverSpp(
                    macAddress = resolvedMac,
                    authKeyHex = cleanedKey,
                    rpkBytes = rpkBytes,
                    preferChunkedBlocks = preferChunkedBlocks,
                    removeConflictingPackageFirst = removeConflictingFirst,
                    onStatus = { label, prog ->
                        _installState.value = RpkInstallState.Authenticating(label, prog)
                    },
                    onProgress = { sent, total ->
                        _installState.value = RpkInstallState.Transferring(sent, total)
                    }
                )

                if (sppResult is MiBandSppTransport.SppUploadResult.Success) {
                    break
                }
                val failed = sppResult as MiBandSppTransport.SppUploadResult.Failed

                // Adaptive recovery 1: If watch rejected with status=1 and an older build of the
                // exact same packageId is already installed (signature conflict), uninstall via RpkDel & retry once.
                if (failed.rpkInstallStatus == 1 && failed.hadExistingSamePackage && !triedConflictCleanup) {
                    removeConflictingFirst = true
                    onLog("Vela RPK", "Phát hiện bản cũ cùng mã gói có thể xung đột chữ ký — tự động gỡ bản cũ và cài lại…", true)
                    continue
                }

                // Adaptive recovery 2: If a large custom .rpk (> chunkSize) failed in single-stream mode,
                // automatically switch to chunkSize-paced block-ACKed transfer and retry once.
                if (failed.rpkInstallStatus == 1 && rpkBytes.size > failed.watchChunkSize && !triedChunkedMode) {
                    preferChunkedBlocks = true
                    onLog(
                        "Vela MASS",
                        "Tệp .rpk (${rpkBytes.size}B) lớn hơn khối ${failed.watchChunkSize}B — tự động chuyển sang chế độ phân khối chờ ACK…",
                        true
                    )
                    continue
                }

                if (isNonRetryableRejection(failed.diagnostic)) {
                    break
                }
            }
        } finally {
            if (pausedBle && sppResult !is MiBandSppTransport.SppUploadResult.Success) {
                bleManager.resumeBleAfterSpp(autoReconnect = true)
            }
        }

        when (val finalRes = sppResult) {
            is MiBandSppTransport.SppUploadResult.Success -> {
                if (pausedBle) {
                    blePausedForLiveNav.set(true)
                }
                _installState.value = RpkInstallState.Completed(
                    "Đã cài xong $displayName (${finalRes.bytesSent} bytes) qua ${finalRes.transportLabel} lên $resolvedName!"
                )
                finalRes.installedApps?.let { latestApps ->
                    _watchAppsState.value = WatchAppsState.Loaded(
                        apps = latestApps,
                        statusMessage = "Đã cập nhật ${latestApps.size} ứng dụng trên đồng hồ"
                    )
                }
                // Automatically open persistent live SPP channel cleanly (without BLE reconnect race)
                delay(950L)
                val linked = sppTransport.ensureLiveNavSessionOpen(
                    macAddress = resolvedMac,
                    authKeyHex = cleanedKey
                )
                if (!linked) {
                    restoreBleIfPausedForLiveNav()
                }
            }
            is MiBandSppTransport.SppUploadResult.Failed -> {
                _installState.value = RpkInstallState.NeedsCompanionFallback(finalRes.diagnostic)
                onLog("Vela RPK", "Chưa cài thành công lên đồng hồ — xem chi tiết nhật ký SPP", false)
            }
        }
    }

    private fun currentCachedWatchApps(): List<XiaomiVelaProto.RpkInstalledApp> = when (val s = _watchAppsState.value) {
        is WatchAppsState.Loaded -> s.apps
        is WatchAppsState.Loading -> s.cachedApps
        is WatchAppsState.Error -> s.cachedApps
        WatchAppsState.Idle -> emptyList()
    }

    suspend fun refreshInstalledWatchApps(
        authKeyHex: String,
        targetMacAddress: String? = null
    ) = withContext(Dispatchers.IO) {
        val currentInstall = _installState.value
        if (currentInstall is RpkInstallState.Authenticating || currentInstall is RpkInstallState.Transferring) {
            return@withContext
        }
        val cached = currentCachedWatchApps()
        val cleanedKey = authKeyHex.trim().replace(" ", "")
        if (!isValidAuthKey(cleanedKey)) {
            _watchAppsState.value = WatchAppsState.Error(
                message = "Chưa có AuthKey 32 ký tự hex từ nhật ký Mi Fitness. Hãy nhập nhật ký trước để xem ứng dụng trên đồng hồ.",
                cachedApps = cached
            )
            return@withContext
        }

        val conn = bleManager.connectionState.value
        val resolvedMac = when (conn) {
            is BleConnectionState.Connected -> conn.address
            is BleConnectionState.CompanionBridge -> conn.address
            else -> targetMacAddress?.trim().orEmpty()
        }
        if (resolvedMac.isBlank()) {
            _watchAppsState.value = WatchAppsState.Error(
                message = "Chưa có địa chỉ MAC đồng hồ. Hãy kết nối hoặc nhập nhật ký Mi Fitness trước.",
                cachedApps = cached
            )
            return@withContext
        }

        _watchAppsState.value = WatchAppsState.Loading(
            label = "Đang đọc danh sách ứng dụng trên Mi Band 11…",
            cachedApps = cached
        )

        sppTransport.closeLiveNavSession()
        val pausedBle = bleManager.pauseBleForSpp()
        delay(if (pausedBle) 700L else 150L)

        var lastRes: MiBandSppTransport.WatchAppsResult = MiBandSppTransport.WatchAppsResult.Failed("Chưa đọc được danh sách")
        try {
            for (attempt in 1..2) {
                if (attempt > 1) {
                    _watchAppsState.value = WatchAppsState.Loading(
                        label = "Đang thử đọc lại danh sách ứng dụng (lần $attempt/2)…",
                        cachedApps = cached
                    )
                    delay(750L)
                }
                lastRes = sppTransport.queryInstalledRpkAppsOverSpp(
                    macAddress = resolvedMac,
                    authKeyHex = cleanedKey
                )
                if (lastRes is MiBandSppTransport.WatchAppsResult.Success) break
                val failedMsg = (lastRes as MiBandSppTransport.WatchAppsResult.Failed).diagnostic
                if (isNonRetryableRejection(failedMsg)) break
            }
        } finally {
            if (pausedBle) {
                bleManager.resumeBleAfterSpp(autoReconnect = true)
            }
        }

        _watchAppsState.value = when (val r = lastRes) {
            is MiBandSppTransport.WatchAppsResult.Success -> WatchAppsState.Loaded(
                apps = r.apps,
                statusMessage = if (r.apps.isEmpty()) {
                    "Đồng hồ chưa cài ứng dụng bên thứ 3 nào"
                } else {
                    "Tìm thấy ${r.apps.size} ứng dụng trên đồng hồ (${r.transportLabel})"
                }
            )
            is MiBandSppTransport.WatchAppsResult.Failed -> WatchAppsState.Error(
                message = r.diagnostic,
                cachedApps = cached
            )
        }
    }

    suspend fun deleteWatchApp(
        app: XiaomiVelaProto.RpkInstalledApp,
        authKeyHex: String,
        targetMacAddress: String? = null
    ) = withContext(Dispatchers.IO) {
        val currentInstall = _installState.value
        if (currentInstall is RpkInstallState.Authenticating || currentInstall is RpkInstallState.Transferring) {
            return@withContext
        }
        val cached = currentCachedWatchApps()
        val cleanedKey = authKeyHex.trim().replace(" ", "")
        if (!isValidAuthKey(cleanedKey)) {
            _watchAppsState.value = WatchAppsState.Error(
                message = "Chưa có AuthKey 32 ký tự hex để xoá ứng dụng trên đồng hồ.",
                cachedApps = cached
            )
            return@withContext
        }

        val conn = bleManager.connectionState.value
        val resolvedMac = when (conn) {
            is BleConnectionState.Connected -> conn.address
            is BleConnectionState.CompanionBridge -> conn.address
            else -> targetMacAddress?.trim().orEmpty()
        }
        if (resolvedMac.isBlank()) {
            _watchAppsState.value = WatchAppsState.Error(
                message = "Chưa có địa chỉ MAC đồng hồ để xoá ứng dụng.",
                cachedApps = cached
            )
            return@withContext
        }

        _watchAppsState.value = WatchAppsState.Loading(
            label = "Đang xoá ${app.name} khỏi Mi Band 11…",
            cachedApps = cached,
            deletingPackageId = app.packageId
        )

        sppTransport.closeLiveNavSession()
        val pausedBle = bleManager.pauseBleForSpp()
        delay(if (pausedBle) 700L else 150L)

        var lastRes: MiBandSppTransport.WatchAppsResult = MiBandSppTransport.WatchAppsResult.Failed("Chưa xoá được ứng dụng")
        try {
            for (attempt in 1..2) {
                if (attempt > 1) {
                    _watchAppsState.value = WatchAppsState.Loading(
                        label = "Đang thử xoá lại ${app.name} (lần $attempt/2)…",
                        cachedApps = cached,
                        deletingPackageId = app.packageId
                    )
                    delay(750L)
                }
                lastRes = sppTransport.deleteInstalledRpkAppOverSpp(
                    macAddress = resolvedMac,
                    authKeyHex = cleanedKey,
                    app = app
                )
                if (lastRes is MiBandSppTransport.WatchAppsResult.Success) break
                val failedMsg = (lastRes as MiBandSppTransport.WatchAppsResult.Failed).diagnostic
                if (isNonRetryableRejection(failedMsg)) break
            }
        } finally {
            if (pausedBle) {
                bleManager.resumeBleAfterSpp(autoReconnect = true)
            }
        }

        _watchAppsState.value = when (val r = lastRes) {
            is MiBandSppTransport.WatchAppsResult.Success -> WatchAppsState.Loaded(
                apps = r.apps,
                statusMessage = "Đã xoá ${app.name} khỏi đồng hồ (còn ${r.apps.size} ứng dụng)"
            )
            is MiBandSppTransport.WatchAppsResult.Failed -> WatchAppsState.Error(
                message = r.diagnostic,
                cachedApps = cached
            )
        }
    }

    suspend fun exportBundledRpkToUri(destinationUri: Uri): Boolean = withContext(Dispatchers.IO) {
        return@withContext try {
            val rpkBytes = context.assets.open(BUNDLED_RPK_ASSET).use { it.readBytes() }
            context.contentResolver.openOutputStream(destinationUri)?.use { out ->
                out.write(rpkBytes)
                out.flush()
            }
            onLog("Vela RPK", "Đã lưu tệp bandnav11.rpk (${rpkBytes.size} bytes) ra bộ nhớ điện thoại", true)
            true
        } catch (e: Exception) {
            onLog("Vela RPK", "Lỗi xuất file bandnav11.rpk: ${e.message}", false)
            false
        }
    }
}
