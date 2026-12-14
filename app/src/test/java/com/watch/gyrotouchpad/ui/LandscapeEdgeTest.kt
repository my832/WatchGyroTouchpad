package com.watch.gyrotouchpad.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class LandscapeEdgeTest {
    @Test fun normalDisplayHasNoSyntheticGutter() {
        assertEquals(LandscapeEdge(), LandscapeEdge.resolve(0, 0, 0, null, 120))
    }

    @Test fun centralNotchDoesNotMoveToolbarOrStealWheelWidth() {
        val side = LandscapeEdge.resolve(0, 0, 126, 414, 120)
        assertEquals(LandscapeEdge(0, 126, 0), side)
        assertEquals(84, side.protectedPx + side.extraWheelPx + 84 - 126)
    }

    @Test fun cornerCutoutStillProtectsTheToolbar() {
        assertEquals(LandscapeEdge(0, 89, 89), LandscapeEdge.resolve(0, 0, 89, 30, 120))
        assertEquals(LandscapeEdge(0, 89, 89), LandscapeEdge.resolve(0, 0, 89, null, 120))
    }

    @Test fun overlappingInsetsAreNotAddedTwice() {
        assertEquals(LandscapeEdge(43, 46, 46), LandscapeEdge.resolve(43, 9, 89, 0, 120))
        assertEquals(LandscapeEdge(100, 0, 0), LandscapeEdge.resolve(2, 100, 89, 0, 120))
    }

    @Test fun reverseLandscapeResolvesLeftAndRightIndependently() {
        val left = LandscapeEdge.resolve(0, 0, 0, null, 120)
        val right = LandscapeEdge.resolve(0, 0, 126, 414, 120)
        assertEquals(0, left.extraWheelPx)
        assertEquals(0, right.toolbarInsetPx)
        assertEquals(126, right.extraWheelPx)
    }
}
