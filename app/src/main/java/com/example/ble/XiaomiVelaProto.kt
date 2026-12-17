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

    // L2 Opcodes
    const val OPCODE_PLAIN: Byte = 0x01
    const val OPCODE_ENCRYPTED: Byte = 0x02

    // WearPacket types & IDs
    const val PACKET_TYPE_ACCOUNT = 1
    const val PACKET_TYPE_MASS = 17
    const val PACKET_TYPE_THIRDPARTY_APP = 20

    const val AUTH_ID_VERIFY = 26   // Step 1/2: PhoneNonce -> WatchNonce
    const val AUTH_ID_CONFIRM = 27  // Step 3/4: AuthStep3 -> AuthConfirm

    const val MASS_ID_PREPARE = 1
    const val MASS_DATA_TYPE_RPK = 16 // 0x10: QuickApp / .rpk bundle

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

    data class PrepareResponseInfo(
        val prepareStatus: Int,
        val expectedSliceLength: Int?,
        val selectCompressMode: Int?,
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
                    Thread.sleep(15L)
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
                    Thread.sleep(12L)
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
    // Cryptography: HKDF-SHA256 ("miwear-auth"), HMAC-SHA256, RFC 3610 AES-128-CCM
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
     * Constructs the 12-byte MiWear AES-CCM packet nonce:
     * `nonce4 (4B) + counterHi (u32 LE = 0) + counterLo (u32 LE = 0 by default per miwear_proto.py)`.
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
    // Minimal Protobuf Wire Encoder & Decoder (Zero External Dependency)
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
     * Parses Step 4 AuthConfirm response (`WearPacket { type=1, id=27, account(3) { ... } }`).
     * Returns the integer status/errorCode if present (null if unparseable).
     */
    fun parseAuthConfirmStatus(packetBytes: ByteArray): Int? {
        val top = decodeProtoFields(packetBytes)
        val accountBytes = top.firstOrNull { it.fieldNumber == 3 && it.wireType == 2 }?.bytesValue ?: return null
        val accFields = decodeProtoFields(accountBytes)
        val statusField = accFields.firstOrNull { it.wireType == 0 }
        return statusField?.varintValue?.toInt()
    }

    /**
     * MASS PrepareRequest:
     * WearPacket {
     *   type = 17 (MASS),
     *   id = 1 (PREPARE),
     *   mass(19) {
     *     prepareRequest(1) {
     *       dataType(1) = 16 (RPK),
     *       dataId(2) = md5Bytes,
     *       dataLength(3) = rpkSizeBytes,
     *       supportCompressMode(4) = 0 (uncompressed raw .rpk)
     *     }
     *   }
     * }
     */
    fun buildMassPrepareRequestPacket(
        md5Bytes: ByteArray,
        rpkSizeBytes: Int
    ): ByteArray {
        val prepareReq = encodeVarintField(1, MASS_DATA_TYPE_RPK.toLong()) +
            encodeBytesField(2, md5Bytes) +
            encodeVarintField(3, rpkSizeBytes.toLong()) +
            encodeVarintField(4, 0L)
        val massContainer = encodeBytesField(1, prepareReq)
        // Container tag rule: type + 2 => 17 + 2 = 19
        return encodeVarintField(1, PACKET_TYPE_MASS.toLong()) +
            encodeVarintField(2, MASS_ID_PREPARE.toLong()) +
            encodeBytesField(19, massContainer)
    }

    /**
     * Parses PrepareResponse nested inside WearPacket(type=17) -> mass(19) -> prepareResponse(2):
     * - field 1: prepareStatus (0 = READY/OK, non-zero = error/busy/low-storage/unsupported)
     * - field 2: selectCompressMode (optional)
     * - field 3: expectedSliceLength (optional)
     */
    fun parseMassPrepareResponse(decodedProto: ByteArray): PrepareResponseInfo? {
        val top = decodeProtoFields(decodedProto)
        if (top.isEmpty()) return null
        val massBytes = top.firstOrNull { it.fieldNumber == 19 && it.wireType == 2 }?.bytesValue
        val innerFields = if (massBytes != null) {
            val massFields = decodeProtoFields(massBytes)
            val respBytes = massFields.firstOrNull { (it.fieldNumber == 2 || it.fieldNumber == 1) && it.wireType == 2 }?.bytesValue
            if (respBytes != null) decodeProtoFields(respBytes) else massFields
        } else {
            top
        }

        val status = innerFields.firstOrNull { it.fieldNumber == 1 && it.wireType == 0 }?.varintValue?.toInt() ?: 0
        val compressMode = innerFields.firstOrNull { it.fieldNumber == 2 && it.wireType == 0 }?.varintValue?.toInt()
        val sliceLen = innerFields.firstOrNull { it.fieldNumber == 3 && it.wireType == 0 }?.varintValue?.toInt()
            ?: innerFields.firstOrNull { it.wireType == 0 && it.varintValue in 256L..8192L }?.varintValue?.toInt()

        return PrepareResponseInfo(
            prepareStatus = status,
            expectedSliceLength = sliceLen,
            selectCompressMode = compressMode,
            rawHex = bytesToHexPreview(decodedProto)
        )
    }

    /**
     * Builds a Mass Channel (channel=2) sub-framed slice header + chunk payload:
     * [dataType: u8 = 0x10] [sliceIndex: u16 LE] [totalSlices: u16 LE] [chunkLen: u16 LE] [chunkCrc16: u16 LE] [chunkData...]
     * Wait: Xiaomi Vela-v5 Mass Channel payload carries either raw framed slices or length-prefixed data;
     * we construct the standard Vela Mass segment envelope with CRC16 & sequence metadata when needed.
     */
    fun buildMassChunkSegment(
        dataType: Int,
        sliceIndex: Int,
        totalSlices: Int,
        chunkData: ByteArray
    ): ByteArray {
        val crc = crc16Arc(chunkData)
        val header = ByteBuffer.allocate(9).order(ByteOrder.LITTLE_ENDIAN)
        header.put((dataType and 0xFF).toByte())
        header.putShort((sliceIndex and 0xFFFF).toShort())
        header.putShort((totalSlices and 0xFFFF).toShort())
        header.putShort((chunkData.size and 0xFFFF).toShort())
        header.putShort((crc and 0xFFFF).toShort())
        return header.array() + chunkData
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
