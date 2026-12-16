package com.example.ble

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Pure-Kotlin implementation of the Xiaomi Vela-v5 / MiWear Bluetooth SPP wire protocol:
 * - L1 Frame: [0xA5, 0xA5] [type: u8] [seq: u8] [len: u16 LE] [crc16: u16 LE] [body...]
 * - CRC16-ARC (poly 0xA001 reflected, init 0x0000) over body bytes
 * - L2 Data body: [channel: u8] [opcode: u8] [payload...]
 *   - channel 1 = Protobuf (WearPacket), channel 2 = Mass (bulk RPK file chunks)
 *   - opcode 1 = Plain, opcode 2 = Encrypted (AES-128-CTR)
 * - HKDF-SHA256 ("miwear-auth") deriving decKey/encKey/decNonce/encNonce from authKey + nonces
 * - Minimal Protobuf wire encoder & decoder for WearPacket (ACCOUNT auth + THIRDPARTY_APP)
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
    const val PACKET_TYPE_THIRDPARTY_APP = 20

    const val AUTH_ID_VERIFY = 26   // 0x1A: AuthAppVerify / AuthDeviceVerify
    const val AUTH_ID_CONFIRM = 27  // 0x1B: AuthAppConfirm / AuthDeviceConfirm

    data class L1Frame(
        val type: Byte,
        val seq: Int,
        val body: ByteArray
    )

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
     * Vela-v5 SessionConfig frame (type=0x02): negotiates MTU & window parameters on SPP open.
     */
    fun buildSessionConfigFrame(seq: Int): ByteArray {
        // Standard MiWear SPP SessionConfig payload: version=1, maxPacketSize=1024 (0x0400 LE), window=4
        val body = byteArrayOf(0x01, 0x00, 0x04, 0x04)
        return buildL1Frame(FRAME_SESSION_CONFIG, seq, body)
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
     * Reads one 0xA5A5-framed L1 packet from an RFCOMM InputStream with timeout.
     * Also returns any raw leading bytes if the device spoke a non-A5A5 protocol for diagnostics.
     */
    fun readNextFrame(
        input: InputStream,
        timeoutMs: Long,
        rawCaptureOut: ByteArrayOutputStream? = null
    ): L1Frame? {
        val deadline = System.currentTimeMillis() + timeoutMs
        var seenFirstMagic = false

        while (System.currentTimeMillis() < deadline) {
            if (input.available() <= 0) {
                Thread.sleep(20L)
                continue
            }
            val b = input.read()
            if (b < 0) return null
            rawCaptureOut?.write(b)

            if (b.toByte() == MAGIC_BYTE) {
                if (seenFirstMagic) {
                    // Found 0xA5 0xA5 sync header! Read remaining 6 header bytes.
                    val headerRest = readExact(input, 6, deadline) ?: return null
                    rawCaptureOut?.write(headerRest)
                    val type = headerRest[0]
                    val seq = headerRest[1].toInt() and 0xFF
                    val len = (headerRest[2].toInt() and 0xFF) or ((headerRest[3].toInt() and 0xFF) shl 8)
                    val body = if (len in 1..65535) {
                        readExact(input, len, deadline)?.also { rawCaptureOut?.write(it) } ?: return null
                    } else {
                        ByteArray(0)
                    }
                    return L1Frame(type = type, seq = seq, body = body)
                } else {
                    seenFirstMagic = true
                }
            } else {
                seenFirstMagic = false
            }
        }
        return null
    }

    private fun readExact(input: InputStream, count: Int, deadlineMs: Long): ByteArray? {
        val out = ByteArray(count)
        var offset = 0
        while (offset < count && System.currentTimeMillis() < deadlineMs) {
            if (input.available() <= 0) {
                Thread.sleep(15L)
                continue
            }
            val n = input.read(out, offset, count - offset)
            if (n < 0) return null
            offset += n
        }
        return if (offset == count) out else null
    }

    // =========================================================================
    // Cryptography: HKDF-SHA256 ("miwear-auth"), HMAC-SHA256, AES-128-CTR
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
        // HKDF-Extract: salt = phoneNonce || watchNonce, IKM = authKey16
        val salt = phoneNonce + watchNonce
        val prk = hmacSha256(salt, authKey16)

        // HKDF-Expand: info = "miwear-auth", L = 64 bytes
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

    fun aes128CtrCrypt(key16: ByteArray, nonce4: ByteArray, counter: Int, input: ByteArray): ByteArray {
        // Construct 16-byte AES-CTR IV: [nonce4 (4B)] [0x00*8] [counter (4B BE)]
        val iv = ByteArray(16)
        System.arraycopy(nonce4, 0, iv, 0, minOf(4, nonce4.size))
        iv[12] = ((counter ushr 24) and 0xFF).toByte()
        iv[13] = ((counter ushr 16) and 0xFF).toByte()
        iv[14] = ((counter ushr 8) and 0xFF).toByte()
        iv[15] = (counter and 0xFF).toByte()
        val cipher = Cipher.getInstance("AES/CTR/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key16, "AES"), IvParameterSpec(iv))
        return cipher.doFinal(input)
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
    // WearPacket Builders (Account Auth & ThirdPartyApp RPK Install)
    // =========================================================================

    /**
     * WearPacket: type=1 (ACCOUNT), id=26 (AUTH_APP_VERIFY), account.authAppVerify.nonce = phoneNonce
     */
    fun buildAuthAppVerifyPacket(phoneNonce: ByteArray): ByteArray {
        val authAppVerify = encodeBytesField(1, phoneNonce)
        // Account submessage: authAppVerify is field 1 (or 11 in older schemas)
        val accountMsg = encodeBytesField(1, authAppVerify)
        return encodeVarintField(1, PACKET_TYPE_ACCOUNT.toLong()) +
            encodeVarintField(2, AUTH_ID_VERIFY.toLong()) +
            encodeBytesField(3, accountMsg)
    }

    /**
     * WearPacket: type=1 (ACCOUNT), id=27 (AUTH_APP_CONFIRM)
     */
    fun buildAuthAppConfirmPacket(appSign: ByteArray, encryptedDeviceInfo: ByteArray): ByteArray {
        val confirmMsg = encodeBytesField(1, appSign) + encodeBytesField(2, encryptedDeviceInfo)
        val accountMsg = encodeBytesField(3, confirmMsg)
        return encodeVarintField(1, PACKET_TYPE_ACCOUNT.toLong()) +
            encodeVarintField(2, AUTH_ID_CONFIRM.toLong()) +
            encodeBytesField(3, accountMsg)
    }

    /**
     * WearPacket: type=20 (THIRDPARTY_APP), prepareInstall with package name, RPK size & MD5
     */
    fun buildPrepareInstallRpkPacket(
        packageName: String,
        rpkSizeBytes: Int,
        md5Hex: String
    ): ByteArray {
        val installReq = encodeStringField(1, packageName) +
            encodeVarintField(2, rpkSizeBytes.toLong()) +
            encodeStringField(3, md5Hex)
        val thirdPartyContainer = encodeBytesField(1, installReq)
        // Container tag rule: type + 2 => 20 + 2 = 22
        return encodeVarintField(1, PACKET_TYPE_THIRDPARTY_APP.toLong()) +
            encodeVarintField(2, 1L) +
            encodeBytesField(22, thirdPartyContainer)
    }

    /**
     * Recursively searches a WearPacket protobuf response for watchNonce (16 bytes) and watchSign (32 bytes).
     */
    fun extractWatchNonceAndSign(packetBytes: ByteArray): Pair<ByteArray, ByteArray>? {
        val found16 = mutableListOf<ByteArray>()
        val found32 = mutableListOf<ByteArray>()
        collectByteFields(packetBytes, depth = 0, found16 = found16, found32 = found32)
        val nonce = found16.firstOrNull() ?: return null
        val sign = found32.firstOrNull() ?: found16.getOrNull(1) ?: ByteArray(0)
        return nonce to sign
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

    fun bytesToHexPreview(bytes: ByteArray, maxBytes: Int = 20): String {
        if (bytes.isEmpty()) return "(trống)"
        val slice = bytes.take(maxBytes)
        val hex = slice.joinToString(" ") { String.format("%02X", it.toInt() and 0xFF) }
        return if (bytes.size > maxBytes) "$hex … (${bytes.size}B)" else hex
    }
}
