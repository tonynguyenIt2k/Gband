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
    val available: Boolean
)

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

    fun isValidAuthKey(raw: String): Boolean {
        val cleaned = raw.trim().replace(" ", "")
        return AUTH_KEY_HEX_REGEX.matches(cleaned)
    }

    fun inspectBundledRpk(): BundledRpkInfo {
        return try {
            val bytes = context.assets.open(BUNDLED_RPK_ASSET).use { it.readBytes() }
            BundledRpkInfo(
                fileName = BUNDLED_RPK_ASSET,
                sizeBytes = bytes.size,
                available = bytes.isNotEmpty()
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

    suspend fun sendDirectNavigationOverSpp(
        title: String,
        body: String,
        subTitle: String = "",
        authKeyHex: String,
        targetMacAddress: String? = null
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

        val uid = navUidGen.getAndIncrement() and 0x7FFFFFFF
        return sppTransport.sendNavigationAlertOverSpp(
            macAddress = resolvedMac,
            authKeyHex = cleanedKey,
            title = title,
            body = body,
            subTitle = subTitle,
            uid = uid
        )
    }

    fun closeNavigationSession() {
        sppTransport.closeLiveNavSession()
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
        try {
            val maxAttempts = 5
            for (attempt in 1..maxAttempts) {
                if (attempt > 1) {
                    _installState.value = RpkInstallState.Authenticating(
                        stepLabel = "Đang tự động tiếp tục truyền .rpk (lần $attempt/$maxAttempts)…",
                        progress = (0.20f + attempt * 0.08f).coerceAtMost(0.50f)
                    )
                    onLog("Vela SPP", "Tự động nối lại kênh SPP lần $attempt/$maxAttempts sau 850ms (tiếp từ vị trí đồng hồ đã lưu)…", true)
                    delay(850L)
                }

                sppResult = sppTransport.tryInstallRpkOverSpp(
                    macAddress = resolvedMac,
                    authKeyHex = cleanedKey,
                    rpkBytes = rpkBytes,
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
                val diag = (sppResult as MiBandSppTransport.SppUploadResult.Failed).diagnostic
                if (isNonRetryableRejection(diag)) {
                    break
                }
            }
        } finally {
            if (pausedBle) {
                bleManager.resumeBleAfterSpp(autoReconnect = true)
            }
        }

        when (val finalRes = sppResult) {
            is MiBandSppTransport.SppUploadResult.Success -> {
                _installState.value = RpkInstallState.Completed(
                    "Đã cài xong $displayName (${finalRes.bytesSent} bytes) qua ${finalRes.transportLabel} lên $resolvedName!"
                )
            }
            is MiBandSppTransport.SppUploadResult.Failed -> {
                _installState.value = RpkInstallState.NeedsCompanionFallback(finalRes.diagnostic)
                onLog("Vela RPK", "Chưa cài thành công lên đồng hồ — xem chi tiết nhật ký SPP", false)
            }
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
