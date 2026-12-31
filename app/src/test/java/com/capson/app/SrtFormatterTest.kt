package com.capson.app

import com.capson.app.history.SrtFormatter
import com.capson.app.nativebridge.AsrWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SrtFormatterTest {
    @Test
    fun formatsSrtTimestampsAccuratelyOverOneHour() {
        assertEquals("00:00:00,000", SrtFormatter.formatTimestamp(0f))
        assertEquals("00:00:01,250", SrtFormatter.formatTimestamp(1.25f))
        assertEquals("01:02:03,090", SrtFormatter.formatTimestamp(3723.09f))
    }

    @Test
    fun buildsCuesFromRecognitionWordTimestampsAndSplitsOnPausesAndSentences() {
        val words = listOf(
            AsrWord("Hello", 0.10f, 0.45f, join = false),
            AsrWord("world.", 0.50f, 0.90f, join = false),
            AsrWord("Second", 1.10f, 1.40f, join = false),
            AsrWord("line", 2.50f, 2.85f, join = false), // 1.1s pause after "Second" forces cue break
            AsrWord("continues", 2.90f, 3.30f, join = false),
            AsrWord("!", 3.31f, 3.35f, join = true)
        )
        val cues = SrtFormatter.buildCues(words)
        assertEquals(3, cues.size)

        assertEquals(1, cues[0].index)
        assertEquals("Hello world.", cues[0].text)
        assertEquals(0.10f, cues[0].startSec, 0.001f)
        assertEquals(0.90f, cues[0].endSec, 0.001f)

        assertEquals(2, cues[1].index)
        assertEquals("Second", cues[1].text)
        assertEquals(1.10f, cues[1].startSec, 0.001f)

        assertEquals(3, cues[2].index)
        assertEquals("line continues!", cues[2].text)

        val srt = SrtFormatter.formatSrt(words)
        assertTrue(srt.contains("00:00:00,100 --> 00:00:00,900"))
        assertTrue(srt.contains("line continues!"))
    }

    @Test
    fun emptyWordListProducesNoEstimatedSrt() {
        assertTrue(SrtFormatter.buildCues(emptyList()).isEmpty())
        assertEquals("", SrtFormatter.formatSrt(emptyList()))
    }
}
