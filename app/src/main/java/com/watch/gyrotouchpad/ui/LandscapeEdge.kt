package com.watch.gyrotouchpad.ui

import kotlin.math.roundToInt

/** Distances in window pixels, measured inwards from one physical side of the display. */
internal data class EdgeHole(val near: Int, val far: Int, val top: Int, val bottom: Int) {
    fun overlaps(start: Int, end: Int, gap: Int) = top < end + gap && bottom > start - gap
}

/** Full-height bars/waterfalls and isolated camera holes must never be added together. */
internal data class LandscapeEdge(
    val protectedPx: Int = 0,
    val holes: List<EdgeHole> = emptyList()
) {
    /** Additional inset from this control's normal edge, only over its actual height. */
    fun clearance(top: Int, bottom: Int, start: Int, gap: Int): Int {
        var extra = 0
        for (hole in holes) {
            if (hole.overlaps(top, bottom, gap)) extra = maxOf(extra, hole.far + gap - start)
        }
        return extra
    }

    companion object {
        const val TRACK_DP = 24
        const val KEY_GAP_DP = 2
        fun wheelWidthPx(density: Float) = (TRACK_DP * density).roundToInt()

        fun resolve(barPx: Int, waterfallPx: Int, cutoutPx: Int, bounds: List<EdgeHole>): LandscapeEdge {
            val edge = maxOf(0, barPx, waterfallPx)
            if (cutoutPx <= edge) return LandscapeEdge(edge)
            val holes = bounds.filter { it.near < cutoutPx && it.far > it.near && it.bottom > it.top }
            // OEMs may give a safe inset with no actual bounding rectangle: fail closed.
            return if (holes.isEmpty()) LandscapeEdge(cutoutPx) else LandscapeEdge(edge, holes)
        }
    }
}
