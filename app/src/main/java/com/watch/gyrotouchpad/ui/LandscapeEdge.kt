package com.watch.gyrotouchpad.ui

/** Distinguish a full-height obstruction from a local camera hole, independently on each side. */
internal data class LandscapeEdge(
    val protectedPx: Int = 0,
    val extraWheelPx: Int = 0,
    val toolbarInsetPx: Int = 0
) {
    companion object {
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
