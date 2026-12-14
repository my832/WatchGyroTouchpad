package com.watch.gyrotouchpad.hid

import com.watch.gyrotouchpad.model.HidDeviceType
import com.watch.gyrotouchpad.model.VolumeKeyMode
import com.watch.gyrotouchpad.model.VolumeKeyRouter
import com.watch.gyrotouchpad.model.VolumeKeyRouter.Action
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VolumeMouseSenderTest {
    private val keys = VolumeKeyRouter()
    private var touch = 0
    private var failures = 0
    private val reports = mutableListOf<ByteArray>()
    private val callbacks = ArrayDeque<(Boolean) -> Unit>()
    private val clock = ArrayDeque<() -> Unit>()
    private val sender = VolumeMouseSender(
        heldButtons = { touch },
        send = { id, bytes, result ->
            assertEquals(1, id)
            assertEquals(4, bytes.size)
            reports += bytes
            callbacks.addLast(result)
        },
        schedule = { delay, run ->
            assertTrue(delay in 1L..50L)
            clock.addLast(run)
        }
    )

    private fun key(up: Boolean, device: HidDeviceType = HidDeviceType.COMBO_KB_MOUSE) {
        val action = keys.down(up, 10, 0, VolumeKeyMode.MOUSE_BUTTONS, device, true, true)
        sender.click(action) { failures++ }
        assertEquals(Action.CONSUME, keys.down(up, 10, 1, VolumeKeyMode.MOUSE_BUTTONS, device, true, true))
        assertTrue(keys.release(up, 10))
    }

    private fun finishPulse() {
        callbacks.removeFirst()(true)
        clock.removeFirst()()
        callbacks.removeFirst()(true)
    }

    private fun assertButtons(vararg expected: Int) {
        assertEquals(expected.size, reports.size)
        expected.forEachIndexed { index, mask ->
            assertArrayEquals(byteArrayOf(mask.toByte(), 0, 0, 0), reports[index])
        }
    }

    @Test fun actualVolumeBindingsEmitLeftThenRightWithReleaseAndNoMediaReport() {
        key(true)
        key(false)
        assertButtons(1)
        finishPulse()
        finishPulse()
        assertButtons(1, 0, 2, 0)
        assertEquals(0, sender.mask)
        assertEquals(0, failures)
    }

    @Test fun rapidSameButtonClicksAreSeparatedEvenBeforeFirstRelease() {
        repeat(3) { key(false, HidDeviceType.GAMEPAD) }
        repeat(3) { finishPulse() }
        assertButtons(2, 0, 2, 0, 2, 0)
    }

    @Test fun clicksPreserveHeldTouchButtonsDuringMovementAndRelease() {
        touch = 4
        key(true)
        assertArrayEquals(byteArrayOf(5, 9, -2, 1), HidKeyMapper.buildMouseReport(touch or sender.mask, 9, -2, 1))
        finishPulse()
        assertButtons(5, 4)
        assertEquals(0, failures)
    }

    @Test fun sameButtonDragIsNeverReleasedByVolumeClick() {
        touch = 2
        key(false)
        assertButtons()
        assertEquals(1, failures)
    }

    @Test fun disconnectInvalidatesScheduledReleaseAndQueuedPressForPreviousHost() {
        key(true)
        key(false)
        callbacks.removeFirst()(true)
        sender.reset(release = false)
        key(false)
        clock.removeFirst()()
        finishPulse()
        assertButtons(1, 2, 0)
    }

    @Test fun pauseReleasesOnlyActiveClickAndInvalidatesLateAcceptance() {
        key(true)
        key(false)
        sender.reset(release = true)
        callbacks.removeFirst()(true)
        callbacks.removeFirst()(true)
        assertButtons(1, 0)
        assertTrue(clock.isEmpty())
        assertEquals(0, sender.mask)
    }

    @Test fun rejectedPressClearsMaskAndDoesNotScheduleAnExtraClick() {
        key(true)
        callbacks.removeFirst()(false)
        callbacks.removeFirst()(true)
        assertButtons(1, 0)
        assertEquals(0, sender.mask)
        assertTrue(clock.isEmpty())
        assertEquals(1, failures)
    }

    @Test fun rejectedReleaseGetsOneRetryNeverAnotherPress() {
        key(false)
        callbacks.removeFirst()(true)
        clock.removeFirst()()
        callbacks.removeFirst()(false)
        clock.removeFirst()()
        callbacks.removeFirst()(false)
        assertButtons(2, 0, 0)
        assertEquals(1, failures)
        assertTrue(clock.isEmpty())
    }
}
