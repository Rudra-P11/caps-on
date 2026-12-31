package com.capson.app.audio

/**
 * Stateful PCM-16 mono/stereo -> 16 kHz mono float32 [-1.0, 1.0] resampler.
 * Uses a fast 3:1 low-pass decimation path for 48 kHz (native Android playback rate)
 * and stateful linear interpolation for 44.1 kHz or other input rates.
 */
class AudioResampler16k(
    private val inputSampleRateHz: Int,
    private val inputChannels: Int
) {
    init {
        require(inputSampleRateHz > 0) { "Sample rate must be positive" }
        require(inputChannels == 1 || inputChannels == 2) { "Only mono or stereo input is supported" }
    }

    private var carry48kCount = 0
    private var carry48kS0 = 0f
    private var carry48kS1 = 0f

    private var fracPos = 0.0
    private var prevSample = 0f
    private var hasPrevSample = false
    private val step = inputSampleRateHz.toDouble() / TARGET_SAMPLE_RATE_HZ.toDouble()

    fun reset() {
        carry48kCount = 0
        carry48kS0 = 0f
        carry48kS1 = 0f
        fracPos = 0.0
        prevSample = 0f
        hasPrevSample = false
    }

    fun processPcm16(pcm: ShortArray, shortCount: Int = pcm.size): FloatArray {
        if (shortCount <= 0) return FloatArray(0)
        val frameCount = shortCount / inputChannels
        if (frameCount <= 0) return FloatArray(0)

        val mono = FloatArray(frameCount)
        if (inputChannels == 1) {
            for (i in 0 until frameCount) {
                mono[i] = pcm[i] / 32768f
            }
        } else {
            var idx = 0
            for (i in 0 until frameCount) {
                val left = pcm[idx] / 32768f
                val right = pcm[idx + 1] / 32768f
                mono[i] = (left + right) * 0.5f
                idx += 2
            }
        }

        return when (inputSampleRateHz) {
            TARGET_SAMPLE_RATE_HZ -> mono
            48_000 -> downsample48kTo16k(mono)
            else -> resampleGeneral(mono)
        }
    }

    private fun downsample48kTo16k(mono: FloatArray): FloatArray {
        val total = carry48kCount + mono.size
        val outCount = total / 3
        val out = FloatArray(outCount)
        var outIdx = 0
        var i = 0

        if (carry48kCount == 1 && mono.size >= 2) {
            out[outIdx++] = (carry48kS0 + mono[0] + mono[1]) / 3f
            carry48kCount = 0
            i = 2
        } else if (carry48kCount == 2 && mono.isNotEmpty()) {
            out[outIdx++] = (carry48kS0 + carry48kS1 + mono[0]) / 3f
            carry48kCount = 0
            i = 1
        }

        while (i + 2 < mono.size) {
            out[outIdx++] = (mono[i] + mono[i + 1] + mono[i + 2]) / 3f
            i += 3
        }

        val remaining = mono.size - i
        if (remaining == 1) {
            if (carry48kCount == 0) {
                carry48kS0 = mono[i]
                carry48kCount = 1
            } else {
                carry48kS1 = mono[i]
                carry48kCount = 2
            }
        } else if (remaining == 2) {
            carry48kS0 = mono[i]
            carry48kS1 = mono[i + 1]
            carry48kCount = 2
        }

        return if (outIdx == out.size) out else out.copyOf(outIdx)
    }

    private fun resampleGeneral(mono: FloatArray): FloatArray {
        if (!hasPrevSample) {
            prevSample = mono[0]
            hasPrevSample = true
        }
        val estimatedOut = ((mono.size + 2) / step).toInt() + 4
        val out = FloatArray(estimatedOut)
        var outIdx = 0

        // Sample index 0 corresponds to the start of `mono`; `-1` is `prevSample`.
        while (fracPos < mono.size - 1.0) {
            val baseIdx = kotlin.math.floor(fracPos).toInt()
            val frac = (fracPos - baseIdx).toFloat()
            val s0 = if (baseIdx < 0) prevSample else mono[baseIdx]
            val s1 = if (baseIdx + 1 < 0) prevSample else mono[baseIdx + 1]
            if (outIdx == out.size) break
            out[outIdx++] = s0 + (s1 - s0) * frac
            fracPos += step
        }

        fracPos -= mono.size.toDouble()
        prevSample = mono[mono.size - 1]
        return out.copyOf(outIdx)
    }

    companion object {
        const val TARGET_SAMPLE_RATE_HZ = 16_000
    }
}
