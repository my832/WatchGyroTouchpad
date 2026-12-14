package com.watch.gyrotouchpad.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import kotlin.math.roundToInt
import org.junit.Test

class LandscapeEdgeTest {
    @Test fun normalDisplayHasNoSyntheticGutter() {
        assertEquals(LandscapeEdge(), LandscapeEdge.resolve(0, 0, 0, null, 120))
    }

    @Test fun centralNotchDoesNotMoveToolbarOrStealWheelWidth() {
        val side = LandscapeEdge.resolve(0, 0, 126, 414, 120)
        assertEquals(LandscapeEdge(0, 126, 0), side)
        assertEquals(63, side.protectedPx + side.wheelHitWidthPx(2.625f) - 126)
    }

    @Test fun cutoutCannotStretchGripOrCoverFirstKey() {
        for (density in listOf(1f, 1.5f, 2.23f, 2.625f, 3.5f)) {
            for (cutout in listOf(0, 42, 89, 126, 150)) {
                for (bar in listOf(0, 6, 60)) {
                    val side = LandscapeEdge.resolve(bar, 0, cutout, 200, 100)
                    val hit = side.wheelHitWidthPx(density)
                    val trackX = side.protectedPx + LandscapeEdge.trackLeftPx(hit, density)
                    val trackEnd = trackX + 16 * density
                    assertTrue(trackX >= maxOf(cutout, bar))
                    assertTrue(trackEnd <= side.protectedPx + hit)
                    assertEquals((24 * density).roundToInt(), side.protectedPx + hit - maxOf(cutout, bar))
                    assertEquals(16, LandscapeEdge.TRACK_DP)
                }
            }
        }
    }

    @Test fun referenceScreenshotKeepsGripNarrowAndReclaimsKeyboardSpace() {
        // Geometry normalized to the 2048-wide reference, not a device-specific layout.
        val d = 2.23f
        val edge = LandscapeEdge.resolve(0, 0, 89, 400, 115)
        val x = edge.wheelHitWidthPx(d) + (LandscapeEdge.KEY_GAP_DP * d).roundToInt()
        assertEquals(147, x)
        assertEquals(20, 167 - x)
        assertEquals(36, (d * LandscapeEdge.TRACK_DP).roundToInt())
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
