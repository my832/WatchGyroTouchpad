package com.watch.gyrotouchpad.ui

import org.junit.Assert.*
import org.junit.Test

class TouchTrailTest {
    private val line = TouchTrail(1f)

    @Test fun keepsTheLatestPointsInDrawingOrder() {
        repeat(200) { i -> line.append(i.toFloat(), i * 2f, i.toLong()) }
        assertEquals(TouchTrail.CAPACITY, line.size)
        repeat(line.size) { i ->
            assertEquals((200 - line.size + i).toFloat(), line.x(i), 0f)
            assertEquals(2f * line.x(i), line.y(i), 0f)
        }
    }

    @Test fun ignoresNoiseAndOutOfOrderEvents() {
        assertTrue(line.append(2f, 3f, 5))
        assertFalse(line.append(2.1f, 3.1f, 6))
        assertFalse(line.append(20f, 30f, 4))
        assertEquals(1, line.size)
    }

    @Test fun fadesAndStopsAfterIdle() {
        line.append(7f, 9f, 10)
        assertEquals(1f, line.strength(0, 10), .001f)
        assertEquals(.5f, line.strength(0, 10 + TouchTrail.LIFE_MS / 2), .001f)
        line.trim(10 + TouchTrail.LIFE_MS)
        assertEquals(0, line.size)
    }

    @Test fun doesNotBridgeSeparateFingersOrPauses() {
        line.append(0f, 0f, 0)
        line.append(10f, 20f, 6)
        line.clear()
        line.append(350f, 200f, 8)
        assertEquals(1, line.size)
        line.append(5f, 0f, 8 + TouchTrail.LIFE_MS)
        assertEquals(1, line.size)
        assertEquals(5f, line.x(0), 0f)
    }
}
