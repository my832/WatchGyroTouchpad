package com.watch.gyrotouchpad.hid

import com.watch.gyrotouchpad.model.HidDeviceType

/**
 * Windows Virtual-Key (VK) 与 USB HID 描述符、键盘/多媒体/手柄/触摸屏报文映射表：
 * - Combo (146B): Report ID 1 鼠标 (4B) + ID 2 键盘 (8B) + ID 3 Consumer 媒体 (2B)
 * - Gamepad: Report ID 4 游戏手柄 (3B: buttons + X + Y) + ID 1 相对鼠标
 * - Touchscreen (79B): Report ID 1 绝对坐标触摸屏 (7B: tip + id + X16 + Y16 + count)
 */
object HidKeyMapper {

    // 传入的 modifierMask 位定义（与 UdpMouseClient 一致）
    const val MOD_CTRL = 1
    const val MOD_ALT = 2
    const val MOD_SHIFT = 4
    const val MOD_WIN = 8

    // USB HID 键盘标准 Modifier 字节
    const val HID_MOD_LCTRL = 0x01
    const val HID_MOD_LSHIFT = 0x02
    const val HID_MOD_LALT = 0x04
    const val HID_MOD_LGUI = 0x08

    // The two physical Shift and Alt keys on the wide keyboard are independent.
    const val VK_RSHIFT = 0xA1
    const val VK_RALT = 0xA5

    // Report ID 分配
    const val REPORT_ID_MOUSE = 1
    const val REPORT_ID_KEYBOARD = 2
    const val REPORT_ID_MEDIA = 3
    const val REPORT_ID_GAMEPAD = 4
    const val REPORT_ID_TOUCH = 1
    const val VK_TV_POWER = 0xE0

    private const val TOUCH_LOGICAL_MAX = 3840 // 0x0F00 from base.apk descriptor

    // Report ID 1: 3 键相对鼠标、XY 位移和滚轮。
    private val MOUSE_REPORT_DESCRIPTOR = byteArrayOf(
        0x05, 0x01, 0x09, 0x02, 0xA1.toByte(), 0x01, 0x09, 0x01, 0xA1.toByte(), 0x00,
        0x85.toByte(), 0x01, 0x05, 0x09, 0x19, 0x01, 0x29, 0x03, 0x15, 0x00,
        0x25, 0x01, 0x95.toByte(), 0x03, 0x75, 0x01, 0x81.toByte(), 0x02, 0x95.toByte(), 0x01,
        0x75, 0x05, 0x81.toByte(), 0x03, 0x05, 0x01, 0x09, 0x30, 0x09, 0x31,
        0x09, 0x38, 0x15, 0x81.toByte(), 0x25, 0x7F, 0x75, 0x08, 0x95.toByte(), 0x03,
        0x81.toByte(), 0x06, 0xC0.toByte(), 0xC0.toByte()
    )

    // Report ID 2: 键盘与 LED。Report ID 3: 多媒体按键。
    val COMBO_REPORT_DESCRIPTOR = MOUSE_REPORT_DESCRIPTOR + byteArrayOf(
        0x05, 0x01, 0x09, 0x06, 0xA1.toByte(), 0x01, 0x85.toByte(), 0x02, 0x05, 0x07,
        0x19, 0xE0.toByte(), 0x29, 0xE7.toByte(), 0x15, 0x00, 0x25, 0x01, 0x75, 0x01,
        0x95.toByte(), 0x08, 0x81.toByte(), 0x02, 0x95.toByte(), 0x01, 0x75, 0x08, 0x81.toByte(), 0x03,
        0x95.toByte(), 0x05, 0x75, 0x01, 0x05, 0x08, 0x19, 0x01, 0x29, 0x05,
        0x91.toByte(), 0x02, 0x95.toByte(), 0x01, 0x75, 0x03, 0x91.toByte(), 0x03, 0x95.toByte(), 0x06,
        0x75, 0x08, 0x15, 0x00, 0x25, 0x65, 0x05, 0x07, 0x19, 0x00,
        0x29, 0x65, 0x81.toByte(), 0x00, 0xC0.toByte(),
        0x05, 0x0C, 0x09, 0x01, 0xA1.toByte(), 0x01, 0x85.toByte(), 0x03, 0x1A, 0x00,
        0x00, 0x2A, 0x9C.toByte(), 0x02, 0x16, 0x00, 0x00, 0x26, 0x9C.toByte(), 0x02,
        0x75, 0x10, 0x95.toByte(), 0x01, 0x81.toByte(), 0x00, 0xC0.toByte()
    )

