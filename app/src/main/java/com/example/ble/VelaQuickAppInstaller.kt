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

        val cleanedKey = authKeyHex.trim().replace(" ", "")
        if (!isValidAuthKey(cleanedKey)) {
            _installState.value = RpkInstallState.NeedsCompanionFallback(
                "Chưa có AuthKey 32 ký tự hex từ nhật ký Mi Fitness. Hãy chọn tệp wearablelog/*.zip trước để tự động điền AuthKey."
            )
            onLog("Vela Auth", "Xiaomi AuthKey không đúng định dạng 32 ký tự hex", false)
            return@withContext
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
            return@withContext
        }

        _installState.value = RpkInstallState.Authenticating(
            stepLabel = "Đang tạm dừng BLE & mở kênh Vela-v5 SPP…",
            progress = 0.10f
        )
        onLog("Vela Auth", "Chuẩn bị kênh SPP tới $resolvedName ($resolvedMac) — tạm nhường radio BLE", true)

        // Prevent BLE GATT (status 19) + RFCOMM/SPP collision on Xiaomi Smart Band 11 radio
        val pausedBle = bleManager.pauseBleForSpp()
        if (pausedBle) {
            delay(400L)
        } else {
            delay(120L)
        }

        val sppResult = try {
            sppTransport.tryInstallRpkOverSpp(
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
        } finally {
            if (pausedBle) {
                bleManager.resumeBleAfterSpp(autoReconnect = true)
            }
        }

        when (sppResult) {
            is MiBandSppTransport.SppUploadResult.Success -> {
                _installState.value = RpkInstallState.Completed(
                    "Đã cài xong BandNav 11 (${sppResult.bytesSent} bytes) qua ${sppResult.transportLabel} lên $resolvedName!"
                )
                return@withContext
            }
            is MiBandSppTransport.SppUploadResult.Failed -> {
                _installState.value = RpkInstallState.NeedsCompanionFallback(sppResult.diagnostic)
                onLog("Vela RPK", "Chưa cài trực tiếp được qua SPP — sẵn sàng xuất .rpk", false)
                return@withContext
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
