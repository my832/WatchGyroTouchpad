package com.watch.gyrotouchpad.model

import com.watch.gyrotouchpad.model.TrackpadGesture.Action
import org.junit.Assert.assertEquals
import org.junit.Test

class TrackpadGestureTest {
    private val gesture = TrackpadGesture()
    private fun begin(shortcuts: Boolean = true, tap: Boolean = true) =
        gesture.begin(12f, 20f, 90f, 1000L, tap, shortcuts)
    private fun move(x: Float = 12f, y: Float = 20f, span: Float = 90f, t: Long = 1020L) =
        gesture.move(x, y, span, t, 5)

    @Test fun twoFingerTapOnlyFiresOnce() {
        begin()
        assertEquals(Action.NONE, move(x = 15f, y = 18f))
        assertEquals(Action.RIGHT_CLICK, gesture.end(1120))
        assertEquals(Action.NONE, gesture.end(1140))
    }

    @Test fun neverContextClickAfterLongPressOrJoiningExistingDrag() {
        begin()
        assertEquals(Action.NONE, gesture.end(1320))
        begin(tap = false)
        assertEquals(Action.NONE, gesture.end(1040))
        begin()
        move(x = 21f)
        assertEquals(Action.NONE, gesture.end(1060))
    }

    @Test fun scrollPicksVerticalTravelRatherThanRadialNoise() {
        begin()
        assertEquals(Action.SCROLL, move(y = 47f, span = 98f))
        assertEquals(2, gesture.notches)
        assertEquals(Action.NONE, move(y = 49f, span = 150f))
        assertEquals(Action.SCROLL, move(y = 28f, span = 174f))
        assertEquals(-1, gesture.notches)
        assertEquals(Action.NONE, gesture.end(1220))
    }

    @Test fun pinchLocksOutScrollingAndIsRateLimited() {
        begin()
        assertEquals(Action.ZOOM_IN, move(span = 110f))
        assertEquals(Action.NONE, move(y = 119f, span = 145f, t = 1040))
        assertEquals(Action.ZOOM_IN, move(y = 123f, span = 144f, t = 1130))
        assertEquals(Action.ZOOM_OUT, move(y = 133f, span = 92f, t = 1230))
        assertEquals(Action.NONE, gesture.end(1240))
    }

    @Test fun twoFingerSwipeChangesOnlyOnePage() {
        begin()
        assertEquals(Action.NONE, move(x = 42f))
        assertEquals(Action.BACK, move(x = 89f))
        assertEquals(Action.NONE, move(x = 180f))
        assertEquals(Action.NONE, move(x = -105f))
        assertEquals(Action.NONE, gesture.end(1260))
        begin()
        assertEquals(Action.FORWARD, move(x = -65f))
    }

    @Test fun thirdFingerOrCancellationCannotLatchKeys() {
        begin()
        gesture.cancel()
        assertEquals(Action.NONE, move(x = 90f, span = 170f))
        assertEquals(Action.NONE, gesture.end(1050))
        begin()
        assertEquals(Action.RIGHT_CLICK, gesture.end(1080))
    }

    @Test fun shortcutsOffDoesNotDisableNativeScrolling() {
        begin(shortcuts = false)
        assertEquals(Action.NONE, move(x = 90f))
        assertEquals(Action.NONE, move(span = 148f))
        assertEquals(Action.SCROLL, move(y = 35f))
        assertEquals(Action.NONE, gesture.end(1040))
    }
}
