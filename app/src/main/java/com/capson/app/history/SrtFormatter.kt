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
    private data class CueSlice(
        val cue: SrtCue,
        val words: List<AsrWord>
    )

    fun buildCues(
        words: List<AsrWord>,
        maxCharsPerCue: Int = 72,
        maxDurationSec: Float = 5.0f,
        pauseGapSec: Float = 0.85f
    ): List<SrtCue> = buildCueSlices(words, maxCharsPerCue, maxDurationSec, pauseGapSec).map { it.cue }

    fun replaceCueWords(
        words: List<AsrWord>,
        cueIndex: Int,
        newText: String,
        maxCharsPerCue: Int = 76,
        maxDurationSec: Float = 5.5f,
        pauseGapSec: Float = 0.75f
    ): List<AsrWord> {
        val slices = buildCueSlices(words, maxCharsPerCue, maxDurationSec, pauseGapSec)
        val targetPos = cueIndex - 1
        if (targetPos !in slices.indices) return words

        val rebuilt = ArrayList<AsrWord>(words.size)
        for (i in slices.indices) {
            val slice = slices[i]
            if (i == targetPos) {
                rebuilt.addAll(
                    remapTextOntoSpan(
                        spanStartSec = slice.cue.startSec,
                        spanEndSec = slice.cue.endSec,
                        newText = newText,
                        originalWords = slice.words
                    )
                )
            } else {
                rebuilt.addAll(slice.words)
            }
        }
        return rebuilt
    }

    fun remapTextOntoSpan(
        spanStartSec: Float,
        spanEndSec: Float,
        newText: String,
        originalWords: List<AsrWord> = emptyList()
    ): List<AsrWord> {
        val tokens = newText.trim()
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }
        if (tokens.isEmpty()) return emptyList()

        val safeStart = spanStartSec.coerceAtLeast(0f)
        val safeEnd = spanEndSec.coerceAtLeast(safeStart + 0.12f)
        if (tokens.size == originalWords.size) {
            return tokens.mapIndexed { idx, tok ->
                val orig = originalWords[idx]
                AsrWord(
                    text = tok,
                    startSec = orig.startSec.coerceAtLeast(0f),
                    endSec = orig.endSec.coerceAtLeast(orig.startSec),
                    join = false
                )
            }
        }

        val step = (safeEnd - safeStart) / tokens.size.toFloat()
        return tokens.mapIndexed { idx, tok ->
            val wStart = safeStart + step * idx
            val wEnd = (safeStart + step * (idx + 1)).coerceAtLeast(wStart + 0.02f)
            AsrWord(
                text = tok,
                startSec = wStart,
                endSec = wEnd,
                join = false
            )
        }
    }

    private fun buildCueSlices(
        words: List<AsrWord>,
        maxCharsPerCue: Int,
        maxDurationSec: Float,
        pauseGapSec: Float
    ): List<CueSlice> {
        if (words.isEmpty()) return emptyList()

        val slices = ArrayList<CueSlice>()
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
            val cue = SrtCue(
                index = slices.size + 1,
                startSec = rawStart,
                endSec = rawEnd,
                text = formatted
            )
            slices.add(CueSlice(cue = cue, words = currentWords.toList()))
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
        return slices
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
