package com.capson.app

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
}
