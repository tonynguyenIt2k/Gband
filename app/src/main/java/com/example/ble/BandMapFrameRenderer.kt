package com.example.ble

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.util.Base64
import com.example.model.BandInterfaceConfig
import com.example.model.BandScreenProfile
import com.example.model.HeaderInfoOption
import com.example.model.ManeuverType
import com.example.model.MapThemeStyle
import com.example.model.NavigationStep
import com.example.model.SpeedDisplayOption
import com.example.util.MapsNotificationParser
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class RenderedBandFrame(
    val bitmap: Bitmap,
    val jpegBytes: ByteArray,
    val widthPx: Int,
    val heightPx: Int,
    val velaJsonPayload: String,
    val compactVelaJson: String,
    val bleChunkCount: Int,
    val timestampMs: Long = System.currentTimeMillis()
) {
    val sizeKb: Double get() = jpegBytes.size / 1024.0
}

/**
 * Renders a pixel-accurate Mi Band 11 (212x520) or Mi Band 9/10 (192x490) dark/light map HUD frame
 * and packages it into a Xiaomi Vela QuickApp (`@system.interconnect`) JSON + JPEG frame payload.
 */
object BandMapFrameRenderer {

    private const val BLE_MTU_PAYLOAD_BYTES = 240

    fun renderFrame(
        step: NavigationStep,
        config: BandInterfaceConfig,
        profile: BandScreenProfile,
        stripDiacritics: Boolean
    ): RenderedBandFrame {
        if (profile == BandScreenProfile.HONOR_CHOICE_WATCH) {
            return renderHonorWatch2ProMapCard(
                step = step,
                config = config,
                stripDiacritics = stripDiacritics
            )
        }
        val w = profile.widthPx
        val h = profile.heightPx
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val isDarkMap = config.mapThemeStyle == MapThemeStyle.DARK
        val maneuver = if (step.isActive) step.maneuver else ManeuverType.LEFT
        val distanceText = if (step.isActive && step.distanceText.isNotBlank()) {
            step.distanceText
        } else {
            "20 m"
        }
        val rawStreet = if (step.isActive) {
            step.roadName.ifBlank { step.instruction.ifBlank { "Đường Nguyễn Trung Trực" } }
        } else {
            "Đường Nguyễn Trung Trực"
        }
        val streetText = if (stripDiacritics) {
            MapsNotificationParser.stripVietnameseDiacritics(rawStreet)
        } else {
            rawStreet
        }
        val clockText = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())

        val etaText = if (step.isActive && step.etaText.isNotBlank()) step.etaText else "8 phút"
        val subMeta = listOf(
            if (step.isActive && step.remainingDistance.isNotBlank()) step.remainingDistance else "2,4 km",
            if (step.isActive && step.etaClockText.isNotBlank()) step.etaClockText else clockText
        ).filter { it.isNotBlank() }.joinToString(" • ")

        // 1. AMOLED pure black / clean light background
        canvas.drawColor(if (isDarkMap) Color.BLACK else Color.parseColor("#F3F4F6"))

        // 2. Top status bar clock
        if (config.headerInfo != HeaderInfoOption.HIDDEN) {
            val clockPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (isDarkMap) Color.parseColor("#E5E7EB") else Color.parseColor("#111827")
                textSize = w * 0.105f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText(clockText, w * 0.5f, h * 0.082f, clockPaint)
        }

        // 3. Google Maps Forest-Green Turn Card (#0F5338)
        val cardLeft = w * 0.04f
        val cardRight = w * 0.96f
        val gmTop = h * 0.11f
        val gmBottom = h * 0.445f
        canvas.drawRoundRect(
            RectF(cardLeft, gmTop, cardRight, gmBottom),
            w * 0.085f,
            w * 0.085f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#0F5338") }
        )

        val fontScale = config.fontScale.scaleFactor
        val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = w * 0.245f * fontScale
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(maneuver.arrowGlyph, w * 0.5f, gmTop + (gmBottom - gmTop) * 0.40f, arrowPaint)

