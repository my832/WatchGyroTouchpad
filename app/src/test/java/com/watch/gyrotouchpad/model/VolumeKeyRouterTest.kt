package com.watch.gyrotouchpad.model

import com.watch.gyrotouchpad.model.VolumeKeyRouter.Action
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VolumeKeyRouterTest {
    private val keys = VolumeKeyRouter()

    private fun down(
        up: Boolean = true,
        time: Long = 42,
        repeats: Int = 0,
        mode: VolumeKeyMode = VolumeKeyMode.MOUSE_BUTTONS,
        device: HidDeviceType = HidDeviceType.COMBO_KB_MOUSE,
        active: Boolean = true,
        connected: Boolean = true
    ) = keys.down(up, time, repeats, mode, device, active, connected)

    @Test fun volumeUpClicksLeftAndVolumeDownClicksRightIndependently() {
        assertEquals(Action.LEFT_CLICK, down())
        assertEquals(Action.RIGHT_CLICK, down(up = false))
        assertTrue(keys.release(false, 42))
        assertTrue(keys.release(true, 42))
        assertFalse(keys.release(true, 42))
    }

    @Test fun longPressAndDuplicateDownDoNotRepeatClicks() {
        assertEquals(Action.LEFT_CLICK, down())
        assertEquals(Action.CONSUME, down())
        for (n in 1..30) assertEquals(Action.CONSUME, down(repeats = n))
        assertTrue(keys.release(true, 42))
        assertEquals(Action.LEFT_CLICK, down(time = 56))
    }

    @Test fun systemBehaviorForInactivePagesAndUnboundKeys() {
        for (mode in VolumeKeyMode.entries) {
            for (up in listOf(true, false)) {
                if (mode != VolumeKeyMode.MOUSE_BUTTONS) {
                    assertEquals(Action.PASS, down(up, mode = mode, connected = false))
                }
                assertEquals(Action.PASS, down(up, mode = mode, active = false))
                assertEquals(Action.PASS, down(up, mode = VolumeKeyMode.OFF))
                assertFalse(keys.release(up, 42))
            }
        }
        assertEquals(VolumeKeyMode.OFF, TouchpadSettings().volumeKeyMode)
    }

    @Test fun capturedPressRetainsOwnershipDespiteModeChangeOrDisconnect() {
        assertEquals(Action.RIGHT_CLICK, down(false))
        assertEquals(Action.CONSUME, down(false, repeats = 1, mode = VolumeKeyMode.OFF, connected = false))
        assertTrue(keys.release(false, 42))
    }

    @Test fun existingSystemPressCannotBeClaimedAfterReconnect() {
        assertEquals(Action.PASS, down(mode = VolumeKeyMode.OFF, connected = false))
        assertEquals(Action.PASS, down(repeats = 1))
        assertFalse(keys.release(true, 42))
    }

    @Test fun offlineMouseShowsOneWarningAndNeverChangesSystemVolume() {
        for (up in listOf(true, false)) {
            assertEquals(Action.NOT_CONNECTED, down(up = up, connected = false))
            assertEquals(Action.CONSUME, down(up = up, connected = false, repeats = 1))
            assertEquals(Action.CONSUME, down(up = up, connected = true, repeats = 2))
            assertTrue(keys.release(up, 42))
        }
        assertEquals(Action.LEFT_CLICK, down(time = 67))
    }

    @Test fun inactiveMouseKeysRemainLocalEvenWithoutAHost() {
        assertEquals(Action.PASS, down(connected = false, active = false))
        assertFalse(keys.release(true, 42))
    }

    @Test fun missingOrLateKeyUpDoesNotAffectNextPress() {
        assertEquals(Action.LEFT_CLICK, down())
        assertEquals(Action.LEFT_CLICK, down(time = 75))
        assertFalse(keys.release(true, 42))
        assertTrue(keys.release(true, 75))
        assertEquals(Action.RIGHT_CLICK, down(false))
        keys.reset()
        assertFalse(keys.release(false, 42))
    }

    @Test fun existingMediaAndPresenterModesRetainTheirBindings() {
        assertEquals(Action.VOLUME_UP, down(mode = VolumeKeyMode.PC_VOLUME))
        assertEquals(Action.VOLUME_DOWN, down(false, mode = VolumeKeyMode.PC_VOLUME))
        assertEquals(Action.PREVIOUS_SLIDE, down(time = 50, mode = VolumeKeyMode.PPT_SLIDES))
        assertEquals(Action.NEXT_SLIDE, down(false, time = 50, mode = VolumeKeyMode.PPT_SLIDES))
    }

    @Test fun onlySendReportsSupportedByTheSelectedDevice() {
        for (mode in VolumeKeyMode.entries) {
            val expected = if (mode == VolumeKeyMode.MOUSE_BUTTONS) Action.UNSUPPORTED_DEVICE else Action.PASS
            assertEquals(expected, down(mode = mode, device = HidDeviceType.TOUCHSCREEN))
            assertEquals(expected == Action.UNSUPPORTED_DEVICE, keys.release(true, 42))
        }
        assertEquals(Action.PASS, down(mode = VolumeKeyMode.PC_VOLUME, device = HidDeviceType.GAMEPAD))
        assertEquals(Action.PASS, down(mode = VolumeKeyMode.PPT_SLIDES, device = HidDeviceType.GAMEPAD))
        assertEquals(Action.LEFT_CLICK, down(device = HidDeviceType.GAMEPAD))
        assertEquals(Action.RIGHT_CLICK, down(false, device = HidDeviceType.GAMEPAD))
    }
}
