package com.watch.gyrotouchpad.model

import android.content.Context

enum class HidDeviceType(
    val id: Int,
    val label: String,
    val shortLabel: String,
    val description: String
) {
    COMBO_KB_MOUSE(
        id = 0,
        label = "键盘鼠标遥控器",
        shortLabel = "键鼠遥控",
        description = "支持妙控体感、触控板、全功能键盘与 PPT/音量媒体遥控"
    ),
    GAMEPAD(
        id = 1,
        label = "游戏手柄",
        shortLabel = "游戏手柄",
        description = "模拟标准蓝牙游戏手柄（4 按键 + XY 模拟摇杆，支持电脑/手机/电视游戏）"
    ),
    TOUCHSCREEN(
        id = 2,
        label = "触控板",
        shortLabel = "触摸屏",
        description = "模拟绝对坐标触摸屏（适合平板、手机与触控大屏远程点按）"
    );

    companion object {
        fun fromId(id: Int): HidDeviceType = entries.firstOrNull { it.id == id } ?: COMBO_KB_MOUSE
    }
}

data class BtHistoryEntry(
    val address: String,
    val name: String,
    val majorClass: Int,
    val lastConnectedMs: Long
)

enum class VolumeKeyMode(val label: String, val shortLabel: String) {
    OFF("系统默认", "系统"),
    PC_VOLUME("控制电脑音量", "音量"),
    PPT_SLIDES("PPT 翻页", "PPT"),
    MOUSE_BUTTONS("音量＋ 左键 · 音量－ 右键", "鼠标")
}

enum class UiStyle(
    val label: String
) {
    LIQUID_GLASS("液态玻璃"),
    CLASSIC_DARK("极简深空"),
    NEON_CYBER("炫彩霓虹")
}

enum class VibrationLevel(
    val label: String,
    val shortMs: Long,
    val longMs: Long,
    val amp: Int
) {
    OFF("关", 0L, 0L, 0),
    LIGHT("轻", 12L, 28L, 70),
    MEDIUM("中", 18L, 45L, 140),
    STRONG("强", 28L, 65L, 255)
}

data class TouchpadSettings(
    val sensitivity: Float = 10.0f,
    val antiShakeStrength: Float = 0.5f,
    val touchSensitivity: Float = 10.0f,
    val scrollSensitivity: Int = 10,
    val reverseScroll: Boolean = false,
    val invertX: Boolean = false,
    val invertY: Boolean = false,
    val biasX: Float = 0f,
    val biasY: Float = 0f,
    val biasZ: Float = 0f,
    val vibrationLevel: VibrationLevel = VibrationLevel.MEDIUM,
    val keySoundEnabled: Boolean = false,
    val pauseGyroWhileTyping: Boolean = true,
    val volumeKeyMode: VolumeKeyMode = VolumeKeyMode.OFF,
    val tapToLockModifiers: Boolean = true,
    val hidDeviceType: HidDeviceType = HidDeviceType.COMBO_KB_MOUSE,
    val uiStyle: UiStyle = UiStyle.CLASSIC_DARK
) {
    companion object {
        const val MIN_SENSITIVITY = 0.2f
        const val MAX_SENSITIVITY = 10.0f
        const val MIN_ANTI_SHAKE = 0.0f
        const val MAX_ANTI_SHAKE = 1.0f
        const val MIN_TOUCH_SENS = 0.5f
        const val MAX_TOUCH_SENS = 10.0f
        const val MIN_SCROLL_SENS = 1
        const val MAX_SCROLL_SENS = 10
    }
}

class SettingsRepository(context: Context) {
    private val prefs = context.getSharedPreferences("watch_gyro_touchpad_prefs", Context.MODE_PRIVATE)

    var lastBtAddress: String
        get() = prefs.getString(KEY_LAST_BT_ADDR, "").orEmpty()
        set(value) { prefs.edit().putString(KEY_LAST_BT_ADDR, value).apply() }

