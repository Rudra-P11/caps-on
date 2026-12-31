package com.capson.app

import com.capson.app.models.MilestoneRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MilestoneRegistryTest {
    @Test
    fun packCatalogHasAll38UniquePacks() {
        assertEquals(38, MilestoneRegistry.allPacks.size)
        val uniqueNames = MilestoneRegistry.allPacks.map { it.fileName }.toSet()
        assertEquals(38, uniqueNames.size)
        assertTrue(MilestoneRegistry.allPacks.all { it.sizeMiB > 20.0 && it.languageCodes.isNotEmpty() })
    }

    @Test
    fun milestoneListHasSevenSequentialItems() {
        assertEquals(listOf(1, 2, 3, 4, 5, 6, 7), MilestoneRegistry.milestones.map { it.number })
    }
}
