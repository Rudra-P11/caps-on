package com.capson.app.audio

import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.math.tanh

enum class VoiceSensitivity(
    val label: String,
    val subtitle: String,
    val maxGain: Float,
    val targetRms: Float,
    val gateRms: Float
) {
    STANDARD(
        label = "Standard",
        subtitle = "Unmodified audio amplitude (best for normal or loud dialogue)",
        maxGain = 1.0f,
        targetRms = 0.085f,
        gateRms = 0.005f
    ),
    SENSITIVE(
        label = "Sensitive",
        subtitle = "Gently boosts low voices up to 3.2x so Silero VAD captures soft speech (Recommended)",
        maxGain = 3.2f,
        targetRms = 0.095f,
        gateRms = 0.0018f
    ),
    WHISPER_BOOST(
        label = "Whisper Boost",
        subtitle = "High gain up to 6x for very quiet whispers and faint audio",
        maxGain = 6.0f,
        targetRms = 0.115f,
        gateRms = 0.0008f
    )
}

/**
 * Stateful low-voice automatic gain control + soft limiter for 16 kHz mono float32 PCM.
 * Leaves dead digital zeros / silence untouched (preserving DRM-blocked silence detection)
 * while smoothly lifting soft speech toward healthy Silero VAD & Zipformer feature levels.
 */
class SoftVoiceGainProcessor {
    private var currentGain = 1.0f

    fun reset() {
        currentGain = 1.0f
    }

    fun processChunked(
        samples16k: FloatArray,
        sensitivity: VoiceSensitivity,
        subWindowSamples: Int = SUB_WINDOW_SAMPLES
    ): FloatArray {
        if (samples16k.isEmpty() || sensitivity == VoiceSensitivity.STANDARD || sensitivity.maxGain <= 1.01f) {
            currentGain = 1.0f
            return samples16k
        }
        if (samples16k.size <= subWindowSamples) {
            return processWindow(samples16k, sensitivity)
        }
        val out = FloatArray(samples16k.size)
        var offset = 0
        while (offset < samples16k.size) {
            val end = (offset + subWindowSamples).coerceAtMost(samples16k.size)
            val slice = samples16k.copyOfRange(offset, end)
            val processed = processWindow(slice, sensitivity)
            System.arraycopy(processed, 0, out, offset, processed.size)
            offset = end
        }
        return out
    }

    private fun processWindow(samples: FloatArray, sensitivity: VoiceSensitivity): FloatArray {
        var sumSq = 0.0
        var peak = 0f
        for (s in samples) {
            val a = abs(s)
            if (a > peak) peak = a
            sumSq += (s * s).toDouble()
        }
        val rms = sqrt((sumSq / samples.size).toFloat())

        val targetGain = if (rms < sensitivity.gateRms) {
            // Do not amplify digital silence or ultra-low noise floor.
            1.0f
        } else {
            val desiredForRms = (sensitivity.targetRms / rms).coerceIn(1.0f, sensitivity.maxGain)
            val peakHeadroomMax = if (peak > 0.05f) {
                (0.90f / peak).coerceAtLeast(1.0f)
            } else {
                sensitivity.maxGain
            }
            minOf(desiredForRms, peakHeadroomMax)
        }

        // Fast gain reduction on loud transients, smooth moderate climb on quiet speech.
        val alpha = if (targetGain < currentGain) 0.55f else 0.30f
        val startGain = currentGain
        val endGain = startGain + (targetGain - startGain) * alpha
        currentGain = endGain

        val out = FloatArray(samples.size)
        val n = samples.size
        val denom = (n - 1).coerceAtLeast(1).toFloat()
        for (i in 0 until n) {
            val g = startGain + (endGain - startGain) * (i / denom)
            out[i] = softLimit(samples[i] * g)
        }
        return out
    }

    private fun softLimit(x: Float): Float {
        val ax = abs(x)
        if (ax <= KNEE_START) return x
        val excess = ax - KNEE_START
        val compressed = KNEE_START + KNEE_SPAN * tanh(excess / KNEE_SPAN)
        return if (x >= 0f) compressed else -compressed
    }

    companion object {
        private const val SUB_WINDOW_SAMPLES = 640 // 40 ms at 16 kHz
        private const val KNEE_START = 0.85f
        private const val KNEE_SPAN = 0.13f // compresses softly into [-0.98, 0.98]
    }
}
