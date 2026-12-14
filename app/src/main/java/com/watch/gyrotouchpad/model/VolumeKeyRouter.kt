package com.watch.gyrotouchpad.model

/**
 * Own the whole key sequence only when the first DOWN can be delivered to the host.
 * Repeats and UP must follow that decision even if the connection or mode changes.
 */
internal class VolumeKeyRouter {
    enum class Action {
        PASS, CONSUME, LEFT_CLICK, RIGHT_CLICK, VOLUME_UP, VOLUME_DOWN, PREVIOUS_SLIDE, NEXT_SLIDE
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
        if (!active || !connected || device == HidDeviceType.TOUCHSCREEN) return Action.PASS
        if (device == HidDeviceType.GAMEPAD && mode != VolumeKeyMode.MOUSE_BUTTONS) return Action.PASS

        val action = when (mode) {
            VolumeKeyMode.OFF -> return Action.PASS
            VolumeKeyMode.MOUSE_BUTTONS -> if (up) Action.LEFT_CLICK else Action.RIGHT_CLICK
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
