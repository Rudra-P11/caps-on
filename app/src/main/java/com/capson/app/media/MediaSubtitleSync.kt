package com.capson.app.media

import com.capson.app.history.SrtCue
import com.capson.app.history.SrtFormatter
import com.capson.app.nativebridge.AsrWord

/**
 * Subtitle cue building and binary-search playback synchronization utilities for local media files.
 */
object MediaSubtitleSync {

    fun buildPlaybackCues(words: List<AsrWord>): List<SrtCue> =
        SrtFormatter.buildCues(
            words = words,
            maxCharsPerCue = 76,
            maxDurationSec = 5.5f,
            pauseGapSec = 0.75f
        )

    /**
     * Finds the active cue at [positionMs] (with optional user sync [offsetMs]) via binary search.
     * Returns null when the timeline position falls outside any cue's interval.
     */
    fun findActiveCue(
        cues: List<SrtCue>,
        positionMs: Long,
        offsetMs: Long = 0L
    ): SrtCue? {
        if (cues.isEmpty()) return null
        val targetSec = ((positionMs - offsetMs).coerceAtLeast(0L)) / 1000f
        var lo = 0
        var hi = cues.lastIndex
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            val cue = cues[mid]
            when {
                targetSec < cue.startSec -> hi = mid - 1
                targetSec > cue.endSec + 0.12f -> lo = mid + 1
                else -> return cue
            }
        }
        return null
    }

    fun formatDurationClock(durationMs: Long): String {
        val totalSec = (durationMs.coerceAtLeast(0L) / 1000L)
        val hrs = totalSec / 3600L
        val mins = (totalSec % 3600L) / 60L
        val secs = totalSec % 60L
        return if (hrs > 0L) {
            "%d:%02d:%02d".format(hrs, mins, secs)
        } else {
            "%02d:%02d".format(mins, secs)
        }
    }
}
