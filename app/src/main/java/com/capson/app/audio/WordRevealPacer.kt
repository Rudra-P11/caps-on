package com.capson.app.audio

/**
 * Progressive word-by-word reveal state machine for live captions.
 *
 * When TinyASR emits multiple words in a single re-decode or commit event, this pacer releases
 * newly added words sequentially on a short cadence while updating any in-place corrections
 * immediately, keeping visual display aligned with human reading speed without drifting behind.
 */
class WordRevealPacer {

    enum class Bucket {
        COMMITTED,
        PARTIAL_OPEN,
        PARTIAL_TAIL
    }

    data class Token(
        val text: String,
        val bucket: Bucket
    )

    data class RenderedSegments(
        val committedTailText: String,
        val partialOpenText: String,
        val partialTailText: String
    )

    private var targetTokens: List<Token> = emptyList()
    private var visibleCount: Int = 0

    @Synchronized
    fun submit(
        committedTail: String,
        partialOpen: String,
        partialTail: String,
        immediate: Boolean
    ): RenderedSegments {
        val nextTokens = buildTokenList(committedTail, partialOpen, partialTail)
        val prevTokens = targetTokens
        val prevDisplayed = visibleCount.coerceIn(0, prevTokens.size)

        targetTokens = nextTokens

        if (immediate || nextTokens.isEmpty()) {
            visibleCount = nextTokens.size
            return buildSegments(nextTokens, visibleCount)
        }

        // Ignore provisional->committed transitions when computing common prefix so already-shown
        // words remain visible instead of re-hiding when finalized.
        val limit = minOf(prevDisplayed, nextTokens.size)
        var commonPrefix = 0
        while (commonPrefix < limit && prevTokens[commonPrefix].text == nextTokens[commonPrefix].text) {
            commonPrefix++
        }

        visibleCount = when {
            nextTokens.size <= prevDisplayed -> nextTokens.size
            prevDisplayed == 0 -> 1.coerceAtMost(nextTokens.size)
            else -> {
                // Keep at least the previously visible cursor (+1 new word) so revisions never jump backward.
                val anchor = maxOf(commonPrefix, prevDisplayed)
                (anchor + 1).coerceAtMost(nextTokens.size)
            }
        }

        return buildSegments(nextTokens, visibleCount)
    }

    @Synchronized
    fun hasPendingWords(): Boolean = visibleCount < targetTokens.size

    @Synchronized
    fun pendingWordCount(): Int = (targetTokens.size - visibleCount).coerceAtLeast(0)

    /**
     * Advances 1 or more queued words depending on backlog depth and returns the recommended
     * delay in milliseconds before the next tick (or null when caught up).
     */
    @Synchronized
    fun step(): Pair<RenderedSegments, Long?> {
        val remaining = (targetTokens.size - visibleCount).coerceAtLeast(0)
        if (remaining <= 0) {
            return buildSegments(targetTokens, visibleCount) to null
        }

        val stepWords = when {
            remaining > 10 -> remaining - 5
            remaining > 6 -> 2
            else -> 1
        }
        visibleCount = (visibleCount + stepWords).coerceAtMost(targetTokens.size)
        val afterRemaining = targetTokens.size - visibleCount
        val nextDelayMs = if (afterRemaining <= 0) {
            null
        } else {
            (220L / afterRemaining).coerceIn(32L, 60L)
        }
        return buildSegments(targetTokens, visibleCount) to nextDelayMs
    }

    @Synchronized
    fun recommendedNextDelayMs(): Long {
        val remaining = (targetTokens.size - visibleCount).coerceAtLeast(0)
        return if (remaining <= 0) 60L else (220L / remaining).coerceIn(32L, 60L)
    }

    @Synchronized
    fun clear(): RenderedSegments {
        targetTokens = emptyList()
        visibleCount = 0
        return RenderedSegments("", "", "")
    }

    private fun buildTokenList(
        committedTail: String,
        partialOpen: String,
        partialTail: String
    ): List<Token> {
        val list = ArrayList<Token>()
        appendTokens(list, committedTail, Bucket.COMMITTED)
        appendTokens(list, partialOpen, Bucket.PARTIAL_OPEN)
        appendTokens(list, partialTail, Bucket.PARTIAL_TAIL)
        return list
    }

    private fun appendTokens(out: MutableList<Token>, raw: String, bucket: Bucket) {
        if (raw.isBlank()) return
        var i = 0
        val len = raw.length
        while (i < len) {
            while (i < len && raw[i].isWhitespace()) {
                i++
            }
            if (i >= len) break
            val start = i
            while (i < len && !raw[i].isWhitespace()) {
                i++
            }
            out.add(Token(raw.substring(start, i), bucket))
        }
    }

    private fun buildSegments(tokens: List<Token>, count: Int): RenderedSegments {
        if (count <= 0 || tokens.isEmpty()) {
            return RenderedSegments("", "", "")
        }
        val committed = StringBuilder()
        val open = StringBuilder()
        val tail = StringBuilder()
        val end = count.coerceAtMost(tokens.size)
        for (i in 0 until end) {
            val t = tokens[i]
            val targetBuilder = when (t.bucket) {
                Bucket.COMMITTED -> committed
                Bucket.PARTIAL_OPEN -> open
                Bucket.PARTIAL_TAIL -> tail
            }
            if (targetBuilder.isNotEmpty()) targetBuilder.append(' ')
            targetBuilder.append(t.text)
        }
        return RenderedSegments(
            committedTailText = committed.toString(),
            partialOpenText = open.toString(),
            partialTailText = tail.toString()
        )
    }
}
