package com.capson.app.media

import android.media.AudioFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class MediaAudioDecoderTest {

    @Test
    fun downmixesSixChannel16BitPcmAndResamples48kTo16kCleanly() {
        val sampleRate = 48_000
        val channels = 6 // 5.1 surround sound
        val totalFrames = 4_800 // 100 ms
        val buf = ByteBuffer.allocate(totalFrames * channels * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (f in 0 until totalFrames) {
            // Alternate center/front positive and rear low level -> known average amplitude
            for (c in 0 until channels) {
                val sampleShort = if (c == 0) 16384 else 0 // average = 16384/6 / 32768 = 1/12 = ~0.0833f
                buf.putShort(sampleShort.toShort())
            }
        }
        val resampler = MultiChannelPcmResampler16k(sampleRate, channels, AudioFormat.ENCODING_PCM_16BIT)
        val out16k = resampler.processBytes(buf.array())
        assertEquals(1_600, out16k.size)
        val expected = 1f / 12f
        for (s in out16k) {
            assertEquals(expected, s, 0.002f)
        }
    }

    @Test
    fun handlesFloat32PcmAt44100HzTo16kHz() {
        val sampleRate = 44_100
        val channels = 2
        val totalFrames = 4_410 // 100 ms
        val buf = ByteBuffer.allocate(totalFrames * channels * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (f in 0 until totalFrames) {
            buf.putFloat(0.5f)
            buf.putFloat(-0.1f) // mono = +0.2f
        }
        val resampler = MultiChannelPcmResampler16k(sampleRate, channels, AudioFormat.ENCODING_PCM_FLOAT)
        val out16k = resampler.processBytes(buf.array())
        assertTrue(out16k.size in 1580..1620)
        for (s in out16k) {
            assertEquals(0.2f, s, 0.01f)
        }
    }

    @Test
    fun codecNamingAndFilenameHelpersWork() {
        assertEquals("AAC", MultiChannelPcmResampler16k.friendlyCodecName("audio/mp4a-latm"))
        assertEquals("Dolby E-AC-3", MultiChannelPcmResampler16k.friendlyCodecName("audio/eac3"))
        assertEquals("DTS", MultiChannelPcmResampler16k.friendlyCodecName("audio/vnd.dts"))
        assertEquals("Inception (2010) 1080p", MultiChannelPcmResampler16k.stripExtension("Inception (2010) 1080p.mkv"))
    }
}
