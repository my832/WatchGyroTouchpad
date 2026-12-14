package com.watch.gyrotouchpad.ui

import kotlin.math.roundToInt

/** Original keyboard coordinates, independent of the current rail, split pane and camera. */
internal class KeyboardGridMetrics(density: Float) {
    private fun px(dp: Int) = (dp * scale).roundToInt()
    private val scale = density
    // Round each original layout dimension separately, as Android does.
    private val shellEnd = px(6) + px(32) + px(3)
    private val rightPadding = px(14)
    private val divider = px(20) + 2 * px(2)
    private val boardEnd = px(3)
    private val first = shellEnd + px(10)
    private val minGrid = px(400)
    private val minEnd = px(22)

    fun referenceEnd(window: Int, splitWeight: Float): Int {
        if (splitWeight <= 0f) return window - rightPadding - boardEnd
        val available = window - shellEnd - rightPadding - divider
        return shellEnd + (available / (1f + splitWeight)).toInt() - boardEnd
    }

    // Keep very narrow split keyboards usable instead of sacrificing the F10/F11 legends.
    fun leadingGain(rowLeft: Int, rowWidth: Int): Int =
        if (rowWidth < minGrid) 0 else (first - rowLeft).coerceIn(0, rowWidth / 20)

    /** Extend the key face back to the rail without stealing width from its usable part. */
    fun extendedFirstKey(rowLeft: Int, width: Int, camera: Int): Int {
        val covered = camera.coerceIn(0, width / 2)
        return covered + leadingGain(rowLeft + covered, width - covered)
    }

    /** Center the label unless the camera intersects a 40dp band around that center.
     * In tight split mode center it in the portion of the key that is still visible. */
    fun labelInset(width: Int, camera: Int): Int {
        val covered = camera.coerceIn(0, (width - 1).coerceAtLeast(0))
        return (2 * covered + px(40) - width).coerceIn(0, covered)
    }

    fun trailingLoss(rowRight: Int, rowWidth: Int, referenceEnd: Int): Int {
        val loss = referenceEnd - rowRight
        return if (rowWidth >= minGrid && loss in 1..(rowWidth / 14 - minEnd)) loss else 0
    }
}

/**
 * Transfer weight only within each letter row. The arrow column, physical key
 * gaps, visible height, and everything outside these three bands stay fixed.
 * Each row donates exactly 0.10 units per letter. With a narrow split pane,
 * ease the change out rather than collapsing punctuation and the right edge.
 */
internal enum class LetterBand(
    val letters: Int,
    val units: Float,
    private val first: Float,
    private val punctuation: Float,
    private val last: Float
) {
    QWERTY(10, 15f, .37f, .17f, .29f),
    HOME(9, 15f, .28f, .15f, .32f),
    LOWER(7, 12.25f, .25f, .15f, .15f);

    fun expansion(keyAreaDp: Float): Float =
        ((keyAreaDp / units - 18.5f) / 8.5f).coerceIn(0f, 1f)

    fun delta(index: Int): Float = when (index) {
        0 -> -first
        in 1..letters -> .10f
        letters + 3 -> -last
        else -> -punctuation
    }
}
