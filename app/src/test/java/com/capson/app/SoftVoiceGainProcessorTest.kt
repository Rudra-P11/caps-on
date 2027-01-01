package com.capson.app

import com.capson.app.audio.SoftVoiceGainProcessor
import com.capson.app.audio.VoiceSensitivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

class SoftVoiceGainProcessorTest {

    @Test
    fun standardModeLeavesSamplesUntouched() {
        val processor = SoftVoiceGainProcessor()
        val input = FloatArray(640) { 0.02f }
        val output = processor.processChunked(input, VoiceSensitivity.STANDARD)
        assertSame(input, output)
    }

    @Test
    fun digitalZeroSilenceIsNeverAmplified() {
        val processor = SoftVoiceGainProcessor()
        val silence = FloatArray(640) { 0f }
        val output = processor.processChunked(silence, VoiceSensitivity.WHISPER_BOOST)
        for (s in output) {
            assertEquals(0f, s, 0f)
        }
    }

    @Test
    fun quietVoiceLiftsCleanlyWithoutClippingLoudPeaks() {
        val processor = SoftVoiceGainProcessor()
        val quiet = FloatArray(640) { if (it % 2 == 0) 0.015f else -0.015f }
        var outQuiet = quiet
        repeat(6) {
            outQuiet = processor.processChunked(quiet, VoiceSensitivity.SENSITIVE)
        }
        val quietRms = sqrt(outQuiet.map { it * it }.average().toFloat())
        assertTrue("Expected boosted RMS > 0.04, got $quietRms", quietRms > 0.04f)

        // Sudden loud peak right after soft speech soft-limits cleanly below 1.0f.
        val loudSpike = FloatArray(640) { 0.65f }
        val outLoud = processor.processChunked(loudSpike, VoiceSensitivity.SENSITIVE)
        for (s in outLoud) {
            assertTrue("Expected sample within [-0.99, 0.99], got $s", abs(s) <= 0.99f)
        }
    }
}
