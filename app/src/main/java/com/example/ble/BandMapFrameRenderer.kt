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

        // 1. Background map surface
        canvas.drawColor(if (isDarkMap) Color.parseColor("#1D2025") else Color.parseColor("#F3F1EC"))

        // 2. Map geometry scaled by zoom
        canvas.save()
        val zoom = config.mapQualityZoom.zoomScale
        canvas.scale(zoom, zoom, w * 0.5f, h * 0.45f)

        val blockPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isDarkMap) Color.parseColor("#262A32") else Color.parseColor("#EAE7E0")
            style = Paint.Style.FILL
        }
        canvas.drawRoundRect(RectF(w * 0.06f, h * 0.14f, w * 0.42f, h * 0.34f), 8f, 8f, blockPaint)
        canvas.drawRoundRect(RectF(w * 0.06f, h * 0.52f, w * 0.38f, h * 0.68f), 8f, 8f, blockPaint)

        // Roads
        val minorRoadPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isDarkMap) Color.parseColor("#4B515C") else Color.WHITE
            strokeWidth = w * 0.045f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            style = Paint.Style.STROKE
        }
        val mainRoadPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (isDarkMap) Color.parseColor("#5A616E") else Color.WHITE
            strokeWidth = w * 0.09f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            style = Paint.Style.STROKE
        }

        // Triangle / crossroad silhouette matching the Mi Band 11 wrist photo
        val sideRoadPath = Path().apply {
            moveTo(w * 0.50f, h * 0.46f)
            lineTo(w * 0.88f, h * 0.32f)
            lineTo(w * 0.90f, h * 0.72f)
        }
        canvas.drawPath(sideRoadPath, minorRoadPaint)
        canvas.drawLine(-w * 0.05f, h * 0.44f, w * 1.05f, h * 0.44f, mainRoadPaint)
        canvas.drawLine(w * 0.52f, h * 0.25f, w * 0.52f, h * 0.85f, mainRoadPaint)

        // Active Google Maps Blue Route
        val routePath = Path().apply {
            moveTo(w * 0.52f, h * 0.66f)
            lineTo(w * 0.52f, h * 0.44f)
            when (maneuver) {
                ManeuverType.RIGHT, ManeuverType.SLIGHT_RIGHT, ManeuverType.SHARP_RIGHT ->
                    lineTo(w * 1.05f, h * 0.44f)
                ManeuverType.STRAIGHT, ManeuverType.ARRIVED ->
                    lineTo(w * 0.52f, h * 0.14f)
                else ->
                    lineTo(-w * 0.05f, h * 0.44f)
            }
        }
        val routeBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            strokeWidth = w * 0.105f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            style = Paint.Style.STROKE
        }
        val routeBluePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#2563EB")
            strokeWidth = w * 0.078f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            style = Paint.Style.STROKE
        }
        canvas.drawPath(routePath, routeBorderPaint)
        canvas.drawPath(routePath, routeBluePaint)

        // GPS Blue Arrow Puck
        val puckPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        canvas.drawCircle(w * 0.52f, h * 0.56f, w * 0.105f, puckPaint)
        val arrowPuck = Path().apply {
            moveTo(w * 0.52f, h * 0.52f)
            lineTo(w * 0.47f, h * 0.59f)
            lineTo(w * 0.52f, h * 0.575f)
            lineTo(w * 0.57f, h * 0.59f)
            close()
        }
        canvas.drawPath(arrowPuck, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#2563EB") })

        canvas.restore()

        // 3. Bottom pure-black AMOLED fade vignette for text legibility
        val vignettePaint = Paint().apply {
            shader = LinearGradient(
                0f, h * 0.60f, 0f, h.toFloat(),
                Color.TRANSPARENT, Color.parseColor("#F5000000"),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, h * 0.60f, w.toFloat(), h.toFloat(), vignettePaint)

        // 4. Top Clock
        if (config.headerInfo != HeaderInfoOption.HIDDEN) {
            val clockPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (isDarkMap) Color.WHITE else Color.parseColor("#111827")
                textSize = w * 0.115f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText(clockText, w * 0.5f, h * 0.10f, clockPaint)
        }

        // 5. Red-ring Speed Limit Badge (50)
        if (config.speedDisplay != SpeedDisplayOption.OFF) {
            val cx = w * 0.22f
            val cy = h * 0.21f
            val radius = w * 0.125f
            canvas.drawCircle(cx, cy, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
            canvas.drawCircle(
                cx, cy, radius - 2f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.parseColor("#DC2626")
                    style = Paint.Style.STROKE
                    strokeWidth = w * 0.028f
                }
            )
            val limitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#111827")
                textSize = w * 0.105f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText("50", cx, cy + (limitPaint.textSize * 0.36f), limitPaint)
        }

        // 6. Bottom Maneuver Distance & Street Name
        val fontScale = config.fontScale.scaleFactor
        val distPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = w * 0.165f * fontScale
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("${maneuver.arrowGlyph} $distanceText", w * 0.5f, h * 0.78f, distPaint)

        val roadPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#E5E7EB")
            textSize = w * 0.088f * fontScale
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            textAlign = Paint.Align.CENTER
        }
        val clippedStreet = if (streetText.length > 22) streetText.take(21) + "…" else streetText
        canvas.drawText(clippedStreet, w * 0.5f, h * 0.855f, roadPaint)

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
}
