package com.watch.gyrotouchpad.hid

import com.watch.gyrotouchpad.model.VolumeKeyRouter.Action

/**
 * Main-thread mouse pulses for physical volume keys. Keep the volume mask separate so
 * movement cannot cancel a pulse, and a click never releases a finger-held button.
 * The transport callback means Android accepted a report, not that the host rendered it.
 */
internal class VolumeMouseSender(
    private val heldButtons: () -> Int,
    private val send: (Int, ByteArray, (Boolean) -> Unit) -> Unit,
    private val schedule: (Long, () -> Unit) -> Unit
) {
    private class Pulse(val bit: Int, val onFailure: () -> Unit)

    private val waiting = ArrayDeque<Pulse>()
    private var current: Pulse? = null
    @Volatile var mask = 0
        private set

    fun click(action: Action, onFailure: () -> Unit) {
        val bit = when (action) {
            Action.LEFT_CLICK -> 1
            Action.RIGHT_CLICK -> 2
            else -> return onFailure()
        }
        if (waiting.size >= 8) return onFailure()
        waiting.addLast(Pulse(bit, onFailure))
        next()
    }

    private fun next() {
        if (current != null) return
        val pulse = waiting.removeFirstOrNull() ?: return
        if (heldButtons() and pulse.bit != 0) {
            pulse.onFailure()
            return next()
        }
        current = pulse
        mask = pulse.bit
        transmit { accepted ->
            if (current !== pulse) return@transmit
            if (!accepted) {
                pulse.onFailure()
                release(pulse, retry = false)
            } else {
                schedule(24L) { release(pulse, retry = true) }
            }
        }
    }

    private fun release(pulse: Pulse, retry: Boolean) {
        if (current !== pulse) return
        mask = 0
        transmit { accepted ->
            if (current !== pulse) return@transmit
            if (!accepted && retry) {
                schedule(12L) { release(pulse, retry = false) }
            } else {
                if (!accepted) pulse.onFailure()
                current = null
                next()
            }
        }
    }

    private fun transmit(result: (Boolean) -> Unit) {
        val report = HidKeyMapper.buildMouseReport(heldButtons() or mask)
        send(HidKeyMapper.REPORT_ID_MOUSE, report, result)
    }

    /** Invalidate callbacks for a lost connection. On pause also release on the current host. */
    fun reset(release: Boolean) {
        val hadPulse = current != null
        waiting.clear()
        current = null
        mask = 0
        if (release && hadPulse) transmit { }
    }
}
