package com.watch.gyrotouchpad.ui

import android.animation.ValueAnimator
import android.view.View
import android.view.animation.DecelerateInterpolator

internal fun View.showWithTransition(show: Boolean, animateEntrance: Boolean = false, horizontalDp: Float = 0f) {
    val target = if (show) View.VISIBLE else View.GONE
    if (visibility == target) return
    animate().cancel()
    alpha = 1f
    translationX = 0f
    translationY = 0f
    visibility = target
    if (show && animateEntrance) animatePanelIn(horizontalDp)
}

internal fun View.animatePanelIn(horizontalDp: Float = 0f) {
    if (!isAttachedToWindow || !ValueAnimator.areAnimatorsEnabled()) return
    val density = resources.displayMetrics.density
    alpha = 0.55f
    translationX = horizontalDp * density
    translationY = if (horizontalDp == 0f) 9f * density else 0f
    animate().alpha(1f).translationX(0f).translationY(0f).setDuration(220)
        .setInterpolator(DecelerateInterpolator(1.6f)).start()
}
