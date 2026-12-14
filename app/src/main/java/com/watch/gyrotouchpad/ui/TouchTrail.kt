package com.watch.gyrotouchpad.ui

/** Bounded, allocation-free history for drawing only. Never drives the mouse/gesture recognizer. */
internal class TouchTrail(minStepPx: Float) {
    companion object {
        const val LIFE_MS = 190L
        const val CAPACITY = 48
    }

    private val minStep2 = minStepPx * minStepPx
    private val xs = FloatArray(CAPACITY)
    private val ys = FloatArray(CAPACITY)
    private val times = LongArray(CAPACITY)
    private var first = 0
    var size = 0
        private set

    private fun slot(i: Int): Int = (first + i) % CAPACITY
    fun x(i: Int) = xs[slot(i)]
    fun y(i: Int) = ys[slot(i)]
    fun strength(i: Int, now: Long): Float =
        (1f - (now - times[slot(i)]).toFloat() / LIFE_MS).coerceIn(0f, 1f)

    fun clear() {
        first = 0
        size = 0
    }

    fun trim(now: Long) {
        while (size > 0 && now - times[first] >= LIFE_MS) {
            first = (first + 1) % CAPACITY
            size--
        }
    }

    fun append(x: Float, y: Float, ms: Long): Boolean {
        trim(ms)
        if (size > 0) {
            val last = slot(size - 1)
            if (ms < times[last]) return false
            val dx = x - xs[last]
            val dy = y - ys[last]
            if (dx * dx + dy * dy < minStep2) return false
        }
        if (size == CAPACITY) {
            first = (first + 1) % CAPACITY
            size--
        }
        val i = slot(size++)
        xs[i] = x
        ys[i] = y
        times[i] = ms
        return true
    }
}
