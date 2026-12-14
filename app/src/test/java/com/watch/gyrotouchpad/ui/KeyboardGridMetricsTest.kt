package com.watch.gyrotouchpad.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class KeyboardGridMetricsTest {
    private val grid = KeyboardGridMetrics(356 / 160f)

    @Test fun letterRowsOnlyTradeSpaceWithinTheirOwnBounds() {
        assertEquals(26, LetterBand.values().sumOf { it.letters })
        for (band in LetterBand.values()) {
            val offsets = (0 until band.letters + 4).map(band::delta)
            assertEquals(0f, offsets.sum(), .0001f)
            assertEquals(band.letters, offsets.count { it == .10f })
            assertEquals(4, offsets.count { it < 0f })
            assertEquals(1f, band.expansion(28f * band.units), .0001f)
        }
    }

    @Test fun narrowSplitKeepsItsPunctuationLegible() {
        for (band in LetterBand.values()) {
            assertEquals(0f, band.expansion(18f * band.units), .0001f)
            for (width in 19..55) {
                val factor = band.expansion(width * band.units)
                assertEquals(true, width * (1f + factor * band.delta(band.letters + 1)) >= 18.5f)
            }
        }
    }

    @Test fun referenceWidthRecoveredByFirstKeyOnly() {
        assertEquals(2010, grid.referenceEnd(2048, 0f))
        assertEquals(56, grid.leadingGain(57, 2010 - 57))
        assertEquals(2, grid.leadingGain(111, 2010 - 111))
        assertEquals(0, grid.leadingGain(136, 2010 - 136))
        assertEquals(73, grid.trailingLoss(1937, 1937 - 57, 2010))
    }

    @Test fun tabAndCapsReclaimLeftCameraMarginWithoutShiftingTheNextKey() {
        val width = 2010 - 57
        for (camera in listOf(0, 22, 36, 54, 75, 120)) {
            val oldRowWidth = width - camera
            val oldReferenceWidth = oldRowWidth - grid.leadingGain(57 + camera, oldRowWidth)
            assertEquals(oldReferenceWidth, width - grid.extendedFirstKey(57, width, camera))
        }
        assertEquals(56, grid.extendedFirstKey(57, width, 54))
        assertEquals(0, grid.labelInset(258, 54)) // Tab is wide enough to center on the full face.
        assertEquals(0, grid.labelInset(296, 54))
    }

    @Test fun splitKeyLabelUsesOnlyNecessaryPaddingAndResetsOnRotation() {
        assertEquals(27, grid.labelInset(170, 54))
        assertEquals(54, grid.labelInset(126, 54))
        assertEquals(0, grid.labelInset(126, 0))
        val small = KeyboardGridMetrics(1.5f)
        assertEquals(36, small.extendedFirstKey(39, 528, 36))
        assertEquals(36, small.labelInset(91, 36))
    }

    @Test fun dividerAndTouchpadRemainAtTheirCurrentPositions() {
        assertEquals(1403, grid.referenceEnd(2048, .42f))
        assertEquals(11, grid.trailingLoss(1392, 1392 - 57, 1403))
        val large = KeyboardGridMetrics(420 / 160f)
        assertEquals(1643, large.referenceEnd(2400, .42f))
        assertEquals(66, large.leadingGain(68, 1631 - 68))
    }

    @Test fun narrowSplitAndLargeObstructionsNeverConsumeLastKey() {
        val small = KeyboardGridMetrics(1.5f)
        assertEquals(0, small.leadingGain(39, 528))
        assertEquals(0, small.trailingLoss(567, 528, 574))
        assertEquals(0, grid.trailingLoss(1730, 1600, 2010))
    }
}
