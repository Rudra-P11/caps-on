package com.capson.app.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GuidedTourTest {

    @Test
    fun `tour spans home style and media tabs in logical order`() {
        val steps = CapsonGuidedTourCatalog.fullTourSteps
        assertTrue(steps.size >= 12)

        val firstStyleIdx = CapsonGuidedTourCatalog.indexForRoute("style")
        val firstMediaIdx = CapsonGuidedTourCatalog.indexForRoute("media")

        assertTrue(firstStyleIdx > 0)
        assertTrue(firstMediaIdx > firstStyleIdx)
        assertEquals("home", steps.first().route)
        assertEquals("style", steps[firstStyleIdx].route)
        assertEquals("media", steps[firstMediaIdx].route)

        val styleTargets = steps.filter { it.route == "style" }.map { it.targetId }.toSet()
        assertTrue(styleTargets.contains(TourTargetId.STYLE_LIVE_PREVIEW))
        assertTrue(styleTargets.contains(TourTargetId.STYLE_QUICK_PRESETS))
        assertTrue(styleTargets.contains(TourTargetId.STYLE_TEXT_APPEARANCE))
        assertTrue(styleTargets.contains(TourTargetId.STYLE_BACKGROUND_BOX))
        assertTrue(styleTargets.contains(TourTargetId.STYLE_POSITION_FLOW))
        assertTrue(styleTargets.contains(TourTargetId.STYLE_BUBBLE_CONTROLS))
    }

    @Test
    fun `controller steps forward backward and finishes cleanly`() {
        val controller = CoachTourController()
        assertFalse(controller.isActive)

        controller.startAtRoute("style")
        assertTrue(controller.isActive)
        assertEquals("style", controller.currentStep?.route)

        val startIdx = controller.activeIndex
        controller.next()
        assertEquals(startIdx + 1, controller.activeIndex)

        controller.previous()
        assertEquals(startIdx, controller.activeIndex)

        var finished = false
        while (controller.isActive) {
            controller.next { finished = true }
        }
        assertTrue(finished)
    }
}
