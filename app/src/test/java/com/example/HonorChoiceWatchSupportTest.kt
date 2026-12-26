package com.example

import com.example.model.BleDeviceItem
import com.example.model.ManeuverType
import com.example.model.NavigationStep
import com.example.model.WatchBrand
import com.example.model.WatchDeviceType
import com.example.util.MapsNotificationParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HonorChoiceWatchSupportTest {

    @Test
    fun formatForHonorWatchBuildsRichMultiLineTurnCard() {
        val step = NavigationStep(
            maneuver = ManeuverType.RIGHT,
            distanceText = "120 m",
            distanceMeters = 120,
            instruction = "Rẽ phải vào đường Lê Lợi",
            roadName = "Đường Lê Lợi",
            etaText = "8 phút",
            remainingDistance = "2,4 km",
            etaClockText = "14:25",
            nextManeuver = ManeuverType.LEFT,
            nextDistanceText = "80 m",
            isActive = true
        )

        val (title, body) = MapsNotificationParser.formatForHonorWatch(step, stripDiacritics = false)
        assertEquals("→ 120 m • Rẽ phải", title)
        assertTrue(body.contains("Đường Lê Lợi"))
        assertTrue(body.contains("Sau đó: ← 80 m"))
        assertTrue(body.contains("8 phút • 2,4 km • Đến 14:25"))

        val (asciiTitle, asciiBody) = MapsNotificationParser.formatForHonorWatch(step, stripDiacritics = true)
        assertEquals("→ 120 m • Re phai", asciiTitle)
        assertTrue(asciiBody.contains("Duong Le Loi"))
        assertTrue(asciiBody.contains("Sau do: ← 80 m"))
    }

    @Test
    fun honorWatchModelProfileAndBrandFlagsWorkCorrectly() {
        val honorItem = BleDeviceItem(
            name = "HONOR CHOICE Watch 2i",
            address = "AA:BB:CC:DD:EE:01",
            rssi = -55,
            isXiaomiLikely = false,
            isBonded = true,
            watchBrand = WatchBrand.HONOR
        )
        assertTrue(honorItem.isHonorLikely)
        assertTrue(honorItem.isSupportedWatchLikely)
        assertFalse(honorItem.isXiaomiLikely)

        assertEquals("HONOR Health", WatchDeviceType.HONOR_CHOICE_WATCH.companionAppName)
        assertEquals("Honor Choice Watch 2 Pro", WatchDeviceType.HONOR_CHOICE_WATCH.displayNameVi)
        assertFalse(WatchDeviceType.HONOR_CHOICE_WATCH.supportsVelaRpk)
        assertEquals(390, com.example.model.BandScreenProfile.HONOR_CHOICE_WATCH.widthPx)
        assertEquals(450, com.example.model.BandScreenProfile.HONOR_CHOICE_WATCH.heightPx)
        assertEquals("Mi Fitness", WatchDeviceType.XIAOMI_BAND_11.companionAppName)
        assertTrue(WatchDeviceType.XIAOMI_BAND_11.supportsVelaRpk)
    }

    @Test
    fun formatForHonorWatchMapBuildsVisualRouteDiagramForAllKeyManeuvers() {
        val rightStep = NavigationStep(
            maneuver = ManeuverType.RIGHT,
            distanceText = "120 m",
            roadName = "Đường Lê Lợi",
            etaText = "8 phút",
            remainingDistance = "2,4 km",
            etaClockText = "14:25",
            nextManeuver = ManeuverType.LEFT,
            nextDistanceText = "80 m",
            isActive = true
        )
        val (rightTitle, rightBody) = MapsNotificationParser.formatForHonorWatchMap(rightStep, stripDiacritics = false)
        assertEquals("→ 120 m • Rẽ phải", rightTitle)
        assertTrue(rightBody.contains("┏━━▶ Đường Lê Lợi"))
        assertTrue(rightBody.contains("Tiếp: ← 80 m"))
        assertTrue(rightBody.contains("8 phút • 2,4 km • Đến 14:25"))

        val leftStep = rightStep.copy(maneuver = ManeuverType.LEFT, roadName = "Nguyễn Huệ")
        val (_, leftBody) = MapsNotificationParser.formatForHonorWatchMap(leftStep, stripDiacritics = false)
        assertTrue(leftBody.contains("◀━━┓ Nguyễn Huệ"))

        val roundaboutStep = rightStep.copy(maneuver = ManeuverType.ROUNDABOUT, roadName = "Ngã 6")
        val (_, rbBody) = MapsNotificationParser.formatForHonorWatchMap(roundaboutStep, stripDiacritics = true)
        assertTrue(rbBody.contains("╭─▶ Nga 6"))
        assertTrue(rbBody.contains("╰─╯"))

        val uTurnStep = rightStep.copy(maneuver = ManeuverType.U_TURN, roadName = "Hai Bà Trưng")
        val (_, utBody) = MapsNotificationParser.formatForHonorWatchMap(uTurnStep, stripDiacritics = false)
        assertTrue(utBody.contains("╭━┓ Hai Bà Trưng"))
        assertTrue(utBody.contains("▼ ┃"))
    }
}
