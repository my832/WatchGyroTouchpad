package com.watch.gyrotouchpad.model

import com.watch.gyrotouchpad.hid.HidKeyMapper
import org.junit.Assert.*
import org.junit.Test

class ModifierKeysTest {
    private val keys = ModifierKeys()
    private val ctrl = ModifierKeys.key(HidKeyMapper.MOD_CTRL)
    private val shift = ModifierKeys.key(HidKeyMapper.MOD_SHIFT)
    private val rightShift = ModifierKeys.key(HidKeyMapper.MOD_SHIFT, true)
    private val alt = ModifierKeys.key(HidKeyMapper.MOD_ALT)
    private val rightAlt = ModifierKeys.key(HidKeyMapper.MOD_ALT, true)
    private val win = ModifierKeys.key(HidKeyMapper.MOD_WIN)

    @Test fun byDefaultTapLocksAndSecondTapUnlocks() {
        assertTrue(keys.tapToLock)
        for (key in listOf(ctrl, shift, alt, win, rightShift, rightAlt)) {
            assertEquals(true, keys.touch(key, true))
            assertNull(keys.touch(key, false))
            assertTrue(key in keys)
            assertEquals(false, keys.touch(key, true))
            assertNull(keys.touch(key, false))
            assertFalse(keys.any)
        }
    }

    @Test fun bothSidesCanRemainActiveIndependently() {
        val all = setOf(ctrl, shift, rightShift, alt, rightAlt, win)
        assertEquals(6, all.size)
        all.forEach { keys.touch(it, true); keys.touch(it, false) }
        keys.touch(rightShift, true)
        keys.touch(alt, true)
        assertTrue(shift in keys && rightAlt in keys && ctrl in keys && win in keys)
        assertFalse(rightShift in keys || alt in keys)
        keys.reset()
        assertFalse(keys.any)
    }

    @Test fun holdModeReleasesOnTouchUpOrCancelAndIgnoresDuplicateRelease() {
        keys.changeMode(false)
        assertEquals(true, keys.touch(ctrl, true))
        assertNull(keys.touch(ctrl, true))
        assertEquals(true, keys.touch(shift, true))
        assertEquals(false, keys.touch(ctrl, false))
        assertTrue(shift in keys)
        assertNull(keys.touch(ctrl, false))
        assertEquals(false, keys.touch(shift, false))
        assertFalse(keys.any)
    }

    @Test fun switchingModeClearsPressedStateNotThePreference() {
        keys.touch(win, true)
        keys.changeMode(false)
        assertFalse(keys.any)
        keys.touch(ctrl, true)
        keys.reset()
        assertFalse(keys.tapToLock)
        assertFalse(keys.any)
        keys.touch(shift, true)
        keys.changeMode(true)
        assertNull(keys.touch(shift, false))
        assertFalse(keys.any)
    }
}
