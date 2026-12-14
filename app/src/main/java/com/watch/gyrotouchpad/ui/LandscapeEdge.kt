package com.watch.gyrotouchpad.ui

import kotlin.math.roundToInt

/** Distinguish a full-height obstruction from a local camera hole, independently on each side. */
internal data class LandscapeEdge(
    val protectedPx: Int = 0,
    val extraWheelPx: Int = 0,
    val toolbarInsetPx: Int = 0
) {
    fun wheelHitWidthPx(density: Float): Int = extraWheelPx + (HIT_DP * density).roundToInt()

    companion object {
        const val HIT_DP = 24
        const val TRACK_DP = 16
        const val KEY_GAP_DP = 2

        // Draw only inside the guaranteed obstruction-free part of the wheel.
        fun trackLeftPx(hitWidthPx: Int, density: Float): Float =
            (hitWidthPx - (HIT_DP + TRACK_DP) * .5f * density).coerceAtLeast(0f)

        fun resolve(
            barPx: Int, waterfallPx: Int, cutoutPx: Int, cutoutTopPx: Int?, toolbarBottomPx: Int
        ): LandscapeEdge {
            val edge = maxOf(0, barPx, waterfallPx)
            // The extra area is a continuous extension of the wheel, never its only touch target.
            val extra = (cutoutPx - edge).coerceAtLeast(0)
            val toolbar = if (cutoutTopPx == null || cutoutTopPx < toolbarBottomPx) extra else 0
            return LandscapeEdge(edge, extra, toolbar)
        }
    }
}
