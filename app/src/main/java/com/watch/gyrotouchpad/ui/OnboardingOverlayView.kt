package com.watch.gyrotouchpad.ui

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import com.watch.gyrotouchpad.model.TouchpadSettings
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
        val icon: String,
        val title: String,
        val body: String,
        val accentHex: String,
        val showSensitivityPanel: Boolean = false
    )

    private val density = resources.displayMetrics.density
    private fun dp(v: Float): Int = (v * density).roundToInt()

    private var workingSettings: TouchpadSettings = initialSettings
    private var suppressSliderEvents = false

    private val steps: List<GuideStep> = if (isWatch) {
        listOf(
            GuideStep(
                icon = "🔵",
                title = "蓝牙直连电脑",
                body = "点击主页「蓝牙设备选择」直连已配对电脑或平板，电脑端免装任何驱动，也支持切换 BLE 模式。",
                accentHex = "#38BDF8"
            ),
            GuideStep(
                icon = "🎯",
                title = "抬腕体感与手势",
                body = "进入「全屏触控板」摆动手腕移动光标：\n• 轻点屏幕 = 鼠标左键\n• 快速双击 = 双击左键\n• 长按约 0.4 秒松手 = 右键\n• 长按后晃动手腕 = 按住左键拖拽",
                accentHex = "#34D399"
            ),
            GuideStep(
                icon = "🎛",
                title = "快捷遥控与设备切换",
                body = "支持「快捷遥控」与三种模拟设备类型（键鼠遥控 / 游戏手柄 / 触摸屏）切换。",
                accentHex = "#A78BFA"
            ),
            GuideStep(
                icon = "🎚",
                title = "个性化灵敏度设置",
                body = "按习惯选择预设或滑动微调：",
                accentHex = "#38BDF8",
                showSensitivityPanel = true
            ),
            GuideStep(
                icon = "✓",
                title = "设置完成",
                body = "点击开始使用，或前往连接蓝牙设备。",
                accentHex = "#38BDF8"
            )
        )
    } else {
        listOf(
            GuideStep(
                icon = "🔵",
                title = "第一步：蓝牙直连电脑",
                body = "点击左上角状态栏即可选择已配对电脑或扫描附近设备。\n电脑无需安装任何接收端驱动，支持经典蓝牙 HID（推荐）与 BLE 广播双模式。",
                accentHex = "#38BDF8"
            ),
            GuideStep(
                icon = "🎯",
                title = "第二步：体感 + 触控手势",
                body = "顶部可随时开关「体感开」或进入「全屏」大触控板：\n• 轻点 = 左键，快速双击 = 双击左键\n• 长按松手 = 右键，长按移动 = 拖拽\n• 双指滑动滚轮；底部横条左侧左键、中间滚轮、右侧右键。",
                accentHex = "#34D399"
            ),
            GuideStep(
                icon = "📺",
                title = "第三步：电视遥控与横屏键盘",
                body = "「遥控」页内置仿真电视遥控器，支持方向盘、音量/翻页翘板与 PPT 快捷区；\n「键盘」页支持横屏全键盘及右侧可展开迷你触控板。",
                accentHex = "#A78BFA"
            ),
            GuideStep(
                icon = "🎮",
                title = "第四步：自由自定义全屏手柄",
                body = "在「手柄」页点击「✎ 改布局」：\n• 拖拽任意按键或摇杆自由摆放位置\n• 双击控件可自定义名称与大小 (60%~180%)\n• 点击「⛶ 全屏手柄」立即进入横屏沉浸模式。",
                accentHex = "#38BDF8"
            ),
            GuideStep(
                icon = "🎚",
                title = "个性化灵敏度设置",
                body = "选择偏好的手感预设，或拖动滑块实时微调（随时可在设置中修改）：",
                accentHex = "#38BDF8",
                showSensitivityPanel = true
            ),
            GuideStep(
                icon = "✓",
                title = "设置完成",
                body = "点击开始使用，或前往连接蓝牙设备。",
                accentHex = "#38BDF8"
            )
        )
    }

    private var currentStep = 0

    private val stepBadgeText: TextView
    private val iconBadgeView: TextView
    private val titleText: TextView
    private val bodyText: TextView

    // 个性化灵敏度设置区
    private val sensitivityContainer: LinearLayout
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
        setBackgroundColor(Color.argb(232, 4, 8, 15))
        layoutParams = LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )

        val scroll = ScrollView(context).apply {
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
            background = borderedDrawable(Color.parseColor("#111827"), Color.parseColor("#25344B"), dp(if (isWatch) 18f else 22f))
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
            setTextColor(Color.parseColor("#38BDF8"))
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

        iconBadgeView = TextView(context).apply {
            textSize = if (isWatch) 22f else 30f
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                dp(if (isWatch) 42f else 54f),
                dp(if (isWatch) 42f else 54f)
            ).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = dp(if (isWatch) 6f else 10f)
            }
        }
        card.addView(iconBadgeView)

        titleText = TextView(context).apply {
            textSize = if (isWatch) 13.5f else 17f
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

        bodyText = TextView(context).apply {
            textSize = if (isWatch) 11f else 13f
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

        // ========== 个性化灵敏度设置面板 ==========
        sensitivityContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            background = borderedDrawable(Color.parseColor("#0B111C"), Color.parseColor("#1E293B"), dp(14f))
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
                dp(if (isWatch) 30f else 34f)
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
                            touchSensitivity = cfg.third,
                            scrollSensitivity = 10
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
                dp(if (isWatch) 34f else 42f)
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
            background = pillDrawable(Color.parseColor("#1E293B"), dp(13f))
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
            setTextColor(Color.parseColor("#38BDF8"))
            textSize = if (isWatch) 11.5f else 13f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = borderedDrawable(Color.parseColor("#0D2131"), Color.parseColor("#38BDF8"), dp(13f))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                marginEnd = dp(6f)
            }
            setOnClickListener { onFinish(true) }
        }
        btnRow.addView(btActionBtn)

        nextBtn = TextView(context).apply {
            setTextColor(Color.parseColor("#001E2B"))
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
                abs(settings.antiShakeStrength - cfg.second) < 0.04f
            btn.background = pillDrawable(
                if (active) Color.parseColor("#38BDF8") else Color.parseColor("#1E293B"),
                dp(10f)
            )
            btn.setTextColor(
                if (active) Color.parseColor("#001E2B") else Color.parseColor("#CBD5E1")
            )
        }
        suppressSliderEvents = false
    }

    fun resetToFirstStep() {
        currentStep = 0
        renderStep()
    }

    private fun applySettingsChange(updated: TouchpadSettings) {
        syncSettings(updated)
        onSettingsUpdated(updated)
    }

    private fun renderStep() {
        val step = steps[currentStep]
        val accent = Color.parseColor(step.accentHex)

        stepBadgeText.text = "新手引导 ${currentStep + 1}/${steps.size}"
        stepBadgeText.setTextColor(accent)

        val hideIcon = isWatch && step.showSensitivityPanel
        iconBadgeView.visibility = if (hideIcon) View.GONE else View.VISIBLE
        if (!hideIcon) {
            iconBadgeView.text = step.icon
            iconBadgeView.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.argb(38, Color.red(accent), Color.green(accent), Color.blue(accent)))
                setStroke(dp(1.2f), accent)
            }
        }

        titleText.text = step.title
        bodyText.text = step.body

        sensitivityContainer.visibility = if (step.showSensitivityPanel) View.VISIBLE else View.GONE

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
        btActionBtn.visibility = if (isLast && !isWatch) View.VISIBLE else View.GONE

        nextBtn.text = if (isLast) "开始使用" else "下一步 ›"
        nextBtn.background = pillDrawable(if (isLast) Color.parseColor("#34D399") else accent, dp(13f))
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
            setTextColor(Color.parseColor("#38BDF8"))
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
