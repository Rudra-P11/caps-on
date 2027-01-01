package com.capson.app

import com.capson.app.audio.WordRevealPacer
import com.capson.app.overlay.SubtitleFlowMode
import com.capson.app.overlay.SubtitleLinePlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SmoothCaptionFlowTest {

    @Test
    fun wordPacerRevealsMultiWordBurstsProgressivelyWithoutHidingCommittedWords() {
        val pacer = WordRevealPacer()

        // First partial update emits 4 words at once: starts by revealing word 1 immediately.
        val first = pacer.submit(
            committedTail = "",
            partialOpen = "Hello everyone welcome here",
            partialTail = "",
            immediate = false
        )
        assertEquals("Hello", first.partialOpenText)
        assertTrue(pacer.hasPendingWords())
        assertEquals(3, pacer.pendingWordCount())

        // Step sequentially reveals one word at a time.
        val (step1, delay1) = pacer.step()
        assertEquals("Hello everyone", step1.partialOpenText)
        assertTrue(delay1 != null && delay1 in 32L..60L)

        // When already-displayed words move to COMMITTED, they stay visible (no flicker).
        val afterCommit = pacer.submit(
            committedTail = "Hello everyone",
            partialOpen = "welcome here today",
            partialTail = "friends",
            immediate = false
        )
        assertEquals("Hello everyone", afterCommit.committedTailText)
        assertEquals("welcome", afterCommit.partialOpenText)

        // Stepping finishes all trailing words cleanly.
        while (pacer.hasPendingWords()) {
            pacer.step()
        }
        val finalState = pacer.step().first
        assertEquals("Hello everyone", finalState.committedTailText)
        assertEquals("welcome here today", finalState.partialOpenText)
        assertEquals("friends", finalState.partialTailText)
        assertFalse(pacer.hasPendingWords())
    }

    @Test
    fun wordPacerCatchesUpFastWhenBacklogGrows() {
        val pacer = WordRevealPacer()
        val burst = (1..14).joinToString(" ") { "word$it" }
        pacer.submit("", burst, "", immediate = false)
        assertEquals(13, pacer.pendingWordCount())

        // Backlog > 10 advances multiple words in one step so speech stays synced.
        val (stepped, _) = pacer.step()
        val shownWords = stepped.partialOpenText.split(' ')
        assertTrue(shownWords.size >= 8)
    }

    @Test
    fun teleprompterAndPageFlipSelectExpectedWindows() {
        val wrapped = SubtitleLinePlanner.wrapTextLines(
            text = "One two three four five six seven eight nine",
            maxWidthPx = 100f,
            measureWidth = { s -> s.length * 10f }, // safe width ~92 => max ~9 chars
            safetyRatio = 0.92f
        )
        assertTrue(wrapped.size >= 4)

        val tele = SubtitleLinePlanner.selectVisibleWindow(
            allLines = wrapped,
            maxLines = 2,
            flowMode = SubtitleFlowMode.TELEPROMPTER
        )
        assertEquals(2, tele.visibleLines.size)
        assertEquals(wrapped.takeLast(2), tele.visibleLines)

        val page1 = SubtitleLinePlanner.selectVisibleWindow(
            allLines = wrapped.take(2),
            maxLines = 2,
            flowMode = SubtitleFlowMode.PAGE_FLIP
        )
        assertEquals(0, page1.pageIndex)
        assertEquals(wrapped.take(2), page1.visibleLines)

        val page2 = SubtitleLinePlanner.selectVisibleWindow(
            allLines = wrapped.take(3),
            maxLines = 2,
            flowMode = SubtitleFlowMode.PAGE_FLIP
        )
        assertEquals(1, page2.pageIndex)
        assertEquals(listOf(wrapped[2]), page2.visibleLines)
    }
}
