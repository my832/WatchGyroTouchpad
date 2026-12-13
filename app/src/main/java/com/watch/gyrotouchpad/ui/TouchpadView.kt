package com.watch.gyrotouchpad.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Build
import android.os.SystemClock
import com.watch.gyrotouchpad.model.TrackpadGesture
import android.view.MotionEvent
import android.view.View
import com.watch.gyrotouchpad.model.UiStyle
import kotlin.math.abs
import kotlin.math.hypot

/**
 * 零分配、硬件加速的触控板 View（直写手势状态机，彻底解决 AOSP GestureDetector 吞第二次点击问题）：
 * - 单击 -> 0ms 立即发送鼠标左键 + 单次震动
 * - 双击 -> 400ms / 76dp 内第二次轻触 0ms 立即发送左键 + 清脆两下震动
 * - 长按 (360ms) 后直接松手 -> 鼠标右键 + 长震动
 * - 长按 (360ms) 后移动手指或晃动陀螺仪 -> 自动按住鼠标左键拖拽，松手自动释放左键
 * - 手机端额外支持：单指超出 14dp 阈值后顺滑移动光标、双指上下滑动滚轮
 * - 触摸屏设备类型下支持绝对坐标映射
 */
class TouchpadView(
    context: Context,
    private val enableTouchMove: Boolean = false,
    private val onTouchDownFreeze: () -> Unit = {},
    private val onLeftClick: (isDoubleTapSecond: Boolean) -> Unit,
    private val onDoubleTapCue: (() -> Unit)? = null,
    private val onRightClick: () -> Unit,
    private val onLeftHoldChanged: ((down: Boolean) -> Unit)? = null,
    private val onLongPressCue: (() -> Unit)? = null,
    private val onTouchMoveDelta: ((dx: Int, dy: Int) -> Unit)? = null,
    private val onScrollDelta: ((wheel: Int) -> Unit)? = null,
    private val onAbsoluteTouch: ((down: Boolean, xNorm: Float, yNorm: Float) -> Unit)? = null
) : View(context) {

    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.2f)
    }
    private val dotGridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#182336")
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = dp(2.1f)
    }
    private val touchGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val ripplePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2.4f)
    }
    private val rippleFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val statusBadgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val statusBadgeStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.1f)
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = dp(14.5f)
        isFakeBoldText = true
    }
    private val hintPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(145, 100, 116, 139)
        textAlign = Paint.Align.CENTER
        textSize = dp(10f)
    }

    private val glassLens by lazy { LiquidGlassSurface(refract = true) }
    private val frameClipPath = Path()
    private val frameRect = RectF()
    private val badgeRect = RectF()
    private var dotGridPoints = FloatArray(0)

    @Volatile
    var touchSensitivity: Float = 1.4f

    @Volatile
    var scrollSensitivity: Int = 2

    @Volatile
    var absoluteTouchMode: Boolean = false
        set(value) {
            if (value != field) { cancelInteraction(); field = value; invalidate() }
        }

    var compactButtonLabel: String? = null
        set(value) {
            field = value
            invalidate()
        }

    private var lastTouchSlideMs = 0L
    private var rippleStartMs = 0L
    private var rippleX = -1f
    private var rippleY = -1f
    private var rippleColor = Color.parseColor("#38BDF8")
    private var feedbackText: String? = null

    // 点击/双击/长按拖拽直写状态机
    private val tapSlopPx = dp(14f)
    private val mediumDoubleTapSlopPx = dp(22f)
    private val doubleTapDragSlopPx = dp(18f)
    private val dragStartSlopPx = dp(10f)
    private val doubleTapMaxDistancePx = dp(104f)
    private var downX = 0f
    private var downY = 0f
    private var downTimeMs = 0L
    private var movedBeyondSlop = false
    @Volatile
    private var longPressPending = false
    @Volatile
    private var isDragging = false
    @Volatile
    private var isDoubleTapPressActive = false
    private var longPressAnchorX = 0f
    private var longPressAnchorY = 0f
    private var pendingDragGyroDist = 0f
    private var lastTapUpMs = 0L
    private var lastTapX = 0f
    private var lastTapY = 0f

    // 触屏滑动累加器（仅手机端启用）
    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private val pair = TrackpadGesture()
    private var absoluteId = -1
    private var absoluteX = 0f
    private var absoluteY = 0f
    var shortcutGesture: ((TrackpadGesture.Action) -> Unit)? = null
    var shortcutsEnabled = true
    var precision = false
        set(value) { field = value; invalidate() }
    private val gain: Float get() = touchSensitivity * if (precision) .25f else 1f
    private var isMultiFingerScroll = false

    private val longPressRunnable = Runnable {
        if (!movedBeyondSlop && !isMultiFingerScroll) {
            longPressPending = true
            isDragging = false
            lastTapUpMs = 0L
            longPressAnchorX = lastTouchX
            longPressAnchorY = lastTouchY
            pendingDragGyroDist = 0f
            onLongPressCue?.invoke()
            triggerFeedback("移动拖拽 · 松手右键", Color.parseColor("#F59E0B"), lastTouchX, lastTouchY)
        }
    }

    init {
        isClickable = true
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) {
            dotGridPoints = FloatArray(0)
            return
        }
        val gridSpacing = dp(24f)
        val inset = dp(18f)
        val maxY = h - dp(26f)
        val maxX = w - inset
        val points = ArrayList<Float>(512)
        var gx = inset
        while (gx <= maxX) {
            var gy = inset
            while (gy <= maxY) {
                points.add(gx)
                points.add(gy)
                gy += gridSpacing
            }
            gx += gridSpacing
        }
        dotGridPoints = points.toFloatArray()
    }

    override fun onDetachedFromWindow() {
        cancelInteraction()
        super.onDetachedFromWindow()
    }

    /** No delayed hold, click or residual finger can leak to the next page/host. */
    fun cancelInteraction() {
        removeCallbacks(longPressRunnable)
        releaseLeftHoldIfActive(showFeedback = false)
        pair.cancel()
        lastTapUpMs = 0L
        movedBeyondSlop = true
        isMultiFingerScroll = false
        if (absoluteId >= 0) {
            absoluteId = -1
            onAbsoluteTouch?.invoke(false, absoluteX, absoluteY)
        }
        parent?.requestDisallowInterceptTouchEvent(false)
    }

    private fun pairDistance(e: MotionEvent) =
        hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1)) / density

    private fun pairAction(action: TrackpadGesture.Action) {
        when (action) {
            TrackpadGesture.Action.NONE -> return
            TrackpadGesture.Action.SCROLL -> onScrollDelta?.invoke(pair.notches)
            TrackpadGesture.Action.RIGHT_CLICK -> {
                onTouchDownFreeze()
                onRightClick()
                triggerFeedback("右键", UiTheme.accentText(), lastTouchX, lastTouchY)
            }
            else -> {
                if (!shortcutsEnabled || shortcutGesture == null) return
                shortcutGesture?.invoke(action)
                val label = when (action) {
                    TrackpadGesture.Action.ZOOM_IN -> "放大"
                    TrackpadGesture.Action.ZOOM_OUT -> "缩小"
                    TrackpadGesture.Action.BACK -> "后退"
                    else -> "前进"
                }
                triggerFeedback(label, UiTheme.accentText(), lastTouchX, lastTouchY)
            }
        }
    }

    private fun beginDrag() {
        if (isDragging) return
        longPressPending = false
        isDragging = true
        onLeftHoldChanged?.invoke(true)
        onLongPressCue?.invoke()
        triggerFeedback("拖拽中...", Color.parseColor("#34D399"), lastTouchX, lastTouchY)
    }

    private fun releaseLeftHoldIfActive(showFeedback: Boolean) {
        if (isDragging || isDoubleTapPressActive) {
            val wasDragging = isDragging
            isDragging = false
            isDoubleTapPressActive = false
            onLeftHoldChanged?.invoke(false)
            if (showFeedback && wasDragging) {
                triggerFeedback("已松开", Color.parseColor("#38BDF8"), lastTouchX, lastTouchY)
            }
        }
        longPressPending = false
        pendingDragGyroDist = 0f
    }

    fun onGyroDelta(dx: Int, dy: Int) {
        if (longPressPending && !isDragging) {
            pendingDragGyroDist += hypot(dx.toFloat(), dy.toFloat())
            if (pendingDragGyroDist >= DRAG_GYRO_START_PX) {
                beginDrag()
            }
        }
    }

    private fun triggerFeedback(text: String, color: Int, x: Float = -1f, y: Float = -1f) {
        feedbackText = text
        rippleColor = color
        rippleX = x
        rippleY = y
        rippleStartMs = SystemClock.uptimeMillis()
        postInvalidateOnAnimation()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val now = SystemClock.uptimeMillis()
        val isCompactBtn = compactButtonLabel != null
        if (absoluteTouchMode && width > 0 && height > 0) {
            // The descriptor advertises a single contact. Never jump to finger #2.
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                absoluteId = event.getPointerId(0)
                parent?.requestDisallowInterceptTouchEvent(true)
                onTouchDownFreeze()
            }
            val index = if (absoluteId >= 0) event.findPointerIndex(absoluteId) else -1
            if (event.actionMasked == MotionEvent.ACTION_CANCEL) {
                cancelInteraction()
            } else if (index >= 0) {
                absoluteX = (event.getX(index) / width).coerceIn(0f, 1f)
                absoluteY = (event.getY(index) / height).coerceIn(0f, 1f)
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE ->
                        onAbsoluteTouch?.invoke(true, absoluteX, absoluteY)
                    MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_UP ->
                        if (event.actionIndex == index) cancelInteraction()
                }
            }
            return true
        }

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                if (enableTouchMove) requestUnbufferedDispatch(event)
                onTouchDownFreeze()
                val fastDoubleWindowMs = if (isCompactBtn) 420L else FAST_DOUBLE_TAP_DOWN_MS
                val withinDoubleDist = isCompactBtn ||
                    hypot(event.x - lastTapX, event.y - lastTapY) <= doubleTapMaxDistancePx
                val isFastSecondTap = onLeftHoldChanged != null &&
                    lastTapUpMs > 0L &&
                    (now - lastTapUpMs) in 1L..fastDoubleWindowMs &&
                    withinDoubleDist
                downX = event.x
                downY = event.y
                downTimeMs = now
                lastTouchX = event.x
                lastTouchY = event.y
                pair.cancel()
                movedBeyondSlop = false
                longPressPending = false
                isDragging = false
                pendingDragGyroDist = 0f
                isMultiFingerScroll = false
                removeCallbacks(longPressRunnable)
                if (isFastSecondTap) {
                    isDoubleTapPressActive = true
                    onLeftHoldChanged.invoke(true)
                    onDoubleTapCue?.invoke()
                    triggerFeedback("双击", Color.parseColor("#34D399"), event.x, event.y)
                } else {
                    isDoubleTapPressActive = false
                    postDelayed(longPressRunnable, LONG_PRESS_DELAY_MS)
                }
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                removeCallbacks(longPressRunnable)
                val canTap = !movedBeyondSlop && !longPressPending && !isDragging &&
                    !isDoubleTapPressActive && (now - downTimeMs) in 0L..225L
                releaseLeftHoldIfActive(showFeedback = false)
                lastTapUpMs = 0L
                movedBeyondSlop = true
                if (enableTouchMove && event.pointerCount == 2 && !isMultiFingerScroll) {
                    lastTouchX = (event.getX(0) + event.getX(1)) * .5f
                    lastTouchY = (event.getY(0) + event.getY(1)) * .5f
                    pair.begin(lastTouchX / density, lastTouchY / density, pairDistance(event),
                        now, canTap, shortcutsEnabled && shortcutGesture != null)
                } else pair.cancel()
                isMultiFingerScroll = true
                return true
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (isMultiFingerScroll && event.pointerCount == 2) {
                    val endX = (event.getX(0) + event.getX(1)) * .5f / density
                    val endY = (event.getY(0) + event.getY(1)) * .5f / density
                    pairAction(pair.move(endX, endY, pairDistance(event), now, scrollSensitivity))
                    pairAction(pair.end(now))
                } else pair.cancel()
                // Do not reinterpret the remaining finger as a new touch.
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (isMultiFingerScroll) {
                    if (enableTouchMove && event.pointerCount == 2) {
                        lastTouchX = (event.getX(0) + event.getX(1)) * .5f
                        lastTouchY = (event.getY(0) + event.getY(1)) * .5f
                        pairAction(pair.move(lastTouchX / density, lastTouchY / density,
                            pairDistance(event), now, scrollSensitivity))
                    }
                    return true
                }

                if (event.pointerCount == 1 && !isMultiFingerScroll) {
                    if (isDoubleTapPressActive && !isDragging) {
                        val dragSlop = if (isCompactBtn) dp(28f) else doubleTapDragSlopPx
                        if (hypot(event.x - downX, event.y - downY) >= dragSlop) {
                            movedBeyondSlop = true
                            isDragging = true
                            lastTouchX = event.x
                            lastTouchY = event.y
                            lastTouchSlideMs = now
                            triggerFeedback("拖拽中...", Color.parseColor("#34D399"), event.x, event.y)
                        }
                        return true
                    }

                    if (longPressPending && !isDragging) {
                        if (hypot(event.x - longPressAnchorX, event.y - longPressAnchorY) >= dragStartSlopPx) {
                            lastTouchX = event.x
                            lastTouchY = event.y
                            lastTouchSlideMs = now
                            beginDrag()
                        }
                        return true
                    }

                    if (isDragging) {
                        val dx = ((event.x - lastTouchX) * gain).toInt()
                        val dy = ((event.y - lastTouchY) * gain).toInt()
                        if (abs(dx) >= 1 || abs(dy) >= 1) {
                            lastTouchX += dx / gain
                            lastTouchY += dy / gain
                            lastTouchSlideMs = now
                            postInvalidateOnAnimation()
                            onTouchMoveDelta?.invoke(dx, dy)
                            onGyroDelta(dx, dy)
                        }
                        return true
                    }

                    val activeSlop = when {
                        isCompactBtn -> dp(36f)
                        lastTapUpMs > 0L && (now - lastTapUpMs) <= DOUBLE_TAP_MAX_INTERVAL_MS -> mediumDoubleTapSlopPx
                        precision -> dp(5f)
                        else -> tapSlopPx
                    }
                    if (!movedBeyondSlop && hypot(event.x - downX, event.y - downY) > activeSlop) {
                        movedBeyondSlop = true
                        removeCallbacks(longPressRunnable)
                        lastTouchX = event.x
                        lastTouchY = event.y
                    }
                    if (enableTouchMove && movedBeyondSlop) {
                        val dx = ((event.x - lastTouchX) * gain).toInt()
                        val dy = ((event.y - lastTouchY) * gain).toInt()
                        if (abs(dx) >= 1 || abs(dy) >= 1) {
                            lastTouchX += dx / gain
                            lastTouchY += dy / gain
                            lastTouchSlideMs = now
                            postInvalidateOnAnimation()
                            onTouchMoveDelta?.invoke(dx, dy)
                            onGyroDelta(dx, dy)
                        }
                    }
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                removeCallbacks(longPressRunnable)
                when {
                    isDoubleTapPressActive -> {
                        val wasCleanTap = !isDragging && !movedBeyondSlop
                        releaseLeftHoldIfActive(showFeedback = isDragging)
                        if (wasCleanTap && !isCompactBtn) {
                            lastTapUpMs = now
                            lastTapX = event.x
                            lastTapY = event.y
                        } else {
                            lastTapUpMs = 0L
                        }
                    }
                    isDragging -> {
                        releaseLeftHoldIfActive(showFeedback = true)
                    }
                    longPressPending -> {
                        longPressPending = false
                        pendingDragGyroDist = 0f
                        onTouchDownFreeze()
                        onRightClick()
                        triggerFeedback("右键", Color.parseColor("#F59E0B"), event.x, event.y)
                    }
                    !movedBeyondSlop && !isMultiFingerScroll && (now - downTimeMs) <= MAX_TAP_DURATION_MS -> {
                        onTouchDownFreeze()
                        val doubleWindowMs = if (isCompactBtn) 520L else DOUBLE_TAP_MAX_INTERVAL_MS
                        val withinDist = isCompactBtn ||
                            hypot(event.x - lastTapX, event.y - lastTapY) <= doubleTapMaxDistancePx
                        val isDoubleSecond = lastTapUpMs > 0L &&
                            (now - lastTapUpMs) in 1L..doubleWindowMs &&
                            withinDist
                        onLeftClick(isDoubleSecond)
                        if (isDoubleSecond) {
                            lastTapUpMs = 0L
                            triggerFeedback("双击", Color.parseColor("#34D399"), event.x, event.y)
                        } else {
                            lastTapUpMs = now
                            lastTapX = event.x
                            lastTapY = event.y
                            triggerFeedback("左键", Color.parseColor("#38BDF8"), event.x, event.y)
                        }
                    }
                }
                isMultiFingerScroll = false
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                cancelInteraction()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return

        val cx = width * 0.5f
        val now = SystemClock.uptimeMillis()
        var needNextFrame = false

        val btnLabel = compactButtonLabel
        if (btnLabel != null) {
            val inset = dp(1f)
            frameRect.set(inset, inset, width - inset, height - inset)
            val radius = dp(11f)
            val elapsed = now - rippleStartMs
            val hasRipple = rippleStartMs > 0L && elapsed < 340L
            val fillColor: Int
            val strokeColor: Int
            val textColor: Int
            val displayText: String
            when {
                isDragging -> {
                    fillColor = Color.parseColor("#0D3326")
                    strokeColor = Color.parseColor("#34D399")
                    textColor = Color.parseColor("#34D399")
                    displayText = "拖拽中"
                }
                longPressPending -> {
                    fillColor = Color.parseColor("#33230C")
                    strokeColor = Color.parseColor("#F59E0B")
                    textColor = Color.parseColor("#F59E0B")
                    displayText = "松手右键"
                }
                hasRipple -> {
                    fillColor = Color.argb(
                        75,
                        Color.red(rippleColor),
                        Color.green(rippleColor),
                        Color.blue(rippleColor)
                    )
                    strokeColor = rippleColor
                    textColor = rippleColor
                    displayText = feedbackText ?: btnLabel
                    postInvalidateOnAnimation()
                }
                else -> {
                    fillColor = if (UiTheme.isGlassActive) Color.parseColor("#2A2A2E") else Color.parseColor("#132033")
                    strokeColor = if (UiTheme.isGlassActive) Color.argb(100, 255, 255, 255) else Color.parseColor("#38BDF8")
                    textColor = Color.parseColor("#F8FAFC")
                    displayText = btnLabel
                }
            }
            statusBadgePaint.color = fillColor
            statusBadgeStrokePaint.color = strokeColor
            statusBadgeStrokePaint.strokeWidth = dp(1.2f)
            canvas.drawRoundRect(frameRect, radius, radius, statusBadgePaint)
            if (UiTheme.isGlassActive) {
                UiTheme.drawGlassPanelOverlay(
                    canvas = canvas,
                    rect = frameRect,
                    radiusPx = radius,
                    density = density,
                    accentColor = if (isDragging || longPressPending || hasRipple) strokeColor else null,
                    fillAlphaScale = 1.0f
                )
            } else {
                canvas.drawRoundRect(frameRect, radius, radius, statusBadgeStrokePaint)
            }

            labelPaint.color = textColor
            labelPaint.textSize = dp(13f)
            val textOffset = (labelPaint.descent() + labelPaint.ascent()) * 0.5f
            canvas.drawText(displayText, width * 0.5f, height * 0.5f - textOffset, labelPaint)
            labelPaint.textSize = dp(14.5f)
            return
        }

        // 1. 液态玻璃通透触控面板 + 微距磨砂玻璃矩阵点阵
        val borderInset = dp(2f)
        frameRect.set(borderInset, borderInset, width - borderInset, height - borderInset)
        if (frameRect.isEmpty) return
        val corner = minOf(dp(23f), frameRect.width() * 0.5f, frameRect.height() * 0.5f)
        val liquidGlass = UiTheme.currentStyle == UiStyle.LIQUID_GLASS
        if (UiTheme.isGlassActive) {
            val lensDrawn = liquidGlass && Build.VERSION.SDK_INT >= 33 && canvas.isHardwareAccelerated &&
                glassLens.drawLens(canvas, this, frameRect, corner, density)
            if (!lensDrawn) {
                UiTheme.drawGlassPanelOverlay(
                    canvas = canvas,
                    rect = frameRect,
                    radiusPx = corner,
                    density = density,
                    fillAlphaScale = 0.95f,
                    useRequestedRadius = true,
                    drawRim = false
                )
            }
            dotGridPaint.color = Color.argb(38, 255, 255, 255)
        } else {
            statusBadgePaint.color = if (precision) 0xff0d2130.toInt() else 0xff0e1624.toInt()
            canvas.drawRoundRect(frameRect, corner, corner, statusBadgePaint)
            dotGridPaint.color = if (precision) 0xff235268.toInt() else 0xff233148.toInt()
        }
        frameClipPath.reset()
        frameClipPath.addRoundRect(frameRect, corner, corner, Path.Direction.CW)
        val clipSave = canvas.save()
        canvas.clipPath(frameClipPath)
        if (dotGridPoints.isNotEmpty()) {
            canvas.drawPoints(dotGridPoints, dotGridPaint)
        }
        canvas.restoreToCount(clipSave)

        // 2. 边缘态边框（平时沉稳极简，长按/拖拽/晃动微亮）
        borderPaint.shader = null
        when {
            isDragging -> {
                borderPaint.color = Color.argb(210, 52, 211, 153)
                borderPaint.strokeWidth = dp(2.4f)
            }
            longPressPending -> {
                borderPaint.color = Color.argb(210, 245, 158, 11)
                borderPaint.strokeWidth = dp(2.2f)
            }
        }
        if (!isDragging && !longPressPending) {
            borderPaint.strokeWidth = dp(1.1f)
            borderPaint.color = if (precision) UiTheme.accentText() else UiTheme.hairlineColor()
        }
        canvas.drawRoundRect(frameRect, corner, corner, borderPaint)

        val effectsClipSave = canvas.save()
        canvas.clipPath(frameClipPath)

        // 3. 仅在手指滑动期间显示跟随指尖的淡光晕，停手即消隐
        val slideElapsed = now - lastTouchSlideMs
        if (lastTouchSlideMs > 0L && slideElapsed < 240L && (movedBeyondSlop || isDragging)) {
            val a = ((1f - slideElapsed / 240f) * 58f).toInt().coerceIn(0, 255)
            touchGlowPaint.color = if (isDragging) {
                Color.argb(a, 52, 211, 153)
            } else {
                Color.argb(a, 56, 189, 248)
            }
            canvas.drawCircle(lastTouchX, lastTouchY, dp(28f), touchGlowPaint)
            needNextFrame = true
        }

        // 4. 在实际按压坐标处展开点击波纹（不再居中画固定圆/点）
        val elapsed = now - rippleStartMs
        if (rippleStartMs > 0L && elapsed < 380L) {
            val progress = elapsed / 380f
            val alpha = ((1f - progress) * 200).toInt().coerceIn(0, 255)
            val rx = if (rippleX in 0f..width.toFloat()) rippleX else cx
            val ry = if (rippleY in 0f..height.toFloat()) rippleY else height * 0.46f

            rippleFillPaint.color = Color.argb(
                (alpha * 0.22f).toInt(),
                Color.red(rippleColor),
                Color.green(rippleColor),
                Color.blue(rippleColor)
            )
            val radius = dp(12f + progress * 46f)
            canvas.drawCircle(rx, ry, radius, rippleFillPaint)

            ripplePaint.color = Color.argb(
                alpha,
                Color.red(rippleColor),
                Color.green(rippleColor),
                Color.blue(rippleColor)
            )
            canvas.drawCircle(rx, ry, radius, ripplePaint)

            feedbackText?.let { text ->
                labelPaint.color = Color.argb(
                    alpha,
                    Color.red(rippleColor),
                    Color.green(rippleColor),
                    Color.blue(rippleColor)
                )
                val tx = rx.coerceIn(dp(48f), (width - dp(48f)).coerceAtLeast(dp(48f)))
                val ty = (ry - dp(24f)).coerceIn(dp(28f), (height - dp(28f)).coerceAtLeast(dp(28f)))
                canvas.drawText(text, tx, ty, labelPaint)
            }
            needNextFrame = true
        } else {
            feedbackText = null
        }

        // 5. 长按 / 拖拽常驻顶部微胶囊状态提示
        val badgeLabel = when {
            isDragging -> "拖拽中 · 按住左键"
            longPressPending -> "移动拖拽 · 松手右键"
            else -> null
        }
        if (badgeLabel != null) {
            val badgeColor = if (isDragging) Color.parseColor("#34D399") else Color.parseColor("#F59E0B")
            val bw = dp(148f)
            val bh = dp(26f)
            val bTop = dp(14f)
            badgeRect.set(cx - bw * 0.5f, bTop, cx + bw * 0.5f, bTop + bh)
            statusBadgePaint.color = Color.argb(215, 11, 18, 32)
            statusBadgeStrokePaint.color = badgeColor
            canvas.drawRoundRect(badgeRect, dp(13f), dp(13f), statusBadgePaint)
            canvas.drawRoundRect(badgeRect, dp(13f), dp(13f), statusBadgeStrokePaint)
            labelPaint.color = badgeColor
            labelPaint.textSize = dp(12f)
            val offset = (labelPaint.descent() + labelPaint.ascent()) * 0.5f
            canvas.drawText(badgeLabel, cx, badgeRect.centerY() - offset, labelPaint)
            labelPaint.textSize = dp(14.5f)
        }

        val hint = if (absoluteTouchMode) {
            "绝对坐标触摸屏 · 单指点触与滑动控制"
        } else if (precision) {
            "精细移动  ·  ¼ 速度"
        } else if (enableTouchMove && shortcutsEnabled && shortcutGesture != null) {
            "双指轻点右键  ·  捏合缩放  ·  横滑切页"
        } else if (enableTouchMove) {
            "双指滚动  ·  长按后移动拖拽"
        } else {
            "轻点左键  ·  长按右键"
        }
        hintPaint.color = if (precision) UiTheme.accentText() else 0xff90a1b9.toInt()
        if (width > hintPaint.measureText(hint) + dp(28f) && height > dp(88f)) {
            canvas.drawText(hint, cx, height - dp(16f), hintPaint)
        }

        canvas.restoreToCount(effectsClipSave)
        if (needNextFrame) {
            postInvalidateOnAnimation()
        }
    }

    companion object {
        private const val FAST_DOUBLE_TAP_DOWN_MS = 280L
        private const val DOUBLE_TAP_MAX_INTERVAL_MS = 450L
        private const val LONG_PRESS_DELAY_MS = 360L
        private const val MAX_TAP_DURATION_MS = 450L
        private const val DRAG_GYRO_START_PX = 10f
    }
}
