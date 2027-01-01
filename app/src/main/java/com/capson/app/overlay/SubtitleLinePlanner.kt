package com.capson.app.overlay

/**
 * Pure Kotlin subtitle line wrapping & flow window planner.
 * Guarantees deterministic visible line selection without unexpected TextView overflow clipping.
 */
object SubtitleLinePlanner {

    data class LineWindowResult<T>(
        val visibleLines: List<T>,
        val totalLines: Int,
        val pageIndex: Int
    )

    fun wrapTextLines(
        text: String,
        maxWidthPx: Float,
        measureWidth: (String) -> Float,
        safetyRatio: Float = 0.92f
    ): List<String> {
        if (text.isBlank()) return emptyList()
        val safeWidth = (maxWidthPx * safetyRatio.coerceIn(0.6f, 1.0f)).coerceAtLeast(24f)
        val out = ArrayList<String>()

        for (rawParagraph in text.split('\n')) {
            val words = rawParagraph.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (words.isEmpty()) continue
            var currentLine = StringBuilder(words[0])
            for (i in 1 until words.size) {
                val candidate = "$currentLine ${words[i]}"
                if (measureWidth(candidate) <= safeWidth) {
                    currentLine.append(' ').append(words[i])
                } else {
                    out.add(currentLine.toString())
                    currentLine = StringBuilder(words[i])
                }
            }
            if (currentLine.isNotEmpty()) {
                out.add(currentLine.toString())
            }
        }
        return out
    }

    fun <T> selectVisibleWindow(
        allLines: List<T>,
        maxLines: Int,
        flowMode: SubtitleFlowMode
    ): LineWindowResult<T> {
        if (allLines.isEmpty()) {
            return LineWindowResult(visibleLines = emptyList(), totalLines = 0, pageIndex = 0)
        }
        val cap = maxLines.coerceIn(1, 6)
        return when (flowMode) {
            SubtitleFlowMode.PAGE_FLIP -> {
                val pageIndex = (allLines.size - 1) / cap
                val start = pageIndex * cap
                val end = (start + cap).coerceAtMost(allLines.size)
                LineWindowResult(
                    visibleLines = allLines.subList(start, end),
                    totalLines = allLines.size,
                    pageIndex = pageIndex
                )
            }
            SubtitleFlowMode.TELEPROMPTER,
            SubtitleFlowMode.SMOOTH_TICKER -> {
                val start = (allLines.size - cap).coerceAtLeast(0)
                LineWindowResult(
                    visibleLines = allLines.subList(start, allLines.size),
                    totalLines = allLines.size,
                    pageIndex = start
                )
            }
        }
    }
}
