package com.watch.gyrotouchpad.model

internal object GamepadGamePresets {
    // IDs are persisted. Keep the original profiles 0–3 and the native HID layout 4.
    const val CS2 = 5
    const val DELTA_FORCE = 6
    const val GENSHIN = 7
    const val MINECRAFT = 8

    const val VALORANT = 9
    const val APEX = 10
    const val WAVES = 11
    const val ZZZ = 12
    const val TERRARIA = 13
    const val STARDEW = 14

    fun usesWasd(profileId: Int): Boolean = profileId in CS2..STARDEW

    fun cs2() = listOf(
        movement(),
        key("记分板", 0x09, "Tab", 0.10f, 0.16f),
        letter("购买", 'B', 0.27f, 0.16f),
        key("静步", 0x10, "Shift", 0.10f, 0.34f),
        key("下蹲", 0x11, "Ctrl", 0.27f, 0.34f),
        letter("检视", 'F', 0.10f, 0.93f),
        letter("丢弃", 'G', 0.27f, 0.93f),
        letter("切回上把", 'Q', 0.64f, 0.15f),
        letter("换弹", 'R', 0.79f, 0.43f),
        mouse("镜头/副攻", GamepadControlKind.MOUSE_RIGHT, 0.93f, 0.43f),
        letter("交互", 'E', 0.79f, 0.23f),
        mouse("开火", GamepadControlKind.MOUSE_LEFT, 0.93f, 0.66f, primary = true),
        key("跳跃", 0x20, "空格", 0.77f, 0.69f),
        letter("主武器", '1', 0.64f, 0.90f),
        letter("副武器", '2', 0.79f, 0.90f),
        letter("近战", '3', 0.93f, 0.90f),
        letter("投掷物", '4', 0.93f, 0.21f)
    )

    fun deltaForce() = listOf(
        movement(),
        letter("左探身", 'Q', 0.10f, 0.16f),
        letter("右探身", 'E', 0.27f, 0.16f),
        key("冲刺/屏息", 0x10, "Shift", 0.10f, 0.34f),
        letter("蹲伏", 'C', 0.27f, 0.34f),
        letter("卧倒", 'Z', 0.10f, 0.92f),
        key("背包/战绩", 0x09, "Tab", 0.27f, 0.92f),
        letter("地图", 'M', 0.42f, 0.92f),
        mouse("标记", GamepadControlKind.MOUSE_MIDDLE, 0.64f, 0.15f),
        letter("换弹", 'R', 0.79f, 0.43f),
        mouse("瞄准", GamepadControlKind.MOUSE_RIGHT, 0.93f, 0.43f),
        letter("交互/救援", 'F', 0.93f, 0.21f),
        mouse("开火", GamepadControlKind.MOUSE_LEFT, 0.93f, 0.66f, primary = true),
        key("跳跃/翻越", 0x20, "空格", 0.77f, 0.69f),
        letter("武器一", '1', 0.79f, 0.19f),
        letter("武器二", '2', 0.64f, 0.36f),
        letter("战术装备", 'X', 0.93f, 0.90f),
        letter("道具一", 'V', 0.64f, 0.90f),
        letter("道具二", 'G', 0.79f, 0.90f)
    )

    fun genshin() = listOf(
        movement().copy(yRatio = 0.73f),
        key("派蒙菜单", 0x1B, "Esc", 0.09f, 0.14f),
        letter("地图", 'M', 0.10f, 0.32f),
        mouse("元素视野", GamepadControlKind.MOUSE_MIDDLE, 0.26f, 0.32f),
        letter("背包", 'B', 0.76f, 0.13f),
        letter("角色一", '1', 0.93f, 0.13f),
        letter("角色二", '2', 0.93f, 0.27f),
        letter("角色三", '3', 0.93f, 0.41f),
        letter("角色四", '4', 0.93f, 0.55f),
        letter("交互/拾取", 'F', 0.65f, 0.47f),
        letter("元素爆发", 'Q', 0.78f, 0.48f),
        letter("元素战技", 'E', 0.78f, 0.66f),
        mouse("普攻/重击", GamepadControlKind.MOUSE_LEFT, 0.93f, 0.75f, primary = true),
        key("冲刺", 0x10, "Shift", 0.78f, 0.90f),
        key("跳跃/滑翔", 0x20, "空格", 0.93f, 0.94f),
        letter("弓箭瞄准", 'R', 0.64f, 0.74f),
        letter("小道具", 'Z', 0.42f, 0.92f)
    )

    fun minecraft() = listOf(
        movement(),
        letter("背包", 'E', 0.10f, 0.17f),
        letter("交换副手", 'F', 0.27f, 0.17f),
        key("疾跑", 0x11, "Ctrl", 0.10f, 0.35f),
        key("潜行", 0x10, "Shift", 0.27f, 0.35f),
        letter("丢弃", 'Q', 0.10f, 0.92f),
        key("暂停", 0x1B, "Esc", 0.27f, 0.92f),
        key("跳跃", 0x20, "空格", 0.79f, 0.90f),
        mouse("放置/使用", GamepadControlKind.MOUSE_RIGHT, 0.77f, 0.67f),
        mouse("破坏/攻击", GamepadControlKind.MOUSE_LEFT, 0.93f, 0.69f, primary = true)
    ) + (1..9).map { slot ->
        val index = slot - 1
        letter("快捷栏", '1' + index, 0.64f + 0.145f * (index % 3), 0.15f + 0.165f * (index / 3))
    }

