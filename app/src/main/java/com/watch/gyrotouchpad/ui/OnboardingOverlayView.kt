package com.watch.gyrotouchpad.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import com.watch.gyrotouchpad.hid.HidConnectionState
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import com.watch.gyrotouchpad.model.TouchpadSettings
import com.watch.gyrotouchpad.model.VolumeKeyMode
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 首次启动新手引导浮层（手机 / 手表自适应）：
 * - 分步引导：蓝牙直连、空鼠与手势、遥控与键盘、自定义全屏手柄
 * - 内置「个性化灵敏度设置」预设与实时滑块调优
 */
class OnboardingOverlayView(
    context: Context,
    private val isWatch: Boolean,
    initialSettings: TouchpadSettings,
    private val onSettingsUpdated: (TouchpadSettings) -> Unit,
    private val onFinish: (openBtPicker: Boolean) -> Unit
) : FrameLayout(context) {

    private data class GuideStep(
        val title: String,
        val body: String,
        val showSensitivityPanel: Boolean = false,
        val showVolumePanel: Boolean = false
    )

    private val density = resources.displayMetrics.density
    private fun dp(v: Float): Int = (v * density).roundToInt()
    private var workingSettings: TouchpadSettings = initialSettings
    private var suppressSliderEvents = false
    private var connection: HidConnectionState = HidConnectionState.Initializing
    private val scroll = ScrollView(context)
    private val steps = buildList {
        add(GuideStep(
            "连接你的电脑",
            "打开电脑蓝牙，在设备列表中点选电脑。首次连接时，请在两端确认配对。"
        ))
        add(if (isWatch) GuideStep(
            "抬腕移动光标",
            "进入全屏触控板，轻转手腕控制方向。\n\n轻点选中，双击打开。长按后移动手腕可拖拽，原地长按再松手是右键。"
        ) else GuideStep(
            "用手指或体感移动",
            "单指移动，轻点选中，双击打开。双指轻点是右键，上下滑滚动，左右滑切页，捏合可缩放。\n\n点顶部「体感」可开关空中鼠标。输入文字时默认暂停体感。"
        ))
        if (!isWatch) add(GuideStep(
            "选择音量键功能",
            "为手机侧边音量键选择操作。随时可从顶部「音量键」按钮修改。",
            showVolumePanel = true
        ))
        add(GuideStep("选择手感", "选一档作为起点，也可以单独微调。", showSensitivityPanel = true))
        add(if (isWatch) GuideStep(
            "准备就绪",
            "主页可进入快捷遥控或全屏触控板。需要换电脑时，打开蓝牙设备列表。"
        ) else GuideStep(
            "试试键盘和手柄",
            "横屏键盘可拖动分隔条调节触控板大小。\n\n手柄页点布局名切换预设。全屏时滑动空白处调整视角，长按「返回」就能编辑按键。"
        ))
    }

    private var currentStep = 0

    private val stepBadgeText: TextView
    private val connectionBadge: TextView
    private val titleText: TextView
    private val bodyText: TextView

    // 个性化灵敏度设置区
    private val sensitivityContainer: LinearLayout
    private val volumeModeContainer: LinearLayout
    private val volumeModeButtons = mutableMapOf<VolumeKeyMode, TextView>()
    private val presetBtns = mutableListOf<Triple<String, TextView, Triple<Float, Float, Float>>>()
    private val gyroSensValueText: TextView
    private val gyroSensSeekBar: SeekBar
    private val antiShakeValueText: TextView
    private val antiShakeSeekBar: SeekBar
    private var touchSensValueText: TextView? = null
    private var touchSensSeekBar: SeekBar? = null


    private val dotsRow: LinearLayout
    private val prevBtn: TextView
    private val btActionBtn: TextView
    private val nextBtn: TextView

    init {
        isClickable = true
        isFocusable = true
        background = UiTheme.createBackdropDrawable()
        layoutParams = LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )

        scroll.apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            layoutParams = LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val centerWrap = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(
                dp(if (isWatch) 10f else 20f),
                dp(if (isWatch) 12f else 44f),
                dp(if (isWatch) 10f else 20f),
                dp(if (isWatch) 12f else 24f)
            )
            layoutParams = LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = borderedDrawable(UiTheme.cardFillColor(), UiTheme.hairlineColor(), dp(if (isWatch) 18f else 22f))
            setPadding(
                dp(if (isWatch) 11f else 18f),
                dp(if (isWatch) 11f else 16f),
                dp(if (isWatch) 11f else 18f),
                dp(if (isWatch) 11f else 16f)
            )
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        // 顶部步骤标签 + 跳过
        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        stepBadgeText = TextView(context).apply {
            textSize = if (isWatch) 10.5f else 12f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(UiTheme.accentPrimary())
            background = pillDrawable(Color.parseColor("#0E2436"), dp(10f))
            setPadding(dp(8f), dp(3f), dp(8f), dp(3f))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        headerRow.addView(stepBadgeText)

        headerRow.addView(View(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
        })

        headerRow.addView(TextView(context).apply {
            text = "跳过"
            textSize = if (isWatch) 11f else 12.5f
            setTextColor(Color.parseColor("#94A3B8"))
            setPadding(dp(8f), dp(4f), dp(4f), dp(4f))
            setOnClickListener { onFinish(false) }
        })
        card.addView(headerRow)

        connectionBadge = TextView(context).apply {
            textSize = if (isWatch) 11f else 14f
            gravity = Gravity.CENTER
            setPadding(dp(10f), dp(10f), dp(10f), dp(10f))
            background = UiTheme.segmentedTrackDrawable(dp(12f).toFloat())
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12f) }
        }

        titleText = TextView(context).apply {
            textSize = if (isWatch) 15f else 23f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.parseColor("#F8FAFC"))
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(if (isWatch) 5f else 10f)
            }
        }
        card.addView(titleText)
        card.addView(connectionBadge)

        bodyText = TextView(context).apply {
            textSize = if (isWatch) 12f else 15f
            setTextColor(Color.parseColor("#CBD5E1"))
            setLineSpacing(dp(2.5f).toFloat(), 1.15f)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(if (isWatch) 5f else 8f)
            }
        }
        card.addView(bodyText)

        volumeModeContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = UiTheme.pillDrawable(UiTheme.cardFillColor(), dp(14f).toFloat())
            setPadding(dp(8f), dp(8f), dp(8f), dp(8f))
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10f) }
        }
        val volumeModes = VolumeKeyMode.entries
        volumeModes.chunked(2).forEach { pair ->
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(-1, dp(42f)).apply {
                    if (volumeModeContainer.childCount > 0) topMargin = dp(6f)
                }
            }
            pair.forEachIndexed { i, mode ->
                val btn = TextView(context).apply {
                    text = mode.label
                    gravity = Gravity.CENTER
                    textSize = if (isWatch) 10f else 12f
                    typeface = Typeface.DEFAULT_BOLD
                    background = UiTheme.pressablePillDrawable(UiTheme.buttonFillColor(), dp(10f).toFloat())
                    setTextColor(Color.parseColor("#CBD5E1"))
                    layoutParams = LinearLayout.LayoutParams(0, -1, 1f).apply {
                        if (i == 0) marginEnd = dp(5f) else marginStart = dp(5f)
                    }
                    setOnClickListener {
                        applySettingsChange(workingSettings.copy(volumeKeyMode = mode))
                        syncVolumeChoices()
                    }
                }
                volumeModeButtons[mode] = btn
                row.addView(btn)
            }
            volumeModeContainer.addView(row)
        }
        card.addView(volumeModeContainer)

        // ========== 个性化灵敏度设置面板 ==========
        sensitivityContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            background = borderedDrawable(UiTheme.bgBaseColor(), UiTheme.hairlineColor(), dp(14f))
            setPadding(dp(if (isWatch) 8f else 12f), dp(if (isWatch) 8f else 10f), dp(if (isWatch) 8f else 12f), dp(if (isWatch) 8f else 10f))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(if (isWatch) 6f else 10f)
            }
        }

        val presetRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(if (isWatch) 34f else 42f)
            ).apply {
                bottomMargin = dp(if (isWatch) 6f else 10f)
            }
        }
        val presets = listOf(
            "沉稳" to Triple(2.0f, 0.20f, 1.8f),
            "均衡" to Triple(3.0f, 0.10f, 2.0f),
            "极速" to Triple(4.0f, 0.10f, 2.2f)
        )
        presets.forEachIndexed { idx, (name, cfg) ->
            val btn = TextView(context).apply {
                text = name
                textSize = if (isWatch) 11f else 12f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                    if (idx < presets.lastIndex) marginEnd = dp(5f)
                }
                setOnClickListener {
                    applySettingsChange(
                        workingSettings.copy(
                            sensitivity = cfg.first,
                            antiShakeStrength = cfg.second,
                            touchSensitivity = cfg.third
                        )
                    )
                }
            }
            presetBtns.add(Triple(name, btn, cfg))
            presetRow.addView(btn)
        }
        sensitivityContainer.addView(presetRow)

        // 空鼠灵敏度滑块
        val gyroHead = buildSliderHeader("体感灵敏度")
        gyroSensValueText = gyroHead.second
        sensitivityContainer.addView(gyroHead.first)
        gyroSensSeekBar = SeekBar(context).apply {
            max = 49
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (!fromUser || suppressSliderEvents) return
                    val value = ((progress * 2 + 2) / 10f).coerceIn(
                        TouchpadSettings.MIN_SENSITIVITY,
                        TouchpadSettings.MAX_SENSITIVITY
                    )
                    applySettingsChange(workingSettings.copy(sensitivity = value))
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        sensitivityContainer.addView(gyroSensSeekBar)

        // 防抖强度滑块
        val antiHead = buildSliderHeader("防抖强度", topGapDp = 6)
        antiShakeValueText = antiHead.second
        sensitivityContainer.addView(antiHead.first)
        antiShakeSeekBar = SeekBar(context).apply {
            max = 20
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (!fromUser || suppressSliderEvents) return
                    val value = (progress / 20f).coerceIn(
                        TouchpadSettings.MIN_ANTI_SHAKE,
                        TouchpadSettings.MAX_ANTI_SHAKE
                    )
                    applySettingsChange(workingSettings.copy(antiShakeStrength = value))
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        sensitivityContainer.addView(antiShakeSeekBar)

        // 手机端额外提供触屏滑鼠速度
        if (!isWatch) {
            val touchHead = buildSliderHeader("触屏滑鼠速度", topGapDp = 6)
            touchSensValueText = touchHead.second
            sensitivityContainer.addView(touchHead.first)
            touchSensSeekBar = SeekBar(context).apply {
                max = 95
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                        if (!fromUser || suppressSliderEvents) return
                        val value = ((progress + 5) / 10f).coerceIn(
                            TouchpadSettings.MIN_TOUCH_SENS,
                            TouchpadSettings.MAX_TOUCH_SENS
                        )
                        applySettingsChange(workingSettings.copy(touchSensitivity = value))
                    }
                    override fun onStartTrackingTouch(sb: SeekBar?) {}
                    override fun onStopTrackingTouch(sb: SeekBar?) {}
                })
            }
            sensitivityContainer.addView(touchSensSeekBar)
        }
        card.addView(sensitivityContainer)

        dotsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(if (isWatch) 8f else 14f)
            }
        }
        card.addView(dotsRow)

        val btnRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(if (isWatch) 38f else 48f)
            ).apply {
                topMargin = dp(if (isWatch) 8f else 14f)
            }
        }

        prevBtn = TextView(context).apply {
            text = "上一步"
            setTextColor(Color.parseColor("#CBD5E1"))
            textSize = if (isWatch) 11.5f else 13f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = pillDrawable(UiTheme.buttonFillColor(), dp(13f))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                marginEnd = dp(6f)
            }
            setOnClickListener {
                if (currentStep > 0) {
                    currentStep--
                    renderStep()
                }
            }
        }
        btnRow.addView(prevBtn)

        btActionBtn = TextView(context).apply {
            text = "去连蓝牙"
            setTextColor(UiTheme.accentPrimary())
            textSize = if (isWatch) 11.5f else 13f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = borderedDrawable(Color.parseColor("#0D2131"), UiTheme.accentPrimary(), dp(13f))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                marginEnd = dp(6f)
            }
            setOnClickListener { onFinish(true) }
        }
        btActionBtn.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(if (isWatch) 36f else 46f)
        ).apply { topMargin = dp(10f) }
        card.addView(btActionBtn)

        nextBtn = TextView(context).apply {
            setTextColor(UiTheme.onAccentText())
            textSize = if (isWatch) 11.5f else 13f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.35f)
            setOnClickListener {
                if (currentStep < steps.lastIndex) {
                    currentStep++
                    renderStep()
                } else {
                    onFinish(false)
                }
            }
        }
        btnRow.addView(nextBtn)

        card.addView(btnRow)
        centerWrap.addView(card)
        scroll.addView(centerWrap)
        addView(scroll)

        syncSettings(initialSettings)
        renderStep()
    }

    fun syncSettings(settings: TouchpadSettings) {
        workingSettings = settings
        suppressSliderEvents = true
        gyroSensValueText.text = String.format("%.1fx", settings.sensitivity)
        gyroSensSeekBar.progress = (((settings.sensitivity * 10f).roundToInt() - 2) / 2).coerceIn(0, 49)

        val pct = (settings.antiShakeStrength * 100f).roundToInt()
        antiShakeValueText.text = "$pct%"
        antiShakeSeekBar.progress = (settings.antiShakeStrength * 20f).roundToInt().coerceIn(0, 20)

        touchSensValueText?.text = String.format("%.1fx", settings.touchSensitivity)
        touchSensSeekBar?.progress = ((settings.touchSensitivity * 10f).roundToInt() - 5).coerceIn(0, 95)

        for ((_, btn, cfg) in presetBtns) {
            val active = abs(settings.sensitivity - cfg.first) < 0.08f &&
                abs(settings.antiShakeStrength - cfg.second) < 0.01f &&
                abs(settings.touchSensitivity - cfg.third) < 0.01f
            btn.background = pillDrawable(
                if (active) UiTheme.accentPrimary() else UiTheme.buttonFillColor(),
                dp(10f)
            )
            btn.setTextColor(
                if (active) UiTheme.onAccentText() else Color.parseColor("#CBD5E1")
            )
        }
        suppressSliderEvents = false
    }

    fun resetToFirstStep() {
        currentStep = 0
        renderStep()
    }

    private fun syncVolumeChoices() {
        volumeModeButtons.forEach { (mode, button) ->
            val selected = mode == workingSettings.volumeKeyMode
            button.background = UiTheme.pressablePillDrawable(
                if (selected) UiTheme.accentPrimary() else UiTheme.buttonFillColor(), dp(10f).toFloat()
            )
            button.setTextColor(if (selected) UiTheme.onAccentText() else Color.parseColor("#CBD5E1"))
        }
    }

    private fun applySettingsChange(updated: TouchpadSettings) {
        syncSettings(updated)
        onSettingsUpdated(updated)
    }

    private fun renderStep() {
        val step = steps[currentStep]
        val accent = UiTheme.accentPrimary()
        stepBadgeText.text = "miaokongjianshu   ${currentStep + 1} / ${steps.size}"
        updateConnection(connection)
        scroll.post { scroll.scrollTo(0, 0) }
        if (isAttachedToWindow) {
            titleText.animatePanelIn()
            bodyText.animatePanelIn()
        }
        titleText.text = step.title
        bodyText.text = step.body

        sensitivityContainer.visibility = if (step.showSensitivityPanel) View.VISIBLE else View.GONE
        volumeModeContainer.visibility = if (step.showVolumePanel) View.VISIBLE else View.GONE
        syncVolumeChoices()

        dotsRow.removeAllViews()
        for (i in steps.indices) {
            val isCurrent = i == currentStep
            dotsRow.addView(View(context).apply {
                background = pillDrawable(if (isCurrent) accent else Color.parseColor("#334155"), dp(4f))
                layoutParams = LinearLayout.LayoutParams(
                    dp(if (isCurrent) 18f else 6f),
                    dp(6f)
                ).apply {
                    marginEnd = if (i < steps.lastIndex) dp(5f) else 0
                }
            })
        }

        val isFirst = currentStep == 0
        val isLast = currentStep == steps.lastIndex
        prevBtn.visibility = if (isFirst) View.GONE else View.VISIBLE


        nextBtn.text = when {
            isLast -> "开始使用"
            isFirst -> "了解操作 ›"
            else -> "下一步 ›"
        }
        nextBtn.background = UiTheme.pressablePillDrawable(accent, dp(13f).toFloat())
    }

    fun goBack(): Boolean {
        if (currentStep == 0) return false
        currentStep--
        renderStep()
        return true
    }

    fun updateConnection(state: HidConnectionState) {
        connection = state
        val visible = currentStep == 0 || currentStep == steps.lastIndex
        connectionBadge.visibility = if (visible) View.VISIBLE else View.GONE
        btActionBtn.visibility = if (visible && state !is HidConnectionState.Connected) View.VISIBLE else View.GONE
        connectionBadge.setTextColor(if (state is HidConnectionState.Connected) Color.rgb(91, 220, 163) else UiTheme.accentText())
        connectionBadge.text = when (state) {
            is HidConnectionState.Connected -> "已连接  ·  ${state.hostName}"
            is HidConnectionState.Connecting -> if (state.pairing) "请确认配对" else "正在连接 ${state.hostName}"
            HidConnectionState.PermissionRequired -> "连接需要附近设备权限"
            HidConnectionState.BluetoothOff -> "系统蓝牙已关闭"
            HidConnectionState.Unsupported -> "蓝牙键鼠服务启动失败"
            HidConnectionState.Initializing -> "正在准备蓝牙键鼠…"
            HidConnectionState.Stopped -> "蓝牙服务已停止"
            HidConnectionState.WaitingForHost -> "蓝牙已就绪，等待选择电脑"
        }
        btActionBtn.text = when (state) {
            HidConnectionState.PermissionRequired -> "授权并选择电脑"
            HidConnectionState.BluetoothOff -> "打开蓝牙"
            HidConnectionState.Unsupported -> "重试连接"
            is HidConnectionState.Connecting -> "查看连接进度"
            else -> "选择蓝牙设备"
        }
    }

    private fun buildSliderHeader(title: String, topGapDp: Int = 0): Pair<LinearLayout, TextView> {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                if (topGapDp > 0) topMargin = dp(topGapDp.toFloat())
            }
        }
        row.addView(TextView(context).apply {
            text = title
            setTextColor(Color.parseColor("#F8FAFC"))
            textSize = if (isWatch) 11f else 12.5f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        val valText = TextView(context).apply {
            text = ""
            setTextColor(UiTheme.accentPrimary())
            textSize = if (isWatch) 11f else 12.5f
            typeface = Typeface.DEFAULT_BOLD
        }
        row.addView(valText)
        return row to valText
    }

    private fun pillDrawable(color: Int, radiusPx: Int): Drawable =
        UiTheme.pillDrawable(color, radiusPx.toFloat())

    private fun borderedDrawable(bg: Int, stroke: Int, radiusPx: Int): Drawable =
        UiTheme.pillDrawable(bg, radiusPx.toFloat(), stroke, dp(1.1f).toFloat())

}
