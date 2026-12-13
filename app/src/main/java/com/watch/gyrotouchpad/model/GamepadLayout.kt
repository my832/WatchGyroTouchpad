package com.watch.gyrotouchpad.model

import android.content.Context

enum class GamepadControlKind {
    JOYSTICK,
    KEY_BUTTON,
    MOUSE_LEFT,
    MOUSE_RIGHT,
    MOUSE_MIDDLE
}

enum class GamepadControlShape {
    CIRCLE,
    PILL,
    ROUND_RECT
}

data class GamepadControlItem(
    val id: String,
    val label: String,
    val kind: GamepadControlKind,
    val shape: GamepadControlShape,
    val xRatio: Float,
    val yRatio: Float,
    val scale: Float = 1.0f,
    val baseWidthDp: Float,
    val baseHeightDp: Float,
    val vkCode: Int = 0,
    val gamepadBit: Int = 0,
    val bgColorHex: String = "#1E2433",
    val accentColorHex: String = "#38BDF8"
) {
    companion object {
        const val MIN_SCALE = 0.6f
        const val MAX_SCALE = 1.8f

        fun defaultControls(): List<GamepadControlItem> = profileDefaults(0)

        fun profileDefaults(profileIndex: Int): List<GamepadControlItem> = when (profileIndex) {
            1 -> fpsControls()
            2 -> mobaControls()
            3 -> racingOrCustomControls()
            NATIVE_PROFILE -> nativeControls()
            GamepadGamePresets.CS2 -> GamepadGamePresets.cs2()
            GamepadGamePresets.DELTA_FORCE -> GamepadGamePresets.deltaForce()
            GamepadGamePresets.GENSHIN -> GamepadGamePresets.genshin()
            GamepadGamePresets.MINECRAFT -> GamepadGamePresets.minecraft()
            in GamepadGamePresets.VALORANT..GamepadGamePresets.STARDEW -> GamepadGamePresets.extra(profileIndex)
            else -> standardControls().map { item ->
                when (item.id) {
                    "joystick" -> item.copy(xRatio = 0.24f, yRatio = 0.67f, baseWidthDp = 136f, baseHeightDp = 136f)
                    "btn_y" -> item.copy(xRatio = 0.76f, yRatio = 0.47f, baseWidthDp = 56f, baseHeightDp = 56f)
                    "btn_x" -> item.copy(xRatio = 0.61f, yRatio = 0.65f, baseWidthDp = 56f, baseHeightDp = 56f)
                    "btn_b" -> item.copy(xRatio = 0.90f, yRatio = 0.65f, baseWidthDp = 56f, baseHeightDp = 56f)
                    "btn_a" -> item.copy(xRatio = 0.76f, yRatio = 0.83f, baseWidthDp = 56f, baseHeightDp = 56f)
                    else -> item
                }
            }
        }

        const val NATIVE_PROFILE = 4

        private fun nativeControls(): List<GamepadControlItem> = listOf(
            GamepadControlItem(
                "native_stick", "左摇杆", GamepadControlKind.JOYSTICK, GamepadControlShape.CIRCLE,
                0.24f, 0.66f, baseWidthDp = 140f, baseHeightDp = 140f
            ),
            nativeButton("A", 0.76f, 0.77f, 0x01, "#0D3326", "#5EE4AF"),
            nativeButton("B", 0.90f, 0.58f, 0x02, "#38161C", "#FF858F"),
            nativeButton("X", 0.61f, 0.58f, 0x04, "#0E293A", "#70CCFF"),
            nativeButton("Y", 0.76f, 0.39f, 0x08, "#33230C", "#FFC65D")
        )

        private fun nativeButton(label: String, x: Float, y: Float, bit: Int, fill: String, accent: String) =
            GamepadControlItem(
                "native_${label.lowercase()}", label, GamepadControlKind.KEY_BUTTON, GamepadControlShape.CIRCLE,
                x, y, baseWidthDp = 60f, baseHeightDp = 60f, gamepadBit = bit, bgColorHex = fill, accentColorHex = accent
            )

        private fun standardControls(): List<GamepadControlItem> = listOf(
            GamepadControlItem(
                id = "l1",
                label = "L1\n冲刺",
                kind = GamepadControlKind.KEY_BUTTON,
                shape = GamepadControlShape.ROUND_RECT,
                xRatio = 0.14f,
                yRatio = 0.12f,
                scale = 1.0f,
                baseWidthDp = 68f,
                baseHeightDp = 38f,
                vkCode = 0x10,
                gamepadBit = 0x08,
                bgColorHex = "#1E2433",
                accentColorHex = "#F59E0B"
            ),
            GamepadControlItem(
                id = "l2",
                label = "L2\n装弹",
                kind = GamepadControlKind.KEY_BUTTON,
                shape = GamepadControlShape.ROUND_RECT,
                xRatio = 0.38f,
                yRatio = 0.12f,
                scale = 1.0f,
                baseWidthDp = 68f,
                baseHeightDp = 38f,
                vkCode = 0x52,
                gamepadBit = 0x02,
                bgColorHex = "#1E2433",
                accentColorHex = "#F8FAFC"
            ),
            GamepadControlItem(
                id = "r2",
                label = "R2\n右键",
                kind = GamepadControlKind.MOUSE_RIGHT,
                shape = GamepadControlShape.ROUND_RECT,
                xRatio = 0.62f,
                yRatio = 0.12f,
                scale = 1.0f,
                baseWidthDp = 68f,
                baseHeightDp = 38f,
                vkCode = 0,
                gamepadBit = 0,
                bgColorHex = "#1E2433",
                accentColorHex = "#F59E0B"
            ),
            GamepadControlItem(
                id = "r1",
                label = "R1\n左键",
                kind = GamepadControlKind.MOUSE_LEFT,
                shape = GamepadControlShape.ROUND_RECT,
                xRatio = 0.86f,
                yRatio = 0.12f,
                scale = 1.0f,
                baseWidthDp = 68f,
                baseHeightDp = 38f,
                vkCode = 0,
                gamepadBit = 0,
                bgColorHex = "#1E2433",
                accentColorHex = "#38BDF8"
            ),
            GamepadControlItem(
                id = "joystick",
                label = "左摇杆",
                kind = GamepadControlKind.JOYSTICK,
                shape = GamepadControlShape.CIRCLE,
                xRatio = 0.21f,
                yRatio = 0.58f,
                scale = 1.0f,
                baseWidthDp = 108f,
                baseHeightDp = 108f,
                vkCode = 0,
                gamepadBit = 0,
                bgColorHex = "#0D131F",
                accentColorHex = "#38BDF8"
            ),
            GamepadControlItem(
                id = "select",
                label = "Tab",
                kind = GamepadControlKind.KEY_BUTTON,
                shape = GamepadControlShape.PILL,
                xRatio = 0.34f,
                yRatio = 0.26f,
                scale = 1.0f,
                baseWidthDp = 54f,
                baseHeightDp = 30f,
                vkCode = 0x09,
                gamepadBit = 0,
                bgColorHex = "#1E2433",
                accentColorHex = "#94A3B8"
            ),
            GamepadControlItem(
                id = "start",
                label = "Esc",
                kind = GamepadControlKind.KEY_BUTTON,
                shape = GamepadControlShape.PILL,
                xRatio = 0.50f,
                yRatio = 0.26f,
                scale = 1.0f,
                baseWidthDp = 54f,
                baseHeightDp = 30f,
                vkCode = 0x1B,
                gamepadBit = 0,
                bgColorHex = "#1E2433",
                accentColorHex = "#94A3B8"
            ),
            GamepadControlItem(
                id = "home",
                label = "HOME",
                kind = GamepadControlKind.KEY_BUTTON,
                shape = GamepadControlShape.PILL,
                xRatio = 0.66f,
                yRatio = 0.26f,
                scale = 1.0f,
                baseWidthDp = 54f,
                baseHeightDp = 30f,
                vkCode = 0x5B,
                gamepadBit = 0,
                bgColorHex = "#1E2433",
                accentColorHex = "#94A3B8"
            ),
            GamepadControlItem(
                id = "btn_y",
                label = "Y\nE",
                kind = GamepadControlKind.KEY_BUTTON,
                shape = GamepadControlShape.CIRCLE,
                xRatio = 0.77f,
                yRatio = 0.43f,
                scale = 1.0f,
                baseWidthDp = 50f,
                baseHeightDp = 50f,
                vkCode = 0x45,
                gamepadBit = 0x08,
                bgColorHex = "#33230C",
                accentColorHex = "#F59E0B"
            ),
            GamepadControlItem(
                id = "btn_x",
                label = "X\nQ",
                kind = GamepadControlKind.KEY_BUTTON,
                shape = GamepadControlShape.CIRCLE,
                xRatio = 0.63f,
                yRatio = 0.59f,
                scale = 1.0f,
                baseWidthDp = 50f,
                baseHeightDp = 50f,
                vkCode = 0x51,
                gamepadBit = 0x04,
                bgColorHex = "#0E293A",
                accentColorHex = "#38BDF8"
            ),
            GamepadControlItem(
                id = "btn_b",
                label = "B\nF",
                kind = GamepadControlKind.KEY_BUTTON,
                shape = GamepadControlShape.CIRCLE,
                xRatio = 0.90f,
                yRatio = 0.59f,
                scale = 1.0f,
                baseWidthDp = 50f,
                baseHeightDp = 50f,
                vkCode = 0x46,
                gamepadBit = 0x02,
                bgColorHex = "#38161C",
                accentColorHex = "#F87171"
            ),
            GamepadControlItem(
                id = "btn_a",
                label = "A\n跳",
                kind = GamepadControlKind.KEY_BUTTON,
                shape = GamepadControlShape.CIRCLE,
                xRatio = 0.77f,
                yRatio = 0.76f,
                scale = 1.0f,
                baseWidthDp = 50f,
                baseHeightDp = 50f,
                vkCode = 0x20,
                gamepadBit = 0x01,
                bgColorHex = "#0D3326",
                accentColorHex = "#34D399"
            )
        )

        private fun fpsControls(): List<GamepadControlItem> = listOf(
            GamepadControlItem("fps_1", "主枪 1", GamepadControlKind.KEY_BUTTON, GamepadControlShape.PILL, 0.14f, 0.10f, 1.0f, 56f, 32f, '1'.code, 0, "#1E2433", "#F8FAFC"),
            GamepadControlItem("fps_2", "副枪 2", GamepadControlKind.KEY_BUTTON, GamepadControlShape.PILL, 0.32f, 0.10f, 1.0f, 56f, 32f, '2'.code, 0, "#1E2433", "#F8FAFC"),
            GamepadControlItem("fps_3", "近战 3", GamepadControlKind.KEY_BUTTON, GamepadControlShape.PILL, 0.50f, 0.10f, 1.0f, 56f, 32f, '3'.code, 0, "#1E2433", "#F8FAFC"),
            GamepadControlItem("fps_g", "投掷 G", GamepadControlKind.KEY_BUTTON, GamepadControlShape.PILL, 0.68f, 0.10f, 1.0f, 56f, 32f, 'G'.code, 0, "#33230C", "#F59E0B"),
            GamepadControlItem("fps_esc", "Esc", GamepadControlKind.KEY_BUTTON, GamepadControlShape.PILL, 0.86f, 0.10f, 1.0f, 52f, 32f, 0x1B, 0, "#1E2433", "#94A3B8"),
            GamepadControlItem("joystick", "移动", GamepadControlKind.JOYSTICK, GamepadControlShape.CIRCLE, 0.21f, 0.58f, 0.92f, 114f, 114f, 0, 0, "#0D131F", "#38BDF8"),
            GamepadControlItem("fps_shift", "冲刺\nShift", GamepadControlKind.KEY_BUTTON, GamepadControlShape.ROUND_RECT, 0.16f, 0.27f, 1.0f, 64f, 36f, 0x10, 0, "#1E2433", "#F59E0B"),
            GamepadControlItem("fps_ctrl", "下蹲\nCtrl", GamepadControlKind.KEY_BUTTON, GamepadControlShape.ROUND_RECT, 0.62f, 0.78f, 1.0f, 60f, 36f, 0x11, 0, "#1E2433", "#94A3B8"),
            GamepadControlItem("fps_r", "换弹\nR", GamepadControlKind.KEY_BUTTON, GamepadControlShape.CIRCLE, 0.64f, 0.55f, 1.0f, 50f, 50f, 'R'.code, 0, "#0E293A", "#38BDF8"),
            GamepadControlItem("fps_f", "互动\nF", GamepadControlKind.KEY_BUTTON, GamepadControlShape.CIRCLE, 0.77f, 0.37f, 1.0f, 50f, 50f, 'F'.code, 0, "#33230C", "#F59E0B"),
            GamepadControlItem("fps_fire", "开火\n左键", GamepadControlKind.MOUSE_LEFT, GamepadControlShape.CIRCLE, 0.87f, 0.57f, 1.1f, 56f, 56f, 0, 0, "#38161C", "#F87171"),
            GamepadControlItem("fps_aim", "开镜\n右键", GamepadControlKind.MOUSE_RIGHT, GamepadControlShape.ROUND_RECT, 0.86f, 0.27f, 1.0f, 66f, 38f, 0, 0, "#0E293A", "#38BDF8"),
            GamepadControlItem("fps_jump", "跳跃\nSpace", GamepadControlKind.KEY_BUTTON, GamepadControlShape.CIRCLE, 0.82f, 0.78f, 1.0f, 52f, 52f, 0x20, 0, "#0D3326", "#34D399")
        )

        private fun mobaControls(): List<GamepadControlItem> = listOf(
            GamepadControlItem("moba_1", "道具 1", GamepadControlKind.KEY_BUTTON, GamepadControlShape.PILL, 0.14f, 0.11f, 1.0f, 56f, 32f, '1'.code, 0, "#1E2433", "#F8FAFC"),
            GamepadControlItem("moba_2", "道具 2", GamepadControlKind.KEY_BUTTON, GamepadControlShape.PILL, 0.34f, 0.11f, 1.0f, 56f, 32f, '2'.code, 0, "#1E2433", "#F8FAFC"),
            GamepadControlItem("moba_b", "回城 B", GamepadControlKind.KEY_BUTTON, GamepadControlShape.PILL, 0.56f, 0.11f, 1.0f, 56f, 32f, 'B'.code, 0, "#0E293A", "#38BDF8"),
            GamepadControlItem("moba_tab", "战绩 Tab", GamepadControlKind.KEY_BUTTON, GamepadControlShape.PILL, 0.82f, 0.11f, 1.0f, 64f, 32f, 0x09, 0, "#1E2433", "#94A3B8"),
            GamepadControlItem("joystick", "走位", GamepadControlKind.JOYSTICK, GamepadControlShape.CIRCLE, 0.21f, 0.60f, 0.92f, 114f, 114f, 0, 0, "#0D131F", "#38BDF8"),
            GamepadControlItem("moba_q", "技能 Q", GamepadControlKind.KEY_BUTTON, GamepadControlShape.CIRCLE, 0.62f, 0.74f, 1.0f, 52f, 52f, 'Q'.code, 0, "#0E293A", "#38BDF8"),
            GamepadControlItem("moba_w", "技能 W", GamepadControlKind.KEY_BUTTON, GamepadControlShape.CIRCLE, 0.66f, 0.52f, 1.0f, 52f, 52f, 'W'.code, 0, "#0E293A", "#38BDF8"),
            GamepadControlItem("moba_e", "技能 E", GamepadControlKind.KEY_BUTTON, GamepadControlShape.CIRCLE, 0.78f, 0.36f, 1.0f, 52f, 52f, 'E'.code, 0, "#33230C", "#F59E0B"),
            GamepadControlItem("moba_r", "大招 R", GamepadControlKind.KEY_BUTTON, GamepadControlShape.CIRCLE, 0.90f, 0.34f, 1.05f, 54f, 54f, 'R'.code, 0, "#38161C", "#F87171"),
            GamepadControlItem("moba_d", "召唤 D", GamepadControlKind.KEY_BUTTON, GamepadControlShape.CIRCLE, 0.50f, 0.80f, 0.9f, 46f, 46f, 'D'.code, 0, "#0D3326", "#34D399"),
            GamepadControlItem("moba_f", "召唤 F", GamepadControlKind.KEY_BUTTON, GamepadControlShape.CIRCLE, 0.50f, 0.62f, 0.9f, 46f, 46f, 'F'.code, 0, "#33230C", "#F59E0B"),
            GamepadControlItem("moba_atk", "普攻 A", GamepadControlKind.KEY_BUTTON, GamepadControlShape.CIRCLE, 0.84f, 0.72f, 1.15f, 58f, 58f, 'A'.code, 0, "#1E2433", "#F8FAFC")
        )

        private fun racingOrCustomControls(): List<GamepadControlItem> = listOf(
            GamepadControlItem("rc_esc", "Esc", GamepadControlKind.KEY_BUTTON, GamepadControlShape.PILL, 0.16f, 0.12f, 1.0f, 56f, 34f, 0x1B, 0, "#1E2433", "#94A3B8"),
            GamepadControlItem("rc_enter", "Enter", GamepadControlKind.KEY_BUTTON, GamepadControlShape.PILL, 0.50f, 0.12f, 1.0f, 64f, 34f, 0x0D, 0, "#0E293A", "#38BDF8"),
            GamepadControlItem("rc_r", "复位 R", GamepadControlKind.KEY_BUTTON, GamepadControlShape.PILL, 0.84f, 0.12f, 1.0f, 58f, 34f, 'R'.code, 0, "#33230C", "#F59E0B"),
            GamepadControlItem("rc_left", "左转 ←", GamepadControlKind.KEY_BUTTON, GamepadControlShape.ROUND_RECT, 0.16f, 0.62f, 1.15f, 70f, 56f, 0x25, 0, "#1E2433", "#38BDF8"),
            GamepadControlItem("rc_right", "右转 →", GamepadControlKind.KEY_BUTTON, GamepadControlShape.ROUND_RECT, 0.38f, 0.62f, 1.15f, 70f, 56f, 0x27, 0, "#1E2433", "#38BDF8"),
            GamepadControlItem("rc_nitro", "氮气\nShift", GamepadControlKind.KEY_BUTTON, GamepadControlShape.CIRCLE, 0.66f, 0.48f, 1.0f, 54f, 54f, 0x10, 0, "#33230C", "#F59E0B"),
            GamepadControlItem("rc_brake", "刹车 ↓", GamepadControlKind.KEY_BUTTON, GamepadControlShape.ROUND_RECT, 0.66f, 0.74f, 1.0f, 66f, 44f, 0x28, 0, "#38161C", "#F87171"),
            GamepadControlItem("rc_gas", "油门 ↑", GamepadControlKind.KEY_BUTTON, GamepadControlShape.ROUND_RECT, 0.87f, 0.64f, 1.2f, 66f, 72f, 0x26, 0, "#0D3326", "#34D399"),
            GamepadControlItem("rc_hand", "手刹", GamepadControlKind.KEY_BUTTON, GamepadControlShape.CIRCLE, 0.87f, 0.36f, 0.95f, 50f, 50f, 0x20, 0, "#1E2433", "#F8FAFC")
        )
    }
}

