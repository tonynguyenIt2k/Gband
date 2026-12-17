package com.example.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import java.util.UUID

/**
 * Implements the Xiaomi Vela-v5 / MiWear Bluetooth Classic RFCOMM / SPP transport with:
 * 1. L1 `0xA5A5` framing + CRC16-ARC + `SessionConfig` TLV negotiation (parses band tx_win/timeout/maxPkt)
 * 2. `WearPacket` Auth Step 1 (`Account.phoneNonce` field 30) -> Step 2 (`Account.watchNonce` field 31)
 * 3. HKDF-SHA256 (`"miwear-auth"`) + HMAC-SHA256 verification + `Account.authStep3` (field 32)
 *    using verified `CompanionDevice` float32 protobuf & RFC 3610 AES-128-CCM (zero-counter nonce)
 * 4. Strict `MASS` `PrepareRequest` -> `PrepareResponse` handshake gate (never streams raw .rpk on closed/unapproved socket)
 * 5. Safe chunked RFCOMM streaming on Channel 2 (`Mass`) with sub-write pacing, strict L1 ACK seq matching,
 *    interleaved watch DATA handling, and clean EOF / Broken-pipe recovery diagnostics.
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
        private const val SAFE_DEFAULT_CHUNK_SIZE = 1024
        private const val MIN_SAFE_CHUNK_SIZE = 256
        private const val MAX_SAFE_CHUNK_SIZE = 4096
        private const val SOCKET_SUBWRITE_SIZE = 512
        private const val CHUNK_PACE_MS = 28L
        private const val MAX_CHUNK_RETRIES = 2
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

        // Cancel Classic Bluetooth discovery so it cannot destabilize RFCOMM paging
        try {
            if (adapter.isDiscovering) adapter.cancelDiscovery()
        } catch (_: Exception) {
            // Safe ignore
        }

        val remoteDevice: BluetoothDevice = try {
            adapter.getRemoteDevice(macAddress.uppercase(Locale.ROOT))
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
            uuidQueue[u] = "SDP ${u.toString().take(8).uppercase(Locale.ROOT)}"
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

        try {
            val out = connectedSocket.outputStream
            val input = connectedSocket.inputStream
            val authKeyBytes = hexToBytes(authKeyHex)

            onLog("Vela SPP", "Đã kết nối $activeLabel — gửi SessionConfig TLV (22B)…", true)
            onStatus("Đang khởi tạo phiên Vela-v5…", 0.16f)

            // -----------------------------------------------------------------
            // Step 1: Send 22-byte TLV SessionConfig Request & parse Band's negotiated limits
            // -----------------------------------------------------------------
            val sessionCfgFrame = XiaomiVelaProto.buildSessionConfigFrame(seq = 0)
            safeWriteFrame(connectedSocket, out, sessionCfgFrame, "SessionConfig")

            var sessionParams = XiaomiVelaProto.SessionConfigParams()
            when (val cfgRes = XiaomiVelaProto.readNextFrameDetailed(input, timeoutMs = 2_500L)) {
                is XiaomiVelaProto.FrameReadResult.Frame -> {
                    sessionParams = XiaomiVelaProto.parseSessionConfigResponse(cfgRes.frame.body)
                    onLog(
                        "Vela SPP",
                        "SessionConfig OK (Vela v${sessionParams.protocolVersion}, maxPkt=${sessionParams.maxPacketSize}, txWin=${sessionParams.txWindow}, timeout=${sessionParams.sendTimeoutMs}ms)",
                        true
                    )
                }
                is XiaomiVelaProto.FrameReadResult.StreamClosed -> {
                    val msg = "Đồng hồ đóng kênh SPP ngay sau SessionConfig: ${cfgRes.reason}"
                    onLog("Vela SPP", msg, false)
                    return@withContext SppUploadResult.Failed(msg)
                }
                XiaomiVelaProto.FrameReadResult.Timeout -> {
                    onLog("Vela SPP", "Không nhận phản hồi SessionConfig trong 2.5s — tiếp tục thử Auth", false)
                }
            }

            // -----------------------------------------------------------------
            // Step 2: Send WearPacket Auth Step 1 (PhoneNonce = field 30, type=1, id=26)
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
                safeWriteFrame(connectedSocket, out, authVerifyFrame, "AuthStep1(seq=$initialDataSeq)")
                txSeq = initialDataSeq + 1

                val attemptDeadline = System.currentTimeMillis() + 2_400L
                while (System.currentTimeMillis() < attemptDeadline) {
                    val res = XiaomiVelaProto.readNextFrameDetailed(
                        input = input,
                        timeoutMs = (attemptDeadline - System.currentTimeMillis()).coerceAtLeast(100L),
                        rawCaptureOut = rawAuthCapture
                    )
                    when (res) {
                        is XiaomiVelaProto.FrameReadResult.StreamClosed -> {
                            val msg = "Kênh SPP đóng khi chờ WatchNonce: ${res.reason}"
                            onLog("Vela SPP", msg, false)
                            return@withContext SppUploadResult.Failed(msg)
                        }
                        XiaomiVelaProto.FrameReadResult.Timeout -> break
                        is XiaomiVelaProto.FrameReadResult.Frame -> {
                            val frame = res.frame
                            if (frame.type == XiaomiVelaProto.FRAME_DATA) {
                                safeWriteFrame(connectedSocket, out, XiaomiVelaProto.buildAckFrame(frame.seq), "ACK(WatchNonce)")
                                if (frame.body.size > 2) {
                                    deviceVerifyBody = frame.body.copyOfRange(2, frame.body.size)
                                    break
                                }
                            }
                        }
                    }
                }
                if (deviceVerifyBody != null) break
            }

            if (deviceVerifyBody == null) {
                val rawHex = XiaomiVelaProto.bytesToHexPreview(rawAuthCapture.toByteArray())
                val msg = "SessionConfig đã thông nhưng đồng hồ chưa trả WatchNonce ($rawHex). Hãy vuốt tắt Mi Fitness trong đa nhiệm rồi thử lại."
                onLog("Vela SPP", msg, false)
                return@withContext SppUploadResult.Failed(msg)
            }

            onLog(
                "Vela SPP",
                "Nhận WatchNonce (${deviceVerifyBody.size}B): ${XiaomiVelaProto.bytesToHexPreview(deviceVerifyBody, 16)}",
                true
            )

            // -----------------------------------------------------------------
            // Step 3: HKDF-SHA256 ("miwear-auth"), verify watch HMAC & send AuthStep3
            // -----------------------------------------------------------------
            onStatus("Đang thiết lập kênh mã hóa AES-128-CCM…", 0.40f)
            val nonceAndHmac = XiaomiVelaProto.extractWatchNonceAndHmac(deviceVerifyBody)
                ?: return@withContext SppUploadResult.Failed(
                    "Không tách được watchNonce từ phản hồi Auth (${XiaomiVelaProto.bytesToHexPreview(deviceVerifyBody)})."
                )
            val (watchNonce, watchHmac) = nonceAndHmac
            val sessionKeys = XiaomiVelaProto.deriveSessionKeys(authKeyBytes, phoneNonce, watchNonce)

            if (watchHmac.size == 32) {
                val expectedWatchHmac = XiaomiVelaProto.hmacSha256(sessionKeys.decKey, watchNonce + phoneNonce)
                val hmacMatches = expectedWatchHmac.contentEquals(watchHmac)
                onLog(
                    "Vela Auth",
                    if (hmacMatches) "Xác thực HMAC đồng hồ khớp 100% với AuthKey!" else "Cảnh báo: HMAC đồng hồ không khớp AuthKey hiện tại.",
                    hmacMatches
                )
                if (!hmacMatches) {
                    return@withContext SppUploadResult.Failed(
                        "HMAC từ đồng hồ không khớp AuthKey hiện tại. Hãy xuất tệp nhật ký Mi Fitness mới nhất để lấy AuthKey mới."
                    )
                }
            }

            // encryptedNonces = HMAC-SHA256(encKey, phoneNonce || watchNonce)
            val encryptedNonces = XiaomiVelaProto.hmacSha256(sessionKeys.encKey, phoneNonce + watchNonce)

            // Verified CompanionDevice schema (field1=0, field2=float32 sdkInt, field3=model, field4=224, field5=region)
            val deviceInfoPlain = XiaomiVelaProto.buildCompanionDeviceInfoPlaintext(
                sdkInt = Build.VERSION.SDK_INT,
                model = Build.MODEL ?: "Android",
                region = Locale.getDefault().country.ifBlank { "VN" }
            )
            val zeroEncNonce = XiaomiVelaProto.buildCcmNonce12(sessionKeys.encNonce, counterLo = 0, counterHi = 0)
            val encryptedDeviceInfo = XiaomiVelaProto.aes128CcmEncrypt(
                key16 = sessionKeys.encKey,
                nonce12 = zeroEncNonce,
                plaintext = deviceInfoPlain,
                tagLen = 4
            )

            val step3Seq = txSeq++
            val step3Proto = XiaomiVelaProto.buildAuthStep3Packet(encryptedNonces, encryptedDeviceInfo)
            val step3Frame = XiaomiVelaProto.buildDataFrame(
                seq = step3Seq,
                channel = XiaomiVelaProto.CHANNEL_PB,
                opcode = XiaomiVelaProto.OPCODE_PLAIN,
                payload = step3Proto
            )
            safeWriteFrame(connectedSocket, out, step3Frame, "AuthStep3(seq=$step3Seq)")

            var confirmBody: ByteArray? = null
            var confirmAcked = false
            val confirmDeadline = System.currentTimeMillis() + sessionParams.sendTimeoutMs.coerceIn(3_000, 6_000)
            while (System.currentTimeMillis() < confirmDeadline) {
                when (val res = XiaomiVelaProto.readNextFrameDetailed(input, (confirmDeadline - System.currentTimeMillis()).coerceAtLeast(100L))) {
                    is XiaomiVelaProto.FrameReadResult.StreamClosed -> {
                        val msg = "Đồng hồ đóng kết nối SPP ngay sau AuthStep3: ${res.reason}"
                        onLog("Vela Auth", msg, false)
                        return@withContext SppUploadResult.Failed(msg)
                    }
                    XiaomiVelaProto.FrameReadResult.Timeout -> break
                    is XiaomiVelaProto.FrameReadResult.Frame -> {
                        val f = res.frame
                        if (f.type == XiaomiVelaProto.FRAME_ACK && f.seq == (step3Seq and 0xFF)) {
                            confirmAcked = true
                        } else if (f.type == XiaomiVelaProto.FRAME_DATA) {
                            safeWriteFrame(connectedSocket, out, XiaomiVelaProto.buildAckFrame(f.seq), "ACK(AuthStep4)")
                            if (f.body.size > 2) {
                                confirmBody = f.body.copyOfRange(2, f.body.size)
                                break
                            }
                        }
                    }
                }
            }

            if (confirmBody == null && !confirmAcked) {
                val msg = "Đồng hồ chưa xác nhận AuthStep3. Hãy kiểm tra AuthKey mới nhất từ Mi Fitness rồi thử lại."
                onLog("Vela Auth", msg, false)
                return@withContext SppUploadResult.Failed(msg)
            }

            val authConfirmInfo = confirmBody?.let { XiaomiVelaProto.parseAuthConfirmInfo(it) }
            onLog(
                "Vela Auth",
                "AuthStep4 phản hồi: ${authConfirmInfo?.rawHex ?: "ACK"} (status=${authConfirmInfo?.statusCode ?: "OK"}, encType=${authConfirmInfo?.encryptType ?: "?"})",
                true
            )

            // -----------------------------------------------------------------
            // Step 3.5: Active Post-Auth Drain & Automatic Cipher Mode Lock
            // Immediately ACK any watch-initiated encrypted frame right after AuthStep4
            // (eliminating watch retransmissions) and lock the exact Vela-v5 cipher mode
            // (AES-128-CTR V2 vs AES-128-CCM V1) verified against real Watch -> Phone frames.
            // -----------------------------------------------------------------
            var lockedCipherMode: XiaomiVelaProto.DataCipherMode? = null
            var rxEncCounter = 0
            val seenRxSignatures = HashSet<String>()

            val drainDeadline = System.currentTimeMillis() + 550L
            var gotPostAuthFrame = false
            while (System.currentTimeMillis() < drainDeadline) {
                val waitSlice = if (gotPostAuthFrame) {
                    minOf(180L, (drainDeadline - System.currentTimeMillis()).coerceAtLeast(40L))
                } else {
                    (drainDeadline - System.currentTimeMillis()).coerceAtLeast(60L)
                }
                when (val res = XiaomiVelaProto.readNextFrameDetailed(input, waitSlice)) {
                    is XiaomiVelaProto.FrameReadResult.StreamClosed -> {
                        val msg = "Đồng hồ đóng kênh SPP ngay sau AuthStep4: ${res.reason}"
                        onLog("Vela SPP", msg, false)
                        return@withContext SppUploadResult.Failed(msg)
                    }
                    XiaomiVelaProto.FrameReadResult.Timeout -> break
                    is XiaomiVelaProto.FrameReadResult.Frame -> {
                        val f = res.frame
                        if (f.type == XiaomiVelaProto.FRAME_DATA) {
                            safeWriteFrame(connectedSocket, out, XiaomiVelaProto.buildAckFrame(f.seq), "ACK(PostAuth seq=${f.seq})")
                            gotPostAuthFrame = true
                            if (f.body.size > 2) {
                                val ch = f.body[0]
                                val op = f.body[1]
                                val rawPayload = f.body.copyOfRange(2, f.body.size)
                                val sig = "${f.seq}:${rawPayload.contentHashCode()}"
                                if (seenRxSignatures.add(sig)) {
                                    val dec = XiaomiVelaProto.decryptDataPayloadAuto(
                                        opcode = op,
                                        rawPayload = rawPayload,
                                        frameSeq = f.seq,
                                        sessionKeys = sessionKeys,
                                        lockedMode = lockedCipherMode,
                                        expectedCounter = rxEncCounter
                                    )
                                    if (dec.verified) {
                                        if (dec.mode != null && lockedCipherMode == null) {
                                            lockedCipherMode = dec.mode
                                            rxEncCounter = dec.counterUsed + 1
                                            onLog(
                                                "Vela Crypto",
                                                "Đã khóa mã hóa kênh SPP: ${dec.mode.label} (type=${dec.packetType}, id=${dec.packetId}, hex=${XiaomiVelaProto.bytesToHexPreview(dec.plaintext, 16)})",
                                                true
                                            )
                                        } else {
                                            rxEncCounter++
                                            onLog(
                                                "Vela SPP",
                                                "Gói đồng hồ sau Auth (seq=${f.seq}, type=${dec.packetType}, id=${dec.packetId}): ${XiaomiVelaProto.bytesToHexPreview(dec.plaintext, 16)}",
                                                true
                                            )
                                        }
                                    } else {
                                        onLog(
                                            "Vela Crypto",
                                            "Gói mã hóa sau Auth (seq=${f.seq}, ch=$ch, op=$op, ${rawPayload.size}B): raw=${XiaomiVelaProto.bytesToHexPreview(rawPayload, 16)}",
                                            false
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // -----------------------------------------------------------------
            // Step 4: Strict MASS PrepareRequest -> PrepareResponse Handshake Gate
            // Uses locked cipher mode (or prioritizes V2 AES-CTR when AuthConfirm encType=2),
            // strictly filters background WearPackets, and NEVER blasts raw .rpk without approval.
            // -----------------------------------------------------------------
            onStatus("Đang bắt tay khởi tạo truyền .rpk (MASS Prepare)…", 0.50f)
            val md5Bytes = MessageDigest.getInstance("MD5").digest(rpkBytes)
            val md5Hex = md5Bytes.joinToString("") { String.format("%02x", it.toInt() and 0xFF) }

            data class PrepareAttempt(
                val packetType: Int,
                val cipherMode: XiaomiVelaProto.DataCipherMode
            )

            val preferredDefaultMode = if (authConfirmInfo?.encryptType == 2) {
                XiaomiVelaProto.DataCipherMode.AES_CTR_KEY_AS_IV
            } else {
                XiaomiVelaProto.DataCipherMode.AES_CTR_NONCE_ZERO
            }

            val initialAttempts = if (lockedCipherMode != null) {
                listOf(
                    PrepareAttempt(XiaomiVelaProto.PACKET_TYPE_MASS_V2, lockedCipherMode!!),
                    PrepareAttempt(XiaomiVelaProto.PACKET_TYPE_MASS, lockedCipherMode!!)
                )
            } else {
                listOf(
                    PrepareAttempt(XiaomiVelaProto.PACKET_TYPE_MASS_V2, preferredDefaultMode),
                    PrepareAttempt(XiaomiVelaProto.PACKET_TYPE_MASS, preferredDefaultMode),
                    PrepareAttempt(XiaomiVelaProto.PACKET_TYPE_MASS_V2, XiaomiVelaProto.DataCipherMode.AES_CTR_NONCE_ZERO),
                    PrepareAttempt(XiaomiVelaProto.PACKET_TYPE_MASS, XiaomiVelaProto.DataCipherMode.AES_CCM_CTR_LO)
                ).distinct()
            }

            var activeCipherMode: XiaomiVelaProto.DataCipherMode = lockedCipherMode ?: preferredDefaultMode
            var prepareResponse: XiaomiVelaProto.PrepareResponseInfo? = null
            var prepareAcked = false
            var txEncCounter = 0

            val attemptQueue = ArrayDeque(initialAttempts)
            val triedAttempts = HashSet<PrepareAttempt>()

            while (attemptQueue.isNotEmpty() && prepareResponse == null) {
                val attempt = attemptQueue.removeFirst()
                val effectiveMode = lockedCipherMode ?: attempt.cipherMode
                val effectiveAttempt = PrepareAttempt(attempt.packetType, effectiveMode)
                if (!triedAttempts.add(effectiveAttempt)) continue

                if (!connectedSocket.isConnected) {
                    val msg = "Kênh SPP đã ngắt trước khi gửi MASS PrepareRequest."
                    onLog("Vela MASS", msg, false)
                    return@withContext SppUploadResult.Failed(msg)
                }

                val prepareProto = XiaomiVelaProto.buildMassPrepareRequestPacket(
                    md5Bytes = md5Bytes,
                    rpkSizeBytes = rpkBytes.size,
                    packetType = effectiveAttempt.packetType
                )
                val prepSeq = txSeq++
                val sendCtr = txEncCounter++
                val prepEncrypted = XiaomiVelaProto.encryptDataPayload(
                    mode = effectiveAttempt.cipherMode,
                    sessionKeys = sessionKeys,
                    plaintext = prepareProto,
                    counter = sendCtr
                )
                val prepFrame = XiaomiVelaProto.buildDataFrame(
                    seq = prepSeq,
                    channel = XiaomiVelaProto.CHANNEL_PB,
                    opcode = XiaomiVelaProto.OPCODE_ENCRYPTED,
                    payload = prepEncrypted
                )
                onLog(
                    "Vela MASS",
                    "Gửi PrepareRequest (type=${effectiveAttempt.packetType}, seq=$prepSeq, ${effectiveAttempt.cipherMode.label}, size=${rpkBytes.size}B, md5=${md5Hex.take(12)}…)…",
                    true
                )
                safeWriteFrame(connectedSocket, out, prepFrame, "PrepareRequest(seq=$prepSeq)")

                val waitMs = sessionParams.sendTimeoutMs.coerceIn(2_600, 3_800).toLong()
                val prepDeadline = System.currentTimeMillis() + waitMs
                var streamClosedErr: String? = null
                var newlyLockedDifferentCipher = false

                while (System.currentTimeMillis() < prepDeadline) {
                    val res = XiaomiVelaProto.readNextFrameDetailed(
                        input = input,
                        timeoutMs = (prepDeadline - System.currentTimeMillis()).coerceAtLeast(80L)
                    )
                    when (res) {
                        is XiaomiVelaProto.FrameReadResult.StreamClosed -> {
                            streamClosedErr = res.reason
                            break
                        }
                        XiaomiVelaProto.FrameReadResult.Timeout -> break
                        is XiaomiVelaProto.FrameReadResult.Frame -> {
                            val resp = res.frame
                            if (resp.type == XiaomiVelaProto.FRAME_ACK) {
                                if (resp.seq == (prepSeq and 0xFF)) {
                                    prepareAcked = true
                                    onLog("Vela MASS", "Đồng hồ đã ACK PrepareRequest (seq=${resp.seq}) — chờ PrepareResponse…", true)
                                }
                            } else if (resp.type == XiaomiVelaProto.FRAME_DATA && resp.body.size > 2) {
                                safeWriteFrame(connectedSocket, out, XiaomiVelaProto.buildAckFrame(resp.seq), "ACK(WatchData seq=${resp.seq})")
                                val respChan = resp.body[0]
                                val respOp = resp.body[1]
                                val rawPayload = resp.body.copyOfRange(2, resp.body.size)
                                val sig = "${resp.seq}:${rawPayload.contentHashCode()}"
                                if (!seenRxSignatures.add(sig)) {
                                    continue // Deduplicate retransmission already processed
                                }

                                val dec = XiaomiVelaProto.decryptDataPayloadAuto(
                                    opcode = respOp,
                                    rawPayload = rawPayload,
                                    frameSeq = resp.seq,
                                    sessionKeys = sessionKeys,
                                    lockedMode = lockedCipherMode,
                                    expectedCounter = rxEncCounter
                                )

                                if (dec.verified) {
                                    rxEncCounter = maxOf(rxEncCounter + 1, dec.counterUsed + 1)
                                    if (dec.mode != null && lockedCipherMode == null) {
                                        lockedCipherMode = dec.mode
                                        onLog(
                                            "Vela Crypto",
                                            "Tự động khóa mã hóa SPP từ phản hồi: ${dec.mode.label} (type=${dec.packetType}, id=${dec.packetId})",
                                            true
                                        )
                                        if (dec.mode != effectiveAttempt.cipherMode) {
                                            newlyLockedDifferentCipher = true
                                        }
                                    }

                                    val parsed = XiaomiVelaProto.parseMassPrepareResponse(dec.plaintext)
                                    if (parsed != null) {
                                        onLog(
                                            "Vela MASS",
                                            "Nhận PrepareResponse (type=${parsed.packetType}, ${dec.mode?.label ?: "Plain"}): status=${parsed.prepareStatus}, slice=${parsed.expectedSliceLength}, hex=${parsed.rawHex}",
                                            parsed.isApproved
                                        )
                                        prepareResponse = parsed
                                        activeCipherMode = lockedCipherMode ?: effectiveAttempt.cipherMode
                                        break
                                    } else {
                                        onLog(
                                            "Vela SPP",
                                            "Bỏ qua gói nền từ đồng hồ (ch=$respChan, seq=${resp.seq}, type=${dec.packetType}, id=${dec.packetId}): ${XiaomiVelaProto.bytesToHexPreview(dec.plaintext, 16)}",
                                            true
                                        )
                                        if (newlyLockedDifferentCipher) {
                                            // Immediately retry PrepareRequest with the newly proven cipher!
                                            attemptQueue.addFirst(PrepareAttempt(XiaomiVelaProto.PACKET_TYPE_MASS, lockedCipherMode!!))
                                            attemptQueue.addFirst(PrepareAttempt(XiaomiVelaProto.PACKET_TYPE_MASS_V2, lockedCipherMode!!))
                                            break
                                        }
                                    }
                                } else {
                                    onLog(
                                        "Vela Crypto",
                                        "Nhận khung mã hóa chưa khớp (ch=$respChan, op=$respOp, seq=${resp.seq}, ${rawPayload.size}B): raw=${XiaomiVelaProto.bytesToHexPreview(rawPayload, 16)}",
                                        false
                                    )
                                }
                            }
                        }
                    }
                }

                if (streamClosedErr != null) {
                    val msg = "Đồng hồ đã đóng kênh SPP trong bước bắt tay PrepareRequest (type=${effectiveAttempt.packetType}, ${effectiveAttempt.cipherMode.label}): $streamClosedErr."
                    onLog("Vela MASS", msg, false)
                    return@withContext SppUploadResult.Failed(msg)
                }
            }

            // NEVER blindly write raw .rpk bytes if PrepareRequest wasn't acknowledged/approved!
            val prep = prepareResponse
            if (prep == null) {
                val msg = if (prepareAcked) {
                    "Đồng hồ đã nhận PrepareRequest (L1 ACK) nhưng chưa trả PrepareResponse duyệt cài .rpk. Đã dừng an toàn để tránh lỗi Broken pipe."
                } else {
                    "Đồng hồ không phản hồi bước bắt tay PrepareRequest (MASS). Hãy đóng hoàn toàn Mi Fitness, giữ sáng màn hình đồng hồ rồi thử lại."
                }
                onLog("Vela MASS", msg, false)
                return@withContext SppUploadResult.Failed(msg)
            }

            if (!prep.isApproved) {
                val msg = "Đồng hồ từ chối cài .rpk ở bước PrepareResponse (mã trạng thái=${prep.prepareStatus}). Hãy kiểm tra dung lượng trống trên đồng hồ hoặc phiên bản firmware."
                onLog("Vela MASS", msg, false)
                return@withContext SppUploadResult.Failed(msg)
            }

            // -----------------------------------------------------------------
            // Step 5: Verified Vela-v5 Channel 2 (Mass) Stream & 1-Based Slice Transfer
            // Envelope: [dataType: u16 BE][md5: 16B][fileLen: u32 LE][rpkBytes...][crc32: u32 LE]
            // Each slice: [totalSlices: u16 LE][sliceIndex1Based: u16 LE][sliceData...]
            // -----------------------------------------------------------------
            val negotiatedSlice = prep.expectedSliceLength ?: SAFE_DEFAULT_CHUNK_SIZE
            val maxAllowedBySession = (sessionParams.maxPacketSize - 64).coerceAtLeast(MIN_SAFE_CHUNK_SIZE)
            val sliceSize = negotiatedSlice
                .coerceIn(MIN_SAFE_CHUNK_SIZE, minOf(MAX_SAFE_CHUNK_SIZE, maxAllowedBySession))
            val total = rpkBytes.size

            val massSlices = XiaomiVelaProto.buildVelaMassSlices(
                dataType = XiaomiVelaProto.MASS_DATA_TYPE_RPK,
                md5Bytes = md5Bytes,
                fileBytes = rpkBytes,
                sliceSize = sliceSize
            )
            val totalSlices = massSlices.size

            onLog(
                "Vela MASS",
                "PrepareResponse duyệt OK (reqSlice=${prep.expectedSliceLength ?: "mặc định"})! Truyền $total bytes theo $totalSlices gói (${sliceSize}B/gói, CRC32+1-based, ${activeCipherMode.label})…",
                true
            )

            var streamBytesSent = 0
            val totalStreamBytes = massSlices.sumOf { (it.size - 4).coerceAtLeast(0) }.coerceAtLeast(1)
            for ((sliceIndex, sliceBody) in massSlices.withIndex()) {
                val chunkCtr = txEncCounter++
                val chunkEncrypted = XiaomiVelaProto.encryptDataPayload(
                    mode = activeCipherMode,
                    sessionKeys = sessionKeys,
                    plaintext = sliceBody,
                    counter = chunkCtr
                )

                val sentSeq = txSeq++
                val massFrame = XiaomiVelaProto.buildDataFrame(
                    seq = sentSeq,
                    channel = XiaomiVelaProto.CHANNEL_MASS,
                    opcode = XiaomiVelaProto.OPCODE_ENCRYPTED,
                    payload = chunkEncrypted
                )

                val ackOk = sendChunkWithControlledAck(
                    socket = connectedSocket,
                    out = out,
                    input = input,
                    frame = massFrame,
                    expectedAckSeq = sentSeq and 0xFF,
                    sliceIndex = sliceIndex,
                    totalSlices = totalSlices,
                    sessionTimeoutMs = sessionParams.sendTimeoutMs.toLong(),
                    sessionKeys = sessionKeys,
                    activeCipherMode = activeCipherMode
                )
                if (!ackOk.first) {
                    val sentApprox = ((streamBytesSent.toLong() * total) / totalStreamBytes).toInt().coerceIn(0, total)
                    val msg = "Dừng truyền .rpk tại gói ${sliceIndex + 1}/$totalSlices ($sentApprox/$total bytes): ${ackOk.second}"
                    onLog("Vela MASS", msg, false)
                    return@withContext SppUploadResult.Failed(msg)
                }

                streamBytesSent += (sliceBody.size - 4).coerceAtLeast(0)
                val reportedBytes = ((streamBytesSent.toLong() * total) / totalStreamBytes).toInt().coerceIn(0, total)
                onProgress(reportedBytes, total)

                // Controlled RFCOMM pacing so watch's RX buffer never overflows
                Thread.sleep(CHUNK_PACE_MS)
            }

            // -----------------------------------------------------------------
            // Step 6: Wait for watch's final Mass/CRC32/Install confirmation before closing
            // -----------------------------------------------------------------
            onStatus("Đang chờ đồng hồ xác nhận cài đặt .rpk…", 0.96f)
            val finishDeadline = System.currentTimeMillis() + 5_000L
            while (System.currentTimeMillis() < finishDeadline) {
                val res = XiaomiVelaProto.readNextFrameDetailed(
                    input = input,
                    timeoutMs = (finishDeadline - System.currentTimeMillis()).coerceAtLeast(100L)
                )
                when (res) {
                    is XiaomiVelaProto.FrameReadResult.Frame -> {
                        val f = res.frame
                        if (f.type == XiaomiVelaProto.FRAME_DATA && f.body.size > 2) {
                            safeWriteFrame(connectedSocket, out, XiaomiVelaProto.buildAckFrame(f.seq), "ACK(InstallDone)")
                            val dec = XiaomiVelaProto.decryptDataPayloadAuto(
                                opcode = f.body[1],
                                rawPayload = f.body.copyOfRange(2, f.body.size),
                                frameSeq = f.seq,
                                sessionKeys = sessionKeys,
                                lockedMode = activeCipherMode,
                                expectedCounter = rxEncCounter++
                            )
                            onLog(
                                "Vela MASS",
                                "Phản hồi hoàn tất từ đồng hồ (type=${dec.packetType}, id=${dec.packetId}): ${XiaomiVelaProto.bytesToHexPreview(dec.plaintext, 20)}",
                                true
                            )
                            if (dec.packetType == XiaomiVelaProto.PACKET_TYPE_MASS_V2 ||
                                dec.packetType == XiaomiVelaProto.PACKET_TYPE_MASS ||
                                dec.packetType == XiaomiVelaProto.PACKET_TYPE_THIRDPARTY_APP
                            ) {
                                break
                            }
                        }
                    }
                    else -> break
                }
            }

            Thread.sleep(200L)
            onLog("Vela MASS", "Đã truyền xong bandnav11.rpk ($total bytes, $totalSlices gói) qua $activeLabel!", true)
            SppUploadResult.Success("$activeLabel (Vela-v5)", total)
        } catch (e: IOException) {
            val msg = "Lỗi socket $activeLabel trong phiên truyền .rpk: ${e.message ?: "IOException"}"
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

    /**
     * Writes an L1 frame in safe RFCOMM sub-writes (`<= 512B`) with socket health checks
     * so we never blast large buffers blindly into a congested/closing RFCOMM pipe.
     */
    @Throws(IOException::class)
    private fun safeWriteFrame(
        socket: BluetoothSocket,
        out: OutputStream,
        frame: ByteArray,
        label: String
    ) {
        if (!socket.isConnected) {
            throw IOException("Socket SPP đã ngắt trước khi gửi $label")
        }
        var pos = 0
        while (pos < frame.size) {
            val len = minOf(SOCKET_SUBWRITE_SIZE, frame.size - pos)
            out.write(frame, pos, len)
            pos += len
            if (pos < frame.size) {
                out.flush()
                Thread.sleep(6L)
            }
        }
        out.flush()
    }

    /**
     * Sends a single Mass chunk frame and waits strictly for the matching L1 `FRAME_ACK(expectedAckSeq)`,
     * acknowledging any interleaved watch `FRAME_DATA` packets and retrying safely on timeout.
     */
    private fun sendChunkWithControlledAck(
        socket: BluetoothSocket,
        out: OutputStream,
        input: InputStream,
        frame: ByteArray,
        expectedAckSeq: Int,
        sliceIndex: Int,
        totalSlices: Int,
        sessionTimeoutMs: Long,
        sessionKeys: XiaomiVelaProto.SessionKeys,
        activeCipherMode: XiaomiVelaProto.DataCipherMode
    ): Pair<Boolean, String> {
        val ackTimeout = sessionTimeoutMs.coerceIn(2_500L, 5_000L)
        for (attempt in 0..MAX_CHUNK_RETRIES) {
            try {
                safeWriteFrame(socket, out, frame, "MassChunk(${sliceIndex + 1}/$totalSlices)")
            } catch (e: IOException) {
                return false to "Ghi socket lỗi (${e.message ?: "Broken pipe"})"
            }

            val deadline = System.currentTimeMillis() + ackTimeout
            while (System.currentTimeMillis() < deadline) {
                val res = XiaomiVelaProto.readNextFrameDetailed(
                    input = input,
                    timeoutMs = (deadline - System.currentTimeMillis()).coerceAtLeast(80L)
                )
                when (res) {
                    is XiaomiVelaProto.FrameReadResult.StreamClosed -> {
                        return false to "Đồng hồ đã đóng kênh SPP (${res.reason})"
                    }
                    XiaomiVelaProto.FrameReadResult.Timeout -> {
                        break // Retry chunk if attempts remain
                    }
                    is XiaomiVelaProto.FrameReadResult.Frame -> {
                        val incoming = res.frame
                        if (!incoming.crcValid) {
                            onLog("Vela MASS", "Cảnh báo CRC16 sai ở khung nhận seq=${incoming.seq}", false)
                            continue
                        }
                        when (incoming.type) {
                            XiaomiVelaProto.FRAME_ACK -> {
                                if (incoming.seq == expectedAckSeq) {
                                    // Immediately drain any queued watch status/error DATA frame before sending next slice
                                    try {
                                        if (input.available() > 0) {
                                            val extra = XiaomiVelaProto.readNextFrameDetailed(input, timeoutMs = 40L)
                                            if (extra is XiaomiVelaProto.FrameReadResult.Frame &&
                                                extra.frame.type == XiaomiVelaProto.FRAME_DATA
                                            ) {
                                                safeWriteFrame(socket, out, XiaomiVelaProto.buildAckFrame(extra.frame.seq), "ACK(PostSliceData)")
                                                if (extra.frame.body.size > 2) {
                                                    val dec = XiaomiVelaProto.decryptDataPayloadAuto(
                                                        opcode = extra.frame.body[1],
                                                        rawPayload = extra.frame.body.copyOfRange(2, extra.frame.body.size),
                                                        frameSeq = extra.frame.seq,
                                                        sessionKeys = sessionKeys,
                                                        lockedMode = activeCipherMode
                                                    )
                                                    onLog(
                                                        "Vela MASS",
                                                        "Trạng thái sau gói ${sliceIndex + 1}/$totalSlices (type=${dec.packetType}, id=${dec.packetId}): ${XiaomiVelaProto.bytesToHexPreview(dec.plaintext, 16)}",
                                                        true
                                                    )
                                                }
                                            }
                                        }
                                    } catch (_: Exception) {
                                        // Best-effort post-ACK drain
                                    }
                                    return true to "OK"
                                }
                            }
                            XiaomiVelaProto.FRAME_DATA -> {
                                // ACK interleaved watch packet so watch RX/TX state machine never stalls
                                try {
                                    safeWriteFrame(socket, out, XiaomiVelaProto.buildAckFrame(incoming.seq), "ACK(WatchData)")
                                } catch (e: IOException) {
                                    return false to "Lỗi gửi ACK cho đồng hồ (${e.message})"
                                }
                                if (incoming.body.size > 2) {
                                    val dec = XiaomiVelaProto.decryptDataPayloadAuto(
                                        opcode = incoming.body[1],
                                        rawPayload = incoming.body.copyOfRange(2, incoming.body.size),
                                        frameSeq = incoming.seq,
                                        sessionKeys = sessionKeys,
                                        lockedMode = activeCipherMode
                                    )
                                    onLog(
                                        "Vela MASS",
                                        "Nhận trạng thái giữa phiên (gói ${sliceIndex + 1}/$totalSlices, type=${dec.packetType}): ${XiaomiVelaProto.bytesToHexPreview(dec.plaintext, 14)}",
                                        true
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (attempt < MAX_CHUNK_RETRIES) {
                onLog("Vela MASS", "Quá hạn ACK gói ${sliceIndex + 1}/$totalSlices — gửi lại (lần ${attempt + 2})…", false)
                Thread.sleep(80L)
            }
        }
        return false to "Đồng hồ không gửi ACK cho gói ${sliceIndex + 1}/$totalSlices (seq=$expectedAckSeq)"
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
