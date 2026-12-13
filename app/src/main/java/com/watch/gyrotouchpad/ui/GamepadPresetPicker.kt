package com.watch.gyrotouchpad.ui

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.ViewGroup
import android.view.Window
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.watch.gyrotouchpad.model.GamepadGamePresets
import kotlin.math.roundToInt

internal class GamepadPresetPicker(
    private val context: Context,
    private val activeId: Int,
    private val nameOf: (Int) -> String,
    private val onSelect: (Int) -> Unit,
    private val onToggleMovement: (() -> Unit)?,
    private val alternateMovement: Boolean
) {
    private data class Preset(val id: Int, val description: String)
    private data class Category(val name: String, val ids: List<Int>)

    private val presets = listOf(
        Preset(GamepadGamePresets.CS2, "竞技射击 · 开火、投掷物与购买"),
        Preset(GamepadGamePresets.DELTA_FORCE, "战术射击 · 探身、装备与救援"),
        Preset(GamepadGamePresets.GENSHIN, "动作冒险 · 手机版操作布局"),
        Preset(GamepadGamePresets.MINECRAFT, "生存建造 · 快捷栏与方块交互"),
        Preset(GamepadGamePresets.VALORANT, "购买、技能与爆能器"),
        Preset(GamepadGamePresets.APEX, "战术、绝招与治疗"),
        Preset(GamepadGamePresets.WAVES, "共鸣、声骸与切换角色"),
        Preset(GamepadGamePresets.ZZZ, "支援换人、闪避与特殊技"),
        Preset(GamepadGamePresets.TERRARIA, "抓钩、增益与物品栏"),
        Preset(GamepadGamePresets.STARDEW, "农具、日志与互动"),
        Preset(0, "通用键鼠与摇杆"),
        Preset(1, "瞄准、换弹和常见射击动作"),
        Preset(2, "技能、道具和移动"),
        Preset(3, "转向、油门与刹车，可自由修改")
    )

    private val categories = listOf(
        Category("全部", presets.map { it.id }),
        Category("射击", listOf(GamepadGamePresets.CS2, GamepadGamePresets.DELTA_FORCE, GamepadGamePresets.VALORANT, GamepadGamePresets.APEX, 1)),
        Category("动作冒险", listOf(GamepadGamePresets.GENSHIN, GamepadGamePresets.WAVES, GamepadGamePresets.ZZZ)),
        Category("生存建造", listOf(GamepadGamePresets.MINECRAFT, GamepadGamePresets.TERRARIA, GamepadGamePresets.STARDEW)),
        Category("MOBA", listOf(2)),
        Category("竞速", listOf(3)),
        Category("通用", listOf(0))
    )

    fun show() {
        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), dp(10))
            background = UiTheme.pillDrawable(UiTheme.cardFillColor(), dp(20).toFloat(), UiTheme.hairlineColor())
        }
        val header = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(label("手柄布局", 18f, primary = true), LinearLayout.LayoutParams(0, dp(40), 1f))
        header.addView(chip("关闭") { dialog.dismiss() }, LinearLayout.LayoutParams(dp(56), dp(40)))
        panel.addView(header)

        val filters = LinearLayout(context)
        val filterScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(filters, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        panel.addView(filterScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(38)).apply {
            topMargin = dp(6)
            bottomMargin = dp(8)
        })

        val rows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val list = ScrollView(context).apply {
            addView(rows, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        panel.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        if (onToggleMovement != null) {
            val title = if (alternateMovement) "摇杆：方向键 · 点击切换" else "摇杆：WASD · 点击切换"
            panel.addView(chip(title) {
                onToggleMovement.invoke()
                dialog.dismiss()
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(38)).apply {
                topMargin = dp(6)
            })
        }

        fun showCategory(index: Int) {
            categories.indices.forEach { i ->
                styleChip(filters.getChildAt(i) as TextView, i == index)
            }
            rows.removeAllViews()
            val ids = categories[index].ids
            for (preset in presets.filter { it.id in ids }) {
                val selected = preset.id == activeId
                val item = LinearLayout(context).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(12), dp(5), dp(12), dp(5))
                    minimumHeight = dp(58)
                    isSelected = selected
                    background = UiTheme.pressablePillDrawable(UiTheme.buttonFillColor(), dp(12).toFloat())
                    setOnClickListener {
                        onSelect(preset.id)
                        dialog.dismiss()
                    }
                }
                val texts = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
                texts.addView(label(nameOf(preset.id), 15f, primary = true).apply {
                    if (selected) setTextColor(UiTheme.accentText())
                })
                texts.addView(label(preset.description, 12f))
                item.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                item.addView(label(if (selected) "已选" else "›", if (selected) 12f else 20f).apply {
                    if (selected) setTextColor(UiTheme.accentText())
                })
                rows.addView(item, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = dp(6)
                })
            }
            list.scrollTo(0, 0)
            rows.animatePanelIn()
        }

        categories.forEachIndexed { index, category ->
            filters.addView(chip(category.name) { showCategory(index) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT).apply {
                    marginEnd = dp(6)
                })
        }
        showCategory(0)
        dialog.setContentView(panel)
        dialog.setCanceledOnTouchOutside(true)
        dialog.show()
        val screen = context.resources.displayMetrics
        dialog.window?.apply {
            if (android.os.Build.VERSION.SDK_INT >= 31 && UiTheme.isGlassActive) {
                addFlags(android.view.WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                attributes = attributes.apply { blurBehindRadius = dp(14) }
            }
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(minOf(screen.widthPixels - dp(26), dp(540)), minOf((screen.heightPixels * 0.82f).roundToInt(), dp(548)))
        }
        panel.animatePanelIn()
    }

    private fun label(text: String, size: Float, primary: Boolean = false) = TextView(context).apply {
        this.text = text
        gravity = Gravity.CENTER_VERTICAL
        textSize = size
        setTextColor(if (primary) Color.rgb(235, 243, 253) else Color.rgb(168, 183, 203))
        if (primary) typeface = Typeface.DEFAULT_BOLD
    }

    private fun chip(text: String, onClick: () -> Unit) = label(text, 13f, primary = true).apply {
        gravity = Gravity.CENTER
        setPadding(dp(10), 0, dp(10), 0)
        styleChip(this, false)
        setOnClickListener { onClick() }
    }

    private fun styleChip(view: TextView, selected: Boolean) {
        view.isSelected = selected
        view.setTextColor(if (selected) UiTheme.onAccentText() else Color.rgb(235, 243, 253))
        view.background = UiTheme.pressablePillDrawable(
            if (selected) UiTheme.accentPrimary() else UiTheme.buttonFillColor(), dp(11).toFloat()
        )
    }

    private fun dp(value: Int) = (value * context.resources.displayMetrics.density).roundToInt()
}
