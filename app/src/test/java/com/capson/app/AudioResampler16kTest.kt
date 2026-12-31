package com.capson.app

import com.capson.app.audio.AudioResampler16k
import com.capson.app.audio.AudioRingBuffer16k
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.abs

class AudioResampler16kTest {
    @Test
    fun downsamples48kStereoTo16kMonoAcrossChunks() {
        val resampler = AudioResampler16k(inputSampleRateHz = 48_000, inputChannels = 2)
        // 48 stereo frames (96 shorts) with constant amplitude -> 16 mono samples at 16 kHz
        val chunk1 = ShortArray(96) { 16_384 }
        val out1 = resampler.processPcm16(chunk1)
        assertEquals(16, out1.size)
        assertEquals(0.5f, out1[0], 0.001f)

        // Split 3-sample boundary across two calls (4 frames + 2 frames = 6 frames = 2 output samples)
        val partA = ShortArray(8) { 8_192 }
        val partB = ShortArray(4) { 8_192 }
        val outA = resampler.processPcm16(partA)
        val outB = resampler.processPcm16(partB)
        assertEquals(1, outA.size)
        assertEquals(1, outB.size)
        assertEquals(0.25f, outB[0], 0.001f)
    }

    @Test
    fun downsamples44100MonoNearExpectedCount() {
        val resampler = AudioResampler16k(inputSampleRateHz = 44_100, inputChannels = 1)
        val oneSecond = ShortArray(44_100) { 10_000 }
        val out = resampler.processPcm16(oneSecond)
        // Expect ~16,000 samples (within a couple samples due to boundary interpolation)
        assertEquals(true, abs(out.size - 16_000) <= 3)
        assertEquals(10_000f / 32_768f, out[out.size / 2], 0.001f)
    }

    @Test
    fun ringBufferKeepsMostRecentSamplesInOrder() {
        val ring = AudioRingBuffer16k(capacitySeconds = 1, sampleRateHz = 4)
        ring.append(floatArrayOf(1f, 2f, 3f))
        ring.append(floatArrayOf(4f, 5f, 6f))
        val snap = ring.snapshot()
        assertEquals(4, snap.size)
        assertEquals(listOf(3f, 4f, 5f, 6f), snap.toList())
    }
}
