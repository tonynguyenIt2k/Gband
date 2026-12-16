package com.example.map

import android.content.Context
import android.speech.tts.TextToSpeech
import java.util.Locale

/**
 * Lightweight on-device Vietnamese voice guidance using Android's built-in offline TextToSpeech.
 */
class VietnameseVoiceGuide(context: Context) {

    private var tts: TextToSpeech? = null
    @Volatile
    private var ready = false
    private var lastSpokenText = ""
    private var lastSpokenAtMs = 0L

    init {
        try {
            tts = TextToSpeech(context.applicationContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    val viLocale = Locale("vi", "VN")
                    val res = tts?.setLanguage(viLocale)
                    if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                        tts?.setLanguage(Locale.getDefault())
                    }
                    tts?.setSpeechRate(1.04f)
                    ready = true
                }
            }
        } catch (_: Exception) {
            ready = false
        }
    }

    fun speakTurn(distanceMeters: Int, instructionVi: String, muted: Boolean) {
        if (muted || !ready || instructionVi.isBlank()) return
        val distPrefix = when {
            distanceMeters <= 25 -> ""
            distanceMeters < 1000 -> "Còn ${(distanceMeters / 10) * 10} mét, "
            else -> "Còn ${InAppRoutingEngine.formatDistanceVi(distanceMeters)}, "
        }
        val sentence = "$distPrefix$instructionVi"
        val now = System.currentTimeMillis()
        if (sentence == lastSpokenText && (now - lastSpokenAtMs) < 12_000L) return
        lastSpokenText = sentence
        lastSpokenAtMs = now
        try {
            tts?.speak(sentence, TextToSpeech.QUEUE_FLUSH, null, "bandnav_turn")
        } catch (_: Exception) {
            // Non-fatal on devices without TTS engine
        }
    }

    fun stopSpeaking() {
        try {
            tts?.stop()
        } catch (_: Exception) {
            // Non-fatal
        }
    }
}
