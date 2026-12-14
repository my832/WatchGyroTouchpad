package com.watch.gyrotouchpad.model

import com.watch.gyrotouchpad.hid.HidKeyMapper

/** Only the input mode is persisted. A focus change must never restore a pressed key. */
internal class ModifierKeys {
    var tapToLock = true
        private set
    private val active = mutableSetOf<Int>()
    val any get() = active.isNotEmpty()
    operator fun contains(key: Int) = key in active

    fun changeMode(lock: Boolean) {
        active.clear()
        tapToLock = lock
    }

    /** A release after changing mode or losing focus is harmless. */
    fun touch(key: Int, pressed: Boolean): Boolean? {
        if (tapToLock) {
            if (!pressed) return null
            if (active.remove(key)) return false
        }
        val changed = if (pressed) active.add(key) else active.remove(key)
        return if (changed) pressed else null
    }

    fun reset() = active.clear()

    companion object {
        fun key(bit: Int, right: Boolean = false) = when (bit) {
            HidKeyMapper.MOD_CTRL -> 0x11
            HidKeyMapper.MOD_SHIFT -> if (right) HidKeyMapper.VK_RSHIFT else 0x10
            HidKeyMapper.MOD_ALT -> if (right) HidKeyMapper.VK_RALT else 0x12
            HidKeyMapper.MOD_WIN -> 0x5B
            else -> error("Not a modifier")
        }
    }
}
