package com.capson.app

import com.capson.app.history.SrtFormatter
import com.capson.app.media.MediaSubtitleSync
import com.capson.app.nativebridge.AsrWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptAndCueEditTest {

    @Test
    fun `remapTextOntoSpan preserves exact timings when word count matches`() {
        val original = listOf(
            AsrWord("Helo", 1.0f, 1.3f, false),
            AsrWord("wrld", 1.35f, 1.8f, false)
        )

        val edited = SrtFormatter.remapTextOntoSpan(
            spanStartSec = 1.0f,
            spanEndSec = 1.8f,
            newText = "Hello world",
            originalWords = original
        )

        assertEquals(2, edited.size)
        assertEquals("Hello", edited[0].text)
        assertEquals(1.0f, edited[0].startSec, 0.001f)
        assertEquals(1.3f, edited[0].endSec, 0.001f)
        assertEquals("world", edited[1].text)
        assertEquals(1.35f, edited[1].startSec, 0.001f)
        assertEquals(1.8f, edited[1].endSec, 0.001f)
    }

    @Test
    fun `replaceCueWords updates only target cue while preserving surrounding cues`() {
        val words = listOf(
            AsrWord("First", 0.5f, 0.9f, false),
            AsrWord("line.", 0.95f, 1.4f, false),
            AsrWord("Secnd", 3.0f, 3.4f, false),
            AsrWord("cue", 3.45f, 3.9f, false),
            AsrWord("text.", 3.95f, 4.3f, false)
        )
        val initialCues = MediaSubtitleSync.buildPlaybackCues(words)
        assertEquals(2, initialCues.size)

        val updatedWords = SrtFormatter.replaceCueWords(
            words = words,
            cueIndex = 2,
            newText = "Second corrected subtitle line."
        )
        val updatedCues = MediaSubtitleSync.buildPlaybackCues(updatedWords)

        assertEquals(2, updatedCues.size)
        assertEquals("First line.", updatedCues[0].text)
        assertEquals(0.5f, updatedCues[0].startSec, 0.01f)
        assertEquals("Second corrected subtitle line.", updatedCues[1].text)
        assertTrue(updatedCues[1].startSec >= 2.95f)
        assertTrue(updatedCues[1].endSec <= 4.35f)
    }
}
