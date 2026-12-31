package com.capson.app.history

import com.capson.app.audio.CaptionWordFormatter
import com.capson.app.nativebridge.AsrWord
import java.util.Locale
import kotlin.math.roundToLong

data class SrtCue(
    val index: Int,
    val startSec: Float,
    val endSec: Float,
    val text: String
)

/**
 * Formats TinyASR recognized words with their real word-level timestamps into SubRip (.srt) cues.
 */
object SrtFormatter {
    fun buildCues(
        words: List<AsrWord>,
        maxCharsPerCue: Int = 72,
        maxDurationSec: Float = 5.0f,
        pauseGapSec: Float = 0.85f
    ): List<SrtCue> {
        if (words.isEmpty()) return emptyList()

        val cues = ArrayList<SrtCue>()
        val currentWords = ArrayList<AsrWord>()
        var currentLength = 0
        var prevEndSec = 0f

        fun flushCue() {
            if (currentWords.isEmpty()) return
            val formatted = CaptionWordFormatter.formatWords(currentWords).trim()
            if (formatted.isEmpty()) {
                currentWords.clear()
                currentLength = 0
                return
            }
            val rawStart = currentWords.first().startSec.coerceAtLeast(prevEndSec)
            val rawEnd = currentWords.last().endSec.coerceAtLeast(rawStart + 0.12f)
            cues.add(
                SrtCue(
                    index = cues.size + 1,
                    startSec = rawStart,
                    endSec = rawEnd,
                    text = formatted
                )
            )
            prevEndSec = rawEnd
            currentWords.clear()
            currentLength = 0
        }

        for (w in words) {
            if (w.text.isBlank()) {
                if (w.text.contains('\n') && currentWords.isNotEmpty()) {
                    flushCue()
                }
                continue
            }

            if (currentWords.isNotEmpty()) {
                val cueStart = currentWords.first().startSec.coerceAtLeast(prevEndSec)
                val lastWord = currentWords.last()
                val gap = w.startSec - lastWord.endSec
                val spanDuration = w.endSec - cueStart
                val addedLen = w.text.length + if (w.join) 0 else 1
                val endedSentence = endsSentence(lastWord.text)

                if (endedSentence ||
                    gap >= pauseGapSec ||
                    spanDuration > maxDurationSec ||
                    currentLength + addedLen > maxCharsPerCue
                ) {
                    flushCue()
                }
            }

            currentWords.add(w)
            currentLength += w.text.length + if (currentLength == 0 || w.join) 0 else 1

            if (w.text.endsWith('\n')) {
                flushCue()
            }
        }
        flushCue()
        return cues
    }

    fun formatSrt(words: List<AsrWord>): String {
        val cues = buildCues(words)
        if (cues.isEmpty()) return ""
        val sb = StringBuilder()
        for (cue in cues) {
            if (sb.isNotEmpty()) sb.append("\n")
            sb.append(cue.index).append('\n')
            sb.append(formatTimestamp(cue.startSec))
                .append(" --> ")
                .append(formatTimestamp(cue.endSec))
                .append('\n')
            sb.append(cue.text).append('\n')
        }
        return sb.toString()
    }

    fun formatTimestamp(seconds: Float): String {
        val totalMs = if (seconds.isFinite() && seconds > 0f) {
            (seconds.toDouble() * 1000.0).roundToLong()
        } else {
            0L
        }
        val hours = totalMs / 3_600_000L
        val remAfterHours = totalMs % 3_600_000L
        val minutes = remAfterHours / 60_000L
        val remAfterMinutes = remAfterHours % 60_000L
        val secs = remAfterMinutes / 1_000L
        val millis = remAfterMinutes % 1_000L
        return String.format(Locale.US, "%02d:%02d:%02d,%03d", hours, minutes, secs, millis)
    }

    private fun endsSentence(tokenText: String): Boolean {
        val t = tokenText.trimEnd()
        if (t.isEmpty()) return false
        val last = t.last()
        return last == '.' || last == '?' || last == '!' || last == '…' ||
            last == '।' || last == '។' || last == '。'
    }
}
