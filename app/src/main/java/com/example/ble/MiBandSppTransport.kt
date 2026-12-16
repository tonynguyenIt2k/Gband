package com.example.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID

/**
 * Implements the Xiaomi Vela-v5 / MiWear Bluetooth Classic RFCOMM / SPP transport:
 * 1. L1 `0xA5A5` framing + CRC16-ARC + `SessionConfig` (verified live on Xiaomi Smart Band 11)
 * 2. `WearPacket` Auth Step 1 (`Account.phoneNonce` field 30) -> Step 2 (`Account.watchNonce` field 31)
 * 3. HKDF-SHA256 (`"miwear-auth"`) + HMAC-SHA256 verification + `Account.authStep3` (field 32) with RFC 3610 AES-128-CCM
 * 4. `MASS` `PrepareRequest` (`dataType=0x10`) + Channel 2 (`Mass`) `.rpk` streaming
 */
class MiBandSppTransport(
    private val context: Context,
    private val onLog: (channel: String, summary: String, success: Boolean) -> Unit
) {
    companion object {
        private val CANDIDATE_SPP_UUIDS = listOf(
            UUID.fromString("00001101-0000-1000-8000-00805f9b34fb") to "SPP 0x1101",
            UUID.fromString("1497b047-98b0-40a2-b91e-1d06f85c4f1d") to "Xiaomi Wear SPP",
            UUID.fromString("00000000-deca-fade-deca-deafdecacaff") to "Xiaomi Vela SPP"
        )
        private const val DEFAULT_MASS_CHUNK_SIZE = 1024
    }

    sealed interface SppUploadResult {
        data class Success(val transportLabel: String, val bytesSent: Int) : SppUploadResult
        data class Failed(val diagnostic: String) : SppUploadResult
    }

    private val bluetoothAdapter: BluetoothAdapter?
        get() = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    @SuppressLint("MissingPermission")
    suspend fun tryInstallRpkOverSpp(
        macAddress: String,
        authKeyHex: String,
        rpkBytes: ByteArray,
        onStatus: (label: String, progress: Float) -> Unit,
        onProgress: (sentBytes: Int, totalBytes: Int) -> Unit
    ): SppUploadResult = withContext(Dispatchers.IO) {
        val adapter = bluetoothAdapter
            ?: return@withContext SppUploadResult.Failed("Thiết bị không hỗ trợ Bluetooth.")
        if (!adapter.isEnabled) {
            return@withContext SppUploadResult.Failed("Bluetooth đang tắt.")
        }

        val remoteDevice: BluetoothDevice = try {
            adapter.getRemoteDevice(macAddress.uppercase())
        } catch (_: Exception) {
            return@withContext SppUploadResult.Failed("Địa chỉ MAC không hợp lệ ($macAddress).")
        }

        val discoveredUuids = try {
            remoteDevice.uuids?.mapNotNull { it.uuid }?.distinct().orEmpty()
        } catch (_: Exception) {
            emptyList()
        }

        val uuidQueue = LinkedHashMap<UUID, String>()
        discoveredUuids.forEach { u ->
            uuidQueue[u] = "SDP ${u.toString().take(8).uppercase()}"
        }
        CANDIDATE_SPP_UUIDS.forEach { (u, label) ->
            uuidQueue.putIfAbsent(u, label)
        }

        var connectedSocket: BluetoothSocket? = null
        var activeLabel = ""
        val attemptedErrors = mutableListOf<String>()

        onStatus("Đang kết nối kênh SPP tới đồng hồ…", 0.08f)
        for ((uuid, label) in uuidQueue) {
            val socket = tryOpenSocket(remoteDevice, uuid)
            if (socket != null) {
                connectedSocket = socket
                activeLabel = label
                break
            } else {
                attemptedErrors += label
            }
        }

        if (connectedSocket == null) {
            val summary = "Không mở được kênh RFCOMM/SPP tới $macAddress (đã thử: ${attemptedErrors.take(3).joinToString(", ")})."
            onLog("Vela SPP", summary, false)
            return@withContext SppUploadResult.Failed(summary)
        }

        var txSeq = 0
        var encCounter = 1 // Counter 0 is reserved for AuthStep3 encryptedDeviceInfo

        try {
            val out = connectedSocket.outputStream
            val input = connectedSocket.inputStream
            val authKeyBytes = hexToBytes(authKeyHex)

            onLog("Vela SPP", "Đã kết nối $activeLabel — gửi SessionConfig TLV (22B)…", true)
            onStatus("Đang khởi tạo phiên Vela-v5…", 0.16f)

            // -----------------------------------------------------------------
            // Step 1: Send exact 22-byte TLV SessionConfig Request (seq=0)
            // Note: SessionConfig is Request (0x01) -> Response (0x02); do NOT send L1 ACK to it.
            // -----------------------------------------------------------------
            val sessionCfgFrame = XiaomiVelaProto.buildSessionConfigFrame(seq = 0)
            out.write(sessionCfgFrame)
            out.flush()

            val rawSessionCapture = ByteArrayOutputStream()
            val cfgResp = XiaomiVelaProto.readNextFrame(input, timeoutMs = 2_000L, rawCaptureOut = rawSessionCapture)
            if (cfgResp != null) {
                onLog(
                    "Vela SPP",
                    "SessionConfig OK: type=${cfgResp.type}, seq=${cfgResp.seq}, body=${XiaomiVelaProto.bytesToHexPreview(cfgResp.body)}",
                    true
                )
            }

            // -----------------------------------------------------------------
            // Step 2: Send WearPacket Auth Step 1 (PhoneNonce = field 30, type=1, id=26)
            // Go-Back-N Data seq starts at 0 on Vela-v5 (auto-retry with seq=1 if band ignores seq=0)
            // -----------------------------------------------------------------
            onStatus("Đang xác thực AuthKey với đồng hồ…", 0.28f)
            val phoneNonce = ByteArray(16).also { SecureRandom().nextBytes(it) }
            val authVerifyProto = XiaomiVelaProto.buildAuthAppVerifyPacket(phoneNonce)

            val rawAuthCapture = ByteArrayOutputStream()
            var deviceVerifyBody: ByteArray? = null

            for (initialDataSeq in listOf(0, 1)) {
                val authVerifyFrame = XiaomiVelaProto.buildDataFrame(
                    seq = initialDataSeq,
                    channel = XiaomiVelaProto.CHANNEL_PB,
                    opcode = XiaomiVelaProto.OPCODE_PLAIN,
                    payload = authVerifyProto
                )
                out.write(authVerifyFrame)
                out.flush()
                txSeq = initialDataSeq + 1

                val attemptDeadline = System.currentTimeMillis() + 2_200L
                while (System.currentTimeMillis() < attemptDeadline) {
                    val frame = XiaomiVelaProto.readNextFrame(
                        input = input,
                        timeoutMs = (attemptDeadline - System.currentTimeMillis()).coerceAtLeast(100L),
                        rawCaptureOut = rawAuthCapture
                    ) ?: break

                    onLog(
                        "Vela SPP",
                        "Nhận khung: type=${frame.type}, seq=${frame.seq}, len=${frame.body.size}, body=${XiaomiVelaProto.bytesToHexPreview(frame.body)}",
                        true
                    )

                    when (frame.type) {
                        XiaomiVelaProto.FRAME_DATA -> {
                            out.write(XiaomiVelaProto.buildAckFrame(frame.seq))
                            out.flush()
                            if (frame.body.size > 2) {
                                deviceVerifyBody = frame.body.copyOfRange(2, frame.body.size)
                                break
                            }
                        }
                        XiaomiVelaProto.FRAME_ACK -> {
                            // Band ACKed our Data frame; wait slightly longer for WatchNonce Data frame
                        }
                        XiaomiVelaProto.FRAME_SESSION_CONFIG -> {
                            // Duplicate SessionConfig from band; continue waiting
                        }
                    }
                }
                if (deviceVerifyBody != null) break
            }

            if (deviceVerifyBody == null) {
                val rawHex = XiaomiVelaProto.bytesToHexPreview(rawAuthCapture.toByteArray())
                val msg = "SessionConfig TLV đã thông, nhưng đồng hồ chưa trả WatchNonce (phản hồi Auth: $rawHex). Hãy thử vuốt tắt Mi Fitness trong đa nhiệm rồi bấm Cài lên đồng hồ lại."
                onLog("Vela SPP", msg, false)
                return@withContext SppUploadResult.Failed(msg)
            }

            onLog(
                "Vela SPP",
                "Nhận WatchNonce (${deviceVerifyBody.size}B): ${XiaomiVelaProto.bytesToHexPreview(deviceVerifyBody)}",
                true
            )

            // -----------------------------------------------------------------
            // Step 3: HKDF-SHA256 ("miwear-auth"), verify watch HMAC & send AuthStep3 (field 32, AES-128-CCM)
            // -----------------------------------------------------------------
            onStatus("Đang thiết lập kênh mã hóa AES-128-CCM…", 0.42f)
            val nonceAndHmac = XiaomiVelaProto.extractWatchNonceAndHmac(deviceVerifyBody)
                ?: return@withContext SppUploadResult.Failed(
                    "Nhận phản hồi Auth từ đồng hồ nhưng không tách được watchNonce (${XiaomiVelaProto.bytesToHexPreview(deviceVerifyBody)})."
                )
            val (watchNonce, watchHmac) = nonceAndHmac
            val sessionKeys = XiaomiVelaProto.deriveSessionKeys(authKeyBytes, phoneNonce, watchNonce)

            if (watchHmac.size == 32) {
                val expectedWatchHmac = XiaomiVelaProto.hmacSha256(sessionKeys.decKey, watchNonce + phoneNonce)
                val hmacMatches = expectedWatchHmac.contentEquals(watchHmac)
                onLog(
                    "Vela Auth",
                    if (hmacMatches) "Xác thực HMAC đồng hồ khớp 100% với AuthKey!" else "Cảnh báo: HMAC đồng hồ không khớp AuthKey hiện tại — vẫn gửi bước 3 để kiểm tra.",
                    hmacMatches
                )
            }

            // encryptedNonces = HMAC-SHA256(encKey, phoneNonce || watchNonce)
            val encryptedNonces = XiaomiVelaProto.hmacSha256(sessionKeys.encKey, phoneNonce + watchNonce)

            // AuthDeviceInfo: { phoneApiLevel=1 (Android), model=2, region=3 }
            val deviceInfoPlain = XiaomiVelaProto.encodeVarintField(1, 1L) +
                XiaomiVelaProto.encodeStringField(2, android.os.Build.MODEL ?: "Android") +
                XiaomiVelaProto.encodeStringField(3, "VN")
            val authCcmNonce = XiaomiVelaProto.buildCcmNonce12(sessionKeys.encNonce, counterLo = 0, counterHi = 0)
            val encryptedDeviceInfo = XiaomiVelaProto.aes128CcmEncrypt(
                key16 = sessionKeys.encKey,
                nonce12 = authCcmNonce,
                plaintext = deviceInfoPlain,
                tagLen = 4
            )

            val step3Proto = XiaomiVelaProto.buildAuthStep3Packet(encryptedNonces, encryptedDeviceInfo)
            val step3Frame = XiaomiVelaProto.buildDataFrame(
                seq = txSeq++,
                channel = XiaomiVelaProto.CHANNEL_PB,
                opcode = XiaomiVelaProto.OPCODE_PLAIN,
                payload = step3Proto
            )
            out.write(step3Frame)
            out.flush()

            var confirmBody: ByteArray? = null
            var confirmAckOnly = false
            val confirmDeadline = System.currentTimeMillis() + 3_500L
            while (System.currentTimeMillis() < confirmDeadline) {
                val frame = XiaomiVelaProto.readNextFrame(
                    input = input,
                    timeoutMs = (confirmDeadline - System.currentTimeMillis()).coerceAtLeast(100L)
                ) ?: break
                if (frame.type == XiaomiVelaProto.FRAME_DATA) {
                    out.write(XiaomiVelaProto.buildAckFrame(frame.seq))
                    out.flush()
                    if (frame.body.size > 2) {
                        confirmBody = frame.body.copyOfRange(2, frame.body.size)
                        break
                    }
                } else if (frame.type == XiaomiVelaProto.FRAME_ACK) {
                    confirmAckOnly = true
                }
            }

            if (confirmBody == null && !confirmAckOnly) {
                val msg = "Đồng hồ chưa xác nhận AuthStep3 (AuthKey có thể đã đổi sau khi ghép lại). Hãy xuất nhật ký Mi Fitness mới nhất rồi thử lại."
                onLog("Vela SPP", msg, false)
                return@withContext SppUploadResult.Failed(msg)
            }

            if (confirmBody != null) {
                onLog(
                    "Vela Auth",
                    "Xác thực phiên thành công! Phản hồi bước 4: ${XiaomiVelaProto.bytesToHexPreview(confirmBody)}",
                    true
                )
            } else {
                onLog("Vela Auth", "Đồng hồ đã ACK AuthStep3 — tiếp tục mở kênh MASS cài đặt .rpk", true)
            }

            // -----------------------------------------------------------------
            // Step 4: Send MASS PrepareRequest (type=17, dataType=0x10, encrypted AES-128-CCM)
            // -----------------------------------------------------------------
            onStatus("Đang mở kênh MASS trên đồng hồ…", 0.52f)
            val md5Bytes = MessageDigest.getInstance("MD5").digest(rpkBytes)
            val prepareProto = XiaomiVelaProto.buildMassPrepareRequestPacket(
                md5Bytes = md5Bytes,
                rpkSizeBytes = rpkBytes.size
            )
            val prepareNonce = XiaomiVelaProto.buildCcmNonce12(sessionKeys.encNonce, counterLo = encCounter++)
            val prepareEncrypted = XiaomiVelaProto.aes128CcmEncrypt(
                key16 = sessionKeys.encKey,
                nonce12 = prepareNonce,
                plaintext = prepareProto,
                tagLen = 4
            )
            val prepareFrame = XiaomiVelaProto.buildDataFrame(
                seq = txSeq++,
                channel = XiaomiVelaProto.CHANNEL_PB,
                opcode = XiaomiVelaProto.OPCODE_ENCRYPTED,
                payload = prepareEncrypted
            )
            out.write(prepareFrame)
            out.flush()

            var chunkSize = DEFAULT_MASS_CHUNK_SIZE
            val prepDeadline = System.currentTimeMillis() + 3_000L
            while (System.currentTimeMillis() < prepDeadline) {
                val resp = XiaomiVelaProto.readNextFrame(
                    input = input,
                    timeoutMs = (prepDeadline - System.currentTimeMillis()).coerceAtLeast(100L)
                ) ?: break
                if (resp.type == XiaomiVelaProto.FRAME_DATA && resp.body.size > 2) {
                    out.write(XiaomiVelaProto.buildAckFrame(resp.seq))
                    out.flush()
                    val respOpcode = resp.body[1]
                    val rawPayload = resp.body.copyOfRange(2, resp.body.size)
                    val decoded = if (respOpcode == XiaomiVelaProto.OPCODE_ENCRYPTED) {
                        val decNonce = XiaomiVelaProto.buildCcmNonce12(sessionKeys.decNonce, counterLo = 1)
                        XiaomiVelaProto.aes128CcmDecrypt(sessionKeys.decKey, decNonce, rawPayload)
                    } else {
                        rawPayload
                    }
                    onLog(
                        "Vela MASS",
                        "Nhận PrepareResponse (op=$respOpcode): ${XiaomiVelaProto.bytesToHexPreview(decoded)}",
                        true
                    )
                    // Parse expectedSliceLength if present (clamped to safe SPP range 256..4096)
                    val fields = XiaomiVelaProto.decodeProtoFields(decoded)
                    fields.firstOrNull { it.wireType == 0 && it.varintValue in 256L..4096L }?.let {
                        chunkSize = it.varintValue.toInt()
                    }
                    break
                }
            }

            // -----------------------------------------------------------------
            // Step 5: Stream `.rpk` binary chunks on Channel 2 (Mass, Encrypted AES-128-CCM)
            // -----------------------------------------------------------------
            val total = rpkBytes.size
            var offset = 0
            while (offset < total) {
                val end = minOf(offset + chunkSize, total)
                val chunkPlain = rpkBytes.copyOfRange(offset, end)
                val chunkNonce = XiaomiVelaProto.buildCcmNonce12(sessionKeys.encNonce, counterLo = encCounter++)
                val chunkEncrypted = XiaomiVelaProto.aes128CcmEncrypt(
                    key16 = sessionKeys.encKey,
                    nonce12 = chunkNonce,
                    plaintext = chunkPlain,
                    tagLen = 4
                )
                val massFrame = XiaomiVelaProto.buildDataFrame(
                    seq = txSeq++,
                    channel = XiaomiVelaProto.CHANNEL_MASS,
                    opcode = XiaomiVelaProto.OPCODE_ENCRYPTED,
                    payload = chunkEncrypted
                )
                out.write(massFrame)
                out.flush()

                val ack = XiaomiVelaProto.readNextFrame(input, timeoutMs = 2_500L)
                if (ack == null) {
                    val msg = "Đồng hồ ngừng xác nhận gói Mass tại $offset / $total bytes."
                    onLog("Vela MASS", msg, false)
                    return@withContext SppUploadResult.Failed(msg)
                }
                if (ack.type == XiaomiVelaProto.FRAME_DATA) {
                    out.write(XiaomiVelaProto.buildAckFrame(ack.seq))
                    out.flush()
                }
                offset = end
                onProgress(offset, total)
            }

            onLog("Vela MASS", "Đã truyền xong bandnav11.rpk ($total bytes) qua $activeLabel!", true)
            SppUploadResult.Success("$activeLabel (Vela-v5)", total)
        } catch (e: IOException) {
            val msg = "Kết nối $activeLabel bị đóng khi truyền .rpk: ${e.message ?: "IOException"}"
            onLog("Vela SPP", msg, false)
            SppUploadResult.Failed(msg)
        } finally {
            try {
                connectedSocket.close()
            } catch (_: Exception) {
                // Safe close
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun tryOpenSocket(device: BluetoothDevice, uuid: UUID): BluetoothSocket? {
        return try {
            val socket = device.createInsecureRfcommSocketToServiceRecord(uuid)
            socket.connect()
            socket
        } catch (_: Exception) {
            try {
                val secure = device.createRfcommSocketToServiceRecord(uuid)
                secure.connect()
                secure
            } catch (_: Exception) {
                null
            }
        }
    }

    private fun hexToBytes(hex: String): ByteArray {
        val clean = hex.trim().replace(" ", "")
        val result = ByteArray(clean.length / 2)
        for (i in result.indices) {
            result[i] = clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        return result
    }
}
