package com.watch.gyrotouchpad.model

/** A local monotonic stopwatch. It never infers what slide is displayed on a host. */
class PresentationClock {
    private var accumulated = 0L
    private var beganAt: Long? = null
    var targetMinutes = 0
        private set
    val running get() = beganAt != null
    private var notified = false

    fun elapsed(nowMs: Long): Long =
        accumulated + (beganAt?.let { maxOf(0L, nowMs - it) } ?: 0L)

    fun toggle(nowMs: Long) {
        if (running) {
            accumulated = elapsed(nowMs)
            beganAt = null
        } else {
            beganAt = nowMs
        }
    }

    fun reset() {
        accumulated = 0
        beganAt = null
        notified = false
    }

    fun setTarget(minutes: Int) {
        if (minutes == targetMinutes) return
        targetMinutes = minutes.coerceIn(0, 180)
        notified = false
    }

    fun reached(nowMs: Long) = targetMinutes > 0 && elapsed(nowMs) >= targetMinutes * 60_000L

    fun consumeCue(nowMs: Long): Boolean {
        if (!running || notified || !reached(nowMs)) return false
        notified = true
        return true
    }

    fun display(nowMs: Long): String {
        val seconds = elapsed(nowMs) / 1000
        fun two(n: Long) = n.toString().padStart(2, '0')
        val prefix = if (seconds >= 3600) two(seconds / 3600) + ":" else ""
        return prefix + two(seconds / 60 % 60) + ":" + two(seconds % 60)
    }
}
