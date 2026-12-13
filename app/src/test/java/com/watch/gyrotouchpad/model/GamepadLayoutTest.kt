package com.watch.gyrotouchpad.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GamepadLayoutTest {
    @Test
    fun gameLayoutsHaveDistinctControlsAndSurviveSaving() {
        val layouts = (5..14).map { id ->
            val controls = GamepadControlItem.profileDefaults(id)
            assertEquals(1, controls.count { it.kind == GamepadControlKind.JOYSTICK })
            assertEquals(controls.size, controls.distinctBy { it.id }.size)
            assertTrue(controls.all { it.label.isNotBlank() && it.xRatio in 0f..1f && it.yRatio in 0f..1f })
            val stored = GamepadLayoutSerializer.serialize(controls)
            assertEquals(controls, GamepadLayoutSerializer.deserialize(stored))
            stored
        }
        assertEquals(10, layouts.distinct().size)
    }


    @Test
    fun defaultControlsContain12DistinctValidControls() {
        val defaults = GamepadControlItem.defaultControls()
        assertEquals(12, defaults.size)
        assertEquals(12, defaults.map { it.id }.toSet().size)
        assertTrue(defaults.any { it.kind == GamepadControlKind.JOYSTICK })
        assertTrue(defaults.all { it.xRatio in 0.05f..0.95f && it.yRatio in 0.05f..0.95f })
        assertTrue(defaults.all { it.scale == 1.0f })
    }

    @Test
    fun serializerPreservesCustomNamesPositionsAndScales() {
        val modified = GamepadControlItem.defaultControls().map { item ->
            when (item.id) {
                "btn_a" -> item.copy(label = "跳跃\n空格", xRatio = 0.82f, yRatio = 0.74f, scale = 1.45f)
                "l1" -> item.copy(label = "疾跑\\冲刺", xRatio = 0.19f, yRatio = 0.18f, scale = 0.75f)
                else -> item
            }
        }

        val serialized = GamepadLayoutSerializer.serialize(modified)
        val restored = GamepadLayoutSerializer.deserialize(serialized)

        assertNotNull(restored)
        assertEquals(modified.size, restored!!.size)

        val btnA = restored.first { it.id == "btn_a" }
        assertEquals("跳跃\n空格", btnA.label)
        assertEquals(0.82f, btnA.xRatio, 0.0001f)
        assertEquals(0.74f, btnA.yRatio, 0.0001f)
        assertEquals(1.45f, btnA.scale, 0.0001f)

        val l1 = restored.first { it.id == "l1" }
        assertEquals("疾跑\\冲刺", l1.label)
        assertEquals(0.75f, l1.scale, 0.0001f)
    }

    @Test
    fun deserializerClampsOutOfRangeValues() {
        val dirty = "btn_a\tJump\tKEY_BUTTON\tCIRCLE\t1.5\t-0.2\t3.2\t52\t52\t32\t1\t#0D3326\t#34D399"
        val restored = GamepadLayoutSerializer.deserialize(dirty)
        assertNotNull(restored)
        assertEquals(1, restored!!.size)
        val item = restored.first()
        assertEquals(0.96f, item.xRatio, 0.0001f)
        assertEquals(0.05f, item.yRatio, 0.0001f)
        assertEquals(GamepadControlItem.MAX_SCALE, item.scale, 0.0001f)
    }

    @Test
    fun customButtonAndKeyPresetsRoundTripCleanly() {
        val custom = GamepadControlItem(
            id = "custom_101",
            label = "治疗\nH",
            kind = GamepadControlKind.KEY_BUTTON,
            shape = GamepadControlShape.ROUND_RECT,
            xRatio = 0.42f,
            yRatio = 0.30f,
            scale = 1.2f,
            baseWidthDp = 68f,
            baseHeightDp = 40f,
            vkCode = 'H'.code,
            gamepadBit = 0,
            bgColorHex = "#0D3326",
            accentColorHex = "#34D399"
        )
        val combined = GamepadControlItem.defaultControls() + custom
        val restored = GamepadLayoutSerializer.deserialize(GamepadLayoutSerializer.serialize(combined))

        assertNotNull(restored)
        assertEquals(13, restored!!.size)
        val restoredCustom = restored.first { it.id == "custom_101" }
        assertEquals("治疗\nH", restoredCustom.label)
        assertEquals('H'.code, restoredCustom.vkCode)
        assertEquals(0, restoredCustom.gamepadBit)
        assertEquals(GamepadControlShape.ROUND_RECT, restoredCustom.shape)
        assertTrue(GamepadKeyPresets.allOptions.any { it.vkCode == 'H'.code })
        assertTrue(GamepadKeyPresets.allOptions.any { it.kind == GamepadControlKind.MOUSE_LEFT })
        assertTrue(GamepadKeyPresets.allOptions.any { it.kind == GamepadControlKind.MOUSE_RIGHT })
    }
}
