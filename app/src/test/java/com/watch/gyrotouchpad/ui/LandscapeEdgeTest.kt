package com.watch.gyrotouchpad.ui

import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LandscapeEdgeTest {
    private val camera = EdgeHole(0, 126, 414, 666)
    private val side = LandscapeEdge.resolve(0, 0, 126, listOf(camera))

    @Test fun ordinaryDisplayAndToolbarHaveNoSyntheticGutter() {
        assertEquals(LandscapeEdge(), LandscapeEdge.resolve(0, 0, 0, emptyList()))
        assertEquals(0, side.protectedPx)
        assertEquals(0, side.clearance(0, 132, 0, 21))
    }

    @Test fun wheelIsFiftyPercentThickerButNoWiderThanItsTouchTarget() {
        assertEquals(16 * 3 / 2, LandscapeEdge.TRACK_DP)
        for (density in listOf(1f, 1.5f, 2.225f, 2.625f, 3.5f)) {
            assertEquals((24 * density).roundToInt(), LandscapeEdge.wheelWidthPx(density))
        }
    }

    @Test fun fullKeyboardReclaimsSpaceOnBothSidesOfCentralNotch() {
        val bounds = listOf(140 to 251, 256 to 402, 407 to 568, 573 to 735, 740 to 902, 907 to 1059)
        val x = LandscapeEdge.wheelWidthPx(2.625f) + 5
        assertEquals(listOf(68, 68, 131, 131, 68, 68),
            bounds.map { (top, bottom) -> x + side.clearance(top, bottom, x, 5) })
    }

    @Test fun referenceWindowNoLongerPaysForTheCameraOnEveryRow() {
        // Pixel coordinates normalized to a 2048-wide, 356dpi landscape display.
        val d = 356 / 160f
        val x = LandscapeEdge.wheelWidthPx(d) + (LandscapeEdge.KEY_GAP_DP * d).roundToInt()
        val left = LandscapeEdge.resolve(0, 0, 89, listOf(EdgeHole(12, 89, 430, 492)))
        assertEquals(57, x)
        assertEquals(57, x + left.clearance(119, 214, x, 4))
        assertEquals(93, x + left.clearance(348, 485, x, 4))
        assertEquals(57, x + left.clearance(774, 903, x, 4))
    }

    @Test fun cornerCutoutProtectsToolbarButNotKeyboard() {
        val edge = LandscapeEdge.resolve(0, 0, 89, listOf(EdgeHole(9, 89, 20, 90)))
        assertEquals(106, edge.clearance(0, 106, 0, 17))
        assertEquals(0, edge.clearance(130, 220, 58, 4))
    }

    @Test fun barAndWaterfallInsetsAreNeverDoubleCounted() {
        val edge = LandscapeEdge.resolve(43, 9, 89, listOf(EdgeHole(15, 89, 25, 70)))
        assertEquals(43, edge.protectedPx)
        assertEquals(0, edge.clearance(26, 99, 43 + 63, 5))
        assertEquals(100, LandscapeEdge.resolve(2, 100, 89, emptyList()).protectedPx)
    }

    @Test fun multipleObstaclesAndReverseLandscapeUseOnlyTheAffectedControl() {
        val right = LandscapeEdge.resolve(0, 0, 126, listOf(camera, EdgeHole(8, 95, 700, 800)))
        assertEquals(0, right.clearance(100, 360, 45, 5))
        assertEquals(86, right.clearance(407, 568, 45, 5))
        assertEquals(55, right.clearance(730, 810, 45, 5))
        assertEquals(0, right.clearance(407, 568, 731, 5)) // split keyboard ends before mini-pad
    }

    @Test fun missingOrInvalidRectanglesUseConservativeFallback() {
        assertEquals(91, LandscapeEdge.resolve(0, 0, 91, emptyList()).protectedPx)
        assertEquals(91, LandscapeEdge.resolve(0, 0, 91, listOf(EdgeHole(0, 0, 9, 9))).protectedPx)
        assertTrue(side.clearance(0, 409, 68, 5) == 0)
        assertTrue(side.clearance(671, 903, 68, 5) == 0)
    }
}
