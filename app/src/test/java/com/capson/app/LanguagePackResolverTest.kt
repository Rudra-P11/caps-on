package com.capson.app

import com.capson.app.audio.LanguageSessionFormatter
import com.capson.app.models.MilestoneRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LanguagePackResolverTest {
    @Test
    fun reusesAlreadyInstalledPackBeforeDefaultPack() {
        // English defaults to en-es-it-pt.tzf.gz, but if en-ru-uk.tzf.gz is installed, reuse it!
        val resolved = MilestoneRegistry.resolvePackForLanguage(
            languageCode = "en",
            installedPackFileNames = setOf("en-ru-uk.tzf.gz")
        )
        assertNotNull(resolved)
        assertEquals("en-ru-uk.tzf.gz", resolved!!.pack.fileName)
        assertTrue(resolved.isAlreadyInstalled)
    }

    @Test
    fun picksSensibleDefaultWhenNoMatchingPackInstalled() {
        val enResolved = MilestoneRegistry.resolvePackForLanguage("en", emptySet())
        assertEquals("en-es-it-pt.tzf.gz", enResolved?.pack?.fileName)
        assertFalse(enResolved!!.isAlreadyInstalled)

        val bnResolved = MilestoneRegistry.resolvePackForLanguage("bn", emptySet())
        assertEquals("bn.tzf.gz", bnResolved?.pack?.fileName)

        val kuResolved = MilestoneRegistry.resolvePackForLanguage("ku-Sorani", emptySet())
        assertEquals("ku.tzf.gz", kuResolved?.pack?.fileName)
    }

    @Test
    fun allCandidateCodesContainNoDuplicatesOrBlanks() {
        val codes = MilestoneRegistry.allCandidateCodes
        assertTrue(codes.size >= 70)
        assertTrue(codes.none { it.isBlank() })
        assertEquals(codes.size, codes.distinct().size)
    }

    @Test
    fun orderedLanguageCodesStartsWithEnglishDefaultThenAlphabetical() {
        val ordered = MilestoneRegistry.orderedLanguageCodes
        assertEquals("en", ordered.first())
        val restNames = ordered.drop(1).map { MilestoneRegistry.displayNameForLanguage(it).lowercase() }
        assertEquals(restNames.sorted(), restNames)
    }

    @Test
    fun languageSessionFormatterHandlesPercentCharactersSafely() {
        val ready = LanguageSessionFormatter.formatReadyStatus(
            prefix = "Detected English (94%)",
            reusedNote = "reusing en-es-it-pt.tzf",
            bufferedSeconds = 6.25f
        )
        assertEquals("Detected English (94%) • Model ready (reusing en-es-it-pt.tzf) • 6.3s buffered", ready)

        val downloading = LanguageSessionFormatter.formatDownloadingStatus(
            prefix = "Detected Russian (81%)",
            stageText = "Downloading en-ru-uk.tzf.gz (42%)",
            bufferedSeconds = 3.5f
        )
        assertEquals("Detected Russian (81%) • Downloading en-ru-uk.tzf.gz (42%) • Buffering audio (3.5s)", downloading)
    }
}
