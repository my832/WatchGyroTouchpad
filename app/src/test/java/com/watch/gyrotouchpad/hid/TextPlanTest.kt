package com.watch.gyrotouchpad.hid

import org.junit.Assert.*
import org.junit.Test

class TextPlanTest {
    @Test fun allPrintableEnglishCharactersProduceRealKeys() {
        val plan = TextPlan.prepare((' '..'~').joinToString(""))
        assertTrue(plan.valid)
        assertEquals(95, plan.keys.size)
        assertTrue(plan.keys.all { HidKeyMapper.toHidKeyUsage(it.first).toInt() != 0 })
        assertFalse(plan.containsControl)
    }
    @Test fun invalidInputNeverSendsAnEnglishPrefix() {
        val plan = TextPlan.prepare("ABC你好")
        assertFalse(plan.valid)
        assertEquals(3, plan.invalidAt)
        assertTrue(plan.keys.isEmpty())
        assertEquals("ABC你好", plan.unsent(0))
        assertFalse(TextPlan.prepare("not\u0000text").valid)
        assertFalse(TextPlan.prepare("").valid)
    }
    @Test fun newlineAndTabAreVisibleToTheConfirmationDialog() {
        val plan = TextPlan.prepare("Az\r\nX\t9\r")
        assertEquals("Az\nX\t9\n", plan.text)
        assertTrue(plan.valid)
        assertTrue(plan.containsControl)
        assertEquals('A'.code to HidKeyMapper.MOD_SHIFT, plan.keys[0])
        assertEquals('Z'.code to 0, plan.keys[1])
        assertEquals(0x0D to 0, plan.keys[2])
        assertEquals(0x09 to 0, plan.keys[4])
    }
    @Test fun interruptedTransferKeepsOnlyTheUnconfirmedSuffix() {
        val plan = TextPlan.prepare("Bookkeeper")
        assertEquals("kkeeper", plan.unsent(3))
        assertEquals("", plan.unsent(999))
        assertEquals("Bookkeeper", plan.unsent(-1))
    }
    @Test fun transferHasBoundedLengthWithoutSilentTruncation() {
        assertTrue(TextPlan.prepare("a".repeat(TextPlan.LIMIT)).valid)
        val long = TextPlan.prepare("a".repeat(TextPlan.LIMIT + 1))
        assertFalse(long.valid)
        assertTrue(long.keys.isEmpty())
        assertEquals(TextPlan.LIMIT + 1, long.text.length)
    }
}