    fun load(): TouchpadSettings {
        val vib = enumOrDefault(prefs.getString(KEY_VIBRATION_LEVEL, VibrationLevel.MEDIUM.name), VibrationLevel.MEDIUM)
        // Preserve the implicit PC-volume default for upgrades. Pin it once so completing
        // onboarding on a fresh install cannot change the user's local volume behavior.
        if (!prefs.contains(KEY_VOLUME_KEY_MODE)) {
            val initial = if (hasCompletedOnboarding()) VolumeKeyMode.PC_VOLUME else VolumeKeyMode.OFF
            prefs.edit().putString(KEY_VOLUME_KEY_MODE, initial.name).apply()
        }
        val volMode = enumOrDefault(prefs.getString(KEY_VOLUME_KEY_MODE, null), VolumeKeyMode.OFF)
        val devType = enumOrDefault(prefs.getString(KEY_HID_DEVICE_TYPE, HidDeviceType.COMBO_KB_MOUSE.name), HidDeviceType.COMBO_KB_MOUSE)
        if (!prefs.getBoolean("space_dark_default_v4102", false)) {
            prefs.edit().putString(KEY_UI_STYLE, UiStyle.CLASSIC_DARK.name)
                .putBoolean("space_dark_default_v4102", true).apply()
        }
        val style = enumOrDefault(prefs.getString(KEY_UI_STYLE, UiStyle.CLASSIC_DARK.name), UiStyle.CLASSIC_DARK)

        return TouchpadSettings(
            sensitivity = prefs.getFloat(KEY_SENSITIVITY, 10.0f)
                .coerceIn(TouchpadSettings.MIN_SENSITIVITY, TouchpadSettings.MAX_SENSITIVITY),
            antiShakeStrength = prefs.getFloat(KEY_ANTI_SHAKE, 0.5f)
                .coerceIn(TouchpadSettings.MIN_ANTI_SHAKE, TouchpadSettings.MAX_ANTI_SHAKE),
            touchSensitivity = prefs.getFloat(KEY_TOUCH_SENS, 10.0f)
                .coerceIn(TouchpadSettings.MIN_TOUCH_SENS, TouchpadSettings.MAX_TOUCH_SENS),
            reverseScroll = prefs.getBoolean(KEY_REVERSE_SCROLL, false),
            scrollSensitivity = prefs.getInt(KEY_SCROLL_SENS, 10)
                .coerceIn(TouchpadSettings.MIN_SCROLL_SENS, TouchpadSettings.MAX_SCROLL_SENS),
            invertX = prefs.getBoolean(KEY_INVERT_X, false),
            invertY = prefs.getBoolean(KEY_INVERT_Y, false),
            biasX = prefs.getFloat(KEY_BIAS_X, 0f),
            biasY = prefs.getFloat(KEY_BIAS_Y, 0f),
            biasZ = prefs.getFloat(KEY_BIAS_Z, 0f),
            vibrationLevel = vib,
            keySoundEnabled = prefs.getBoolean(KEY_SOUND_ENABLED, false),
            pauseGyroWhileTyping = prefs.getBoolean(KEY_PAUSE_GYRO_TYPING, true),
            volumeKeyMode = volMode,
            tapToLockModifiers = prefs.getBoolean(KEY_LOCK_MODIFIERS, true),
            hidDeviceType = devType,
            uiStyle = style
        )
    }

    fun save(settings: TouchpadSettings) {
        prefs.edit()
            .putFloat(KEY_SENSITIVITY, settings.sensitivity)
            .putFloat(KEY_ANTI_SHAKE, settings.antiShakeStrength)
            .putFloat(KEY_TOUCH_SENS, settings.touchSensitivity)
            .putBoolean(KEY_REVERSE_SCROLL, settings.reverseScroll)
            .putInt(KEY_SCROLL_SENS, settings.scrollSensitivity)
            .putBoolean(KEY_INVERT_X, settings.invertX)
            .putBoolean(KEY_INVERT_Y, settings.invertY)
            .putFloat(KEY_BIAS_X, settings.biasX)
            .putFloat(KEY_BIAS_Y, settings.biasY)
            .putFloat(KEY_BIAS_Z, settings.biasZ)
            .putString(KEY_VIBRATION_LEVEL, settings.vibrationLevel.name)
            .putBoolean(KEY_SOUND_ENABLED, settings.keySoundEnabled)
            .putBoolean(KEY_PAUSE_GYRO_TYPING, settings.pauseGyroWhileTyping)
            .putString(KEY_VOLUME_KEY_MODE, settings.volumeKeyMode.name)
            .putBoolean(KEY_LOCK_MODIFIERS, settings.tapToLockModifiers)
            .putString(KEY_HID_DEVICE_TYPE, settings.hidDeviceType.name)
            .putString(KEY_UI_STYLE, settings.uiStyle.name)
            .apply()
    }

    fun hasCompletedOnboarding(): Boolean = prefs.getBoolean(KEY_ONBOARDING_DONE, false)

    fun setOnboardingCompleted(done: Boolean) {
        prefs.edit().putBoolean(KEY_ONBOARDING_DONE, done).apply()
    }