        val distPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = w * 0.155f * fontScale
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(distanceText, w * 0.5f, gmTop + (gmBottom - gmTop) * 0.68f, distPaint)

        val roadPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#ECFDF5")
            textSize = w * 0.082f * fontScale
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val clippedStreet = if (streetText.length > 20) streetText.take(19) + "…" else streetText
        canvas.drawText(clippedStreet, w * 0.5f, gmTop + (gmBottom - gmTop) * 0.87f, roadPaint)

        // 4. Google Maps Darker-Green "Sau đó" (Then) Sub-Banner (#093B27)
        val thenTop = gmBottom + h * 0.01f
        val thenBottom = thenTop + h * 0.056f
        canvas.drawRoundRect(
            RectF(w * 0.08f, thenTop, w * 0.92f, thenBottom),
            w * 0.05f,
            w * 0.05f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#093B27") }
        )
        val nextGlyph = step.nextManeuver?.arrowGlyph ?: "←"
        val nextDist = step.nextDistanceText.ifBlank { "80 m" }
        val thenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#D1FAE5")
            textSize = w * 0.065f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("Sau đó $nextGlyph $nextDist", w * 0.5f, thenTop + (thenBottom - thenTop) * 0.68f, thenPaint)

        // 5. Middle Google Maps Dark Corridor (Speed Limit + Blue Route Puck + Status Pill)
        val midTop = thenBottom + h * 0.016f
        val midBottom = midTop + h * 0.19f
        canvas.drawRoundRect(
            RectF(cardLeft, midTop, cardRight, midBottom),
            w * 0.075f,
            w * 0.075f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (isDarkMap) Color.parseColor("#161B22") else Color.WHITE
            }
        )
        val midCy = (midTop + midBottom) * 0.5f
        if (config.speedDisplay != SpeedDisplayOption.OFF) {
            val sx = w * 0.21f
            val sr = w * 0.11f
            canvas.drawCircle(sx, midCy, sr, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
            canvas.drawCircle(
                sx, midCy, sr - 2f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.parseColor("#DC2626")
                    style = Paint.Style.STROKE
                    strokeWidth = w * 0.025f
                }
            )
            val limitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#111827")
                textSize = w * 0.09f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            val limLabel = step.speedLimitKmh.coerceIn(20, 120).toString()
            canvas.drawText(limLabel, sx, midCy + limitPaint.textSize * 0.35f, limitPaint)
        }

        // Center blue route stem + Google Maps navigation chevron puck
        canvas.drawRoundRect(
            RectF(w * 0.47f, midTop + h * 0.022f, w * 0.53f, midCy - w * 0.02f),
            6f, 6f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#4285F4") }
        )
        val puckCy = midBottom - h * 0.062f
        canvas.drawCircle(w * 0.5f, puckCy, w * 0.095f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
        canvas.drawCircle(
            w * 0.5f, puckCy, w * 0.095f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#4285F4")
                style = Paint.Style.STROKE
                strokeWidth = 3f
            }
        )
        val arrowPuck = Path().apply {
            moveTo(w * 0.50f, puckCy - w * 0.048f)
            lineTo(w * 0.455f, puckCy + w * 0.036f)
            lineTo(w * 0.50f, puckCy + w * 0.018f)
            lineTo(w * 0.545f, puckCy + w * 0.036f)
            close()
        }
        canvas.drawPath(arrowPuck, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1A73E8") })

        // Right status pill ("LIVE")
        canvas.drawRoundRect(
            RectF(w * 0.69f, midCy - h * 0.024f, w * 0.91f, midCy + h * 0.024f),
            12f, 12f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#16A34A") }
        )
        canvas.drawText(
            if (step.isActive) "LIVE" else "SẴN",
            w * 0.80f,
            midCy + w * 0.02f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = w * 0.055f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
        )

        // 6. Google Maps Bottom ETA Card (#1C2128 with bright green ETA)
        val ebTop = midBottom + h * 0.016f
        val ebBottom = ebTop + h * 0.145f
        canvas.drawRoundRect(
            RectF(cardLeft, ebTop, cardRight, ebBottom),
            w * 0.085f,
            w * 0.085f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (isDarkMap) Color.parseColor("#1C2128") else Color.WHITE
            }
        )
        val etaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#34A853")
            textSize = w * 0.11f * fontScale
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(etaText, w * 0.5f, ebTop + (ebBottom - ebTop) * 0.46f, etaPaint)

        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isDarkMap) Color.parseColor("#9AA0A6") else Color.parseColor("#4B5563")
            textSize = w * 0.065f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(subMeta, w * 0.5f, ebTop + (ebBottom - ebTop) * 0.78f, subPaint)

        // 7. Compress to compact JPEG suitable for BLE Vela Interconnect streaming
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 72, out)
        val jpegBytes = out.toByteArray()

        val speedLimitOut = if (config.speedDisplay == SpeedDisplayOption.OFF) {
            0
        } else {
            step.speedLimitKmh.coerceIn(20, 120)
        }
        val vibPulses = if (config.vibrationDistance.thresholdMeters > 0) {
            step.vibrationPulses.coerceIn(0, 3)
        } else {
            0
        }

        val compactJson = JSONObject().apply {
            put("type", "nav_frame")
            put("m", maneuver.name)
            put("maneuver", maneuver.name)
            put("glyph", maneuver.arrowGlyph)
            put("d", distanceText)
            put("r", streetText)
            if (step.remainingDistance.isNotBlank()) put("rem", step.remainingDistance)
            if (step.etaText.isNotBlank()) put("eta", step.etaText)
            if (step.etaClockText.isNotBlank()) put("arr", step.etaClockText)
            step.nextManeuver?.let { nm ->
                put("nm", nm.arrowGlyph)
                if (step.nextDistanceText.isNotBlank()) put("nd", step.nextDistanceText)
            }
            put("clk", clockText)
            put("dark", isDarkMap)
            put("lim", speedLimitOut)
            put("vc", vibPulses)
            put("vib", vibPulses > 0)
        }.toString()

        val json = JSONObject(compactJson).apply {
            put("w", w)
            put("h", h)
            put("img", Base64.encodeToString(jpegBytes, Base64.NO_WRAP))
        }.toString()

        val chunks = ((json.toByteArray().size + BLE_MTU_PAYLOAD_BYTES - 1) / BLE_MTU_PAYLOAD_BYTES).coerceAtLeast(1)

        return RenderedBandFrame(
            bitmap = bitmap,
            jpegBytes = jpegBytes,
            widthPx = w,
            heightPx = h,
            velaJsonPayload = json,
            compactVelaJson = compactJson,
            bleChunkCount = chunks
        )
    }

    /**
     * Renders a crisp 390x450 navigation map card tailored for Honor Choice Watch 2 Pro's
     * 1.97" rectangular AMOLED display (attached to HONOR Health notifications via BigPictureStyle
     * + LargeIcon and previewed inside BandNav 11).
     */
    fun renderHonorWatch2ProMapCard(
        step: NavigationStep,
        config: BandInterfaceConfig,
        stripDiacritics: Boolean
    ): RenderedBandFrame {
        val w = BandScreenProfile.HONOR_CHOICE_WATCH.widthPx
        val h = BandScreenProfile.HONOR_CHOICE_WATCH.heightPx
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        val isDarkMap = config.mapThemeStyle == MapThemeStyle.DARK
        val maneuver = if (step.isActive) step.maneuver else ManeuverType.RIGHT
        val distanceText = if (step.isActive && step.distanceText.isNotBlank()) step.distanceText else "120 m"
        val rawStreet = if (step.isActive) {
            step.roadName.ifBlank { step.instruction.ifBlank { "Đường Lê Lợi" } }
        } else {
            "Đường Lê Lợi"
        }
        val streetText = if (stripDiacritics) {
            MapsNotificationParser.stripVietnameseDiacritics(rawStreet)
        } else {
            rawStreet
        }
        val clockText = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
        val etaText = if (step.isActive && step.etaText.isNotBlank()) step.etaText else "8 phút"
        val subMeta = listOf(
            if (step.isActive && step.remainingDistance.isNotBlank()) step.remainingDistance else "2,4 km",
            if (step.isActive && step.etaClockText.isNotBlank()) "Đến ${step.etaClockText}" else clockText
        ).filter { it.isNotBlank() }.joinToString(" • ")

        // 1. Full-bleed dark/light street map base
        canvas.drawColor(if (isDarkMap) Color.parseColor("#181C22") else Color.parseColor("#F3F1EC"))

        val blockPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isDarkMap) Color.parseColor("#232933") else Color.parseColor("#E6E2D8")
        }
        canvas.drawRoundRect(RectF(w * 0.04f, h * 0.25f, w * 0.41f, h * 0.48f), 14f, 14f, blockPaint)
        canvas.drawRoundRect(RectF(w * 0.59f, h * 0.25f, w * 0.96f, h * 0.48f), 14f, 14f, blockPaint)
        canvas.drawRoundRect(RectF(w * 0.04f, h * 0.58f, w * 0.41f, h * 0.80f), 14f, 14f, blockPaint)
        canvas.drawRoundRect(RectF(w * 0.59f, h * 0.58f, w * 0.96f, h * 0.80f), 14f, 14f, blockPaint)

        // Park accent for realism
        canvas.drawRoundRect(
            RectF(w * 0.62f, h * 0.61f, w * 0.93f, h * 0.77f),
            12f, 12f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (isDarkMap) Color.parseColor("#1A332A") else Color.parseColor("#D9EEDB")
            }
        )

        // Intersecting avenues
        val roadPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isDarkMap) Color.parseColor("#3F4756") else Color.WHITE
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            strokeWidth = 28f
        }
        val cx = w * 0.50f
        val cy = h * 0.53f
        canvas.drawLine(cx, h * 0.20f, cx, h * 0.84f, roadPaint)
        canvas.drawLine(0f, cy, w.toFloat(), cy, roadPaint)
        if (maneuver == ManeuverType.ROUNDABOUT) {
            canvas.drawCircle(cx, cy, 46f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (isDarkMap) Color.parseColor("#3F4756") else Color.WHITE
                style = Paint.Style.STROKE
                strokeWidth = 22f
            })
        }

        // 2. Active Google Maps Vivid Blue Route Line matching exact maneuver
        val routePath = Path().apply {
            moveTo(cx, h * 0.78f)
            when (maneuver) {
                ManeuverType.RIGHT -> {
                    lineTo(cx, cy)
                    lineTo(w * 0.96f, cy)
                }
                ManeuverType.SLIGHT_RIGHT -> {
                    lineTo(cx, cy + 16f)
                    lineTo(w * 0.86f, h * 0.30f)
                }
                ManeuverType.SHARP_RIGHT -> {
                    lineTo(cx, cy)
                    lineTo(w * 0.84f, h * 0.72f)
                }
                ManeuverType.LEFT -> {
                    lineTo(cx, cy)
                    lineTo(w * 0.04f, cy)
                }
                ManeuverType.SLIGHT_LEFT -> {
                    lineTo(cx, cy + 16f)
                    lineTo(w * 0.14f, h * 0.30f)
                }
                ManeuverType.SHARP_LEFT -> {
                    lineTo(cx, cy)
                    lineTo(w * 0.16f, h * 0.72f)
                }
                ManeuverType.U_TURN -> {
                    lineTo(cx, cy)
                    arcTo(RectF(cx - 58f, cy - 30f, cx, cy + 30f), 0f, -180f, false)
                    lineTo(cx - 58f, h * 0.76f)
                }
                ManeuverType.ROUNDABOUT -> {
                    lineTo(cx, cy + 46f)
                    arcTo(RectF(cx - 46f, cy - 46f, cx + 46f, cy + 46f), 90f, -180f, false)
                    lineTo(cx, h * 0.24f)
                }
                else -> {
                    lineTo(cx, h * 0.24f)
                }
            }
        }
        val outlineStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isDarkMap) Color.WHITE else Color.parseColor("#1D4ED8")
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            strokeWidth = 24f
        }
        val routeStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#2563EB")
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            strokeWidth = 17f
        }
        canvas.drawPath(routePath, outlineStroke)
        canvas.drawPath(routePath, routeStroke)

        // GPS Puck near bottom of route
        val puckY = h * 0.72f
        canvas.drawCircle(cx, puckY, 20f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
        canvas.drawCircle(cx, puckY, 20f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#2563EB")
            style = Paint.Style.STROKE
            strokeWidth = 4f
        })
        val puckArrow = Path().apply {
            moveTo(cx, puckY - 10f)
            lineTo(cx - 9f, puckY + 8f)
            lineTo(cx, puckY + 4f)
            lineTo(cx + 9f, puckY + 8f)
            close()
        }
        canvas.drawPath(puckArrow, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1A73E8") })

        // Speed Limit Badge (Top-Left of map area)
        if (config.speedDisplay != SpeedDisplayOption.OFF) {
            val sx = w * 0.14f
            val sy = h * 0.36f
            canvas.drawCircle(sx, sy, 24f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
            canvas.drawCircle(sx, sy, 22f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#DC2626")
                style = Paint.Style.STROKE
                strokeWidth = 5f
            })
            val limPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#111827")
                textSize = 20f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText(step.speedLimitKmh.coerceIn(20, 120).toString(), sx, sy + 7f, limPaint)
        }

        // 3. Top Google Maps Forest-Green Turn Banner (#0F5338)
        val bannerRect = RectF(12f, 12f, w - 12f, h * 0.255f)
        canvas.drawRoundRect(bannerRect, 22f, 22f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F5338")
        })
        val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 54f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(maneuver.arrowGlyph, 56f, 80f, glyphPaint)

        val distPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 36f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.LEFT
        }
        canvas.drawText(distanceText, 98f, 58f, distPaint)

        val streetPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#D1FAE5")
            textSize = 22f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.LEFT
        }
        val clippedStreet = if (streetText.length > 22) streetText.take(21) + "…" else streetText
        canvas.drawText(clippedStreet, 98f, 92f, streetPaint)

        // 4. Bottom Dark ETA Card (#12161D)
        val etaRect = RectF(12f, h * 0.815f, w - 12f, h - 12f)
        canvas.drawRoundRect(etaRect, 20f, 20f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#12161D")
        })
        val etaMainPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#34A853")
            textSize = 28f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.LEFT
        }
        canvas.drawText(etaText, 28f, h * 0.892f, etaMainPaint)

        val metaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#CBD5E1")
            textSize = 18f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            textAlign = Paint.Align.LEFT
        }
        canvas.drawText(subMeta, 28f, h * 0.945f, metaPaint)

        val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#16A34A")
        }
        canvas.drawRoundRect(RectF(w - 92f, h * 0.855f, w - 24f, h * 0.925f), 14f, 14f, badgePaint)
        canvas.drawText(
            if (step.isActive) "LIVE" else "MAP",
            w - 58f,
            h * 0.902f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 15f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
        )

        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 78, out)
        val jpegBytes = out.toByteArray()

        val compactJson = JSONObject().apply {
            put("type", "honor_watch_2_pro_map")
            put("m", maneuver.name)
            put("glyph", maneuver.arrowGlyph)
            put("d", distanceText)
            put("r", streetText)
            if (step.etaText.isNotBlank()) put("eta", step.etaText)
            if (step.remainingDistance.isNotBlank()) put("rem", step.remainingDistance)
            put("dark", isDarkMap)
        }.toString()

        val chunks = ((jpegBytes.size + BLE_MTU_PAYLOAD_BYTES - 1) / BLE_MTU_PAYLOAD_BYTES).coerceAtLeast(1)
        return RenderedBandFrame(
            bitmap = bitmap,
            jpegBytes = jpegBytes,
            widthPx = w,
            heightPx = h,
            velaJsonPayload = compactJson,
            compactVelaJson = compactJson,
            bleChunkCount = chunks
        )
    }
}
