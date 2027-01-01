package com.capson.app

import com.capson.app.audio.CaptionWordFormatter
import com.capson.app.nativebridge.AsrWord
import com.capson.app.overlay.CaptionBgWidthMode
import com.capson.app.overlay.CaptionPositionPreset
import com.capson.app.overlay.CaptionStyleConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptionStyleAndFormatterTest {
    @Test
    fun formatsWordsWithJoinAndNewlinesProperly() {
        val words = listOf(
            AsrWord("Hello,", 0.1f, 0.4f, join = false),
            AsrWord("world!", 0.45f, 0.8f, join = false),
            AsrWord("\n\n", 0.8f, 0.8f, join = true),
            AsrWord("你", 1.0f, 1.1f, join = true),
            AsrWord("好", 1.1f, 1.2f, join = true)
        )
        val formatted = CaptionWordFormatter.formatWords(words)
        assertEquals("Hello, world!\n\n你好", formatted)
    }

    @Test
    fun tailWindowTrimsAtWordBoundary() {
        val text = "One two three four five six seven eight nine ten"
        val tail = CaptionWordFormatter.tailWindow(text, maxChars = 20)
        assertTrue(tail.length <= 20)
        assertEquals("seven eight nine ten", tail)
    }

    @Test
    fun cinematicDefaultPresetHasSensibleValues() {
        val style = CaptionStyleConfig()
        assertEquals(CaptionPositionPreset.BOTTOM, style.positionPreset)
        assertTrue(style.textShadowEnabled)
        assertTrue(style.autoLineWrap)
        assertEquals(2, style.maxLines)
        assertEquals(CaptionBgWidthMode.FILL_MAX_WIDTH, style.backgroundWidthMode)
        assertTrue(style.effectiveBackgroundOpacity > 0.7f)
    }
}
