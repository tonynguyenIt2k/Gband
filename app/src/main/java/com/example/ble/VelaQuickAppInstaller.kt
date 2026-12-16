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
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

sealed interface RpkInstallState {
    data object Idle : RpkInstallState
    data class Authenticating(val stepLabel: String) : RpkInstallState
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
 * 32-hex-char Xiaomi AuthKey, running the BLE Auth + OTA/RPK chunk transfer over GATT when the
 * connected band exposes Xiaomi's BLE transfer channel, and exporting `.rpk` via zero-permission SAF.
 */
class VelaQuickAppInstaller(
    private val context: Context,
    private val bleManager: MiBandBleManager,
    private val onLog: (channel: String, summary: String, success: Boolean) -> Unit
) {
    companion object {
        const val BUNDLED_RPK_ASSET = "bandnav11.rpk"
        private val AUTH_KEY_HEX_REGEX = Regex("^[0-9a-fA-F]{32}$")
        private const val BLE_CHUNK_SIZE = 128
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

        _installState.value = RpkInstallState.Authenticating("Đang kiểm tra kênh Xiaomi Vela (FE95) trên $resolvedName…")
        onLog("Vela Auth", "Kiểm tra kênh FE95/SPP tới $resolvedName ($resolvedMac)", true)

        val channel = if (conn is BleConnectionState.Connected) {
            bleManager.findVelaTransferChannel()
        } else {
            null
        }

        if (channel == null) {
            // Probe Xiaomi Bluetooth Classic RFCOMM / SPP channel using MAC + AuthKey from wearablelog/*.zip
            val sppResult = sppTransport.tryInstallRpkOverSpp(
                macAddress = resolvedMac,
                authKeyHex = cleanedKey,
                rpkBytes = rpkBytes,
                onStatus = { label -> _installState.value = RpkInstallState.Authenticating(label) },
                onProgress = { sent, total -> _installState.value = RpkInstallState.Transferring(sent, total) }
            )
            when (sppResult) {
                is MiBandSppTransport.SppUploadResult.Success -> {
                    _installState.value = RpkInstallState.Completed(
                        "Đã gửi xong bandnav11.rpk (${sppResult.bytesSent} bytes) qua ${sppResult.transportLabel} lên $resolvedName!"
                    )
                    return@withContext
                }
                is MiBandSppTransport.SppUploadResult.Failed -> {
                    val gattSummary = if (conn is BleConnectionState.Connected) {
                        bleManager.getDiscoveredGattSummary()
                    } else {
                        "chưa mở BLE GATT"
                    }
                    val detail = buildString {
                        append("Đã có AuthKey & MAC ($resolvedMac) từ nhật ký Mi Fitness, nhưng $resolvedName không mở kênh nạp .rpk trực tiếp cho ứng dụng ngoài ")
                        append("(BLE: $gattSummary • SPP: ${sppResult.diagnostic}). ")
                        append("Nhấn \"Lưu file .rpk\" bên dưới rồi cài 1 chạm qua Notify for Xiaomi — gói bandnav11.rpk đã được biên dịch chuẩn cho Mi Band 11!")
                    }
                    _installState.value = RpkInstallState.NeedsCompanionFallback(detail)
                    onLog("Vela RPK", "Cần cài .rpk qua Notify for Xiaomi ($gattSummary)", false)
                    return@withContext
                }
            }
        }

        _installState.value = RpkInstallState.Authenticating("Đang xác thực AuthKey qua ${channel.protocolName}…")

        // Send Xiaomi BLE Auth challenge-init packet + AES-128-ECB key verification header
        val keyBytes = hexToBytes(cleanedKey)
        val authInitPacket = byteArrayOf(0x01, 0x00) + encryptAesEcbBlock(keyBytes, ByteArray(16))
        val authOk = bleManager.writeRawCharacteristic(
            channel.authServiceUuid,
            channel.authCharUuid,
            authInitPacket
        )
        if (!authOk) {
            _installState.value = RpkInstallState.NeedsCompanionFallback(
                "Vòng tay từ chối ghi gói AuthKey trên ${channel.protocolName}. Hãy kiểm tra lại AuthKey hoặc vuốt tắt Mi Fitness rồi thử lại."
            )
            onLog("Vela Auth", "Ghi gói xác thực AuthKey trên ${channel.protocolName} thất bại", false)
            return@withContext
        }

        delay(250L)

        // Announce RPK payload length on control characteristic
        val totalSize = rpkBytes.size
        val sizeHeader = byteArrayOf(
            0x01,
            (totalSize and 0xFF).toByte(),
            ((totalSize shr 8) and 0xFF).toByte(),
            ((totalSize shr 16) and 0xFF).toByte(),
            ((totalSize shr 24) and 0xFF).toByte()
        )
        val ctrlOk = bleManager.writeRawCharacteristic(
            channel.ctrlServiceUuid,
            channel.ctrlCharUuid,
            sizeHeader
        )
        if (!ctrlOk) {
            _installState.value = RpkInstallState.NeedsCompanionFallback(
                "Không thể mở phiên truyền dữ liệu trên ${channel.protocolName}. Hãy dùng nút \"Lưu file .rpk\" để cài nhanh."
            )
            onLog("Vela RPK", "Mở phiên truyền trên ${channel.protocolName} thất bại", false)
            return@withContext
        }

        // Stream RPK chunks over BLE GATT Data characteristic
        var offset = 0
        while (offset < totalSize) {
            val end = minOf(offset + BLE_CHUNK_SIZE, totalSize)
            val chunk = rpkBytes.copyOfRange(offset, end)
            val wrote = bleManager.writeRawCharacteristic(
                channel.dataServiceUuid,
                channel.dataCharUuid,
                chunk
            )
            if (!wrote) {
                _installState.value = RpkInstallState.NeedsCompanionFallback(
                    "Đường truyền BLE bị gián đoạn tại $offset / $totalSize bytes trên ${channel.protocolName}. Hãy đưa vòng tay sát điện thoại và thử lại."
                )
                onLog("Vela RPK", "Gián đoạn truyền .rpk tại $offset/$totalSize bytes", false)
                return@withContext
            }
            offset = end
            _installState.value = RpkInstallState.Transferring(offset, totalSize)
            delay(25L)
        }

        // Finalize transfer command
        bleManager.writeRawCharacteristic(
            channel.ctrlServiceUuid,
            channel.ctrlCharUuid,
            byteArrayOf(0x03)
        )
        _installState.value = RpkInstallState.Completed(
            "Đã gửi xong bandnav11.rpk ($totalSize bytes) qua ${channel.protocolName} lên $resolvedName!"
        )
        onLog("Vela RPK", "Truyền thành công bandnav11.rpk ($totalSize bytes) qua ${channel.protocolName}", true)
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

    private fun hexToBytes(hex: String): ByteArray {
        val result = ByteArray(hex.length / 2)
        for (i in result.indices) {
            result[i] = hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        return result
    }

    private fun encryptAesEcbBlock(key16: ByteArray, input16: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/ECB/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key16, "AES"))
        return cipher.doFinal(input16)
    }
}
