package com.watch.gyrotouchpad.hid

import com.watch.gyrotouchpad.model.HidDeviceType
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class HidKeyMapperTest {

    @Test
    fun mapsVirtualKeysAndModifiersToHidReports() {
        // 'A' -> 0x04, 'Z' -> 0x1D
        assertEquals(0x04.toByte(), HidKeyMapper.toHidKeyUsage('A'.code))
        assertEquals(0x1D.toByte(), HidKeyMapper.toHidKeyUsage('Z'.code))
        // '1' -> 0x1E, '0' -> 0x27
        assertEquals(0x1E.toByte(), HidKeyMapper.toHidKeyUsage('1'.code))
        assertEquals(0x27.toByte(), HidKeyMapper.toHidKeyUsage('0'.code))
        // F1 -> 0x3A, F12 -> 0x45
        assertEquals(0x3A.toByte(), HidKeyMapper.toHidKeyUsage(0x70))
        assertEquals(0x45.toByte(), HidKeyMapper.toHidKeyUsage(0x7B))

        // Ctrl+Shift+S -> mod = 0x01 | 0x02 = 0x03, usage = 'S' (0x16)
        val report = HidKeyMapper.buildKeyboardReport(
            vkCode = 'S'.code,
            modifierMask = HidKeyMapper.MOD_CTRL or HidKeyMapper.MOD_SHIFT,
            pressed = true
        )
        assertArrayEquals(
            byteArrayOf(0x03, 0x00, 0x16, 0x00, 0x00, 0x00, 0x00, 0x00),
            report
        )

        // Released report is all zeros
        assertArrayEquals(
            ByteArray(8),
            HidKeyMapper.buildKeyboardReport('S'.code, HidKeyMapper.MOD_CTRL, pressed = false)
        )
    }

    @Test
    fun mapsMediaKeysToConsumerControlUsages() {
        assertEquals(0x00E9, HidKeyMapper.toConsumerUsage(0xAF)) // Vol Up
        assertEquals(0x00EA, HidKeyMapper.toConsumerUsage(0xAE)) // Vol Down
        assertEquals(0x00E2, HidKeyMapper.toConsumerUsage(0xAD)) // Mute
        assertEquals(0x00CD, HidKeyMapper.toConsumerUsage(0xB3)) // Play/Pause
        assertEquals(0x00B5, HidKeyMapper.toConsumerUsage(0xB0)) // Next
        assertEquals(0x00B6, HidKeyMapper.toConsumerUsage(0xB1)) // Prev
        assertEquals(0x0030, HidKeyMapper.toConsumerUsage(HidKeyMapper.VK_TV_POWER))
        assertEquals(0x65.toByte(), HidKeyMapper.toHidKeyUsage(0x5D))
        assertNull(HidKeyMapper.toConsumerUsage('A'.code))
    }

    @Test
    fun comboAndDeviceTypeDescriptorsMatchRecoveredBytes() {
        assertEquals(146, HidKeyMapper.COMBO_REPORT_DESCRIPTOR.size)
        assertEquals(50, HidKeyMapper.GAMEPAD_REPORT_DESCRIPTOR.size)
        assertEquals(79, HidKeyMapper.TOUCHSCREEN_REPORT_DESCRIPTOR.size)

        assertSame(HidKeyMapper.COMBO_REPORT_DESCRIPTOR, HidKeyMapper.descriptorFor(HidDeviceType.COMBO_KB_MOUSE))
        val gamepadWithMouse = HidKeyMapper.descriptorFor(HidDeviceType.GAMEPAD)
        assertEquals(104, gamepadWithMouse.size)
        assertEquals(
            HidKeyMapper.GAMEPAD_REPORT_DESCRIPTOR.toList(),
            gamepadWithMouse.take(HidKeyMapper.GAMEPAD_REPORT_DESCRIPTOR.size)
        )
        assertSame(HidKeyMapper.TOUCHSCREEN_REPORT_DESCRIPTOR, HidKeyMapper.descriptorFor(HidDeviceType.TOUCHSCREEN))
    }

    @Test
    fun buildsGamepadAndTouchscreenReportsWithClamping() {
        val gp = HidKeyMapper.buildGamepadReport(buttonMask = 0x15, axisX = 200, axisY = -200)
        assertArrayEquals(byteArrayOf(0x05, 127, (-127).toByte()), gp)

        // Touch down at (0.5, 0.5) => x=1920 (0x0780), y=1920 (0x0780)
        val touchDown = HidKeyMapper.buildTouchscreenReport(down = true, xNorm = 0.5f, yNorm = 0.5f)
        assertArrayEquals(
            byteArrayOf(0x01, 0x01, 0x80.toByte(), 0x07, 0x80.toByte(), 0x07, 0x01),
            touchDown
        )

        val touchUp = HidKeyMapper.buildTouchscreenReport(down = false, xNorm = 0f, yNorm = 1f)
        // y=3840 (0x0F00)
        assertArrayEquals(
            byteArrayOf(0x00, 0x01, 0x00, 0x00, 0x00, 0x0F, 0x00),
            touchUp
        )
    }
}