/**
 * 纯 Kotlin 轻量序列化器（不依赖 Android org.json，便于本地 JVM 单元测试直跑）：
 * 每行一条控件记录，字段以 \t 分隔，转义 \n / \t / \。
 */
object GamepadLayoutSerializer {

    fun serialize(items: List<GamepadControlItem>): String {
        return items.joinToString("\n") { item ->
            listOf(
                escape(item.id),
                escape(item.label),
                item.kind.name,
                item.shape.name,
                item.xRatio.toString(),
                item.yRatio.toString(),
                item.scale.toString(),
                item.baseWidthDp.toString(),
                item.baseHeightDp.toString(),
                item.vkCode.toString(),
                item.gamepadBit.toString(),
                escape(item.bgColorHex),
                escape(item.accentColorHex)
            ).joinToString("\t")
        }
    }

    fun deserialize(raw: String?): List<GamepadControlItem>? {
        if (raw.isNullOrBlank()) return null
        val result = mutableListOf<GamepadControlItem>()
        for (line in raw.split('\n')) {
            if (line.isBlank()) continue
            val parts = line.split('\t')
            if (parts.size < 13) continue
            val id = unescape(parts[0]).trim()
            if (id.isEmpty()) continue
            val label = unescape(parts[1])
            val kind = runCatching { GamepadControlKind.valueOf(parts[2]) }.getOrNull() ?: continue
            val shape = runCatching { GamepadControlShape.valueOf(parts[3]) }.getOrNull() ?: continue
            val xRatio = parts[4].toFloatOrNull()?.coerceIn(0.04f, 0.96f) ?: continue
            val yRatio = parts[5].toFloatOrNull()?.coerceIn(0.05f, 0.95f) ?: continue
            val scale = parts[6].toFloatOrNull()?.coerceIn(
                GamepadControlItem.MIN_SCALE,
                GamepadControlItem.MAX_SCALE
            ) ?: 1.0f
            val baseW = parts[7].toFloatOrNull()?.coerceIn(24f, 240f) ?: 56f
            val baseH = parts[8].toFloatOrNull()?.coerceIn(24f, 240f) ?: 40f
            val vkCode = parts[9].toIntOrNull() ?: 0
            val gamepadBit = parts[10].toIntOrNull() ?: 0
            val bgColor = unescape(parts[11]).ifBlank { "#1E2433" }
            val accentColor = unescape(parts[12]).ifBlank { "#38BDF8" }
            result.add(
                GamepadControlItem(
                    id = id,
                    label = label,
                    kind = kind,
                    shape = shape,
                    xRatio = xRatio,
                    yRatio = yRatio,
                    scale = scale,
                    baseWidthDp = baseW,
                    baseHeightDp = baseH,
                    vkCode = vkCode,
                    gamepadBit = gamepadBit,
                    bgColorHex = bgColor,
                    accentColorHex = accentColor
                )
            )
        }
        return if (result.isEmpty()) null else result
    }

