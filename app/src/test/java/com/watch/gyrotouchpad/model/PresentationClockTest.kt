package com.watch.gyrotouchpad.model

import org.junit.Assert.*
import org.junit.Test

class PresentationClockTest {
    @Test fun pausedTimeIsExcludedEvenAcrossLongSleeps() {
        val clock = PresentationClock()
        clock.toggle(500)
        assertEquals("01:03", clock.display(63_510))
        clock.toggle(63_510)
        assertEquals("01:03", clock.display(1_000_000))
        clock.toggle(1_000_000)
        assertEquals("01:04", clock.display(1_001_000))
    }

    @Test fun cueIsOncePerRunAndResetPreservesTarget() {
        val clock = PresentationClock()
        clock.setTarget(3)
        clock.toggle(10)
        assertFalse(clock.consumeCue(180_009))
        assertTrue(clock.consumeCue(180_010))
        assertFalse(clock.consumeCue(180_011))
        clock.toggle(200_000)
        clock.toggle(201_000)
        assertFalse(clock.consumeCue(202_000))
        clock.reset()
        assertEquals("00:00", clock.display(222_000))
        assertEquals(3, clock.targetMinutes)
        clock.toggle(300_000)
        assertTrue(clock.consumeCue(481_000))
    }

    @Test fun countUpDoesNotPretendToKnowTheHostSlide() {
        val clock = PresentationClock()
        clock.toggle(0)
        assertFalse(clock.consumeCue(3600_000))
        assertEquals("01:01:08", clock.display(3_668_000))
        clock.setTarget(60)
        assertTrue(clock.consumeCue(3_668_000))
        clock.setTarget(0)
        assertFalse(clock.reached(3_668_001))
    }
}
