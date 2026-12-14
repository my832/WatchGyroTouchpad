package com.watch.gyrotouchpad.hid

/**
 * Main-thread ordering of keyboard actions. A tap owns its release; the next action cannot
 * alter it. Snapshot held keys NOW, not in a delayed callback after the user has moved on.
 * The transport callback indicates Android accepted this report, not remote app behavior.
 */
internal class ShortcutSender(
    private val send: (Int, ByteArray, (Boolean) -> Unit) -> Unit,
    private val schedule: (Long, () -> Unit) -> Unit
) {
    private class Action(val id: Int, val down: ByteArray, val restore: ByteArray?)
    private val queue = ArrayDeque<Action>()
    private var current: Action? = null
    private var keyboardActive = false
    val busy get() = current != null

    fun tap(vk: Int, mods: Int, held: Set<Int>) {
        val consumer = if (mods == 0) HidKeyMapper.toConsumerUsage(vk) else null
        if (consumer != null) {
            val code = byteArrayOf(consumer.toByte(), (consumer ushr 8).toByte())
            enqueue(Action(HidKeyMapper.REPORT_ID_MEDIA, code, ByteArray(2)))
        } else {
            val down = HidKeyMapper.heldReport(held, vk, mods)
            val restore = HidKeyMapper.heldReport(held)
            enqueue(Action(HidKeyMapper.REPORT_ID_KEYBOARD, down, restore))
        }
    }

    fun state(held: Set<Int>) {
        enqueue(Action(HidKeyMapper.REPORT_ID_KEYBOARD, HidKeyMapper.heldReport(held), null))
    }

    private fun enqueue(action: Action) {
        // Do not replay a long backlog after a stalled transport. Never drop a release.
        if (queue.size >= 48) {
            if (action.restore != null) return
            queue.clear()
        }
        queue.addLast(action)
        next()
    }

    private fun next() {
        if (busy) return
        val action = queue.removeFirstOrNull() ?: return
        current = action
        if (action.id == HidKeyMapper.REPORT_ID_KEYBOARD) keyboardActive = true
        send(action.id, action.down) { accepted ->
            if (current !== action) return@send
            when {
                action.restore == null && accepted -> finish(action, action.down)
                action.restore == null -> retryState(action)
                !accepted -> restore(action, retry = true)
                else -> schedule(if (action.id == HidKeyMapper.REPORT_ID_MEDIA) 8L else 25L) {
                    restore(action, retry = true)
                }
            }
        }
    }

    private fun retryState(action: Action) {
        schedule(10L) {
            if (current !== action) return@schedule
            send(action.id, action.down) { accepted ->
                if (current !== action) return@send
                if (accepted) finish(action, action.down) else reset(release = true)
            }
        }
    }

    private fun restore(action: Action, retry: Boolean) {
        if (current !== action) return
        val report = checkNotNull(action.restore)
        send(action.id, report) { accepted ->
            if (current !== action) return@send
            when {
                accepted -> finish(action, report)
                retry -> schedule(10L) { restore(action, retry = false) }
                else -> reset(release = true)
            }
        }
    }

    private fun finish(action: Action, report: ByteArray) {
        if (action.id == HidKeyMapper.REPORT_ID_KEYBOARD) {
            keyboardActive = report.any { it != 0.toByte() }
        }
        current = null
        next()
    }

    // Invalidate all timers, including delayed releases that belonged to another session.
    fun reset(release: Boolean) {
        val media = current?.id == HidKeyMapper.REPORT_ID_MEDIA
        queue.clear()
        current = null
        if (release && keyboardActive) send(HidKeyMapper.REPORT_ID_KEYBOARD, ByteArray(8)) {}
        if (release && media) send(HidKeyMapper.REPORT_ID_MEDIA, ByteArray(2)) {}
        keyboardActive = false
    }
}
