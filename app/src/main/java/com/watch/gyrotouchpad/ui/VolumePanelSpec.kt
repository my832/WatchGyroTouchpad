package com.watch.gyrotouchpad.ui

import com.watch.gyrotouchpad.model.HidDeviceType
import com.watch.gyrotouchpad.model.VolumeKeyMode

/** The visible choices mirror the four persistent bindings, not the on-screen mouse pad. */
internal object VolumePanelSpec {
    data class Choice(val title: String, val detail: String)

    fun choice(mode: VolumeKeyMode): Choice = when (mode) {
        VolumeKeyMode.OFF -> Choice("系统默认", "调节本机音量")
        VolumeKeyMode.PC_VOLUME -> Choice("电脑音量", "＋ 增大　－ 减小")
        VolumeKeyMode.PPT_SLIDES -> Choice("PPT 翻页", "＋ 上一页　－ 下一页")
        VolumeKeyMode.MOUSE_BUTTONS -> Choice("鼠标按键", "＋ 左键　－ 右键")
    }

    fun help(mode: VolumeKeyMode, connected: HidDeviceType?, configured: HidDeviceType): String {
        val device = connected ?: configured
        if (device == HidDeviceType.TOUCHSCREEN) return "使用电脑功能，请先切换到键鼠遥控。"
        if (device == HidDeviceType.GAMEPAD) return "电脑音量和翻页需切换到键鼠遥控。"
        if (connected != null) return "在控制页生效，切到后台恢复本机音量。"
        return when (mode) {
            VolumeKeyMode.OFF -> "系统默认只调本机音量。遥控需连接电脑。"
            VolumeKeyMode.PC_VOLUME, VolumeKeyMode.PPT_SLIDES -> "连接电脑后生效，当前仍调节本机音量。"
            VolumeKeyMode.MOUSE_BUTTONS -> "连接电脑后才能点击，断开时不改本机音量。"
        }
    }

    /** Two columns keep all choices on short screens. Never shrink large text to make it fit. */
    fun columns(widthDp: Int, heightDp: Int, fontScale: Float): Int =
        if (widthDp > heightDp && widthDp >= 440 && fontScale <= 1.3f) 2 else 1
}
