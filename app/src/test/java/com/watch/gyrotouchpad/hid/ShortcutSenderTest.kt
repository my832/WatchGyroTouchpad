package com.watch.gyrotouchpad.hid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShortcutSenderTest {
    private val wire = mutableListOf<List<Int>>()
    private val ack = ArrayDeque<(Boolean) -> Unit>()
    private val timers = ArrayDeque<() -> Unit>()
    private val sender = ShortcutSender(
        send = { id, report, callback ->
            wire.add(listOf(id) + report.map { it.toInt() and 255 })
            ack.addLast(callback)
        },
        schedule = { _, block -> timers.addLast(block) }
    )
    private fun next(ok: Boolean = true) {
        if (ack.isNotEmpty()) ack.removeFirst()(ok) else timers.removeFirst()()
    }
    private fun drain() {
        var guard = 512
        while (ack.isNotEmpty() || timers.isNotEmpty()) {
            assertTrue(guard-- > 0)
            next()
        }
        assertFalse(sender.busy)
    }
    private fun frame(mod: Int = 0, key: Int = 0) = listOf(2, mod, 0, key, 0, 0, 0, 0, 0)

    @Test fun fiveImmediateRepeatsEachHaveTheirOwnRelease() {
        repeat(5) { sender.tap('Z'.code, HidKeyMapper.MOD_CTRL, emptySet()) }
        assertEquals(listOf(frame(1, 29)), wire)
        drain()
        assertEquals(List(5) { listOf(frame(1, 29), frame()) }.flatten(), wire)
    }

    @Test fun mixedShortcutsRestoreSnapshotEvenWhenTheNextTouchAlreadyChangedIt() {
        val held = linkedSetOf(0x10)
        sender.state(held)
        sender.tap('S'.code, HidKeyMapper.MOD_CTRL, held)
        sender.tap(0x09, HidKeyMapper.MOD_ALT, held)
        held.clear()
        sender.state(held)
        sender.tap('D'.code, HidKeyMapper.MOD_WIN, held)
        drain()
        assertEquals(listOf(frame(2), frame(3, 22), frame(2), frame(6, 43), frame(2),
            frame(), frame(8, 7), frame()), wire)
    }

    @Test fun releasingRightDoesNotReleaseLeftAndViceVersa() {
        val held = linkedSetOf(0x10, HidKeyMapper.VK_RSHIFT, 0x12, HidKeyMapper.VK_RALT)
        sender.state(held)
        for (key in listOf(0x10, HidKeyMapper.VK_RALT, HidKeyMapper.VK_RSHIFT, 0x12)) {
            held.remove(key)
            sender.state(held)
        }
        drain()
        assertEquals(listOf(0x66, 0x64, 0x24, 0x04, 0).map { frame(it) }, wire)
    }

    @Test fun aQuickKeyStatePairAfterATapCannotBeClearedByTheOldTimer() {
        sender.tap('T'.code, 1, emptySet())
        sender.state(setOf(0x11))
        sender.state(setOf(0x11, 'C'.code))
        sender.state(setOf(0x11))
        sender.state(emptySet())
        drain()
        assertEquals(listOf(frame(1, 23), frame(), frame(1), frame(1, 6), frame(1), frame()), wire)
    }

    @Test fun pauseDropsBacklogAndOldReleaseDoesNotReachNewActivation() {
        repeat(3) { sender.tap('T'.code, 1, emptySet()) }
        next()
        sender.reset(release = true)
        sender.state(setOf(0x12))
        drain()
        assertEquals(listOf(frame(1, 23), frame(), frame(4)), wire)
        sender.reset(release = true)
        drain()
        assertEquals(frame(), wire.last())
    }

    @Test fun disconnectDoesNotReplayAnOldShortcutOrTimerOnTheNextHost() {
        sender.state(setOf(0x11))
        sender.tap('Z'.code, 1, emptySet())
        sender.reset(release = false)
        sender.tap('S'.code, 1, emptySet())
        drain()
        assertEquals(listOf(frame(1), frame(1, 22), frame()), wire)
    }

    @Test fun retryFailedReleaseBeforeStartingTheNextChord() {
        sender.tap('Z'.code, 1, emptySet())
        sender.tap('S'.code, 1, emptySet())
        next()
        next()
        next(false)
        drain()
        assertEquals(listOf(frame(1, 29), frame(), frame(), frame(1, 22), frame()), wire)
    }

    @Test fun repeatedMediaPulsesDoNotReleaseLatchedKeys() {
        sender.state(setOf(0x11))
        repeat(2) { sender.tap(0xAF, 0, setOf(0x11)) }
        sender.state(emptySet())
        drain()
        assertEquals(listOf(frame(1), listOf(3, 233, 0), listOf(3, 0, 0),
            listOf(3, 233, 0), listOf(3, 0, 0), frame()), wire)
    }

    @Test fun nothingReplaysOnResetDuringPendingPressRetry() {
        sender.state(setOf(0x10))
        next(false)
        sender.reset(release = true)
        drain()
        assertEquals(listOf(frame(2), frame()), wire)
    }

    @Test fun rejectedTapIsNeverRetriedAsAnAdditionalClick() {
        sender.tap('X'.code, 1, emptySet())
        next(false)
        drain()
        assertEquals(listOf(frame(1, 27), frame()), wire)
    }
}