    fun loadBtHistory(): List<BtHistoryEntry> {
        val raw = prefs.getString(KEY_BT_HISTORY, "") ?: ""
        if (raw.isEmpty()) return emptyList()
        return raw.split('\n').mapNotNull { line ->
            if (line.isBlank()) return@mapNotNull null
            val parts = splitEscaped(line)
            if (parts.size < 4) return@mapNotNull null
            val addr = parts[0].trim()
            if (addr.isEmpty()) return@mapNotNull null
            BtHistoryEntry(
                address = addr,
                name = parts[1].ifBlank { addr },
                majorClass = parts[2].toIntOrNull() ?: 0,
                lastConnectedMs = parts[3].toLongOrNull() ?: 0L
            )
        }.sortedByDescending { it.lastConnectedMs }
    }

    fun recordBtHistory(address: String, name: String, majorClass: Int): List<BtHistoryEntry> {
        val cleanAddr = address.trim()
        if (cleanAddr.isEmpty()) return loadBtHistory()
        val list = loadBtHistory().filterNot { it.address.equals(cleanAddr, ignoreCase = true) }.toMutableList()
        list.add(
            0,
            BtHistoryEntry(
                address = cleanAddr,
                name = name.ifBlank { cleanAddr },
                majorClass = majorClass,
                lastConnectedMs = System.currentTimeMillis()
            )
        )
        val trimmed = list.take(MAX_BT_HISTORY)
        saveBtHistory(trimmed)
        return trimmed
    }

    fun removeBtHistory(address: String): List<BtHistoryEntry> {
        val list = loadBtHistory().filterNot { it.address.equals(address.trim(), ignoreCase = true) }
        saveBtHistory(list)
        return list
    }

    private fun saveBtHistory(list: List<BtHistoryEntry>) {
        val encoded = list.joinToString("\n") { e ->
            listOf(
                escape(e.address),
                escape(e.name),
                e.majorClass.toString(),
                e.lastConnectedMs.toString()
            ).joinToString("|")
        }
        prefs.edit().putString(KEY_BT_HISTORY, encoded).apply()
    }

    private fun escape(s: String): String =
        s.replace("\\", "\\\\")
            .replace("|", "\\p")
            .replace("\n", "\\n")

    private fun unescape(s: String): String {
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                when (s[i + 1]) {
                    '\\' -> sb.append('\\')
                    'p' -> sb.append('|')
                    'n' -> sb.append('\n')
                    else -> sb.append(s[i + 1])
                }
                i += 2
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString()
    }

    private fun splitEscaped(line: String): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var i = 0
        while (i < line.length) {
            val c = line[i]
            if (c == '\\' && i + 1 < line.length) {
                cur.append(c).append(line[i + 1])
                i += 2
            } else if (c == '|') {
                out.add(unescape(cur.toString()))
                cur.clear()
                i++
            } else {
                cur.append(c)
                i++
            }
        }
        out.add(unescape(cur.toString()))
        return out
    }

    private inline fun <reified T : Enum<T>> enumOrDefault(raw: String?, fallback: T): T {
        if (raw.isNullOrBlank()) return fallback
        return try {
            enumValueOf<T>(raw)
        } catch (_: IllegalArgumentException) {
            fallback
        }
    }

    companion object {
        private const val KEY_SENSITIVITY = "sensitivity"
        private const val KEY_ANTI_SHAKE = "anti_shake_strength"
        private const val KEY_TOUCH_SENS = "touch_sensitivity"
        private const val KEY_REVERSE_SCROLL = "reverse_scroll"
        private const val KEY_SCROLL_SENS = "scroll_sensitivity"
        private const val KEY_INVERT_X = "invert_x"
        private const val KEY_INVERT_Y = "invert_y"
        private const val KEY_BIAS_X = "bias_x"
        private const val KEY_BIAS_Y = "bias_y"
        private const val KEY_BIAS_Z = "bias_z"
        private const val KEY_VIBRATION_LEVEL = "vibration_level"
        private const val KEY_SOUND_ENABLED = "key_sound_enabled"
        private const val KEY_PAUSE_GYRO_TYPING = "pause_gyro_while_typing"
        private const val KEY_VOLUME_KEY_MODE = "volume_key_mode"
        private const val KEY_LOCK_MODIFIERS = "tap_to_lock_modifiers"
        private const val KEY_LAST_BT_ADDR = "last_bt_address"
        private const val KEY_HID_DEVICE_TYPE = "hid_device_type"
        private const val KEY_UI_STYLE = "ui_style_v1"
        private const val KEY_BT_HISTORY = "bt_history_v1"
        private const val KEY_ONBOARDING_DONE = "onboarding_completed_v1"
        private const val MAX_BT_HISTORY = 10
    }
}

