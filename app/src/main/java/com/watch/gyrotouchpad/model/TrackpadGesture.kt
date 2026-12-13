package com.watch.gyrotouchpad.model

import kotlin.math.abs
import kotlin.math.hypot

/**
 * One locked interpretation per two-finger contact. All inputs are density-independent.
 * Keeping gain separate from classification stops a fast scroll turning into a zoom.
 */
class TrackpadGesture {
    enum class Action { NONE, RIGHT_CLICK, SCROLL, BACK, FORWARD, ZOOM_IN, ZOOM_OUT }
    private enum class Mode { OFF, UNDECIDED, SCROLL, ZOOM, HORIZONTAL, DONE }
    private var mode = Mode.OFF
    private var startX = 0f
    private var startY = 0f
    private var startSpan = 0f
    private var lastSpan = 0f
    private var emittedY = 0f
    private var startMs = 0L
    private var lastZoomMs = 0L
    private var tapAllowed = false
    private var shortcuts = false
    var notches = 0
        private set

    fun begin(x: Float, y: Float, span: Float, ms: Long, allowTap: Boolean, enableShortcuts: Boolean) {
        mode = Mode.UNDECIDED
        startX = x
        startY = y
        emittedY = y
        startSpan = span
        lastSpan = span
        startMs = ms
        lastZoomMs = ms - 90L
        tapAllowed = allowTap
        shortcuts = enableShortcuts
    }

    fun move(x: Float, y: Float, span: Float, ms: Long, sensitivity: Int): Action {
        if (mode == Mode.OFF || mode == Mode.DONE) return Action.NONE
        val dx = x - startX
        val dy = y - startY
        val spread = abs(span - startSpan)
        val travel = hypot(dx, dy)
        if (travel > 7f || spread > 8f) tapAllowed = false
        if (mode == Mode.UNDECIDED) {
            mode = when {
                shortcuts && spread >= 13f && spread > travel * 1.22f -> Mode.ZOOM
                shortcuts && abs(dx) >= 11f && abs(dx) > abs(dy) * 1.6f -> Mode.HORIZONTAL
                abs(dy) >= 7f && (!shortcuts || abs(dy) >= abs(dx) * .7f) -> Mode.SCROLL
                else -> return Action.NONE
            }
        }
        when (mode) {
            Mode.SCROLL -> {
                val gain = sensitivity.coerceIn(1, 10)
                val step = 25f - minOf(gain, 5) * 3f - maxOf(0, gain - 5) * .8f
                notches = ((y - emittedY) / step).toInt().coerceIn(-24, 24)
                if (notches != 0) {
                    emittedY += notches * step
                    return Action.SCROLL
                }
            }
            Mode.HORIZONTAL -> if (abs(dx) >= 54f && abs(dx) > abs(dy) * 1.4f) {
                mode = Mode.DONE
                // Two fingers moving right reveals the previous page.
                return if (dx > 0) Action.BACK else Action.FORWARD
            }
            Mode.ZOOM -> if (abs(span - lastSpan) >= 18f && ms - lastZoomMs >= 90L) {
                val action = if (span > lastSpan) Action.ZOOM_IN else Action.ZOOM_OUT
                lastSpan = span
                lastZoomMs = ms
                return action
            }
            else -> Unit
        }
        return Action.NONE
    }

    fun end(ms: Long): Action {
        val tap = mode == Mode.UNDECIDED && tapAllowed && (ms - startMs) in 0L..235L
        cancel()
        return if (tap) Action.RIGHT_CLICK else Action.NONE
    }

    fun cancel() {
        mode = Mode.OFF
        notches = 0
        tapAllowed = false
    }
}