    // Top left for menus, right thumb for actions. Keep the middle clear for camera input.
    fun extra(id: Int): List<GamepadControlItem> {
        val items = mutableListOf(movement())
        fun actions(left: String, right: String, vararg keys: Pair<Char, String>) {
            items += mouse(left, GamepadControlKind.MOUSE_LEFT, .90f, .72f, true)
            items += mouse(right, GamepadControlKind.MOUSE_RIGHT, .72f, .70f)
            keys.forEachIndexed { i, (vk, name) ->
                val x = if (i < 4) .10f + .17f * (i % 2) else .58f + .16f * ((i - 4) % 3)
                val y = if (i < 4) .15f + .19f * (i / 2) else .13f + .18f * ((i - 4) / 3)
                items += letter(name, vk, x, y)
            }
        }
        when (id) {
            VALORANT -> actions("开火", "瞄准", 'B' to "购买", '4' to "爆能器", 'F' to "互动", 'R' to "换弹",
                '1' to "主武器", '2' to "副武器", '3' to "近战", 'C' to "技能", 'Q' to "技能", 'E' to "招牌技", 'X' to "终极技")
            APEX -> actions("开火", "瞄准", 'M' to "地图", '4' to "治疗", 'E' to "互动", 'R' to "换弹",
                '1' to "武器一", '2' to "武器二", '3' to "收起", 'Q' to "战术", 'Z' to "绝招", 'G' to "投掷", 'V' to "近战")
            WAVES -> actions("普攻", "闪避", 'M' to "地图", 'T' to "探索", 'F' to "交互", 'B' to "背包",
                '1' to "角色一", '2' to "角色二", '3' to "角色三", 'Q' to "声骸", 'E' to "共鸣技", 'R' to "解放")
            ZZZ -> actions("普攻", "闪避", 'M' to "地图", 'F' to "交互", 'C' to "上一位", 'E' to "特殊技", 'Q' to "终结技")
            TERRARIA -> actions("使用", "交互", 'M' to "地图", 'H' to "治疗", 'E' to "抓钩", 'B' to "增益",
                '1' to "快捷栏", '2' to "快捷栏", '3' to "快捷栏", '4' to "快捷栏", '5' to "快捷栏", '6' to "快捷栏")
            STARDEW -> actions("工具", "交互", 'E' to "背包", 'F' to "日志", 'M' to "地图", 'X' to "检查",
                '1' to "工具栏", '2' to "工具栏", '3' to "工具栏", '4' to "工具栏", '5' to "工具栏", '6' to "工具栏")
            else -> error("Unknown game profile")
        }
        if (id != STARDEW) items += key(if (id == ZZZ) "下一位" else "跳跃", 0x20, "空格", .73f, .90f)
        if (id == VALORANT || id == APEX) items += key("蹲下", 0x11, "Ctrl", .55f, .89f)
        if (id == VALORANT || id == APEX || id == STARDEW)
            items += key(if (id == APEX) "疾跑" else "步行", 0x10, "Shift", .20f, .91f)
        items += key(if (id == TERRARIA) "背包" else "菜单", 0x1B, "Esc", .43f, .14f)
        return items
    }

    private fun movement() = GamepadControlItem(
        "move", "移动\nWASD", GamepadControlKind.JOYSTICK, GamepadControlShape.CIRCLE,
        0.19f, 0.63f, baseWidthDp = 122f, baseHeightDp = 122f
    )

    private fun letter(action: String, key: Char, x: Float, y: Float) =
        key(action, key.code, key.toString(), x, y)

    private fun key(action: String, code: Int, keyName: String, x: Float, y: Float) = GamepadControlItem(
        "key_$code", "$action\n$keyName", GamepadControlKind.KEY_BUTTON, GamepadControlShape.ROUND_RECT,
        x, y, baseWidthDp = 56f, baseHeightDp = 40f, vkCode = code
    )

    private fun mouse(action: String, kind: GamepadControlKind, x: Float, y: Float, primary: Boolean = false): GamepadControlItem {
        val label = when (kind) {
            GamepadControlKind.MOUSE_LEFT -> "左键"
            GamepadControlKind.MOUSE_RIGHT -> "右键"
            GamepadControlKind.MOUSE_MIDDLE -> "中键"
            else -> error("Expected a mouse button")
        }
        return GamepadControlItem(
            kind.name.lowercase(), "$action\n$label", kind, GamepadControlShape.ROUND_RECT,
            x, y, baseWidthDp = if (primary) 66f else 57f, baseHeightDp = if (primary) 57f else 44f,
            bgColorHex = if (primary) "#38161C" else "#0E293A",
            accentColorHex = if (primary) "#FF858F" else "#70CCFF"
        )
    }
}
