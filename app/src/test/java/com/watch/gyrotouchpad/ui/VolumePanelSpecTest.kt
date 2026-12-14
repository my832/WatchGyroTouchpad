package com.watch.gyrotouchpad.ui

import com.watch.gyrotouchpad.model.HidDeviceType
import com.watch.gyrotouchpad.model.VolumeKeyMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VolumePanelSpecTest {
    private val combo = HidDeviceType.COMBO_KB_MOUSE
    private fun offline(mode: VolumeKeyMode) = VolumePanelSpec.help(mode, null, combo)

    @Test fun eachSettingHasItsOwnLabelAndNoInvertedDirections() {
        val items = VolumeKeyMode.entries.map(VolumePanelSpec::choice)
        assertEquals(4, items.map { it.title }.distinct().size)
        assertEquals("＋ 左键　－ 右键", VolumePanelSpec.choice(VolumeKeyMode.MOUSE_BUTTONS).detail)
        assertEquals("＋ 上一页　－ 下一页", VolumePanelSpec.choice(VolumeKeyMode.PPT_SLIDES).detail)
    }

    @Test fun hintsExplainOfflineBehaviorForEveryMode() {
        assertTrue(offline(VolumeKeyMode.OFF).contains("只调本机"))
        assertTrue(offline(VolumeKeyMode.PC_VOLUME).contains("仍调节本机"))
        assertTrue(offline(VolumeKeyMode.PPT_SLIDES).contains("仍调节本机"))
        assertTrue(offline(VolumeKeyMode.MOUSE_BUTTONS).contains("不改本机"))
        for (mode in VolumeKeyMode.entries) assertTrue(offline(mode).contains("连接电脑"))
    }

    @Test fun actualDescriptorTakesPriorityOverSavedDevice() {
        val mouse = VolumeKeyMode.MOUSE_BUTTONS
        assertFalse(VolumePanelSpec.help(mouse, combo, HidDeviceType.TOUCHSCREEN).contains("切换到键鼠"))
        assertTrue(VolumePanelSpec.help(mouse, HidDeviceType.TOUCHSCREEN, combo).contains("切换到键鼠"))
        assertTrue(VolumePanelSpec.help(mouse, HidDeviceType.GAMEPAD, combo).contains("音量和翻页"))
    }

    @Test fun compactLandscapeGridAndScrollableSingleColumn() {
        assertEquals(2, VolumePanelSpec.columns(545, 304, 1f))
        assertEquals(2, VolumePanelSpec.columns(880, 390, 1f))
        assertEquals(1, VolumePanelSpec.columns(350, 760, 1f))
        assertEquals(1, VolumePanelSpec.columns(165, 165, 1f))
        assertEquals(1, VolumePanelSpec.columns(545, 304, 2f))
    }
}