    /**
     * 从 base.apk (HidDescriptor.java) 提取的 50 字节游戏手柄描述符 (Report ID 4)
     */
    val GAMEPAD_REPORT_DESCRIPTOR = byteArrayOf(
        0x05, 0x01, 0x09, 0x05, 0xA1.toByte(), 0x01, 0x85.toByte(), 0x04, 0xA1.toByte(), 0x00,
        0x05, 0x09, 0x19, 0x01, 0x29, 0x04, 0x15, 0x00, 0x25, 0x01, 0x75, 0x01, 0x95.toByte(), 0x04, 0x81.toByte(), 0x02,
        0x75, 0x04, 0x95.toByte(), 0x01, 0x81.toByte(), 0x03,
        0x05, 0x01, 0x09, 0x30, 0x09, 0x31, 0x15, 0x81.toByte(), 0x25, 0x7F, 0x75, 0x08, 0x95.toByte(), 0x02, 0x81.toByte(), 0x02,
        0xC0.toByte(), 0xC0.toByte()
    )
    private val GAMEPAD_WITH_MOUSE_DESCRIPTOR = GAMEPAD_REPORT_DESCRIPTOR + MOUSE_REPORT_DESCRIPTOR

    /**
     * 从 base.apk (HidDescriptor.java) 提取的 79 字节触摸屏描述符 (Report ID 1)
     */
    val TOUCHSCREEN_REPORT_DESCRIPTOR = byteArrayOf(
        0x05, 0x0D, 0x09, 0x04, 0xA1.toByte(), 0x01, 0x85.toByte(), 0x01, 0x09, 0x22, 0xA1.toByte(), 0x00,
        0x09, 0x42, 0x15, 0x00, 0x25, 0x01, 0x75, 0x01, 0x95.toByte(), 0x01, 0x81.toByte(), 0x02,
        0x95.toByte(), 0x07, 0x81.toByte(), 0x03,
        0x25, 0x08, 0x75, 0x08, 0x09, 0x51, 0x95.toByte(), 0x01, 0x81.toByte(), 0x02,
        0x05, 0x01, 0x26, 0x00, 0x0F, 0x75, 0x10, 0x95.toByte(), 0x01, 0x09, 0x30, 0x35, 0x00, 0x46, 0x00, 0x00, 0x81.toByte(), 0x02,
        0x09, 0x31, 0x46, 0x00, 0x00, 0x81.toByte(), 0x02,
        0xC0.toByte(),
        0x05, 0x0D, 0x09, 0x54, 0x95.toByte(), 0x01, 0x75, 0x08, 0x15, 0x00, 0x25, 0x08, 0x81.toByte(), 0x02,
        0xC0.toByte()
    )

    fun descriptorFor(type: HidDeviceType): ByteArray = when (type) {
        HidDeviceType.COMBO_KB_MOUSE -> COMBO_REPORT_DESCRIPTOR
        HidDeviceType.GAMEPAD -> GAMEPAD_WITH_MOUSE_DESCRIPTOR
        HidDeviceType.TOUCHSCREEN -> TOUCHSCREEN_REPORT_DESCRIPTOR
    }

    /**
     * 构造 3 字节游戏手柄输入报文 (Report ID 4): [buttons(4-bit), axisX(-127..127), axisY(-127..127)]
     */
    fun buildMouseReport(buttons: Int, dx: Int = 0, dy: Int = 0, wheel: Int = 0): ByteArray =
        byteArrayOf(buttons.toByte(), dx.toByte(), dy.toByte(), wheel.toByte())

    fun buildGamepadReport(buttonMask: Int, axisX: Int, axisY: Int): ByteArray = byteArrayOf(
        (buttonMask and 0x0F).toByte(),
        axisX.coerceIn(-127, 127).toByte(),
        axisY.coerceIn(-127, 127).toByte()
    )

    /**
     * 构造 7 字节绝对坐标触摸屏输入报文 (Report ID 1)
     */
    fun buildTouchscreenReport(down: Boolean, xNorm: Float, yNorm: Float): ByteArray {
        val tip: Byte = if (down) 0x01 else 0x00
        val count: Byte = if (down) 0x01 else 0x00
        val x = (xNorm.coerceIn(0f, 1f) * TOUCH_LOGICAL_MAX).toInt().coerceIn(0, TOUCH_LOGICAL_MAX)
        val y = (yNorm.coerceIn(0f, 1f) * TOUCH_LOGICAL_MAX).toInt().coerceIn(0, TOUCH_LOGICAL_MAX)
        return byteArrayOf(
            tip,
            0x01,
            (x and 0xFF).toByte(),
            ((x ushr 8) and 0xFF).toByte(),
            (y and 0xFF).toByte(),
            ((y ushr 8) and 0xFF).toByte(),
            count
        )
    }

