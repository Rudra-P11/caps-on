package com.capson.app

import com.capson.app.overlay.OverlayCoordinates
import org.junit.Assert.assertEquals
import org.junit.Test

class OverlayStateTest {
    @Test
    fun fractionRoundTripPreservesBounds() {
        val px = OverlayCoordinates.fractionToTopLeftPx(
            fraction = 0.5f,
            containerSpanPx = 1080,
            viewSpanPx = 400,
            minMarginPx = 20
        )
        assertEquals(340, px)

        val roundTrip = OverlayCoordinates.topLeftPxToFraction(
            topLeftPx = px,
            containerSpanPx = 1080,
            viewSpanPx = 400,
            minMarginPx = 20
        )
        assertEquals(0.5f, roundTrip, 0.01f)
    }

    @Test
    fun outOfRangeFractionsClampSafely() {
        assertEquals(0f, OverlayCoordinates.clampFraction(-0.4f), 0.0001f)
        assertEquals(1f, OverlayCoordinates.clampFraction(1.7f), 0.0001f)

        val clampedPx = OverlayCoordinates.fractionToTopLeftPx(
            fraction = 2.0f,
            containerSpanPx = 500,
            viewSpanPx = 600,
            minMarginPx = 16
        )
        assertEquals(16, clampedPx)
    }
}
