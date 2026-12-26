package com.example.util

import android.app.Notification
import android.content.Context
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import com.example.model.ManeuverType
import com.example.model.NavigationStep
import java.text.Normalizer
import java.util.Locale

object MapsNotificationParser {

    private val unicodeSpacesRegex = Regex("[\u00A0\u2007\u202F\u2009\u2002\u2003]+")

    private val distanceRegex = Regex(
        pattern = """(\d+(?:[.,]\d+)?)\s*(km|mét|met|mi|ft|m)(?![\p{L}\p{N}])""",
        option = RegexOption.IGNORE_CASE
    )

    private val etaRegex = Regex(
        pattern = """(\d+\s*(?:giờ|gio|g|phút|phut|ph|hr|h|min)(?:\s*\d+\s*(?:phút|phut|ph|min))?)""",
        option = RegexOption.IGNORE_CASE
    )

    private val clockRegex = Regex("""\b([01]?\d|2[0-3]):([0-5]\d)\b""")

    private val nextTurnRegex = Regex(
        pattern = """(?:sau đó|tiếp theo|tiếp|then)\s*[:\-]?\s*(.+)""",
        option = RegexOption.IGNORE_CASE
    )

    private fun normalizeSpaces(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        return unicodeSpacesRegex.replace(raw, " ")
            .replace("\n", " • ")
            .replace(Regex("\\s{2,}"), " ")
            .trim()
    }