    fun toHidModifier(modifierMask: Int): Byte {
        var mod = 0
        if ((modifierMask and MOD_CTRL) != 0) mod = mod or HID_MOD_LCTRL
        if ((modifierMask and MOD_SHIFT) != 0) mod = mod or HID_MOD_LSHIFT
        if ((modifierMask and MOD_ALT) != 0) mod = mod or HID_MOD_LALT
        if ((modifierMask and MOD_WIN) != 0) mod = mod or HID_MOD_LGUI
        return mod.toByte()
    }

    /**
     * 若 vkCode 属于多媒体控制键且未搭配修饰键，返回对应 USB Consumer Usage ID；否则返回 null
     */
    fun toConsumerUsage(vkCode: Int): Int? = when (vkCode) {
        0xAD -> 0x00E2 // VK_VOLUME_MUTE -> Mute
        0xAE -> 0x00EA // VK_VOLUME_DOWN -> Volume Decrement
        0xAF -> 0x00E9 // VK_VOLUME_UP -> Volume Increment
        0xB0 -> 0x00B5 // VK_MEDIA_NEXT_TRACK -> Scan Next Track
        0xB1 -> 0x00B6 // VK_MEDIA_PREV_TRACK -> Scan Previous Track
        0xB3 -> 0x00CD // VK_MEDIA_PLAY_PAUSE -> Play/Pause
        VK_TV_POWER -> 0x0030 // TV Power
        else -> null
    }

    /**
     * 将 Windows VK 键码映射为 USB HID Keyboard Usage ID (Page 0x07)
     */
    fun toHidKeyUsage(vkCode: Int): Byte {
        // 'A'..'Z' (0x41..0x5A) -> 0x04..0x1D
        if (vkCode in 'A'.code..'Z'.code) {
            return (0x04 + (vkCode - 'A'.code)).toByte()
        }
        // '1'..'9' (0x31..0x39) -> 0x1E..0x26, '0' (0x30) -> 0x27
        if (vkCode in '1'.code..'9'.code) {
            return (0x1E + (vkCode - '1'.code)).toByte()
        }
        if (vkCode == '0'.code) return 0x27
        // F1..F12 (0x70..0x7B) -> 0x3A..0x45
        if (vkCode in 0x70..0x7B) {
            return (0x3A + (vkCode - 0x70)).toByte()
        }

        return when (vkCode) {
            0x0D -> 0x28 // Enter
            0x1B -> 0x29 // Escape
            0x08 -> 0x2A // Backspace
            0x09 -> 0x2B // Tab
            0x20 -> 0x2C // Space
            0xBD -> 0x2D // OEM_MINUS (-)
            0xBB -> 0x2E // OEM_PLUS (=)
            0xDB -> 0x2F // OEM_4 ([)
            0xDD -> 0x30 // OEM_6 (])
            0xDC -> 0x31 // OEM_5 (\)
            0xBA -> 0x33 // OEM_1 (;)
            0xDE -> 0x34 // OEM_7 (')
            0xC0 -> 0x35 // OEM_3 (`)
            0xBC -> 0x36 // OEM_COMMA (,)
            0xBE -> 0x37 // OEM_PERIOD (.)
            0xBF -> 0x38 // OEM_2 (/)
            0x14 -> 0x39 // Caps Lock
            0x2C -> 0x46 // Print Screen
            0x2D -> 0x49 // Insert
            0x24 -> 0x4A // Home
            0x21 -> 0x4B // Page Up
            0x2E -> 0x4C // Delete
            0x23 -> 0x4D // End
            0x22 -> 0x4E // Page Down
            0x27 -> 0x4F // Right Arrow
            0x25 -> 0x50 // Left Arrow
            0x28 -> 0x51 // Down Arrow
            0x26 -> 0x52 // Up Arrow
            0x5D -> 0x65 // Application / Menu
            else -> 0x00
        }
    }