    private fun escape(text: String): String {
        val sb = StringBuilder(text.length + 4)
        for (ch in text) {
            when (ch) {
                '\\' -> sb.append("\\\\")
                '\t' -> sb.append("\\t")
                '\n' -> sb.append("\\n")
                '\r' -> {}
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun unescape(text: String): String {
        val sb = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            if (ch == '\\' && i + 1 < text.length) {
                when (text[i + 1]) {
                    '\\' -> { sb.append('\\'); i += 2; continue }
                    't' -> { sb.append('\t'); i += 2; continue }
                    'n' -> { sb.append('\n'); i += 2; continue }
                }
            }
            sb.append(ch)
            i++
        }
        return sb.toString()
    }
}

enum class GamepadKeyCategory(val label: String) {
    ALL("全部按键"),
    COMMON("常用游戏键"),
    LETTERS("字母 A-Z"),
    DIGITS("数字与小键盘"),
    NAV_FN("方向与功能键"),
    SYMBOLS("符号键")
}

data class GamepadKeyOption(
    val displayName: String,
    val shortLabel: String,
    val kind: GamepadControlKind,
    val vkCode: Int,
    val category: GamepadKeyCategory
)

object GamepadKeyPresets {
    val allOptions: List<GamepadKeyOption> = buildList {
        // 鼠标与常用游戏控制键
        add(GamepadKeyOption("鼠标左键（开火/按住）", "左键", GamepadControlKind.MOUSE_LEFT, 0, GamepadKeyCategory.COMMON))
        add(GamepadKeyOption("鼠标右键（瞄准/菜单）", "右键", GamepadControlKind.MOUSE_RIGHT, 0, GamepadKeyCategory.COMMON))
        add(GamepadKeyOption("鼠标中键（标记）", "中键", GamepadControlKind.MOUSE_MIDDLE, 0, GamepadKeyCategory.COMMON))
        add(GamepadKeyOption("Space 空格（跳跃）", "Space", GamepadControlKind.KEY_BUTTON, 0x20, GamepadKeyCategory.COMMON))
        add(GamepadKeyOption("Shift（冲刺/静步）", "Shift", GamepadControlKind.KEY_BUTTON, 0x10, GamepadKeyCategory.COMMON))
        add(GamepadKeyOption("Ctrl（蹲伏/技能）", "Ctrl", GamepadControlKind.KEY_BUTTON, 0x11, GamepadKeyCategory.COMMON))
        add(GamepadKeyOption("Alt（自由视角）", "Alt", GamepadControlKind.KEY_BUTTON, 0x12, GamepadKeyCategory.COMMON))
        add(GamepadKeyOption("Tab（背包/战绩）", "Tab", GamepadControlKind.KEY_BUTTON, 0x09, GamepadKeyCategory.COMMON))
        add(GamepadKeyOption("Esc（菜单/暂停）", "Esc", GamepadControlKind.KEY_BUTTON, 0x1B, GamepadKeyCategory.COMMON))
        add(GamepadKeyOption("Enter 回车（确认）", "Enter", GamepadControlKind.KEY_BUTTON, 0x0D, GamepadKeyCategory.COMMON))
        add(GamepadKeyOption("Backspace 退格", "Back", GamepadControlKind.KEY_BUTTON, 0x08, GamepadKeyCategory.COMMON))
        add(GamepadKeyOption("CapsLock 大小写", "Caps", GamepadControlKind.KEY_BUTTON, 0x14, GamepadKeyCategory.COMMON))
        add(GamepadKeyOption("Win 主页键", "Win", GamepadControlKind.KEY_BUTTON, 0x5B, GamepadKeyCategory.COMMON))

        // 方向与功能控制键
        add(GamepadKeyOption("↑ 上方向键", "↑", GamepadControlKind.KEY_BUTTON, 0x26, GamepadKeyCategory.NAV_FN))
        add(GamepadKeyOption("↓ 下方向键", "↓", GamepadControlKind.KEY_BUTTON, 0x28, GamepadKeyCategory.NAV_FN))
        add(GamepadKeyOption("← 左方向键", "←", GamepadControlKind.KEY_BUTTON, 0x25, GamepadKeyCategory.NAV_FN))
        add(GamepadKeyOption("→ 右方向键", "→", GamepadControlKind.KEY_BUTTON, 0x27, GamepadKeyCategory.NAV_FN))
        add(GamepadKeyOption("Insert 插入", "Ins", GamepadControlKind.KEY_BUTTON, 0x2D, GamepadKeyCategory.NAV_FN))
        add(GamepadKeyOption("Delete 删除", "Del", GamepadControlKind.KEY_BUTTON, 0x2E, GamepadKeyCategory.NAV_FN))
        add(GamepadKeyOption("Home 行首", "Home", GamepadControlKind.KEY_BUTTON, 0x24, GamepadKeyCategory.NAV_FN))
        add(GamepadKeyOption("End 行尾", "End", GamepadControlKind.KEY_BUTTON, 0x23, GamepadKeyCategory.NAV_FN))
        add(GamepadKeyOption("PageUp 上页", "PgUp", GamepadControlKind.KEY_BUTTON, 0x21, GamepadKeyCategory.NAV_FN))
        add(GamepadKeyOption("PageDown 下页", "PgDn", GamepadControlKind.KEY_BUTTON, 0x22, GamepadKeyCategory.NAV_FN))
        for (i in 1..12) {
            add(GamepadKeyOption("功能键 F$i", "F$i", GamepadControlKind.KEY_BUTTON, 0x6F + i, GamepadKeyCategory.NAV_FN))
        }

        // 字母 A..Z
        for (ch in 'A'..'Z') {
            add(GamepadKeyOption("字母 $ch", ch.toString(), GamepadControlKind.KEY_BUTTON, ch.code, GamepadKeyCategory.LETTERS))
        }

        // 主键盘数字 1..9, 0 & 小键盘 Numpad 0..9
        for (ch in '1'..'9') {
            add(GamepadKeyOption("数字 $ch", ch.toString(), GamepadControlKind.KEY_BUTTON, ch.code, GamepadKeyCategory.DIGITS))
        }
        add(GamepadKeyOption("数字 0", "0", GamepadControlKind.KEY_BUTTON, '0'.code, GamepadKeyCategory.DIGITS))
        for (i in 0..9) {
            add(GamepadKeyOption("小键盘 Num $i", "Num$i", GamepadControlKind.KEY_BUTTON, 0x60 + i, GamepadKeyCategory.DIGITS))
        }

        // 全套标点符号键
        add(GamepadKeyOption("反引号 ` / ~", "`", GamepadControlKind.KEY_BUTTON, 0xC0, GamepadKeyCategory.SYMBOLS))
        add(GamepadKeyOption("减号 - / _", "-", GamepadControlKind.KEY_BUTTON, 0xBD, GamepadKeyCategory.SYMBOLS))
        add(GamepadKeyOption("等号 = / +", "=", GamepadControlKind.KEY_BUTTON, 0xBB, GamepadKeyCategory.SYMBOLS))
        add(GamepadKeyOption("左括号 [ / {", "[", GamepadControlKind.KEY_BUTTON, 0xDB, GamepadKeyCategory.SYMBOLS))
        add(GamepadKeyOption("右括号 ] / }", "]", GamepadControlKind.KEY_BUTTON, 0xDD, GamepadKeyCategory.SYMBOLS))
        add(GamepadKeyOption("反斜杠 \\ / |", "\\", GamepadControlKind.KEY_BUTTON, 0xDC, GamepadKeyCategory.SYMBOLS))
        add(GamepadKeyOption("分号 ; / :", ";", GamepadControlKind.KEY_BUTTON, 0xBA, GamepadKeyCategory.SYMBOLS))
        add(GamepadKeyOption("引号 ' / \"", "'", GamepadControlKind.KEY_BUTTON, 0xDE, GamepadKeyCategory.SYMBOLS))
        add(GamepadKeyOption("逗号 , / <", ",", GamepadControlKind.KEY_BUTTON, 0xBC, GamepadKeyCategory.SYMBOLS))
        add(GamepadKeyOption("句号 . / >", ".", GamepadControlKind.KEY_BUTTON, 0xBE, GamepadKeyCategory.SYMBOLS))
        add(GamepadKeyOption("斜杠 / / ?", "/", GamepadControlKind.KEY_BUTTON, 0xBF, GamepadKeyCategory.SYMBOLS))
    }

    fun optionsForCategory(category: GamepadKeyCategory): List<GamepadKeyOption> =
        if (category == GamepadKeyCategory.ALL) allOptions else allOptions.filter { it.category == category }

    val gamepadBitOptions: List<Pair<String, Int>> = listOf(
        "仅发送键盘/鼠标按键（推荐）" to 0,
        "同时触发 手柄 A 键 (Bit 1)" to 0x01,
        "同时触发 手柄 B 键 (Bit 2)" to 0x02,
        "同时触发 手柄 X 键 (Bit 4)" to 0x04,
        "同时触发 手柄 Y 键 (Bit 8)" to 0x08
    )

    val colorThemes: List<Triple<String, String, String>> = listOf(
        Triple("青蓝 Cyan", "#0E293A", "#38BDF8"),
        Triple("翠绿 Green", "#0D3326", "#34D399"),
        Triple("琥珀 Amber", "#33230C", "#F59E0B"),
        Triple("珊瑚红 Red", "#38161C", "#F87171"),
        Triple("深灰 Slate", "#1E2433", "#F8FAFC")
    )

    fun indexOfControl(kind: GamepadControlKind, vkCode: Int): Int {
        val exact = allOptions.indexOfFirst { it.kind == kind && it.vkCode == vkCode }
        if (exact >= 0) return exact
        return allOptions.indexOfFirst { it.kind == GamepadControlKind.KEY_BUTTON && it.vkCode == 0x20 }.coerceAtLeast(0)
    }

    fun describeMapping(item: GamepadControlItem): String = when (item.kind) {
        GamepadControlKind.JOYSTICK -> "左摇杆 (WASD/方向键)"
        GamepadControlKind.MOUSE_LEFT -> "鼠标左键"
        GamepadControlKind.MOUSE_RIGHT -> "鼠标右键"
        GamepadControlKind.MOUSE_MIDDLE -> "鼠标中键"
        GamepadControlKind.KEY_BUTTON -> {
            val opt = allOptions.firstOrNull { it.kind == GamepadControlKind.KEY_BUTTON && it.vkCode == item.vkCode }
            val keyName = opt?.shortLabel ?: if (item.vkCode != 0) "VK(0x${item.vkCode.toString(16).uppercase()})" else "未绑定"
            val padName = when (item.gamepadBit) {
                0x01 -> " + 手柄A"
                0x02 -> " + 手柄B"
                0x04 -> " + 手柄X"
                0x08 -> " + 手柄Y"
                else -> ""
            }
            "$keyName$padName"
        }
    }
}

class GamepadLayoutRepository(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val profiles = linkedMapOf(
        0 to "通用手柄", 1 to "FPS 射击", 2 to "MOBA / 动作", 3 to "赛车 / 自定义",
        GamepadGamePresets.CS2 to "CS2",
        GamepadGamePresets.DELTA_FORCE to "三角洲行动",
        GamepadGamePresets.GENSHIN to "原神",
        GamepadGamePresets.MINECRAFT to "我的世界 · Java 版",
        GamepadGamePresets.VALORANT to "无畏契约",
        GamepadGamePresets.APEX to "Apex 英雄",
        GamepadGamePresets.WAVES to "鸣潮",
        GamepadGamePresets.ZZZ to "绝区零",
        GamepadGamePresets.TERRARIA to "泰拉瑞亚",
        GamepadGamePresets.STARDEW to "星露谷物语"
    )

    fun profileName(id: Int): String = profiles.getValue(id)
    fun activeProfileIndex(): Int = prefs.getInt(KEY_ACTIVE_PROFILE, 0).takeIf { it in profiles } ?: 0

    fun setActiveProfileIndex(index: Int) {
        require(index in profiles)
        prefs.edit().putInt(KEY_ACTIVE_PROFILE, index).apply()
    }

    fun useArrowKeys(): Boolean = prefs.getBoolean("stick_arrow_keys", false)

    fun setUseArrowKeys(enabled: Boolean) {
        prefs.edit().putBoolean("stick_arrow_keys", enabled).apply()
    }

    fun load(profileIndex: Int = activeProfileIndex()): List<GamepadControlItem> {
        val raw = prefs.getString(controlsKey(profileIndex), null)
        return GamepadLayoutSerializer.deserialize(raw) ?: GamepadControlItem.profileDefaults(profileIndex)
    }

    fun save(items: List<GamepadControlItem>, profileIndex: Int = activeProfileIndex()) {
        prefs.edit().putString(controlsKey(profileIndex), GamepadLayoutSerializer.serialize(items)).apply()
    }

    fun reset(profileIndex: Int = activeProfileIndex()): List<GamepadControlItem> {
        prefs.edit().remove(controlsKey(profileIndex)).apply()
        return GamepadControlItem.profileDefaults(profileIndex)
    }

    private fun controlsKey(profileId: Int): String {
        require(profileId in profiles || profileId == GamepadControlItem.NATIVE_PROFILE)
        return if (profileId == 0) KEY_CONTROLS else "${KEY_CONTROLS}_p$profileId"
    }

    companion object {
        private const val PREFS_NAME = "watch_gyro_gamepad_layout"
        private const val KEY_CONTROLS = "gamepad_controls_v1"
        private const val KEY_ACTIVE_PROFILE = "gamepad_active_profile_v1"
    }
}