    @Suppress("DEPRECATION")
    private fun extractRemoteViewsTexts(remoteViews: RemoteViews?, context: Context?): List<String> {
        if (remoteViews == null || context == null) return emptyList()
        return try {
            val container = FrameLayout(context)
            val view = remoteViews.apply(context, container)
            val collected = LinkedHashSet<String>()
            fun walk(v: View) {
                if (v is TextView) {
                    val t = normalizeSpaces(v.text?.toString())
                    if (t.isNotBlank() && t.length <= 160) {
                        collected.add(t)
                    }
                } else if (v is ViewGroup) {
                    for (i in 0 until v.childCount) {
                        walk(v.getChildAt(i))
                    }
                }
            }
            walk(view)
            collected.toList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    @Suppress("DEPRECATION")
    fun parseNotification(notification: Notification, context: Context? = null): NavigationStep? {
        val extras: Bundle = notification.extras ?: Bundle.EMPTY
        val title = normalizeSpaces(extras.getCharSequence(Notification.EXTRA_TITLE)?.toString())
        val titleBig = normalizeSpaces(extras.getCharSequence(Notification.EXTRA_TITLE_BIG)?.toString())
        val text = normalizeSpaces(extras.getCharSequence(Notification.EXTRA_TEXT)?.toString())
        val bigText = normalizeSpaces(extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString())
        val subText = normalizeSpaces(extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString())
        val summaryText = normalizeSpaces(extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT)?.toString())
        val infoText = normalizeSpaces(extras.getCharSequence(Notification.EXTRA_INFO_TEXT)?.toString())
        val ticker = normalizeSpaces(notification.tickerText?.toString())
        val textLines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            ?.mapNotNull { normalizeSpaces(it?.toString()).takeIf { s -> s.isNotBlank() } }
            .orEmpty()

        val remoteTexts = if (context != null && (title.isBlank() || text.isBlank() || distanceRegex.find("$title $text $bigText") == null)) {
            (extractRemoteViewsTexts(notification.bigContentView, context) +
                extractRemoteViewsTexts(notification.contentView, context))
                .distinct()
        } else {
            emptyList()
        }

        val allSegments = LinkedHashSet<String>().apply {
            listOf(title, titleBig, text, bigText, subText, summaryText, infoText, ticker)
                .filter { it.isNotBlank() }
                .forEach { add(it) }
            textLines.forEach { add(it) }
            remoteTexts.forEach { add(it) }
        }.toList()

        val combined = allSegments.joinToString(" • ")
        if (combined.isBlank()) return null

        val isOngoingNav = (notification.flags and Notification.FLAG_ONGOING_EVENT) != 0 ||
            notification.category == Notification.CATEGORY_NAVIGATION

        // Ignore non-navigation Google Maps promos/reviews
        val lower = combined.lowercase(Locale.getDefault())
        if (!isLikelyNavigation(lower, combined, isOngoingNav)) {
            return null
        }

        val primaryTitle = title.ifBlank { titleBig }.ifBlank { remoteTexts.firstOrNull().orEmpty() }
        val primaryText = bigText.ifBlank { text }.ifBlank {
            remoteTexts.firstOrNull { it != primaryTitle && !etaRegex.containsMatchIn(it) }.orEmpty()
        }
        val primarySub = listOf(subText, summaryText, infoText)
            .firstOrNull { it.isNotBlank() }
            ?: remoteTexts.firstOrNull { etaRegex.containsMatchIn(it) || clockRegex.containsMatchIn(it) }.orEmpty()

        val distanceMatch = distanceRegex.find(primaryTitle)
            ?: distanceRegex.find(primaryText)
            ?: allSegments.firstNotNullOfOrNull { seg ->
                if (seg == primarySub) null else distanceRegex.find(seg)
            }
            ?: distanceRegex.find(combined)
        val distanceText = distanceMatch?.value?.trim() ?: ""
        val distanceMeters = parseDistanceMeters(distanceMatch)

        val etaMatch = etaRegex.find(primarySub) ?: etaRegex.find(combined)
        val etaText = etaMatch?.value?.trim() ?: ""

        val clockMatch = clockRegex.find(primarySub) ?: clockRegex.find(combined)
        val etaClockText = clockMatch?.value?.trim() ?: ""

        // Extract remaining total distance from subText/footer if present (e.g. "12 phút (4,2 km) · 14:20")
        val remainingMatch = distanceRegex.find(primarySub)
            ?: allSegments.lastOrNull { it != primaryTitle && etaRegex.containsMatchIn(it) }
                ?.let { distanceRegex.find(it) }
        val remainingDistance = remainingMatch?.value?.trim()
            ?.takeIf { it != distanceText || primarySub.isNotBlank() }
            .orEmpty()

        val nextTurnHint = nextTurnRegex.find(combined)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        val nextManeuver = if (nextTurnHint.isNotBlank()) {
            detectManeuver(nextTurnHint).takeIf { it != ManeuverType.UNKNOWN }
        } else {
            null
        }
        val nextDistanceText = if (nextTurnHint.isNotBlank()) {
            distanceRegex.find(nextTurnHint)?.value?.trim().orEmpty()
        } else {
            ""
        }

        val instructionSource = when {
            primaryText.isNotBlank() && !primaryText.equals(distanceText, ignoreCase = true) -> primaryText
            primaryTitle.isNotBlank() -> primaryTitle
            else -> allSegments.firstOrNull().orEmpty()
        }

        val cleanInstruction = instructionSource
            .removePrefix(distanceText)
            .trim(' ', '-', '·', '•', ',')
            .ifBlank { primaryTitle.ifBlank { instructionSource } }

        val maneuver = detectManeuver(
            listOf(primaryTitle, primaryText, combined).filter { it.isNotBlank() }.joinToString(" • ")
        )
        val roadName = extractRoadName(cleanInstruction)

        return NavigationStep(
            maneuver = maneuver,
            distanceText = distanceText.ifBlank { if (maneuver == ManeuverType.ARRIVED) "0 m" else "" },
            distanceMeters = distanceMeters,
            instruction = cleanInstruction,
            roadName = roadName,
            etaText = etaText,
            remainingDistance = remainingDistance,
            etaClockText = etaClockText,
            nextManeuver = nextManeuver,
            nextDistanceText = nextDistanceText,
            timestampMs = System.currentTimeMillis(),
            isActive = true,
            isTestPayload = false
        )
    }

    private fun isLikelyNavigation(
        lower: String,
        combined: String,
        isOngoingNav: Boolean
    ): Boolean {
        val navKeywords = listOf(
            "rẽ", "đi thẳng", "quay đầu", "vòng xuyến", "chếch", "lối ra", "đến",
            "hướng", "tiếp tục", "phút", "km", " m", "mét", "điều hướng", "dẫn đường",
            "turn", "left", "right", "straight", "head", "continue", "roundabout",
            "exit", "u-turn", "arrive", "destination", "min", "eta", "rerouting",
            "đang tìm lại", "navigating"
        )
        if (navKeywords.any { lower.contains(it) }) return true
        if (distanceRegex.containsMatchIn(combined)) return true
        if (etaRegex.containsMatchIn(combined)) return true
        if (isOngoingNav && (clockRegex.containsMatchIn(combined) || combined.length >= 4)) return true
        return false
    }

    fun detectManeuver(rawText: String): ManeuverType {
        val normalized = stripVietnameseDiacritics(rawText).lowercase(Locale.ROOT)
        return when {
            normalized.contains("da den") ||
                normalized.contains("dich den") ||
                normalized.contains("arrived") ||
                normalized.contains("destination") -> ManeuverType.ARRIVED

            normalized.contains("quay dau") ||
                normalized.contains("u-turn") ||
                normalized.contains("u turn") -> ManeuverType.U_TURN

            normalized.contains("vong xuyen") ||
                normalized.contains("bung binh") ||
                normalized.contains("roundabout") ||
                normalized.contains("rotary") -> ManeuverType.ROUNDABOUT

            normalized.contains("ngoat trai") ||
                normalized.contains("sharp left") -> ManeuverType.SHARP_LEFT

            normalized.contains("ngoat phai") ||
                normalized.contains("sharp right") -> ManeuverType.SHARP_RIGHT

            normalized.contains("chech trai") ||
                normalized.contains("chech sang trai") ||
                normalized.contains("slight left") ||
                normalized.contains("keep left") ||
                normalized.contains("di ben trai") -> ManeuverType.SLIGHT_LEFT

            normalized.contains("chech phai") ||
                normalized.contains("chech sang phai") ||
                normalized.contains("slight right") ||
                normalized.contains("keep right") ||
                normalized.contains("di ben phai") -> ManeuverType.SLIGHT_RIGHT

            normalized.contains("re trai") ||
                normalized.contains("turn left") ||
                normalized.contains(" left") -> ManeuverType.LEFT

            normalized.contains("re phai") ||
                normalized.contains("turn right") ||
                normalized.contains(" right") -> ManeuverType.RIGHT

            normalized.contains("di thang") ||
                normalized.contains("tiep tuc") ||
                normalized.contains("di ve huong") ||
                normalized.contains("straight") ||
                normalized.contains("continue") ||
                normalized.contains("head ") -> ManeuverType.STRAIGHT

            else -> ManeuverType.UNKNOWN
        }
    }

    private fun extractRoadName(instruction: String): String {
        val separators = listOf(" vào ", " trên ", " theo ", " onto ", " toward ", " towards ", " on ")
        for (sep in separators) {
            val idx = instruction.indexOf(sep, ignoreCase = true)
            if (idx >= 0) {
                val candidate = instruction.substring(idx + sep.length).trim()
                if (candidate.isNotBlank()) return candidate
            }
        }
        return instruction
    }

    private fun parseDistanceMeters(match: MatchResult?): Int? {
        if (match == null) return null
        val valueStr = match.groupValues[1].replace(',', '.')
        val unit = match.groupValues[2].lowercase(Locale.ROOT)
        val numeric = valueStr.toDoubleOrNull() ?: return null
        return when {
            unit == "km" -> (numeric * 1000).toInt()
            unit == "mi" -> (numeric * 1609.34).toInt()
            unit == "ft" -> (numeric * 0.3048).toInt()
            else -> numeric.toInt()
        }
    }

    fun stripVietnameseDiacritics(input: String): String {
        val replaced = input.replace('đ', 'd').replace('Đ', 'D')
        val normalized = Normalizer.normalize(replaced, Normalizer.Form.NFD)
        return normalized.replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
    }

    fun formatForBand(step: NavigationStep, stripDiacritics: Boolean): Pair<String, String> {
        val rawTitle = buildString {
            append(step.maneuver.arrowGlyph)
            if (step.distanceText.isNotBlank()) {
                append(' ')
                append(step.distanceText)
            } else {
                append(' ')
                append(step.maneuver.vietnameseLabel)
            }
        }
        val rawBody = buildString {
            append(step.instruction.ifBlank { step.maneuver.vietnameseLabel })
            if (step.etaText.isNotBlank()) {
                append(" • ")
                append(step.etaText)
            }
            if (step.remainingDistance.isNotBlank()) {
                append(" (")
                append(step.remainingDistance)
                append(")")
            }
        }
        return if (stripDiacritics) {
            stripVietnameseDiacritics(rawTitle) to stripVietnameseDiacritics(rawBody)
        } else {
            rawTitle to rawBody
        }
    }

    /**
     * Formats turn-by-turn navigation cleanly for Honor Choice Watch's wide rectangular AMOLED
     * notification card (arrow + distance + action in title; road, next turn, and ETA in body).
     */
    fun formatForHonorWatch(step: NavigationStep, stripDiacritics: Boolean): Pair<String, String> {
        val rawTitle = buildString {
            append(step.maneuver.arrowGlyph)
            if (step.distanceText.isNotBlank()) {
                append(' ')
                append(step.distanceText)
                append(" • ")
                append(step.maneuver.vietnameseLabel)
            } else {
                append(' ')
                append(step.maneuver.vietnameseLabel)
            }
        }
        val lines = mutableListOf<String>()
        val primaryLine = step.roadName.ifBlank { step.instruction }.ifBlank { step.maneuver.vietnameseLabel }
        lines += primaryLine

        if (step.nextManeuver != null) {
            val nextPart = buildString {
                append("Sau đó: ")
                append(step.nextManeuver.arrowGlyph)
                if (step.nextDistanceText.isNotBlank()) {
                    append(' ')
                    append(step.nextDistanceText)
                } else {
                    append(' ')
                    append(step.nextManeuver.vietnameseLabel)
                }
            }
            lines += nextPart
        }

        val footerParts = buildList {
            if (step.etaText.isNotBlank()) add(step.etaText)
            if (step.remainingDistance.isNotBlank()) add(step.remainingDistance)
            if (step.etaClockText.isNotBlank()) add("Đến ${step.etaClockText}")
        }
        if (footerParts.isNotEmpty()) {
            lines += footerParts.joinToString(" • ")
        }

        val rawBody = lines.joinToString("\n")
        return if (stripDiacritics) {
            stripVietnameseDiacritics(rawTitle) to stripVietnameseDiacritics(rawBody)
        } else {
            rawTitle to rawBody
        }
    }

    /**
     * Formats a visual mini-map route schematic + turn card for Honor Choice Watch 2 Pro's
     * wide 1.97" (390x450) AMOLED notification view when BandDisplayMode.MAP is selected.
     * Even when HONOR Health's RTOS strips notification images, the watch still renders a
     * clear directional road diagram with road name, next turn, and ETA.
     */
    fun formatForHonorWatchMap(step: NavigationStep, stripDiacritics: Boolean): Pair<String, String> {
        val rawTitle = buildString {
            append(step.maneuver.arrowGlyph)
            if (step.distanceText.isNotBlank()) {
                append(' ')
                append(step.distanceText)
                append(" • ")
                append(step.maneuver.vietnameseLabel)
            } else {
                append(' ')
                append(step.maneuver.vietnameseLabel)
            }
        }

        val road = step.roadName.ifBlank { step.instruction }.ifBlank { step.maneuver.vietnameseLabel }
        val diagramLines = when (step.maneuver) {
            ManeuverType.RIGHT -> listOf(
                "┏━━▶ $road",
                "┃"
            )
            ManeuverType.SLIGHT_RIGHT -> listOf(
                "  ↗ $road",
                "┃"
            )
            ManeuverType.SHARP_RIGHT -> listOf(
                "┏━↘ $road",
                "┃"
            )
            ManeuverType.LEFT -> listOf(
                "◀━━┓ $road",
                "   ┃"
            )
            ManeuverType.SLIGHT_LEFT -> listOf(
                "↖  $road",
                "  ┃"
            )
            ManeuverType.SHARP_LEFT -> listOf(
                "↙━┓ $road",
                "  ┃"
            )
            ManeuverType.U_TURN -> listOf(
                "╭━┓ $road",
                "▼ ┃"
            )
            ManeuverType.ROUNDABOUT -> listOf(
                "╭─▶ $road",
                "╰─╯"
            )
            ManeuverType.ARRIVED -> listOf(
                "★ $road"
            )
            else -> listOf(
                "  ▲ $road",
                "  ┃"
            )
        }

        val lines = mutableListOf<String>()
        lines.addAll(diagramLines)

        if (step.nextManeuver != null) {
            val nextPart = buildString {
                append("Tiếp: ")
                append(step.nextManeuver.arrowGlyph)
                if (step.nextDistanceText.isNotBlank()) {
                    append(' ')
                    append(step.nextDistanceText)
                } else {
                    append(' ')
                    append(step.nextManeuver.vietnameseLabel)
                }
            }
            lines += nextPart
        }

        val footerParts = buildList {
            if (step.etaText.isNotBlank()) add(step.etaText)
            if (step.remainingDistance.isNotBlank()) add(step.remainingDistance)
            if (step.etaClockText.isNotBlank()) add("Đến ${step.etaClockText}")
        }
        if (footerParts.isNotEmpty()) {
            lines += footerParts.joinToString(" • ")
        }

        val rawBody = lines.joinToString("\n")
        return if (stripDiacritics) {
            stripVietnameseDiacritics(rawTitle) to stripVietnameseDiacritics(rawBody)
        } else {
            rawTitle to rawBody
        }
    }
}