    /** Reports for pressed keys, latched modifiers and one optional shortcut pulse. */
    fun heldReport(held: Set<Int>, extra: Int? = null, modifierMask: Int = 0): ByteArray {
        val report = ByteArray(8)
        var mods = toHidModifier(modifierMask).toInt() and 0xff
        var index = 2
        fun add(key: Int) {
            when (key) {
                0x10 -> mods = mods or HID_MOD_LSHIFT
                0x11 -> mods = mods or HID_MOD_LCTRL
                0x12 -> mods = mods or HID_MOD_LALT
                0x5B -> mods = mods or HID_MOD_LGUI
                VK_RSHIFT -> mods = mods or 0x20
                VK_RALT -> mods = mods or 0x40
                else -> {
                    val usage = toHidKeyUsage(key)
                    if (usage.toInt() != 0 && index < report.size) report[index++] = usage
                }
            }
        }
        held.forEach { add(it) }
        if (extra != null && extra !in held) add(extra)
        report[0] = mods.toByte()
        return report
    }

    /**
     * 构造 8 字节标准 HID 键盘输入报文 (Report ID 2)
     */
    fun buildKeyboardReport(vkCode: Int, modifierMask: Int, pressed: Boolean): ByteArray {
        if (!pressed) return ByteArray(8)
        var hidMod = toHidModifier(modifierMask).toInt() and 0xFF
        val usage: Byte = when (vkCode) {
            0x10 -> { hidMod = hidMod or HID_MOD_LSHIFT; 0x00 } // VK_SHIFT
            0x11 -> { hidMod = hidMod or HID_MOD_LCTRL; 0x00 }  // VK_CONTROL
            0x12 -> { hidMod = hidMod or HID_MOD_LALT; 0x00 }   // VK_MENU
            0x5B -> { hidMod = hidMod or HID_MOD_LGUI; 0x00 }   // VK_LWIN
            else -> toHidKeyUsage(vkCode)
        }
        return byteArrayOf(hidMod.toByte(), 0x00, usage, 0x00, 0x00, 0x00, 0x00, 0x00)
    }

    /**
     * 蓝牙 HID 模式下发送 ASCII 文本（调用方由 TextPlan 整体检查后才可发送）
     */
    fun sendAsciiViaHid(text: String, sendKey: (vkCode: Int, modifierMask: Int) -> Unit) {
        for (ch in text) {
            val pair = asciiCharToVk(ch) ?: continue
            sendKey(pair.first, pair.second)
        }
    }

    private fun asciiCharToVk(ch: Char): Pair<Int, Int>? = when (ch) {
        in 'a'..'z' -> (ch.uppercaseChar().code) to 0
        in 'A'..'Z' -> (ch.code) to MOD_SHIFT
        in '0'..'9' -> (ch.code) to 0
        ' ' -> 0x20 to 0
        '\n' -> 0x0D to 0
        '\t' -> 0x09 to 0
        '-' -> 0xBD to 0
        '_' -> 0xBD to MOD_SHIFT
        '=' -> 0xBB to 0
        '+' -> 0xBB to MOD_SHIFT
        '[' -> 0xDB to 0
        '{' -> 0xDB to MOD_SHIFT
        ']' -> 0xDD to 0
        '}' -> 0xDD to MOD_SHIFT
        '\\' -> 0xDC to 0
        '|' -> 0xDC to MOD_SHIFT
        ';' -> 0xBA to 0
        ':' -> 0xBA to MOD_SHIFT
        '\'' -> 0xDE to 0
        '"' -> 0xDE to MOD_SHIFT
        '`' -> 0xC0 to 0
        '~' -> 0xC0 to MOD_SHIFT
        ',' -> 0xBC to 0
        '<' -> 0xBC to MOD_SHIFT
        '.' -> 0xBE to 0
        '>' -> 0xBE to MOD_SHIFT
        '/' -> 0xBF to 0
        '?' -> 0xBF to MOD_SHIFT
        '!' -> '1'.code to MOD_SHIFT
        '@' -> '2'.code to MOD_SHIFT
        '#' -> '3'.code to MOD_SHIFT
        '$' -> '4'.code to MOD_SHIFT
        '%' -> '5'.code to MOD_SHIFT
        '^' -> '6'.code to MOD_SHIFT
        '&' -> '7'.code to MOD_SHIFT
        '*' -> '8'.code to MOD_SHIFT
        '(' -> '9'.code to MOD_SHIFT
        ')' -> '0'.code to MOD_SHIFT
        else -> null
    }
}
