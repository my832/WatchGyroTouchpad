package com.watch.gyrotouchpad.ui

import android.app.AlertDialog
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewConfiguration
import android.util.TypedValue
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.watch.gyrotouchpad.model.GamepadControlItem
import com.watch.gyrotouchpad.model.GamepadControlKind
import com.watch.gyrotouchpad.model.GamepadControlShape
import com.watch.gyrotouchpad.model.GamepadGamePresets
import com.watch.gyrotouchpad.model.GamepadLayoutRepository
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * 可视化自由自定义手柄画布：
 * - 正常游戏模式：支持多指同时按下、摇杆、左右键与手柄 HID 状态实时上报
 * - 编辑模式 (isEditMode=true)：
 *   - 拖拽任意按键或摇杆实时调整屏幕位置 (xRatio, yRatio)
 *   - 点选底部悬浮工具栏 +/- 快速缩放 (60%~180%)
 *   - 按键设置引导先选功能和外观，再回画布放置
 *   - 支持一键恢复默认布局，所有改动自动持久化
 */
class CustomizableGamepadView(
    context: Context,
    private val onKeyStateChange: (vkCode: Int, down: Boolean) -> Unit,
    private val onGamepadAxis: (axisX: Int, axisY: Int) -> Unit,
    private val onGamepadButton: (gamepadBit: Int, down: Boolean) -> Unit,
    private val onLeftHoldChanged: (Boolean) -> Unit,
    private val onRightHoldChanged: (Boolean) -> Unit,
    private val onMiddleHoldChanged: (Boolean) -> Unit,
    private val onTouchMove: (Int, Int) -> Unit,
    private val onEditModeChanged: (Boolean) -> Unit = {},
    private val onProfileChanged: (String) -> Unit = {}
) : FrameLayout(context) {

    private val density = resources.displayMetrics.density
    private fun dp(v: Float): Int = (v * density).roundToInt()

    private val repo = GamepadLayoutRepository(context)
    private var activeProfileIdx: Int = repo.activeProfileIndex()
    private var presetPositions = GamepadControlItem.profileDefaults(activeProfileIdx).associateBy { it.id }
    val nativeMode: Boolean get() = activeProfileIdx == GamepadControlItem.NATIVE_PROFILE
    val usesWasdPreset: Boolean get() = GamepadGamePresets.usesWasd(activeProfileIdx)
    val hasJoystick: Boolean get() = joystickView != null
    private val heldKeys = mutableMapOf<Int, Int>()
    private val heldPadButtons = mutableMapOf<Int, Int>()
    private val heldMouseButtons = mutableMapOf<Int, Int>()
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(36, 151, 190, 240)
        strokeWidth = resources.displayMetrics.density
    }
    private val fieldRect = RectF()
    private var controls: MutableList<GamepadControlItem> = repo.load(activeProfileIdx).toMutableList()
    private val controlViews = mutableMapOf<String, View>()

    private var joystickView: VirtualJoystickView? = null
    private var joystickDragOverlay: View? = null
    private var joystickEditTag: TextView? = null

    private var selectedId: String? = null
    private val activePressedIds = mutableSetOf<String>()

    // 编辑模式底部悬浮微调栏
    private val editDock: LinearLayout
    private val selectionRow: LinearLayout
    private val dockSelectedLabel: TextView
    private val dockScaleLabel: TextView
    private val dockRenameBtn: TextView
    private val editActions: LinearLayout
    private val placementActions: LinearLayout
    private data class Placement(val controlId: String, val originals: List<GamepadControlItem>, val previousSelection: String?)
    private var placement: Placement? = null

    private var lastEditTapId: String? = null
    private var lastEditTapMs = 0L

    var touchSensitivity = 1.4f
    private val movementPad = object : View(context) {
        private val slop = ViewConfiguration.get(context).scaledTouchSlop
        private var pointerId = -1
        private var lastX = 0f
        private var lastY = 0f
        private var sliding = false

        fun reset() {
            pointerId = -1
            sliding = false
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    pointerId = event.getPointerId(0)
                    lastX = event.x
                    lastY = event.y
                    sliding = false
                    requestUnbufferedDispatch(event)
                }
                MotionEvent.ACTION_MOVE -> {
                    val index = event.findPointerIndex(pointerId)
                    if (index < 0) return true
                    val x = event.getX(index)
                    val y = event.getY(index)
                    if (!sliding && hypot(x - lastX, y - lastY) < slop) return true
                    sliding = true
                    val gain = touchSensitivity
                    val dx = ((x - lastX) * gain).toInt()
                    val dy = ((y - lastY) * gain).toInt()
                    if (dx != 0 || dy != 0) {
                        lastX += dx / gain
                        lastY += dy / gain
                        onTouchMove(dx, dy)
                    }
                }
                MotionEvent.ACTION_POINTER_UP ->
                    if (event.getPointerId(event.actionIndex) == pointerId) reset()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> reset()
            }
            return true
        }
    }.apply {
        visibility = View.GONE
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private var fullscreenMovementEnabled = false

    fun setFullscreenMovementEnabled(enabled: Boolean) {
        if (fullscreenMovementEnabled == enabled) return
        fullscreenMovementEnabled = enabled
        updateMovementPad()
    }

    private fun updateMovementPad() {
        movementPad.reset()
        movementPad.visibility = if (fullscreenMovementEnabled && !isEditMode) View.VISIBLE else View.GONE
    }

    var useArrowKeys: Boolean = repo.useArrowKeys()
        set(value) {
            if (field == value) return
            joystickView?.useArrowKeys = value && !usesWasdPreset
            field = value
            repo.setUseArrowKeys(value)
        }

    var isEditMode: Boolean = false
        set(value) {
            if (field == value) return
            if (!value) finishPlacement(save = false)
            field = value
            updateMovementPad()
            if (value) {
                releaseAllControls()
                selectedId = selectedId ?: controls.firstOrNull()?.id
            } else {
                repo.save(controls, activeProfileIdx)
            }
            joystickView?.interactionEnabled = !value
            joystickDragOverlay?.visibility = if (value) View.VISIBLE else View.GONE
            joystickEditTag?.visibility = if (value || usesWasdPreset) View.VISIBLE else View.GONE
            editDock.visibility = if (value) View.VISIBLE else View.GONE
            requestLayout()
            updateCanvasStyle()
            refreshAllControlAppearances()
            updateEditDockUi()
            onEditModeChanged(value)
        }

    init {
        clipChildren = true
        clipToPadding = true
        setMotionEventSplittingEnabled(true)
        updateCanvasStyle()

        setWillNotDraw(false)
        editDock = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = UiTheme.pillDrawable(UiTheme.cardFillColor(), dp(14f).toFloat())
            setPadding(dp(8f), dp(5f), dp(8f), dp(6f))
            visibility = View.GONE
            layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM)
                .apply { setMargins(dp(6f), 0, dp(6f), dp(6f)) }
        }
        fun toolRow() = LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40f))
        }
        selectionRow = toolRow()
        dockSelectedLabel = TextView(context).apply {
            setTextColor(Color.rgb(186, 220, 255))
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        selectionRow.addView(dockSelectedLabel)
        selectionRow.addView(dockChip("−", contentLabel = "缩小选中按键", weighted = false) { stepSelectedScale(-0.1f) })
        dockScaleLabel = TextView(context).apply {
            setTextColor(Color.rgb(224, 237, 251))
            textSize = 11.5f
            gravity = Gravity.CENTER
            contentDescription = "选择尺寸预设"
            setOnClickListener {
                if (findControl(selectedId) == null) return@setOnClickListener
                AlertDialog.Builder(context).setTitle("按键大小")
                    .setItems(arrayOf("小 · 80%", "中 · 100%", "大 · 130%")) { _, index ->
                        setSelectedScale(listOf(0.8f, 1f, 1.3f)[index])
                    }
                    .setNegativeButton("取消", null).show()
            }
            layoutParams = LinearLayout.LayoutParams(dp(55f), ViewGroup.LayoutParams.MATCH_PARENT)
        }
        selectionRow.addView(dockScaleLabel)
        selectionRow.addView(dockChip("+", contentLabel = "放大选中按键", weighted = false) { stepSelectedScale(0.1f) })
        editDock.addView(selectionRow)

        editActions = toolRow().apply {
            (layoutParams as LinearLayout.LayoutParams).topMargin = dp(5f)
        }
        dockRenameBtn = dockChip("按键设置") {
            findControl(selectedId)?.let(::showControlConfigDialog)
        }
        editActions.addView(dockRenameBtn)
        editActions.addView(dockChip("添加按键") { showControlConfigDialog(null) })
        editActions.addView(dockChip("复制") { duplicateSelectedControl() })
        editActions.addView(dockChip("恢复默认") { confirmReset() })
        editDock.addView(editActions)
        placementActions = toolRow().apply {
            (layoutParams as LinearLayout.LayoutParams).topMargin = dp(5f)
            visibility = View.GONE
            addView(dockChip("取消放置") { finishPlacement(save = false) })
            addView(dockChip("保存按键", primary = true) { finishPlacement(save = true) })
        }
        editDock.addView(placementActions)

        rebuildControlViews()
        updateEditDockUi()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        val compact = width > height && width >= dp(540f)
        val orientation = if (compact) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        if (editDock.orientation != orientation) {
            editDock.orientation = orientation
            listOf(selectionRow, editActions, placementActions).forEachIndexed { index, row ->
                row.layoutParams = LinearLayout.LayoutParams(
                    if (compact) 0 else ViewGroup.LayoutParams.MATCH_PARENT,
                    dp(40f),
                    if (!compact) 0f else if (index == 0) 0.9f else 1.1f
                ).apply {
                    if (index != 0) {
                        topMargin = if (compact) 0 else dp(5f)
                        marginStart = if (compact) dp(8f) else 0
                    }
                }
            }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        val cw = right - left
        val ch = playableHeight(bottom - top)
        if (cw <= 0 || ch <= 0) return
        for (item in controls) {
            val view = controlViews[item.id] ?: continue
            layoutControlChild(view, item, cw, ch, forceMeasure = false)
        }
    }

    private fun playableHeight(height: Int = this.height): Int {
        return if (isEditMode) (height - editDock.measuredHeight - dp(12f)).coerceAtLeast(1) else height
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!isEditMode) return
        val spacing = dp(24f).coerceAtLeast(1)
        fieldRect.set(dp(6f).toFloat(), dp(6f).toFloat(), width - dp(6f).toFloat(), playableHeight().toFloat())
        var x = spacing
        while (x < fieldRect.right) {
            canvas.drawLine(x.toFloat(), fieldRect.top, x.toFloat(), fieldRect.bottom, gridPaint)
            x += spacing
        }
        var y = spacing
        while (y < fieldRect.bottom) {
            canvas.drawLine(fieldRect.left, y.toFloat(), fieldRect.right, y.toFloat(), gridPaint)
            y += spacing
        }
    }

    override fun onDetachedFromWindow() {
        releaseAllControls()
        super.onDetachedFromWindow()
    }

    fun releaseAllControls() {
        movementPad.reset()
        joystickView?.resetInput()
        activePressedIds.toList().forEach { id ->
            findControl(id)?.let { dispatchControl(it, down = false) }
        }
        activePressedIds.clear()
        refreshAllControlAppearances()
    }

    private fun dispatchCounted(
        counts: MutableMap<Int, Int>,
        code: Int,
        down: Boolean,
        emit: (Int, Boolean) -> Unit
    ) {
        if (code == 0) return
        val before = counts[code] ?: 0
        val after = (before + if (down) 1 else -1).coerceAtLeast(0)
        if (after == 0) counts.remove(code) else counts[code] = after
        if ((before == 0) != (after == 0)) emit(code, down)
    }

    private fun sendHeldKey(code: Int, down: Boolean) {
        if (!nativeMode) dispatchCounted(heldKeys, code, down, onKeyStateChange)
    }

    private fun dispatchControl(item: GamepadControlItem, down: Boolean) {
        if (nativeMode) {
            if (item.kind == GamepadControlKind.KEY_BUTTON) {
                dispatchCounted(heldPadButtons, item.gamepadBit, down, onGamepadButton)
            }
            return
        }
        when (item.kind) {
            GamepadControlKind.KEY_BUTTON -> sendHeldKey(item.vkCode, down)
            GamepadControlKind.MOUSE_LEFT -> dispatchCounted(heldMouseButtons, 1, down) { _, held -> onLeftHoldChanged(held) }
            GamepadControlKind.MOUSE_RIGHT -> dispatchCounted(heldMouseButtons, 2, down) { _, held -> onRightHoldChanged(held) }
            GamepadControlKind.MOUSE_MIDDLE -> dispatchCounted(heldMouseButtons, 4, down) { _, held -> onMiddleHoldChanged(held) }
            GamepadControlKind.JOYSTICK -> Unit
        }
    }

    fun currentProfileName(): String = if (nativeMode) "标准手柄" else repo.profileName(activeProfileIdx)

    fun setNativeMode(enabled: Boolean) {
        if (nativeMode == enabled) return
        loadProfile(if (enabled) GamepadControlItem.NATIVE_PROFILE else repo.activeProfileIndex())
    }

    private fun loadProfile(target: Int) {
        if (target == activeProfileIdx) return
        finishPlacement(save = false)
        releaseAllControls()
        if (target != GamepadControlItem.NATIVE_PROFILE) repo.setActiveProfileIndex(target)
        activeProfileIdx = target
        presetPositions = GamepadControlItem.profileDefaults(target).associateBy { it.id }
        controls = repo.load(activeProfileIdx).toMutableList()
        selectedId = controls.firstOrNull()?.id
        rebuildControlViews()
        requestLayout()
        updateEditDockUi()
        onProfileChanged(currentProfileName())
    }

    fun showProfilePickerDialog() {
        if (nativeMode) return
        releaseAllControls()
        GamepadPresetPicker(
            context = context,
            activeId = activeProfileIdx,
            nameOf = repo::profileName,
            onSelect = { profileId ->
                if (isEditMode) isEditMode = false
                loadProfile(profileId)
            },
            onToggleMovement = if (hasJoystick && !usesWasdPreset) ({ useArrowKeys = !useArrowKeys }) else null,
            alternateMovement = useArrowKeys
        ).show()
    }

    private fun confirmReset() {
        AlertDialog.Builder(context)
            .setTitle("恢复「${currentProfileName()}」？")
            .setMessage("此布局的按键、映射、位置和大小都将恢复到默认值。")
            .setPositiveButton("恢复") { _, _ ->
                releaseAllControls()
                controls = repo.reset(activeProfileIdx).toMutableList()
                selectedId = controls.firstOrNull()?.id
                rebuildControlViews()
                requestLayout()
                updateEditDockUi()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun duplicateSelectedControl() {
        val target = findControl(selectedId) ?: return
        if (target.kind == GamepadControlKind.JOYSTICK) {
            showControlConfigDialog(null)
            return
        }
        val copyItem = target.copy(
            id = "custom_${System.currentTimeMillis()}",
            xRatio = (target.xRatio + 0.08f).coerceIn(0.08f, 0.92f),
            yRatio = (target.yRatio + 0.08f).coerceIn(0.08f, 0.88f)
        )
        controls.add(copyItem)
        val newView = createControlView(copyItem)
        controlViews[copyItem.id] = newView
        addView(newView)
        editDock.bringToFront()
        selectedId = copyItem.id
        positionSingleControl(newView, copyItem)
        refreshAllControlAppearances()
        updateEditDockUi()
        repo.save(controls, activeProfileIdx)
    }

    private fun updateCanvasStyle() {
        background = borderedDrawable(
            Color.argb(190, 14, 25, 42),
            if (isEditMode) UiTheme.accentText() else Color.rgb(55, 77, 109),
            dp(20f), strokePx = dp(if (isEditMode) 1.4f else 1.0f)
        )
    }

    private fun rebuildControlViews() {
        removeAllViews()
        addView(movementPad, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        controlViews.clear()
        joystickView = null
        joystickDragOverlay = null
        joystickEditTag = null

        for (item in controls) {
            val view = createControlView(item)
            controlViews[item.id] = view
            addView(view)
        }
        addView(editDock)
        editDock.bringToFront()
    }

    private fun createControlView(item: GamepadControlItem): View {
        val initW = dp(item.baseWidthDp * item.scale)
        val initH = dp(item.baseHeightDp * item.scale)
        if (item.kind == GamepadControlKind.JOYSTICK) {
            val container = FrameLayout(context).apply {
                layoutParams = LayoutParams(initW, initH, Gravity.TOP or Gravity.START)
            }
            val stick = VirtualJoystickView(
                context = context,
                onKeyStateChange = ::sendHeldKey,
                onAxisChange = { x, y -> if (nativeMode) onGamepadAxis(x, y) }
            ).apply {
                useArrowKeys = this@CustomizableGamepadView.useArrowKeys && !usesWasdPreset
                interactionEnabled = !this@CustomizableGamepadView.isEditMode
                layoutParams = LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            }
            val tag = TextView(context).apply {
                text = item.label.replace("\n", " ")
                setTextColor(Color.parseColor("#38BDF8"))
                textSize = 10f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                background = borderedDrawable(Color.argb(190, 13, 19, 31), Color.parseColor("#38BDF8"), dp(8f))
                setPadding(dp(6f), dp(2f), dp(6f), dp(2f))
                visibility = if (isEditMode || usesWasdPreset) View.VISIBLE else View.GONE
                layoutParams = LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.TOP or Gravity.CENTER_HORIZONTAL
                ).apply { topMargin = dp(4f) }
            }
            val overlay = View(context).apply {
                visibility = if (isEditMode) View.VISIBLE else View.GONE
                layoutParams = LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            }
            attachControlTouchHandler(overlay, item.id)
            container.addView(stick)
            container.addView(tag)
            container.addView(overlay)
            joystickView = stick
            joystickEditTag = tag
            joystickDragOverlay = overlay
            applyControlVisual(container, item, pressed = false)
            return container
        }

        val btn = TextView(context).apply {
            text = item.label
            contentDescription = item.label.replace("\n", " ")
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 2
            includeFontPadding = false
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(3f), dp(2f), dp(3f), dp(2f))
            layoutParams = LayoutParams(initW, initH, Gravity.TOP or Gravity.START)
        }
        attachControlTouchHandler(btn, item.id)
        applyControlVisual(btn, item, pressed = false)
        return btn
    }

    private fun attachControlTouchHandler(target: View, controlId: String) {
        var dragStartRawX = 0f
        var dragStartRawY = 0f
        var startCenterX = 0f
        var startCenterY = 0f
        var movedInEdit = false

        target.setOnTouchListener { v, event ->
            val item = findControl(controlId) ?: return@setOnTouchListener false
            if (isEditMode) {
                if (placement?.let { it.controlId != controlId } == true) {
                    return@setOnTouchListener true
                }
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        v.parent?.requestDisallowInterceptTouchEvent(true)
                        dragStartRawX = event.rawX
                        dragStartRawY = event.rawY
                        movedInEdit = false
                        val hostView = controlViews[controlId] ?: v
                        startCenterX = hostView.x + hostView.width * 0.5f
                        startCenterY = hostView.y + hostView.height * 0.5f
                        selectedId = controlId
                        hostView.bringToFront()
                        editDock.bringToFront()
                        refreshAllControlAppearances()
                        updateEditDockUi()
                        return@setOnTouchListener true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = event.rawX - dragStartRawX
                        val dy = event.rawY - dragStartRawY
                        if (!movedInEdit && hypot(dx, dy) >= dp(6f)) {
                            movedInEdit = true
                        }
                        if (movedInEdit && width > 0 && height > 0) {
                            val hostView = controlViews[controlId] ?: v
                            moveControlTo(item, hostView, startCenterX + dx, startCenterY + dy)
                        }
                        return@setOnTouchListener true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        v.parent?.requestDisallowInterceptTouchEvent(false)
                        if (movedInEdit && placement == null) {
                            repo.save(controls, activeProfileIdx)
                        } else if (!movedInEdit && placement == null && event.actionMasked == MotionEvent.ACTION_UP) {
                            val now = System.currentTimeMillis()
                            if (lastEditTapId == controlId && (now - lastEditTapMs) <= 340L) {
                                lastEditTapMs = 0L
                                showControlConfigDialog(item)
                            } else {
                                lastEditTapId = controlId
                                lastEditTapMs = now
                            }
                        }
                        return@setOnTouchListener true
                    }
                }
                return@setOnTouchListener false
            }

            // 正常游戏按压模式
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    if (activePressedIds.add(controlId)) {
                        applyControlVisual(v, item, pressed = true)
                        dispatchControl(item, down = true)
                    }
                    return@setOnTouchListener true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                    if (activePressedIds.remove(controlId)) {
                        applyControlVisual(v, item, pressed = false)
                        dispatchControl(item, down = false)
                    }
                    return@setOnTouchListener true
                }
            }
            false
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val active = placement ?: return super.onTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_UP && event.y < playableHeight()) {
            val control = findControl(active.controlId) ?: return true
            val view = controlViews[control.id] ?: return true
            moveControlTo(control, view, event.x, event.y)
            performClick()
        }
        return true
    }

    override fun performClick(): Boolean = super.performClick()

    private fun moveControlTo(item: GamepadControlItem, view: View, x: Float, y: Float) {
        if (width <= 0 || height <= 0) return
        val availableHeight = playableHeight()
        val halfWidth = view.width * 0.5f
        val halfHeight = view.height * 0.5f
        val edge = dp(4f)
        val minX = halfWidth + edge
        val minY = halfHeight + edge
        val maxX = (width - minX).coerceAtLeast(minX)
        val maxY = (availableHeight - minY).coerceAtLeast(minY)
        val updated = item.copy(
            xRatio = (x.coerceIn(minX, maxX) / width).coerceIn(0.04f, 0.96f),
            yRatio = (y.coerceIn(minY, maxY) / availableHeight).coerceIn(0.05f, 0.95f)
        )
        replaceControl(updated)
        layoutControlChild(view, updated, width, availableHeight, forceMeasure = false)
    }

    private fun layoutControlChild(
        view: View,
        item: GamepadControlItem,
        cw: Int,
        ch: Int,
        forceMeasure: Boolean
    ) {
        val maxW = if (item.kind == GamepadControlKind.JOYSTICK && cw < ch) {
            (cw * 0.37f).roundToInt().coerceAtLeast(dp(48f))
        } else {
            (cw - dp(8f)).coerceAtLeast(dp(24f))
        }
        val maxH = (ch - dp(8f)).coerceAtLeast(dp(24f))
        val viewportScale = if (usesWasdPreset) {
            minOf(cw / dp(430f).toFloat(), ch / dp(316f).toFloat(), 1f)
        } else 1f
        val desiredW = dp(item.baseWidthDp * item.scale * viewportScale).coerceIn(dp(24f), maxW)
        val desiredH = dp(item.baseHeightDp * item.scale * viewportScale).coerceIn(dp(24f), maxH)
        val diameter = minOf(desiredW, desiredH)
        val wPx = if (item.shape == GamepadControlShape.CIRCLE) diameter else desiredW
        val hPx = if (item.shape == GamepadControlShape.CIRCLE) diameter else desiredH
        val pad = dp(4f)
        val maxLeft = (cw - wPx - pad).coerceAtLeast(pad)
        val maxTop = (ch - hPx - pad).coerceAtLeast(pad)
        val centerX = presetButtonCenterX(item, cw)
        val l = (centerX - wPx * 0.5f).roundToInt().coerceIn(pad, maxLeft)
        val t = (item.yRatio * ch - hPx * 0.5f).roundToInt().coerceIn(pad, maxTop)

        if (forceMeasure || view.measuredWidth != wPx || view.measuredHeight != hPx) {
            view.measure(
                MeasureSpec.makeMeasureSpec(wPx, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(hPx, MeasureSpec.EXACTLY)
            )
        }
        view.layout(l, t, l + wPx, t + hPx)
    }

    private fun presetButtonCenterX(item: GamepadControlItem, canvasWidth: Int): Float {
        val standardAction = item.id.startsWith("btn_") ||
            (item.id.startsWith("native_") && item.kind == GamepadControlKind.KEY_BUTTON)
        val preset = presetPositions[item.id]
        // Only group unpositioned preset buttons. Custom positions keep their saved proportions.
        if (standardAction && preset != null && item.xRatio == preset.xRatio && item.yRatio == preset.yRatio) {
            val anchor = 0.76f
            return anchor * canvasWidth + (item.xRatio - anchor) * minOf(canvasWidth, dp(500f))
        }
        return item.xRatio * canvasWidth
    }

    private fun positionSingleControl(view: View, item: GamepadControlItem) {
        applyControlVisual(view, item, pressed = activePressedIds.contains(item.id))
        if (width > 0 && height > 0) {
            layoutControlChild(view, item, width, playableHeight(), forceMeasure = true)
        }
    }

    private fun applyControlVisual(view: View, item: GamepadControlItem, pressed: Boolean) {
        val bgColor = parseColorSafe(item.bgColorHex, Color.parseColor("#1E2433"))
        val accentColor = parseColorSafe(item.accentColorHex, Color.parseColor("#38BDF8"))
        val isSelected = isEditMode && selectedId == item.id
        view.alpha = if (placement?.let { it.controlId != item.id } == true) 0.4f else 1f

        if (item.kind == GamepadControlKind.JOYSTICK) {
            joystickEditTag?.text = item.label.replace("\n", " ")
            view.background = when {
                isSelected -> borderedDrawable(Color.TRANSPARENT, Color.parseColor("#38BDF8"), dp(999f), strokePx = dp(2.2f))
                isEditMode -> borderedDrawable(Color.TRANSPARENT, Color.argb(170, 245, 158, 11), dp(999f), strokePx = dp(1.4f))
                else -> null
            }
            return
        }

        val tv = view as? TextView ?: return
        tv.text = item.label
        tv.contentDescription = item.label.replace("\n", " ")
        val maxSp = when {
            nativeMode && item.shape == GamepadControlShape.CIRCLE -> 22
            item.shape == GamepadControlShape.PILL -> 13
            else -> 16
        }
        tv.setAutoSizeTextTypeUniformWithConfiguration(if (usesWasdPreset) 8 else 9, maxSp, 1, TypedValue.COMPLEX_UNIT_SP)
        if (nativeMode && item.gamepadBit == 0 && !isEditMode) tv.alpha = 0.42f

        val cornerPx = when (item.shape) {
            GamepadControlShape.CIRCLE -> dp(999f)
            GamepadControlShape.PILL -> dp(12f * item.scale)
            GamepadControlShape.ROUND_RECT -> dp(14f * item.scale)
        }

        val strokeColor = when {
            pressed -> accentColor
            isSelected -> Color.parseColor("#38BDF8")
            isEditMode -> Color.argb(200, 245, 158, 11)
            item.shape == GamepadControlShape.CIRCLE -> accentColor
            else -> Color.parseColor("#2A3850")
        }
        val strokeWidthPx = if (isSelected || pressed) dp(2f) else dp(1.1f)
        val fillColor = if (pressed) accentColor else bgColor
        val textColor = if (pressed) Color.parseColor("#001E2B") else Color.rgb(235, 243, 252)

        tv.background = if (item.shape == GamepadControlShape.CIRCLE) {
            UiTheme.circleDrawable(fillColor, strokeColor, strokeWidthPx.toFloat())
        } else {
            UiTheme.pillDrawable(fillColor, cornerPx.toFloat(), strokeColor, strokeWidthPx.toFloat())
        }
        tv.setTextColor(textColor)
    }

    private fun refreshAllControlAppearances() {
        for (item in controls) {
            val view = controlViews[item.id] ?: continue
            applyControlVisual(view, item, pressed = activePressedIds.contains(item.id))
        }
    }

    private fun updateEditDockUi() {
        val selected = findControl(selectedId) ?: controls.firstOrNull()
        if (selected == null) {
            dockRenameBtn.isEnabled = false
            dockSelectedLabel.text = "未选择按键"
            dockScaleLabel.text = "100%"
            return
        }
        selectedId = selected.id
        dockRenameBtn.isEnabled = true
        dockSelectedLabel.text = if (placement == null) {
            "已选 · ${selected.label.replace("\n", " ")}"
        } else {
            val step = if (selected.kind == GamepadControlKind.JOYSTICK) "2 / 2" else "3 / 3"
            "$step · 拖动或轻点定位"
        }
        dockScaleLabel.text = "${(selected.scale * 100f).roundToInt()}% ▾"
    }

    private fun stepSelectedScale(delta: Float) {
        val target = findControl(selectedId) ?: return
        setSelectedScale(target.scale + delta)
    }

    private fun setSelectedScale(scale: Float) {
        val target = findControl(selectedId) ?: return
        val newScale = scale.coerceIn(GamepadControlItem.MIN_SCALE, GamepadControlItem.MAX_SCALE)
        if (abs(newScale - target.scale) < 0.01f) return
        val updated = target.copy(scale = newScale)
        replaceControl(updated)
        controlViews[updated.id]?.let { positionSingleControl(it, updated) }
        updateEditDockUi()
        if (placement == null) repo.save(controls, activeProfileIdx)
    }

    private fun showControlConfigDialog(existing: GamepadControlItem?) {
        if (placement != null) return
        val canDelete = existing != null && existing.kind != GamepadControlKind.JOYSTICK && controls.size > 2
        GamepadControlWizard(
            context, existing, nativeMode,
            onPlace = ::startPlacement,
            onDelete = if (canDelete && existing != null) ({ confirmRemove(existing) }) else null
        ).show()
    }

    private fun startPlacement(draft: GamepadControlItem) {
        if (!isEditMode || placement != null) return
        placement = Placement(draft.id, controls.toList(), selectedId)
        selectedId = draft.id
        if (findControl(draft.id) != null) replaceControl(draft) else controls.add(draft)
        rebuildControlViews()
        controlViews[draft.id]?.bringToFront()
        editDock.bringToFront()
        editActions.showWithTransition(false)
        placementActions.showWithTransition(true, animateEntrance = true)
        updateEditDockUi()
        requestLayout()
    }

    private fun finishPlacement(save: Boolean) {
        val active = placement ?: return
        placement = null
        if (save) {
            repo.save(controls, activeProfileIdx)
            refreshAllControlAppearances()
        } else {
            controls = active.originals.toMutableList()
            selectedId = active.previousSelection
            rebuildControlViews()
        }
        placementActions.showWithTransition(false)
        editActions.showWithTransition(true, animateEntrance = true)
        updateEditDockUi()
        requestLayout()
    }

    private fun confirmRemove(item: GamepadControlItem) {
        AlertDialog.Builder(context)
            .setTitle("删除「${item.label.replace("\n", " ")}」？")
            .setNegativeButton("取消", null)
            .setPositiveButton("删除") { _, _ ->
                controls.removeAll { it.id == item.id }
                controlViews.remove(item.id)?.let { removeView(it) }
                selectedId = controls.firstOrNull()?.id
                refreshAllControlAppearances()
                updateEditDockUi()
                repo.save(controls, activeProfileIdx)
            }
            .show()
    }

    private fun findControl(id: String?): GamepadControlItem? {
        if (id == null) return null
        return controls.firstOrNull { it.id == id }
    }

    private fun replaceControl(updated: GamepadControlItem) {
        val idx = controls.indexOfFirst { it.id == updated.id }
        if (idx >= 0) {
            controls[idx] = updated
        }
    }

    private fun parseColorSafe(hex: String, fallback: Int): Int {
        return runCatching { Color.parseColor(hex) }.getOrDefault(fallback)
    }

    private fun dockChip(
        label: String,
        contentLabel: String = label,
        weighted: Boolean = true,
        primary: Boolean = false,
        onClick: () -> Unit
    ): TextView = TextView(context).apply {
        text = label
        contentDescription = contentLabel
        setTextColor(if (primary) UiTheme.onAccentText() else Color.rgb(230, 239, 251))
        textSize = 12f
        maxLines = 1
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        background = UiTheme.pressablePillDrawable(
            if (primary) UiTheme.accentPrimary() else UiTheme.buttonFillColor(), dp(10f).toFloat()
        )
        layoutParams = LinearLayout.LayoutParams(if (weighted) 0 else dp(42f), ViewGroup.LayoutParams.MATCH_PARENT,
            if (weighted) 1f else 0f).apply { marginEnd = dp(3f) }
        setOnClickListener { onClick() }
    }

    private fun borderedDrawable(
        bgColor: Int,
        strokeColor: Int,
        radiusPx: Int,
        strokePx: Int = dp(1.2f)
    ): Drawable = if (bgColor == Color.TRANSPARENT) {
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx.toFloat()
            setColor(bgColor)
            setStroke(strokePx, strokeColor)
        }
    } else {
        UiTheme.pillDrawable(bgColor, radiusPx.toFloat(), strokeColor, strokePx.toFloat())
    }
}
