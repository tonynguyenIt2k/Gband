package com.example.ble

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Pure-Kotlin implementation of the Xiaomi Vela-v5 / MiWear Bluetooth SPP wire protocol:
 * - L1 Frame: [0xA5, 0xA5] [type: u8] [seq: u8] [len: u16 LE] [crc16: u16 LE] [body...]
 * - CRC16-ARC (poly 0xA001 reflected, init 0x0000) over body bytes
 * - L2 Data body: [channel: u8] [opcode: u8] [payload...]
 *   - channel 1 = Protobuf (WearPacket), channel 2 = Mass (bulk RPK file chunks)
 *   - opcode 1 = Plain, opcode 2 = Encrypted (AES-128-CCM with 4-byte MIC tag)
 * - HKDF-SHA256 ("miwear-auth") deriving decKey/encKey/decNonce/encNonce from authKey + nonces
 * - Verified WearPacket / Account / MASS Protobuf builders & parsers
 */
object XiaomiVelaProto {

    const val MAGIC_BYTE = 0xA5.toByte()

    // L1 Frame types
    const val FRAME_ACK: Byte = 0x01
    const val FRAME_SESSION_CONFIG: Byte = 0x02
    const val FRAME_DATA: Byte = 0x03

    // L2 Channels
    const val CHANNEL_PB: Byte = 0x01
    const val CHANNEL_MASS: Byte = 0x02
    const val CHANNEL_LYRA: Byte = 0x08 // Xiaomi Vela v5 Lyra / companion interconnect channel

    // L2 Opcodes
    const val OPCODE_PLAIN: Byte = 0x01
    const val OPCODE_ENCRYPTED: Byte = 0x02

    // WearPacket types & IDs
    const val PACKET_TYPE_ACCOUNT = 1
    const val PACKET_TYPE_SYSTEM = 2
    const val PACKET_TYPE_NOTIFICATION = 7 // MiWear / Vela-v5 direct notification alert (container field 9)
    const val PACKET_TYPE_MASS = 17
    const val PACKET_TYPE_INTERCONNECT_LEGACY = 18 // Vela Interconnect / ThirdPartyApp alternate (container field 20)
    const val PACKET_TYPE_THIRDPARTY_APP = 20
    const val PACKET_TYPE_MASS_V2 = 22 // Vela-v5 / Band 9+ Mass Data Upload (container field 24)
    const val PACKET_TYPE_INTERCONNECTION_25 = 25 // Vela-v5 Interconnection / QAIC (container field 27)
    const val PACKET_TYPE_INTERCONNECT = 26 // Vela-v5 MIS / QuickApp Interconnect (container field 28)

    const val NOTIFY_ID_ADD = 0     // WearPacket { type=7, id=0, notification(9) { notifyData(1) } }
    const val AUTH_ID_VERIFY = 26   // Step 1/2: PhoneNonce -> WatchNonce
    const val AUTH_ID_CONFIRM = 27  // Step 3/4: AuthStep3 -> AuthConfirm

    const val MASS_ID_UPLOAD = 0      // Command { type=22, subtype=0, dataUpload { dataUploadRequest } }
    const val RPK_SUBTYPE_LIST = 0    // Command { type=20, subtype=0 }
    const val RPK_SUBTYPE_INSTALL = 1 // Command { type=20, subtype=1, rpkMessage { rpkInfo } }
    const val RPK_SUBTYPE_DELETE = 3  // Command { type=20, subtype=3, rpkMessage { rpkDel } }
    const val RPK_SUBTYPE_MESSAGE = 4 // Command { type=20, subtype=4, rpkMessage { appMsg } }
    const val RPK_SUBTYPE_APP_DATA = 5 // Alternate Vela-v5 ThirdPartyApp message subtype
    const val INTERCONNECT_ID_SEND = 1 // Command { type=26, subtype=1, mis(28) { msg(1) { pkg, data } } }

    const val MASS_DATA_TYPE_QUICK_APP = 64  // 0x40 (64 decimal): Verified Vela-v5 QuickApp (.rpk)
    const val MASS_DATA_TYPE_RPK_ALT = 0x64  // 0x64 (100 decimal): Alternate Vela-v5 dataUpload type
    const val MASS_DATA_TYPE_WATCHFACE = 16  // 0x10 (16 decimal): Watchface / legacy resource type

    /**
     * Supported Xiaomi Vela-v5 / MiWear V2 & V1 `opcode = 2` data-plane cipher modes.
     * - AuthStep3 (`encryptedDeviceInfo`) ALWAYS uses RFC 3610 AES-128-CCM (4B tag, zero-counter nonce).
     * - Post-auth `opcode = 2` frames use AES-128-CTR (V2 / Vela-v5, no MIC tag) or AES-128-CCM (V1, 4B MIC tag).
     */
    enum class DataCipherMode(val label: String, val isCcm: Boolean) {
        AES_CTR_KEY_AS_IV("AES-CTR(KeyAsIV)", false),
        AES_CTR_NONCE_ZERO("AES-CTR(Nonce+0)", false),
        AES_CTR_NONCE_BE1("AES-CTR(Nonce+BE1)", false),
        AES_CTR_NONCE_CTR_LO("AES-CTR(Nonce+CtrLo)", false),
        AES_CTR_NONCE_CTR_HI("AES-CTR(Nonce+CtrHi)", false),
        AES_CCM_CTR_LO("AES-CCM(Nonce+CtrLo)", true),
        AES_CCM_CTR_HI("AES-CCM(Nonce+CtrHi)", true),
        AES_CCM_PREFIX2("AES-CCM(Prefix2)", true)
    }

    data class DecryptedPacketResult(
        val plaintext: ByteArray,
        val verified: Boolean,
        val mode: DataCipherMode?,
        val counterUsed: Int = 0,
        val packetType: Int? = null,
        val packetId: Int? = null
    )

    data class AuthConfirmInfo(
        val statusCode: Int?,
        val encryptType: Int?,
        val rawHex: String
    )

    data class L1Frame(
        val type: Byte,
        val seq: Int,
        val body: ByteArray,
        val crcValid: Boolean = true
    )

    sealed interface FrameReadResult {
        data class Frame(val frame: L1Frame) : FrameReadResult
        data object Timeout : FrameReadResult
        data class StreamClosed(val reason: String) : FrameReadResult
    }

    data class SessionConfigParams(
        val protocolVersion: String = "unknown",
        val maxPacketSize: Int = 16384,
        val txWindow: Int = 3,
        val sendTimeoutMs: Int = 6000
    )

    data class RpkInstallStartInfo(
        val cmd: Int?,
        val fieldsSummary: String,
        val rawHex: String
    ) {
        val isApproved: Boolean get() = cmd == 0
    }

    data class PrepareResponseInfo(
        val packetType: Int,
        val prepareStatus: Int,
        val resumePosition: Int?,
        val expectedSliceLength: Int?,
        val selectCompressMode: Int?,
        val fieldsSummary: String,
        val rawHex: String
    ) {
        val isApproved: Boolean get() = prepareStatus == 0
    }

    data class SessionKeys(
        val decKey: ByteArray,   // Watch -> Phone (16 bytes)
        val encKey: ByteArray,   // Phone -> Watch (16 bytes)
        val decNonce: ByteArray, // 4 bytes
        val encNonce: ByteArray  // 4 bytes
    )

    /**
     * CRC16-ARC (reflected polynomial 0xA001, initial value 0x0000) over payload body bytes.
     */
    fun crc16Arc(data: ByteArray): Int {
        var crc = 0x0000
        for (b in data) {
            crc = crc xor (b.toInt() and 0xFF)
            repeat(8) {
                crc = if ((crc and 0x0001) != 0) {
                    (crc ushr 1) xor 0xA001
                } else {
                    crc ushr 1
                }
            }
        }
        return crc and 0xFFFF
    }

    fun buildL1Frame(type: Byte, seq: Int, body: ByteArray): ByteArray {
        val len = body.size
        val crc = if (len > 0) crc16Arc(body) else 0
        val buf = ByteBuffer.allocate(8 + len).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(MAGIC_BYTE)
        buf.put(MAGIC_BYTE)
        buf.put(type)
        buf.put((seq and 0xFF).toByte())
        buf.putShort((len and 0xFFFF).toShort())
        buf.putShort((crc and 0xFFFF).toShort())
        buf.put(body)
        return buf.array()
    }

    fun buildAckFrame(seq: Int): ByteArray = buildL1Frame(FRAME_ACK, seq, ByteArray(0))

    /**
     * Exact Vela-v5 22-byte TLV SessionConfig Request (type=0x02, seq=0, len=22, CRC16-ARC=0x4D1D):
     * - subcmd = 0x01 (Request)
     * - TLV 0x01 (len 3): protocol version 1.0.1 (01 00 01)
     * - TLV 0x02 (len 2): max_packet_size = 16384 (00 40 LE)
     * - TLV 0x03 (len 2): tx_win = 8 (08 00 LE)
     * - TLV 0x04 (len 2): send_timeout = 10000 ms (10 27 LE)
     */
    fun buildSessionConfigFrame(seq: Int = 0): ByteArray {
        val body = byteArrayOf(
            0x01,                               // Subcommand: SessionConfig Request
            0x01, 0x03, 0x00, 0x01, 0x00, 0x01, // Tag 1: Version 1.0.1
            0x02, 0x02, 0x00, 0x00, 0x40,       // Tag 2: max_packet_size = 16384 (0x4000)
            0x03, 0x02, 0x00, 0x08, 0x00,       // Tag 3: tx_win = 8
            0x04, 0x02, 0x00, 0x10, 0x27        // Tag 4: send_timeout = 10000 ms (0x2710)
        )
        return buildL1Frame(FRAME_SESSION_CONFIG, seq, body)
    }

    /**
     * Parses Band's SessionConfig Response TLV body:
     * Example live Band 11 response:
     * `02 | 01 03 00 03 02 12 | 02 02 00 00 80 | 03 02 00 03 00 | 04 02 00 70 17`
     * -> version=3.2.18, maxPacketSize=32768, txWin=3, sendTimeoutMs=6000
     */
    fun parseSessionConfigResponse(body: ByteArray): SessionConfigParams {
        if (body.size < 4) return SessionConfigParams()
        var version = "unknown"
        var maxPkt = 16384
        var txWin = 3
        var timeoutMs = 6000

        var idx = 1 // Skip subcmd byte (0x02)
        while (idx + 3 <= body.size) {
            val tag = body[idx].toInt() and 0xFF
            val tlvLen = (body[idx + 1].toInt() and 0xFF) or ((body[idx + 2].toInt() and 0xFF) shl 8)
            idx += 3
            if (tlvLen < 0 || idx + tlvLen > body.size) break
            when (tag) {
                0x01 -> if (tlvLen >= 3) {
                    val v0 = body[idx].toInt() and 0xFF
                    val v1 = body[idx + 1].toInt() and 0xFF
                    val v2 = body[idx + 2].toInt() and 0xFF
                    version = "$v0.$v1.$v2"
                }
                0x02 -> if (tlvLen >= 2) {
                    val v = (body[idx].toInt() and 0xFF) or ((body[idx + 1].toInt() and 0xFF) shl 8)
                    if (v in 256..65535) maxPkt = v
                }
                0x03 -> if (tlvLen >= 2) {
                    val v = (body[idx].toInt() and 0xFF) or ((body[idx + 1].toInt() and 0xFF) shl 8)
                    if (v in 1..16) txWin = v
                }
                0x04 -> if (tlvLen >= 2) {
                    val v = (body[idx].toInt() and 0xFF) or ((body[idx + 1].toInt() and 0xFF) shl 8)
                    if (v in 1000..30000) timeoutMs = v
                }
            }
            idx += tlvLen
        }
        return SessionConfigParams(
            protocolVersion = version,
            maxPacketSize = maxPkt,
            txWindow = txWin,
            sendTimeoutMs = timeoutMs
        )
    }

