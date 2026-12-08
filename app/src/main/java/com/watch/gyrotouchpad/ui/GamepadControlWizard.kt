package com.watch.gyrotouchpad.ui

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.watch.gyrotouchpad.model.GamepadControlItem
import com.watch.gyrotouchpad.model.GamepadControlKind
import com.watch.gyrotouchpad.model.GamepadControlShape
import com.watch.gyrotouchpad.model.GamepadKeyCategory
import com.watch.gyrotouchpad.model.GamepadKeyOption
import com.watch.gyrotouchpad.model.GamepadKeyPresets
import java.util.UUID
import kotlin.math.roundToInt

internal class GamepadControlWizard(
    private val context: Context,
    private val existing: GamepadControlItem?,
    private val nativeMode: Boolean,
    private val onPlace: (GamepadControlItem) -> Unit,
    private val onDelete: (() -> Unit)?
) {
    private val editingStick = existing?.kind == GamepadControlKind.JOYSTICK
    private val stepCount = if (editingStick) 2 else 3
    private var step = if (editingStick) Step.APPEARANCE else Step.MAPPING
    private var category = GamepadKeyCategory.COMMON
    private var mapping = initialMapping()
    private var gamepadBit = existing?.gamepadBit ?: 1
    private var shape = existing?.shape ?: GamepadControlShape.CIRCLE
    private var label = existing?.label ?: suggestedLabel()
    private var fill = existing?.bgColorHex ?: GamepadKeyPresets.colorThemes.first().second
    private var accent = existing?.accentColorHex ?: GamepadKeyPresets.colorThemes.first().third
    private val headingColor = Color.rgb(232, 240, 251)
    private val secondaryColor = Color.rgb(166, 186, 210)
    private val content = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        isFocusableInTouchMode = true
        setPadding(dp(16), dp(7), dp(16), dp(10))
    }
    private val scroll = ScrollView(context).apply {
        addView(content, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }
    private var appearanceName: EditText? = null
    private lateinit var dialog: AlertDialog

    fun show() {
        val builder = AlertDialog.Builder(context).setView(scroll)
            .setPositiveButton("下一步", null)
            .setNegativeButton("取消", null)
        if (onDelete != null) {
            builder.setNeutralButton("删除") { _, _ -> onDelete.invoke() }
        }
        dialog = builder.create()
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN or
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener {
            if (step == Step.APPEARANCE && !editingStick) {
                appearanceName?.let { label = it.text.toString() }
                step = Step.MAPPING
                render()
            } else {
                dialog.dismiss()
            }
        }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            if (step == Step.MAPPING) {
                step = Step.APPEARANCE
                render()
            } else {
                appearanceName?.let { label = it.text.toString() }
                val button = createDraft()
                dialog.dismiss()
                onPlace(button)
            }
        }
        render(animate = false)
    }

    private fun render(animate: Boolean = true) {
        appearanceName = null
        content.removeAllViews()
        val stageNumber = if (step == Step.MAPPING || editingStick) 1 else 2
        val title = if (step == Step.MAPPING) "选功能" else "选外观"
        addLabel("$stageNumber / $stepCount　$title", 16, headingColor)
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).text = if (step == Step.APPEARANCE && !editingStick) "上一步" else "取消"
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).text = if (step == Step.MAPPING) "下一步" else "去画布放置"
        if (step == Step.MAPPING) buildMappingStep() else buildAppearanceStep()
        content.requestFocus()
        scroll.scrollTo(0, 0)
        if (animate) content.animatePanelIn(horizontalDp = 6f)
    }

    private fun buildMappingStep() {
        if (nativeMode) {
            addLabel("选择发送给游戏的蓝牙手柄按键")
            val labels = listOf("A", "B", "X", "Y")
            val bits = listOf(1, 2, 4, 8)
            val buttons = mutableListOf<Pair<TextView, Int>>()
            val row = row(content)
            labels.zip(bits).forEach { (name, bit) ->
                val tile = choice(name, bit == gamepadBit)
                row.addView(tile, tileParams())
                buttons.add(tile to bit)
                tile.setOnClickListener {
                    val autoName = label.isBlank() || label == suggestedLabel()
                    gamepadBit = bit
                    if (autoName) label = suggestedLabel()
                    buttons.forEach { (view, selectedBit) -> paintChoice(view, selectedBit == bit) }
                }
            }
            return
        }

        val strip = HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false }
        val categoryRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        strip.addView(categoryRow)
        content.addView(strip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(47)))
        val grid = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        content.addView(grid)
        val categories = listOf(
            "常用" to GamepadKeyCategory.COMMON,
            "字母" to GamepadKeyCategory.LETTERS,
            "数字" to GamepadKeyCategory.DIGITS,
            "方向 / 功能" to GamepadKeyCategory.NAV_FN,
            "符号" to GamepadKeyCategory.SYMBOLS,
            "全部" to GamepadKeyCategory.ALL
        )
        val categoryButtons = mutableListOf<Pair<TextView, GamepadKeyCategory>>()
        fun fillGrid() {
            grid.removeAllViews()
            val options = GamepadKeyPresets.optionsForCategory(category).toMutableList()
            if (mapping.category == category && mapping !in options) options.add(0, mapping)
            val buttons = mutableListOf<Pair<TextView, GamepadKeyOption>>()
            for (pair in options.chunked(2)) {
                val line = row(grid)
                pair.forEach { option ->
                    val tile = choice(option.displayName, option == mapping)
                    buttons.add(tile to option)
                    line.addView(tile, tileParams())
                    tile.setOnClickListener {
                        val autoName = label.isBlank() || label == suggestedLabel()
                        mapping = option
                        if (autoName) label = suggestedLabel()
                        buttons.forEach { (view, key) -> paintChoice(view, key == option) }
                    }
                }
                if (pair.size == 1) line.addView(View(context), tileParams())
            }
        }
        categories.forEach { (name, item) ->
            val tile = choice(name, item == category)
            categoryButtons.add(tile to item)
            categoryRow.addView(tile, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(39)).apply {
                marginEnd = dp(5)
            })
            tile.setOnClickListener {
                category = item
                categoryButtons.forEach { (view, thisCategory) -> paintChoice(view, thisCategory == category) }
                fillGrid()
            }
        }
        fillGrid()
    }

    private fun buildAppearanceStep() {
        val preview = TextView(context).apply {
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            textSize = 17f
            setTextColor(headingColor)
            maxLines = 2
        }
        val previewHolder = LinearLayout(context).apply {
            gravity = Gravity.CENTER
            background = UiTheme.pillDrawable(UiTheme.cardFillColor(), dp(15).toFloat())
            addView(preview)
        }
        content.addView(previewHolder, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(91)).apply {
            bottomMargin = dp(6)
        })
        fun drawPreview() {
            val previewShape = if (editingStick) GamepadControlShape.CIRCLE else shape
            val dimensions = when (previewShape) {
                GamepadControlShape.CIRCLE -> 72 to 72
                GamepadControlShape.PILL -> 126 to 43
                GamepadControlShape.ROUND_RECT -> 112 to 54
            }
            preview.layoutParams = LinearLayout.LayoutParams(dp(dimensions.first), dp(dimensions.second))
            preview.text = appearanceName?.text?.toString()?.ifBlank { suggestedLabel() } ?: label.ifBlank { suggestedLabel() }
            val baseColor = runCatching { Color.parseColor(fill) }.getOrDefault(UiTheme.buttonFillColor())
            val rim = runCatching { Color.parseColor(accent) }.getOrDefault(UiTheme.accentText())
            preview.background = if (previewShape == GamepadControlShape.CIRCLE) {
                UiTheme.circleDrawable(baseColor, rim, dp(2).toFloat())
            } else {
                UiTheme.pillDrawable(baseColor, dp(if (previewShape == GamepadControlShape.PILL) 24 else 12).toFloat(), rim, dp(2).toFloat())
            }
        }
        appearanceName = EditText(context).apply {
            hint = "显示名称"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            maxLines = 2
            setText(label)
            contentDescription = "按键显示名称"
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { drawPreview() }
                override fun afterTextChanged(s: android.text.Editable?) = Unit
            })
        }
        content.addView(appearanceName)
        if (!editingStick) {
            addLabel("形状")
            val shapeRow = row(content)
            val shapeItems = listOf("圆形" to GamepadControlShape.CIRCLE, "圆角矩形" to GamepadControlShape.ROUND_RECT,
                "胶囊" to GamepadControlShape.PILL)
            val shapeButtons = shapeItems.map { (name, key) ->
                (choice(name, key == shape) to key).also { shapeRow.addView(it.first, tileParams()) }
            }
            shapeButtons.forEach { (button, key) ->
                button.setOnClickListener {
                    shape = key
                    shapeButtons.forEach { (item, itemShape) -> paintChoice(item, itemShape == shape) }
                    drawPreview()
                }
            }

            addLabel("配色")
            val swatchRow = row(content)
            GamepadKeyPresets.colorThemes.forEach { (name, bg, color) ->
                TextView(context).apply {
                    contentDescription = name
                    gravity = Gravity.CENTER
                    textSize = 17f
                    setTextColor(Color.BLACK)
                    swatchRow.addView(this, tileParams())
                    setOnClickListener {
                        fill = bg
                        accent = color
                        drawPreview()
                        refreshSwatches(swatchRow)
                    }
                }
            }
            refreshSwatches(swatchRow)
        }
        drawPreview()
    }

    private fun refreshSwatches(row: LinearLayout) {
        GamepadKeyPresets.colorThemes.forEachIndexed { index, (_, _, color) ->
            val tile = row.getChildAt(index) as TextView
            val selected = color.equals(accent, ignoreCase = true)
            tile.text = if (selected) "✓" else ""
            tile.isSelected = selected
            tile.background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(Color.parseColor(color))
                if (selected) setStroke(dp(2), Color.WHITE)
            }
        }
    }

    private fun createDraft(): GamepadControlItem {
        val name = label.trim().ifEmpty { suggestedLabel() }
        if (editingStick) return checkNotNull(existing).copy(label = name)
        val sameShape = existing?.shape == shape
        val defaultSize = when (shape) {
            GamepadControlShape.CIRCLE -> 54f to 54f
            GamepadControlShape.ROUND_RECT -> 72f to 46f
            GamepadControlShape.PILL -> 70f to 40f
        }
        val kind = if (nativeMode) GamepadControlKind.KEY_BUTTON else mapping.kind
        return GamepadControlItem(
            id = existing?.id ?: "custom_${UUID.randomUUID()}",
            label = name,
            kind = kind,
            shape = shape,
            xRatio = existing?.xRatio ?: 0.50f,
            yRatio = existing?.yRatio ?: 0.45f,
            scale = existing?.scale ?: 1f,
            baseWidthDp = if (sameShape) checkNotNull(existing).baseWidthDp else defaultSize.first,
            baseHeightDp = if (sameShape) checkNotNull(existing).baseHeightDp else defaultSize.second,
            vkCode = if (nativeMode) 0 else mapping.vkCode,
            gamepadBit = if (nativeMode) gamepadBit else existing?.gamepadBit ?: 0,
            bgColorHex = fill,
            accentColorHex = accent
        )
    }

    private fun initialMapping(): GamepadKeyOption {
        val kind = existing?.kind ?: GamepadControlKind.KEY_BUTTON
        val vk = existing?.vkCode ?: 0x20
        return GamepadKeyPresets.allOptions.firstOrNull { it.kind == kind && it.vkCode == vk }
            ?: GamepadKeyOption("原有按键 $vk", existing?.label ?: "Space", kind, vk, GamepadKeyCategory.COMMON)
    }

    private fun suggestedLabel(): String = if (nativeMode && !editingStick) {
        when (gamepadBit) { 2 -> "B"; 4 -> "X"; 8 -> "Y"; else -> "A" }
    } else mapping.shortLabel

    private fun addLabel(text: String, size: Int = 13, color: Int = secondaryColor) {
        content.addView(TextView(context).apply {
            this.text = text
            textSize = size.toFloat()
            setTextColor(color)
            setPadding(0, dp(5), 0, dp(6))
        })
    }

    private fun row(parent: LinearLayout): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        parent.addView(this, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun tileParams() = LinearLayout.LayoutParams(0, dp(44), 1f).apply {
        marginEnd = dp(4)
        bottomMargin = dp(5)
    }

    private fun choice(label: String, selected: Boolean) = TextView(context).apply {
        text = label
        gravity = Gravity.CENTER
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        setPadding(dp(7), 0, dp(7), 0)
        textSize = 12f
        paintChoice(this, selected)
    }

    private fun paintChoice(view: TextView, selected: Boolean) {
        view.isSelected = selected
        view.setTextColor(if (selected) UiTheme.onAccentText() else headingColor)
        view.background = UiTheme.pressablePillDrawable(
            if (selected) UiTheme.accentPrimary() else UiTheme.buttonFillColor(), dp(10).toFloat()
        )
    }

    private fun dp(value: Int) = (value * context.resources.displayMetrics.density).roundToInt()

    private enum class Step { MAPPING, APPEARANCE }
}
