package com.watch.gyrotouchpad.model

/**
 * An explicit mouse binding owns the first DOWN even if the host is unavailable.
 * Repeats and UP must follow that decision even if the connection or mode changes.
 */
internal class VolumeKeyRouter {
    enum class Action {
        PASS, CONSUME, NOT_CONNECTED, UNSUPPORTED_DEVICE, LEFT_CLICK, RIGHT_CLICK,
        VOLUME_UP, VOLUME_DOWN, PREVIOUS_SLIDE, NEXT_SLIDE
    }

    private val captured = mutableMapOf<Boolean, Long>()

    fun down(
        up: Boolean,
        downTime: Long,
        repeatCount: Int,
        mode: VolumeKeyMode,
        device: HidDeviceType,
        active: Boolean,
        connected: Boolean
    ): Action {
        if (captured[up] == downTime) return Action.CONSUME
        if (repeatCount != 0) return Action.PASS
        captured.remove(up)
        if (!active) return Action.PASS
        if (mode != VolumeKeyMode.MOUSE_BUTTONS && (!connected || device != HidDeviceType.COMBO_KB_MOUSE)) {
            return Action.PASS
        }

        val action = when (mode) {
            VolumeKeyMode.OFF -> return Action.PASS
            VolumeKeyMode.MOUSE_BUTTONS -> when {
                !connected -> Action.NOT_CONNECTED
                device == HidDeviceType.TOUCHSCREEN -> Action.UNSUPPORTED_DEVICE
                up -> Action.LEFT_CLICK
                else -> Action.RIGHT_CLICK
            }
            VolumeKeyMode.PC_VOLUME -> if (up) Action.VOLUME_UP else Action.VOLUME_DOWN
            VolumeKeyMode.PPT_SLIDES -> if (up) Action.PREVIOUS_SLIDE else Action.NEXT_SLIDE
        }
        captured[up] = downTime
        return action
    }

    fun release(up: Boolean, downTime: Long): Boolean {
        if (captured[up] != downTime) return false
        captured.remove(up)
        return true
    }

    fun reset() = captured.clear()
}