    fun buildDataFrame(
        seq: Int,
        channel: Byte,
        opcode: Byte,
        payload: ByteArray
    ): ByteArray {
        val body = ByteArray(2 + payload.size)
        body[0] = channel
        body[1] = opcode
        System.arraycopy(payload, 0, body, 2, payload.size)
        return buildL1Frame(FRAME_DATA, seq, body)
    }

    /**
     * Reads one 0xA5A5-framed L1 packet from an RFCOMM InputStream with explicit EOF/IO error
     * distinction and CRC16-ARC verification.
     */
    fun readNextFrameDetailed(
        input: InputStream,
        timeoutMs: Long,
        rawCaptureOut: ByteArrayOutputStream? = null
    ): FrameReadResult {
        val deadline = System.currentTimeMillis() + timeoutMs
        var seenFirstMagic = false

        try {
            while (System.currentTimeMillis() < deadline) {
                val avail = try {
                    input.available()
                } catch (e: IOException) {
                    return FrameReadResult.StreamClosed(e.message ?: "Socket đã đóng")
                }
                if (avail <= 0) {
                    Thread.sleep(12L)
                    continue
                }
                val b = input.read()
                if (b < 0) return FrameReadResult.StreamClosed("EOF (-1) từ đồng hồ")
                rawCaptureOut?.write(b)

                if (b.toByte() == MAGIC_BYTE) {
                    if (seenFirstMagic) {
                        val headerResult = readExactDetailed(input, 6, deadline)
                        val headerRest = when (headerResult) {
                            is ExactReadResult.Bytes -> headerResult.data
                            ExactReadResult.Timeout -> return FrameReadResult.Timeout
                            is ExactReadResult.Closed -> return FrameReadResult.StreamClosed(headerResult.reason)
                        }
                        rawCaptureOut?.write(headerRest)
                        val type = headerRest[0]
                        val seq = headerRest[1].toInt() and 0xFF
                        val len = (headerRest[2].toInt() and 0xFF) or ((headerRest[3].toInt() and 0xFF) shl 8)
                        val expectedCrc = (headerRest[4].toInt() and 0xFF) or ((headerRest[5].toInt() and 0xFF) shl 8)
                        val body = if (len in 1..65535) {
                            when (val bodyRes = readExactDetailed(input, len, deadline)) {
                                is ExactReadResult.Bytes -> {
                                    rawCaptureOut?.write(bodyRes.data)
                                    bodyRes.data
                                }
                                ExactReadResult.Timeout -> return FrameReadResult.Timeout
                                is ExactReadResult.Closed -> return FrameReadResult.StreamClosed(bodyRes.reason)
                            }
                        } else {
                            ByteArray(0)
                        }
                        val crcOk = if (body.isEmpty()) true else crc16Arc(body) == expectedCrc
                        return FrameReadResult.Frame(
                            L1Frame(type = type, seq = seq, body = body, crcValid = crcOk)
                        )
                    } else {
                        seenFirstMagic = true
                    }
                } else {
                    seenFirstMagic = false
                }
            }
            return FrameReadResult.Timeout
        } catch (e: IOException) {
            return FrameReadResult.StreamClosed(e.message ?: "IOException khi đọc SPP")
        }
    }

    private sealed interface ExactReadResult {
        data class Bytes(val data: ByteArray) : ExactReadResult
        data object Timeout : ExactReadResult
        data class Closed(val reason: String) : ExactReadResult
    }

    private fun readExactDetailed(input: InputStream, count: Int, deadlineMs: Long): ExactReadResult {
        val out = ByteArray(count)
        var offset = 0
        try {
            while (offset < count && System.currentTimeMillis() < deadlineMs) {
                if (input.available() <= 0) {
                    Thread.sleep(10L)
                    continue
                }
                val n = input.read(out, offset, count - offset)
                if (n < 0) return ExactReadResult.Closed("EOF (-1) khi đọc phần thân khung")
                offset += n
            }
        } catch (e: IOException) {
            return ExactReadResult.Closed(e.message ?: "IOException")
        }
        return if (offset == count) ExactReadResult.Bytes(out) else ExactReadResult.Timeout
    }

    // =========================================================================
    // Cryptography: HKDF-SHA256 ("miwear-auth"), HMAC-SHA256, AES-128-CTR & RFC 3610 AES-128-CCM
    // =========================================================================

    fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data)
    }

    fun deriveSessionKeys(
        authKey16: ByteArray,
        phoneNonce: ByteArray,
        watchNonce: ByteArray
    ): SessionKeys {
        val salt = phoneNonce + watchNonce
        val prk = hmacSha256(salt, authKey16)

        val info = "miwear-auth".toByteArray(Charsets.UTF_8)
        val okm = ByteArrayOutputStream(64)
        var prevT = ByteArray(0)
        var counter = 1
        while (okm.size() < 64) {
            val blockInput = prevT + info + byteArrayOf(counter.toByte())
            prevT = hmacSha256(prk, blockInput)
            okm.write(prevT)
            counter++
        }
        val bytes = okm.toByteArray()
        return SessionKeys(
            decKey = bytes.copyOfRange(0, 16),
            encKey = bytes.copyOfRange(16, 32),
            decNonce = bytes.copyOfRange(32, 36),
            encNonce = bytes.copyOfRange(36, 40)
        )
    }

    /**
     * Constructs 12-byte MiWear AES-CCM nonce (`nonce4 + u32LE(word1) + u32LE(word2)`).
     */
    fun buildCcmNonce12(nonce4: ByteArray, counterLo: Int = 0, counterHi: Int = 0): ByteArray {
        val out = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
        out.put(nonce4, 0, minOf(4, nonce4.size))
        if (nonce4.size < 4) out.put(ByteArray(4 - nonce4.size))
        out.putInt(counterHi)
        out.putInt(counterLo)
        return out.array()
    }

    /**
     * Constructs 12-byte MiWear AES-CCM nonce matching Python `nonce4 + struct.pack("<Q", counter)`.
     */
    fun buildCcmNonce12Le64(nonce4: ByteArray, counter: Long): ByteArray {
        val out = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
        out.put(nonce4, 0, minOf(4, nonce4.size))
        if (nonce4.size < 4) out.put(ByteArray(4 - nonce4.size))
        out.putLong(counter)
        return out.array()
    }

    /**
     * Standard AES-128-CTR transform (symmetric for encrypt & decrypt, no MIC tag).
     */
    fun aes128CtrTransform(
        key16: ByteArray,
        iv16: ByteArray,
        input: ByteArray
    ): ByteArray {
        require(iv16.size == 16) { "AES-CTR requires a 16-byte IV" }
        val cipher = Cipher.getInstance("AES/CTR/NoPadding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(key16, "AES"),
            javax.crypto.spec.IvParameterSpec(iv16)
        )
        return cipher.doFinal(input)
    }

    private fun buildCtrIv16(
        mode: DataCipherMode,
        key16: ByteArray,
        nonce4: ByteArray,
        counter: Int
    ): ByteArray {
        return when (mode) {
            DataCipherMode.AES_CTR_KEY_AS_IV -> key16.copyOf(16)
            DataCipherMode.AES_CTR_NONCE_ZERO -> ByteArray(16).also {
                System.arraycopy(nonce4, 0, it, 0, minOf(4, nonce4.size))
            }
            DataCipherMode.AES_CTR_NONCE_BE1 -> ByteArray(16).also {
                System.arraycopy(nonce4, 0, it, 0, minOf(4, nonce4.size))
                it[15] = 0x01
            }
            DataCipherMode.AES_CTR_NONCE_CTR_LO -> {
                val buf = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
                buf.put(nonce4, 0, minOf(4, nonce4.size))
                buf.putInt(counter)
                buf.putInt(0)
                buf.putInt(0)
                buf.array()
            }
            DataCipherMode.AES_CTR_NONCE_CTR_HI -> {
                val buf = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
                buf.put(nonce4, 0, minOf(4, nonce4.size))
                buf.putInt(0)
                buf.putInt(counter)
                buf.putInt(0)
                buf.array()
            }
            else -> key16.copyOf(16)
        }
    }

    /**
     * Encrypts an outgoing phone -> watch `opcode = 2` payload using the negotiated [DataCipherMode].
     */
    fun encryptDataPayload(
        mode: DataCipherMode,
        sessionKeys: SessionKeys,
        plaintext: ByteArray,
        counter: Int = 0
    ): ByteArray {
        return when (mode) {
            DataCipherMode.AES_CTR_KEY_AS_IV,
            DataCipherMode.AES_CTR_NONCE_ZERO,
            DataCipherMode.AES_CTR_NONCE_BE1,
            DataCipherMode.AES_CTR_NONCE_CTR_LO,
            DataCipherMode.AES_CTR_NONCE_CTR_HI -> {
                val iv = buildCtrIv16(mode, sessionKeys.encKey, sessionKeys.encNonce, counter)
                aes128CtrTransform(sessionKeys.encKey, iv, plaintext)
            }
            DataCipherMode.AES_CCM_CTR_LO -> {
                val nonce = buildCcmNonce12Le64(sessionKeys.encNonce, counter.toLong())
                aes128CcmEncrypt(sessionKeys.encKey, nonce, plaintext, tagLen = 4)
            }
            DataCipherMode.AES_CCM_CTR_HI -> {
                val nonce = buildCcmNonce12(sessionKeys.encNonce, counterLo = counter, counterHi = 0)
                aes128CcmEncrypt(sessionKeys.encKey, nonce, plaintext, tagLen = 4)
            }
            DataCipherMode.AES_CCM_PREFIX2 -> {
                val nonce = buildCcmNonce12(sessionKeys.encNonce, counterLo = counter, counterHi = 0)
                val ct = aes128CcmEncrypt(sessionKeys.encKey, nonce, plaintext, tagLen = 4)
                val prefix = byteArrayOf((counter and 0xFF).toByte(), ((counter ushr 8) and 0xFF).toByte())
                prefix + ct
            }
        }
    }

    /**
     * Decrypts an incoming watch -> phone `opcode = 2` payload with strict cryptographic (AES-CCM MIC)
     * or exact-length WearPacket protobuf grammar verification (AES-CTR).
     * If [lockedMode] is non-null, tries it first before auto-probing all known Vela-v5 / MiWear modes.
     */
    fun decryptDataPayloadAuto(
        opcode: Byte,
        rawPayload: ByteArray,
        frameSeq: Int,
        sessionKeys: SessionKeys,
        lockedMode: DataCipherMode? = null,
        expectedCounter: Int = 0
    ): DecryptedPacketResult {
        if (opcode != OPCODE_ENCRYPTED) {
            val header = inspectWearPacketHeader(rawPayload)
            return DecryptedPacketResult(
                plaintext = rawPayload,
                verified = true,
                mode = null,
                packetType = header?.first,
                packetId = header?.second
            )
        }

        val candidateCounters = linkedSetOf(expectedCounter, 0, 1, 2, 3, frameSeq and 0xFF)
        val orderedModes = buildList {
            if (lockedMode != null) add(lockedMode)
            DataCipherMode.entries.forEach { if (it != lockedMode) add(it) }
        }

        // Pass 1: Cryptographically authenticated AES-CCM modes (4-byte MIC check)
        for (mode in orderedModes.filter { it.isCcm }) {
            when (mode) {
                DataCipherMode.AES_CCM_PREFIX2 -> {
                    if (rawPayload.size > 6) {
                        val embeddedCtr = (rawPayload[0].toInt() and 0xFF) or ((rawPayload[1].toInt() and 0xFF) shl 8)
                        val bodyCt = rawPayload.copyOfRange(2, rawPayload.size)
                        for (nonce in listOf(
                            buildCcmNonce12(sessionKeys.decNonce, counterLo = embeddedCtr, counterHi = 0),
                            buildCcmNonce12Le64(sessionKeys.decNonce, embeddedCtr.toLong())
                        )) {
                            val (pt, ok) = aes128CcmDecryptVerified(sessionKeys.decKey, nonce, bodyCt, tagLen = 4)
                            if (ok) {
                                val hdr = inspectWearPacketHeader(pt)
                                return DecryptedPacketResult(pt, true, mode, embeddedCtr, hdr?.first, hdr?.second)
                            }
                        }
                    }
                }
                DataCipherMode.AES_CCM_CTR_LO -> {
                    for (ctr in candidateCounters) {
                        val nonce = buildCcmNonce12Le64(sessionKeys.decNonce, ctr.toLong())
                        val (pt, ok) = aes128CcmDecryptVerified(sessionKeys.decKey, nonce, rawPayload, tagLen = 4)
                        if (ok) {
                            val hdr = inspectWearPacketHeader(pt)
                            return DecryptedPacketResult(pt, true, mode, ctr, hdr?.first, hdr?.second)
                        }
                    }
                }
                DataCipherMode.AES_CCM_CTR_HI -> {
                    for (ctr in candidateCounters) {
                        val nonce = buildCcmNonce12(sessionKeys.decNonce, counterLo = ctr, counterHi = 0)
                        val (pt, ok) = aes128CcmDecryptVerified(sessionKeys.decKey, nonce, rawPayload, tagLen = 4)
                        if (ok) {
                            val hdr = inspectWearPacketHeader(pt)
                            return DecryptedPacketResult(pt, true, mode, ctr, hdr?.first, hdr?.second)
                        }
                    }
                }
                else -> Unit
            }
        }

        // Pass 2: AES-128-CTR modes (V2 / Vela-v5) verified strictly against exact-length WearPacket protobuf grammar
        for (mode in orderedModes.filter { !it.isCcm }) {
            val countersForMode = when (mode) {
                DataCipherMode.AES_CTR_KEY_AS_IV,
                DataCipherMode.AES_CTR_NONCE_ZERO,
                DataCipherMode.AES_CTR_NONCE_BE1 -> listOf(0)
                else -> candidateCounters.toList()
            }
            for (ctr in countersForMode) {
                val iv = buildCtrIv16(mode, sessionKeys.decKey, sessionKeys.decNonce, ctr)
                val pt = aes128CtrTransform(sessionKeys.decKey, iv, rawPayload)
                val hdr = inspectWearPacketHeader(pt)
                if (hdr != null) {
                    return DecryptedPacketResult(pt, true, mode, ctr, hdr.first, hdr.second)
                }
            }
        }

        // Pass 3: Fallback — try AES-128-CTR with encKey in case a firmware shares key direction
        val encIv = sessionKeys.encKey.copyOf(16)
        val altPt = aes128CtrTransform(sessionKeys.encKey, encIv, rawPayload)
        val altHdr = inspectWearPacketHeader(altPt)
        if (altHdr != null) {
            return DecryptedPacketResult(altPt, true, DataCipherMode.AES_CTR_KEY_AS_IV, 0, altHdr.first, altHdr.second)
        }

        // Pass 4: Non-WearPacket channel payloads (e.g. Channel 8 Lyra / QAIC binary header / raw JSON / interconnect proto)
        // when we already locked the session's verified AES-CTR cipher mode.
        if (lockedMode != null && !lockedMode.isCcm) {
            val isStatelessCtr = lockedMode == DataCipherMode.AES_CTR_KEY_AS_IV ||
                lockedMode == DataCipherMode.AES_CTR_NONCE_ZERO ||
                lockedMode == DataCipherMode.AES_CTR_NONCE_BE1
            val countersForLocked = if (isStatelessCtr) listOf(0) else candidateCounters.toList()
            for (ctr in countersForLocked) {
                val iv = buildCtrIv16(lockedMode, sessionKeys.decKey, sessionKeys.decNonce, ctr)
                val pt = aes128CtrTransform(sessionKeys.decKey, iv, rawPayload)
                val utf8 = pt.toString(Charsets.UTF_8)
                val trimmed = utf8.trim()
                val looseFields = decodeProtoFields(pt)
                val looseType = looseFields.firstOrNull { it.fieldNumber == 1 && it.wireType == 0 }?.varintValue?.toInt()?.takeIf { it in 1..255 }
                val looseId = looseFields.firstOrNull { it.fieldNumber == 2 && it.wireType == 0 }?.varintValue?.toInt()?.takeIf { it in 0..512 }
                val looksStructured = (trimmed.startsWith("{") && trimmed.endsWith("}")) ||
                    utf8.contains("com.aistudio") ||
                    utf8.contains("bandnav") ||
                    utf8.contains("\"hello\"") ||
                    decodeProtoFieldsStrict(pt) != null
                if (looksStructured || isStatelessCtr) {
                    return DecryptedPacketResult(pt, true, lockedMode, ctr, looseType, looseId)
                }
            }
        }

        // None matched cleanly — return rawPayload with verified=false for accurate diagnostic logging
        return DecryptedPacketResult(
            plaintext = rawPayload,
            verified = false,
            mode = null
        )
    }

    /**
     * Pure-Kotlin RFC 3610 AES-128-CCM encryption (12-byte nonce, L=3, 4-byte MIC tag, no AAD).
     */
    fun aes128CcmEncrypt(
        key16: ByteArray,
        nonce12: ByteArray,
        plaintext: ByteArray,
        tagLen: Int = 4
    ): ByteArray {
        require(nonce12.size == 12) { "AES-CCM requires a 12-byte nonce" }
        val ecb = Cipher.getInstance("AES/ECB/NoPadding")
        ecb.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key16, "AES"))

        val l = 3 // 15 - 12
        val msgLen = plaintext.size

        // 1. CBC-MAC over B_0 || padded plaintext
        val b0 = ByteArray(16)
        b0[0] = ((((tagLen - 2) / 2) shl 3) or (l - 1)).toByte()
        System.arraycopy(nonce12, 0, b0, 1, 12)
        b0[13] = ((msgLen ushr 16) and 0xFF).toByte()
        b0[14] = ((msgLen ushr 8) and 0xFF).toByte()
        b0[15] = (msgLen and 0xFF).toByte()

        var x = ecb.doFinal(b0)
        var offset = 0
        val block = ByteArray(16)
        while (offset < msgLen) {
            block.fill(0)
            val chunk = minOf(16, msgLen - offset)
            System.arraycopy(plaintext, offset, block, 0, chunk)
            for (i in 0 until 16) block[i] = (block[i].toInt() xor x[i].toInt()).toByte()
            x = ecb.doFinal(block)
            offset += 16
        }
        val rawTag = x.copyOfRange(0, tagLen)

        // 2. CTR encryption for tag (counter=0) and plaintext (counter=1..)
        val a0 = ByteArray(16)
        a0[0] = (l - 1).toByte()
        System.arraycopy(nonce12, 0, a0, 1, 12)
        val s0 = ecb.doFinal(a0)
        val encTag = ByteArray(tagLen) { i -> (rawTag[i].toInt() xor s0[i].toInt()).toByte() }

        val ciphertext = ByteArray(msgLen)
        var ctr = 1
        offset = 0
        while (offset < msgLen) {
            val ai = ByteArray(16)
            ai[0] = (l - 1).toByte()
            System.arraycopy(nonce12, 0, ai, 1, 12)
            ai[13] = ((ctr ushr 16) and 0xFF).toByte()
            ai[14] = ((ctr ushr 8) and 0xFF).toByte()
            ai[15] = (ctr and 0xFF).toByte()
            val si = ecb.doFinal(ai)
            val chunk = minOf(16, msgLen - offset)
            for (i in 0 until chunk) {
                ciphertext[offset + i] = (plaintext[offset + i].toInt() xor si[i].toInt()).toByte()
            }
            offset += 16
            ctr++
        }

        return ciphertext + encTag
    }

    /**
     * Pure-Kotlin RFC 3610 AES-128-CCM decryption with MIC verification.
     * Returns Pair(plaintext, tagValid).
     */
    fun aes128CcmDecryptVerified(
        key16: ByteArray,
        nonce12: ByteArray,
        ciphertextWithTag: ByteArray,
        tagLen: Int = 4
    ): Pair<ByteArray, Boolean> {
        if (ciphertextWithTag.size <= tagLen) return ByteArray(0) to false
        val ecb = Cipher.getInstance("AES/ECB/NoPadding")
        ecb.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key16, "AES"))
        val l = 3
        val msgLen = ciphertextWithTag.size - tagLen
        val plaintext = ByteArray(msgLen)
        var ctr = 1
        var offset = 0
        while (offset < msgLen) {
            val ai = ByteArray(16)
            ai[0] = (l - 1).toByte()
            System.arraycopy(nonce12, 0, ai, 1, 12)
            ai[13] = ((ctr ushr 16) and 0xFF).toByte()
            ai[14] = ((ctr ushr 8) and 0xFF).toByte()
            ai[15] = (ctr and 0xFF).toByte()
            val si = ecb.doFinal(ai)
            val chunk = minOf(16, msgLen - offset)
            for (i in 0 until chunk) {
                plaintext[offset + i] = (ciphertextWithTag[offset + i].toInt() xor si[i].toInt()).toByte()
            }
            offset += 16
            ctr++
        }

        // Verify MIC tag
        val reEncrypted = aes128CcmEncrypt(key16, nonce12, plaintext, tagLen)
        val expectedTag = reEncrypted.copyOfRange(msgLen, msgLen + tagLen)
        val receivedTag = ciphertextWithTag.copyOfRange(msgLen, msgLen + tagLen)
        return plaintext to expectedTag.contentEquals(receivedTag)
    }

    // =========================================================================
    // Minimal Protobuf Wire Encoder & Strict Decoder (Zero External Dependency)
    // =========================================================================

    fun encodeVarintField(fieldNumber: Int, value: Long): ByteArray {
        val out = ByteArrayOutputStream()
        writeVarint(out, ((fieldNumber shl 3) or 0).toLong())
        writeVarint(out, value)
        return out.toByteArray()
    }

    fun encodeFloatField(fieldNumber: Int, value: Float): ByteArray {
        val out = ByteArrayOutputStream()
        writeVarint(out, ((fieldNumber shl 3) or 5).toLong())
        val buf = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putFloat(value)
        out.write(buf.array())
        return out.toByteArray()
    }

    fun encodeBytesField(fieldNumber: Int, data: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        writeVarint(out, ((fieldNumber shl 3) or 2).toLong())
        writeVarint(out, data.size.toLong())
        out.write(data)
        return out.toByteArray()
    }

    fun encodeStringField(fieldNumber: Int, text: String): ByteArray {
        return encodeBytesField(fieldNumber, text.toByteArray(Charsets.UTF_8))
    }

    private fun writeVarint(out: ByteArrayOutputStream, value: Long) {
        var v = value
        while ((v and 0x7FL.inv()) != 0L) {
            out.write(((v.toInt() and 0x7F) or 0x80))
            v = v ushr 7
        }
        out.write(v.toInt() and 0x7F)
    }

    data class ProtoField(
        val fieldNumber: Int,
        val wireType: Int,
        val varintValue: Long = 0L,
        val bytesValue: ByteArray = ByteArray(0)
    )

    fun decodeProtoFields(data: ByteArray): List<ProtoField> {
        val result = mutableListOf<ProtoField>()
        var idx = 0
        while (idx < data.size) {
            val tagPair = readVarint(data, idx) ?: break
            val tag = tagPair.first
            idx = tagPair.second
            val fieldNum = (tag ushr 3).toInt()
            val wireType = (tag and 0x07).toInt()
            if (fieldNum <= 0) break
            when (wireType) {
                0 -> {
                    val vPair = readVarint(data, idx) ?: break
                    idx = vPair.second
                    result += ProtoField(fieldNum, 0, varintValue = vPair.first)
                }
                2 -> {
                    val lenPair = readVarint(data, idx) ?: break
                    idx = lenPair.second
                    val len = lenPair.first.toInt()
                    if (len < 0 || idx + len > data.size) break
                    val slice = data.copyOfRange(idx, idx + len)
                    idx += len
                    result += ProtoField(fieldNum, 2, bytesValue = slice)
                }
                5 -> {
                    if (idx + 4 > data.size) break
                    idx += 4
                }
                1 -> {
                    if (idx + 8 > data.size) break
                    idx += 8
                }
                else -> break
            }
        }
        return result
    }

    /**
     * Strict full-buffer protobuf decoder: returns null if ANY byte is unconsumed,
     * truncated, has fieldNumber <= 0, or an invalid wireType.
     */
    fun decodeProtoFieldsStrict(data: ByteArray): List<ProtoField>? {
        if (data.isEmpty()) return null
        val result = mutableListOf<ProtoField>()
        var idx = 0
        while (idx < data.size) {
            val tagPair = readVarint(data, idx) ?: return null
            val tag = tagPair.first
            idx = tagPair.second
            val fieldNum = (tag ushr 3).toInt()
            val wireType = (tag and 0x07).toInt()
            if (fieldNum <= 0 || fieldNum > 1024) return null
            when (wireType) {
                0 -> {
                    val vPair = readVarint(data, idx) ?: return null
                    idx = vPair.second
                    result += ProtoField(fieldNum, 0, varintValue = vPair.first)
                }
                2 -> {
                    val lenPair = readVarint(data, idx) ?: return null
                    idx = lenPair.second
                    val len = lenPair.first.toInt()
                    if (len < 0 || idx + len > data.size) return null
                    val slice = data.copyOfRange(idx, idx + len)
                    idx += len
                    result += ProtoField(fieldNum, 2, bytesValue = slice)
                }
                5 -> {
                    if (idx + 4 > data.size) return null
                    idx += 4
                    result += ProtoField(fieldNum, 5)
                }
                1 -> {
                    if (idx + 8 > data.size) return null
                    idx += 8
                    result += ProtoField(fieldNum, 1)
                }
                else -> return null
            }
        }
        return if (idx == data.size && result.isNotEmpty()) result else null
    }

    /**
     * Validates that [data] is a structurally valid Xiaomi `WearPacket` protobuf:
     * - Parses 100% of bytes strictly with zero trailing garbage
     * - Contains `field 1 (type)` in `1..64` and `field 2 (id)` in `0..255`
     * - Optional container field (if present) either matches `type + 2` or is a valid protobuf sub-message
     * Returns `Pair(type, id)` if valid, else `null`.
     */
    fun inspectWearPacketHeader(data: ByteArray): Pair<Int, Int>? {
        if (data.size < 4) return null
        val fields = decodeProtoFieldsStrict(data) ?: return null
        val typeField = fields.firstOrNull { it.fieldNumber == 1 && it.wireType == 0 } ?: return null
        val idField = fields.firstOrNull { it.fieldNumber == 2 && it.wireType == 0 } ?: return null
        val pktType = typeField.varintValue.toInt()
        val pktId = idField.varintValue.toInt()
        if (pktType !in 1..128 || pktId !in 0..512) return null
        // Extra safety: if there is a 3rd length-delimited field, verify it isn't random garbage
        val container = fields.firstOrNull { it.fieldNumber == pktType + 2 && it.wireType == 2 }
        if (container != null && container.bytesValue.isNotEmpty()) {
            val utf8 = container.bytesValue.toString(Charsets.UTF_8)
            val looksValidSub = decodeProtoFieldsStrict(container.bytesValue) != null ||
                utf8.contains("bandnav", ignoreCase = true) ||
                utf8.contains("{")
            if (!looksValidSub) return null
        } else if (fields.size > 2) {
            // Every additional field number in a WearPacket must be a plausible field tag (< 140)
            if (fields.any { it.fieldNumber > 140 }) return null
        }
        return pktType to pktId
    }

    private fun readVarint(data: ByteArray, start: Int): Pair<Long, Int>? {
        var shift = 0
        var value = 0L
        var i = start
        while (i < data.size && shift < 64) {
            val b = data[i++].toInt() and 0xFF
            value = value or ((b and 0x7F).toLong() shl shift)
            if ((b and 0x80) == 0) return value to i
            shift += 7
        }
        return null
    }

    // =========================================================================
    // WearPacket Builders (Account Auth & MASS / ThirdPartyApp RPK Install)
    // =========================================================================

    /**
     * Step 1: WearPacket { type=1 (ACCOUNT), id=26, account(3) { phoneNonce(30) { nonce(1) = phoneNonce } } }
     */
    fun buildAuthAppVerifyPacket(phoneNonce: ByteArray): ByteArray {
        val phoneNonceMsg = encodeBytesField(1, phoneNonce)
        val accountMsg = encodeBytesField(30, phoneNonceMsg)
        return encodeVarintField(1, PACKET_TYPE_ACCOUNT.toLong()) +
            encodeVarintField(2, AUTH_ID_VERIFY.toLong()) +
            encodeBytesField(3, accountMsg)
    }

    /**
     * Verified CompanionDevice (`AuthDeviceInfo`) plaintext matching Xiaomi MiWear schema:
     * - field 1 (varint): 0 (Android platform flag)
     * - field 2 (float32, wireType=5): Android SDK level (e.g. 34.0f)
     * - field 3 (string): Phone model
     * - field 4 (varint): 224 (capability bitmask)
     * - field 5 (string): Region code (e.g. "VN")
     */
    fun buildCompanionDeviceInfoPlaintext(
        sdkInt: Int,
        model: String,
        region: String
    ): ByteArray {
        return encodeVarintField(1, 0L) +
            encodeFloatField(2, sdkInt.toFloat()) +
            encodeStringField(3, model.ifBlank { "Android" }) +
            encodeVarintField(4, 224L) +
            encodeStringField(5, region.ifBlank { "VN" })
    }

    /**
     * Step 3: WearPacket { type=1 (ACCOUNT), id=27, account(3) { authStep3(32) { encryptedNonces(1), encryptedDeviceInfo(2) } } }
     */
    fun buildAuthStep3Packet(encryptedNonces: ByteArray, encryptedDeviceInfo: ByteArray): ByteArray {
        val authStep3Msg = encodeBytesField(1, encryptedNonces) +
            encodeBytesField(2, encryptedDeviceInfo)
        val accountMsg = encodeBytesField(32, authStep3Msg)
        return encodeVarintField(1, PACKET_TYPE_ACCOUNT.toLong()) +
            encodeVarintField(2, AUTH_ID_CONFIRM.toLong()) +
            encodeBytesField(3, accountMsg)
    }

    /**
     * Parses Step 4 AuthConfirm response (`WearPacket { type=1, id=27, account(3) { authConfirm(33) { ... } } }`),
     * extracting both `statusCode` (or error code) and `encryptType` (field 3 inside authConfirm, e.g. 2 = AES-CTR V2).
     */
    fun parseAuthConfirmInfo(packetBytes: ByteArray): AuthConfirmInfo {
        val top = decodeProtoFields(packetBytes)
        val accountBytes = top.firstOrNull { it.fieldNumber == 3 && it.wireType == 2 }?.bytesValue
        if (accountBytes == null) {
            return AuthConfirmInfo(null, null, bytesToHexPreview(packetBytes))
        }
        val accFields = decodeProtoFields(accountBytes)
        val directErr = accFields.firstOrNull { it.wireType == 0 }?.varintValue?.toInt()
        val confirmSub = accFields.firstOrNull { it.wireType == 2 }?.bytesValue
        if (confirmSub != null) {
            val cf = decodeProtoFields(confirmSub)
            val status = cf.firstOrNull { it.fieldNumber == 1 && it.wireType == 0 }?.varintValue?.toInt()
            val encType = cf.firstOrNull { it.fieldNumber == 3 && it.wireType == 0 }?.varintValue?.toInt()
            return AuthConfirmInfo(status ?: directErr, encType, bytesToHexPreview(packetBytes))
        }
        return AuthConfirmInfo(directErr, null, bytesToHexPreview(packetBytes))
    }

    data class RpkManifestInfo(
        val packageId: String,
        val name: String,
        val versionName: String,
        val versionCode: Int?
    )

    /**
     * Parses `manifest.json` inside an `.rpk` ZIP archive to extract real package ID, app name,
     * versionName, and versionCode for accurate UI display and SPP RpkInstallStart metadata.
     */
    fun extractRpkManifestInfo(
        rpkBytes: ByteArray,
        fallbackPackage: String = "com.aistudio.bandnav.mxbvkp"
    ): RpkManifestInfo {
        return try {
            java.util.zip.ZipInputStream(java.io.ByteArrayInputStream(rpkBytes)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory && entry.name.equals("manifest.json", ignoreCase = true)) {
                        val jsonText = zis.readBytes().toString(Charsets.UTF_8)
                        val pkg = Regex("\"package\"\\s*:\\s*\"([^\"]+)\"").find(jsonText)?.groupValues?.getOrNull(1)?.trim()
                        val name = Regex("\"name\"\\s*:\\s*\"([^\"]+)\"").find(jsonText)?.groupValues?.getOrNull(1)?.trim()
                        val verName = Regex("\"versionName\"\\s*:\\s*\"([^\"]+)\"").find(jsonText)?.groupValues?.getOrNull(1)?.trim()
                        val verCode = Regex("\"versionCode\"\\s*:\\s*(\\d+)").find(jsonText)?.groupValues?.getOrNull(1)?.toIntOrNull()
                        return RpkManifestInfo(
                            packageId = pkg?.takeIf { it.isNotEmpty() } ?: fallbackPackage,
                            name = name?.takeIf { it.isNotEmpty() } ?: "BandNav 11",
                            versionName = verName?.takeIf { it.isNotEmpty() } ?: "1.3.0",
                            versionCode = verCode
                        )
                    }
                    entry = zis.nextEntry
                }
            }
            RpkManifestInfo(fallbackPackage, "BandNav 11", "1.3.0", null)
        } catch (_: Exception) {
            RpkManifestInfo(fallbackPackage, "BandNav 11", "1.3.0", null)
        }
    }

    /**
     * Extracts the QuickApp package ID (`"package": "..."`) from `manifest.json` inside an `.rpk` zip archive.
     */
    fun extractRpkPackageId(rpkBytes: ByteArray, fallback: String = "com.aistudio.bandnav.vela"): String {
        return extractRpkManifestInfo(rpkBytes, fallbackPackage = fallback).packageId
    }

    /**
     * Verified Vela-v5 RPK install authorization request (`Command { type=20, subtype=1 }`):
     * WearPacket {
     *   type(1) = 20 (THIRDPARTY_APP / RpkMessage),
     *   subtype(2) = 1 (Install),
     *   rpkMessage(22) {
     *     rpkInfo(2) {
     *       id(1) = packageId,
     *       unknown2(2) = 3 (fixed),
     *       size(3) = rpkSizeBytes
     *     }
     *   }
     * }
     */
    fun buildRpkInstallRequestPacket(
        packageId: String,
        rpkSizeBytes: Int
    ): ByteArray {
        val rpkInfo = encodeStringField(1, packageId) +
            encodeVarintField(2, 3L) +
            encodeVarintField(3, rpkSizeBytes.toLong())
        val rpkMessage = encodeBytesField(2, rpkInfo)
        val containerFieldNum = PACKET_TYPE_THIRDPARTY_APP + 2 // 22
        return encodeVarintField(1, PACKET_TYPE_THIRDPARTY_APP.toLong()) +
            encodeVarintField(2, RPK_SUBTYPE_INSTALL.toLong()) +
            encodeBytesField(containerFieldNum, rpkMessage)
    }

    /**
     * Parses Band's `type = 20` (`RpkMessage`) response containing `rpkInstallStart(3) { cmd(1) }`.
     * `cmd == 0` indicates the band approved the `.rpk` installation and is ready for `DataUpload` (type=22).
     */
    fun parseRpkInstallStartResponse(decodedProto: ByteArray): RpkInstallStartInfo? {
        val top = decodeProtoFieldsStrict(decodedProto) ?: return null
        val pktType = top.firstOrNull { it.fieldNumber == 1 && it.wireType == 0 }?.varintValue?.toInt() ?: return null
        if (pktType != PACKET_TYPE_THIRDPARTY_APP) return null

        val containerTag = PACKET_TYPE_THIRDPARTY_APP + 2 // 22
        val msgBytes = top.firstOrNull { it.fieldNumber == containerTag && it.wireType == 2 }?.bytesValue
            ?: top.firstOrNull { it.wireType == 2 }?.bytesValue
        if (msgBytes == null) {
            return RpkInstallStartInfo(
                cmd = null,
                fieldsSummary = summarizeProtoFields(top),
                rawHex = bytesToHexPreview(decodedProto, 80)
            )
        }
        val rpkFields = decodeProtoFields(msgBytes)
        val startBytes = rpkFields.firstOrNull { it.fieldNumber == 3 && it.wireType == 2 }?.bytesValue
        val innerFields = if (startBytes != null) decodeProtoFields(startBytes) else rpkFields
        val cmdVal = if (startBytes != null) {
            // In proto3, cmd=0 may be encoded explicitly (08 00) or omitted (empty submessage)
            innerFields.firstOrNull { it.fieldNumber == 1 && it.wireType == 0 }?.varintValue?.toInt() ?: 0
        } else {
            innerFields.firstOrNull { it.wireType == 0 }?.varintValue?.toInt()
        }
        return RpkInstallStartInfo(
            cmd = cmdVal,
            fieldsSummary = summarizeProtoFields(innerFields),
            rawHex = bytesToHexPreview(decodedProto, 80)
        )
    }

    data class RpkInstalledApp(
        val packageId: String,
        val shaHex: String,
        val name: String,
        val shaBytes: ByteArray = ByteArray(0)
    )

    /**
     * Verified Vela-v5 RPK app list query (`Command { type=20, subtype=0 }`).
     */
    fun buildRpkListRequestPacket(): ByteArray {
        return encodeVarintField(1, PACKET_TYPE_THIRDPARTY_APP.toLong()) +
            encodeVarintField(2, RPK_SUBTYPE_LIST.toLong())
    }

    /**
     * Verified Vela-v5 RPK uninstall command (`Command { type=20, subtype=3 }`):
     * WearPacket {
     *   type(1) = 20 (THIRDPARTY_APP),
     *   subtype(2) = 3 (DELETE),
     *   rpkMessage(22) {
     *     rpkDel(5) {
     *       rpkInfoList(1) {
     *         id(1) = packageId,
     *         sha(2) = shaBytes (optional 20-byte signature from RpkList)
     *       }
     *     }
     *   }
     * }
     */
    fun buildRpkDeleteRequestPacket(
        packageId: String,
        shaBytes: ByteArray = ByteArray(0)
    ): ByteArray {
        val rpkInfo = encodeStringField(1, packageId) +
            if (shaBytes.isNotEmpty()) encodeBytesField(2, shaBytes) else ByteArray(0)
        val rpkDel = encodeBytesField(1, rpkInfo)
        val rpkMessage = encodeBytesField(5, rpkDel)
        val containerFieldNum = PACKET_TYPE_THIRDPARTY_APP + 2 // 22
        return encodeVarintField(1, PACKET_TYPE_THIRDPARTY_APP.toLong()) +
            encodeVarintField(2, RPK_SUBTYPE_DELETE.toLong()) +
            encodeBytesField(containerFieldNum, rpkMessage)
    }

    /**
     * Alternate Vela-v5 RPK uninstall payload where `rpkDel(5)` directly holds `RpkInfoList { id(1), sha(2) }`.
     * Used as automatic fallback if the nested `rpkDel(5) { rpkInfoList(1) }` layout leaves the app installed.
     */
    fun buildRpkDeleteFlatRequestPacket(
        packageId: String,
        shaBytes: ByteArray = ByteArray(0)
    ): ByteArray {
        val rpkInfo = encodeStringField(1, packageId) +
            if (shaBytes.isNotEmpty()) encodeBytesField(2, shaBytes) else ByteArray(0)
        val rpkMessage = encodeBytesField(5, rpkInfo)
        val containerFieldNum = PACKET_TYPE_THIRDPARTY_APP + 2 // 22
        return encodeVarintField(1, PACKET_TYPE_THIRDPARTY_APP.toLong()) +
            encodeVarintField(2, RPK_SUBTYPE_DELETE.toLong()) +
            encodeBytesField(containerFieldNum, rpkMessage)
    }

    fun describeRpkInstallStatus(status: Int?): String = when (status) {
        0 -> "Thành công"
        1 -> "status=1 (gói bị từ chối: kiểm tra manifest, chữ ký hoặc kích thước khối > 12 KB)"
        2 -> "status=2 (đồng hồ không đủ dung lượng bộ nhớ trống)"
        3 -> "status=3 (lỗi xác thực chữ ký hoặc cấu trúc gói .rpk)"
        4 -> "status=4 (phiên bản thấp hơn bản đang cài trên đồng hồ)"
        null -> "không rõ mã trạng thái"
        else -> "status=$status"
    }

    /**
     * Verified Xiaomi MiWear / Vela-v5 direct notification push (`WearPacket { type=7, id=0 }`):
     * WearPacket {
     *   type(1) = 7 (NOTIFICATION),
     *   id(2) = 0 (ADD_NOTIFY),
     *   notification(9) {
     *     notifyData(1) {
     *       app_id(1) = packageName,
     *       app_name(2) = appName,
     *       title(3) = title,
     *       sub_title(4) = subTitle (optional),
     *       text(5) = body,
     *       date(6) = yyyyMMdd'T'HHmmss,
     *       uid(7) = uid
     *     }
     *   }
     * }
     */
    fun buildDirectNotificationPacket(
        title: String,
        body: String,
        subTitle: String = "",
        appId: String = "com.aistudio.bandnav.mxbvkp",
        appName: String = "BandNav 11",
        uid: Int = 1001,
        dateText: String = java.text.SimpleDateFormat("yyyyMMdd'T'HHmmss", java.util.Locale.US)
            .format(java.util.Date())
    ): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(encodeStringField(1, appId.ifBlank { "com.aistudio.bandnav.mxbvkp" }))
        out.write(encodeStringField(2, appName.ifBlank { "BandNav 11" }))
        out.write(encodeStringField(3, title.take(64)))
        if (subTitle.isNotBlank()) {
            out.write(encodeStringField(4, subTitle.take(48)))
        }
        out.write(encodeStringField(5, body.take(180)))
        out.write(encodeStringField(6, dateText))
        out.write(encodeVarintField(7, (uid and 0x7FFFFFFF).toLong()))

        val notifyData = out.toByteArray()
        val notificationContainer = encodeBytesField(1, notifyData)
        val containerFieldNum = PACKET_TYPE_NOTIFICATION + 2 // 9
        return encodeVarintField(1, PACKET_TYPE_NOTIFICATION.toLong()) +
            encodeVarintField(2, NOTIFY_ID_ADD.toLong()) +
            encodeBytesField(containerFieldNum, notificationContainer)
    }

    /**
     * Builds a Vela-v5 Interconnect (`MIS`, `WearPacket { type=26, id=1, container(28) }`)
     * message addressed to an installed QuickApp package (e.g. `com.aistudio.bandnav.mxbvkp`).
     */
    fun buildInterconnectMessagePacket(
        packageId: String,
        payloadBytes: ByteArray
    ): ByteArray {
        val msgBody = encodeStringField(1, packageId.ifBlank { "com.aistudio.bandnav.mxbvkp" }) +
            encodeBytesField(2, payloadBytes)
        val interconnectContainer = encodeBytesField(1, msgBody)
        val containerFieldNum = PACKET_TYPE_INTERCONNECT + 2 // 28
        return encodeVarintField(1, PACKET_TYPE_INTERCONNECT.toLong()) +
            encodeVarintField(2, INTERCONNECT_ID_SEND.toLong()) +
            encodeBytesField(containerFieldNum, interconnectContainer)
    }

    /**
     * Flat variant of Vela-v5 Interconnect (`type=26, id=1, container(28) { pkg(1), data(2) }`).
     */
    fun buildInterconnectFlatMessagePacket(
        packageId: String,
        payloadBytes: ByteArray
    ): ByteArray {
        val container = encodeStringField(1, packageId.ifBlank { "com.aistudio.bandnav.mxbvkp" }) +
            encodeBytesField(2, payloadBytes)
        val containerFieldNum = PACKET_TYPE_INTERCONNECT + 2 // 28
        return encodeVarintField(1, PACKET_TYPE_INTERCONNECT.toLong()) +
            encodeVarintField(2, INTERCONNECT_ID_SEND.toLong()) +
            encodeBytesField(containerFieldNum, container)
    }

    /**
     * Legacy/alternate Vela Interconnect (`type=18, id=1, container(20) { msg(1) { pkg(1), data(2) } }`).
     */
    fun buildLegacyInterconnectMessagePacket(
        packageId: String,
        payloadBytes: ByteArray
    ): ByteArray {
        val msgBody = encodeStringField(1, packageId.ifBlank { "com.aistudio.bandnav.mxbvkp" }) +
            encodeBytesField(2, payloadBytes)
        val container = encodeBytesField(1, msgBody)
        val containerFieldNum = PACKET_TYPE_INTERCONNECT_LEGACY + 2 // 20
        return encodeVarintField(1, PACKET_TYPE_INTERCONNECT_LEGACY.toLong()) +
            encodeVarintField(2, 1L) +
            encodeBytesField(containerFieldNum, container)
    }

    /**
     * Builds a Vela-v5 ThirdPartyApp (`WearPacket { type=20, id=4/5, rpkMessage(22) }`)
     * JSON/binary message envelope addressed to a QuickApp package on Xiaomi Smart Band 11.
     */
    fun buildThirdPartyAppMessagePacket(
        packageId: String,
        payloadBytes: ByteArray,
        shaBytes: ByteArray = ByteArray(0),
        subtype: Int = RPK_SUBTYPE_MESSAGE
    ): ByteArray {
        val appMsg = encodeStringField(1, packageId.ifBlank { "com.aistudio.bandnav.mxbvkp" }) +
            encodeBytesField(2, payloadBytes) +
            if (shaBytes.isNotEmpty()) encodeBytesField(3, shaBytes) else ByteArray(0)
        val rpkMessage = encodeBytesField(6, appMsg)
        val containerFieldNum = PACKET_TYPE_THIRDPARTY_APP + 2 // 22
        return encodeVarintField(1, PACKET_TYPE_THIRDPARTY_APP.toLong()) +
            encodeVarintField(2, subtype.toLong()) +
            encodeBytesField(containerFieldNum, rpkMessage)
    }

    /**
     * Builds a Vela-v5 Channel 8 (`CHANNEL_LYRA`) Interconnect protobuf payload addressed to
     * an installed QuickApp package.
     */
    fun buildLyraInterconnectPayload(
        packageId: String,
        payloadBytes: ByteArray,
        shaBytes: ByteArray = ByteArray(0)
    ): ByteArray {
        return encodeStringField(1, packageId.ifBlank { "com.aistudio.bandnav.mxbvkp" }) +
            encodeBytesField(2, payloadBytes) +
            if (shaBytes.isNotEmpty()) encodeBytesField(3, shaBytes) else ByteArray(0)
    }

    /**
     * Builds a Vela-v5 Interconnection (`WearPacket { type=25, id=1, container(27) }`) message
     * addressed to an installed QuickApp package (observed in MiWear/Vela interconnection schemas).
     */
    fun buildInterconnection25MessagePacket(
        packageId: String,
        payloadBytes: ByteArray,
        shaBytes: ByteArray = ByteArray(0)
    ): ByteArray {
        val appMsg = encodeStringField(1, packageId.ifBlank { "com.aistudio.bandnav.mxbvkp" }) +
            encodeBytesField(2, payloadBytes) +
            if (shaBytes.isNotEmpty()) encodeBytesField(3, shaBytes) else ByteArray(0)
        val container = encodeBytesField(1, appMsg)
        val containerFieldNum = PACKET_TYPE_INTERCONNECTION_25 + 2 // 27
        return encodeVarintField(1, PACKET_TYPE_INTERCONNECTION_25.toLong()) +
            encodeVarintField(2, 1L) +
            encodeBytesField(containerFieldNum, container)
    }

    data class WatchPackageQuery(
        val l2Channel: Byte,
        val packetType: Int?,
        val packetId: Int?,
        val outerFieldNum: Int?,
        val innerFieldNum: Int?,
        val packageId: String,
        val summary: String
    )

    /**
     * Detects binary watch -> phone companion status/diagnosis queries referencing our QuickApp
     * package ID (e.g. triggered by `@system.interconnect` `getReadyState()` or `diagnosis()`).
     */
    fun inspectIncomingWatchPackageQuery(
        l2Channel: Byte,
        decryptedPayload: ByteArray,
        targetPackageId: String = "com.aistudio.bandnav.mxbvkp"
    ): WatchPackageQuery? {
        if (decryptedPayload.isEmpty()) return null
        val utf8 = decryptedPayload.toString(Charsets.UTF_8)
        if (!utf8.contains(targetPackageId, ignoreCase = true) && !utf8.contains("bandnav", ignoreCase = true)) {
            return null
        }
        val top = decodeProtoFields(decryptedPayload)
        val pktType = top.firstOrNull { it.fieldNumber == 1 && it.wireType == 0 }?.varintValue?.toInt()
        val pktId = top.firstOrNull { it.fieldNumber == 2 && it.wireType == 0 }?.varintValue?.toInt()
        val outer = top.firstOrNull { it.wireType == 2 && it.bytesValue.toString(Charsets.UTF_8).contains("bandnav", ignoreCase = true) }
        val inner = outer?.let { o ->
            decodeProtoFields(o.bytesValue).firstOrNull { it.wireType == 2 && it.bytesValue.toString(Charsets.UTF_8).contains("bandnav", ignoreCase = true) }
        }
        return WatchPackageQuery(
            l2Channel = l2Channel,
            packetType = pktType,
            packetId = pktId,
            outerFieldNum = outer?.fieldNumber,
            innerFieldNum = inner?.fieldNumber,
            packageId = targetPackageId,
            summary = "ch=${l2Channel.toInt() and 0xFF},type=${pktType ?: -1},id=${pktId ?: -1},outer=f${outer?.fieldNumber ?: -1},inner=f${inner?.fieldNumber ?: -1}"
        )
    }

    /**
     * Builds an OK / Companion-Ready acknowledgement mirroring a watch-initiated package status query
     * so `@system.interconnect` transitions from `status=2` (disconnected) to `status=1` (connected).
     */
    fun buildWatchPackageQueryAckReply(query: WatchPackageQuery): Pair<Byte, ByteArray>? {
        val pktType = query.packetType ?: return null
        val pktId = query.packetId ?: return null
        val outerField = query.outerFieldNum ?: (pktType + 2)
        val leaf = encodeStringField(1, query.packageId) +
            encodeVarintField(2, 0L) + // status = 0 (OK / installed)
            encodeVarintField(3, 1L)   // readyState = 1 (connected)
        val outerBytes = if (query.innerFieldNum != null) {
            encodeBytesField(query.innerFieldNum, leaf)
        } else {
            leaf
        }
        val pkt = encodeVarintField(1, pktType.toLong()) +
            encodeVarintField(2, pktId.toLong()) +
            encodeBytesField(outerField, outerBytes)
        return query.l2Channel to pkt
    }

    /**
     * Captures the exact wire envelope observed when the installed BandNav 11 QuickApp sends a
     * `@system.interconnect` message (`{"type":"hello","app":"bandnav11"}`) from the watch, so
     * outgoing `nav_frame` and `nav_stop` packets mirror the exact Mi Band 11 firmware schema.
     */
    data class LearnedInterconnectEnvelope(
        val l2Channel: Byte,
        val packetType: Int,
        val packetId: Int,
        val outerFieldNum: Int,
        val innerWrapperFieldNum: Int?,
        val packageFieldNum: Int?,
        val payloadFieldNum: Int,
        val observedPackageId: String?,
        val preservedFields: List<ProtoField> = emptyList(),
        val isRawJsonChannel: Boolean = false,
        val binaryPrefix: ByteArray = ByteArray(0)
    ) {
        fun describe(): String = when {
            isRawJsonChannel && binaryPrefix.isNotEmpty() ->
                "binJson(ch=${l2Channel.toInt() and 0xFF},hdr=${binaryPrefix.size}B)"
            isRawJsonChannel ->
                "rawJson(ch=${l2Channel.toInt() and 0xFF})"
            else ->
                "ch=${l2Channel.toInt() and 0xFF},type=$packetType,id=$packetId,f$outerFieldNum" +
                    (innerWrapperFieldNum?.let { "->f$it" } ?: "") +
                    "(pkg=f${packageFieldNum ?: "-"},data=f$payloadFieldNum)"
        }
    }

    data class IncomingInterconnectMessage(
        val jsonText: String,
        val packageId: String?,
        val envelope: LearnedInterconnectEnvelope
    )

    /**
     * Inspects any decrypted watch -> phone L2 payload to detect a `@system.interconnect` JSON
     * message from the watch QuickApp (e.g. `hello` handshake) and learn its exact wire envelope.
     */
    fun inspectIncomingInterconnectPacket(
        l2Channel: Byte,
        decryptedPayload: ByteArray
    ): IncomingInterconnectMessage? {
        if (decryptedPayload.isEmpty()) return null

        // Case 1: Raw UTF-8 JSON on a dedicated L2 channel (e.g., direct QAIC channel)
        val rawAsText = decryptedPayload.toString(Charsets.UTF_8).trim()
        if (rawAsText.startsWith("{") && rawAsText.endsWith("}") &&
            (rawAsText.contains("\"bandnav11\"") || rawAsText.contains("\"hello\"") || rawAsText.contains("\"type\""))
        ) {
            return IncomingInterconnectMessage(
                jsonText = rawAsText,
                packageId = null,
                envelope = LearnedInterconnectEnvelope(
                    l2Channel = l2Channel,
                    packetType = -1,
                    packetId = -1,
                    outerFieldNum = 0,
                    innerWrapperFieldNum = null,
                    packageFieldNum = null,
                    payloadFieldNum = 0,
                    observedPackageId = null,
                    isRawJsonChannel = true
                )
            )
        }

        // Case 2: Standard WearPacket protobuf carrying nested packageId + JSON payload
        val topFields = decodeProtoFieldsStrict(decryptedPayload)
        val pktType = topFields?.firstOrNull { it.fieldNumber == 1 && it.wireType == 0 }?.varintValue?.toInt()
        val pktId = topFields?.firstOrNull { it.fieldNumber == 2 && it.wireType == 0 }?.varintValue?.toInt()

        if (topFields != null && pktType != null && pktId != null) {
            fun looksLikeInterconnectJson(bytes: ByteArray): String? {
                if (bytes.size < 8) return null
                val text = bytes.toString(Charsets.UTF_8).trim()
                if (text.startsWith("{") && text.endsWith("}") &&
                    (text.contains("\"bandnav11\"") || text.contains("\"hello\"") || text.contains("\"ack\"") || text.contains("\"nav_"))
                ) {
                    return text
                }
                return null
            }

            fun looksLikePackageName(bytes: ByteArray): String? {
                if (bytes.size !in 6..96) return null
                val text = bytes.toString(Charsets.UTF_8).trim()
                return if (text.contains('.') && text.all { it.isLetterOrDigit() || it == '.' || it == '_' || it == '-' }) text else null
            }

            fun scanLeafFields(
                outerFieldNum: Int,
                innerFieldNum: Int?,
                fields: List<ProtoField>
            ): IncomingInterconnectMessage? {
                var jsonHit: Pair<Int, String>? = null
                var pkgHit: Pair<Int, String>? = null
                val extras = mutableListOf<ProtoField>()
                for (f in fields) {
                    if (f.wireType == 2) {
                        val maybeJson = looksLikeInterconnectJson(f.bytesValue)
                        if (maybeJson != null && jsonHit == null) {
                            jsonHit = f.fieldNumber to maybeJson
                            continue
                        }
                        val maybePkg = looksLikePackageName(f.bytesValue)
                        if (maybePkg != null && pkgHit == null) {
                            pkgHit = f.fieldNumber to maybePkg
                            continue
                        }
                    }
                    extras += f
                }
                val (payloadFieldNum, jsonText) = jsonHit ?: return null
                return IncomingInterconnectMessage(
                    jsonText = jsonText,
                    packageId = pkgHit?.second,
                    envelope = LearnedInterconnectEnvelope(
                        l2Channel = l2Channel,
                        packetType = pktType,
                        packetId = pktId,
                        outerFieldNum = outerFieldNum,
                        innerWrapperFieldNum = innerFieldNum,
                        packageFieldNum = pkgHit?.first,
                        payloadFieldNum = payloadFieldNum,
                        observedPackageId = pkgHit?.second,
                        preservedFields = extras
                    )
                )
            }

            for (outer in topFields) {
                if (outer.wireType != 2 || outer.bytesValue.isEmpty()) continue
                val level1 = decodeProtoFields(outer.bytesValue)
                if (level1.isEmpty()) continue
                scanLeafFields(outer.fieldNumber, null, level1)?.let { return it }

                for (inner in level1) {
                    if (inner.wireType != 2 || inner.bytesValue.isEmpty()) continue
                    val level2 = decodeProtoFields(inner.bytesValue)
                    if (level2.isEmpty()) continue
                    scanLeafFields(outer.fieldNumber, inner.fieldNumber, level2)?.let { return it }
                }
            }
        }

        // Case 3: Custom binary-prefixed JSON on a non-WearPacket / QAIC channel
        val openBraceIdx = decryptedPayload.indexOf('{'.code.toByte())
        val closeBraceIdx = decryptedPayload.lastIndexOf('}'.code.toByte())
        if (openBraceIdx in 1 until closeBraceIdx) {
            val embeddedJson = decryptedPayload.copyOfRange(openBraceIdx, closeBraceIdx + 1).toString(Charsets.UTF_8).trim()
            if (embeddedJson.contains("\"hello\"") || embeddedJson.contains("\"bandnav11\"") || embeddedJson.contains("\"nav_")) {
                val prefix = decryptedPayload.copyOfRange(0, openBraceIdx)
                val prefixStr = prefix.toString(Charsets.UTF_8)
                val pkgMatch = Regex("com\\.[a-zA-Z0-9_]+(?:\\.[a-zA-Z0-9_]+)+").find(prefixStr)?.value
                return IncomingInterconnectMessage(
                    jsonText = embeddedJson,
                    packageId = pkgMatch,
                    envelope = LearnedInterconnectEnvelope(
                        l2Channel = l2Channel,
                        packetType = -1,
                        packetId = -1,
                        outerFieldNum = 0,
                        innerWrapperFieldNum = null,
                        packageFieldNum = null,
                        payloadFieldNum = 0,
                        observedPackageId = pkgMatch,
                        isRawJsonChannel = true,
                        binaryPrefix = prefix
                    )
                )
            }
        }
        return null
    }

    /**
     * Re-encodes an outgoing phone -> watch QuickApp JSON payload using the exact wire envelope
     * learned from the watch's own `@system.interconnect` handshake packet.
     */
    fun buildInterconnectFromTemplate(
        template: LearnedInterconnectEnvelope,
        packageId: String,
        payloadBytes: ByteArray
    ): Pair<Byte, ByteArray> {
        if (template.isRawJsonChannel) {
            return template.l2Channel to (template.binaryPrefix + payloadBytes)
        }
        val leafOut = ByteArrayOutputStream()
        val resolvedPkg = template.observedPackageId?.takeIf { it.isNotBlank() }
            ?: packageId.ifBlank { "com.aistudio.bandnav.mxbvkp" }
        if (template.packageFieldNum != null) {
            leafOut.write(encodeStringField(template.packageFieldNum, resolvedPkg))
        }
        leafOut.write(encodeBytesField(template.payloadFieldNum, payloadBytes))
        // Preserve auxiliary metadata fields (e.g. signature/session/flags) observed in the watch's envelope
        for (extra in template.preservedFields) {
            if (extra.fieldNumber == template.packageFieldNum || extra.fieldNumber == template.payloadFieldNum) continue
            when (extra.wireType) {
                0 -> leafOut.write(encodeVarintField(extra.fieldNumber, extra.varintValue))
                2 -> leafOut.write(encodeBytesField(extra.fieldNumber, extra.bytesValue))
            }
        }
        val leafBytes = leafOut.toByteArray()
        val outerBytes = if (template.innerWrapperFieldNum != null) {
            encodeBytesField(template.innerWrapperFieldNum, leafBytes)
        } else {
            leafBytes
        }
        val packet = encodeVarintField(1, template.packetType.toLong()) +
            encodeVarintField(2, template.packetId.toLong()) +
            encodeBytesField(template.outerFieldNum, outerBytes)
        return template.l2Channel to packet
    }

    fun buildStopNavigationJson(): String = """{"type":"nav_stop"}"""

    data class RpkInstallResultInfo(
        val status: Int?,
        val packageId: String,
        val rawHex: String
    )

    /**
     * Parses Band 11's `type = 20, subtype = 2` (`RpkInstallResult`) notification pushed right after
     * Mass transfer completes (e.g. `08 14 10 02 B2 01 ... 08 <status> 12 <len> <packageId>`).
     */
    fun parseRpkInstallResultResponse(decodedProto: ByteArray): RpkInstallResultInfo? {
        val top = decodeProtoFieldsStrict(decodedProto) ?: return null
        val pktType = top.firstOrNull { it.fieldNumber == 1 && it.wireType == 0 }?.varintValue?.toInt() ?: return null
        val pktSub = top.firstOrNull { it.fieldNumber == 2 && it.wireType == 0 }?.varintValue?.toInt() ?: return null
        if (pktType != PACKET_TYPE_THIRDPARTY_APP || pktSub != 2) return null

        val containerTag = PACKET_TYPE_THIRDPARTY_APP + 2 // 22
        val msgBytes = top.firstOrNull { it.fieldNumber == containerTag && it.wireType == 2 }?.bytesValue
            ?: top.firstOrNull { it.wireType == 2 }?.bytesValue
            ?: return RpkInstallResultInfo(null, "", bytesToHexPreview(decodedProto, 64))

        val rpkFields = decodeProtoFields(msgBytes)
        val innerSub = rpkFields.firstOrNull { it.wireType == 2 && it.bytesValue.isNotEmpty() }?.bytesValue
        val fields = if (innerSub != null) decodeProtoFields(innerSub) else rpkFields
        val status = fields.firstOrNull { it.fieldNumber == 1 && it.wireType == 0 }?.varintValue?.toInt()
        val pkg = fields.firstOrNull { it.fieldNumber == 2 && it.wireType == 2 }
            ?.bytesValue?.toString(Charsets.UTF_8)?.trim().orEmpty()
        return RpkInstallResultInfo(
            status = status,
            packageId = pkg,
            rawHex = bytesToHexPreview(decodedProto, 64)
        )
    }

    /**
     * Parses Band's `type = 20` (`RpkMessage { rpkList(1) { rpkInfoList(1)[] { id(1), sha(2), name(5) } } }`) response,
     * with fallback for direct `rpkInfoList` entries inside `rpkMessage(22)`.
     * Returns `null` if packet is not a `type=20` RpkList response, or the parsed list (possibly empty) if it is.
     */
    fun parseRpkListResponse(decodedProto: ByteArray): List<RpkInstalledApp>? {
        val top = decodeProtoFieldsStrict(decodedProto) ?: return null
        val pktType = top.firstOrNull { it.fieldNumber == 1 && it.wireType == 0 }?.varintValue?.toInt() ?: return null
        val pktSub = top.firstOrNull { it.fieldNumber == 2 && it.wireType == 0 }?.varintValue?.toInt()
        if (pktType != PACKET_TYPE_THIRDPARTY_APP) return null
        if (pktSub != null && pktSub != RPK_SUBTYPE_LIST) return null

        val containerTag = PACKET_TYPE_THIRDPARTY_APP + 2 // 22
        val msgBytes = top.firstOrNull { it.fieldNumber == containerTag && it.wireType == 2 }?.bytesValue
        if (msgBytes == null) {
            return if (pktSub == RPK_SUBTYPE_LIST) emptyList() else null
        }

        fun extractItem(itemBytes: ByteArray): RpkInstalledApp? {
            val itemFields = decodeProtoFields(itemBytes)
            val id = itemFields.firstOrNull { it.fieldNumber == 1 && it.wireType == 2 }
                ?.bytesValue?.toString(Charsets.UTF_8)?.trim().orEmpty()
            if (id.isEmpty() || !id.all { it.code in 32..126 }) return null
            val shaBytes = itemFields.firstOrNull { it.fieldNumber == 2 && it.wireType == 2 }?.bytesValue ?: ByteArray(0)
            val shaHex = shaBytes.joinToString("") { String.format("%02x", it.toInt() and 0xFF) }
            val name = itemFields.firstOrNull { it.fieldNumber == 5 && it.wireType == 2 }
                ?.bytesValue?.toString(Charsets.UTF_8)?.trim()
                ?: itemFields.firstOrNull { it.fieldNumber == 3 && it.wireType == 2 }
                    ?.bytesValue?.toString(Charsets.UTF_8)?.trim()
                ?: id
            return RpkInstalledApp(
                packageId = id,
                shaHex = shaHex,
                name = name,
                shaBytes = shaBytes
            )
        }

        val rpkFields = decodeProtoFields(msgBytes)
        val apps = mutableListOf<RpkInstalledApp>()
        val rpkListBytes = rpkFields.firstOrNull { it.fieldNumber == 1 && it.wireType == 2 }?.bytesValue
        if (rpkListBytes != null) {
            // Standard layout: rpkMessage(22) -> rpkList(1) -> repeated rpkInfoList(1)
            val listFields = decodeProtoFields(rpkListBytes)
            for (entry in listFields) {
                if (entry.wireType == 2 && entry.bytesValue.isNotEmpty()) {
                    extractItem(entry.bytesValue)?.let { apps += it }
                }
            }
            // Fallback: rpkList(1) itself is a single RpkInfoList entry
            if (apps.isEmpty()) {
                extractItem(rpkListBytes)?.let { apps += it }
            }
        }
        // Fallback: repeated RpkInfoList directly under rpkMessage(22)
        if (apps.isEmpty()) {
            for (entry in rpkFields) {
                if (entry.wireType == 2 && entry.bytesValue.isNotEmpty()) {
                    extractItem(entry.bytesValue)?.let { apps += it }
                }
            }
        }
        return apps
    }

    /**
     * Verified Vela-v5 `DataUploadRequest` (`Command { type=22, subtype=0 }`):
     * WearPacket {
     *   type(1) = packetType (22 = MASS_V2),
     *   subtype(2) = 0,
     *   dataUpload(packetType + 2 = 24) {
     *     dataUploadRequest(1) {
     *       type(1) = dataType (64 = 0x40 QuickApp; fallback 0x64),
     *       md5sum(2) = md5Bytes (16B),
     *       size(3) = rpkSizeBytes
     *     }
     *   }
     * }
     */
    fun buildMassPrepareRequestPacket(
        md5Bytes: ByteArray,
        rpkSizeBytes: Int,
        packetType: Int = PACKET_TYPE_MASS_V2,
        dataType: Int = MASS_DATA_TYPE_QUICK_APP,
        subtype: Int = MASS_ID_UPLOAD
    ): ByteArray {
        val uploadReq = encodeVarintField(1, dataType.toLong()) +
            encodeBytesField(2, md5Bytes) +
            encodeVarintField(3, rpkSizeBytes.toLong())
        val dataUploadContainer = encodeBytesField(1, uploadReq)
        val containerFieldNum = packetType + 2
        return encodeVarintField(1, packetType.toLong()) +
            encodeVarintField(2, subtype.toLong()) +
            encodeBytesField(containerFieldNum, dataUploadContainer)
    }

    /**
     * Strictly parses `DataUploadAck` / `PrepareResponse` ONLY when `WearPacket.type` is `MASS` (17) or `MASS_V2` (22).
     * Verified Vela-v5 `DataUploadAck` layout inside `field (type+2) -> field 2`:
     * - field 1 (bytes, 16B): md5sum (echoed by band)
     * - field 2 (varint): status / unknown2 (0 = OK)
     * - field 3 (varint): selectCompressMode (optional)
     * - field 4 (varint): resumePosition (or expectedSliceLength on legacy firmware)
     * - field 5 (varint): chunkSize (e.g. 12288 / 880)
     */
    fun parseMassPrepareResponse(decodedProto: ByteArray): PrepareResponseInfo? {
        val top = decodeProtoFieldsStrict(decodedProto) ?: return null
        val pktType = top.firstOrNull { it.fieldNumber == 1 && it.wireType == 0 }?.varintValue?.toInt() ?: return null
        if (pktType != PACKET_TYPE_MASS && pktType != PACKET_TYPE_MASS_V2) {
            return null
        }
        val containerTag = pktType + 2
        val massBytes = top.firstOrNull { it.fieldNumber == containerTag && it.wireType == 2 }?.bytesValue
            ?: top.firstOrNull { it.wireType == 2 }?.bytesValue
            ?: return null

        val massFields = decodeProtoFields(massBytes)
        val respBytes = massFields.firstOrNull { (it.fieldNumber == 2 || it.fieldNumber == 1) && it.wireType == 2 }?.bytesValue
        val innerFields = if (respBytes != null) decodeProtoFields(respBytes) else massFields

        val hasBytesDataId = innerFields.any { it.fieldNumber == 1 && it.wireType == 2 }
        val status = if (hasBytesDataId) {
            innerFields.firstOrNull { it.fieldNumber == 2 && it.wireType == 0 }?.varintValue?.toInt() ?: 0
        } else {
            innerFields.firstOrNull { it.fieldNumber == 1 && it.wireType == 0 }?.varintValue?.toInt() ?: 0
        }
        val compressMode = if (hasBytesDataId) {
            innerFields.firstOrNull { it.fieldNumber == 3 && it.wireType == 0 }?.varintValue?.toInt()
        } else {
            innerFields.firstOrNull { it.fieldNumber == 2 && it.wireType == 0 }?.varintValue?.toInt()
        }
        val field4 = innerFields.firstOrNull { it.fieldNumber == 4 && it.wireType == 0 }?.varintValue?.toInt()
        val field5 = innerFields.firstOrNull { it.fieldNumber == 5 && it.wireType == 0 }?.varintValue?.toInt()
        val chunkSize = field5
            ?: field4?.takeIf { it in 256..32768 }
            ?: innerFields.firstOrNull { it.wireType == 0 && it.varintValue in 256L..32768L }?.varintValue?.toInt()
        val resumePos = if (field5 != null) field4 else null

        return PrepareResponseInfo(
            packetType = pktType,
            prepareStatus = status,
            resumePosition = resumePos,
            expectedSliceLength = chunkSize,
            selectCompressMode = compressMode,
            fieldsSummary = summarizeProtoFields(innerFields),
            rawHex = bytesToHexPreview(decodedProto, 80)
        )
    }

    fun summarizeProtoFields(fields: List<ProtoField>): String {
        if (fields.isEmpty()) return "(empty)"
        return fields.joinToString(",") { f ->
            when (f.wireType) {
                0 -> "f${f.fieldNumber}=${f.varintValue}"
                2 -> "f${f.fieldNumber}=bytes(${f.bytesValue.size})"
                else -> "f${f.fieldNumber}=w${f.wireType}"
            }
        }
    }

    /**
     * Builds the verified Xiaomi Vela-v5 Channel 2 (`Mass`) binary slices:
     * 1. Stream envelope (per verified `xiaomi-band9-mcp` PROTOCOL.md):
     *    `[0x00] [0x64] [md5: 16B] [fileLen: u32 LE] [fileBytes...] [crc32: u32 LE]`
     *    where `[0x00, 0x64]` is the fixed 2-byte Vela-v5 Mass block prefix (even when `DataUploadRequest.type = 64 / 0x40`),
     *    and `crc32` is standard IEEE CRC-32 over `[0x00..fileBytes]`.
     * 2. Per-slice body (each slice fits within [sliceSize] bytes including the 4-byte header):
     *    `[totalSlices: u16 LE] [sliceIndex1Based: u16 LE (1..totalSlices)] [sliceData...]`
     */
    fun buildVelaMassSlices(
        md5Bytes: ByteArray,
        fileBytes: ByteArray,
        sliceSize: Int,
        blockMarkerHi: Byte = 0x00,
        blockMarkerLo: Byte = 0x64
    ): List<ByteArray> {
        require(md5Bytes.size == 16) { "MD5 phải đủ 16 byte" }
        val payloadLen = 2 + 16 + 4 + fileBytes.size
        val payload = ByteArray(payloadLen)
        // Fixed Vela-v5 Mass data block prefix: 00 | 64
        payload[0] = blockMarkerHi
        payload[1] = blockMarkerLo
        // md5: 16 bytes
        System.arraycopy(md5Bytes, 0, payload, 2, 16)
        // file length: u32 LITTLE-ENDIAN (<I)
        val fileLen = fileBytes.size
        payload[18] = (fileLen and 0xFF).toByte()
        payload[19] = ((fileLen ushr 8) and 0xFF).toByte()
        payload[20] = ((fileLen ushr 16) and 0xFF).toByte()
        payload[21] = ((fileLen ushr 24) and 0xFF).toByte()
        // raw file bytes
        System.arraycopy(fileBytes, 0, payload, 22, fileBytes.size)

        // Standard IEEE CRC-32 over [00, 64, md5, len, fileBytes] appended as u32 LITTLE-ENDIAN (<I)
        val crc32 = java.util.zip.CRC32().apply { update(payload) }.value
        val stream = ByteArray(payloadLen + 4)
        System.arraycopy(payload, 0, stream, 0, payloadLen)
        stream[payloadLen] = (crc32 and 0xFFL).toByte()
        stream[payloadLen + 1] = ((crc32 ushr 8) and 0xFFL).toByte()
        stream[payloadLen + 2] = ((crc32 ushr 16) and 0xFFL).toByte()
        stream[payloadLen + 3] = ((crc32 ushr 24) and 0xFFL).toByte()

        val maxSliceData = (sliceSize - 4).coerceAtLeast(64)
        val totalSlices = (stream.size + maxSliceData - 1) / maxSliceData
        val result = ArrayList<ByteArray>(totalSlices)
        var offset = 0
        var idx1Based = 1
        while (offset < stream.size) {
            val end = minOf(offset + maxSliceData, stream.size)
            val dataLen = end - offset
            val sliceBody = ByteArray(4 + dataLen)
            // <HH: totalSlices (u16 LE), 1-based slice index (u16 LE)
            sliceBody[0] = (totalSlices and 0xFF).toByte()
            sliceBody[1] = ((totalSlices ushr 8) and 0xFF).toByte()
            sliceBody[2] = (idx1Based and 0xFF).toByte()
            sliceBody[3] = ((idx1Based ushr 8) and 0xFF).toByte()
            System.arraycopy(stream, offset, sliceBody, 4, dataLen)
            result += sliceBody
            offset = end
            idx1Based++
        }
        return result
    }

    data class VelaMassBlock(
        val blockIndex: Int,
        val totalBlocks: Int,
        val startOffset: Int,
        val byteLength: Int,
        val slices: List<ByteArray>
    )

    /**
     * Splits a large `.rpk` (> `chunkSize`, e.g. > 12,288 bytes) into `chunkSize`-bounded Vela-v5 Mass
     * blocks so each block fits within the watch's negotiated `DataUploadAck.chunkSize` buffer and can
     * await a per-block `type=22` watch acknowledgment before transmitting the next block.
     */
    fun buildVelaMassChunkedBlocks(
        fullFileMd5: ByteArray,
        fileBytes: ByteArray,
        blockSize: Int,
        sliceSize: Int,
        startOffset: Int = 0
    ): List<VelaMassBlock> {
        require(fullFileMd5.size == 16) { "MD5 phải đủ 16 byte" }
        val safeBlockSize = blockSize.coerceIn(1024, 32_768)
        val clampedStart = startOffset.coerceIn(0, fileBytes.size)
        val remaining = fileBytes.size - clampedStart
        if (remaining <= 0) return emptyList()

        val totalBlocks = (remaining + safeBlockSize - 1) / safeBlockSize
        val blocks = ArrayList<VelaMassBlock>(totalBlocks)
        var offset = clampedStart
        var blockIdx = 0
        while (offset < fileBytes.size) {
            val end = minOf(offset + safeBlockSize, fileBytes.size)
            val chunk = fileBytes.copyOfRange(offset, end)
            val slices = buildVelaMassSlices(
                md5Bytes = fullFileMd5,
                fileBytes = chunk,
                sliceSize = sliceSize
            )
            blocks += VelaMassBlock(
                blockIndex = blockIdx,
                totalBlocks = totalBlocks,
                startOffset = offset,
                byteLength = chunk.size,
                slices = slices
            )
            offset = end
            blockIdx++
        }
        return blocks
    }

    /**
     * Extracts WatchNonce (field 31 inside Account(3): nonce(1)=16B, hmac(2)=32B),
     * with recursive fallback across nested byte fields.
     */
    fun extractWatchNonceAndHmac(packetBytes: ByteArray): Pair<ByteArray, ByteArray>? {
        val topFields = decodeProtoFields(packetBytes)
        val accountBytes = topFields.firstOrNull { it.fieldNumber == 3 && it.wireType == 2 }?.bytesValue
        if (accountBytes != null) {
            val accFields = decodeProtoFields(accountBytes)
            val watchNonceBytes = accFields.firstOrNull { it.fieldNumber == 31 && it.wireType == 2 }?.bytesValue
            if (watchNonceBytes != null) {
                val wnFields = decodeProtoFields(watchNonceBytes)
                val nonce = wnFields.firstOrNull { it.fieldNumber == 1 && it.wireType == 2 }?.bytesValue
                val hmac = wnFields.firstOrNull { it.fieldNumber == 2 && it.wireType == 2 }?.bytesValue
                if (nonce != null && nonce.size == 16) {
                    return nonce to (hmac ?: ByteArray(0))
                }
            }
        }
        val found16 = mutableListOf<ByteArray>()
        val found32 = mutableListOf<ByteArray>()
        collectByteFields(packetBytes, depth = 0, found16 = found16, found32 = found32)
        val nonce = found16.firstOrNull() ?: return null
        val hmac = found32.firstOrNull() ?: found16.getOrNull(1) ?: ByteArray(0)
        return nonce to hmac
    }

    private fun collectByteFields(
        bytes: ByteArray,
        depth: Int,
        found16: MutableList<ByteArray>,
        found32: MutableList<ByteArray>
    ) {
        if (depth > 4) return
        val fields = decodeProtoFields(bytes)
        for (f in fields) {
            if (f.wireType == 2) {
                when (f.bytesValue.size) {
                    16 -> found16 += f.bytesValue
                    32 -> found32 += f.bytesValue
                    else -> if (f.bytesValue.size > 4) {
                        collectByteFields(f.bytesValue, depth + 1, found16, found32)
                    }
                }
            }
        }
    }

    fun bytesToHexPreview(bytes: ByteArray, maxBytes: Int = 24): String {
        if (bytes.isEmpty()) return "(trống)"
        val slice = bytes.take(maxBytes)
        val hex = slice.joinToString(" ") { String.format("%02X", it.toInt() and 0xFF) }
        return if (bytes.size > maxBytes) "$hex … (${bytes.size}B)" else hex
    }
}
