package com.example.util

import android.app.Notification
import android.os.Bundle
import com.example.model.ManeuverType
import com.example.model.NavigationStep
import java.text.Normalizer
import java.util.Locale

object MapsNotificationParser {

    private val distanceRegex = Regex(
        pattern = """(\d+(?:[.,]\d+)?)\s*(km|m|mi|ft|mét|m\.)\b""",
        option = RegexOption.IGNORE_CASE
    )

    private val etaRegex = Regex(
        pattern = """(\d+\s*(?:giờ|g|phút|ph|hr|h|min)(?:\s*\d+\s*(?:phút|ph|min))?)""",
        option = RegexOption.IGNORE_CASE
    )

    fun parseNotification(notification: Notification): NavigationStep? {
        val extras: Bundle = notification.extras ?: return null
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.trim().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()

        val combined = listOf(title, text, bigText, subText)
            .filter { it.isNotBlank() }
            .joinToString(" • ")

        if (combined.isBlank()) return null

        // Ignore non-navigation Google Maps promos/reviews
        val lower = combined.lowercase(Locale.getDefault())
        if (!isLikelyNavigation(lower, title, text, subText)) {
            return null
        }

        val distanceMatch = distanceRegex.find(title) ?: distanceRegex.find(text) ?: distanceRegex.find(bigText)
        val distanceText = distanceMatch?.value?.trim() ?: ""
        val distanceMeters = parseDistanceMeters(distanceMatch)

        val etaMatch = etaRegex.find(subText) ?: etaRegex.find(text) ?: etaRegex.find(bigText)
        val etaText = etaMatch?.value?.trim() ?: ""

        // Extract remaining total distance from subText if present (e.g. "12 phút (4,2 km) · 14:20")
        val remainingMatch = distanceRegex.find(subText)
        val remainingDistance = remainingMatch?.value?.trim() ?: ""

        val instructionSource = when {
            bigText.isNotBlank() -> bigText
            text.isNotBlank() -> text
            else -> title
        }

        val cleanInstruction = instructionSource
            .removePrefix(distanceText)
            .trim(' ', '-', '·', '•', ',')
            .ifBlank { title }

        val maneuver = detectManeuver(combined)
        val roadName = extractRoadName(cleanInstruction)

        return NavigationStep(
            maneuver = maneuver,
            distanceText = distanceText.ifBlank { if (maneuver == ManeuverType.ARRIVED) "0 m" else "" },
            distanceMeters = distanceMeters,
            instruction = cleanInstruction,
            roadName = roadName,
            etaText = etaText,
            remainingDistance = remainingDistance,
            timestampMs = System.currentTimeMillis(),
            isActive = true,
            isTestPayload = false
        )
    }

    private fun isLikelyNavigation(
        lower: String,
        title: String,
        text: String,
        subText: String
    ): Boolean {
        val navKeywords = listOf(
            "rẽ", "đi thẳng", "quay đầu", "vòng xuyến", "chếch", "lối ra", "đến",
            "hướng", "tiếp tục", "phút", "km", " m", "turn", "left", "right",
            "straight", "head", "continue", "roundabout", "exit", "u-turn",
            "arrive", "destination", "min", "eta", "rerouting", "đang tìm lại"
        )
        if (navKeywords.any { lower.contains(it) }) return true
        if (distanceRegex.containsMatchIn(title) || distanceRegex.containsMatchIn(text)) return true
        if (etaRegex.containsMatchIn(subText)) return true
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
}
