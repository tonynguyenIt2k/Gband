package com.example.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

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
        private const val MASS_SAFE_SLICE_SIZE = 884 // 4B <HH header + 880B frag (verified Mi Fitness / Vela-v5 slice size)
        private const val SOCKET_SUBWRITE_SIZE = 1024 // Send <= 1024B L1 frame in a single atomic RFCOMM write
        private const val CHUNK_PACE_MS = 75L // Verified ~0.075s inter-chunk pacing per Vela-v5 PROTOCOL.md
        private const val MAX_CHUNK_RETRIES = 2
    }

    sealed interface SppUploadResult {
        data class Success(
            val transportLabel: String,
            val bytesSent: Int,
            val installedApps: List<XiaomiVelaProto.RpkInstalledApp>? = null
        ) : SppUploadResult
        data class Failed(
            val diagnostic: String,
            val rpkInstallStatus: Int? = null,
            val hadExistingSamePackage: Boolean = false,
            val watchChunkSize: Int = 12_288
        ) : SppUploadResult
    }

    sealed interface WatchAppsResult {
        data class Success(
            val apps: List<XiaomiVelaProto.RpkInstalledApp>,
            val transportLabel: String
        ) : WatchAppsResult
        data class Failed(val diagnostic: String) : WatchAppsResult
    }

    sealed interface WatchNavLinkState {
        data object Disconnected : WatchNavLinkState
        data object Connecting : WatchNavLinkState
        data class SppReady(val transportLabel: String) : WatchNavLinkState
        data class WatchAppLinked(
            val transportLabel: String,
            val envelopeSummary: String
        ) : WatchNavLinkState
    }

    private data class WatchPbReply(
        val packetType: Int?,
        val packetId: Int?,
        val plaintext: ByteArray
    )

    private class AuthenticatedSppSession(
        val macAddress: String,
        val transportLabel: String,
        val socket: BluetoothSocket,
        val input: InputStream,
        val out: OutputStream,
        val sessionParams: XiaomiVelaProto.SessionConfigParams,
        val sessionKeys: XiaomiVelaProto.SessionKeys,
        var activeCipherMode: XiaomiVelaProto.DataCipherMode,
        var lockedCipherMode: XiaomiVelaProto.DataCipherMode?,
        var txSeq: Int,
        var txEncCounter: Int,
        var rxEncCounter: Int,
        val seenRxSignatures: HashSet<String>
    ) {
        val writeLock = Any()
        val ackQueue = LinkedBlockingQueue<Int>()
        val replyQueue = LinkedBlockingQueue<WatchPbReply>()
        val liveRxDedupMs = HashMap<String, Long>()
        val closed = AtomicBoolean(false)
        @Volatile
        var rxLoopRunning: Boolean = false
        @Volatile
        var rxThread: Thread? = null

        fun isAlive(): Boolean = !closed.get() && try {
            socket.isConnected
        } catch (_: Exception) {
            false
        }

        fun closeQuietly() {
            closed.set(true)
            rxLoopRunning = false
            try {
                socket.close()
            } catch (_: Exception) {
                // Safe close
            }
            try {
                rxThread?.interrupt()
            } catch (_: Exception) {
                // Safe ignore
            }
            rxThread = null
        }
    }

    private sealed interface SppAuthResult {
        data class Ready(val session: AuthenticatedSppSession) : SppAuthResult
        data class Failed(val diagnostic: String) : SppAuthResult
    }

    private val sppMutex = Mutex()
    @Volatile
    private var liveNavSession: AuthenticatedSppSession? = null
    @Volatile
    private var learnedEnvelope: XiaomiVelaProto.LearnedInterconnectEnvelope? = null
    @Volatile
    private var cachedWatchAppSha: ByteArray = ByteArray(0)
    @Volatile
    private var lastActiveInterconnectJson: String? = null
    @Volatile
    private var lastInterconnectPkgId: String = "com.aistudio.bandnav.mxbvkp"
    @Volatile
    private var lastHandshakeLoggedAtMs: Long = 0L
    private val lastRxDiagnosticLogMs = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private val _navLinkState = MutableStateFlow<WatchNavLinkState>(WatchNavLinkState.Disconnected)
    val navLinkState: StateFlow<WatchNavLinkState> = _navLinkState.asStateFlow()

    private val bluetoothAdapter: BluetoothAdapter?
        get() = (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    fun closeLiveNavSession() {
        val current = liveNavSession
        liveNavSession = null
        lastActiveInterconnectJson = null
        current?.closeQuietly()
        _navLinkState.value = WatchNavLinkState.Disconnected
    }

    fun isLiveNavSessionAlive(): Boolean = liveNavSession?.isAlive() == true

    private fun writeFrameLocked(active: AuthenticatedSppSession, frame: ByteArray, label: String) {
        synchronized(active.writeLock) {
            safeWriteFrame(active.socket, active.out, frame, label)
        }
    }

    private fun startLiveSessionReader(active: AuthenticatedSppSession) {
        if (active.rxLoopRunning) return
        active.rxLoopRunning = true
        val t = Thread({
            while (!active.closed.get() && active.isAlive()) {
                when (val res = XiaomiVelaProto.readNextFrameDetailed(active.input, 450L)) {
                    is XiaomiVelaProto.FrameReadResult.Timeout -> continue
                    is XiaomiVelaProto.FrameReadResult.StreamClosed -> {
                        val wasAlive = !active.closed.getAndSet(true)
                        if (liveNavSession === active) {
                            liveNavSession = null
                            _navLinkState.value = WatchNavLinkState.Disconnected
                        }
                        if (wasAlive) {
                            onLog("Vela NAV", "Kênh SPP dẫn đường đã ngắt (${res.reason})", false)
                        }
                        break
                    }
                    is XiaomiVelaProto.FrameReadResult.Frame -> {
                        val f = res.frame
                        if (f.type == XiaomiVelaProto.FRAME_ACK) {
                            active.ackQueue.offer(f.seq and 0xFF)
                        } else if (f.type == XiaomiVelaProto.FRAME_DATA && f.body.size > 2) {
                            try {
                                writeFrameLocked(active, XiaomiVelaProto.buildAckFrame(f.seq), "ACK(LiveRx)")
                            } catch (_: IOException) {
                                active.closed.set(true)
                                break
                            }
                            val l2Channel = f.body[0]
                            val opcode = f.body[1]
                            val rawPayload = f.body.copyOfRange(2, f.body.size)
                            val sig = "${f.seq}:${l2Channel.toInt() and 0xFF}:${rawPayload.contentHashCode()}"
                            val nowRx = System.currentTimeMillis()
                            val isDuplicateRetransmit = synchronized(active.liveRxDedupMs) {
                                val prevAt = active.liveRxDedupMs[sig]
                                if (prevAt != null && (nowRx - prevAt) < 1_200L) {
                                    true
                                } else {
                                    if (active.liveRxDedupMs.size > 256) {
                                        active.liveRxDedupMs.entries.removeAll { (nowRx - it.value) > 5_000L }
                                    }
                                    active.liveRxDedupMs[sig] = nowRx
                                    false
                                }
                            }
                            if (isDuplicateRetransmit) continue

                            val dec = XiaomiVelaProto.decryptDataPayloadAuto(
                                opcode = opcode,
                                rawPayload = rawPayload,
                                frameSeq = f.seq,
                                sessionKeys = active.sessionKeys,
                                lockedMode = active.lockedCipherMode,
                                expectedCounter = active.rxEncCounter
                            )
                            val inspectedBytes = if (dec.verified) dec.plaintext else rawPayload
                            if (dec.verified) {
                                active.rxEncCounter = maxOf(active.rxEncCounter + 1, dec.counterUsed + 1)
                                if (dec.mode != null && active.lockedCipherMode == null) {
                                    active.lockedCipherMode = dec.mode
                                    active.activeCipherMode = dec.mode
                                }
                                active.replyQueue.offer(WatchPbReply(dec.packetType, dec.packetId, dec.plaintext))
                            }

                            // Auto-discover BandNav 11 QuickApp @system.interconnect handshake envelope!
                            val incomingIc = XiaomiVelaProto.inspectIncomingInterconnectPacket(l2Channel, inspectedBytes)
                            if (incomingIc != null) {
                                val prevEnv = learnedEnvelope
                                learnedEnvelope = incomingIc.envelope
                                _navLinkState.value = WatchNavLinkState.WatchAppLinked(
                                    transportLabel = active.transportLabel,
                                    envelopeSummary = incomingIc.envelope.describe()
                                )
                                val now = System.currentTimeMillis()
                                if (prevEnv == null || (now - lastHandshakeLoggedAtMs) > 15_000L) {
                                    lastHandshakeLoggedAtMs = now
                                    onLog(
                                        "Vela IC",
                                        "BandNav 11 trên đồng hồ đã bắt tay (${incomingIc.envelope.describe()})!",
                                        true
                                    )
                                }
                                // Immediately push the active navigation HUD frame back on hello/tap!
                                val pendingJson = lastActiveInterconnectJson
                                if (!pendingJson.isNullOrBlank() && incomingIc.jsonText.contains("hello")) {
                                    try {
                                        val (ch, pkt) = XiaomiVelaProto.buildInterconnectFromTemplate(
                                            template = incomingIc.envelope,
                                            packageId = lastInterconnectPkgId,
                                            payloadBytes = pendingJson.toByteArray(Charsets.UTF_8)
                                        )
                                        sendEncryptedFrameAsync(active, ch, pkt, "NavReplay")
                                    } catch (_: Exception) {
                                        // Best-effort instant replay
                                    }
                                }
                            } else {
                                val pkgQuery = XiaomiVelaProto.inspectIncomingWatchPackageQuery(
                                    l2Channel = l2Channel,
                                    decryptedPayload = inspectedBytes,
                                    targetPackageId = lastInterconnectPkgId
                                )
                                if (pkgQuery != null) {
                                    onLog(
                                        "Vela IC",
                                        "Đồng hồ hỏi trạng thái app (${pkgQuery.summary}) hex=${XiaomiVelaProto.bytesToHexPreview(inspectedBytes, 32)}",
                                        true
                                    )
                                    XiaomiVelaProto.buildWatchPackageQueryAckReply(pkgQuery)?.let { (ackCh, ackPkt) ->
                                        try {
                                            sendEncryptedFrameAsync(active, ackCh, ackPkt, "WatchAppQueryAck")
                                        } catch (_: Exception) {
                                            // Best-effort companion ready reply
                                        }
                                    }
                                } else {
                                    val chInt = l2Channel.toInt() and 0xFF
                                    val isInterconnectCandidate = chInt != 1 ||
                                        dec.packetType in setOf(18, 20, 25, 26, 27, 28)
                                    val logKey = "$chInt:${dec.packetType ?: -1}:${dec.packetId ?: -1}:${dec.verified}"
                                    val now = System.currentTimeMillis()
                                    val prev = lastRxDiagnosticLogMs[logKey] ?: 0L
                                    val throttleMs = if (isInterconnectCandidate) 2_500L else 10_000L
                                    if (now - prev > throttleMs) {
                                        lastRxDiagnosticLogMs[logKey] = now
                                        val ascii = inspectedBytes
                                            .filter { it in 32..126 }
                                            .toByteArray()
                                            .toString(Charsets.US_ASCII)
                                            .take(40)
                                        val asciiSuffix = if (ascii.length >= 4) " txt=\"$ascii\"" else ""
                                        onLog(
                                            "Vela RX",
                                            "ch=$chInt op=${opcode.toInt() and 0xFF} ok=${dec.verified} t=${dec.packetType ?: "-"} id=${dec.packetId ?: "-"} hex=${XiaomiVelaProto.bytesToHexPreview(inspectedBytes, 28)}$asciiSuffix",
                                            true
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            active.rxLoopRunning = false
        }, "BandNav-SppLiveRx")
        t.isDaemon = true
        active.rxThread = t
        t.start()
    }

    private fun sendEncryptedFrameAsync(
        active: AuthenticatedSppSession,
        channel: Byte,
        plaintextPayload: ByteArray,
        label: String
    ): Int {
        val seq: Int
        val frame: ByteArray
        synchronized(active.writeLock) {
            seq = active.txSeq++
            val encCtr = active.txEncCounter++
            val encPayload = XiaomiVelaProto.encryptDataPayload(
                mode = active.activeCipherMode,
                sessionKeys = active.sessionKeys,
                plaintext = plaintextPayload,
                counter = encCtr
            )
            frame = XiaomiVelaProto.buildDataFrame(
                seq = seq,
                channel = channel,
                opcode = XiaomiVelaProto.OPCODE_ENCRYPTED,
                payload = encPayload
            )
            safeWriteFrame(active.socket, active.out, frame, "$label(seq=$seq)")
        }
        return seq and 0xFF
    }

    private data class PbSendOutcome(
        val acked: Boolean,
        val socketDied: Boolean,
        val watchReplyInfo: String? = null
    )

    private fun sendEncryptedPbPacket(
        active: AuthenticatedSppSession,
        plaintextProto: ByteArray,
        label: String,
        channel: Byte = XiaomiVelaProto.CHANNEL_PB,
        expectedReplyType: Int? = null,
        waitTimeoutMs: Long = 1_400L,
        waitForWatchReplyMs: Long = 0L
    ): PbSendOutcome {
        if (active.rxLoopRunning) {
            active.ackQueue.clear()
            active.replyQueue.clear()
            val expectedSeq = try {
                sendEncryptedFrameAsync(active, channel, plaintextProto, label)
            } catch (_: IOException) {
                active.closed.set(true)
                return PbSendOutcome(acked = false, socketDied = true)
            }

            var acked = false
            var replyInfo: String? = null
            val deadline = System.currentTimeMillis() + waitTimeoutMs
            while (System.currentTimeMillis() < deadline && active.isAlive()) {
                val rem = (deadline - System.currentTimeMillis()).coerceAtLeast(30L)
                val ackSeq = active.ackQueue.poll(minOf(rem, 90L), TimeUnit.MILLISECONDS)
                if (ackSeq != null && ackSeq == expectedSeq) {
                    acked = true
                    break
                }
                val reply = active.replyQueue.poll()
                if (reply != null && expectedReplyType != null && reply.packetType == expectedReplyType) {
                    acked = true
                    replyInfo = "type=${reply.packetType},id=${reply.packetId}"
                    break
                }
            }

            if (acked && replyInfo == null && waitForWatchReplyMs > 0L && active.isAlive()) {
                val replyDeadline = System.currentTimeMillis() + waitForWatchReplyMs
                while (System.currentTimeMillis() < replyDeadline && active.isAlive()) {
                    val rem = (replyDeadline - System.currentTimeMillis()).coerceAtLeast(25L)
                    val reply = active.replyQueue.poll(minOf(rem, 60L), TimeUnit.MILLISECONDS)
                    if (reply != null && (expectedReplyType == null || reply.packetType == expectedReplyType)) {
                        replyInfo = "type=${reply.packetType},id=${reply.packetId}"
                        break
                    }
                }
            }
            return PbSendOutcome(acked = acked, socketDied = !active.isAlive(), watchReplyInfo = replyInfo)
        }

        // Direct synchronous read path (for one-shot non-reader sessions)
        val seq = sendEncryptedFrameAsync(active, channel, plaintextProto, label)
        var acked = false
        var socketDied = false
        var replyInfo: String? = null
        val deadline = System.currentTimeMillis() + waitTimeoutMs
        while (System.currentTimeMillis() < deadline && !acked) {
            val rem = (deadline - System.currentTimeMillis()).coerceAtLeast(40L)
            when (val res = XiaomiVelaProto.readNextFrameDetailed(active.input, rem)) {
                is XiaomiVelaProto.FrameReadResult.StreamClosed -> {
                    socketDied = true
                    break
                }
                XiaomiVelaProto.FrameReadResult.Timeout -> break
                is XiaomiVelaProto.FrameReadResult.Frame -> {
                    val f = res.frame
                    if (f.type == XiaomiVelaProto.FRAME_ACK && f.seq == seq) {
                        acked = true
                    } else if (f.type == XiaomiVelaProto.FRAME_DATA && f.body.size > 2) {
                        writeFrameLocked(active, XiaomiVelaProto.buildAckFrame(f.seq), "ACK(WatchData)")
                        val rawPayload = f.body.copyOfRange(2, f.body.size)
                        val sig = "${f.seq}:${rawPayload.contentHashCode()}"
                        if (active.seenRxSignatures.add(sig)) {
                            val dec = XiaomiVelaProto.decryptDataPayloadAuto(
                                opcode = f.body[1],
                                rawPayload = rawPayload,
                                frameSeq = f.seq,
                                sessionKeys = active.sessionKeys,
                                lockedMode = active.lockedCipherMode,
                                expectedCounter = active.rxEncCounter
                            )
                            if (dec.verified) {
                                active.rxEncCounter = maxOf(active.rxEncCounter + 1, dec.counterUsed + 1)
                                if (dec.mode != null && active.lockedCipherMode == null) {
                                    active.lockedCipherMode = dec.mode
                                    active.activeCipherMode = dec.mode
                                }
                                if (expectedReplyType != null && dec.packetType == expectedReplyType) {
                                    acked = true
                                    replyInfo = "type=${dec.packetType},id=${dec.packetId}"
                                }
                            }
                        }
                    }
                }
            }
        }
        return PbSendOutcome(acked = acked, socketDied = socketDied, watchReplyInfo = replyInfo)
    }

    private fun primeLiveNavSessionCipherAndSha(session: AuthenticatedSppSession) {
        if (session.lockedCipherMode == null || cachedWatchAppSha.isEmpty()) {
            try {
                queryRpkListOnSession(session, timeoutMs = 1_400L)
            } catch (_: Exception) {
                // Non-fatal: continue with live session
            }
        }
    }

    private fun attachLiveNavSession(session: AuthenticatedSppSession) {
        primeLiveNavSessionCipherAndSha(session)
        liveNavSession = session
        startLiveSessionReader(session)
        val env = learnedEnvelope
        _navLinkState.value = if (env != null) {
            WatchNavLinkState.WatchAppLinked(session.transportLabel, env.describe())
        } else {
            WatchNavLinkState.SppReady(session.transportLabel)
        }
    }

    /**
     * Opens and authenticates the persistent bidirectional Vela-v5 SPP navigation channel so the
     * phone immediately listens for BandNav 11 QuickApp `hello` handshakes and delivers turns with
     * zero reconnect delay.
     */
    @SuppressLint("MissingPermission")
    suspend fun ensureLiveNavSessionOpen(
        macAddress: String,
        authKeyHex: String
    ): Boolean = sppMutex.withLock {
        withContext(Dispatchers.IO) {
            val existing = liveNavSession
            if (existing != null && existing.macAddress.equals(macAddress, ignoreCase = true) && existing.isAlive()) {
                return@withContext true
            }
            closeLiveNavSession()
            _navLinkState.value = WatchNavLinkState.Connecting
            when (val authRes = openAndAuthenticateSpp(
                macAddress = macAddress,
                authKeyHex = authKeyHex,
                onStatus = { _, _ -> },
                verboseLogs = false
            )) {
                is SppAuthResult.Ready -> {
                    attachLiveNavSession(authRes.session)
                    onLog(
                        "Vela NAV",
                        "Đã mở kênh SPP dẫn đường trực tiếp (${authRes.session.transportLabel}, cipher=${authRes.session.lockedCipherMode ?: authRes.session.activeCipherMode}) — mở BandNav 11 trên đồng hồ để đồng bộ",
                        true
                    )
                    true
                }
                is SppAuthResult.Failed -> {
                    _navLinkState.value = WatchNavLinkState.Disconnected
                    onLog("Vela NAV", "Chưa mở được kênh SPP chỉ dẫn: ${authRes.diagnostic}", false)
                    false
                }
            }
        }
    }

    /**
     * Pushes a turn-by-turn navigation update directly to Xiaomi Smart Band 11 over the persistent
     * encrypted Vela-v5 SPP channel:
     * 1. Compact JSON `nav_frame` Interconnect payload addressed to `BandNav 11` QuickApp
     *    (using the watch-learned wire envelope once `hello` is received, or multi-format Vela-v5 probing).
     * 2. Direct watch notification (`WearPacket { type=7 NOTIFICATION, id=0 }`) when [sendNotificationBanner]
     *    is true (turn changes, milestones, or when the watch QuickApp is not yet handshaked).
     */
    @SuppressLint("MissingPermission")
    suspend fun sendNavigationAlertOverSpp(
        macAddress: String,
        authKeyHex: String,
        title: String,
        body: String,
        subTitle: String = "",
        uid: Int = 1001,
        interconnectPackageId: String? = null,
        interconnectJsonPayload: String? = null,
        sendNotificationBanner: Boolean = true
    ): Boolean = sppMutex.withLock {
        withContext(Dispatchers.IO) {
            val targetPkg = interconnectPackageId?.takeIf { it.isNotBlank() } ?: "com.aistudio.bandnav.mxbvkp"
            val jsonStr = interconnectJsonPayload?.takeIf { it.isNotBlank() }
            val jsonBytes = jsonStr?.toByteArray(Charsets.UTF_8)
            if (jsonStr != null) {
                lastActiveInterconnectJson = jsonStr
                lastInterconnectPkgId = targetPkg
            }

            val notifProto = XiaomiVelaProto.buildDirectNotificationPacket(
                title = title,
                body = body,
                subTitle = subTitle,
                uid = uid
            )

            for (attempt in 1..2) {
                var session = liveNavSession
                val reused = session != null &&
                    session.macAddress.equals(macAddress, ignoreCase = true) &&
                    session.isAlive()

                if (!reused) {
                    closeLiveNavSession()
                    _navLinkState.value = WatchNavLinkState.Connecting
                    when (val authRes = openAndAuthenticateSpp(
                        macAddress = macAddress,
                        authKeyHex = authKeyHex,
                        onStatus = { _, _ -> },
                        verboseLogs = false
                    )) {
                        is SppAuthResult.Ready -> {
                            session = authRes.session
                            attachLiveNavSession(session)
                        }
                        is SppAuthResult.Failed -> {
                            _navLinkState.value = WatchNavLinkState.Disconnected
                            onLog("Vela NAV", "Chưa mở được kênh SPP chỉ dẫn: ${authRes.diagnostic}", false)
                            return@withContext false
                        }
                    }
                }

                val active = session ?: return@withContext false
                val sentOk = try {
                    var anyAcked = false
                    var quickAppAcked = false
                    var socketDied = false

                    // 1. Push compact JSON nav_frame to BandNav 11 QuickApp on the wrist
                    if (jsonBytes != null && active.isAlive()) {
                        val env = learnedEnvelope
                        if (env != null) {
                            val (ch, pkt) = XiaomiVelaProto.buildInterconnectFromTemplate(env, targetPkg, jsonBytes)
                            val out = sendEncryptedPbPacket(
                                active = active,
                                plaintextProto = pkt,
                                label = "NavLearned",
                                channel = ch,
                                expectedReplyType = env.packetType.takeIf { it > 0 },
                                waitTimeoutMs = 900L,
                                waitForWatchReplyMs = 120L
                            )
                            if (out.socketDied) socketDied = true
                            if (out.acked) {
                                anyAcked = true
                                quickAppAcked = true
                            }
                        } else {
                            // Probe known Xiaomi Vela-v5 QuickApp interconnect schemas until watch sends hello
                            data class ProbeCandidate(
                                val label: String,
                                val channel: Byte,
                                val expectedType: Int?,
                                val payload: ByteArray
                            )
                            val candidates = listOf(
                                ProbeCandidate("NavMIS", XiaomiVelaProto.CHANNEL_PB, XiaomiVelaProto.PACKET_TYPE_INTERCONNECT, XiaomiVelaProto.buildInterconnectMessagePacket(targetPkg, jsonBytes)),
                                ProbeCandidate("NavMISFlat", XiaomiVelaProto.CHANNEL_PB, XiaomiVelaProto.PACKET_TYPE_INTERCONNECT, XiaomiVelaProto.buildInterconnectFlatMessagePacket(targetPkg, jsonBytes)),
                                ProbeCandidate("NavIC25", XiaomiVelaProto.CHANNEL_PB, XiaomiVelaProto.PACKET_TYPE_INTERCONNECTION_25, XiaomiVelaProto.buildInterconnection25MessagePacket(targetPkg, jsonBytes, cachedWatchAppSha)),
                                ProbeCandidate("NavQAIC4", XiaomiVelaProto.CHANNEL_PB, XiaomiVelaProto.PACKET_TYPE_THIRDPARTY_APP, XiaomiVelaProto.buildThirdPartyAppMessagePacket(targetPkg, jsonBytes, cachedWatchAppSha, XiaomiVelaProto.RPK_SUBTYPE_MESSAGE)),
                                ProbeCandidate("NavQAIC5", XiaomiVelaProto.CHANNEL_PB, XiaomiVelaProto.PACKET_TYPE_THIRDPARTY_APP, XiaomiVelaProto.buildThirdPartyAppMessagePacket(targetPkg, jsonBytes, cachedWatchAppSha, XiaomiVelaProto.RPK_SUBTYPE_APP_DATA)),
                                ProbeCandidate("NavIC18", XiaomiVelaProto.CHANNEL_PB, XiaomiVelaProto.PACKET_TYPE_INTERCONNECT_LEGACY, XiaomiVelaProto.buildLegacyInterconnectMessagePacket(targetPkg, jsonBytes)),
                                ProbeCandidate("NavLyra", XiaomiVelaProto.CHANNEL_LYRA, null, XiaomiVelaProto.buildLyraInterconnectPayload(targetPkg, jsonBytes, cachedWatchAppSha))
                            )
                            for (cand in candidates) {
                                if (!active.isAlive()) {
                                    socketDied = true
                                    break
                                }
                                val out = sendEncryptedPbPacket(
                                    active = active,
                                    plaintextProto = cand.payload,
                                    label = cand.label,
                                    channel = cand.channel,
                                    expectedReplyType = cand.expectedType,
                                    waitTimeoutMs = 380L,
                                    waitForWatchReplyMs = 60L
                                )
                                if (out.socketDied) {
                                    socketDied = true
                                    break
                                }
                                if (out.acked) {
                                    anyAcked = true
                                    quickAppAcked = true
                                }
                                // Stop probing extra formats if the watch replied or learnedEnvelope just locked!
                                if (learnedEnvelope != null) break
                            }
                        }
                    }

                    // 2. Push direct encrypted SPP turn notification when requested (avoids spamming banners while watch HUD is actively linked)
                    if (!socketDied && sendNotificationBanner && active.isAlive()) {
                        val notifOutcome = sendEncryptedPbPacket(
                            active = active,
                            plaintextProto = notifProto,
                            label = "NavNotify",
                            expectedReplyType = XiaomiVelaProto.PACKET_TYPE_NOTIFICATION,
                            waitTimeoutMs = 1_200L
                        )
                        if (notifOutcome.socketDied) {
                            socketDied = true
                        } else if (notifOutcome.acked) {
                            anyAcked = true
                        }
                    }

                    if (socketDied) {
                        closeLiveNavSession()
                        false
                    } else {
                        val suffix = if (reused) " (kênh sẵn)" else " (${active.transportLabel})"
                        val appSuffix = when {
                            learnedEnvelope != null -> " + HUD đồng hồ (đã bắt tay)"
                            quickAppAcked -> " + đồng bộ HUD app"
                            else -> ""
                        }
                        if (anyAcked) {
                            onLog("Vela NAV", "Đã đẩy chỉ dẫn$suffix$appSuffix: $title — $body", true)
                        } else {
                            onLog("Vela NAV", "Đã gửi gói chỉ dẫn qua SPP$appSuffix ($title)", true)
                        }
                        true
                    }
                } catch (e: IOException) {
                    closeLiveNavSession()
                    if (reused && attempt == 1) {
                        false // Retry once on a fresh RFCOMM socket
                    } else {
                        onLog("Vela NAV", "Lỗi gửi chỉ dẫn qua SPP: ${e.message ?: "socket đóng"}", false)
                        return@withContext false
                    }
                }

                if (sentOk) return@withContext true
                if (!reused) return@withContext false
            }
            false
        }
    }

    /**
     * Sends `{"type":"nav_stop"}` to the BandNav 11 watch QuickApp so the watch cleanly returns
     * from active navigation HUD back to standby mode, then closes the live SPP session.
     */
    @SuppressLint("MissingPermission")
    suspend fun sendStopNavigationOverSpp(
        packageId: String = "com.aistudio.bandnav.mxbvkp"
    ) = sppMutex.withLock {
        withContext(Dispatchers.IO) {
            val active = liveNavSession
            lastActiveInterconnectJson = null
            if (active != null && active.isAlive()) {
                val stopBytes = XiaomiVelaProto.buildStopNavigationJson().toByteArray(Charsets.UTF_8)
                try {
                    val env = learnedEnvelope
                    if (env != null) {
                        val (ch, pkt) = XiaomiVelaProto.buildInterconnectFromTemplate(env, packageId, stopBytes)
                        sendEncryptedPbPacket(active, pkt, "NavStop", channel = ch, waitTimeoutMs = 450L)
                    } else {
                        sendEncryptedPbPacket(
                            active,
                            XiaomiVelaProto.buildInterconnectMessagePacket(packageId, stopBytes),
                            "NavStopMIS",
                            waitTimeoutMs = 350L
                        )
                        sendEncryptedPbPacket(
                            active,
                            XiaomiVelaProto.buildThirdPartyAppMessagePacket(packageId, stopBytes, cachedWatchAppSha),
                            "NavStopQAIC",
                            waitTimeoutMs = 350L
                        )
                    }
                } catch (_: Exception) {
                    // Best-effort stop signal
                }
            }
            closeLiveNavSession()
        }
    }

    private fun queryRpkListOnSession(
        active: AuthenticatedSppSession,
        timeoutMs: Long = 3_800L
    ): List<XiaomiVelaProto.RpkInstalledApp>? {
        val listProto = XiaomiVelaProto.buildRpkListRequestPacket()
        val seq = active.txSeq++
        val enc = XiaomiVelaProto.encryptDataPayload(
            mode = active.activeCipherMode,
            sessionKeys = active.sessionKeys,
            plaintext = listProto,
            counter = active.txEncCounter++
        )
        val frame = XiaomiVelaProto.buildDataFrame(
            seq = seq,
            channel = XiaomiVelaProto.CHANNEL_PB,
            opcode = XiaomiVelaProto.OPCODE_ENCRYPTED,
            payload = enc
        )
        safeWriteFrame(active.socket, active.out, frame, "WatchRpkList(seq=$seq)")

        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val rem = (deadline - System.currentTimeMillis()).coerceAtLeast(60L)
            when (val res = XiaomiVelaProto.readNextFrameDetailed(active.input, rem)) {
                is XiaomiVelaProto.FrameReadResult.StreamClosed -> return null
                XiaomiVelaProto.FrameReadResult.Timeout -> return null
                is XiaomiVelaProto.FrameReadResult.Frame -> {
                    val f = res.frame
                    if (f.type == XiaomiVelaProto.FRAME_DATA && f.body.size > 2) {
                        safeWriteFrame(active.socket, active.out, XiaomiVelaProto.buildAckFrame(f.seq), "ACK(WatchRpkList)")
                        val rawPayload = f.body.copyOfRange(2, f.body.size)
                        val sig = "${f.seq}:${rawPayload.contentHashCode()}"
                        if (!active.seenRxSignatures.add(sig)) continue
                        val dec = XiaomiVelaProto.decryptDataPayloadAuto(
                            opcode = f.body[1],
                            rawPayload = rawPayload,
                            frameSeq = f.seq,
                            sessionKeys = active.sessionKeys,
                            lockedMode = active.lockedCipherMode,
                            expectedCounter = active.rxEncCounter
                        )
                        if (dec.verified) {
                            active.rxEncCounter = maxOf(active.rxEncCounter + 1, dec.counterUsed + 1)
                            if (dec.mode != null && active.lockedCipherMode == null) {
                                active.lockedCipherMode = dec.mode
                                active.activeCipherMode = dec.mode
                            }
                            val parsed = XiaomiVelaProto.parseRpkListResponse(dec.plaintext)
                            if (parsed != null) {
                                parsed.firstOrNull {
                                    it.packageId.equals(lastInterconnectPkgId, ignoreCase = true) && it.shaBytes.isNotEmpty()
                                }?.let { cachedWatchAppSha = it.shaBytes }
                                return parsed
                            }
                        }
                    }
                }
            }
        }
        return null
    }

    private fun sendRpkDeleteOnSession(
        active: AuthenticatedSppSession,
        delProto: ByteArray,
        label: String,
        timeoutMs: Long = 2_200L
    ): Boolean {
        val seq = active.txSeq++
        val enc = XiaomiVelaProto.encryptDataPayload(
            mode = active.activeCipherMode,
            sessionKeys = active.sessionKeys,
            plaintext = delProto,
            counter = active.txEncCounter++
        )
        val frame = XiaomiVelaProto.buildDataFrame(
            seq = seq,
            channel = XiaomiVelaProto.CHANNEL_PB,
            opcode = XiaomiVelaProto.OPCODE_ENCRYPTED,
            payload = enc
        )
        safeWriteFrame(active.socket, active.out, frame, "$label(seq=$seq)")

        var ackedOrReplied = false
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val rem = (deadline - System.currentTimeMillis()).coerceAtLeast(60L)
            when (val res = XiaomiVelaProto.readNextFrameDetailed(active.input, rem)) {
                is XiaomiVelaProto.FrameReadResult.StreamClosed -> break
                XiaomiVelaProto.FrameReadResult.Timeout -> break
                is XiaomiVelaProto.FrameReadResult.Frame -> {
                    val f = res.frame
                    if (f.type == XiaomiVelaProto.FRAME_ACK && f.seq == (seq and 0xFF)) {
                        ackedOrReplied = true
                    } else if (f.type == XiaomiVelaProto.FRAME_DATA && f.body.size > 2) {
                        safeWriteFrame(active.socket, active.out, XiaomiVelaProto.buildAckFrame(f.seq), "ACK($label)")
                        val rawPayload = f.body.copyOfRange(2, f.body.size)
                        val sig = "${f.seq}:${rawPayload.contentHashCode()}"
                        if (!active.seenRxSignatures.add(sig)) continue
                        val dec = XiaomiVelaProto.decryptDataPayloadAuto(
                            opcode = f.body[1],
                            rawPayload = rawPayload,
                            frameSeq = f.seq,
                            sessionKeys = active.sessionKeys,
                            lockedMode = active.lockedCipherMode,
                            expectedCounter = active.rxEncCounter
                        )
                        if (dec.verified) {
                            active.rxEncCounter = maxOf(active.rxEncCounter + 1, dec.counterUsed + 1)
                            if (dec.mode != null && active.lockedCipherMode == null) {
                                active.lockedCipherMode = dec.mode
                                active.activeCipherMode = dec.mode
                            }
                            if (dec.packetType == XiaomiVelaProto.PACKET_TYPE_THIRDPARTY_APP) {
                                onLog(
                                    "Vela RPK",
                                    "Đồng hồ phản hồi $label (sub=${dec.packetId}, hex=${XiaomiVelaProto.bytesToHexPreview(dec.plaintext, 32)})",
                                    true
                                )
                                return true
                            }
                        }
                    }
                }
            }
        }
        return ackedOrReplied
    }

    /**
     * Queries all installed third-party QuickApps (`.rpk`) directly from Mi Band 11 via Vela-v5 `RpkList` (`type=20, sub=0`).
     */
    @SuppressLint("MissingPermission")
    suspend fun queryInstalledRpkAppsOverSpp(
        macAddress: String,
        authKeyHex: String
    ): WatchAppsResult = sppMutex.withLock {
        withContext(Dispatchers.IO) {
            closeLiveNavSession()
            val authRes = openAndAuthenticateSpp(
                macAddress = macAddress,
                authKeyHex = authKeyHex,
                onStatus = { _, _ -> },
                verboseLogs = false
            )
            val active = when (authRes) {
                is SppAuthResult.Ready -> authRes.session
                is SppAuthResult.Failed -> {
                    onLog("Vela RPK", "Chưa kết nối được SPP để đọc ứng dụng: ${authRes.diagnostic}", false)
                    return@withContext WatchAppsResult.Failed(authRes.diagnostic)
                }
            }

            try {
                val apps = queryRpkListOnSession(active, timeoutMs = 4_000L)
                if (apps != null) {
                    val summary = if (apps.isEmpty()) {
                        "Đồng hồ chưa cài ứng dụng bên thứ 3 nào (0 app)"
                    } else {
                        "Đã đọc ${apps.size} ứng dụng trên đồng hồ: " + apps.joinToString(", ") { it.name }
                    }
                    onLog("Vela RPK", summary, true)
                    WatchAppsResult.Success(apps = apps, transportLabel = active.transportLabel)
                } else {
                    val msg = "Đồng hồ không trả về danh sách ứng dụng (RpkList hết thời gian chờ). Hãy thử lại."
                    onLog("Vela RPK", msg, false)
                    WatchAppsResult.Failed(msg)
                }
            } catch (e: IOException) {
                val msg = "Mất kết nối SPP khi đọc danh sách ứng dụng: ${e.message ?: "socket đóng"}"
                onLog("Vela RPK", msg, false)
                WatchAppsResult.Failed(msg)
            } finally {
                active.closeQuietly()
            }
        }
    }

    /**
     * Uninstalls a third-party QuickApp (`.rpk`) from Mi Band 11 via Vela-v5 `RpkDel` (`type=20, sub=3`)
     * and re-queries `RpkList` (`type=20, sub=0`) to strictly verify removal on the watch.
     */
    @SuppressLint("MissingPermission")
    suspend fun deleteInstalledRpkAppOverSpp(
        macAddress: String,
        authKeyHex: String,
        app: XiaomiVelaProto.RpkInstalledApp
    ): WatchAppsResult = sppMutex.withLock {
        withContext(Dispatchers.IO) {
            closeLiveNavSession()
            val authRes = openAndAuthenticateSpp(
                macAddress = macAddress,
                authKeyHex = authKeyHex,
                onStatus = { _, _ -> },
                verboseLogs = false
            )
            val active = when (authRes) {
                is SppAuthResult.Ready -> authRes.session
                is SppAuthResult.Failed -> {
                    onLog("Vela RPK", "Chưa kết nối được SPP để xoá ứng dụng: ${authRes.diagnostic}", false)
                    return@withContext WatchAppsResult.Failed(authRes.diagnostic)
                }
            }

            try {
                // Refresh SHA from watch if caller did not have raw shaBytes
                val beforeList = queryRpkListOnSession(active, timeoutMs = 2_800L)
                val liveMatch = beforeList?.firstOrNull { it.packageId.equals(app.packageId, ignoreCase = true) }
                if (beforeList != null && liveMatch == null) {
                    onLog("Vela RPK", "Ứng dụng ${app.name} (${app.packageId}) đã không còn trên đồng hồ", true)
                    return@withContext WatchAppsResult.Success(apps = beforeList, transportLabel = active.transportLabel)
                }
                val resolvedSha = when {
                    liveMatch != null && liveMatch.shaBytes.isNotEmpty() -> liveMatch.shaBytes
                    app.shaBytes.isNotEmpty() -> app.shaBytes
                    else -> ByteArray(0)
                }

                // Attempt 1: Standard nested RpkDel { rpkInfoList(1) { id(1), sha(2) } }
                onLog("Vela RPK", "Đang gửi lệnh xoá ${app.name} (${app.packageId}) khỏi đồng hồ…", true)
                val primaryDel = XiaomiVelaProto.buildRpkDeleteRequestPacket(app.packageId, resolvedSha)
                sendRpkDeleteOnSession(active, primaryDel, "RpkDelNested")
                Thread.sleep(500L)

                var afterList = queryRpkListOnSession(active, timeoutMs = 3_200L)
                var stillPresent = afterList?.any { it.packageId.equals(app.packageId, ignoreCase = true) } ?: true

                // Attempt 2: Alternate flat RpkDel { id(1), sha(2) } directly under field 5
                if (stillPresent && active.isAlive()) {
                    onLog("Vela RPK", "Thử định dạng RpkDel phẳng cho ${app.packageId}…", true)
                    val flatDel = XiaomiVelaProto.buildRpkDeleteFlatRequestPacket(app.packageId, resolvedSha)
                    sendRpkDeleteOnSession(active, flatDel, "RpkDelFlat")
                    Thread.sleep(500L)
                    afterList = queryRpkListOnSession(active, timeoutMs = 3_200L)
                    stillPresent = afterList?.any { it.packageId.equals(app.packageId, ignoreCase = true) } ?: true
                }

                if (afterList != null && !stillPresent) {
                    onLog("Vela RPK", "Đã xoá thành công ${app.name} (${app.packageId}) khỏi Mi Band 11!", true)
                    WatchAppsResult.Success(apps = afterList, transportLabel = active.transportLabel)
                } else if (afterList != null) {
                    val msg = "Đồng hồ chưa xoá được ${app.name} (${app.packageId}) — ứng dụng vẫn còn trong danh sách (${afterList.size} app)."
                    onLog("Vela RPK", msg, false)
                    WatchAppsResult.Failed(msg)
                } else {
                    val msg = "Đã gửi lệnh xoá ${app.name} nhưng không đọc lại được danh sách để xác minh. Hãy bấm Làm mới để kiểm tra."
                    onLog("Vela RPK", msg, false)
                    WatchAppsResult.Failed(msg)
                }
            } catch (e: IOException) {
                val msg = "Mất kết nối SPP khi xoá ứng dụng: ${e.message ?: "socket đóng"}"
                onLog("Vela RPK", msg, false)
                WatchAppsResult.Failed(msg)
            } finally {
                active.closeQuietly()
            }
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun tryInstallRpkOverSpp(
        macAddress: String,
        authKeyHex: String,
        rpkBytes: ByteArray,
        preferChunkedBlocks: Boolean = false,
        removeConflictingPackageFirst: Boolean = false,
        onStatus: (label: String, progress: Float) -> Unit,
        onProgress: (sentBytes: Int, totalBytes: Int) -> Unit
    ): SppUploadResult = sppMutex.withLock {
        closeLiveNavSession()
        tryInstallRpkOverSppLocked(
            macAddress = macAddress,
            authKeyHex = authKeyHex,
            rpkBytes = rpkBytes,
            preferChunkedBlocks = preferChunkedBlocks,
            removeConflictingPackageFirst = removeConflictingPackageFirst,
            onStatus = onStatus,
            onProgress = onProgress
        )
    }

    @SuppressLint("MissingPermission")
    private fun openAndAuthenticateSpp(
        macAddress: String,
        authKeyHex: String,
        onStatus: (label: String, progress: Float) -> Unit,
        verboseLogs: Boolean
    ): SppAuthResult {
        val adapter = bluetoothAdapter
            ?: return SppAuthResult.Failed("Thiết bị không hỗ trợ Bluetooth.")
        if (!adapter.isEnabled) {
            return SppAuthResult.Failed("Bluetooth đang tắt.")
        }

        try {
            if (adapter.isDiscovering) adapter.cancelDiscovery()
        } catch (_: Exception) {
            // Safe ignore
        }

        val remoteDevice: BluetoothDevice = try {
            adapter.getRemoteDevice(macAddress.uppercase(Locale.ROOT))
        } catch (_: Exception) {
            return SppAuthResult.Failed("Địa chỉ MAC không hợp lệ ($macAddress).")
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
            if (verboseLogs) onLog("Vela SPP", summary, false)
            return SppAuthResult.Failed(summary)
        }

        var txSeq = 0
        try {
            val out = connectedSocket.outputStream
            val input = connectedSocket.inputStream
            val authKeyBytes = hexToBytes(authKeyHex)

            if (verboseLogs) onLog("Vela SPP", "Đã kết nối $activeLabel — gửi SessionConfig TLV (22B)…", true)
            onStatus("Đang khởi tạo phiên Vela-v5…", 0.16f)

            // Step 1: 22-byte TLV SessionConfig Request
            val sessionCfgFrame = XiaomiVelaProto.buildSessionConfigFrame(seq = 0)
            safeWriteFrame(connectedSocket, out, sessionCfgFrame, "SessionConfig")

            var sessionParams = XiaomiVelaProto.SessionConfigParams()
            when (val cfgRes = XiaomiVelaProto.readNextFrameDetailed(input, timeoutMs = 2_500L)) {
                is XiaomiVelaProto.FrameReadResult.Frame -> {
                    sessionParams = XiaomiVelaProto.parseSessionConfigResponse(cfgRes.frame.body)
                    if (verboseLogs) {
                        onLog(
                            "Vela SPP",
                            "SessionConfig OK (Vela v${sessionParams.protocolVersion}, maxPkt=${sessionParams.maxPacketSize}, txWin=${sessionParams.txWindow}, timeout=${sessionParams.sendTimeoutMs}ms)",
                            true
                        )
                    }
                }
                is XiaomiVelaProto.FrameReadResult.StreamClosed -> {
                    val msg = "Đồng hồ đóng kênh SPP ngay sau SessionConfig: ${cfgRes.reason}"
                    if (verboseLogs) onLog("Vela SPP", msg, false)
                    connectedSocket.close()
                    return SppAuthResult.Failed(msg)
                }
                XiaomiVelaProto.FrameReadResult.Timeout -> {
                    if (verboseLogs) onLog("Vela SPP", "Không nhận phản hồi SessionConfig trong 2.5s — tiếp tục thử Auth", false)
                }
            }

            // Step 2: WearPacket Auth Step 1 (PhoneNonce = field 30, type=1, id=26)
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
                            if (verboseLogs) onLog("Vela SPP", msg, false)
                            connectedSocket.close()
                            return SppAuthResult.Failed(msg)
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
                if (verboseLogs) onLog("Vela SPP", msg, false)
                connectedSocket.close()
                return SppAuthResult.Failed(msg)
            }

            if (verboseLogs) {
                onLog(
                    "Vela SPP",
                    "Nhận WatchNonce (${deviceVerifyBody.size}B): ${XiaomiVelaProto.bytesToHexPreview(deviceVerifyBody, 16)}",
                    true
                )
            }

            // Step 3: HKDF-SHA256 ("miwear-auth"), verify watch HMAC & send AuthStep3
            onStatus("Đang thiết lập kênh mã hóa AES-128-CCM…", 0.40f)
            val nonceAndHmac = XiaomiVelaProto.extractWatchNonceAndHmac(deviceVerifyBody)
            if (nonceAndHmac == null) {
                connectedSocket.close()
                return SppAuthResult.Failed(
                    "Không tách được watchNonce từ phản hồi Auth (${XiaomiVelaProto.bytesToHexPreview(deviceVerifyBody)})."
                )
            }
            val (watchNonce, watchHmac) = nonceAndHmac
            val sessionKeys = XiaomiVelaProto.deriveSessionKeys(authKeyBytes, phoneNonce, watchNonce)

            if (watchHmac.size == 32) {
                val expectedWatchHmac = XiaomiVelaProto.hmacSha256(sessionKeys.decKey, watchNonce + phoneNonce)
                val hmacMatches = expectedWatchHmac.contentEquals(watchHmac)
                if (verboseLogs || !hmacMatches) {
                    onLog(
                        "Vela Auth",
                        if (hmacMatches) "Xác thực HMAC đồng hồ khớp 100% với AuthKey!" else "Cảnh báo: HMAC đồng hồ không khớp AuthKey hiện tại.",
                        hmacMatches
                    )
                }
                if (!hmacMatches) {
                    connectedSocket.close()
                    return SppAuthResult.Failed(
                        "HMAC từ đồng hồ không khớp AuthKey hiện tại. Hãy xuất tệp nhật ký Mi Fitness mới nhất để lấy AuthKey mới."
                    )
                }
            }

            val encryptedNonces = XiaomiVelaProto.hmacSha256(sessionKeys.encKey, phoneNonce + watchNonce)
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
                        if (verboseLogs) onLog("Vela Auth", msg, false)
                        connectedSocket.close()
                        return SppAuthResult.Failed(msg)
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
                if (verboseLogs) onLog("Vela Auth", msg, false)
                connectedSocket.close()
                return SppAuthResult.Failed(msg)
            }

            val authConfirmInfo = confirmBody?.let { XiaomiVelaProto.parseAuthConfirmInfo(it) }
            if (verboseLogs) {
                onLog(
                    "Vela Auth",
                    "AuthStep4 phản hồi: ${authConfirmInfo?.rawHex ?: "ACK"} (status=${authConfirmInfo?.statusCode ?: "OK"}, encType=${authConfirmInfo?.encryptType ?: "?"})",
                    true
                )
            }

            // Step 3.5: Active Post-Auth Drain & Automatic Cipher Mode Lock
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
                        if (verboseLogs) onLog("Vela SPP", msg, false)
                        connectedSocket.close()
                        return SppAuthResult.Failed(msg)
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
                                            if (verboseLogs) {
                                                onLog(
                                                    "Vela Crypto",
                                                    "Đã khóa mã hóa kênh SPP: ${dec.mode.label} (type=${dec.packetType}, id=${dec.packetId}, hex=${XiaomiVelaProto.bytesToHexPreview(dec.plaintext, 16)})",
                                                    true
                                                )
                                            }
                                        } else {
                                            rxEncCounter++
                                            if (verboseLogs) {
                                                onLog(
                                                    "Vela SPP",
                                                    "Gói đồng hồ sau Auth (seq=${f.seq}, type=${dec.packetType}, id=${dec.packetId}): ${XiaomiVelaProto.bytesToHexPreview(dec.plaintext, 16)}",
                                                    true
                                                )
                                            }
                                        }
                                    } else if (verboseLogs) {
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

            val preferredDefaultMode = if (authConfirmInfo?.encryptType == 2) {
                XiaomiVelaProto.DataCipherMode.AES_CTR_KEY_AS_IV
            } else {
                XiaomiVelaProto.DataCipherMode.AES_CTR_NONCE_ZERO
            }
            val activeCipherMode = lockedCipherMode ?: preferredDefaultMode

            return SppAuthResult.Ready(
                AuthenticatedSppSession(
                    macAddress = macAddress,
                    transportLabel = activeLabel,
                    socket = connectedSocket,
                    input = input,
                    out = out,
                    sessionParams = sessionParams,
                    sessionKeys = sessionKeys,
                    activeCipherMode = activeCipherMode,
                    lockedCipherMode = lockedCipherMode,
                    txSeq = txSeq,
                    txEncCounter = 0,
                    rxEncCounter = rxEncCounter,
                    seenRxSignatures = seenRxSignatures
                )
            )
        } catch (e: IOException) {
            try {
                connectedSocket.close()
            } catch (_: Exception) {
                // Safe close
            }
            val msg = "Lỗi socket $activeLabel khi xác thực SPP: ${e.message ?: "IOException"}"
            if (verboseLogs) onLog("Vela SPP", msg, false)
            return SppAuthResult.Failed(msg)
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun tryInstallRpkOverSppLocked(
        macAddress: String,
        authKeyHex: String,
        rpkBytes: ByteArray,
        preferChunkedBlocks: Boolean,
        removeConflictingPackageFirst: Boolean,
        onStatus: (label: String, progress: Float) -> Unit,
        onProgress: (sentBytes: Int, totalBytes: Int) -> Unit
    ): SppUploadResult = withContext(Dispatchers.IO) {
        val authRes = openAndAuthenticateSpp(
            macAddress = macAddress,
            authKeyHex = authKeyHex,
            onStatus = onStatus,
            verboseLogs = true
        )
        val session = when (authRes) {
            is SppAuthResult.Ready -> authRes.session
            is SppAuthResult.Failed -> return@withContext SppUploadResult.Failed(authRes.diagnostic)
        }

        val connectedSocket = session.socket
        val activeLabel = session.transportLabel
        val out = session.out
        val input = session.input
        val sessionParams = session.sessionParams
        val sessionKeys = session.sessionKeys
        var lockedCipherMode = session.lockedCipherMode
        var activeCipherMode = session.activeCipherMode
        var txSeq = session.txSeq
        var txEncCounter = session.txEncCounter
        var rxEncCounter = session.rxEncCounter
        val seenRxSignatures = session.seenRxSignatures
        var frameReader: BlockingFrameReader? = null

        try {
            val manifestInfo = XiaomiVelaProto.extractRpkManifestInfo(rpkBytes)
            val rpkPackageId = manifestInfo.packageId

            // -----------------------------------------------------------------
            // Step 4.0: Quick Pre-Install RpkList Check & Optional Conflict Cleanup
            // Detects if an existing build with the same packageId (potentially signed
            // by a different cert) is present on Band 11 before installing.
            // -----------------------------------------------------------------
            var existingSamePkg: XiaomiVelaProto.RpkInstalledApp? = null
            onStatus("Đang kiểm tra ứng dụng hiện có trên đồng hồ…", 0.43f)
            try {
                val preListProto = XiaomiVelaProto.buildRpkListRequestPacket()
                val preListSeq = txSeq++
                val preListEnc = XiaomiVelaProto.encryptDataPayload(
                    mode = activeCipherMode,
                    sessionKeys = sessionKeys,
                    plaintext = preListProto,
                    counter = txEncCounter++
                )
                val preListFrame = XiaomiVelaProto.buildDataFrame(
                    seq = preListSeq,
                    channel = XiaomiVelaProto.CHANNEL_PB,
                    opcode = XiaomiVelaProto.OPCODE_ENCRYPTED,
                    payload = preListEnc
                )
                safeWriteFrame(connectedSocket, out, preListFrame, "PreRpkList(seq=$preListSeq)")

                val preDeadline = System.currentTimeMillis() + 1_600L
                while (System.currentTimeMillis() < preDeadline) {
                    val rem = (preDeadline - System.currentTimeMillis()).coerceAtLeast(60L)
                    when (val res = XiaomiVelaProto.readNextFrameDetailed(input, rem)) {
                        is XiaomiVelaProto.FrameReadResult.StreamClosed -> {
                            val msg = "Đồng hồ đóng kênh SPP khi kiểm tra danh sách app: ${res.reason}"
                            onLog("Vela RPK", msg, false)
                            return@withContext SppUploadResult.Failed(msg)
                        }
                        XiaomiVelaProto.FrameReadResult.Timeout -> break
                        is XiaomiVelaProto.FrameReadResult.Frame -> {
                            val f = res.frame
                            if (f.type == XiaomiVelaProto.FRAME_DATA && f.body.size > 2) {
                                safeWriteFrame(connectedSocket, out, XiaomiVelaProto.buildAckFrame(f.seq), "ACK(PreRpkList)")
                                val rawPayload = f.body.copyOfRange(2, f.body.size)
                                val sig = "${f.seq}:${rawPayload.contentHashCode()}"
                                if (!seenRxSignatures.add(sig)) continue
                                val dec = XiaomiVelaProto.decryptDataPayloadAuto(
                                    opcode = f.body[1],
                                    rawPayload = rawPayload,
                                    frameSeq = f.seq,
                                    sessionKeys = sessionKeys,
                                    lockedMode = lockedCipherMode,
                                    expectedCounter = rxEncCounter
                                )
                                if (dec.verified) {
                                    rxEncCounter = maxOf(rxEncCounter + 1, dec.counterUsed + 1)
                                    if (dec.mode != null && lockedCipherMode == null) {
                                        lockedCipherMode = dec.mode
                                        activeCipherMode = dec.mode
                                    }
                                    val parsedPreList = XiaomiVelaProto.parseRpkListResponse(dec.plaintext)
                                    if (parsedPreList != null) {
                                        existingSamePkg = parsedPreList.firstOrNull {
                                            it.packageId.equals(rpkPackageId, ignoreCase = true)
                                        }
                                        val note = if (existingSamePkg != null) {
                                            "Đã có bản cũ $rpkPackageId trên đồng hồ (tổng ${parsedPreList.size} app)"
                                        } else {
                                            "Đồng hồ sạch xung đột (${parsedPreList.size} app bên thứ 3)"
                                        }
                                        onLog("Vela RPK", note, true)
                                        break
                                    }
                                }
                            }
                        }
                    }
                }

                if (removeConflictingPackageFirst && existingSamePkg != null) {
                    onStatus("Đang gỡ bản cũ xung đột chữ ký ($rpkPackageId)…", 0.45f)
                    val delProto = XiaomiVelaProto.buildRpkDeleteRequestPacket(
                        packageId = existingSamePkg.packageId,
                        shaBytes = existingSamePkg.shaBytes
                    )
                    val delSeq = txSeq++
                    val delEnc = XiaomiVelaProto.encryptDataPayload(
                        mode = activeCipherMode,
                        sessionKeys = sessionKeys,
                        plaintext = delProto,
                        counter = txEncCounter++
                    )
                    val delFrame = XiaomiVelaProto.buildDataFrame(
                        seq = delSeq,
                        channel = XiaomiVelaProto.CHANNEL_PB,
                        opcode = XiaomiVelaProto.OPCODE_ENCRYPTED,
                        payload = delEnc
                    )
                    onLog("Vela RPK", "Gửi RpkDel (type=20, sub=3) gỡ bản cũ ${existingSamePkg.packageId}…", true)
                    safeWriteFrame(connectedSocket, out, delFrame, "RpkDel(seq=$delSeq)")

                    val delDeadline = System.currentTimeMillis() + 1_800L
                    while (System.currentTimeMillis() < delDeadline) {
                        val rem = (delDeadline - System.currentTimeMillis()).coerceAtLeast(60L)
                        when (val res = XiaomiVelaProto.readNextFrameDetailed(input, rem)) {
                            is XiaomiVelaProto.FrameReadResult.StreamClosed -> break
                            XiaomiVelaProto.FrameReadResult.Timeout -> break
                            is XiaomiVelaProto.FrameReadResult.Frame -> {
                                val f = res.frame
                                if (f.type == XiaomiVelaProto.FRAME_DATA && f.body.size > 2) {
                                    safeWriteFrame(connectedSocket, out, XiaomiVelaProto.buildAckFrame(f.seq), "ACK(RpkDel)")
                                    val rawPayload = f.body.copyOfRange(2, f.body.size)
                                    val sig = "${f.seq}:${rawPayload.contentHashCode()}"
                                    if (seenRxSignatures.add(sig)) {
                                        val dec = XiaomiVelaProto.decryptDataPayloadAuto(
                                            opcode = f.body[1],
                                            rawPayload = rawPayload,
                                            frameSeq = f.seq,
                                            sessionKeys = sessionKeys,
                                            lockedMode = lockedCipherMode,
                                            expectedCounter = rxEncCounter
                                        )
                                        if (dec.verified) {
                                            rxEncCounter = maxOf(rxEncCounter + 1, dec.counterUsed + 1)
                                            if (dec.packetType == XiaomiVelaProto.PACKET_TYPE_THIRDPARTY_APP) {
                                                onLog("Vela RPK", "Đồng hồ đã phản hồi gỡ bản cũ (sub=${dec.packetId})", true)
                                                break
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Thread.sleep(300L)
                }
            } catch (e: IOException) {
                onLog("Vela RPK", "Bỏ qua kiểm tra RpkList trước cài: ${e.message}", false)
            }

            // -----------------------------------------------------------------
            // Step 4A: Verified Vela-v5 RpkInstallStart (Command { type=20, subtype=1 })
            // Requests QuickApp installation approval with packageId, unknown2=3, size
            // BEFORE initiating DataUpload (type=22) and Channel 2 (Mass) transfer.
            // -----------------------------------------------------------------
            onStatus("Đang xin phép cài đặt QuickApp v${manifestInfo.versionName}…", 0.48f)
            val rpkInstallProto = XiaomiVelaProto.buildRpkInstallRequestPacket(
                packageId = rpkPackageId,
                rpkSizeBytes = rpkBytes.size
            )
            val rpkReqSeq = txSeq++
            val rpkReqEnc = XiaomiVelaProto.encryptDataPayload(
                mode = activeCipherMode,
                sessionKeys = sessionKeys,
                plaintext = rpkInstallProto,
                counter = txEncCounter++
            )
            val rpkReqFrame = XiaomiVelaProto.buildDataFrame(
                seq = rpkReqSeq,
                channel = XiaomiVelaProto.CHANNEL_PB,
                opcode = XiaomiVelaProto.OPCODE_ENCRYPTED,
                payload = rpkReqEnc
            )
            onLog(
                "Vela RPK",
                "Gửi RpkInstallStart (type=20, sub=1, id=$rpkPackageId, size=${rpkBytes.size}B, seq=$rpkReqSeq)…",
                true
            )
            safeWriteFrame(connectedSocket, out, rpkReqFrame, "RpkInstallStart(seq=$rpkReqSeq)")

            var rpkInstallResponse: XiaomiVelaProto.RpkInstallStartInfo? = null
            var rpkReqAcked = false
            val rpkDeadline = System.currentTimeMillis() + 3_200L
            while (System.currentTimeMillis() < rpkDeadline) {
                val res = XiaomiVelaProto.readNextFrameDetailed(
                    input = input,
                    timeoutMs = (rpkDeadline - System.currentTimeMillis()).coerceAtLeast(80L)
                )
                when (res) {
                    is XiaomiVelaProto.FrameReadResult.StreamClosed -> {
                        val msg = "Đồng hồ đóng kênh SPP khi xử lý RpkInstallStart (type=20): ${res.reason}"
                        onLog("Vela RPK", msg, false)
                        return@withContext SppUploadResult.Failed(msg)
                    }
                    XiaomiVelaProto.FrameReadResult.Timeout -> break
                    is XiaomiVelaProto.FrameReadResult.Frame -> {
                        val f = res.frame
                        if (f.type == XiaomiVelaProto.FRAME_ACK) {
                            if (f.seq == (rpkReqSeq and 0xFF)) {
                                rpkReqAcked = true
                                onLog("Vela RPK", "Đồng hồ đã ACK RpkInstallStart (seq=${f.seq}) — chờ duyệt…", true)
                            }
                        } else if (f.type == XiaomiVelaProto.FRAME_DATA && f.body.size > 2) {
                            safeWriteFrame(connectedSocket, out, XiaomiVelaProto.buildAckFrame(f.seq), "ACK(RpkStartData seq=${f.seq})")
                            val rawPayload = f.body.copyOfRange(2, f.body.size)
                            val sig = "${f.seq}:${rawPayload.contentHashCode()}"
                            if (!seenRxSignatures.add(sig)) continue

                            val dec = XiaomiVelaProto.decryptDataPayloadAuto(
                                opcode = f.body[1],
                                rawPayload = rawPayload,
                                frameSeq = f.seq,
                                sessionKeys = sessionKeys,
                                lockedMode = lockedCipherMode,
                                expectedCounter = rxEncCounter
                            )
                            if (dec.verified) {
                                rxEncCounter = maxOf(rxEncCounter + 1, dec.counterUsed + 1)
                                if (dec.mode != null && lockedCipherMode == null) {
                                    lockedCipherMode = dec.mode
                                    activeCipherMode = dec.mode
                                }
                                val parsedRpk = XiaomiVelaProto.parseRpkInstallStartResponse(dec.plaintext)
                                if (parsedRpk != null) {
                                    rpkInstallResponse = parsedRpk
                                    onLog(
                                        "Vela RPK",
                                        "Nhận RpkInstallStart (type=20): cmd=${parsedRpk.cmd} [${parsedRpk.fieldsSummary}], hex=${parsedRpk.rawHex}",
                                        parsedRpk.isApproved
                                    )
                                    break
                                } else {
                                    onLog(
                                        "Vela SPP",
                                        "Gói nền khi chờ type=20 (seq=${f.seq}, type=${dec.packetType}, id=${dec.packetId}): ${XiaomiVelaProto.bytesToHexPreview(dec.plaintext, 24)}",
                                        true
                                    )
                                }
                            }
                        }
                    }
                }
            }

            val rpkResp = rpkInstallResponse
            if (rpkResp != null && !rpkResp.isApproved) {
                val msg = "Đồng hồ từ chối cài QuickApp ở bước RpkInstallStart (type=20, cmd=${rpkResp.cmd}, ${rpkResp.fieldsSummary})."
                onLog("Vela RPK", msg, false)
                return@withContext SppUploadResult.Failed(msg)
            } else if (rpkResp == null) {
                onLog(
                    "Vela RPK",
                    if (rpkReqAcked) {
                        "Đồng hồ ACK type=20 nhưng chưa trả rpkInstallStart (có thể firmware Global giới hạn type=20) — thử tiếp DataUpload (type=22)…"
                    } else {
                        "Chưa nhận phản hồi RpkInstallStart (type=20) — thử tiếp DataUpload (type=22)…"
                    },
                    false
                )
            }

            // -----------------------------------------------------------------
            // Step 4B: Strict DataUploadRequest (type=22, subtype=0) -> DataUploadAck Gate
            // Prioritizes dataType=64 (0x40 = QUICK_APP) per Vela-v5 PROTOCOL.md,
            // with fallback to 0x64 (100) only if 64 is rejected.
            // -----------------------------------------------------------------
            onStatus("Đang khởi tạo phiên truyền .rpk (DataUpload type=22)…", 0.52f)
            val md5Bytes = MessageDigest.getInstance("MD5").digest(rpkBytes)
            val md5Hex = md5Bytes.joinToString("") { String.format("%02x", it.toInt() and 0xFF) }

            data class PrepareAttempt(
                val packetType: Int,
                val dataType: Int,
                val cipherMode: XiaomiVelaProto.DataCipherMode
            )

            val initialAttempts = listOf(
                PrepareAttempt(XiaomiVelaProto.PACKET_TYPE_MASS_V2, XiaomiVelaProto.MASS_DATA_TYPE_QUICK_APP, activeCipherMode),
                PrepareAttempt(XiaomiVelaProto.PACKET_TYPE_MASS_V2, XiaomiVelaProto.MASS_DATA_TYPE_RPK_ALT, activeCipherMode),
                PrepareAttempt(XiaomiVelaProto.PACKET_TYPE_MASS, XiaomiVelaProto.MASS_DATA_TYPE_QUICK_APP, activeCipherMode)
            ).distinct()

            var activeMassDataType: Int = XiaomiVelaProto.MASS_DATA_TYPE_QUICK_APP
            var prepareResponse: XiaomiVelaProto.PrepareResponseInfo? = null
            var prepareAcked = false

            val attemptQueue = ArrayDeque(initialAttempts)
            val triedAttempts = HashSet<PrepareAttempt>()

            while (attemptQueue.isNotEmpty() && (prepareResponse == null || !prepareResponse!!.isApproved)) {
                val attempt = attemptQueue.removeFirst()
                val effectiveMode = lockedCipherMode ?: attempt.cipherMode
                val effectiveAttempt = PrepareAttempt(attempt.packetType, attempt.dataType, effectiveMode)
                if (!triedAttempts.add(effectiveAttempt)) continue

                if (!connectedSocket.isConnected) {
                    val msg = "Kênh SPP đã ngắt trước khi gửi DataUploadRequest."
                    onLog("Vela MASS", msg, false)
                    return@withContext SppUploadResult.Failed(msg)
                }

                val prepareProto = XiaomiVelaProto.buildMassPrepareRequestPacket(
                    md5Bytes = md5Bytes,
                    rpkSizeBytes = rpkBytes.size,
                    packetType = effectiveAttempt.packetType,
                    dataType = effectiveAttempt.dataType,
                    subtype = XiaomiVelaProto.MASS_ID_UPLOAD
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
                    "Gửi DataUploadReq (type=${effectiveAttempt.packetType}, sub=0, dt=${effectiveAttempt.dataType}/0x${effectiveAttempt.dataType.toString(16).uppercase(Locale.ROOT)}, seq=$prepSeq, size=${rpkBytes.size}B, md5=${md5Hex.take(12)}…)…",
                    true
                )
                safeWriteFrame(connectedSocket, out, prepFrame, "DataUploadReq(seq=$prepSeq)")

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
                                    onLog("Vela MASS", "Đồng hồ đã ACK DataUploadReq (seq=${resp.seq}) — chờ DataUploadAck…", true)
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
                                            "Nhận DataUploadAck (type=${parsed.packetType}, dt=${effectiveAttempt.dataType}/0x${effectiveAttempt.dataType.toString(16).uppercase(Locale.ROOT)}): status=${parsed.prepareStatus}, resume=${parsed.resumePosition ?: 0}, chunk=${parsed.expectedSliceLength ?: "?"}, [${parsed.fieldsSummary}], hex=${parsed.rawHex}",
                                            parsed.isApproved
                                        )
                                        prepareResponse = parsed
                                        activeCipherMode = lockedCipherMode ?: effectiveAttempt.cipherMode
                                        activeMassDataType = effectiveAttempt.dataType
                                        break
                                    } else {
                                        onLog(
                                            "Vela SPP",
                                            "Bỏ qua gói nền từ đồng hồ (ch=$respChan, seq=${resp.seq}, type=${dec.packetType}, id=${dec.packetId}): ${XiaomiVelaProto.bytesToHexPreview(dec.plaintext, 24)}",
                                            true
                                        )
                                        if (newlyLockedDifferentCipher) {
                                            attemptQueue.addFirst(PrepareAttempt(XiaomiVelaProto.PACKET_TYPE_MASS_V2, XiaomiVelaProto.MASS_DATA_TYPE_RPK_ALT, lockedCipherMode!!))
                                            attemptQueue.addFirst(PrepareAttempt(XiaomiVelaProto.PACKET_TYPE_MASS_V2, XiaomiVelaProto.MASS_DATA_TYPE_QUICK_APP, lockedCipherMode!!))
                                            break
                                        }
                                    }
                                } else {
                                    onLog(
                                        "Vela Crypto",
                                        "Nhận khung mã hóa chưa khớp (ch=$respChan, op=$respOp, seq=${resp.seq}, ${rawPayload.size}B): raw=${XiaomiVelaProto.bytesToHexPreview(rawPayload, 24)}",
                                        false
                                    )
                                }
                            }
                        }
                    }
                }

                if (streamClosedErr != null) {
                    val msg = "Đồng hồ đã đóng kênh SPP trong bước DataUploadReq (type=${effectiveAttempt.packetType}, dt=${effectiveAttempt.dataType}): $streamClosedErr."
                    onLog("Vela MASS", msg, false)
                    return@withContext SppUploadResult.Failed(msg)
                }
            }

            // NEVER blindly write raw .rpk bytes if DataUploadRequest wasn't acknowledged/approved!
            val prep = prepareResponse
            if (prep == null) {
                val msg = if (prepareAcked) {
                    "Đồng hồ đã nhận DataUploadReq (L1 ACK) nhưng chưa trả DataUploadAck duyệt cài .rpk. Đã dừng an toàn để tránh lỗi Broken pipe."
                } else {
                    "Đồng hồ không phản hồi bước bắt tay DataUploadReq (type=22). Hãy đóng hoàn toàn Mi Fitness, giữ sáng màn hình đồng hồ rồi thử lại."
                }
                onLog("Vela MASS", msg, false)
                return@withContext SppUploadResult.Failed(msg)
            }

            if (!prep.isApproved) {
                val msg = "Đồng hồ từ chối cài .rpk ở bước DataUploadAck (status=${prep.prepareStatus}, ${prep.fieldsSummary}). Hãy kiểm tra dung lượng trống hoặc phiên bản firmware."
                onLog("Vela MASS", msg, false)
                return@withContext SppUploadResult.Failed(msg)
            }

            // -----------------------------------------------------------------
            // Step 5: Adaptive Vela-v5 Channel 2 (Mass) Transfer
            // - Default / Single-Block (<= chunkSize, e.g. our <10 KB BandNav .rpk, and Pass 1 for >12 KB):
            //   1 continuous envelope `[00 64][md5][totalLen][bytes][crc32]` sliced to 880B fragments.
            // - Chunk-ACKed Fallback (when > watchChunkHint and Pass 1 returned status=1):
            //   Splits into `watchChunkHint`-bounded blocks (`<= 12,288B`), awaiting watch `type=22`
            //   acknowledgment between blocks before sending the next block.
            // -----------------------------------------------------------------
            val total = rpkBytes.size
            val sliceSize = MASS_SAFE_SLICE_SIZE
            val resumeOffset = (prep.resumePosition ?: 0).coerceIn(0, total)
            val watchChunkHint = (prep.expectedSliceLength ?: 12_288).coerceIn(2_048, 32_768)
            val useChunkedMode = preferChunkedBlocks && total > watchChunkHint

            val reader = BlockingFrameReader(input).also {
                frameReader = it
                it.start()
            }

            val step5CapturedPackets = mutableListOf<XiaomiVelaProto.DecryptedPacketResult>()
            val transferBlocks: List<XiaomiVelaProto.VelaMassBlock> = if (useChunkedMode) {
                val effectiveStart = if (resumeOffset in 1 until total) resumeOffset else 0
                XiaomiVelaProto.buildVelaMassChunkedBlocks(
                    fullFileMd5 = md5Bytes,
                    fileBytes = rpkBytes,
                    blockSize = watchChunkHint,
                    sliceSize = sliceSize,
                    startOffset = effectiveStart
                )
            } else {
                listOf(
                    XiaomiVelaProto.VelaMassBlock(
                        blockIndex = 0,
                        totalBlocks = 1,
                        startOffset = 0,
                        byteLength = total,
                        slices = XiaomiVelaProto.buildVelaMassSlices(
                            md5Bytes = md5Bytes,
                            fileBytes = rpkBytes,
                            sliceSize = sliceSize
                        )
                    )
                )
            }

            val totalSlicesAllBlocks = transferBlocks.sumOf { it.slices.size }.coerceAtLeast(1)
            val totalStreamBytes = transferBlocks.sumOf { blk ->
                blk.slices.sumOf { (it.size - 4).coerceAtLeast(0) }
            }.coerceAtLeast(1)
            var totalSlicesSent = 0
            var streamBytesSent = 0
            val modeSummary = if (useChunkedMode) {
                "phân khối có ACK (${transferBlocks.size} khối ≤ ${watchChunkHint}B)"
            } else if (total <= watchChunkHint) {
                "1 khối tối ưu (< ${watchChunkHint / 1024} KB)"
            } else {
                "nguyên khối liên tục"
            }

            onLog(
                "Vela MASS",
                "DataUploadAck OK (dt=$activeMassDataType/0x${activeMassDataType.toString(16).uppercase(Locale.ROOT)}, chunk=$watchChunkHint, resume=$resumeOffset)! Chế độ $modeSummary: $total bytes theo $totalSlicesAllBlocks gói (${sliceSize - 4}B/gói)…",
                true
            )

            onProgress(if (useChunkedMode && resumeOffset in 1 until total) resumeOffset else 0, total)

            for (block in transferBlocks) {
                val blockSlices = block.slices
                for ((sliceIndex, sliceBody) in blockSlices.withIndex()) {
                    val sentSeq = txSeq++
                    val massFrame = XiaomiVelaProto.buildDataFrame(
                        seq = sentSeq,
                        channel = XiaomiVelaProto.CHANNEL_MASS,
                        opcode = XiaomiVelaProto.OPCODE_PLAIN,
                        payload = sliceBody
                    )

                    val sliceSentAt = System.currentTimeMillis()
                    val ackOk = sendChunkWithControlledAck(
                        socket = connectedSocket,
                        out = out,
                        reader = reader,
                        frame = massFrame,
                        expectedAckSeq = sentSeq and 0xFF,
                        sliceIndex = totalSlicesSent,
                        totalSlices = totalSlicesAllBlocks,
                        sessionTimeoutMs = sessionParams.sendTimeoutMs.toLong(),
                        sessionKeys = sessionKeys,
                        activeCipherMode = activeCipherMode,
                        expectedRxCounter = rxEncCounter,
                        onWatchDataPacket = { dec ->
                            if (dec.verified) {
                                rxEncCounter = maxOf(rxEncCounter + 1, dec.counterUsed + 1)
                                step5CapturedPackets += dec
                            }
                        }
                    )
                    val ackMs = System.currentTimeMillis() - sliceSentAt
                    if (!ackOk.first) {
                        val sentApprox = ((streamBytesSent.toLong() * total) / totalStreamBytes).toInt().coerceIn(0, total)
                        val msg = "Dừng truyền .rpk tại gói ${totalSlicesSent + 1}/$totalSlicesAllBlocks ($sentApprox/$total bytes, ${ackMs}ms): ${ackOk.second}"
                        onLog("Vela MASS", msg, false)
                        return@withContext SppUploadResult.Failed(
                            diagnostic = msg,
                            hadExistingSamePackage = existingSamePkg != null,
                            watchChunkSize = watchChunkHint
                        )
                    }

                    totalSlicesSent++
                    streamBytesSent += (sliceBody.size - 4).coerceAtLeast(0)
                    val baseOffset = if (useChunkedMode) block.startOffset else 0
                    val reportedBytes = if (useChunkedMode) {
                        (baseOffset + ((sliceIndex + 1).toLong() * block.byteLength / blockSlices.size.coerceAtLeast(1)).toInt()).coerceIn(0, total)
                    } else {
                        ((streamBytesSent.toLong() * total) / totalStreamBytes).toInt().coerceIn(0, total)
                    }
                    onProgress(reportedBytes, total)

                    if (totalSlicesAllBlocks <= 14 || totalSlicesSent == 1 || totalSlicesSent == totalSlicesAllBlocks || totalSlicesSent % 5 == 0) {
                        onLog(
                            "Vela MASS",
                            "Gói $totalSlicesSent/$totalSlicesAllBlocks ACK OK (khối ${block.blockIndex + 1}/${block.totalBlocks}, seq=${sentSeq and 0xFF}, ${sliceBody.size}B, ${ackMs}ms)",
                            true
                        )
                    }

                    // Active-drain pacing (~75ms per PROTOCOL.md): catches any watch DATA/error/EOF in <1ms
                    val paceStart = System.currentTimeMillis()
                    val paceDeadline = paceStart + CHUNK_PACE_MS
                    while (System.currentTimeMillis() < paceDeadline) {
                        val rem = (paceDeadline - System.currentTimeMillis()).coerceAtLeast(10L)
                        when (val extra = reader.poll(rem)) {
                            is XiaomiVelaProto.FrameReadResult.StreamClosed -> {
                                val elapsed = System.currentTimeMillis() - paceStart
                                val msg = "Đồng hồ đóng kênh SPP ngay sau ACK gói $totalSlicesSent/$totalSlicesAllBlocks (+${elapsed}ms): ${extra.reason}"
                                onLog("Vela MASS", msg, false)
                                return@withContext SppUploadResult.Failed(
                                    diagnostic = msg,
                                    hadExistingSamePackage = existingSamePkg != null,
                                    watchChunkSize = watchChunkHint
                                )
                            }
                            XiaomiVelaProto.FrameReadResult.Timeout -> break
                            is XiaomiVelaProto.FrameReadResult.Frame -> {
                                val ef = extra.frame
                                if (ef.type == XiaomiVelaProto.FRAME_DATA) {
                                    safeWriteFrame(connectedSocket, out, XiaomiVelaProto.buildAckFrame(ef.seq), "ACK(PaceData seq=${ef.seq})")
                                    if (ef.body.size > 2) {
                                        val rawPayload = ef.body.copyOfRange(2, ef.body.size)
                                        val sig = "${ef.seq}:${rawPayload.contentHashCode()}"
                                        if (seenRxSignatures.add(sig)) {
                                            val dec = XiaomiVelaProto.decryptDataPayloadAuto(
                                                opcode = ef.body[1],
                                                rawPayload = rawPayload,
                                                frameSeq = ef.seq,
                                                sessionKeys = sessionKeys,
                                                lockedMode = activeCipherMode,
                                                expectedCounter = rxEncCounter
                                            )
                                            if (dec.verified) {
                                                rxEncCounter = maxOf(rxEncCounter + 1, dec.counterUsed + 1)
                                                step5CapturedPackets += dec
                                            }
                                            onLog(
                                                "Vela MASS",
                                                "Phản hồi đồng hồ sau gói $totalSlicesSent/$totalSlicesAllBlocks (ch=${ef.body[0]}, type=${dec.packetType}, id=${dec.packetId}): ${XiaomiVelaProto.bytesToHexPreview(dec.plaintext, 64)}",
                                                true
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // In multi-block chunked mode, wait for the watch's per-block type=22 acknowledgment
                // between consecutive blocks so Band 11 commits the chunk buffer before receiving the next one.
                if (useChunkedMode && block.blockIndex < block.totalBlocks - 1) {
                    var blockAcked = step5CapturedPackets.any {
                        it.packetType == XiaomiVelaProto.PACKET_TYPE_MASS_V2 ||
                            it.packetType == XiaomiVelaProto.PACKET_TYPE_MASS
                    }
                    if (!blockAcked) {
                        val blockAckDeadline = System.currentTimeMillis() + 3_200L
                        while (System.currentTimeMillis() < blockAckDeadline && !blockAcked) {
                            val rem = (blockAckDeadline - System.currentTimeMillis()).coerceAtLeast(40L)
                            when (val extra = reader.poll(rem)) {
                                is XiaomiVelaProto.FrameReadResult.StreamClosed -> {
                                    val msg = "Đồng hồ đóng kênh SPP khi chờ ACK khối ${block.blockIndex + 1}/${block.totalBlocks}: ${extra.reason}"
                                    onLog("Vela MASS", msg, false)
                                    return@withContext SppUploadResult.Failed(
                                        diagnostic = msg,
                                        hadExistingSamePackage = existingSamePkg != null,
                                        watchChunkSize = watchChunkHint
                                    )
                                }
                                XiaomiVelaProto.FrameReadResult.Timeout -> break
                                is XiaomiVelaProto.FrameReadResult.Frame -> {
                                    val ef = extra.frame
                                    if (ef.type == XiaomiVelaProto.FRAME_DATA && ef.body.size > 2) {
                                        safeWriteFrame(connectedSocket, out, XiaomiVelaProto.buildAckFrame(ef.seq), "ACK(BlockDone)")
                                        val rawPayload = ef.body.copyOfRange(2, ef.body.size)
                                        val sig = "${ef.seq}:${rawPayload.contentHashCode()}"
                                        if (seenRxSignatures.add(sig)) {
                                            val dec = XiaomiVelaProto.decryptDataPayloadAuto(
                                                opcode = ef.body[1],
                                                rawPayload = rawPayload,
                                                frameSeq = ef.seq,
                                                sessionKeys = sessionKeys,
                                                lockedMode = activeCipherMode,
                                                expectedCounter = rxEncCounter
                                            )
                                            if (dec.verified) {
                                                rxEncCounter = maxOf(rxEncCounter + 1, dec.counterUsed + 1)
                                                step5CapturedPackets += dec
                                                if (dec.packetType == XiaomiVelaProto.PACKET_TYPE_MASS_V2 ||
                                                    dec.packetType == XiaomiVelaProto.PACKET_TYPE_MASS
                                                ) {
                                                    blockAcked = true
                                                    onLog(
                                                        "Vela MASS",
                                                        "Đồng hồ ACK khối ${block.blockIndex + 1}/${block.totalBlocks} (type=${dec.packetType}, id=${dec.packetId}) — tiếp tục khối kế tiếp…",
                                                        true
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (!blockAcked) {
                        onLog("Vela MASS", "Hết thời gian chờ ACK khối ${block.blockIndex + 1}/${block.totalBlocks} — tiếp tục khối tiếp theo…", true)
                    }
                }
            }
            onProgress(total, total)

            // -----------------------------------------------------------------
            // Step 6: Wait for watch's final Mass/CRC32/RPK install status
            // -----------------------------------------------------------------
            onStatus("Đang chờ đồng hồ giải nén & xác minh .rpk…", 0.92f)
            var finishDeadline = System.currentTimeMillis() + 7_500L
            var gotUploadDone = false
            var gotInstallDone = false
            var installReportedSuccess = false
            var installErrorDetail: String? = null
            var installStatusCode: Int? = null
            var lastStep6Info: String? = null
            var socketClosedDuringFinish = false

            fun inspectPostTransferPacket(dec: XiaomiVelaProto.DecryptedPacketResult) {
                val topFields = XiaomiVelaProto.decodeProtoFields(dec.plaintext)
                val containerField = topFields.firstOrNull {
                    it.wireType == 2 && dec.packetType != null && it.fieldNumber == dec.packetType + 2
                }
                val innerSummary = if (containerField != null) {
                    val cFields = XiaomiVelaProto.decodeProtoFields(containerField.bytesValue)
                    cFields.joinToString("; ") { cf ->
                        if (cf.wireType == 2 && cf.bytesValue.isNotEmpty()) {
                            val sub = XiaomiVelaProto.decodeProtoFields(cf.bytesValue)
                            "c${cf.fieldNumber}{${XiaomiVelaProto.summarizeProtoFields(sub)}}"
                        } else if (cf.wireType == 0) {
                            "c${cf.fieldNumber}=${cf.varintValue}"
                        } else {
                            "c${cf.fieldNumber}=w${cf.wireType}"
                        }
                    }
                } else {
                    XiaomiVelaProto.summarizeProtoFields(topFields)
                }

                lastStep6Info = "type=${dec.packetType}, id=${dec.packetId}, $innerSummary"
                onLog(
                    "Vela MASS",
                    "Phản hồi hoàn tất (type=${dec.packetType}, id=${dec.packetId}): [$innerSummary] hex=${XiaomiVelaProto.bytesToHexPreview(dec.plaintext, 48)}",
                    true
                )

                if (dec.packetType == XiaomiVelaProto.PACKET_TYPE_MASS_V2 ||
                    dec.packetType == XiaomiVelaProto.PACKET_TYPE_MASS
                ) {
                    if (!gotUploadDone) {
                        gotUploadDone = true
                        // After upload ACK, allow up to 3.0s for the watch to unpack & send type=20 install result
                        finishDeadline = minOf(finishDeadline, System.currentTimeMillis() + 3_000L)
                    }
                }
                if (dec.packetType == XiaomiVelaProto.PACKET_TYPE_THIRDPARTY_APP) {
                    gotInstallDone = true
                    val installResult = XiaomiVelaProto.parseRpkInstallResultResponse(dec.plaintext)
                    if (installResult != null) {
                        installStatusCode = installResult.status
                        val isOk = installResult.status == 0
                        onLog(
                            "Vela RPK",
                            "Nhận kết quả cài RPK (type=20, sub=2): ${XiaomiVelaProto.describeRpkInstallStatus(installResult.status)}, pkg=${installResult.packageId.ifBlank { "?" }}",
                            isOk
                        )
                        if (isOk) {
                            installReportedSuccess = true
                        } else if (installResult.status != null) {
                            installErrorDetail = "Đồng hồ báo lỗi cài RPK: ${XiaomiVelaProto.describeRpkInstallStatus(installResult.status)} (${installResult.packageId.ifBlank { rpkPackageId }})"
                        }
                    } else {
                        val rpkStatus = XiaomiVelaProto.parseRpkInstallStartResponse(dec.plaintext)
                        if (rpkStatus != null) {
                            if (rpkStatus.isApproved) {
                                installReportedSuccess = true
                            } else {
                                installStatusCode = rpkStatus.cmd
                                installErrorDetail = "Đồng hồ báo mã lỗi cài đặt RPK cmd=${rpkStatus.cmd} ($innerSummary)"
                            }
                        } else if (containerField != null) {
                            val cFields = XiaomiVelaProto.decodeProtoFields(containerField.bytesValue)
                            val nestedVarints = cFields.flatMap { cf ->
                                if (cf.wireType == 2) {
                                    XiaomiVelaProto.decodeProtoFields(cf.bytesValue)
                                        .filter { it.wireType == 0 }
                                        .map { it.fieldNumber to it.varintValue.toInt() }
                                } else if (cf.wireType == 0) {
                                    listOf(cf.fieldNumber to cf.varintValue.toInt())
                                } else {
                                    emptyList()
                                }
                            }
                            val nonZero = nestedVarints.firstOrNull { (_, v) -> v != 0 && v < 1000 }
                            if (nonZero != null) {
                                installErrorDetail = "Đồng hồ từ chối gói RPK (f${nonZero.first}=${nonZero.second}; $innerSummary)"
                            } else if (nestedVarints.any { (_, v) -> v == 0 }) {
                                installReportedSuccess = true
                            }
                        }
                    }
                }
            }

            // Process any post-transfer status packets already captured during Step 5 pacing
            step5CapturedPackets.forEach { inspectPostTransferPacket(it) }

            while (System.currentTimeMillis() < finishDeadline && !gotInstallDone) {
                val rem = (finishDeadline - System.currentTimeMillis()).coerceAtLeast(100L)
                when (val res = reader.poll(rem)) {
                    is XiaomiVelaProto.FrameReadResult.Frame -> {
                        val f = res.frame
                        if (f.type == XiaomiVelaProto.FRAME_DATA && f.body.size > 2) {
                            safeWriteFrame(connectedSocket, out, XiaomiVelaProto.buildAckFrame(f.seq), "ACK(InstallDone)")
                            val rawPayload = f.body.copyOfRange(2, f.body.size)
                            val sig = "${f.seq}:${rawPayload.contentHashCode()}"
                            if (!seenRxSignatures.add(sig)) continue

                            val dec = XiaomiVelaProto.decryptDataPayloadAuto(
                                opcode = f.body[1],
                                rawPayload = rawPayload,
                                frameSeq = f.seq,
                                sessionKeys = sessionKeys,
                                lockedMode = activeCipherMode,
                                expectedCounter = rxEncCounter
                            )
                            if (dec.verified) {
                                rxEncCounter = maxOf(rxEncCounter + 1, dec.counterUsed + 1)
                                inspectPostTransferPacket(dec)
                            } else {
                                onLog(
                                    "Vela MASS",
                                    "Phản hồi chưa giải mã sau truyền (ch=${f.body[0]}, op=${f.body[1]}): ${XiaomiVelaProto.bytesToHexPreview(rawPayload, 48)}",
                                    true
                                )
                            }
                        }
                    }
                    is XiaomiVelaProto.FrameReadResult.StreamClosed -> {
                        socketClosedDuringFinish = true
                        onLog("Vela MASS", "Kênh SPP đóng sau khi truyền xong toàn bộ gói (${res.reason})", false)
                        break
                    }
                    XiaomiVelaProto.FrameReadResult.Timeout -> break
                }
            }

            // -----------------------------------------------------------------
            // Step 6.5: Live RpkList (type=20, subtype=0) verification on Band 11
            // -----------------------------------------------------------------
            var installedApps: List<XiaomiVelaProto.RpkInstalledApp>? = null
            if (!socketClosedDuringFinish && connectedSocket.isConnected) {
                onStatus("Đang kiểm tra danh sách app trên đồng hồ…", 0.97f)
                // Brief settle for Vela QuickApp registry commit
                val settleEnd = System.currentTimeMillis() + 900L
                while (System.currentTimeMillis() < settleEnd) {
                    val rem = (settleEnd - System.currentTimeMillis()).coerceAtLeast(30L)
                    when (val extra = reader.poll(rem)) {
                        is XiaomiVelaProto.FrameReadResult.Frame -> {
                            val ef = extra.frame
                            if (ef.type == XiaomiVelaProto.FRAME_DATA && ef.body.size > 2) {
                                safeWriteFrame(connectedSocket, out, XiaomiVelaProto.buildAckFrame(ef.seq), "ACK(SettleData)")
                                val rawPayload = ef.body.copyOfRange(2, ef.body.size)
                                val sig = "${ef.seq}:${rawPayload.contentHashCode()}"
                                if (seenRxSignatures.add(sig)) {
                                    val dec = XiaomiVelaProto.decryptDataPayloadAuto(
                                        opcode = ef.body[1],
                                        rawPayload = rawPayload,
                                        frameSeq = ef.seq,
                                        sessionKeys = sessionKeys,
                                        lockedMode = activeCipherMode,
                                        expectedCounter = rxEncCounter
                                    )
                                    if (dec.verified) {
                                        rxEncCounter = maxOf(rxEncCounter + 1, dec.counterUsed + 1)
                                        inspectPostTransferPacket(dec)
                                    }
                                }
                            }
                        }
                        is XiaomiVelaProto.FrameReadResult.StreamClosed -> {
                            socketClosedDuringFinish = true
                            break
                        }
                        XiaomiVelaProto.FrameReadResult.Timeout -> break
                    }
                }

                if (!socketClosedDuringFinish && connectedSocket.isConnected) {
                    try {
                        val listProto = XiaomiVelaProto.buildRpkListRequestPacket()
                        val listSeq = txSeq++
                        val listCtr = txEncCounter++
                        val listEncrypted = XiaomiVelaProto.encryptDataPayload(
                            mode = activeCipherMode,
                            sessionKeys = sessionKeys,
                            plaintext = listProto,
                            counter = listCtr
                        )
                        val listFrame = XiaomiVelaProto.buildDataFrame(
                            seq = listSeq,
                            channel = XiaomiVelaProto.CHANNEL_PB,
                            opcode = XiaomiVelaProto.OPCODE_ENCRYPTED,
                            payload = listEncrypted
                        )
                        onLog("Vela RPK", "Gửi RpkList (type=20, sub=0, seq=$listSeq) để xác minh $rpkPackageId trên đồng hồ…", true)
                        safeWriteFrame(connectedSocket, out, listFrame, "RpkList(seq=$listSeq)")

                        val listDeadline = System.currentTimeMillis() + 3_500L
                        while (System.currentTimeMillis() < listDeadline && installedApps == null) {
                            val rem = (listDeadline - System.currentTimeMillis()).coerceAtLeast(80L)
                            when (val res = reader.poll(rem)) {
                                is XiaomiVelaProto.FrameReadResult.Frame -> {
                                    val f = res.frame
                                    if (f.type == XiaomiVelaProto.FRAME_DATA && f.body.size > 2) {
                                        safeWriteFrame(connectedSocket, out, XiaomiVelaProto.buildAckFrame(f.seq), "ACK(RpkList)")
                                        val rawPayload = f.body.copyOfRange(2, f.body.size)
                                        val sig = "${f.seq}:${rawPayload.contentHashCode()}"
                                        if (!seenRxSignatures.add(sig)) continue

                                        val dec = XiaomiVelaProto.decryptDataPayloadAuto(
                                            opcode = f.body[1],
                                            rawPayload = rawPayload,
                                            frameSeq = f.seq,
                                            sessionKeys = sessionKeys,
                                            lockedMode = activeCipherMode,
                                            expectedCounter = rxEncCounter
                                        )
                                        if (dec.verified) {
                                            rxEncCounter = maxOf(rxEncCounter + 1, dec.counterUsed + 1)
                                            val parsedList = XiaomiVelaProto.parseRpkListResponse(dec.plaintext)
                                            if (parsedList != null) {
                                                installedApps = parsedList
                                                val namesPreview = parsedList.joinToString(", ") {
                                                    if (it.name != it.packageId) "${it.name} (${it.packageId})" else it.packageId
                                                }.ifBlank { "(chưa có app bên thứ 3)" }
                                                onLog(
                                                    "Vela RPK",
                                                    "Danh sách app trên đồng hồ (${parsedList.size}): $namesPreview [hex=${XiaomiVelaProto.bytesToHexPreview(dec.plaintext, 48)}]",
                                                    true
                                                )
                                            } else {
                                                inspectPostTransferPacket(dec)
                                            }
                                        }
                                    }
                                }
                                is XiaomiVelaProto.FrameReadResult.StreamClosed -> {
                                    onLog("Vela RPK", "Kênh SPP đóng khi đọc RpkList (${res.reason})", false)
                                    break
                                }
                                XiaomiVelaProto.FrameReadResult.Timeout -> break
                            }
                        }
                    } catch (e: IOException) {
                        onLog("Vela RPK", "Không đọc được RpkList sau truyền: ${e.message}", false)
                    }
                }
            }

            val verifiedInWatchList = installedApps?.any {
                it.packageId.equals(rpkPackageId, ignoreCase = true)
            } == true

            if (verifiedInWatchList) {
                onLog(
                    "Vela RPK",
                    "Xác minh thành công! $rpkPackageId đã có trong danh sách ứng dụng của đồng hồ ($total bytes, $totalSlicesSent gói).",
                    true
                )
                return@withContext SppUploadResult.Success(
                    transportLabel = "$activeLabel (Vela-v5 • Đã xác minh trên đồng hồ)",
                    bytesSent = total,
                    installedApps = installedApps
                )
            }

            if (installedApps != null) {
                val errSuffix = installErrorDetail?.let { " ($it)" } ?: ""
                val msg = "Đã truyền đủ $total bytes qua SPP nhưng đồng hồ KHÔNG cài $rpkPackageId (hiện có ${installedApps!!.size} ứng dụng trên đồng hồ)$errSuffix."
                onLog("Vela RPK", msg, false)
                return@withContext SppUploadResult.Failed(
                    diagnostic = msg,
                    rpkInstallStatus = installStatusCode,
                    hadExistingSamePackage = existingSamePkg != null,
                    watchChunkSize = watchChunkHint
                )
            }

            if (installErrorDetail != null) {
                onLog("Vela RPK", installErrorDetail!!, false)
                return@withContext SppUploadResult.Failed(
                    diagnostic = installErrorDetail!!,
                    rpkInstallStatus = installStatusCode,
                    hadExistingSamePackage = existingSamePkg != null,
                    watchChunkSize = watchChunkHint
                )
            }

            if (installReportedSuccess) {
                onLog("Vela MASS", "Đồng hồ xác nhận cài đặt RPK thành công ($total bytes, $totalSlicesSent gói) qua $activeLabel!", true)
                return@withContext SppUploadResult.Success("$activeLabel (Vela-v5)", total)
            }

            val unverifiedMsg = buildString {
                append("Đã gửi đủ $total bytes ($totalSlicesSent gói) nhưng đồng hồ không phản hồi xác nhận cài đặt (RpkList không trả về")
                if (lastStep6Info != null) append("; phản hồi cuối: $lastStep6Info")
                append("). Hãy kiểm tra danh sách ứng dụng trên Mi Band 11 hoặc xem nhật ký SPP bên dưới.")
            }
            onLog("Vela RPK", unverifiedMsg, false)
            SppUploadResult.Failed(
                diagnostic = unverifiedMsg,
                rpkInstallStatus = installStatusCode,
                hadExistingSamePackage = existingSamePkg != null,
                watchChunkSize = watchChunkHint
            )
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
            frameReader?.stop()
        }
    }

    /**
     * Dedicated blocking RFCOMM frame reader for Steps 5–6 so socket EOF/disconnect (`-1` / `IOException`)
     * and interleaved watch `FRAME_DATA` packets are captured in <1ms without polling `input.available()`.
     */
    private class BlockingFrameReader(
        private val input: InputStream
    ) {
        private val queue = LinkedBlockingQueue<XiaomiVelaProto.FrameReadResult>()
        @Volatile
        private var stopped = false
        private var worker: Thread? = null

        fun start() {
            val t = Thread({
                var seenFirstMagic = false
                try {
                    while (!stopped) {
                        val b = input.read()
                        if (b < 0) {
                            queue.offer(XiaomiVelaProto.FrameReadResult.StreamClosed("EOF (-1) từ đồng hồ"))
                            break
                        }
                        if (b.toByte() == XiaomiVelaProto.MAGIC_BYTE) {
                            if (seenFirstMagic) {
                                val hdr = readExactBlocking(6)
                                if (hdr == null) {
                                    queue.offer(XiaomiVelaProto.FrameReadResult.StreamClosed("EOF khi đọc header khung"))
                                    break
                                }
                                val type = hdr[0]
                                val seq = hdr[1].toInt() and 0xFF
                                val len = (hdr[2].toInt() and 0xFF) or ((hdr[3].toInt() and 0xFF) shl 8)
                                val expectedCrc = (hdr[4].toInt() and 0xFF) or ((hdr[5].toInt() and 0xFF) shl 8)
                                val body = if (len in 1..65535) {
                                    val data = readExactBlocking(len)
                                    if (data == null) {
                                        queue.offer(XiaomiVelaProto.FrameReadResult.StreamClosed("EOF khi đọc thân khung ($len B)"))
                                        break
                                    }
                                    data
                                } else {
                                    ByteArray(0)
                                }
                                val crcOk = if (body.isEmpty()) true else XiaomiVelaProto.crc16Arc(body) == expectedCrc
                                queue.offer(
                                    XiaomiVelaProto.FrameReadResult.Frame(
                                        XiaomiVelaProto.L1Frame(type = type, seq = seq, body = body, crcValid = crcOk)
                                    )
                                )
                                seenFirstMagic = false
                            } else {
                                seenFirstMagic = true
                            }
                        } else {
                            seenFirstMagic = false
                        }
                    }
                } catch (e: IOException) {
                    if (!stopped) {
                        queue.offer(XiaomiVelaProto.FrameReadResult.StreamClosed(e.message ?: "Bluetooth socket closed"))
                    }
                } catch (e: Exception) {
                    if (!stopped) {
                        queue.offer(XiaomiVelaProto.FrameReadResult.StreamClosed(e.message ?: "Reader error"))
                    }
                }
            }, "VelaSppFrameReader").apply {
                isDaemon = true
            }
            worker = t
            t.start()
        }

        private fun readExactBlocking(count: Int): ByteArray? {
            val out = ByteArray(count)
            var offset = 0
            while (offset < count && !stopped) {
                val n = input.read(out, offset, count - offset)
                if (n < 0) return null
                offset += n
            }
            return if (offset == count) out else null
        }

        fun poll(timeoutMs: Long): XiaomiVelaProto.FrameReadResult {
            return try {
                queue.poll(timeoutMs.coerceAtLeast(1L), TimeUnit.MILLISECONDS)
                    ?: XiaomiVelaProto.FrameReadResult.Timeout
            } catch (_: InterruptedException) {
                XiaomiVelaProto.FrameReadResult.Timeout
            }
        }

        fun stop() {
            stopped = true
            worker?.interrupt()
        }
    }

    /**
     * Writes an L1 frame in atomic RFCOMM writes (`<= 1024B`) with socket health checks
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
     * acknowledging any interleaved watch `FRAME_DATA` packets and detecting remote EOF in <1ms.
     */
    private fun sendChunkWithControlledAck(
        socket: BluetoothSocket,
        out: OutputStream,
        reader: BlockingFrameReader,
        frame: ByteArray,
        expectedAckSeq: Int,
        sliceIndex: Int,
        totalSlices: Int,
        sessionTimeoutMs: Long,
        sessionKeys: XiaomiVelaProto.SessionKeys,
        activeCipherMode: XiaomiVelaProto.DataCipherMode,
        expectedRxCounter: Int = 0,
        onWatchDataPacket: ((XiaomiVelaProto.DecryptedPacketResult) -> Unit)? = null
    ): Pair<Boolean, String> {
        val ackTimeout = sessionTimeoutMs.coerceIn(2_500L, 5_000L)
        var localRxCounter = expectedRxCounter
        for (attempt in 0..MAX_CHUNK_RETRIES) {
            try {
                safeWriteFrame(socket, out, frame, "MassChunk(${sliceIndex + 1}/$totalSlices)")
            } catch (e: IOException) {
                return false to "Ghi socket lỗi (${e.message ?: "Broken pipe"})"
            }

            val deadline = System.currentTimeMillis() + ackTimeout
            while (System.currentTimeMillis() < deadline) {
                val res = reader.poll((deadline - System.currentTimeMillis()).coerceAtLeast(25L))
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
                                        lockedMode = activeCipherMode,
                                        expectedCounter = localRxCounter
                                    )
                                    if (dec.verified) {
                                        localRxCounter = maxOf(localRxCounter + 1, dec.counterUsed + 1)
                                        onWatchDataPacket?.invoke(dec)
                                    }
                                    onLog(
                                        "Vela MASS",
                                        "Nhận trạng thái giữa phiên (gói ${sliceIndex + 1}/$totalSlices, ch=${incoming.body[0]}, type=${dec.packetType}, id=${dec.packetId}): ${XiaomiVelaProto.bytesToHexPreview(dec.plaintext, 64)}",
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
