package com.watch.gyrotouchpad.ui

import android.animation.ValueAnimator
import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.animation.DecelerateInterpolator
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import com.watch.gyrotouchpad.hid.HidKeyMapper
import com.watch.gyrotouchpad.hid.TextPlan
import com.watch.gyrotouchpad.model.TrackpadGesture
import com.watch.gyrotouchpad.model.PresentationClock
import com.watch.gyrotouchpad.model.CustomMacro
import com.watch.gyrotouchpad.model.VolumeKeyMode
import com.watch.gyrotouchpad.model.ModifierKeys
import kotlin.math.roundToInt

/**
 * 手机端「蓝牙空鼠遥控中心」v4.1：
 * - 极简双层紧凑顶栏 + 纯净无文字鼠标左右键 + 3D 拟物滚轮
 * - 电视遥控器仿真面板：红外指示灯 / 电源 / 静音 / 圆形五向导航盘 / 双竖向 VOL & CH 翘板 / 数字0-9与PPT切换
 * - 触摸键盘支持一键横屏全键盘（含输入文本弹窗与竖屏返回条）
 * - 自由自定义手柄：支持拖拽改位置、改按键名称、改大小(60%~180%) 与 100% 沉浸全屏手柄模式
 */
class PhoneRemotePanel(
    private val context: Context,
    private val onStatusClick: () -> Unit,
    private val onOpenBtPicker: () -> Unit,
    private val onOpenDeviceType: () -> Unit,
    private val onEnterFullscreenTouchpad: () -> Unit,
    private val onOpenSettings: () -> Unit,
    private val onToggleGyro: (Boolean) -> Unit,
    private val onToggleLandscape: (Boolean) -> Unit,
    private val onToggleGamepadFullscreen: (Boolean) -> Unit,
    private val onTouchDownFreeze: () -> Unit,
    private val onMoveDelta: (dx: Int, dy: Int) -> Unit,
    private val onLeftClick: (isDoubleTapSecond: Boolean) -> Unit,
    private val onDoubleTapCue: () -> Unit = {},
    private val onRightClick: () -> Unit,
    private val onMiddleClick: () -> Unit,
    private val onMiddleHoldChanged: (Boolean) -> Unit,
    private val onLeftHoldChanged: (Boolean) -> Unit,
    private val onLongPressCue: () -> Unit = {},
    private val onRightHoldChanged: (Boolean) -> Unit,
    private val onScroll: (Int) -> Unit,
    private val onScrollTick: () -> Unit = {},
    private val onAbsoluteTouch: (down: Boolean, xNorm: Float, yNorm: Float) -> Unit,
    private val onSendKey: (vk: Int, mod: Int) -> Unit,
    private val onReleaseKeyboard: () -> Unit,
    private val onSendKeyState: (vk: Int, down: Boolean) -> Unit,
    private val onGamepadAxis: (axisX: Int, axisY: Int) -> Unit,
    private val onGamepadButton: (buttonBit: Int, down: Boolean) -> Unit,
    private val onSendText: (String) -> Boolean,
    private val onCancelText: () -> Unit,
    private val onBrowserGesture: (TrackpadGesture.Action) -> Unit,
    private val onGestureConfig: (Boolean, Boolean) -> Unit,
    private val presentationClock: PresentationClock,
    private val onSelectVolumeKeyMode: (View) -> Unit,
    private val onChangeModifierMode: (Boolean) -> Unit,
    private val onSaveMacro: (CustomMacro) -> Unit,
    private val onDeleteMacro: (String) -> Unit
) : LinearLayout(context) {

    private val density = context.resources.displayMetrics.density
    private fun dp(v: Int): Int = (v * density).roundToInt()

    private val uiHandler = Handler(Looper.getMainLooper())

    // 顶部极简双行栏目（单行状态快捷条 + 紧凑页签栏）与横屏工具条
    private val topBar: LinearLayout
    private val statusDot: View
    private val statusText: TextView
    private var shortcutMode = true
    private var fineMode = false
    private var comboMode = true
    private var reportProgress: ((Int, Int, String?) -> Unit)? = null
    private val volumeShortcutBtn: TextView
    private val gyroToggleBtn: TextView
    private val tabBar: FrameLayout
    private val tabPill: View
    private val slideEase = DecelerateInterpolator(1.65f)
    private val landscapeVolumeBtn: TextView
    private val landscapeModifierBtn: TextView
    private val narrowLandscape = with(resources.configuration) {
        maxOf(screenWidthDp, screenHeightDp) < 810 || fontScale > 1.2f
    }

    private val landscapeTopBar: LinearLayout
    private val landscapeStatusDot: View
    private val landscapeStatusText: TextView
    private var landscapeTopGyroBtn: TextView? = null
    private var landscapeAirClickPad: TouchpadView? = null
    private val landscapeTouchpadBtn: TextView
    private val landscapeInputBtn: TextView

    private val volBindHintText: TextView

    private val tabOrder = listOf(0, 3, 4, 1, 2, 5)
    private val tabButtons = mutableListOf<TextView>()
    private val tabPages = mutableListOf<View>()
    private var activeTab = 0
    private var isLandscapeMode = false
    private var isGamepadFullscreen = false
    private var gamepadSupportsMouse = true
    private var safeTopInsetPx = 0
    private var safeLeftInsetPx = 0
    private var safeRightInsetPx = 0
    private var leftEdge = LandscapeEdge()
    private var rightEdge = LandscapeEdge()

    private fun portraitTopPaddingPx(): Int = maxOf(dp(40), safeTopInsetPx + dp(10))
    private fun landscapeLeftPaddingPx(): Int = maxOf(dp(6), safeLeftInsetPx + dp(4))
    private fun landscapeRightPaddingPx(): Int = maxOf(dp(14), safeRightInsetPx + dp(4))

    private fun applyLandscapeKeyboardPadding() {
        // Keys and mini-pad controls handle camera collisions row by row in the same layout pass.
        keyboardLandscapeView.setPadding(0, 0, (dp(14) - rightEdge.protectedPx).coerceAtLeast(0), 0)
        landscapeBoard.requestLayout()
        landscapeTouchpadContainer.requestLayout()
        landscapeTopBar.setPadding(
            maxOf(dp(10), leftEdge.clearance(0, dp(50), leftEdge.protectedPx, dp(8))), 0,
            maxOf(dp(22), rightEdge.clearance(0, dp(50), rightEdge.protectedPx, dp(12))), 0
        )
        setPadding(leftEdge.protectedPx, dp(8), rightEdge.protectedPx, dp(5))
    }

    private lateinit var landscapeBoard: LinearLayout

    private val keyboardGrid = KeyboardGridMetrics(density)

    /** Restore the reference key grid without moving the current wheel, toolbar or touchpad. */
    private inner class LandscapeColumn(context: Context) : LinearLayout(context) {
        private val origin = IntArray(2)
        private val gap = dp(LandscapeEdge.KEY_GAP_DP)

        override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
            super.onLayout(changed, left, top, right, bottom)
            val isBoard = this === landscapeBoard
            if (!isBoard && leftEdge.holes.isEmpty() && rightEdge.holes.isEmpty()) return
            getLocationInWindow(origin)
            // Mini-pad slide-in translates its drawing, not its final hit targets.
            val x = origin[0] - translationX.roundToInt()
            val fromLeft = x + paddingLeft
            val fromRight = rootView.width - x - width + paddingRight
            val padWeight = if (isBoard && isLandscapeTouchpadOpen) {
                (landscapeTouchpadContainer.layoutParams as LayoutParams).weight
            } else 0f
            val referenceEnd = keyboardGrid.referenceEnd(rootView.width, padWeight)
            for (i in 0 until childCount) {
                val row = getChildAt(i)
                if (row.visibility == GONE || row.height <= 0) continue
                val y0 = origin[1] + row.top
                val y1 = origin[1] + row.bottom
                val inset = leftEdge.clearance(y0, y1, fromLeft, gap)
                val r = width - paddingRight - rightEdge.clearance(y0, y1, fromRight, gap)
                // Recover the old cutout margin in the keycap itself, not in the wheel.
                // Keep the rest of the keys, divider and mini-pad at their original positions.
                val l = if (row is KeyboardGridRow) paddingLeft else paddingLeft + inset
                if (l >= r) continue
                val adjusted = row is KeyboardGridRow && row.setEdgeWidths(
                    keyboardGrid.extendedFirstKey(x + l, r - l, inset),
                    keyboardGrid.trailingLoss(x + r, r - l - inset, referenceEnd)
                )
                if (adjusted || row.left != l || row.right != r) {
                    row.measure(
                        MeasureSpec.makeMeasureSpec(r - l, MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(row.height, MeasureSpec.EXACTLY)
                    )
                    row.layout(l, row.top, r, row.bottom)
                }
                if (row is KeyboardGridRow) {
                    var first = row.getChildAt(0)
                    while (first is KeyboardGridRow) first = first.getChildAt(0)
                    val space = keyboardGrid.labelInset(first.width, inset)
                    if (space != first.paddingLeft) {
                        first.setPadding(space, first.paddingTop, first.paddingRight, first.paddingBottom)
                    }
                }
            }
        }
    }

    // 触控板 3D 滚轮 & 横屏键盘左侧滚轮
    private lateinit var scrollWheelView: ScrollWheelView
    private var landscapeScrollWheel: ScrollWheelView? = null

    // 电视遥控器 & 翻页笔状态
    private var tvIrLed: View? = null
    private val irOffRunnable = Runnable { tvIrLed?.background = circleDrawable(Color.parseColor("#2A1B20")) }
    private var tvRockerRepeatRunnable: Runnable? = null
    private var presenterVolModeBtn: TextView? = null
    private lateinit var presenterGyroBtn: TextView
    private var presenterGyroEnabled = false
    private var laserRequested = false
    private lateinit var presenterLaserBtn: TextView

    // 键盘视图（竖屏 / 横屏）及横屏右侧迷你触控板
    private lateinit var keyboardPortraitView: View
    private lateinit var keyboardLandscapeView: View
    private lateinit var portraitKeyboardTouchpad: TouchpadView
    private lateinit var landscapeTouchpadDivider: View
    private lateinit var landscapeTouchpadContainer: LinearLayout
    private lateinit var landscapePadExpandBtn: ExpandIconButton
    private lateinit var landscapeGyroToggleBtn: TextView
    private lateinit var landscapeTouchpadView: TouchpadView
    private lateinit var landscapeMiniMouseBar: LinearLayout
    private var isLandscapeTouchpadOpen = false
    private var isLandscapeTouchpadExpanded = false
    private val modifiers = ModifierKeys()
    private val modifierContacts = mutableSetOf<TextView>()
    private val modButtons = mutableMapOf<Int, MutableList<TextView>>()

    // 自由自定义手柄 & 全屏手柄状态
    private lateinit var customGamepadView: CustomizableGamepadView
    private lateinit var gamepadToolbar: LinearLayout
    private lateinit var gamepadReturnBtn: TextView
    private lateinit var gamepadFullscreenBtn: TextView
    private lateinit var gamepadProfileBtn: TextView
    private lateinit var gamepadEditBtn: TextView

    // 自定义宏网格容器
    private lateinit var macroGridContainer: LinearLayout
    private var currentMacros: List<CustomMacro> = emptyList()
    private var managingMacros = false

    private val gyroEnabledByTab = booleanArrayOf(true, false, false, true, false, false)
    var isGyroEnabled: Boolean = true
        private set

    var pauseGyroWhileTyping = true
    private var textEntryActive = false

    val shouldTrackGyroNow: Boolean
        get() = if (textEntryActive && pauseGyroWhileTyping) false else when (activeTab) {
            2 -> presenterGyroEnabled
            else -> isGyroEnabled
        }

    var scrollSensitivity: Int = 2
        set(value) {
            field = value.coerceIn(1, 10)
            touchpadView.scrollSensitivity = field
            if (this::portraitKeyboardTouchpad.isInitialized) {
                portraitKeyboardTouchpad.scrollSensitivity = field
            }
            if (this::scrollWheelView.isInitialized) {
                scrollWheelView.scrollSensitivity = field
            }
            landscapeScrollWheel?.scrollSensitivity = field
        }

    val touchpadView: TouchpadView

    init {
        orientation = VERTICAL
        if (UiTheme.currentStyle != com.watch.gyrotouchpad.model.UiStyle.LIQUID_GLASS) background = UiTheme.createBackdropDrawable()
        setPadding(dp(10), portraitTopPaddingPx(), dp(10), dp(8))
        layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            setOnApplyWindowInsetsListener { _, insets ->
                val cutout = insets.displayCutout
                val cutoutTop = cutout?.safeInsetTop ?: 0
                val cutoutLeft = cutout?.safeInsetLeft ?: 0
                val cutoutRight = cutout?.safeInsetRight ?: 0
                val leftBar: Int
                val rightBar: Int
                val waterfallLeft: Int
                val waterfallRight: Int
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.mandatorySystemGestures())
                    leftBar = bars.left
                    rightBar = bars.right
                    waterfallLeft = cutout?.waterfallInsets?.left ?: 0
                    waterfallRight = cutout?.waterfallInsets?.right ?: 0
                } else {
                    @Suppress("DEPRECATION")
                    leftBar = insets.systemWindowInsetLeft
                    @Suppress("DEPRECATION")
                    rightBar = insets.systemWindowInsetRight
                    waterfallLeft = 0
                    waterfallRight = 0
                }
                val rects = cutout?.boundingRects.orEmpty()
                // DisplayMetrics.widthPixels may already exclude the camera strip. The directional
                // cutout depth is measured from the actual window edge, not that reduced width.
                val leftRect = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cutout?.boundingRectLeft
                } else rects.minByOrNull { it.left }
                val rightRect = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cutout?.boundingRectRight
                } else rects.maxByOrNull { it.right }
                val left = LandscapeEdge.resolve(leftBar, waterfallLeft, cutoutLeft,
                    listOfNotNull(leftRect?.let { EdgeHole(it.left, it.right, it.top, it.bottom) }))
                val right = LandscapeEdge.resolve(rightBar, waterfallRight, cutoutRight,
                    listOfNotNull(rightRect?.let {
                        EdgeHole((cutoutRight - it.width()).coerceAtLeast(0), cutoutRight, it.top, it.bottom)
                    }))
                var changed = left != leftEdge || right != rightEdge
                leftEdge = left
                rightEdge = right
                if (cutoutTop != safeTopInsetPx) {
                    safeTopInsetPx = cutoutTop
                    changed = true
                }
                if (cutoutLeft != safeLeftInsetPx || cutoutRight != safeRightInsetPx) {
                    safeLeftInsetPx = cutoutLeft
                    safeRightInsetPx = cutoutRight
                    changed = true
                }
                if (changed && !isGamepadFullscreen) {
                    if (isLandscapeMode) {
                        applyLandscapeKeyboardPadding()
                    } else {
                        setPadding(dp(10), portraitTopPaddingPx(), dp(10), dp(8))
                    }
                }
                insets
            }
        }

        // ========== 1. 极简单行状态与快捷操作条（避让前置挖孔且更易点触） ==========
        topBar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(40)
            )
        }

        val statusPill = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = if (UiTheme.isGlassActive) {
                pillDrawable(UiTheme.cardFillColor(), dp(16))
            } else {
                borderedRectDrawable(Color.parseColor("#111827"), Color.parseColor("#1E293B"), dp(13))
            }
            setPadding(dp(10), 0, dp(10), 0)
            layoutParams = LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                marginEnd = dp(5)
            }
            setOnClickListener { onOpenBtPicker() }
            setOnLongClickListener {
                onStatusClick()
                true
            }
        }
        statusDot = View(context).apply {
            layoutParams = LayoutParams(dp(9), dp(9)).apply { marginEnd = dp(7) }
            background = circleDrawable(COLOR_AMBER)
        }
        statusPill.addView(statusDot)

        statusText = TextView(context).apply {
            text = "检测蓝牙"
            setTextColor(COLOR_TEXT_PRIMARY)
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        statusPill.addView(statusText)

        statusPill.addView(TextView(context).apply {
            text = "›"
            setTextColor(COLOR_TEXT_SECONDARY)
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(4), 0, 0, 0)
        })
        topBar.addView(statusPill)

        topBar.addView(TextView(context).apply {
            text = "全屏"
            setTextColor(COLOR_TEXT_PRIMARY)
            maxLines = 1
            setAutoSizeTextTypeUniformWithConfiguration(9, 12, 1, TypedValue.COMPLEX_UNIT_SP)
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = pillDrawable(UiTheme.buttonFillColor(), dp(13))
            setPadding(dp(9), 0, dp(9), 0)
            layoutParams = LayoutParams(
                dp(48),
                ViewGroup.LayoutParams.MATCH_PARENT
            ).apply { marginEnd = dp(5) }
            setOnClickListener { onEnterFullscreenTouchpad() }
        })

        gyroToggleBtn = TextView(context).apply {
            text = "体感开"
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            maxLines = 1
            setAutoSizeTextTypeUniformWithConfiguration(9, 12, 1, TypedValue.COMPLEX_UNIT_SP)
            setPadding(dp(3), 0, dp(3), 0)
            layoutParams = LayoutParams(
                dp(48),
                ViewGroup.LayoutParams.MATCH_PARENT
            ).apply { marginEnd = dp(5) }
            setOnClickListener {
                if (activeTab == 2) {
                    setPresenterGyroEnabled(!presenterGyroEnabled)
                } else {
                    isGyroEnabled = !isGyroEnabled
                    updateGyroToggleUi()
                    onToggleGyro(shouldTrackGyroNow)
                }
            }
        }
        updateGyroToggleUi()
        topBar.addView(gyroToggleBtn)

        volumeShortcutBtn = TextView(context).apply {
            text = "音量键"
            setAutoSizeTextTypeUniformWithConfiguration(9, 12, 1, TypedValue.COMPLEX_UNIT_SP)
            setTextColor(COLOR_TEXT_PRIMARY)
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            maxLines = 1
            background = pillDrawable(UiTheme.buttonFillColor(), dp(13))
            setPadding(dp(3), 0, dp(3), 0)
            layoutParams = LayoutParams(
                dp(48),
                ViewGroup.LayoutParams.MATCH_PARENT
            ).apply { marginEnd = dp(5) }
            setOnClickListener { onSelectVolumeKeyMode(this) }
            setOnLongClickListener {
                onOpenDeviceType()
                true
            }
        }
        topBar.addView(volumeShortcutBtn)

        topBar.addView(SettingsGearButton(context).apply {
            contentDescription = "设置"
            isClickable = true
            isFocusable = true
            background = android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x35ffffff),
                android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = dp(13).toFloat()
                    setColor((UiTheme.accentText() and 0xffffff) or 0x24000000)
                }, null)
            layoutParams = LayoutParams(dp(48), ViewGroup.LayoutParams.MATCH_PARENT)
            setOnClickListener { onOpenSettings() }
        })
        addView(topBar)

        // Keep the same controls on narrow landscape displays.
        // ========== 横屏极简顶部条（仅横屏键盘/手柄时显示） ==========
        fun toolSlot(widthDp: Int, compactWeight: Float, last: Boolean = false) = LayoutParams(
            if (narrowLandscape) 0 else dp(widthDp), ViewGroup.LayoutParams.MATCH_PARENT,
            if (narrowLandscape) compactWeight else 0f
        ).apply { if (!last) marginEnd = dp(if (narrowLandscape) 4 else 6) }

        fun TextView.fitToolLabel(maxSp: Int) {
            gravity = Gravity.CENTER
            maxLines = 1
            setPadding(dp(2), 0, dp(2), 0)
            setAutoSizeTextTypeUniformWithConfiguration(8, maxSp, 1, TypedValue.COMPLEX_UNIT_SP)
        }
        landscapeTopBar = LinearLayout(context).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            layoutParams = LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(38)
            ).apply { bottomMargin = dp(4) }
            // 左右内退避让手机屏幕大圆角与右上角系统隐私绿点
            setPadding(dp(4), 0, dp(8), 0)
        }

        // 左上角首位：鼠标键（单/双击/长按拖拽与触控板一致，放大更易点击）
        landscapeAirClickPad = TouchpadView(
            context = context,
            enableTouchMove = false,
            onTouchDownFreeze = onTouchDownFreeze,
            onLeftClick = onLeftClick,
            onDoubleTapCue = onDoubleTapCue,
            onRightClick = onRightClick,
            onLeftHoldChanged = onLeftHoldChanged,
            onLongPressCue = onLongPressCue
        ).apply {
            compactButtonLabel = "鼠标区"
            contentDescription = "屏幕鼠标区，轻点左键，长按松手右键"
            visibility = View.GONE
            layoutParams = toolSlot(100, 1.0f)
        }.also { landscapeTopBar.addView(it) }

        val landStatusPill = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = pillDrawable(COLOR_SURFACE, dp(18))
            val pad = dp(if (narrowLandscape) 4 else 10)
            setPadding(pad, dp(4), pad, dp(4))
            gravity = Gravity.CENTER
            layoutParams = toolSlot(118, 1.22f)
            setOnClickListener { onOpenBtPicker() }
        }
        landscapeStatusDot = View(context).apply {
            layoutParams = LayoutParams(dp(7), dp(7)).apply { marginEnd = dp(5) }
            background = circleDrawable(COLOR_AMBER)
        }
        landscapeStatusText = TextView(context).apply {
            text = "蓝牙状态"
            setTextColor(COLOR_TEXT_PRIMARY)
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            maxWidth = dp(if (narrowLandscape) 58 else 86)
            ellipsize = TextUtils.TruncateAt.END
        }
        landStatusPill.addView(landscapeStatusDot)
        landStatusPill.addView(landscapeStatusText)
        landscapeTopBar.addView(landStatusPill)

        landscapeTopGyroBtn = TextView(context).apply {
            text = if (isGyroEnabled) "体感开" else "体感关"
            textSize = 11.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            fitToolLabel(12)
            layoutParams = toolSlot(56, 0.88f)
            setOnClickListener {
                if (activeTab == 2) {
                    setPresenterGyroEnabled(!presenterGyroEnabled)
                } else {
                    isGyroEnabled = !isGyroEnabled
                    updateGyroToggleUi()
                    onToggleGyro(shouldTrackGyroNow)
                }
            }
        }.also { landscapeTopBar.addView(it) }

        landscapeVolumeBtn = TextView(context).apply {
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(COLOR_TEXT_PRIMARY)
            fitToolLabel(12)
            background = pillDrawable(COLOR_SURFACE_VARIANT, dp(18))
            layoutParams = toolSlot(100, 1.5f)
            setOnClickListener { onSelectVolumeKeyMode(this) }
        }
        landscapeTopBar.addView(landscapeVolumeBtn)

        // Use the free space after volume on wide screens. Fixed weights on compact screens
        // keep the surrounding controls and keyboard still when the user changes mode.
        landscapeModifierBtn = TextView(context).apply {
            typeface = Typeface.DEFAULT_BOLD
            fitToolLabel(12)
            layoutParams = toolSlot(100, .78f)
            isFocusable = true
            setOnClickListener { onChangeModifierMode(!modifiers.tapToLock) }
        }
        landscapeTopBar.addView(landscapeModifierBtn)
        updateModifierShortcut()

        if (!narrowLandscape) landscapeTopBar.addView(View(context).apply {
            layoutParams = LayoutParams(0, 1, 1f)
        })

        updateGyroToggleUi()

        landscapeTouchpadBtn = TextView(context).apply {
            text = "触控板"
            setTextColor(COLOR_TEXT_PRIMARY)
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_selected), UiTheme.segmentedActiveDrawable(dp(18).toFloat()))
                addState(intArrayOf(), pillDrawable(COLOR_SURFACE_VARIANT, dp(18)))
            }
            fitToolLabel(13)
            layoutParams = toolSlot(82, 0.92f)
            setOnClickListener { setLandscapeTouchpadOpen(!isLandscapeTouchpadOpen) }
        }
        landscapeTopBar.addView(landscapeTouchpadBtn)

        landscapeInputBtn = TextView(context).apply {
            text = "输入文本"
            setTextColor(COLOR_TEXT_PRIMARY)
            textSize = 11.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = pillDrawable(COLOR_SURFACE_VARIANT, dp(18))
            fitToolLabel(12)
            layoutParams = toolSlot(70, 1.1f)
            setOnClickListener { showQuickTextDialog() }
        }
        landscapeTopBar.addView(landscapeInputBtn)

        landscapeTopBar.addView(TextView(context).apply {
            text = "✕ 竖屏"
            setTextColor(if (UiTheme.isGlassActive) COLOR_TEXT_PRIMARY else Color.parseColor("#001E2B"))
            textSize = 11.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = if (UiTheme.isGlassActive) {
                pillDrawable(COLOR_SURFACE_VARIANT, dp(18))
            } else {
                pillDrawable(COLOR_CYAN, dp(18))
            }
            fitToolLabel(12)
            layoutParams = toolSlot(60, 0.96f, last = true)
            setOnClickListener { onToggleLandscape(false) }
        })
        addView(landscapeTopBar)

        // ========== 2. 顶部页签切换栏（内凹暗槽 + 浮起玻璃胶囊） ==========
        tabBar = FrameLayout(context).apply {
            background = UiTheme.segmentedTrackDrawable(dp(18).toFloat())
            setPadding(dp(3), dp(3), dp(3), dp(3))
            layoutParams = LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(44)
            ).apply {
                topMargin = dp(7)
                bottomMargin = dp(7)
            }
        }
        // Move one persistent capsule behind stationary labels. No per-frame measurement.
        tabPill = View(context).apply {
            background = UiTheme.segmentedActiveDrawable(dp(15).toFloat())
            pivotX = 0f
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            layoutParams = FrameLayout.LayoutParams(dp(64), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.LEFT)
        }
        tabBar.addView(tabPill)
        val tabLabelsRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            addOnLayoutChangeListener { _, l, _, r, _, oldL, _, oldR, _ ->
                if (l != oldL || r != oldR) moveTabPill(false)
            }
        }
        tabBar.addView(tabLabelsRow)
        val tabLabels = listOf("触控板", "键盘", "手柄", "遥控", "翻页笔", "自定义")
        tabLabels.forEachIndexed { idx, label ->
            val btn = TextView(context).apply {
                text = label
                textSize = 11.5f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                maxLines = 1
                setTextColor(COLOR_TEXT_SECONDARY)
                layoutParams = LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                setAutoSizeTextTypeUniformWithConfiguration(10, 13, 1, TypedValue.COMPLEX_UNIT_SP)
                (layoutParams as LayoutParams).weight = if (label.length == 3) 1.2f else 1f
                isFocusable = true
                setOnClickListener { selectTab(tabOrder[idx]) }
                if (tabOrder[idx] == 0) setOnLongClickListener {
                    openGestureCard()
                    true
                }
            }
            tabButtons.add(btn)
            tabLabelsRow.addView(btn)
        }
        addView(tabBar)

        // ========== 3. 内容容器 ==========
        val contentHost = FrameLayout(context).apply {
            layoutParams = LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        touchpadView = TouchpadView(
            context = context,
            enableTouchMove = true,
            onTouchDownFreeze = onTouchDownFreeze,
            onLeftClick = onLeftClick,
            onDoubleTapCue = onDoubleTapCue,
            onRightClick = onRightClick,
            onLeftHoldChanged = onLeftHoldChanged,
            onLongPressCue = onLongPressCue,
            onTouchMoveDelta = onMoveDelta,
            onScrollDelta = onScroll,
            onAbsoluteTouch = onAbsoluteTouch
        )

        volBindHintText = TextView(context)
        val touchpadPage = buildTouchpadTab()
        val remotePage = buildRemoteTab()
        val presenterPage = buildPresenterTab()
        val keyboardPage = buildKeyboardTab()
        val gamepadPage = buildGamepadTab()
        val macroPage = buildMacroTab()

        tabPages.addAll(listOf(touchpadPage, remotePage, presenterPage, keyboardPage, gamepadPage, macroPage))
        tabPages.forEach { contentHost.addView(it) }
        addView(contentHost)

        selectTab(0)
    }

    override fun onDetachedFromWindow() {
        stopTvRockerRepeat()
        uiHandler.removeCallbacksAndMessages(null)
        super.onDetachedFromWindow()
    }

    fun updateStatus(dotColor: Int, title: String, subtitle: String, deviceTypeShortLabel: String) {
        val compactTitle = title
            .removePrefix("蓝牙已连: ")
            .removePrefix("正在连接: ")
            .replace("未连接电脑 · 点击选择设备", "未连接")
        val shortType = when {
            deviceTypeShortLabel.contains("手柄") -> "手柄"
            deviceTypeShortLabel.contains("触") -> "触屏"
            else -> "键鼠"
        }
        statusDot.background = circleDrawable(dotColor)
        statusText.text = if (resources.configuration.smallestScreenWidthDp < 370) {
            when (compactTitle) {
                "点击授予蓝牙权限" -> "授权蓝牙"
                "点击开启蓝牙" -> "开启蓝牙"
                "经典 HID 启动失败 · 点击重试" -> "点击重试"
                "蓝牙服务已停止 · 点击启动" -> "启动蓝牙"
                else -> compactTitle
            }
        } else compactTitle
        statusText.contentDescription = title
        landscapeStatusDot.background = circleDrawable(dotColor)
        val landscapeLabel = when (compactTitle) {
            "点击授予蓝牙权限" -> "授权蓝牙"
            "点击开启蓝牙" -> "开启蓝牙"
            "经典 HID 启动失败 · 点击重试" -> "点击重试"
            "蓝牙服务已停止 · 点击启动" -> "启动蓝牙"
            else -> compactTitle
        }
        if (landscapeStatusText.text != landscapeLabel) landscapeStatusText.text = landscapeLabel
        landscapeStatusText.contentDescription = title
        customGamepadView.setNativeMode(shortType == "手柄")
        gamepadSupportsMouse = shortType != "触屏"
        customGamepadView.setFullscreenMovementEnabled(isGamepadFullscreen && gamepadSupportsMouse)
        updateGamepadToolbar()

    }

    fun updateVolumeKeyHint(mode: VolumeKeyMode) {
        val target = when (mode) {
            VolumeKeyMode.OFF -> "系统"
            VolumeKeyMode.PC_VOLUME -> "电脑"
            VolumeKeyMode.PPT_SLIDES -> "翻页"
            VolumeKeyMode.MOUSE_BUTTONS -> "鼠标"
        }
        landscapeVolumeBtn.text = "音量键 · $target"
        landscapeVolumeBtn.contentDescription = "实体音量键：${mode.label}，点按设置"
        volumeShortcutBtn.contentDescription = "音量键：${mode.label}，点按设置，长按切换设备类型"
        volBindHintText.text = "音量键：${mode.shortLabel}"
        volBindHintText.contentDescription = "手机音量键：${mode.label}，点击选择"
        presenterVolModeBtn?.let { btn ->
            btn.text = "音量键 · ${if (mode == VolumeKeyMode.MOUSE_BUTTONS) mode.shortLabel else mode.label}"
            btn.contentDescription = "音量键功能：${mode.label}"
            val isPpt = mode == VolumeKeyMode.PPT_SLIDES
            btn.background = if (isPpt) {
                UiTheme.segmentedActiveDrawable(dp(14).toFloat())
            } else {
                pillDrawable(UiTheme.buttonFillColor(), dp(14))
            }
            btn.setTextColor(if (isPpt && UiTheme.isGlassActive) UiTheme.accentText() else COLOR_TEXT_PRIMARY)
        }
    }

    fun updateMacros(macros: List<CustomMacro>) {
        currentMacros = macros
        renderMacros()
    }

    fun applyTouchSettings(touchSens: Float, scrollSens: Int) {
        touchpadView.touchSensitivity = touchSens
        portraitKeyboardTouchpad.touchSensitivity = touchSens
        customGamepadView.touchSensitivity = touchSens
        scrollSensitivity = scrollSens
        if (this::landscapeTouchpadView.isInitialized) {
            landscapeTouchpadView.touchSensitivity = touchSens
            landscapeTouchpadView.scrollSensitivity = scrollSens
        }
    }

    fun applyGestureOptions(fine: Boolean, shortcuts: Boolean, combo: Boolean) {
        fineMode = fine
        shortcutMode = shortcuts
        comboMode = combo
        for (pad in listOf(touchpadView, portraitKeyboardTouchpad, landscapeTouchpadView)) {
            pad.shortcutGesture = onBrowserGesture
            pad.shortcutsEnabled = combo && shortcuts
            pad.precision = fine && combo
        }
    }

    fun openGestureCard() {
        val precision = CheckBox(context).apply {
            text = "精细模式"
            isChecked = fineMode
            setTextColor(COLOR_TEXT_PRIMARY)
            textSize = 14f
            setOnCheckedChangeListener { _, enabled -> onGestureConfig(enabled, shortcutMode) }
        }
        val toggle = CheckBox(context).apply {
            text = "启用捏合缩放和双指横滑"
            isChecked = shortcutMode
            setTextColor(COLOR_TEXT_PRIMARY)
            textSize = 14f
            setOnCheckedChangeListener { _, enabled -> onGestureConfig(fineMode, enabled) }
        }
        val panel = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(dp(19), dp(10), dp(19), dp(4))
            listOf("轻点 / 双击" to "左键 / 打开", "双指轻点" to "右键", "长按后移动" to "拖拽",
                "双指上下滑" to "滚动", "双指横滑" to "向右后退，向左前进", "捏合 / 张开" to "缩小 / 放大"
            ).forEach { (motion, effect) ->
                val line = row(dp(35))
                line.addView(TextView(context).apply {
                    text = motion; textSize = 13f; setTextColor(COLOR_TEXT_SECONDARY)
                    gravity = Gravity.CENTER_VERTICAL
                }, LayoutParams(0, -1, 1f))
                line.addView(TextView(context).apply {
                    text = effect; textSize = 13f; setTextColor(COLOR_TEXT_PRIMARY)
                    gravity = Gravity.CENTER_VERTICAL or Gravity.END
                }, LayoutParams(0, -1, 1.6f))
                addView(line)
            }
            addView(precision, LayoutParams(-1, dp(44)))
            addView(toggle, LayoutParams(-1, dp(44)))
            if (comboMode) {
                addView(row(dp(40)).apply {
                    addView(actionButton("‹  后退", UiTheme.buttonFillColor(), COLOR_TEXT_PRIMARY, 1f, dp(5), 13f) {
                        onBrowserGesture(TrackpadGesture.Action.BACK)
                    })
                    addView(actionButton("前进  ›", UiTheme.buttonFillColor(), COLOR_TEXT_PRIMARY, 1f, 0, 13f) {
                        onBrowserGesture(TrackpadGesture.Action.FORWARD)
                    })
                })
            } else {
                addView(TextView(context).apply {
                    text = "切换到键鼠遥控后，这些设置才会生效。"
                    setTextColor(COLOR_AMBER)
                    textSize = 12f
                })
            }
            addView(TextView(context).apply {
                text = "精细模式将触控速度降至 ¼，不改变体感速度。横滑和缩放使用 Windows 的 Alt + 方向键、Ctrl + 加减键，需当前程序支持。"
                textSize = 12f
                setTextColor(COLOR_TEXT_SECONDARY)
                setLineSpacing(dp(3).toFloat(), 1f)
            })
        }
        AlertDialog.Builder(context)
            .setTitle("触控手势")
            .setView(ScrollView(context).apply { addView(panel) })
            .setPositiveButton("完成", null)
            .show()
    }

    fun setAbsoluteTouchMode(enabled: Boolean) {
        touchpadView.absoluteTouchMode = enabled
        portraitKeyboardTouchpad.absoluteTouchMode = enabled
        if (this::landscapeTouchpadView.isInitialized) {
            landscapeTouchpadView.absoluteTouchMode = enabled
        }
    }

    fun onGyroDelta(dx: Int, dy: Int) {
        val airClick = landscapeAirClickPad
        if (airClick != null && airClick.visibility == View.VISIBLE) {
            airClick.onGyroDelta(dx, dy)
        }
        when {
            activeTab == 0 -> touchpadView.onGyroDelta(dx, dy)
            activeTab == 3 && !isLandscapeMode -> portraitKeyboardTouchpad.onGyroDelta(dx, dy)
            activeTab == 3 && isLandscapeTouchpadOpen -> landscapeTouchpadView.onGyroDelta(dx, dy)
        }
    }

    fun setLandscapeTouchpadOpen(open: Boolean) {
        if (isLandscapeTouchpadOpen == open) return
        isLandscapeTouchpadOpen = open
        if (this::landscapeTouchpadContainer.isInitialized) {
            landscapeTouchpadContainer.showSliding(open, 7)
        }
        if (this::landscapeTouchpadDivider.isInitialized) {
            landscapeTouchpadDivider.visibility = if (open) View.VISIBLE else View.GONE
        }
        landscapeTouchpadBtn.isSelected = open
        landscapeTouchpadBtn.setTextColor(when {
            !open -> COLOR_TEXT_PRIMARY
            UiTheme.isGlassActive -> UiTheme.accentText()
            else -> 0xff001e2b.toInt()
        })
        if (!open) setLandscapeTouchpadExpanded(false)
    }

    private fun setLandscapeTouchpadExpanded(expanded: Boolean) {
        if (isLandscapeTouchpadExpanded == expanded) return
        isLandscapeTouchpadExpanded = expanded
        if (!this::landscapePadExpandBtn.isInitialized) return
        landscapePadExpandBtn.expanded = expanded
        if (expanded) {
            landscapePadExpandBtn.background = pillDrawable(COLOR_CYAN, dp(10))
            landscapeGyroToggleBtn.visibility = View.GONE
            landscapeMiniMouseBar.visibility = View.GONE
        } else {
            landscapePadExpandBtn.background = pillDrawable(COLOR_SURFACE_VARIANT, dp(10))
            landscapeGyroToggleBtn.visibility = View.VISIBLE
            landscapeMiniMouseBar.visibility = View.VISIBLE
        }
    }

    fun setLandscapeMode(landscape: Boolean) {
        if (isLandscapeMode != landscape) releaseKeyboardControls()
        isLandscapeMode = landscape
        if (isGamepadFullscreen) return
        if (landscape) {
            applyLandscapeKeyboardPadding()
            topBar.visibility = View.GONE
            tabBar.visibility = View.GONE
            landscapeTopBar.visibility = View.VISIBLE
            val showKbdActions = activeTab == 3
            landscapeTouchpadBtn.visibility = if (showKbdActions) View.VISIBLE else View.GONE
            landscapeInputBtn.visibility = if (showKbdActions) View.VISIBLE else View.GONE
        } else {
            setLandscapeTouchpadOpen(false)
            setPadding(dp(10), portraitTopPaddingPx(), dp(10), dp(8))
            topBar.visibility = View.VISIBLE
            tabBar.visibility = View.VISIBLE
            landscapeTopBar.visibility = View.GONE
        }
        updateLandscapeAirClickVisibility()
        if (this::keyboardPortraitView.isInitialized && this::keyboardLandscapeView.isInitialized) {
            keyboardPortraitView.visibility = if (landscape) View.GONE else View.VISIBLE
            keyboardLandscapeView.visibility = if (landscape) View.VISIBLE else View.GONE
        }
    }

    fun setGamepadFullscreenMode(fullscreen: Boolean) {
        if (isGamepadFullscreen != fullscreen) customGamepadView.releaseAllControls()
        if (!fullscreen && customGamepadView.isEditMode) customGamepadView.isEditMode = false
        isGamepadFullscreen = fullscreen
        customGamepadView.setFullscreenMovementEnabled(fullscreen && gamepadSupportsMouse)
        isLandscapeMode = fullscreen
        if (fullscreen) {
            setPadding(landscapeLeftPaddingPx(), dp(6), landscapeRightPaddingPx(), dp(5))
            topBar.visibility = View.GONE
            tabBar.visibility = View.GONE
        } else {
            setPadding(dp(10), portraitTopPaddingPx(), dp(10), dp(8))
            topBar.visibility = View.VISIBLE
            tabBar.visibility = View.VISIBLE
        }
        landscapeTopBar.visibility = View.GONE
        gamepadToolbar.visibility = if (fullscreen) View.GONE else View.VISIBLE
        gamepadReturnBtn.visibility = if (fullscreen) View.VISIBLE else View.GONE
        updateGamepadToolbar()
        updateLandscapeAirClickVisibility()
    }

    private fun updateModifierShortcut() {
        val locked = modifiers.tapToLock
        val name = if (locked) "连按" else "短按"
        val tint = UiTheme.accentText()
        landscapeModifierBtn.apply {
            text = if (narrowLandscape) name else "修饰键 · $name"
            contentDescription = if (locked) {
                "修饰键连按：点按锁定，再点解除。点此切换至短按"
            } else {
                "修饰键短按：按住生效，松手释放。点此切换至连按"
            }
            setTextColor(if (locked) tint else COLOR_TEXT_PRIMARY)
            val fill = if (locked) (tint and 0xFFFFFF) or 0x27000000 else COLOR_SURFACE_VARIANT
            background = UiTheme.pressablePillDrawable(fill, dp(18).toFloat())
        }
    }

    fun setModifierMode(tapToLock: Boolean) {
        if (modifiers.tapToLock == tapToLock) return
        releaseKeyboardControls()
        modifiers.changeMode(tapToLock)
        updateModifierShortcut()
        updateModButtonsUi()
    }

    private fun releaseKeyboardControls() {
        onReleaseKeyboard()
        heldUiKeys.clear()
        modifierContacts.clear()
        modifiers.reset()
        modButtons.values.forEach { list -> list.forEach { it.isPressed = false } }
        updateModButtonsUi()
    }

    fun releaseHeldControls() {
        touchpadView.cancelInteraction()
        if (this::portraitKeyboardTouchpad.isInitialized) portraitKeyboardTouchpad.cancelInteraction()
        if (this::landscapeTouchpadView.isInitialized) landscapeTouchpadView.cancelInteraction()
        landscapeAirClickPad?.cancelInteraction()
        releaseKeyboardControls()
        stopTvRockerRepeat()
        if (this::customGamepadView.isInitialized) {
            customGamepadView.releaseAllControls()
        }
    }

    private fun updateLandscapeAirClickVisibility() {
        // This touch button still works with motion disabled. Do not shift the entire toolbar.
        landscapeAirClickPad?.visibility =
            if (isLandscapeMode && !isGamepadFullscreen && activeTab == 3) View.VISIBLE else View.GONE
    }

    private fun updateGyroToggleUi() {
        val enabled = if (activeTab == 2) presenterGyroEnabled else isGyroEnabled
        val label = if (enabled) "体感开" else "体感关"
        fun render(button: TextView, radius: Int) {
            // Install each button's state background once, not again on every sensor toggle.
            if (button.background !is StateListDrawable) {
                button.background = StateListDrawable().apply {
                    addState(intArrayOf(android.R.attr.state_selected), pillDrawable(UiTheme.accentPrimary(), dp(radius)))
                    addState(intArrayOf(), pillDrawable(COLOR_SURFACE_VARIANT, dp(radius)))
                }
            } else if (button.isSelected == enabled && button.text == label) {
                return
            }
            button.isSelected = enabled
            if (button.text != label) button.text = label
            button.setTextColor(if (enabled) UiTheme.onAccentText() else COLOR_TEXT_SECONDARY)
        }
        render(gyroToggleBtn, 13)
        landscapeTopGyroBtn?.let { render(it, 18) }
        if (this::landscapeGyroToggleBtn.isInitialized) render(landscapeGyroToggleBtn, 9)
        updateLandscapeAirClickVisibility()
    }

    private fun moveTabPill(animated: Boolean) {
        val target = tabButtons[tabOrder.indexOf(activeTab)]
        if (target.width <= 0 || tabPill.width <= 0) return
        val x = target.left.toFloat()
        val scale = target.width.toFloat() / tabPill.width
        tabPill.animate().cancel()
        if (animated && tabBar.isShown && ValueAnimator.areAnimatorsEnabled()) {
            tabPill.animate().translationX(x).scaleX(scale).setDuration(155L).setInterpolator(slideEase).start()
        } else {
            tabPill.translationX = x
            tabPill.scaleX = scale
        }
    }

    // Avoid allocating a translucent layer for an entire complex panel during every switch.
    private fun View.showSliding(show: Boolean, offsetDp: Int) {
        val target = if (show) View.VISIBLE else View.GONE
        if (visibility == target) return
        animate().cancel()
        visibility = target
        if (show && isAttachedToWindow && ValueAnimator.areAnimatorsEnabled()) {
            translationX = offsetDp * density
            animate().translationX(0f).setDuration(145L).setInterpolator(slideEase).start()
        } else {
            translationX = 0f
        }
    }

    private fun selectTab(index: Int) {
        val nextPosition = tabOrder.indexOf(index)
        if (index == activeTab && tabButtons[nextPosition].isSelected) return
        val wasTracking = shouldTrackGyroNow
        if (index != activeTab) releaseHeldControls()
        if (isGamepadFullscreen && index != 4) {
            onToggleGamepadFullscreen(false)
        }
        if (isLandscapeMode && !isGamepadFullscreen && index != 3) {
            onToggleLandscape(false)
        }
        if (activeTab == 4 && index != 4 && this::customGamepadView.isInitialized) {
            customGamepadView.isEditMode = false
        }
        val previousTab = activeTab
        gyroEnabledByTab[previousTab] = if (previousTab == 2) presenterGyroEnabled else isGyroEnabled
        activeTab = index
        isGyroEnabled = gyroEnabledByTab[index]
        if (index == 2) presenterGyroEnabled = gyroEnabledByTab[index]
        val changed = index != previousTab
        if (!changed || wasTracking != shouldTrackGyroNow) updateGyroToggleUi()
        val showKbdActions = isLandscapeMode && !isGamepadFullscreen && index == 3
        landscapeTouchpadBtn.visibility = if (showKbdActions) View.VISIBLE else View.GONE
        landscapeInputBtn.visibility = if (showKbdActions) View.VISIBLE else View.GONE
        updateLandscapeAirClickVisibility()
        val previousPosition = tabOrder.indexOf(previousTab)
        if (changed) {
            tabButtons[previousPosition].isSelected = false
            tabButtons[previousPosition].setTextColor(COLOR_TEXT_SECONDARY)
        }
        tabButtons[nextPosition].isSelected = true
        tabButtons[nextPosition].setTextColor(if (UiTheme.isGlassActive) UiTheme.accentText() else Color.parseColor("#001E2B"))
        moveTabPill(changed)
        if (changed) {
            // Animate only the top indicator. A sliding full-screen keyboard costs a
            // full-frame composite and moves the keys while the user is already tapping.
            tabPages[previousTab].visibility = View.GONE
            tabPages[index].visibility = View.VISIBLE
        } else {
            tabPages.forEachIndexed { i, page -> page.visibility = if (i == index) View.VISIBLE else View.GONE }
        }
        if (!changed || wasTracking != shouldTrackGyroNow) onToggleGyro(shouldTrackGyroNow)
    }

    // ---------- Tab 1: 极简磨砂触控板 + 侧边一键回中 + 3D 滚轮 + 单右键 ----------
    private fun buildTouchpadTab(): View {
        val root = LinearLayout(context).apply {
            orientation = VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val padFrame = FrameLayout(context).apply {
            background = null
            setPadding(0, 0, 0, 0)
            layoutParams = LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        touchpadView.layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        padFrame.addView(touchpadView)
        touchpadView.contentDescription = "触控板，单指移动，双指滚动，长按拖拽"
        root.addView(padFrame)

        // 下方一体成型无黑隙横条：[左键 | 滚轮 | 右键]
        val innerCorner = dp(14).toFloat()
        val controlRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = if (UiTheme.isGlassActive) {
                pillDrawable(UiTheme.cardFillColor(), dp(16))
            } else {
                borderedRectDrawable(COLOR_SURFACE_VARIANT, Color.parseColor("#2A364B"), dp(15))
            }
            setPadding(dp(1), dp(1), dp(1), dp(1))
            layoutParams = LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(58)
            ).apply { topMargin = dp(6) }
        }

        val leftHoldBtn = TextView(context).apply {
            contentDescription = "左键，按住可拖拽"
            background = null
            layoutParams = LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.35f)
            setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        onTouchDownFreeze()
                        v.background = GradientDrawable().apply {
                            shape = GradientDrawable.RECTANGLE
                            cornerRadii = floatArrayOf(
                                innerCorner, innerCorner, 0f, 0f,
                                0f, 0f, innerCorner, innerCorner
                            )
                            setColor(COLOR_CYAN)
                        }
                        onLeftHoldChanged(true)
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        v.background = null
                        onLeftHoldChanged(false)
                        true
                    }
                    else -> false
                }
            }
        }
        controlRow.addView(leftHoldBtn)

        controlRow.addView(View(context).apply {
            setBackgroundColor(UiTheme.hairlineColor())
            layoutParams = LayoutParams(dp(1), ViewGroup.LayoutParams.MATCH_PARENT).apply {
                topMargin = dp(10)
                bottomMargin = dp(10)
            }
        })

        scrollWheelView = ScrollWheelView(
            context = context,
            onScroll = onScroll,
            onMiddleClick = {
                onTouchDownFreeze()
                onMiddleClick()
            },
            onScrollTick = onScrollTick
        ).apply {
            scrollSensitivity = this@PhoneRemotePanel.scrollSensitivity
            embeddedInBar = true
            background = null
            layoutParams = LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.72f)
        }
        controlRow.addView(scrollWheelView)

        controlRow.addView(View(context).apply {
            setBackgroundColor(UiTheme.hairlineColor())
            layoutParams = LayoutParams(dp(1), ViewGroup.LayoutParams.MATCH_PARENT).apply {
                topMargin = dp(10)
                bottomMargin = dp(10)
            }
        })

        val rightOnlyBtn = TextView(context).apply {
            contentDescription = "右键"
            background = null
            layoutParams = LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.35f)
            setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        onTouchDownFreeze()
                        v.background = GradientDrawable().apply {
                            shape = GradientDrawable.RECTANGLE
                            cornerRadii = floatArrayOf(
                                0f, 0f, innerCorner, innerCorner,
                                innerCorner, innerCorner, 0f, 0f
                            )
                            setColor(COLOR_AMBER)
                        }
                        onRightClick()
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        v.background = null
                        true
                    }
                    else -> false
                }
            }
        }
        controlRow.addView(rightOnlyBtn)

        root.addView(controlRow)
        return root
    }

    // ---------- Tab 2: 电视遥控器仿真器 ----------
    private fun fireTvRemoteKey(vk: Int, mod: Int = 0) {
        onSendKey(vk, mod)
        flashIrLed()
    }

    private fun flashIrLed() {
        val led = tvIrLed ?: return
        uiHandler.removeCallbacks(irOffRunnable)
        led.background = circleDrawable(Color.parseColor("#F87171"))
        uiHandler.postDelayed(irOffRunnable, 130L)
    }

    private fun buildRemoteTab(): View {
        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        val outer = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(8), dp(2), dp(8), dp(12))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        // 电视遥控器机身外壳
        val body = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = if (UiTheme.isGlassActive) {
                pillDrawable(UiTheme.cardFillColor(), dp(26))
            } else {
                borderedRectDrawable(Color.parseColor("#0E1420"), Color.parseColor("#243147"), dp(28))
            }
            setPadding(dp(16), dp(14), dp(16), dp(16))
            layoutParams = LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        // 1. 顶部栏：电源 [红外灯 LED] 静音
        val topBar = row(dp(46))
        val powerBtn = tvCircleButton(
            label = "电源",
            sizeDp = 44,
            bgColor = Color.parseColor("#3B151D"),
            strokeColor = Color.parseColor("#F87171"),
            textColor = Color.parseColor("#FCA5A5"),
            textSizeSp = 12f
        ) { fireTvRemoteKey(HidKeyMapper.VK_TV_POWER) }
        topBar.addView(powerBtn)

        val irGroup = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        tvIrLed = View(context).apply {
            layoutParams = LayoutParams(dp(7), dp(7)).apply { marginEnd = dp(6) }
            background = circleDrawable(Color.parseColor("#2A1B20"))
        }
        irGroup.addView(tvIrLed)
        irGroup.addView(TextView(context).apply {
            text = "TV REMOTE"
            setTextColor(Color.parseColor("#64748B"))
            textSize = 10f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.14f
        })
        topBar.addView(irGroup)

        val muteBtn = tvCircleButton(
            label = "静音",
            sizeDp = 44,
            bgColor = COLOR_SURFACE_VARIANT,
            strokeColor = Color.parseColor("#2C3B54"),
            textColor = COLOR_AMBER,
            textSizeSp = 11.5f
        ) { fireTvRemoteKey(0xAD) }
        topBar.addView(muteBtn)
        body.addView(topBar)

        // 2. 中央圆形五向方向盘 + OK 键
        val dpad = TvDpadView(
            context = context,
            onDirection = { vk -> fireTvRemoteKey(vk) },
            onOk = { fireTvRemoteKey(0x0D) }
        ).apply {
            layoutParams = LayoutParams(dp(202), dp(202)).apply {
                topMargin = dp(8)
                bottomMargin = dp(10)
            }
        }
        body.addView(dpad)

        // 3. 返回 / 主页 / 菜单（三枚圆形功能键）
        val navRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
        navRow.addView(tvLabeledCircleButton("‹", "返回", 48, COLOR_TEXT_PRIMARY) { fireTvRemoteKey(0x1B) })
        navRow.addView(emptyWeight(1f))
        navRow.addView(tvLabeledCircleButton("⌂", "主页", 48, COLOR_CYAN) { fireTvRemoteKey(0x5B) })
        navRow.addView(emptyWeight(1f))
        navRow.addView(tvLabeledCircleButton("☰", "菜单", 48, COLOR_TEXT_PRIMARY) { fireTvRemoteKey(0x5D) })
        body.addView(navRow)

        // 4. 双竖向翘板区：[VOL + / -]  [播放/切曲]  [CH/翻页 ▲ / ▼]
        val rockerRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(136)
            ).apply { bottomMargin = dp(12) }
        }

        // 左音量翘板
        rockerRow.addView(buildVerticalTvRocker("+", "VOL", "−", 0xAF, 0xAE).apply {
            layoutParams = LayoutParams(dp(58), ViewGroup.LayoutParams.MATCH_PARENT)
        })

        // 中央媒体播放柱
        val midMedia = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER
            layoutParams = LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
        }
        midMedia.addView(tvCircleButton(
            label = "⏯",
            sizeDp = 56,
            bgColor = Color.parseColor("#0F273B"),
            strokeColor = COLOR_CYAN,
            textColor = COLOR_CYAN,
            textSizeSp = 18f
        ) { fireTvRemoteKey(0xB3) })

        val trackRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
        }
        trackRow.addView(tvCircleButton(
            label = "⏮",
            sizeDp = 42,
            bgColor = COLOR_SURFACE_VARIANT,
            strokeColor = Color.parseColor("#2A3952"),
            textColor = COLOR_TEXT_PRIMARY,
            textSizeSp = 14f
        ) { fireTvRemoteKey(0xB1) })
        trackRow.addView(View(context).apply { layoutParams = LayoutParams(dp(12), 1) })
        trackRow.addView(tvCircleButton(
            label = "⏭",
            sizeDp = 42,
            bgColor = COLOR_SURFACE_VARIANT,
            strokeColor = Color.parseColor("#2A3952"),
            textColor = COLOR_TEXT_PRIMARY,
            textSizeSp = 14f
        ) { fireTvRemoteKey(0xB0) })
        midMedia.addView(trackRow)
        rockerRow.addView(midMedia)

        // 右频道/翻页翘板
        rockerRow.addView(buildVerticalTvRocker("▲", "CH/页", "▼", 0x21, 0x22).apply {
            layoutParams = LayoutParams(dp(58), ViewGroup.LayoutParams.MATCH_PARENT)
        })
        body.addView(rockerRow)

        // 5. 底部切换区：数字台号 0-9 / PPT 演示 / 手机实体音量键模式
        val subSwitchRow = row(dp(32))
        val numPadContainer = LinearLayout(context).apply {
            orientation = VERTICAL
            layoutParams = LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        val pptPadContainer = LinearLayout(context).apply {
            orientation = VERTICAL
            visibility = View.GONE
            layoutParams = LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }

        lateinit var btnNumTab: TextView
        lateinit var btnPptTab: TextView

        btnNumTab = TextView(context).apply {
            text = "数字 0-9"
            textSize = 11.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = pillDrawable(COLOR_CYAN, dp(10))
            setTextColor(Color.parseColor("#001E2B"))
            layoutParams = LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { marginEnd = dp(4) }
            setOnClickListener {
                numPadContainer.visibility = View.VISIBLE
                pptPadContainer.visibility = View.GONE
                btnNumTab.background = pillDrawable(COLOR_CYAN, dp(10))
                btnNumTab.setTextColor(Color.parseColor("#001E2B"))
                btnPptTab.background = pillDrawable(COLOR_SURFACE_VARIANT, dp(10))
                btnPptTab.setTextColor(COLOR_TEXT_SECONDARY)
            }
        }
        btnPptTab = TextView(context).apply {
            text = "PPT 快捷"
            textSize = 11.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = pillDrawable(COLOR_SURFACE_VARIANT, dp(10))
            setTextColor(COLOR_TEXT_SECONDARY)
            layoutParams = LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { marginEnd = dp(4) }
            setOnClickListener {
                numPadContainer.visibility = View.GONE
                pptPadContainer.visibility = View.VISIBLE
                btnPptTab.background = pillDrawable(COLOR_GREEN, dp(10))
                btnPptTab.setTextColor(Color.parseColor("#001E2B"))
                btnNumTab.background = pillDrawable(COLOR_SURFACE_VARIANT, dp(10))
                btnNumTab.setTextColor(COLOR_TEXT_SECONDARY)
            }
        }
        volBindHintText.apply {
            setTextColor(COLOR_TEXT_SECONDARY)
            textSize = 10.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            background = pillDrawable(COLOR_SURFACE_VARIANT, dp(10))
            setPadding(dp(6), 0, dp(6), 0)
            layoutParams = LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.45f)
            setOnClickListener { onSelectVolumeKeyMode(this) }
        }
        subSwitchRow.addView(btnNumTab)
        subSwitchRow.addView(btnPptTab)
        subSwitchRow.addView(volBindHintText)
        body.addView(subSwitchRow)

        // 3×4 电视数字小键盘
        val numRows = listOf(
            listOf("1" to '1'.code, "2" to '2'.code, "3" to '3'.code),
            listOf("4" to '4'.code, "5" to '5'.code, "6" to '6'.code),
            listOf("7" to '7'.code, "8" to '8'.code, "9" to '9'.code),
            listOf("⌫" to 0x08, "0" to '0'.code, "↵ 确认" to 0x0D)
        )
        numRows.forEachIndexed { rIdx, keys ->
            val r = row(dp(38), topMargin = if (rIdx == 0) 0 else dp(6))
            keys.forEachIndexed { cIdx, (lbl, vk) ->
                val fg = if (vk == 0x0D) COLOR_CYAN else if (vk == 0x08) COLOR_AMBER else COLOR_TEXT_PRIMARY
                r.addView(actionButton(
                    label = lbl,
                    bgColor = COLOR_SURFACE_VARIANT,
                    textColor = fg,
                    weight = 1f,
                    endMarginPx = if (cIdx < keys.lastIndex) dp(6) else 0,
                    fontSizeSp = 13f,
                    radiusDp = 12
                ) { fireTvRemoteKey(vk) })
            }
            numPadContainer.addView(r)
        }
        body.addView(numPadContainer)

        // PPT 演示快捷控制区
        val pptRowA = row(dp(42))
        pptRowA.addView(actionButton("从头放映 F5", COLOR_SURFACE_VARIANT, COLOR_CYAN, 1f, dp(6), 12f, 12) {
            fireTvRemoteKey(0x74)
        })
        pptRowA.addView(actionButton("当前页 Shift+F5", COLOR_SURFACE_VARIANT, COLOR_GREEN, 1f, 0, 12f, 12) {
            fireTvRemoteKey(0x74, HidKeyMapper.MOD_SHIFT)
        })
        pptPadContainer.addView(pptRowA)

        val pptRowB = row(dp(42), topMargin = dp(6))
        pptRowB.addView(actionButton("黑屏 B", COLOR_SURFACE_VARIANT, COLOR_TEXT_PRIMARY, 0.9f, dp(6), 12f, 12) {
            fireTvRemoteKey('B'.code)
        })
        pptRowB.addView(actionButton("Alt+Tab 切窗口", COLOR_SURFACE_VARIANT, COLOR_CYAN, 1.2f, dp(6), 12f, 12) {
            fireTvRemoteKey(0x09, HidKeyMapper.MOD_ALT)
        })
        pptRowB.addView(actionButton("退出 Esc", COLOR_SURFACE_VARIANT, COLOR_AMBER, 0.9f, 0, 12f, 12) {
            fireTvRemoteKey(0x1B)
        })
        pptPadContainer.addView(pptRowB)
        body.addView(pptPadContainer)

        outer.addView(body)
        scroll.addView(outer)
        return scroll
    }

    // ---------- Tab 3: 专用 PPT 翻页笔 ----------
    private fun buildPresenterTab(): View {
        val scroll = ScrollView(context).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
        }
        val root = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(dp(6), dp(8), dp(6), dp(8))
        }
        scroll.addView(root, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)

        val header = row(dp(44))
        header.addView(TextView(context).apply {
            text = "PPT 翻页笔"
            setTextColor(COLOR_TEXT_PRIMARY)
            textSize = 23f
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        presenterVolModeBtn = TextView(context).apply {
            gravity = Gravity.CENTER
            textSize = 12f
            setPadding(dp(10), 0, dp(10), 0)
            layoutParams = LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setOnClickListener { onSelectVolumeKeyMode(this) }
        }.also { header.addView(it) }
        root.addView(header)

        val pageZone = LinearLayout(context).apply {
            orientation = VERTICAL
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                topMargin = dp(14)
            }
        }
        pageZone.addView(
            actionButton("下一页  ›", UiTheme.accentPrimary(), UiTheme.onAccentText(), 1f, 0, 26f, 22) {
                onSendKey(0x22, 0)
            }.apply {
                minimumHeight = dp(100)
                layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
        )
        pageZone.addView(
            actionButton("‹  上一页", UiTheme.buttonFillColor(), COLOR_TEXT_PRIMARY, 1f, 0, 17f, 17) {
                onSendKey(0x21, 0)
            }.apply {
                minimumHeight = dp(68)
                layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0.7f)
                    .apply { topMargin = dp(8) }
            }
        )
        root.addView(pageZone)

        val pointerRow = row(dp(52), topMargin = dp(14))
        presenterLaserBtn = actionButton("激光笔：关", UiTheme.buttonFillColor(), COLOR_TEXT_SECONDARY, 1.6f, dp(8), 15f) {
            laserRequested = !laserRequested
            onSendKey(if (laserRequested) 'L'.code else 'A'.code, HidKeyMapper.MOD_CTRL)
            updatePresenterLaserUi()
            setPresenterGyroEnabled(laserRequested)
        }.also { pointerRow.addView(it) }
        presenterGyroBtn = actionButton("体感关", UiTheme.buttonFillColor(), COLOR_TEXT_SECONDARY, 1f, 0, 13f) {
            setPresenterGyroEnabled(!presenterGyroEnabled)
        }.also { pointerRow.addView(it) }
        root.addView(pointerRow)

        root.addView(TextView(context).apply {
            text = "放映控制"
            textSize = 13f
            setTextColor(COLOR_TEXT_SECONDARY)
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(16)
            }
        })
        val slideshowRow = row(dp(46), topMargin = dp(7))
        slideshowRow.addView(actionButton("从头放映", UiTheme.buttonFillColor(), COLOR_TEXT_PRIMARY, 1f, dp(8)) {
            onSendKey(0x74, 0)
        })
        slideshowRow.addView(actionButton("当前页放映", UiTheme.buttonFillColor(), COLOR_TEXT_PRIMARY, 1f, dp(8)) {
            onSendKey(0x74, HidKeyMapper.MOD_SHIFT)
        })
        slideshowRow.addView(actionButton("结束放映", UiTheme.buttonFillColor(), COLOR_AMBER, 1f, 0) {
            onSendKey(0x1B, 0)
            laserRequested = false
            updatePresenterLaserUi()
            setPresenterGyroEnabled(false)
        })
        root.addView(slideshowRow)

        val screenRow = row(dp(46), topMargin = dp(8))
        screenRow.addView(actionButton("黑屏", UiTheme.buttonFillColor(), COLOR_TEXT_PRIMARY, 1f, dp(8)) {
            onSendKey('B'.code, 0)
        })
        screenRow.addView(actionButton("白屏", UiTheme.buttonFillColor(), COLOR_TEXT_PRIMARY, 1f, dp(8)) {
            onSendKey('W'.code, 0)
        })
        screenRow.addView(actionButton("切换窗口", UiTheme.buttonFillColor(), COLOR_TEXT_PRIMARY, 1f, 0) {
            onSendKey(0x09, HidKeyMapper.MOD_ALT)
        })
        root.addView(screenRow)
        root.addView(PresentationTimerView(context, false, presentationClock, onDoubleTapCue),
            LayoutParams(-1, dp(68)).apply { topMargin = dp(10) })
        return scroll
    }

    private fun updatePresenterLaserUi() {
        presenterLaserBtn.text = if (laserRequested) "激光笔：开" else "激光笔：关"
        presenterLaserBtn.setTextColor(if (laserRequested) UiTheme.onAccentText() else COLOR_TEXT_SECONDARY)
        presenterLaserBtn.background = UiTheme.pressablePillDrawable(
            if (laserRequested) UiTheme.accentPrimary() else UiTheme.buttonFillColor(), dp(13).toFloat()
        )
    }

    private fun setPresenterGyroEnabled(enabled: Boolean) {
        presenterGyroEnabled = enabled
        presenterGyroBtn.text = if (enabled) "体感开" else "体感关"
        presenterGyroBtn.setTextColor(if (enabled) UiTheme.onAccentText() else COLOR_TEXT_SECONDARY)
        val fill = if (enabled) UiTheme.accentPrimary() else UiTheme.buttonFillColor()
        presenterGyroBtn.background = UiTheme.pressablePillDrawable(fill, dp(13).toFloat())
        updateGyroToggleUi()
        onToggleGyro(shouldTrackGyroNow)
    }

    private fun buildVerticalTvRocker(
        topGlyph: String,
        centerLabel: String,
        bottomGlyph: String,
        topVk: Int,
        bottomVk: Int
    ): LinearLayout {
        val capsule = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = borderedRectDrawable(COLOR_SURFACE_VARIANT, Color.parseColor("#2A3952"), dp(26))
            setPadding(dp(2), dp(4), dp(2), dp(4))
        }
        val topBtn = TextView(context).apply {
            text = topGlyph
            setTextColor(COLOR_TEXT_PRIMARY)
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.3f)
        }
        val midLbl = TextView(context).apply {
            text = centerLabel
            setTextColor(COLOR_TEXT_SECONDARY)
            textSize = 10f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 0.65f)
        }
        val botBtn = TextView(context).apply {
            text = bottomGlyph
            setTextColor(COLOR_TEXT_PRIMARY)
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.3f)
        }
        bindTvRockerRepeat(topBtn, topVk, Color.parseColor("#38BDF8"), COLOR_TEXT_PRIMARY)
        bindTvRockerRepeat(botBtn, bottomVk, Color.parseColor("#38BDF8"), COLOR_TEXT_PRIMARY)

        capsule.addView(topBtn)
        capsule.addView(midLbl)
        capsule.addView(botBtn)
        return capsule
    }

    private fun bindTvRockerRepeat(btn: TextView, vk: Int, activeColor: Int, idleColor: Int) {
        btn.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    btn.setTextColor(activeColor)
                    fireTvRemoteKey(vk)
                    stopTvRockerRepeat()
                    val r = object : Runnable {
                        override fun run() {
                            fireTvRemoteKey(vk)
                            uiHandler.postDelayed(this, 130L)
                        }
                    }
                    tvRockerRepeatRunnable = r
                    uiHandler.postDelayed(r, 380L)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                    btn.setTextColor(idleColor)
                    stopTvRockerRepeat()
                    true
                }
                else -> false
            }
        }
    }

    private fun stopTvRockerRepeat() {
        tvRockerRepeatRunnable?.let { uiHandler.removeCallbacks(it) }
        tvRockerRepeatRunnable = null
    }

    private fun tvCircleButton(
        label: String,
        sizeDp: Int,
        bgColor: Int,
        strokeColor: Int,
        textColor: Int,
        textSizeSp: Float,
        onClick: () -> Unit
    ): TextView = TextView(context).apply {
        text = label
        setTextColor(textColor)
        textSize = textSizeSp
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        background = circleStrokeDrawable(bgColor, strokeColor)
        layoutParams = LayoutParams(dp(sizeDp), dp(sizeDp))
        setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.background = circleStrokeDrawable(strokeColor, strokeColor)
                    (v as TextView).setTextColor(Color.parseColor("#001E2B"))
                    onClick()
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.background = circleStrokeDrawable(bgColor, strokeColor)
                    (v as TextView).setTextColor(textColor)
                    true
                }
                else -> false
            }
        }
    }

    private fun tvLabeledCircleButton(
        glyph: String,
        caption: String,
        sizeDp: Int,
        glyphColor: Int,
        onClick: () -> Unit
    ): LinearLayout = LinearLayout(context).apply {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        addView(
            tvCircleButton(
                label = glyph,
                sizeDp = sizeDp,
                bgColor = COLOR_SURFACE_VARIANT,
                strokeColor = Color.parseColor("#2A3952"),
                textColor = glyphColor,
                textSizeSp = 17f,
                onClick = onClick
            )
        )
        addView(TextView(context).apply {
            text = caption
            setTextColor(COLOR_TEXT_SECONDARY)
            textSize = 10.5f
            gravity = Gravity.CENTER
            layoutParams = LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
        })
    }

    // ---------- Tab 3: 竖屏 / 横屏切换远程键盘 ----------
    private fun buildKeyboardTab(): View {
        val host = FrameLayout(context).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        modButtons.clear()
        keyboardPortraitView = buildPortraitKeyboardView()
        keyboardLandscapeView = buildLandscapeKeyboardView().apply { visibility = View.GONE }
        updateModButtonsUi()

        host.addView(keyboardPortraitView)
        host.addView(keyboardLandscapeView)
        return host
    }

    private fun keycap(fill: Int, radius: Int): Drawable {
        val outline = android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = dp(radius).toFloat()
            setStroke(resources.displayMetrics.density.roundToInt().coerceAtLeast(1),
                android.content.res.ColorStateList(
                    arrayOf(intArrayOf(android.R.attr.state_pressed), intArrayOf()),
                    intArrayOf(UiTheme.accentText(), 0x658da6c5)))
        }
        return android.graphics.drawable.LayerDrawable(arrayOf(
            UiTheme.pressablePillDrawable(fill, dp(radius).toFloat()), outline
        )).apply { setPaddingMode(android.graphics.drawable.LayerDrawable.PADDING_MODE_STACK) }
    }

    private fun buildPortraitKeyboardView(): View {
        val root = LinearLayout(context).apply {
            orientation = VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        val topScroll = ScrollView(context).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            layoutParams = LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        val topContainer = LinearLayout(context).apply {
            orientation = VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        // 1. 远程文本输入（仅蓝牙英文/数字/符号）
        portraitKeyboardTouchpad = TouchpadView(
            context = context,
            enableTouchMove = true,
            onTouchDownFreeze = onTouchDownFreeze,
            onLeftClick = onLeftClick,
            onDoubleTapCue = onDoubleTapCue,
            onRightClick = onRightClick,
            onLeftHoldChanged = onLeftHoldChanged,
            onLongPressCue = onLongPressCue,
            onTouchMoveDelta = onMoveDelta,
            onScrollDelta = onScroll,
            onAbsoluteTouch = onAbsoluteTouch
        ).apply {
            minimumHeight = dp(100)
            touchSensitivity = touchpadView.touchSensitivity
            scrollSensitivity = this@PhoneRemotePanel.scrollSensitivity
            absoluteTouchMode = touchpadView.absoluteTouchMode
            contentDescription = "触控板"
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(100), 1f)
        }.also { topContainer.addView(it) }
        topScroll.addView(topContainer)
        root.addView(topScroll)

        // 2. 固定贴底的触摸键盘与横屏入口
        val kbdCard = LinearLayout(context).apply {
            orientation = VERTICAL
            background = pillDrawable(COLOR_SURFACE, dp(16))
            setPadding(dp(9), dp(9), dp(9), dp(9))
            layoutParams = LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(6)
            }
        }
        val kbdHeader = row(dp(40))
        kbdHeader.addView(actionButton("发送文本", UiTheme.buttonFillColor(), UiTheme.accentText(), 1f, dp(6), 14f) {
            showQuickTextDialog()
        })
        kbdHeader.addView(actionButton("横屏全键盘  ›", UiTheme.accentPrimary(), UiTheme.onAccentText(), 1f, 0, 14f) {
            onToggleLandscape(true)
        })
        kbdCard.addView(kbdHeader)
        kbdCard.addView(View(context).apply { layoutParams = LayoutParams(1, dp(8)) })

        // 粘滞修饰键行
        val modRow = row(dp(40))
        val mods = listOf(
            HidKeyMapper.MOD_CTRL to "Ctrl",
            HidKeyMapper.MOD_ALT to "Alt",
            HidKeyMapper.MOD_SHIFT to "Shift",
            HidKeyMapper.MOD_WIN to "Win"
        )
        mods.forEachIndexed { idx, (bit, label) ->
            val btn = TextView(context).apply {
                text = label
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                layoutParams = LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                    if (idx < mods.lastIndex) marginEnd = dp(5)
                }
            }
            registerModButton(bit, btn)
            modRow.addView(btn)
        }
        kbdCard.addView(modRow)

        // 横向可滚动 F1..F12 + 控制键行
        val fnScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(34)).apply {
                topMargin = dp(6)
            }
        }
        val fnRow = LinearLayout(context).apply { orientation = HORIZONTAL }
        val fnKeys = mutableListOf<Pair<String, Int>>(
            "Esc" to 0x1B, "Tab" to 0x09, "Del" to 0x2E, "←" to 0x25, "↑" to 0x26, "↓" to 0x28, "→" to 0x27, "Home" to 0x24, "End" to 0x23, "PrtSc" to 0x2C
        )
        for (i in 1..12) {
            fnKeys.add("F$i" to (0x6F + i))
        }
        fnKeys.forEach { (lbl, vk) ->
            fnRow.addView(TextView(context).apply {
                text = lbl
                setTextColor(COLOR_TEXT_PRIMARY)
                textSize = 11f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                background = keycap(COLOR_SURFACE_VARIANT, 8)
                setPadding(dp(10), 0, dp(10), 0)
                layoutParams = LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                ).apply { marginEnd = dp(4) }
                minimumWidth = dp(40)
                setOnClickListener { fireKeyboardKey(vk) }
            })
        }
        fnScroll.addView(fnRow)
        kbdCard.addView(fnScroll)

        val mobileBoard = buildMobileKeyboard().apply {
            background = null
            setPadding(0, dp(8), 0, 0)
            layoutParams = LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(with(resources.configuration) {
                    // Reuse the reference 215dp minimum; keep a usable trackpad on shorter windows.
                    val height = maxOf(screenWidthDp, screenHeightDp)
                    val minimum = (height - 306).coerceIn(174, 215)
                    (height * 0.335f).toInt().coerceIn(minimum, 308)
                })
            )
        }
        kbdCard.addView(mobileBoard)
        updateModButtonsUi()
        root.addView(kbdCard)
        return root
    }

    private fun buildLandscapeKeyboardView(): View {
        val keyGapPx = dp(2)
        val splitRoot = LinearLayout(context).apply {
            // A physical QWERTY layout (and the left wheel) must not mirror in an RTL locale.
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            orientation = HORIZONTAL
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        // 最左侧：竖向 3D 液态玻璃滚轮（上下滑动滚屏，轻点触发鼠标中键）
        landscapeScrollWheel = ScrollWheelView(
            context = context,
            onScroll = onScroll,
            onMiddleClick = onMiddleClick,
            onScrollTick = onScrollTick,
            keyboardRail = true
        ).apply {
            scrollSensitivity = this@PhoneRemotePanel.scrollSensitivity
            contentDescription = "竖向滚轮，上下滑动滚屏，轻点鼠标中键"
            layoutParams = LayoutParams(LandscapeEdge.wheelWidthPx(density), ViewGroup.LayoutParams.MATCH_PARENT).apply {
                marginEnd = dp(LandscapeEdge.KEY_GAP_DP)
            }
        }.also { splitRoot.addView(it) }

        val board = LandscapeColumn(context).apply {
            orientation = VERTICAL
            background = if (UiTheme.isGlassActive) {
                pillDrawable(COLOR_SURFACE, dp(14))
            } else {
                borderedRectDrawable(Color.parseColor("#0D131F"), Color.parseColor("#1E293B"), dp(12))
            }
            setPadding(0, dp(3), dp(3), dp(3))
            layoutParams = LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
        }

        fun landRow(weight: Float, topMarginPx: Int = keyGapPx, band: LetterBand? = null): LinearLayout = KeyboardGridRow(context, band).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, weight).apply {
                topMargin = topMarginPx
            }
        }

        fun TextView.fitKeyLabel(lines: Int, maxSizeSp: Int) {
            maxLines = lines
            includeFontPadding = false
            setAutoSizeTextTypeUniformWithConfiguration(8, maxSizeSp, 1, TypedValue.COMPLEX_UNIT_SP)
        }

        fun addKeys(r: LinearLayout, items: List<Triple<String, Int, Float>>, lastEndMarginPx: Int = 0) {
            items.forEachIndexed { idx, (lbl, vk, w) ->
                val bg = when (vk) {
                    0x0D -> UiTheme.accentPrimary()
                    0x08 -> if (UiTheme.isGlassActive) COLOR_SURFACE else Color.parseColor("#2A1F14")
                    in 0x70..0x7B, in 0x25..0x28 -> UiTheme.cardFillColor()
                    0x1B, 0x2E, 0x09, 0x14 -> if (UiTheme.isGlassActive) COLOR_SURFACE else Color.parseColor("#182132")
                    else -> COLOR_SURFACE_VARIANT
                }
                val fg = when (vk) {
                    0x0D -> UiTheme.onAccentText()
                    in 0x25..0x28 -> UiTheme.accentText()
                    in 0x70..0x7B -> COLOR_TEXT_SECONDARY
                    0x08 -> if (UiTheme.isGlassActive) COLOR_TEXT_PRIMARY else COLOR_AMBER
                    0x1B -> if (UiTheme.isGlassActive) COLOR_TEXT_SECONDARY else COLOR_AMBER
                    else -> COLOR_TEXT_PRIMARY
                }
                val isTwoLine = lbl.contains("\n")
                val fontSp = when {
                    isTwoLine -> 11
                    vk in 0x70..0x7B -> 12
                    vk in 65..90 -> 18
                    lbl.length > 2 -> 12
                    else -> 14
                }
                r.addView(
                    actionButton(
                        label = lbl,
                        bgColor = bg,
                        textColor = fg,
                        weight = w,
                        endMarginPx = when {
                            idx == items.lastIndex -> lastEndMarginPx
                            vk in listOf(0x1B, 0x73, 0x77, 0x7B) -> keyGapPx + dp(4)
                            else -> keyGapPx
                        },
                        fontSizeSp = fontSp.toFloat(),
                        radiusDp = 7
                    ) { fireKeyboardKey(vk) }.apply {
                        background = keycap(bg, 7)
                        fitKeyLabel(if (isTwoLine) 2 else 1, fontSp)
                        if (isTwoLine) {
                            setLineSpacing(0f, 0.92f)
                        }
                        if (vk == 0x08) {
                            attachBackspaceBehavior(this)
                        } else {
                            attachHeldKey(this, vk)
                        }
                    }
                )
            }
        }

        // Row 1: Esc, F1..F12, Del
        val r1 = landRow(0.76f, 0)
        val r1Keys = mutableListOf(Triple("Esc", 0x1B, 1.2f))
        for (i in 1..12) r1Keys.add(Triple("F$i", 0x6F + i, 1.05f))
        r1Keys.add(Triple("Del", 0x2E, 1.2f))
        addKeys(r1, r1Keys)
        board.addView(r1)

        // Row 2: ~/`, !/1..+/=, ⌫ 退格
        val r2 = landRow(1f)
        val r2Keys = listOf(
            Triple("~\n`", 0xC0, 1f),
            Triple("!\n1", '1'.code, 1f),
            Triple("@\n2", '2'.code, 1f),
            Triple("#\n3", '3'.code, 1f),
            Triple("$\n4", '4'.code, 1f),
            Triple("%\n5", '5'.code, 1f),
            Triple("^\n6", '6'.code, 1f),
            Triple("&\n7", '7'.code, 1f),
            Triple("*\n8", '8'.code, 1f),
            Triple("(\n9", '9'.code, 1f),
            Triple(")\n0", '0'.code, 1f),
            Triple("_\n-", 0xBD, 1f),
            Triple("+\n=", 0xBB, 1f),
            Triple("⌫", 0x08, 2.0f)
        )
        addKeys(r2, r2Keys)
        board.addView(r2)

        // Row 3: Tab, Q..P, {/[, }/], |/\
        val r3 = landRow(1.1f, band = LetterBand.QWERTY)
        val r3Keys = mutableListOf(Triple("Tab", 0x09, 1.65f))
        for (ch in listOf("Q", "W", "E", "R", "T", "Y", "U", "I", "O", "P")) {
            r3Keys.add(Triple(ch, ch[0].code, 1f))
        }
        r3Keys.add(Triple("{\n[", 0xDB, 1f))
        r3Keys.add(Triple("}\n]", 0xDD, 1f))
        r3Keys.add(Triple("|\n\\", 0xDC, 1.35f))
        addKeys(r3, r3Keys)
        board.addView(r3)

        // Row 4: Caps, A..L, :/;, "/', ↵ 回车
        val r4 = landRow(1.1f, band = LetterBand.HOME)
        val r4Keys = mutableListOf(Triple("Caps", 0x14, 1.95f))
        for (ch in listOf("A", "S", "D", "F", "G", "H", "J", "K", "L")) {
            r4Keys.add(Triple(ch, ch[0].code, 1f))
        }
        r4Keys.add(Triple(":\n;", 0xBA, 1f))
        r4Keys.add(Triple("\"\n'", 0xDE, 1f))
        r4Keys.add(Triple("Enter", 0x0D, 2.05f))
        addKeys(r4, r4Keys)
        board.addView(r4)

        fun buildModBtn(bit: Int, label: String, w: Float, endMarginPx: Int, right: Boolean = false): TextView {
            val btn = TextView(context).apply {
                text = label
                textSize = 12f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                layoutParams = LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, w).apply {
                    marginEnd = endMarginPx
                }
                fitKeyLabel(1, 12)
            }
            registerModButton(bit, btn, right)
            return btn
        }

        // Row 5 & Row 6 左右 12.25 : 2.75 精确分栏，确保 ▲ 与 ▼ 像素级垂直对齐
        val r5 = landRow(1.1f)
        val r5Left = KeyboardGridRow(context, LetterBand.LOWER).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 12.25f).apply {
                marginEnd = keyGapPx
            }
        }
        r5Left.addView(buildModBtn(HidKeyMapper.MOD_SHIFT, "Shift", 2.25f, keyGapPx))
        val r5LeftKeys = mutableListOf<Triple<String, Int, Float>>()
        for (ch in listOf("Z", "X", "C", "V", "B", "N", "M")) {
            r5LeftKeys.add(Triple(ch, ch[0].code, 1f))
        }
        r5LeftKeys.add(Triple("<\n,", 0xBC, 1f))
        r5LeftKeys.add(Triple(">\n.", 0xBE, 1f))
        r5LeftKeys.add(Triple("?\n/", 0xBF, 1f))
        addKeys(r5Left, r5LeftKeys)
        r5.addView(r5Left)

        val r5Right = KeyboardGridRow(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 2.75f)
        }
        addKeys(r5Right, listOf(Triple("▲", 0x26, 1f)), lastEndMarginPx = keyGapPx)
        r5Right.addView(buildModBtn(HidKeyMapper.MOD_SHIFT, "Shift", 1f, 0, right = true))
        r5.addView(r5Right)
        board.addView(r5)

        val r6 = landRow(1.03f)
        val r6Left = KeyboardGridRow(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 12.25f).apply {
                marginEnd = keyGapPx
            }
        }
        r6Left.addView(buildModBtn(HidKeyMapper.MOD_CTRL, "Ctrl", 1.6f, keyGapPx))
        r6Left.addView(buildModBtn(HidKeyMapper.MOD_WIN, "Win", 1.4f, keyGapPx))
        r6Left.addView(buildModBtn(HidKeyMapper.MOD_ALT, "Alt", 1.4f, keyGapPx))
        addKeys(r6Left, listOf(Triple("空格", 0x20, 5.65f)), lastEndMarginPx = keyGapPx)
        r6Left.addView(buildModBtn(HidKeyMapper.MOD_ALT, "Alt", 1.1f, keyGapPx, right = true))
        addKeys(r6Left, listOf(Triple("◀", 0x25, 1.1f)))
        r6.addView(r6Left)

        val r6Right = KeyboardGridRow(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 2.75f)
        }
        addKeys(
            r6Right,
            listOf(
                Triple("▼", 0x28, 1f),
                Triple("▶", 0x27, 1f)
            )
        )
        r6.addView(r6Right)
        board.addView(r6)
        landscapeBoard = board
        splitRoot.addView(board)
        updateModButtonsUi()

        // 左右拖动分隔条，调整键盘和触控板占比。
        val splitPrefs = context.getSharedPreferences("landscape_split", Context.MODE_PRIVATE)
        landscapeTouchpadDivider = TextView(context).apply {
            text = "⋮"
            textSize = 22f
            gravity = Gravity.CENTER
            setTextColor(COLOR_TEXT_SECONDARY)
            background = keycap(COLOR_SURFACE_VARIANT, 8)
            contentDescription = "左右拖动调整键盘和触控板大小"
            visibility = View.GONE
            layoutParams = LayoutParams(dp(20), ViewGroup.LayoutParams.MATCH_PARENT).apply {
                marginStart = dp(2)
                marginEnd = dp(2)
            }
            var startX = 0f
            var startPadWidth = 0f
            var totalWidth = 0f
            setOnTouchListener { view, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        view.parent?.requestDisallowInterceptTouchEvent(true)
                        startX = event.rawX
                        startPadWidth = landscapeTouchpadContainer.width.toFloat()
                        totalWidth = (board.width + landscapeTouchpadContainer.width).toFloat()
                        true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        if (totalWidth > 0f) {
                            val fraction = ((startPadWidth - (event.rawX - startX)) / totalWidth).coerceIn(0.20f, 0.50f)
                            val params = landscapeTouchpadContainer.layoutParams as LayoutParams
                            params.weight = fraction / (1f - fraction)
                            landscapeTouchpadContainer.layoutParams = params
                        }
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        view.parent?.requestDisallowInterceptTouchEvent(false)
                        if (event.actionMasked == MotionEvent.ACTION_UP) {
                            val weight = (landscapeTouchpadContainer.layoutParams as LayoutParams).weight
                            splitPrefs.edit().putFloat("touchpad_weight", weight).apply()
                            view.performClick()
                        }
                        true
                    }
                    else -> true
                }
            }
        }
        splitRoot.addView(landscapeTouchpadDivider)
        landscapeTouchpadContainer = LandscapeColumn(context).apply {
            orientation = VERTICAL
            visibility = View.GONE
            background = borderedRectDrawable(Color.parseColor("#0D131F"), Color.parseColor("#1E293B"), dp(14))
            setPadding(dp(5), dp(5), dp(5), dp(5))
            layoutParams = LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, splitPrefs.getFloat("touchpad_weight", 0.42f).coerceIn(0.25f, 1f))
        }

        val miniTop = row(dp(32)).apply {
            (layoutParams as LayoutParams).bottomMargin = dp(4)
        }
        landscapePadExpandBtn = ExpandIconButton(context).apply {
            background = pillDrawable(COLOR_SURFACE_VARIANT, dp(10))
            layoutParams = LayoutParams(dp(38), ViewGroup.LayoutParams.MATCH_PARENT).apply {
                marginEnd = dp(5)
            }
            setOnClickListener { setLandscapeTouchpadExpanded(!isLandscapeTouchpadExpanded) }
        }
        miniTop.addView(landscapePadExpandBtn)

        landscapeGyroToggleBtn = TextView(context).apply {
            text = if (isGyroEnabled) "体感开" else "体感关"
            textSize = 10.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(9), 0, dp(9), 0)
            layoutParams = LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(26))
            setOnClickListener {
                isGyroEnabled = !isGyroEnabled
                updateGyroToggleUi()
                onToggleGyro(shouldTrackGyroNow)
            }
        }
        miniTop.addView(landscapeGyroToggleBtn)

        miniTop.addView(View(context).apply {
            layoutParams = LayoutParams(0, 1, 1f)
        })

        miniTop.addView(TextView(context).apply {
            text = "✕"
            setTextColor(COLOR_TEXT_PRIMARY)
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = pillDrawable(COLOR_SURFACE_VARIANT, dp(10))
            layoutParams = LayoutParams(dp(44), ViewGroup.LayoutParams.MATCH_PARENT)
            setOnClickListener { setLandscapeTouchpadOpen(false) }
        })
        landscapeTouchpadContainer.addView(miniTop)

        val miniPadFrame = FrameLayout(context).apply {
            background = null
            setPadding(0, 0, 0, 0)
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        landscapeTouchpadView = TouchpadView(
            context = context,
            enableTouchMove = true,
            onTouchDownFreeze = onTouchDownFreeze,
            onLeftClick = onLeftClick,
            onDoubleTapCue = onDoubleTapCue,
            onRightClick = onRightClick,
            onLeftHoldChanged = onLeftHoldChanged,
            onLongPressCue = onLongPressCue,
            onTouchMoveDelta = onMoveDelta,
            onScrollDelta = onScroll,
            onAbsoluteTouch = onAbsoluteTouch
        ).apply {
            touchSensitivity = touchpadView.touchSensitivity
            scrollSensitivity = this@PhoneRemotePanel.scrollSensitivity
            absoluteTouchMode = touchpadView.absoluteTouchMode
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        miniPadFrame.addView(landscapeTouchpadView)
        landscapeTouchpadContainer.addView(miniPadFrame)

        val miniCorner = dp(9).toFloat()
        landscapeMiniMouseBar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = borderedRectDrawable(COLOR_SURFACE_VARIANT, Color.parseColor("#2A364B"), dp(10))
            setPadding(dp(1), dp(1), dp(1), dp(1))
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(32)).apply {
                topMargin = dp(4)
            }
        }
        landscapeMiniMouseBar.addView(TextView(context).apply {
            text = ""
            background = null
            layoutParams = LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        onTouchDownFreeze()
                        v.background = GradientDrawable().apply {
                            shape = GradientDrawable.RECTANGLE
                            cornerRadii = floatArrayOf(
                                miniCorner, miniCorner, 0f, 0f,
                                0f, 0f, miniCorner, miniCorner
                            )
                            setColor(COLOR_CYAN)
                        }
                        onLeftHoldChanged(true)
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        v.background = null
                        onLeftHoldChanged(false)
                        true
                    }
                    else -> false
                }
            }
        })
        landscapeMiniMouseBar.addView(View(context).apply {
            setBackgroundColor(Color.parseColor("#2C384E"))
            layoutParams = LayoutParams(dp(1), ViewGroup.LayoutParams.MATCH_PARENT).apply {
                topMargin = dp(6)
                bottomMargin = dp(6)
            }
        })
        landscapeMiniMouseBar.addView(TextView(context).apply {
            text = ""
            background = null
            layoutParams = LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        onTouchDownFreeze()
                        v.background = GradientDrawable().apply {
                            shape = GradientDrawable.RECTANGLE
                            cornerRadii = floatArrayOf(
                                0f, 0f, miniCorner, miniCorner,
                                miniCorner, miniCorner, 0f, 0f
                            )
                            setColor(COLOR_AMBER)
                        }
                        onRightClick()
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        v.background = null
                        true
                    }
                    else -> false
                }
            }
        })
        landscapeTouchpadContainer.addView(landscapeMiniMouseBar)

        updateGyroToggleUi()
        splitRoot.addView(landscapeTouchpadContainer)
        return splitRoot
    }

    private fun compactKeyBackground(normalColor: Int, pressedColor: Int, radiusDp: Int = 9): StateListDrawable =
        StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), pillDrawable(pressedColor, dp(radiusDp)))
            addState(intArrayOf(), pillDrawable(normalColor, dp(radiusDp)))
        }

    private fun buildMobileKeyboard(): FrameLayout {
        val host = FrameLayout(context).apply {
            background = borderedRectDrawable(Color.parseColor("#0D131F"), Color.parseColor("#1E293B"), dp(14))
            setPadding(dp(6), dp(6), dp(6), dp(6))
        }

        val abcPage = LinearLayout(context).apply {
            orientation = VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        val numPage = LinearLayout(context).apply {
            orientation = VERTICAL
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        val symPage = LinearLayout(context).apply {
            orientation = VERTICAL
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        fun showPage(target: View) {
            abcPage.visibility = if (target === abcPage) View.VISIBLE else View.GONE
            numPage.visibility = if (target === numPage) View.VISIBLE else View.GONE
            symPage.visibility = if (target === symPage) View.VISIBLE else View.GONE
        }

        fun makeRow(topGapDp: Int, weight: Float = 1f): LinearLayout = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, weight).apply {
                if (topGapDp > 0) topMargin = dp(topGapDp)
            }
        }

        fun dualKeyButton(
            primary: String,
            primaryVk: Int,
            primaryMod: Int = 0,
            sub: String? = null,
            subVk: Int = 0,
            subMod: Int = 0,
            weight: Float = 1f,
            endMarginPx: Int = dp(4),
            bgColor: Int = COLOR_SURFACE_VARIANT,
            pressedColor: Int = Color.parseColor("#2B3448"),
            textColor: Int = COLOR_TEXT_PRIMARY,
            mainSp: Float = 16f,
            onCustomClick: (() -> Unit)? = null
        ): View = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            background = keycap(bgColor, 9)
            layoutParams = LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, weight).apply {
                marginEnd = endMarginPx
            }
            if (sub != null) {
                addView(TextView(context).apply {
                    text = sub
                    setTextColor(Color.parseColor("#94A3B8"))
                    textSize = 9.5f
                    gravity = Gravity.CENTER
                    includeFontPadding = false
                    layoutParams = LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(1) }
                })
            }
            addView(TextView(context).apply {
                text = primary
                setTextColor(textColor)
                textSize = mainSp
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                includeFontPadding = false
            })
            setOnClickListener {
                if (onCustomClick != null) {
                    onCustomClick()
                } else if (primaryMod != 0) {
                    onSendKey(primaryVk, primaryMod)
                } else {
                    fireKeyboardKey(primaryVk)
                }
            }
            if (sub != null && subVk != 0) {
                setOnLongClickListener {
                    performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    onSendKey(subVk, subMod)
                    true
                }
            }
            if (primaryVk == 0x08 && onCustomClick == null) {
                attachBackspaceBehavior(this)
            }
        }

        fun makeCompactModBtn(bit: Int, label: String, w: Float, endMarginPx: Int): TextView {
            val btn = TextView(context).apply {
                text = label
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                layoutParams = LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, w).apply {
                    marginEnd = endMarginPx
                }
            }
            registerModButton(bit, btn)
            return btn
        }

        // 字母页的数字键与 QWERTY 等宽对齐
        val digitRow = makeRow(0, weight = 0.85f)
        val abcR1 = makeRow(5)
        val digits = "1234567890"
        val letters = "QWERTYUIOP"
        digits.forEachIndexed { index, digit ->
            val gap = if (index < digits.lastIndex) dp(4) else 0
            digitRow.addView(dualKeyButton(digit.toString(), digit.code, endMarginPx = gap, mainSp = 14f))
            val letter = letters[index]
            abcR1.addView(dualKeyButton(letter.toString(), letter.code, endMarginPx = gap))
        }
        abcPage.addView(digitRow)
        abcPage.addView(abcR1)

        val abcR2 = makeRow(5)
        abcR2.addView(View(context).apply { layoutParams = LayoutParams(0, 1, 0.5f) })
        val r2Specs = listOf(
            Triple("A", "-", 0xBD to 0),
            Triple("S", "/", 0xBF to 0),
            Triple("D", ":", 0xBA to HidKeyMapper.MOD_SHIFT),
            Triple("F", ";", 0xBA to 0),
            Triple("G", "(", '9'.code to HidKeyMapper.MOD_SHIFT),
            Triple("H", ")", '0'.code to HidKeyMapper.MOD_SHIFT),
            Triple("J", "~", 0xC0 to HidKeyMapper.MOD_SHIFT),
            Triple("K", "“", 0xDE to HidKeyMapper.MOD_SHIFT),
            Triple("L", "”", 0xDE to 0)
        )
        r2Specs.forEach { (ch, subLbl, subAction) ->
            abcR2.addView(
                dualKeyButton(
                    primary = ch,
                    primaryVk = ch[0].code,
                    sub = subLbl,
                    subVk = subAction.first,
                    subMod = subAction.second,
                    endMarginPx = dp(4)
                )
            )
        }
        abcR2.addView(View(context).apply { layoutParams = LayoutParams(0, 1, 0.5f) })
        abcPage.addView(abcR2)

        val abcR3 = makeRow(5)
        abcR3.addView(makeCompactModBtn(HidKeyMapper.MOD_SHIFT, "⇧", 1.45f, dp(4)))
        val r3Specs = listOf(
            Triple("Z", "@", '2'.code to HidKeyMapper.MOD_SHIFT),
            Triple("X", ".", 0xBE to 0),
            Triple("C", "#", '3'.code to HidKeyMapper.MOD_SHIFT),
            Triple("V", "`", 0xC0 to 0),
            Triple("B", "?", 0xBF to HidKeyMapper.MOD_SHIFT),
            Triple("N", "!", '1'.code to HidKeyMapper.MOD_SHIFT),
            Triple("M", "_", 0xBD to HidKeyMapper.MOD_SHIFT)
        )
        r3Specs.forEach { (ch, subLbl, subAction) ->
            abcR3.addView(
                dualKeyButton(
                    primary = ch,
                    primaryVk = ch[0].code,
                    sub = subLbl,
                    subVk = subAction.first,
                    subMod = subAction.second,
                    endMarginPx = dp(4)
                )
            )
        }
        abcR3.addView(
            dualKeyButton(
                primary = "⌫",
                primaryVk = 0x08,
                weight = 1.45f,
                endMarginPx = 0,
                bgColor = if (UiTheme.isGlassActive) COLOR_SURFACE else Color.parseColor("#2A1F14"),
                pressedColor = Color.parseColor("#3D2D1D"),
                textColor = if (UiTheme.isGlassActive) COLOR_TEXT_PRIMARY else COLOR_AMBER,
                mainSp = 15f
            )
        )
        abcPage.addView(abcR3)

        val darkFnBg = Color.parseColor("#182132")
        val darkFnPressed = Color.parseColor("#24314A")
        val abcR4 = makeRow(5)
        abcR4.addView(
            dualKeyButton(
                primary = "符号", primaryVk = 0, weight = 1.35f, endMarginPx = dp(4),
                bgColor = darkFnBg, pressedColor = darkFnPressed, textColor = COLOR_TEXT_SECONDARY, mainSp = 12.5f
            ) { showPage(symPage) }
        )
        abcR4.addView(
            dualKeyButton(
                primary = "123", primaryVk = 0, weight = 1.15f, endMarginPx = dp(4),
                bgColor = darkFnBg, pressedColor = darkFnPressed, textColor = COLOR_TEXT_SECONDARY, mainSp = 12.5f
            ) { showPage(numPage) }
        )
        abcR4.addView(
            dualKeyButton(
                primary = ",", primaryVk = 0xBC, sub = "。", subVk = 0xBE,
                weight = 1.0f, endMarginPx = dp(4), mainSp = 15f
            )
        )
        abcR4.addView(
            dualKeyButton(
                primary = "空格", primaryVk = 0x20, weight = 3.1f, endMarginPx = dp(4),
                textColor = COLOR_TEXT_SECONDARY, mainSp = 13f
            )
        )
        abcR4.addView(
            dualKeyButton(
                primary = "中/英", primaryVk = 0x10, weight = 1.3f, endMarginPx = dp(4),
                bgColor = darkFnBg, pressedColor = darkFnPressed, textColor = COLOR_TEXT_PRIMARY, mainSp = 12f
            ) { onSendKey(0x10, 0) }
        )
        abcR4.addView(
            dualKeyButton(
                primary = "换行", primaryVk = 0x0D, weight = 2.1f, endMarginPx = 0,
                bgColor = UiTheme.accentPrimary(), pressedColor = Color.parseColor("#60A5FA"),
                textColor = UiTheme.onAccentText(), mainSp = 13.5f
            )
        )
        abcPage.addView(abcR4)
        host.addView(abcPage)

        // ======================== Page 2: 123 数字与常用符号页 ========================
        val numR1 = makeRow(0)
        for (i in 1..10) {
            val ch = if (i == 10) "0" else i.toString()
            numR1.addView(dualKeyButton(ch, ch[0].code, endMarginPx = if (i < 10) dp(4) else 0))
        }
        numPage.addView(numR1)

        val numR2 = makeRow(5)
        val numR2Keys = listOf(
            Triple("-", 0xBD, 0),
            Triple("/", 0xBF, 0),
            Triple(":", 0xBA, HidKeyMapper.MOD_SHIFT),
            Triple(";", 0xBA, 0),
            Triple("(", '9'.code, HidKeyMapper.MOD_SHIFT),
            Triple(")", '0'.code, HidKeyMapper.MOD_SHIFT),
            Triple("$", '4'.code, HidKeyMapper.MOD_SHIFT),
            Triple("&", '7'.code, HidKeyMapper.MOD_SHIFT),
            Triple("@", '2'.code, HidKeyMapper.MOD_SHIFT),
            Triple("\"", 0xDE, HidKeyMapper.MOD_SHIFT)
        )
        numR2Keys.forEachIndexed { idx, (lbl, vk, mod) ->
            numR2.addView(
                dualKeyButton(lbl, vk, primaryMod = mod, endMarginPx = if (idx < numR2Keys.lastIndex) dp(4) else 0, mainSp = 15f)
            )
        }
        numPage.addView(numR2)

        val numR3 = makeRow(5)
        numR3.addView(
            dualKeyButton(
                primary = "符号", primaryVk = 0, weight = 1.45f, endMarginPx = dp(4),
                bgColor = darkFnBg, pressedColor = darkFnPressed, textColor = COLOR_TEXT_SECONDARY, mainSp = 12.5f
            ) { showPage(symPage) }
        )
        val numR3Keys = listOf(
            Triple(".", 0xBE, 0),
            Triple(",", 0xBC, 0),
            Triple("?", 0xBF, HidKeyMapper.MOD_SHIFT),
            Triple("!", '1'.code, HidKeyMapper.MOD_SHIFT),
            Triple("'", 0xDE, 0),
            Triple("▲", 0x26, 0)
        )
        numR3Keys.forEach { (lbl, vk, mod) ->
            numR3.addView(dualKeyButton(lbl, vk, primaryMod = mod, endMarginPx = dp(4), mainSp = 15f))
        }
        numR3.addView(
            dualKeyButton(
                primary = "⌫", primaryVk = 0x08, weight = 1.45f, endMarginPx = 0,
                bgColor = if (UiTheme.isGlassActive) COLOR_SURFACE else Color.parseColor("#2A1F14"), pressedColor = Color.parseColor("#3D2D1D"),
                textColor = if (UiTheme.isGlassActive) COLOR_TEXT_PRIMARY else COLOR_AMBER, mainSp = 15f
            )
        )
        numPage.addView(numR3)

        val numR4 = makeRow(5)
        numR4.addView(
            dualKeyButton(
                primary = "ABC", primaryVk = 0, weight = 1.4f, endMarginPx = dp(4),
                bgColor = darkFnBg, pressedColor = darkFnPressed, textColor = COLOR_TEXT_PRIMARY, mainSp = 12.5f
            ) { showPage(abcPage) }
        )
        numR4.addView(dualKeyButton("◀", 0x25, endMarginPx = dp(4), bgColor = darkFnBg, pressedColor = darkFnPressed, mainSp = 14f))
        numR4.addView(dualKeyButton("▼", 0x28, endMarginPx = dp(4), bgColor = darkFnBg, pressedColor = darkFnPressed, mainSp = 14f))
        numR4.addView(dualKeyButton("▶", 0x27, endMarginPx = dp(4), bgColor = darkFnBg, pressedColor = darkFnPressed, mainSp = 14f))
        numR4.addView(dualKeyButton("空格", 0x20, weight = 2.6f, endMarginPx = dp(4), textColor = COLOR_TEXT_SECONDARY, mainSp = 13f))
        numR4.addView(
            dualKeyButton(
                primary = "换行", primaryVk = 0x0D, weight = 2.0f, endMarginPx = 0,
                bgColor = UiTheme.accentPrimary(), pressedColor = Color.parseColor("#60A5FA"),
                textColor = UiTheme.onAccentText(), mainSp = 13.5f
            )
        )
        numPage.addView(numR4)
        host.addView(numPage)

        // ======================== Page 3: 符号与控制键页 ========================
        val symR1 = makeRow(0)
        val symR1Keys = listOf(
            Triple("[", 0xDB, 0),
            Triple("]", 0xDD, 0),
            Triple("{", 0xDB, HidKeyMapper.MOD_SHIFT),
            Triple("}", 0xDD, HidKeyMapper.MOD_SHIFT),
            Triple("#", '3'.code, HidKeyMapper.MOD_SHIFT),
            Triple("%", '5'.code, HidKeyMapper.MOD_SHIFT),
            Triple("^", '6'.code, HidKeyMapper.MOD_SHIFT),
            Triple("*", '8'.code, HidKeyMapper.MOD_SHIFT),
            Triple("+", 0xBB, HidKeyMapper.MOD_SHIFT),
            Triple("=", 0xBB, 0)
        )
        symR1Keys.forEachIndexed { idx, (lbl, vk, mod) ->
            symR1.addView(dualKeyButton(lbl, vk, primaryMod = mod, endMarginPx = if (idx < symR1Keys.lastIndex) dp(4) else 0, mainSp = 15f))
        }
        symPage.addView(symR1)

        val symR2 = makeRow(5)
        val symR2Keys = listOf(
            Triple("_", 0xBD, HidKeyMapper.MOD_SHIFT),
            Triple("\\", 0xDC, 0),
            Triple("|", 0xDC, HidKeyMapper.MOD_SHIFT),
            Triple("~", 0xC0, HidKeyMapper.MOD_SHIFT),
            Triple("<", 0xBC, HidKeyMapper.MOD_SHIFT),
            Triple(">", 0xBE, HidKeyMapper.MOD_SHIFT),
            Triple("Esc", 0x1B, 0),
            Triple("Tab", 0x09, 0),
            Triple("Del", 0x2E, 0),
            Triple("`", 0xC0, 0)
        )
        symR2Keys.forEachIndexed { idx, (lbl, vk, mod) ->
            val sp = if (lbl.length > 1) 12f else 15f
            symR2.addView(dualKeyButton(lbl, vk, primaryMod = mod, endMarginPx = if (idx < symR2Keys.lastIndex) dp(4) else 0, mainSp = sp))
        }
        symPage.addView(symR2)

        val symR3 = makeRow(5)
        symR3.addView(
            dualKeyButton(
                primary = "123", primaryVk = 0, weight = 1.45f, endMarginPx = dp(4),
                bgColor = darkFnBg, pressedColor = darkFnPressed, textColor = COLOR_TEXT_SECONDARY, mainSp = 12.5f
            ) { showPage(numPage) }
        )
        symR3.addView(makeCompactModBtn(HidKeyMapper.MOD_CTRL, "Ctrl", 1f, dp(4)))
        symR3.addView(makeCompactModBtn(HidKeyMapper.MOD_ALT, "Alt", 1f, dp(4)))
        symR3.addView(makeCompactModBtn(HidKeyMapper.MOD_WIN, "Win", 1f, dp(4)))
        symR3.addView(dualKeyButton("Home", 0x24, endMarginPx = dp(4), bgColor = darkFnBg, pressedColor = darkFnPressed, mainSp = 11.5f))
        symR3.addView(dualKeyButton("End", 0x23, endMarginPx = dp(4), bgColor = darkFnBg, pressedColor = darkFnPressed, mainSp = 11.5f))
        symR3.addView(dualKeyButton("Caps", 0x14, endMarginPx = dp(4), bgColor = darkFnBg, pressedColor = darkFnPressed, mainSp = 11.5f))
        symR3.addView(
            dualKeyButton(
                primary = "⌫", primaryVk = 0x08, weight = 1.45f, endMarginPx = 0,
                bgColor = if (UiTheme.isGlassActive) COLOR_SURFACE else Color.parseColor("#2A1F14"), pressedColor = Color.parseColor("#3D2D1D"),
                textColor = if (UiTheme.isGlassActive) COLOR_TEXT_PRIMARY else COLOR_AMBER, mainSp = 15f
            )
        )
        symPage.addView(symR3)

        val symR4 = makeRow(5)
        symR4.addView(
            dualKeyButton(
                primary = "ABC", primaryVk = 0, weight = 1.4f, endMarginPx = dp(4),
                bgColor = darkFnBg, pressedColor = darkFnPressed, textColor = COLOR_TEXT_PRIMARY, mainSp = 12.5f
            ) { showPage(abcPage) }
        )
        symR4.addView(dualKeyButton(",", 0xBC, endMarginPx = dp(4), mainSp = 15f))
        symR4.addView(dualKeyButton(".", 0xBE, endMarginPx = dp(4), mainSp = 15f))
        symR4.addView(dualKeyButton("空格", 0x20, weight = 3.2f, endMarginPx = dp(4), textColor = COLOR_TEXT_SECONDARY, mainSp = 13f))
        symR4.addView(
            dualKeyButton(
                primary = "中/英", primaryVk = 0x10, weight = 1.3f, endMarginPx = dp(4),
                bgColor = darkFnBg, pressedColor = darkFnPressed, textColor = COLOR_TEXT_PRIMARY, mainSp = 12f
            ) { onSendKey(0x10, 0) }
        )
        symR4.addView(
            dualKeyButton(
                primary = "换行", primaryVk = 0x0D, weight = 2.1f, endMarginPx = 0,
                bgColor = UiTheme.accentPrimary(), pressedColor = Color.parseColor("#60A5FA"),
                textColor = UiTheme.onAccentText(), mainSp = 13.5f
            )
        )
        symPage.addView(symR4)
        host.addView(symPage)

        return host
    }

    private fun registerModButton(bit: Int, btn: TextView, right: Boolean = false) {
        val vk = ModifierKeys.key(bit, right)
        val aliases = modButtons.getOrPut(vk) { mutableListOf() }
        aliases.add(btn)
        fun transition(pressed: Boolean) {
            val down = modifiers.touch(vk, pressed) ?: return
            onSendKeyState(vk, down)
            updateModButtonsUi(vk)
        }
        btn.setOnClickListener {
            // Accessibility activation has no touch-up; send a single pulse in hold mode.
            if (modifiers.tapToLock) transition(true) else onSendKey(vk, 0)
        }
        btn.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    v.isPressed = true
                    if (modifiers.tapToLock) v.performClick() else {
                        modifierContacts.add(btn)
                        transition(true)
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                    v.isPressed = false
                    if (modifierContacts.remove(btn) && aliases.none { it in modifierContacts }) {
                        transition(false)
                    }
                }
            }
            true
        }
    }

    fun reportTextProgress(sent: Int, total: Int, error: String?): Boolean {
        val observer = reportProgress ?: return false
        observer(sent, total, error)
        return true
    }

    private fun showQuickTextDialog() {
        if (textEntryActive) return
        releaseKeyboardControls()
        val input = EditText(context).apply {
            hint = "输入英文、数字或半角符号"
            minLines = 2
            maxLines = 5
            gravity = Gravity.TOP
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            setPadding(dp(14), dp(12), dp(14), dp(12))
            setTextColor(COLOR_TEXT_PRIMARY)
            setHintTextColor(COLOR_TEXT_SECONDARY)
            background = UiTheme.pillDrawable(UiTheme.buttonFillColor(), dp(14).toFloat())
        }
        val info = TextView(context).apply {
            text = "请先在电脑上选中输入框并切到英文键盘。文字不写入本地文件。"
            setTextColor(COLOR_TEXT_SECONDARY)
            textSize = 12f
            setLineSpacing(dp(3).toFloat(), 1f)
        }
        val bar = android.widget.ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            visibility = GONE
            isIndeterminate = false
        }
        val body = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(dp(20), dp(10), dp(20), 0)
            addView(input, LayoutParams(-1, -2))
            addView(bar, LayoutParams(-1, dp(9)).apply { topMargin = dp(10) })
            addView(info, LayoutParams(-1, -2).apply { topMargin = dp(10) })
        }
        textEntryActive = true
        onToggleGyro(shouldTrackGyroNow)
        val dialog = AlertDialog.Builder(context)
            .setTitle("发送到电脑")
            .setView(ScrollView(context).apply { addView(body) })
            .setPositiveButton("发送", null)
            .setNegativeButton("取消", null)
            .show()
        dialog.window?.setBackgroundDrawable(
            UiTheme.pillDrawable(UiTheme.cardFillColor(), dp(22).toFloat(), UiTheme.hairlineColor()))
        val send = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
        val cancel = dialog.getButton(AlertDialog.BUTTON_NEGATIVE)
        var sending = false
        fun begin(plan: TextPlan) {
            if (sending || !dialog.isShowing || !onSendText(plan.text)) return
            sending = true
            input.isEnabled = false
            send.isEnabled = false
            cancel.text = "停止"
            dialog.setCancelable(false)
            bar.max = plan.keys.size
            bar.progress = 0
            bar.visibility = VISIBLE
            info.text = "正在发送  0 / " + plan.keys.size
            reportProgress = { sent, total, error ->
                bar.progress = sent
                info.text = "蓝牙已接收  " + sent + " / " + total
                if (error != null || sent >= total) {
                    sending = false
                    reportProgress = null
                    if (error == null) {
                        dialog.dismiss()
                        android.widget.Toast.makeText(context, "已提交 " + total + " 个按键", android.widget.Toast.LENGTH_SHORT).show()
                    } else {
                        dialog.setCancelable(true)
                        input.isEnabled = true
                        input.setText(plan.unsent(sent))
                        input.setSelection(input.length())
                        cancel.text = "关闭"
                        send.text = "发送剩余"
                        send.isEnabled = true
                        info.setTextColor(COLOR_AMBER)
                        info.text = error + "。已保留剩余文字。"
                    }
                }
            }
        }
        input.requestFocus()
        input.post { (context.getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager)
            ?.showSoftInput(input, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT) }
        dialog.setOnDismissListener {
            if (sending) onCancelText()
            reportProgress = null
            textEntryActive = false
            onToggleGyro(shouldTrackGyroNow)
        }
        cancel.setOnClickListener { if (sending) onCancelText() else dialog.dismiss() }
        send.setOnClickListener {
            val plan = TextPlan.prepare(input.text.toString())
            if (!plan.valid) {
                info.setTextColor(COLOR_AMBER)
                info.text = when {
                    plan.text.isEmpty() -> "请输入文字"
                    plan.text.length > TextPlan.LIMIT -> "每次最多发送 2000 个字符"
                    else -> "第 " + (plan.invalidAt + 1) + " 个字符不支持，尚未发送。中文请在电脑端使用拼音输入法。"
                }
                if (plan.invalidAt in 0 until input.length()) {
                    input.setSelection(plan.invalidAt, (plan.invalidAt + 1).coerceAtMost(input.length()))
                }
            } else if (plan.containsControl) {
                AlertDialog.Builder(context)
                    .setTitle("文字包含换行或制表符")
                    .setMessage("将模拟 Enter 或 Tab，电脑上的应用可能提交表单或切换输入框。")
                    .setPositiveButton("继续发送") { _, _ -> begin(plan) }
                    .setNegativeButton("返回编辑", null).show()
            } else begin(plan)
        }
    }

    private fun fireKeyboardKey(vk: Int) {
        // The transport combines this with the currently held modifiers; do not consume them.
        onSendKey(vk, 0)
    }

    private val heldUiKeys = mutableSetOf<Int>()

    private fun attachHeldKey(view: View, vk: Int) {
        view.isClickable = true
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    v.isPressed = true
                    heldUiKeys.add(vk)
                    onSendKeyState(vk, true)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                    v.isPressed = false
                    if (heldUiKeys.remove(vk)) onSendKeyState(vk, false)
                    true
                }
                else -> true
            }
        }
    }

    private fun clearAllEnteredText() {
        // A modified Backspace must not unexpectedly become a different select-all chord.
        if (!modifiers.any) onSendKey('A'.code, HidKeyMapper.MOD_CTRL)
        onSendKey(0x08, 0)
    }

    private fun attachBackspaceBehavior(btn: View) {
        var clearTriggered = false
        val clearRunnable = Runnable {
            clearTriggered = true
            btn.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            btn.alpha = 1f
            clearAllEnteredText()
        }
        btn.setOnClickListener(null)
        btn.isClickable = true
        btn.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    clearTriggered = false
                    v.isPressed = true
                    uiHandler.removeCallbacks(clearRunnable)
                    uiHandler.postDelayed(clearRunnable, 1500L)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val inside = event.x >= -dp(12) && event.x <= v.width + dp(12) &&
                        event.y >= -dp(12) && event.y <= v.height + dp(12)
                    if (!inside) {
                        uiHandler.removeCallbacks(clearRunnable)
                        v.isPressed = false
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                    uiHandler.removeCallbacks(clearRunnable)
                    v.isPressed = false
                    if (!clearTriggered) {
                        val inside = event.x >= -dp(12) && event.x <= v.width + dp(12) &&
                            event.y >= -dp(12) && event.y <= v.height + dp(12)
                        if (inside) {
                            fireKeyboardKey(0x08)
                        }
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                    uiHandler.removeCallbacks(clearRunnable)
                    v.isPressed = false
                    true
                }
                else -> false
            }
        }
    }

    private fun updateModButtonsUi(changedKey: Int? = null) {
        modButtons.forEach { (key, list) ->
            if (changedKey != null && key != changedKey) return@forEach
            val active = key in modifiers
            for (btn in list) {
                btn.isSelected = active
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    btn.stateDescription = when {
                        !modifiers.tapToLock -> if (active) "已按下" else "按住生效"
                        active -> "已锁定，再点取消"
                        else -> "点按锁定"
                    }
                }
                btn.background = if (active) {
                    keycap(UiTheme.accentPrimary(), 9)
                } else {
                    keycap(COLOR_SURFACE_VARIANT, 9)
                }
                btn.setTextColor(if (active) UiTheme.onAccentText() else COLOR_TEXT_SECONDARY)
            }
        }
    }

    private fun updateGamepadToolbar() {
        val native = customGamepadView.nativeMode
        val editing = customGamepadView.isEditMode
        gamepadProfileBtn.text = if (native) "标准手柄" else "${customGamepadView.currentProfileName()} ▾"
        gamepadProfileBtn.isEnabled = !native
        gamepadEditBtn.text = if (editing) "完成" else "编辑"
        gamepadEditBtn.background = UiTheme.pressablePillDrawable(
            if (editing) UiTheme.accentPrimary() else UiTheme.buttonFillColor(), dp(12).toFloat()
        )
        gamepadEditBtn.setTextColor(if (editing) UiTheme.onAccentText() else COLOR_TEXT_PRIMARY)
        gamepadFullscreenBtn.text = if (editing) "横屏编辑" else "全屏"
        gamepadReturnBtn.text = if (editing) "完成编辑" else "‹ 返回"
        gamepadReturnBtn.contentDescription = if (editing) "完成横屏编辑" else "返回手柄布局，长按可编辑"
    }

    private fun buildGamepadTab(): View {
        val root = LinearLayout(context).apply {
            orientation = VERTICAL
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }

        fun toolbarButton(label: String, primary: Boolean = false, click: () -> Unit): TextView =
            TextView(context).apply {
                text = label
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                typeface = Typeface.DEFAULT_BOLD
                setAutoSizeTextTypeUniformWithConfiguration(10, 14, 1, TypedValue.COMPLEX_UNIT_SP)
                setPadding(dp(4), 0, dp(4), 0)
                setTextColor(if (primary) UiTheme.onAccentText() else COLOR_TEXT_PRIMARY)
                background = UiTheme.pressablePillDrawable(
                    if (primary) UiTheme.accentPrimary() else UiTheme.buttonFillColor(), dp(12).toFloat()
                )
                setOnClickListener { click() }
            }

        gamepadProfileBtn = toolbarButton("选择布局") { customGamepadView.showProfilePickerDialog() }
        gamepadFullscreenBtn = toolbarButton("全屏", primary = true) { onToggleGamepadFullscreen(true) }
        gamepadReturnBtn = toolbarButton("‹ 返回") {
            if (customGamepadView.isEditMode) customGamepadView.isEditMode = false
            else onToggleGamepadFullscreen(false)
        }.apply {
            visibility = View.GONE
            setOnLongClickListener {
                if (!customGamepadView.isEditMode) customGamepadView.isEditMode = true
                true
            }
        }
        gamepadEditBtn = toolbarButton("编辑") {
            customGamepadView.isEditMode = !customGamepadView.isEditMode
        }.apply {
            contentDescription = "编辑布局，长按直接横屏编辑"
            setOnLongClickListener {
                customGamepadView.isEditMode = true
                onToggleGamepadFullscreen(true)
                true
            }
        }
        fun add(row: LinearLayout, button: TextView, weight: Float = 1f) {
            row.addView(button, LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, weight).apply {
                if (row.childCount > 0) marginStart = dp(6)
            })
        }

        gamepadToolbar = row(dp(42)).apply {
            (layoutParams as LayoutParams).bottomMargin = dp(6)
            add(this, gamepadProfileBtn, 2.1f)
            add(this, gamepadEditBtn)
            add(this, gamepadFullscreenBtn)
        }
        root.addView(gamepadToolbar)

        customGamepadView = CustomizableGamepadView(
            context = context,
            onKeyStateChange = onSendKeyState,
            onGamepadAxis = onGamepadAxis,
            onGamepadButton = onGamepadButton,
            onLeftHoldChanged = onLeftHoldChanged,
            onRightHoldChanged = onRightHoldChanged,
            onMiddleHoldChanged = onMiddleHoldChanged,
            onTouchMove = onMoveDelta,
            onEditModeChanged = { updateGamepadToolbar() },
            onProfileChanged = { updateGamepadToolbar() }
        )
        root.addView(FrameLayout(context).apply {
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            addView(customGamepadView, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            ))
            addView(gamepadReturnBtn, FrameLayout.LayoutParams(dp(72), dp(38), Gravity.TOP or Gravity.CENTER_HORIZONTAL))
        })
        updateGamepadToolbar()
        return root
    }

    // ---------- Tab 5: DIY 自定义宏按键 ----------
    private fun buildMacroTab(): View {
        val root = LinearLayout(context).apply {
            orientation = VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val toolbar = row(dp(44))
        toolbar.addView(actionButton("＋ 新建快捷键", UiTheme.accentPrimary(), UiTheme.onAccentText(), 1.45f, dp(6), 14f) {
            showMacroDialog()
        })
        val manageBtn = actionButton("管理", UiTheme.buttonFillColor(), COLOR_TEXT_PRIMARY, 1f, 0, 14f) {}
        toolbar.addView(manageBtn)
        root.addView(toolbar)
        val status = TextView(context).apply {
            text = "轻点发送快捷键或文本"
            setTextColor(COLOR_TEXT_SECONDARY)
            textSize = 12f
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(32))
        }
        root.addView(status)
        manageBtn.setOnClickListener {
            managingMacros = !managingMacros
            manageBtn.text = if (managingMacros) "完成管理" else "管理"
            status.text = if (managingMacros) "轻点按键进行编辑或删除" else "轻点发送快捷键或文本"
            renderMacros()
        }

        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = false
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        macroGridContainer = LinearLayout(context).apply {
            orientation = VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        scroll.addView(macroGridContainer)
        root.addView(scroll)
        return root
    }

    private fun renderMacros() {
        if (!this::macroGridContainer.isInitialized) return
        macroGridContainer.removeAllViews()
        if (currentMacros.isEmpty()) {
            macroGridContainer.addView(TextView(context).apply {
                text = "还没有快捷键"
                textSize = 14f
                gravity = Gravity.CENTER
                setTextColor(COLOR_TEXT_SECONDARY)
                layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(80))
            })
        }
        var i = 0
        while (i < currentMacros.size) {
            val rowLayout = row(dp(54))
            (rowLayout.layoutParams as LayoutParams).bottomMargin = dp(8)
            val m1 = currentMacros[i]
            rowLayout.addView(macroTile(m1, if (i + 1 < currentMacros.size) dp(8) else 0))
            if (i + 1 < currentMacros.size) {
                rowLayout.addView(macroTile(currentMacros[i + 1], 0))
            } else {
                rowLayout.addView(emptyWeight(1f))
            }
            macroGridContainer.addView(rowLayout)
            i += 2
        }
    }

    private fun macroTile(macro: CustomMacro, endMarginPx: Int): TextView = TextView(context).apply {
        text = if (managingMacros) "编辑 · ${macro.name}" else macro.name
        setTextColor(COLOR_TEXT_PRIMARY)
        textSize = 13f
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        background = pillDrawable(COLOR_SURFACE_VARIANT, dp(14))
        setPadding(dp(8), dp(4), dp(8), dp(4))
        layoutParams = LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
            marginEnd = endMarginPx
        }
        setOnClickListener {
            if (managingMacros) {
                showMacroDialog(macro)
            } else if (macro.isText) {
                onSendText(macro.text)
            } else {
                onSendKey(macro.vkCode, macro.modifierMask)
            }
        }
        setOnLongClickListener {
            showMacroDialog(macro)
            true
        }
    }

    private fun showMacroDialog(existing: CustomMacro? = null) {
        val box = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(dp(18), dp(10), dp(18), dp(6))
        }
        val nameEdit = EditText(context).apply {
            hint = "按钮名称（如截图或常用语）"
            setText(existing?.name.orEmpty())
            maxLines = 1
        }
        box.addView(nameEdit)

        val radioGroup = RadioGroup(context).apply { orientation = HORIZONTAL }
        val rbCombo = RadioButton(context).apply { id = View.generateViewId(); text = "组合快捷键" }
        val rbText = RadioButton(context).apply { id = View.generateViewId(); text = "快捷文本" }
        radioGroup.addView(rbCombo)
        radioGroup.addView(rbText)
        radioGroup.check(if (existing?.isText == true) rbText.id else rbCombo.id)
        box.addView(radioGroup)

        val comboPanel = LinearLayout(context).apply { orientation = VERTICAL }
        val modCheckRow = LinearLayout(context).apply { orientation = HORIZONTAL }
        val cbCtrl = CheckBox(context).apply {
            text = "Ctrl"
            isChecked = ((existing?.modifierMask ?: 0) and HidKeyMapper.MOD_CTRL) != 0
        }
        val cbAlt = CheckBox(context).apply {
            text = "Alt"
            isChecked = ((existing?.modifierMask ?: 0) and HidKeyMapper.MOD_ALT) != 0
        }
        val cbShift = CheckBox(context).apply {
            text = "Shift"
            isChecked = ((existing?.modifierMask ?: 0) and HidKeyMapper.MOD_SHIFT) != 0
        }
        val cbWin = CheckBox(context).apply {
            text = "Win"
            isChecked = ((existing?.modifierMask ?: 0) and HidKeyMapper.MOD_WIN) != 0
        }
        modCheckRow.addView(cbCtrl)
        modCheckRow.addView(cbAlt)
        modCheckRow.addView(cbShift)
        modCheckRow.addView(cbWin)
        comboPanel.addView(modCheckRow)

        val keyChoices = (('A'..'Z') + ('0'..'9')).map { it.toString() to it.code }.toMutableList()
        keyChoices += listOf("Enter" to 0x0D, "Esc" to 0x1B, "Tab" to 0x09, "Space" to 0x20,
            "Delete" to 0x2E, "PrtSc" to 0x2C)
        keyChoices += (1..12).map { "F$it" to 0x6F + it }
        val previousVk = existing?.vkCode ?: 0
        if (previousVk != 0 && keyChoices.none { it.second == previousVk }) keyChoices += "按键 $previousVk" to previousVk
        val spinner = Spinner(context).apply {
            adapter = ArrayAdapter(
                context,
                android.R.layout.simple_spinner_dropdown_item,
                keyChoices.map { it.first }
            )
            setSelection(keyChoices.indexOfFirst { it.second == previousVk }.coerceAtLeast(0))
        }
        comboPanel.addView(spinner)
        box.addView(comboPanel)

        val textEdit = EditText(context).apply {
            hint = "英文、数字或半角符号"
            setText(existing?.text.orEmpty())
            visibility = if (rbText.isChecked) View.VISIBLE else View.GONE
        }
        box.addView(textEdit)
        comboPanel.visibility = if (rbCombo.isChecked) View.VISIBLE else View.GONE

        radioGroup.setOnCheckedChangeListener { _, checkedId ->
            val isCombo = checkedId == rbCombo.id
            comboPanel.visibility = if (isCombo) View.VISIBLE else View.GONE
            textEdit.visibility = if (isCombo) View.GONE else View.VISIBLE
        }

        val dialog = AlertDialog.Builder(context)
            .setTitle(if (existing == null) "新建快捷键" else "编辑快捷键")
            .setView(box)
            .setPositiveButton("保存", null)
            .setNeutralButton(if (existing == null) null else "删除") { _, _ ->
                if (existing != null) {
                    AlertDialog.Builder(context)
                        .setTitle("删除「${existing.name}」？")
                        .setPositiveButton("删除") { _, _ -> onDeleteMacro(existing.id) }
                        .setNegativeButton("取消", null)
                        .show()
                }
            }
            .setNegativeButton("取消", null)
            .show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val id = existing?.id ?: java.util.UUID.randomUUID().toString()
            val name = nameEdit.text.toString().trim()
            val macro = if (rbText.isChecked) {
                val value = textEdit.text.toString()
                if (value.isBlank()) {
                    textEdit.error = "请输入要发送的文字"
                    return@setOnClickListener
                }
                CustomMacro(id, name.ifEmpty { value.take(8) }, isText = true, text = value)
            } else {
                var modifiers = 0
                if (cbCtrl.isChecked) modifiers = modifiers or HidKeyMapper.MOD_CTRL
                if (cbAlt.isChecked) modifiers = modifiers or HidKeyMapper.MOD_ALT
                if (cbShift.isChecked) modifiers = modifiers or HidKeyMapper.MOD_SHIFT
                if (cbWin.isChecked) modifiers = modifiers or HidKeyMapper.MOD_WIN
                val picked = keyChoices[spinner.selectedItemPosition]
                CustomMacro(id, name.ifEmpty { picked.first }, isText = false, vkCode = picked.second, modifierMask = modifiers)
            }
            onSaveMacro(macro)
            dialog.dismiss()
        }
    }

    private fun sectionCard(title: String): LinearLayout = LinearLayout(context).apply {
        orientation = VERTICAL
        background = pillDrawable(COLOR_SURFACE, dp(16))
        setPadding(dp(11), dp(10), dp(11), dp(10))
        layoutParams = LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(10) }

        addView(TextView(context).apply {
            text = title
            setTextColor(COLOR_TEXT_SECONDARY)
            textSize = 11.5f
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        })
    }

    private fun row(heightPx: Int, topMargin: Int = 0): LinearLayout = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, heightPx).apply {
            this.topMargin = topMargin
        }
    }

    private fun emptyWeight(weight: Float): View = View(context).apply {
        layoutParams = LayoutParams(0, 1, weight)
    }

    private fun actionButton(
        label: String,
        bgColor: Int,
        textColor: Int,
        weight: Float,
        endMarginPx: Int,
        fontSizeSp: Float = 12f,
        radiusDp: Int = 13,
        onClick: () -> Unit
    ): TextView = TextView(context).apply {
        text = label
        setTextColor(textColor)
        textSize = fontSizeSp
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        background = UiTheme.pressablePillDrawable(bgColor, dp(radiusDp).toFloat())
        layoutParams = LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, weight).apply {
            marginEnd = endMarginPx
        }
        setOnClickListener { onClick() }
    }

    private fun pillDrawable(color: Int, radiusPx: Int): Drawable =
        UiTheme.pillDrawable(color, radiusPx.toFloat())

    private fun borderedRectDrawable(bgColor: Int, strokeColor: Int, radiusPx: Int): Drawable =
        UiTheme.pillDrawable(bgColor, radiusPx.toFloat(), strokeColor, dp(1).toFloat())

    private fun circleDrawable(color: Int): Drawable =
        UiTheme.circleDrawable(color)

    private inner class ExpandIconButton(context: Context) : View(context) {
        var expanded: Boolean = false
            set(value) {
                if (field != value) {
                    field = value
                    invalidate()
                }
            }

        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            strokeWidth = 1.9f * density
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width * 0.5f
            val cy = height * 0.5f
            val half = 6.5f * density
            val arm = 4.2f * density
            strokePaint.color = if (expanded) Color.parseColor("#001E2B") else Color.parseColor("#E2E8F0")

            val l = cx - half
            val r = cx + half
            val t = cy - half
            val b = cy + half

            if (!expanded) {
                // 向外四角（全屏扩展）
                canvas.drawLine(l, t, l + arm, t, strokePaint)
                canvas.drawLine(l, t, l, t + arm, strokePaint)

                canvas.drawLine(r, t, r - arm, t, strokePaint)
                canvas.drawLine(r, t, r, t + arm, strokePaint)

                canvas.drawLine(l, b, l + arm, b, strokePaint)
                canvas.drawLine(l, b, l, b - arm, strokePaint)

                canvas.drawLine(r, b, r - arm, b, strokePaint)
                canvas.drawLine(r, b, r, b - arm, strokePaint)
            } else {
                // 向内四角（还原收缩）
                val m = 2.0f * density
                canvas.drawLine(cx - m, cy - m, cx - m - arm, cy - m, strokePaint)
                canvas.drawLine(cx - m, cy - m, cx - m, cy - m - arm, strokePaint)

                canvas.drawLine(cx + m, cy - m, cx + m + arm, cy - m, strokePaint)
                canvas.drawLine(cx + m, cy - m, cx + m, cy - m - arm, strokePaint)

                canvas.drawLine(cx - m, cy + m, cx - m - arm, cy + m, strokePaint)
                canvas.drawLine(cx - m, cy + m, cx - m, cy + m + arm, strokePaint)

                canvas.drawLine(cx + m, cy + m, cx + m + arm, cy + m, strokePaint)
                canvas.drawLine(cx + m, cy + m, cx + m, cy + m + arm, strokePaint)
            }
        }
    }

    private fun circleStrokeDrawable(bgColor: Int, strokeColor: Int): Drawable =
        UiTheme.circleDrawable(bgColor, strokeColor, dp(1).toFloat())

    companion object {
        private val COLOR_BG = Color.BLACK
        private val COLOR_SURFACE = Color.parseColor("#131720")
        private val COLOR_SURFACE_VARIANT = Color.parseColor("#1E2433")
        private val COLOR_CYAN = Color.parseColor("#38BDF8")
        private val COLOR_GREEN = Color.parseColor("#34D399")
        private val COLOR_AMBER = Color.parseColor("#F59E0B")
        private val COLOR_TEXT_PRIMARY = Color.parseColor("#F8FAFC")
        private val COLOR_TEXT_SECONDARY = Color.parseColor("#94A3B8")
    }
}
