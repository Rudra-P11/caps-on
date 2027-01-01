package com.capson.app

import com.capson.app.media.MediaSubtitleSync
import com.capson.app.nativebridge.AsrWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class MediaSubtitleSyncTest {

    @Test
    fun findsSyncedSubtitleCueWithAndWithoutOffset() {
        val words = listOf(
            AsrWord("Welcome", 1.0f, 1.5f, join = false),
            AsrWord("back.", 1.55f, 2.0f, join = false),
            AsrWord("Watch", 5.0f, 5.4f, join = false),
            AsrWord("this!", 5.45f, 6.0f, join = false)
        )
        val cues = MediaSubtitleSync.buildPlaybackCues(words)
        assertEquals(2, cues.size)

        val cue1 = MediaSubtitleSync.findActiveCue(cues, positionMs = 1_600L)
        assertNotNull(cue1)
        assertEquals("Welcome back.", cue1?.text)

        val silentGap = MediaSubtitleSync.findActiveCue(cues, positionMs = 3_500L)
        assertNull(silentGap)

        val cue2 = MediaSubtitleSync.findActiveCue(cues, positionMs = 5_600L)
        assertNotNull(cue2)
        assertEquals("Watch this!", cue2?.text)

        // +1.0s offset delays subtitles by 1s (audio at 2.6s shows cue ending at 2.0s)
        val offsetHit = MediaSubtitleSync.findActiveCue(cues, positionMs = 2_600L, offsetMs = 1_000L)
        assertEquals("Welcome back.", offsetHit?.text)
    }

    @Test
    fun formatsShortAndFeatureFilmClocks() {
        assertEquals("00:05", MediaSubtitleSync.formatDurationClock(5_200L))
        assertEquals("14:32", MediaSubtitleSync.formatDurationClock((14 * 60 + 32) * 1000L))
        assertEquals("2:05:09", MediaSubtitleSync.formatDurationClock((2 * 3600 + 5 * 60 + 9) * 1000L))
    }
}
