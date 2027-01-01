package com.capson.app.media

import android.media.AudioFormat
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.floor

/**
 * Multi-channel (1..8 channels) and multi-encoding (PCM 8-bit, 16-bit, float32) audio normalizer
 * and linear/3:1 resampler converting decoded media buffers to 16 kHz mono float32 in [-1.0, 1.0].
 */
class MultiChannelPcmResampler16k(
    initialSampleRateHz: Int,
    initialChannels: Int,
    initialPcmEncoding: Int = AudioFormat.ENCODING_PCM_16BIT
) {
    private var sampleRateHz = initialSampleRateHz.coerceAtLeast(8_000)
    private var channels = initialChannels.coerceAtLeast(1)
    private var pcmEncoding = initialPcmEncoding

    private var carry48kCount = 0
    private var carry48kS0 = 0f
    private var carry48kS1 = 0f

    private var fracPos = 0.0
    private var prevSample = 0f
    private var hasPrevSample = false
    private var step = sampleRateHz.toDouble() / TARGET_SAMPLE_RATE_HZ.toDouble()

    fun updateFormat(newSampleRateHz: Int, newChannels: Int, newPcmEncoding: Int) {
        val rate = newSampleRateHz.coerceAtLeast(8_000)
        val ch = newChannels.coerceAtLeast(1)
        if (rate != sampleRateHz || ch != channels || newPcmEncoding != pcmEncoding) {
            sampleRateHz = rate
            channels = ch
            pcmEncoding = newPcmEncoding
            step = rate.toDouble() / TARGET_SAMPLE_RATE_HZ.toDouble()
            resetResamplerState()
        }
    }

    fun resetResamplerState() {
        carry48kCount = 0
        carry48kS0 = 0f
        carry48kS1 = 0f
        fracPos = 0.0
        prevSample = 0f
        hasPrevSample = false
    }

    fun processBytes(bytes: ByteArray, length: Int = bytes.size): FloatArray {
        if (length <= 0) return FloatArray(0)
        val mono = decodeBytesToMono(bytes, length, channels, pcmEncoding)
        if (mono.isEmpty()) return FloatArray(0)
        return resampleMonoTo16k(mono)
    }

    fun resampleMonoTo16k(mono: FloatArray): FloatArray {
        if (mono.isEmpty()) return FloatArray(0)
        return when (sampleRateHz) {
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

        while (fracPos < mono.size - 1.0) {
            val baseIdx = floor(fracPos).toInt()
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

        fun decodeBytesToMono(
            bytes: ByteArray,
            length: Int,
            channels: Int,
            pcmEncoding: Int
        ): FloatArray {
            val ch = channels.coerceAtLeast(1)
            val bytesPerSample = when (pcmEncoding) {
                AudioFormat.ENCODING_PCM_FLOAT -> 4
                AudioFormat.ENCODING_PCM_8BIT -> 1
                else -> 2
            }
            val bytesPerFrame = ch * bytesPerSample
            val frameCount = length / bytesPerFrame
            if (frameCount <= 0) return FloatArray(0)

            val mono = FloatArray(frameCount)
            val buf = ByteBuffer.wrap(bytes, 0, frameCount * bytesPerFrame)
                .order(ByteOrder.LITTLE_ENDIAN)

            when (pcmEncoding) {
                AudioFormat.ENCODING_PCM_FLOAT -> {
                    val fb = buf.asFloatBuffer()
                    for (f in 0 until frameCount) {
                        var sum = 0f
                        for (c in 0 until ch) {
                            sum += fb.get().coerceIn(-1f, 1f)
                        }
                        mono[f] = (sum / ch).coerceIn(-1f, 1f)
                    }
                }
                AudioFormat.ENCODING_PCM_8BIT -> {
                    for (f in 0 until frameCount) {
                        var sum = 0f
                        for (c in 0 until ch) {
                            val unsigned = buf.get().toInt() and 0xFF
                            sum += (unsigned - 128) / 128f
                        }
                        mono[f] = (sum / ch).coerceIn(-1f, 1f)
                    }
                }
                else -> {
                    val sb = buf.asShortBuffer()
                    for (f in 0 until frameCount) {
                        var sum = 0f
                        for (c in 0 until ch) {
                            sum += sb.get() / 32768f
                        }
                        mono[f] = (sum / ch).coerceIn(-1f, 1f)
                    }
                }
            }
            return mono
        }

        fun friendlyCodecName(mime: String): String {
            return when (mime.lowercase()) {
                "audio/mp4a-latm" -> "AAC"
                "audio/mpeg" -> "MP3"
                "audio/opus" -> "Opus"
                "audio/vorbis" -> "Vorbis"
                "audio/flac" -> "FLAC"
                "audio/raw" -> "PCM"
                "audio/ac3" -> "Dolby AC-3"
                "audio/eac3", "audio/eac3-joc" -> "Dolby E-AC-3"
                "audio/vnd.dts", "audio/vnd.dts.hd" -> "DTS"
                "audio/true-hd" -> "Dolby TrueHD"
                "audio/3gpp", "audio/amr-wb" -> "AMR"
                else -> mime.substringAfter("audio/").uppercase()
            }
        }

        fun stripExtension(fileName: String): String {
            val dot = fileName.lastIndexOf('.')
            return if (dot > 0) fileName.substring(0, dot) else fileName
        }
    }
}