data class CustomMacro(
    val id: String,
    val name: String,
    val isText: Boolean,
    val vkCode: Int = 0,
    val modifierMask: Int = 0,
    val text: String = ""
)

/**
 * 轻量级自定义指令/宏仓库（无 JSON 库依赖，使用换行+转义序列化到 SharedPreferences）
 */
class MacroRepository(context: Context) {
    private val prefs = context.getSharedPreferences("watch_gyro_macros", Context.MODE_PRIVATE)

    fun loadAll(): List<CustomMacro> {
        if (!prefs.getBoolean(KEY_INIT, false)) {
            val defaults = defaultMacros()
            saveAll(defaults)
            prefs.edit().putBoolean(KEY_INIT, true).apply()
            return defaults
        }
        val raw = prefs.getString(KEY_DATA, "") ?: ""
        if (raw.isEmpty()) return emptyList()

        return raw.split('\n').mapNotNull { line ->
            if (line.isBlank()) return@mapNotNull null
            val parts = splitEscaped(line)
            if (parts.size < 6) return@mapNotNull null
            CustomMacro(
                id = parts[0],
                name = parts[1],
                isText = parts[2] == "1",
                vkCode = parts[3].toIntOrNull() ?: 0,
                modifierMask = parts[4].toIntOrNull() ?: 0,
                text = parts[5]
            )
        }
    }

    fun upsert(macro: CustomMacro): List<CustomMacro> {
        val macros = loadAll().toMutableList()
        val index = macros.indexOfFirst { it.id == macro.id }
        if (index < 0) macros.add(macro) else macros[index] = macro
        saveAll(macros)
        return macros
    }

    fun delete(id: String): List<CustomMacro> {
        val list = loadAll().filterNot { it.id == id }
        saveAll(list)
        return list
    }

    private fun saveAll(list: List<CustomMacro>) {
        val encoded = list.joinToString("\n") { m ->
            listOf(
                escape(m.id),
                escape(m.name),
                if (m.isText) "1" else "0",
                m.vkCode.toString(),
                m.modifierMask.toString(),
                escape(m.text)
            ).joinToString("|")
        }
        prefs.edit()
            .putBoolean(KEY_INIT, true)
            .putString(KEY_DATA, encoded)
            .apply()
    }

    private fun escape(s: String): String =
        s.replace("\\", "\\\\")
            .replace("|", "\\p")
            .replace("\n", "\\n")

    private fun unescape(s: String): String {
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                when (s[i + 1]) {
                    '\\' -> sb.append('\\')
                    'p' -> sb.append('|')
                    'n' -> sb.append('\n')
                    else -> sb.append(s[i + 1])
                }
                i += 2
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString()
    }

    private fun splitEscaped(line: String): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var i = 0
        while (i < line.length) {
            val c = line[i]
            if (c == '\\' && i + 1 < line.length) {
                cur.append(c).append(line[i + 1])
                i += 2
            } else if (c == '|') {
                out.add(unescape(cur.toString()))
                cur.clear()
                i++
            } else {
                cur.append(c)
                i++
            }
        }
        out.add(unescape(cur.toString()))
        return out
    }

    private fun defaultMacros(): List<CustomMacro> = listOf(
        CustomMacro("m1", "截图 Win+Shift+S", false, 'S'.code, MOD_WIN or MOD_SHIFT),
        CustomMacro("m2", "任务管理器", false, 0x1B, MOD_CTRL or MOD_SHIFT),
        CustomMacro("m3", "新建标签 Ctrl+T", false, 'T'.code, MOD_CTRL),
        CustomMacro("m4", "关闭标签 Ctrl+W", false, 'W'.code, MOD_CTRL),
        CustomMacro("m5", "锁屏 Win+L", false, 'L'.code, MOD_WIN),
        CustomMacro("m6", "显示桌面 Win+D", false, 'D'.code, MOD_WIN),
        CustomMacro("m7", "撤销 Ctrl+Z", false, 'Z'.code, MOD_CTRL),
        CustomMacro("m8", "保存 Ctrl+S", false, 'S'.code, MOD_CTRL)
    )

    companion object {
        private const val KEY_INIT = "macros_initialized"
        private const val KEY_DATA = "macros_data"

        private const val MOD_CTRL = 1
        private const val MOD_SHIFT = 4
        private const val MOD_WIN = 8
    }
}
