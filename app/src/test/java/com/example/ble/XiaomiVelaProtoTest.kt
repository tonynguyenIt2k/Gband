package com.example.ble

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest
import java.util.zip.CRC32

class XiaomiVelaProtoTest {

    private fun hex(s: String): ByteArray {
        val clean = s.replace(" ", "")
        return ByteArray(clean.length / 2) { i ->
            clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }

    @Test
    fun sessionConfigFrameMatchesVelaV5Crc() {
        val frame = XiaomiVelaProto.buildSessionConfigFrame(seq = 0)
        // Header: A5 A5 02 00 16 00 1D 4D (len=22, crc16-arc=0x4D1D)
        assertEquals(30, frame.size)
        assertEquals(0xA5.toByte(), frame[0])
        assertEquals(0xA5.toByte(), frame[1])
        assertEquals(0x02.toByte(), frame[2])
        assertEquals(0x00.toByte(), frame[3])
        assertEquals(22, (frame[4].toInt() and 0xFF) or ((frame[5].toInt() and 0xFF) shl 8))
        val crc = (frame[6].toInt() and 0xFF) or ((frame[7].toInt() and 0xFF) shl 8)
        assertEquals(0x4D1D, crc)
    }

    @Test
    fun parsesRealBand11RpkInstallStartApproval() {
        val realBand11Hex = "08 14 10 01 B2 01 04 1A 02 08 00"
        val parsed = XiaomiVelaProto.parseRpkInstallStartResponse(hex(realBand11Hex))
        assertNotNull(parsed)
        assertTrue(parsed!!.isApproved)
        assertEquals(0, parsed.cmd)
    }

    @Test
    fun parsesRealBand11DataUploadAckWithResumeAndChunk() {
        val realBand11Hex = "08 16 10 00 C2 01 1C 12 1A 0A 10 C3 FC AF 03 56 F3 46 9D 72 35 53 42 83 8A CB 2E 10 00 20 CA 0D 28 80 60"
        val parsed = XiaomiVelaProto.parseMassPrepareResponse(hex(realBand11Hex))
        assertNotNull(parsed)
        assertTrue(parsed!!.isApproved)
        assertEquals(22, parsed.packetType)
        assertEquals(0, parsed.prepareStatus)
        assertEquals(1738, parsed.resumePosition)
        assertEquals(12288, parsed.expectedSliceLength)
    }

    @Test
    fun buildsExactVelaV5MassSlicesAndVerifiesCrc32() {
        val fileBytes = ByteArray(2757) { ((it * 31 + 7) and 0xFF).toByte() }
        val md5 = MessageDigest.getInstance("MD5").digest(fileBytes)
        val slices = XiaomiVelaProto.buildVelaMassSlices(md5Bytes = md5, fileBytes = fileBytes, sliceSize = 884)

        // Total stream = 2 (00 64) + 16 (md5) + 4 (len) + 2757 + 4 (crc32) = 2783 bytes -> ceil(2783 / 880) = 4 slices
        assertEquals(4, slices.size)

        // Verify each slice header <HH (totalSlices, 1-based idx) and reassemble stream
        val reassembled = java.io.ByteArrayOutputStream()
        slices.forEachIndexed { idx, slice ->
            assertTrue(slice.size in 5..884)
            val total = (slice[0].toInt() and 0xFF) or ((slice[1].toInt() and 0xFF) shl 8)
            val oneBased = (slice[2].toInt() and 0xFF) or ((slice[3].toInt() and 0xFF) shl 8)
            assertEquals(4, total)
            assertEquals(idx + 1, oneBased)
            reassembled.write(slice, 4, slice.size - 4)
        }

        val stream = reassembled.toByteArray()
        assertEquals(2 + 16 + 4 + fileBytes.size + 4, stream.size)
        // Verify fixed 00 64 marker
        assertEquals(0x00.toByte(), stream[0])
        assertEquals(0x64.toByte(), stream[1])
        // Verify MD5
        assertArrayEquals(md5, stream.copyOfRange(2, 18))
        // Verify fileLen LE
        val encodedLen = (stream[18].toInt() and 0xFF) or
            ((stream[19].toInt() and 0xFF) shl 8) or
            ((stream[20].toInt() and 0xFF) shl 16) or
            ((stream[21].toInt() and 0xFF) shl 24)
        assertEquals(fileBytes.size, encodedLen)
        // Verify raw file bytes
        assertArrayEquals(fileBytes, stream.copyOfRange(22, 22 + fileBytes.size))
        // Verify trailing CRC32 LE over [00..endOfFileBytes]
        val expectedCrc = CRC32().apply { update(stream, 0, 22 + fileBytes.size) }.value
        val actualCrc = ((stream[stream.size - 4].toLong() and 0xFFL)) or
            ((stream[stream.size - 3].toLong() and 0xFFL) shl 8) or
            ((stream[stream.size - 2].toLong() and 0xFFL) shl 16) or
            ((stream[stream.size - 1].toLong() and 0xFFL) shl 24)
        assertEquals(expectedCrc, actualCrc)
    }

    @Test
    fun buildsSingleContinuousVelaV5MassStreamForLarge35KbRpk() {
        val fileBytes = ByteArray(35_365) { ((it * 131 + 19) and 0xFF).toByte() }
        val md5 = MessageDigest.getInstance("MD5").digest(fileBytes)
        val slices = XiaomiVelaProto.buildVelaMassSlices(md5Bytes = md5, fileBytes = fileBytes, sliceSize = 884)

        // Single continuous stream = 2 + 16 + 4 + 35365 + 4 = 35391 bytes -> ceil(35391 / 880) = 41 slices
        assertEquals(41, slices.size)

        val reassembled = java.io.ByteArrayOutputStream()
        slices.forEachIndexed { idx, slice ->
            assertTrue(slice.size in 5..884)
            val total = (slice[0].toInt() and 0xFF) or ((slice[1].toInt() and 0xFF) shl 8)
            val oneBased = (slice[2].toInt() and 0xFF) or ((slice[3].toInt() and 0xFF) shl 8)
            assertEquals(41, total)
            assertEquals(idx + 1, oneBased)
            reassembled.write(slice, 4, slice.size - 4)
        }

        val stream = reassembled.toByteArray()
        assertEquals(35_391, stream.size)
        assertEquals(0x00.toByte(), stream[0])
        assertEquals(0x64.toByte(), stream[1])
        assertArrayEquals(md5, stream.copyOfRange(2, 18))
        val encodedLen = (stream[18].toInt() and 0xFF) or
            ((stream[19].toInt() and 0xFF) shl 8) or
            ((stream[20].toInt() and 0xFF) shl 16) or
            ((stream[21].toInt() and 0xFF) shl 24)
        assertEquals(35_365, encodedLen)
        assertArrayEquals(fileBytes, stream.copyOfRange(22, 22 + 35_365))

        val expectedCrc = CRC32().apply { update(stream, 0, 22 + 35_365) }.value
        val actualCrc = (stream[stream.size - 4].toLong() and 0xFFL) or
            ((stream[stream.size - 3].toLong() and 0xFFL) shl 8) or
            ((stream[stream.size - 2].toLong() and 0xFFL) shl 16) or
            ((stream[stream.size - 1].toLong() and 0xFFL) shl 24)
        assertEquals(expectedCrc, actualCrc)
    }

    @Test
    fun buildsAndParsesRpkListResponse() {
        val req = XiaomiVelaProto.buildRpkListRequestPacket()
        // WearPacket { type(1)=20 (08 14), subtype(2)=0 (10 00) }
        assertArrayEquals(hex("08 14 10 00"), req)

        // Build simulated Band 11 RpkList response:
        // Command { type=20, sub=0, rpkMessage(22) { rpkList(1) { rpkInfo(1) { id(1), sha(2), name(5) } } } }
        val app1 = XiaomiVelaProto.encodeStringField(1, "com.aistudio.bandnav.vela") +
            XiaomiVelaProto.encodeBytesField(2, byteArrayOf(0xAB.toByte(), 0xCD.toByte())) +
            XiaomiVelaProto.encodeStringField(5, "BandNav 11")
        val app2 = XiaomiVelaProto.encodeStringField(1, "com.xiaomi.demo") +
            XiaomiVelaProto.encodeStringField(5, "Demo")
        val rpkList = XiaomiVelaProto.encodeBytesField(1, app1) + XiaomiVelaProto.encodeBytesField(1, app2)
        val rpkMessage = XiaomiVelaProto.encodeBytesField(1, rpkList)
        val packet = XiaomiVelaProto.encodeVarintField(1, 20) +
            XiaomiVelaProto.encodeVarintField(2, 0) +
            XiaomiVelaProto.encodeBytesField(22, rpkMessage)

        val parsed = XiaomiVelaProto.parseRpkListResponse(packet)
        assertNotNull(parsed)
        assertEquals(2, parsed!!.size)
        assertEquals("com.aistudio.bandnav.vela", parsed[0].packageId)
        assertEquals("abcd", parsed[0].shaHex)
        assertEquals("BandNav 11", parsed[0].name)
        assertEquals("com.xiaomi.demo", parsed[1].packageId)
    }

    @Test
    fun buildsDirectNotificationWearPacket() {
        val packet = XiaomiVelaProto.buildDirectNotificationPacket(
            title = "↱ 120 m",
            body = "Rẽ phải vào đường Lê Lợi",
            subTitle = "8 phút • 2,4 km",
            uid = 1042,
            dateText = "20261218T004500"
        )
        val header = XiaomiVelaProto.inspectWearPacketHeader(packet)
        assertNotNull("Notification packet must pass strict WearPacket grammar", header)
        assertEquals(7, header!!.first)
        assertEquals(0, header.second)

        val topFields = XiaomiVelaProto.decodeProtoFieldsStrict(packet)!!
        val container = topFields.firstOrNull { it.fieldNumber == 9 && it.wireType == 2 }
        assertNotNull("Container field 9 (NOTIFICATION) must exist", container)

        val notifFields = XiaomiVelaProto.decodeProtoFieldsStrict(container!!.bytesValue)!!
        val notifyData = notifFields.firstOrNull { it.fieldNumber == 1 && it.wireType == 2 }
        assertNotNull("NotifyData field 1 must exist", notifyData)

        val dataFields = XiaomiVelaProto.decodeProtoFieldsStrict(notifyData!!.bytesValue)!!
        assertEquals("com.aistudio.bandnav.mxbvkp", dataFields.first { it.fieldNumber == 1 }.bytesValue.toString(Charsets.UTF_8))
        assertEquals("BandNav 11", dataFields.first { it.fieldNumber == 2 }.bytesValue.toString(Charsets.UTF_8))
        assertEquals("↱ 120 m", dataFields.first { it.fieldNumber == 3 }.bytesValue.toString(Charsets.UTF_8))
        assertEquals("8 phút • 2,4 km", dataFields.first { it.fieldNumber == 4 }.bytesValue.toString(Charsets.UTF_8))
        assertEquals("Rẽ phải vào đường Lê Lợi", dataFields.first { it.fieldNumber == 5 }.bytesValue.toString(Charsets.UTF_8))
        assertEquals("20261218T004500", dataFields.first { it.fieldNumber == 6 }.bytesValue.toString(Charsets.UTF_8))
        assertEquals(1042L, dataFields.first { it.fieldNumber == 7 }.varintValue)
    }

    @Test
    fun parsesRealBand11RpkInstallResultPacket() {
        val inner = XiaomiVelaProto.encodeVarintField(1, 1) +
            XiaomiVelaProto.encodeStringField(2, "com.aistudio.bandnav.vela")
        val rpkMsg = XiaomiVelaProto.encodeBytesField(4, inner)
        val packet = XiaomiVelaProto.encodeVarintField(1, 20) +
            XiaomiVelaProto.encodeVarintField(2, 2) +
            XiaomiVelaProto.encodeBytesField(22, rpkMsg)

        val parsed = XiaomiVelaProto.parseRpkInstallResultResponse(packet)
        assertNotNull(parsed)
        assertEquals(1, parsed!!.status)
        assertEquals("com.aistudio.bandnav.vela", parsed.packageId)
    }

    @Test
    fun bundledRpkIsCompiledAndSignedVelaQuickApp() {
        val rpkFile = listOf(
            File("src/main/assets/bandnav11.rpk"),
            File("app/src/main/assets/bandnav11.rpk")
        ).firstOrNull { it.exists() }
        assertNotNull("bandnav11.rpk asset must exist", rpkFile)
        val bytes = rpkFile!!.readBytes()
        assertTrue(
            "Compiled RPK must stay strictly under 10240B (<10 KB) for Band 11 install (was ${bytes.size}B)",
            bytes.size in 4000..10_240
        )
        assertEquals("com.aistudio.bandnav.mxbvkp", XiaomiVelaProto.extractRpkPackageId(bytes))

        val entries = mutableMapOf<String, ByteArray>()
        java.util.zip.ZipInputStream(bytes.inputStream()).use { zis ->
            var e = zis.nextEntry
            while (e != null) {
                entries[e.name] = zis.readBytes()
                e = zis.nextEntry
            }
        }
        assertTrue("manifest.json missing", entries.containsKey("manifest.json"))
        assertTrue("compiled app.js missing", entries.containsKey("app.js"))
        assertTrue("compiled pages/index/index.js missing", entries.containsKey("pages/index/index.js"))
        assertTrue("common/logo.png missing", entries.containsKey("common/logo.png"))
        assertTrue("META-INF/CERT missing", entries.containsKey("META-INF/CERT"))

        val manifestText = entries["manifest.json"]!!.toString(Charsets.UTF_8)
        assertTrue("manifest.json must have versionCode 13", manifestText.contains("\"versionCode\": 13") || manifestText.contains("\"versionCode\":13"))
        assertTrue("manifest.json must have versionName 1.5.0", manifestText.contains("\"1.5.0\""))
        assertTrue("manifest.json must not declare system.app", !manifestText.contains("system.app"))
        assertTrue("manifest.json must not declare system.brightness", !manifestText.contains("system.brightness"))

        val indexJsText = entries["pages/index/index.js"]!!.toString(Charsets.UTF_8)
        assertTrue("index.js must not import undeclared system.app", !indexJsText.contains("system.app"))
        assertTrue("index.js must not use unsupported padStart", !indexJsText.contains("padStart"))
        assertTrue("index.js must not call ES2019 translateStyle", !indexJsText.contains("\$translateStyle\$"))
        assertTrue("index.js must render Google Maps green card", indexJsText.contains("#0f5338"))
        assertTrue("index.js must render blue turn route", indexJsText.contains("#4285f4"))

        // Verify whole-file RPK Sig Block 42 marker is present
        val rawLatin = String(bytes, Charsets.ISO_8859_1)
        assertTrue("RPK Sig Block 42 signature block missing", rawLatin.contains("RPK Sig Block 42"))
    }

    @Test
    fun extractsManifestMetadataFromBundledRpk() {
        val rpkFile = listOf(
            File("src/main/assets/bandnav11.rpk"),
            File("app/src/main/assets/bandnav11.rpk")
        ).firstOrNull { it.exists() }
        assertNotNull(rpkFile)
        val info = XiaomiVelaProto.extractRpkManifestInfo(rpkFile!!.readBytes())
        assertEquals("com.aistudio.bandnav.mxbvkp", info.packageId)
        assertEquals("BandNav 11", info.name)
        assertEquals("1.5.0", info.versionName)
        assertEquals(13, info.versionCode)
    }

    @Test
    fun buildsRpkDeletePacketWithPackageIdAndSha() {
        val sha = byteArrayOf(0x11, 0x22, 0x33, 0x44)
        val packet = XiaomiVelaProto.buildRpkDeleteRequestPacket(
            packageId = "com.aistudio.bandnav.mxbvkp",
            shaBytes = sha
        )
        val header = XiaomiVelaProto.inspectWearPacketHeader(packet)
        assertNotNull(header)
        assertEquals(20, header!!.first)
        assertEquals(3, header.second)

        val top = XiaomiVelaProto.decodeProtoFieldsStrict(packet)!!
        val rpkMsg = top.first { it.fieldNumber == 22 && it.wireType == 2 }.bytesValue
        val rpkDel = XiaomiVelaProto.decodeProtoFieldsStrict(rpkMsg)!!.first { it.fieldNumber == 5 }.bytesValue
        val rpkInfo = XiaomiVelaProto.decodeProtoFieldsStrict(rpkDel)!!.first { it.fieldNumber == 1 }.bytesValue
        val infoFields = XiaomiVelaProto.decodeProtoFieldsStrict(rpkInfo)!!
        assertEquals("com.aistudio.bandnav.mxbvkp", infoFields.first { it.fieldNumber == 1 }.bytesValue.toString(Charsets.UTF_8))
        assertArrayEquals(sha, infoFields.first { it.fieldNumber == 2 }.bytesValue)

        // Verify alternate flat RpkDel packet format as well
        val flatPacket = XiaomiVelaProto.buildRpkDeleteFlatRequestPacket(
            packageId = "com.aistudio.bandnav.mxbvkp",
            shaBytes = sha
        )
        val flatHeader = XiaomiVelaProto.inspectWearPacketHeader(flatPacket)
        assertNotNull(flatHeader)
        assertEquals(20, flatHeader!!.first)
        assertEquals(3, flatHeader.second)
        val flatTop = XiaomiVelaProto.decodeProtoFieldsStrict(flatPacket)!!
        val flatRpkMsg = flatTop.first { it.fieldNumber == 22 && it.wireType == 2 }.bytesValue
        val flatInfo = XiaomiVelaProto.decodeProtoFieldsStrict(flatRpkMsg)!!.first { it.fieldNumber == 5 }.bytesValue
        val flatFields = XiaomiVelaProto.decodeProtoFieldsStrict(flatInfo)!!
        assertEquals("com.aistudio.bandnav.mxbvkp", flatFields.first { it.fieldNumber == 1 }.bytesValue.toString(Charsets.UTF_8))
        assertArrayEquals(sha, flatFields.first { it.fieldNumber == 2 }.bytesValue)
    }

    @Test
    fun buildsMultiBlockChunkedVelaMassForLarge35KbRpk() {
        val fileBytes = ByteArray(35_365) { ((it * 73 + 11) and 0xFF).toByte() }
        val md5 = MessageDigest.getInstance("MD5").digest(fileBytes)
        val blocks = XiaomiVelaProto.buildVelaMassChunkedBlocks(
            fullFileMd5 = md5,
            fileBytes = fileBytes,
            blockSize = 12_288,
            sliceSize = 884
        )
        assertEquals(3, blocks.size)
        assertEquals(0, blocks[0].startOffset)
        assertEquals(12_288, blocks[0].byteLength)
        assertEquals(12_288, blocks[1].startOffset)
        assertEquals(12_288, blocks[1].byteLength)
        assertEquals(24_576, blocks[2].startOffset)
        assertEquals(10_789, blocks[2].byteLength)
        assertEquals(fileBytes.size, blocks.sumOf { it.byteLength })
        blocks.forEachIndexed { idx, blk ->
            assertEquals(idx, blk.blockIndex)
            assertEquals(3, blk.totalBlocks)
            assertTrue(blk.slices.isNotEmpty())
        }
    }

    @Test
    fun velaBandNavProjectHasCleanManifestSafeEs5AndCompactAssets() {
        val projectDir = listOf(
            File("../vela-bandnav-app/src"),
            File("vela-bandnav-app/src")
        ).firstOrNull { it.exists() }
        assertNotNull("vela-bandnav-app/src must exist", projectDir)

        val manifestText = File(projectDir!!, "manifest.json").readText(Charsets.UTF_8)
        assertTrue(manifestText.contains("\"com.aistudio.bandnav.mxbvkp\""))
        assertTrue(manifestText.contains("\"1.5.0\""))
        assertTrue(manifestText.contains("\"system.interconnect\""))
        assertTrue(manifestText.contains("\"system.vibrator\""))
        assertTrue("manifest.json must not declare invalid system.app feature", !manifestText.contains("system.app"))
        assertTrue("manifest.json must not declare restricted system.brightness feature", !manifestText.contains("system.brightness"))

        val indexUxText = File(projectDir, "pages/index/index.ux").readText(Charsets.UTF_8)
        assertTrue("index.ux must NOT import undeclared @system.app (causes black screen)", !indexUxText.contains("@system.app"))
        assertTrue("index.ux must NOT use ES2017 padStart (crashes JerryScript oninit)", !indexUxText.contains("padStart"))
        assertTrue("index.ux must avoid brittle position: absolute", !indexUxText.contains("position: absolute"))
        assertTrue("index.ux must avoid rgba() on compact Vela LVGL", !indexUxText.contains("rgba("))
        assertTrue("Watch HUD must render Google Maps dark green turn banner", indexUxText.contains("#0f5338"))
        assertTrue("Watch HUD must render vivid blue route corridor", indexUxText.contains("#4285f4"))
        assertTrue("Watch HUD must render red-ring speed badge", indexUxText.contains("#dc2626"))
        assertTrue("Watch HUD must accept both m and maneuver JSON keys", indexUxText.contains("p.m || p.maneuver"))

        val commonDir = File(projectDir, "common")
        val pngFiles = commonDir.listFiles { f -> f.extension.equals("png", ignoreCase = true) }?.toList().orEmpty()
        assertEquals("Only logo.png should be bundled to keep compiled RPK strictly < 10 KB on Band 11", 1, pngFiles.size)
        val totalPngBytes = pngFiles.sumOf { it.length() }
        assertTrue("logo.png must stay under 600 bytes (was $totalPngBytes B)", totalPngBytes < 600L)
    }

    @Test
    fun buildsInterconnectAndThirdPartyMessagePackets() {
        val sampleJson = """{"type":"nav_frame","m":"LEFT","d":"20 m","r":"Đường Nguyễn Trung Trực"}"""
        val payloadBytes = sampleJson.toByteArray(Charsets.UTF_8)

        val misPacket = XiaomiVelaProto.buildInterconnectMessagePacket("com.aistudio.bandnav.mxbvkp", payloadBytes)
        val misHeader = XiaomiVelaProto.inspectWearPacketHeader(misPacket)
        assertNotNull(misHeader)
        assertEquals(26, misHeader!!.first)
        assertEquals(1, misHeader.second)

        val misTop = XiaomiVelaProto.decodeProtoFieldsStrict(misPacket)!!
        val misContainer = misTop.first { it.fieldNumber == 28 && it.wireType == 2 }.bytesValue
        val misBody = XiaomiVelaProto.decodeProtoFieldsStrict(misContainer)!!.first { it.fieldNumber == 1 }.bytesValue
        val misFields = XiaomiVelaProto.decodeProtoFieldsStrict(misBody)!!
        assertEquals("com.aistudio.bandnav.mxbvkp", misFields.first { it.fieldNumber == 1 }.bytesValue.toString(Charsets.UTF_8))
        assertEquals(sampleJson, misFields.first { it.fieldNumber == 2 }.bytesValue.toString(Charsets.UTF_8))

        val appPacket = XiaomiVelaProto.buildThirdPartyAppMessagePacket("com.aistudio.bandnav.mxbvkp", payloadBytes)
        val appHeader = XiaomiVelaProto.inspectWearPacketHeader(appPacket)
        assertNotNull(appHeader)
        assertEquals(20, appHeader!!.first)
        assertEquals(4, appHeader.second)

        val appTop = XiaomiVelaProto.decodeProtoFieldsStrict(appPacket)!!
        val rpkMsg = appTop.first { it.fieldNumber == 22 && it.wireType == 2 }.bytesValue
        val appMsg = XiaomiVelaProto.decodeProtoFieldsStrict(rpkMsg)!!.first { it.fieldNumber == 6 }.bytesValue
        val appFields = XiaomiVelaProto.decodeProtoFieldsStrict(appMsg)!!
        assertEquals("com.aistudio.bandnav.mxbvkp", appFields.first { it.fieldNumber == 1 }.bytesValue.toString(Charsets.UTF_8))
        assertEquals(sampleJson, appFields.first { it.fieldNumber == 2 }.bytesValue.toString(Charsets.UTF_8))
    }

    @Test
    fun autoLearnsInterconnectEnvelopeFromWatchHelloAndBuildsReplyAndStop() {
        val watchHelloJson = """{"type":"hello","v":"1.4.4"}"""
        val watchLeaf = XiaomiVelaProto.encodeStringField(1, "com.aistudio.bandnav.mxbvkp") +
            XiaomiVelaProto.encodeBytesField(2, watchHelloJson.toByteArray(Charsets.UTF_8)) +
            XiaomiVelaProto.encodeVarintField(4, 7L)
        val watchOuter = XiaomiVelaProto.encodeBytesField(3, watchLeaf)
        val watchPacket = XiaomiVelaProto.encodeVarintField(1, 26L) +
            XiaomiVelaProto.encodeVarintField(2, 1L) +
            XiaomiVelaProto.encodeBytesField(28, watchOuter)

        val inspected = XiaomiVelaProto.inspectIncomingInterconnectPacket(
            l2Channel = XiaomiVelaProto.CHANNEL_PB,
            decryptedPayload = watchPacket
        )
        assertNotNull("Must detect watch @system.interconnect hello packet", inspected)
        assertEquals(watchHelloJson, inspected!!.jsonText)
        assertEquals("com.aistudio.bandnav.mxbvkp", inspected.packageId)
        assertEquals(26, inspected.envelope.packetType)
        assertEquals(1, inspected.envelope.packetId)
        assertEquals(28, inspected.envelope.outerFieldNum)
        assertEquals(3, inspected.envelope.innerWrapperFieldNum)
        assertEquals(1, inspected.envelope.packageFieldNum)
        assertEquals(2, inspected.envelope.payloadFieldNum)

        val outgoingJson = """{"type":"nav_frame","m":"LEFT","d":"50 m","r":"Lê Lợi","vc":3}"""
        val (replyCh, replyPacket) = XiaomiVelaProto.buildInterconnectFromTemplate(
            template = inspected.envelope,
            packageId = "com.aistudio.bandnav.mxbvkp",
            payloadBytes = outgoingJson.toByteArray(Charsets.UTF_8)
        )
        assertEquals(XiaomiVelaProto.CHANNEL_PB, replyCh)
        val replyTop = XiaomiVelaProto.decodeProtoFieldsStrict(replyPacket)!!
        assertEquals(26L, replyTop.first { it.fieldNumber == 1 }.varintValue)
        assertEquals(1L, replyTop.first { it.fieldNumber == 2 }.varintValue)
        val replyOuter = replyTop.first { it.fieldNumber == 28 }.bytesValue
        val replyInner = XiaomiVelaProto.decodeProtoFieldsStrict(replyOuter)!!.first { it.fieldNumber == 3 }.bytesValue
        val replyLeaf = XiaomiVelaProto.decodeProtoFieldsStrict(replyInner)!!
        assertEquals("com.aistudio.bandnav.mxbvkp", replyLeaf.first { it.fieldNumber == 1 }.bytesValue.toString(Charsets.UTF_8))
        assertEquals(outgoingJson, replyLeaf.first { it.fieldNumber == 2 }.bytesValue.toString(Charsets.UTF_8))
        assertEquals(7L, replyLeaf.first { it.fieldNumber == 4 }.varintValue)

        // Raw JSON channel detection & round-trip
        val rawHello = """{"type":"hello","v":"1.4.4"}""".toByteArray(Charsets.UTF_8)
        val rawInspected = XiaomiVelaProto.inspectIncomingInterconnectPacket(l2Channel = 5, decryptedPayload = rawHello)
        assertNotNull(rawInspected)
        assertTrue(rawInspected!!.envelope.isRawJsonChannel)
        val (rawReplyCh, rawReplyBytes) = XiaomiVelaProto.buildInterconnectFromTemplate(
            template = rawInspected.envelope,
            packageId = "com.aistudio.bandnav.mxbvkp",
            payloadBytes = XiaomiVelaProto.buildStopNavigationJson().toByteArray(Charsets.UTF_8)
        )
        assertEquals(5.toByte(), rawReplyCh)
        assertEquals("""{"type":"nav_stop"}""", rawReplyBytes.toString(Charsets.UTF_8))
    }

    @Test
    fun detectsWatchPackageQueryAndDecryptsLockedCtrLyraPayload() {
        val queryInner = XiaomiVelaProto.encodeStringField(1, "com.aistudio.bandnav.mxbvkp")
        val queryOuter = XiaomiVelaProto.encodeBytesField(2, queryInner)
        val queryPacket = XiaomiVelaProto.encodeVarintField(1, 26L) +
            XiaomiVelaProto.encodeVarintField(2, 3L) +
            XiaomiVelaProto.encodeBytesField(28, queryOuter)

        val parsedQuery = XiaomiVelaProto.inspectIncomingWatchPackageQuery(
            l2Channel = XiaomiVelaProto.CHANNEL_PB,
            decryptedPayload = queryPacket
        )
        assertNotNull(parsedQuery)
        assertEquals(26, parsedQuery!!.packetType)
        assertEquals(3, parsedQuery.packetId)
        assertEquals(28, parsedQuery.outerFieldNum)
        assertEquals(2, parsedQuery.innerFieldNum)

        val ack = XiaomiVelaProto.buildWatchPackageQueryAckReply(parsedQuery)
        assertNotNull(ack)
        assertEquals(XiaomiVelaProto.CHANNEL_PB, ack!!.first)
        val ackTop = XiaomiVelaProto.decodeProtoFieldsStrict(ack.second)!!
        assertEquals(26L, ackTop.first { it.fieldNumber == 1 }.varintValue)
        assertEquals(3L, ackTop.first { it.fieldNumber == 2 }.varintValue)

        // Verify locked AES-CTR decrypts non-WearPacket Channel 8 (Lyra) JSON payload cleanly
        val keys = XiaomiVelaProto.SessionKeys(
            decKey = ByteArray(16) { (it + 1).toByte() },
            encKey = ByteArray(16) { (it + 17).toByte() },
            decNonce = byteArrayOf(1, 2, 3, 4),
            encNonce = byteArrayOf(5, 6, 7, 8)
        )
        val lyraJson = """{"type":"hello","v":"1.4.5"}""".toByteArray(Charsets.UTF_8)
        val ct = XiaomiVelaProto.aes128CtrTransform(keys.decKey, keys.decKey.copyOf(16), lyraJson)
        val dec = XiaomiVelaProto.decryptDataPayloadAuto(
            opcode = XiaomiVelaProto.OPCODE_ENCRYPTED,
            rawPayload = ct,
            frameSeq = 1,
            sessionKeys = keys,
            lockedMode = XiaomiVelaProto.DataCipherMode.AES_CTR_KEY_AS_IV,
            expectedCounter = 0
        )
        assertTrue("Locked AES-CTR must decrypt Channel 8 Lyra JSON payload", dec.verified)
        assertEquals("""{"type":"hello","v":"1.4.5"}""", dec.plaintext.toString(Charsets.UTF_8))
    }

    @Test
    fun decryptsBinaryPrefixedQaicPayloadAndMirrorsTemplate() {
        val keys = XiaomiVelaProto.SessionKeys(
            decKey = ByteArray(16) { (it + 3).toByte() },
            encKey = ByteArray(16) { (it + 21).toByte() },
            decNonce = byteArrayOf(9, 8, 7, 6),
            encNonce = byteArrayOf(5, 4, 3, 2)
        )
        val binaryHeader = byteArrayOf(0x01, 0x02, 0x00, 0x1A, 0x05, 0x00)
        val helloJson = """{"type":"hello","v":"1.5.0"}"""
        val rawPlain = binaryHeader + helloJson.toByteArray(Charsets.UTF_8)
        val ct = XiaomiVelaProto.aes128CtrTransform(keys.decKey, keys.decKey.copyOf(16), rawPlain)

        val dec = XiaomiVelaProto.decryptDataPayloadAuto(
            opcode = XiaomiVelaProto.OPCODE_ENCRYPTED,
            rawPayload = ct,
            frameSeq = 4,
            sessionKeys = keys,
            lockedMode = XiaomiVelaProto.DataCipherMode.AES_CTR_KEY_AS_IV,
            expectedCounter = 0
        )
        assertTrue("Locked AES_CTR_KEY_AS_IV must decrypt binary-prefixed QAIC payload", dec.verified)
        assertArrayEquals(rawPlain, dec.plaintext)

        val inspected = XiaomiVelaProto.inspectIncomingInterconnectPacket(
            l2Channel = XiaomiVelaProto.CHANNEL_LYRA,
            decryptedPayload = dec.plaintext
        )
        assertNotNull("Must learn binary-prefixed QAIC envelope", inspected)
        assertEquals(helloJson, inspected!!.jsonText)
        assertArrayEquals(binaryHeader, inspected.envelope.binaryPrefix)

        val navJson = """{"type":"nav_frame","m":"RIGHT","d":"90 m","r":"Hai Bà Trưng"}"""
        val (replyCh, replyBytes) = XiaomiVelaProto.buildInterconnectFromTemplate(
            template = inspected.envelope,
            packageId = "com.aistudio.bandnav.mxbvkp",
            payloadBytes = navJson.toByteArray(Charsets.UTF_8)
        )
        assertEquals(XiaomiVelaProto.CHANNEL_LYRA, replyCh)
        assertArrayEquals(binaryHeader + navJson.toByteArray(Charsets.UTF_8), replyBytes)
    }

    @Test
    fun buildsInterconnection25MessagePacket() {
        val sampleJson = """{"type":"nav_frame","m":"STRAIGHT","d":"200 m","r":"Lê Duẩn"}"""
        val pkt = XiaomiVelaProto.buildInterconnection25MessagePacket(
            packageId = "com.aistudio.bandnav.mxbvkp",
            payloadBytes = sampleJson.toByteArray(Charsets.UTF_8)
        )
        val header = XiaomiVelaProto.inspectWearPacketHeader(pkt)
        assertNotNull(header)
        assertEquals(XiaomiVelaProto.PACKET_TYPE_INTERCONNECTION_25, header!!.first)
        assertEquals(1, header.second)

        val top = XiaomiVelaProto.decodeProtoFieldsStrict(pkt)!!
        val container = top.first { it.fieldNumber == 27 && it.wireType == 2 }.bytesValue
        val body = XiaomiVelaProto.decodeProtoFieldsStrict(container)!!.first { it.fieldNumber == 1 }.bytesValue
        val fields = XiaomiVelaProto.decodeProtoFieldsStrict(body)!!
        assertEquals("com.aistudio.bandnav.mxbvkp", fields.first { it.fieldNumber == 1 }.bytesValue.toString(Charsets.UTF_8))
        assertEquals(sampleJson, fields.first { it.fieldNumber == 2 }.bytesValue.toString(Charsets.UTF_8))
    }
}
