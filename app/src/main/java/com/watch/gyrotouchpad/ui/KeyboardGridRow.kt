package com.watch.gyrotouchpad.ui

import android.content.Context
import android.view.View
import android.widget.LinearLayout

/**
 * Let LinearLayout reproduce the original per-key rounding at the original width.
 * The first key alone absorbs the recovered rail space. If the divider or camera
 * is closer than before, only the end key shrinks. Both changes are real View
 * bounds, so highlights, accessibility, hit targets and glyph centering agree.
 */
internal class KeyboardGridRow(
    context: Context,
    private val letterBand: LetterBand? = null
) : LinearLayout(context) {
    private var baseWeights: FloatArray? = null
    private var gaps = 0

    private fun updateLetterWeights(reference: Int) {
        val band = letterBand ?: return
        if (childCount != band.letters + 4) return
        val original = baseWeights ?: FloatArray(childCount) { i ->
            val lp = getChildAt(i).layoutParams as LayoutParams
            gaps += lp.marginStart + lp.marginEnd
            lp.weight
        }.also { baseWeights = it }
        val scale = band.expansion((reference - gaps) / resources.displayMetrics.density)
        for (i in original.indices) {
            // Always derive from the original, including after repeated divider drags.
            val lp = getChildAt(i).layoutParams as LayoutParams
            lp.weight = original[i] + scale * band.delta(i)
        }
    }

    private var gain = 0
    private var loss = 0

    fun setEdgeWidths(startGain: Int, endLoss: Int): Boolean {
        if (gain == startGain && loss == endLoss) return false
        gain = startGain
        loss = endLoss
        forceLayout()
        return true
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        if (childCount < 2 || MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.EXACTLY) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            return
        }
        val first = getChildAt(0)
        val last = getChildAt(childCount - 1)
        // Shift and Ctrl rows each group their arrows in a nested weighted row.
        (first as? KeyboardGridRow)?.setEdgeWidths(0, 0)
        (last as? KeyboardGridRow)?.setEdgeWidths(0, 0)
        val actual = MeasureSpec.getSize(widthMeasureSpec)
        val reference = actual - gain + loss
        updateLetterWeights(reference)
        if (reference <= 0 || (gain == 0 && loss == 0)) {
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            return
        }
        super.onMeasure(exact(reference), heightMeasureSpec)
        if (gain > 0) resize(first, gain, 0)
        if (loss > 0) resize(last, 0, loss)
        setMeasuredDimension(actual, measuredHeight)
    }

    private fun resize(view: View, extra: Int, trim: Int) {
        val width = (view.measuredWidth + extra - trim).coerceAtLeast(1)
        (view as? KeyboardGridRow)?.setEdgeWidths(extra, trim)
        view.measure(exact(width), exact(view.measuredHeight))
    }

    private fun exact(pixels: Int) = MeasureSpec.makeMeasureSpec(pixels, MeasureSpec.EXACTLY)
}
