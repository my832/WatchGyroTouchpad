package com.watch.gyrotouchpad.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs

/**
 * 3D 拟物旋转滚轮控件：
 * - 拟物凹槽 + 柱面明暗渐变 + 随手指滑动动态旋转的橡胶防滑纹
 * - 轻触触发鼠标中键，上下滑动触发连续滚轮与震动刻度
 */
class ScrollWheelView(
    context: Context,
    private val onScroll: (wheel: Int) -> Unit,
    private val onMiddleClick: () -> Unit,
    private val onScrollTick: () -> Unit = {},
    private val keyboardRail: Boolean = false
) : View(context) {

    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    @Volatile
    var scrollSensitivity: Int = 2

    var embeddedInBar: Boolean = false
        set(value) {
            if (field != value) {
                field = value
                invalidate()
            }
        }

    private var railEdge = LandscapeEdge()
    private val railOrigin = IntArray(2)
    private val notches = ArrayList<android.graphics.Rect>()

    internal fun setRailEdge(edge: LandscapeEdge) {
        if (railEdge == edge) return
        railEdge = edge
        requestLayout()
        invalidate()
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        if (!keyboardRail) return
        notches.clear()
        if (railEdge.holes.isNotEmpty()) {
            getLocationInWindow(railOrigin)
            val gap = (dp(2f) + .5f).toInt()
            for (hole in railEdge.holes) {
                if (hole.near >= railOrigin[0] + width || hole.far <= railOrigin[0]) continue
                val y0 = (hole.top - gap - railOrigin[1]).coerceAtLeast(0)
                val y1 = (hole.bottom + gap - railOrigin[1]).coerceAtMost(height)
                if (y0 < y1) notches.add(android.graphics.Rect(0, y0, width, y1))
            }
        }
        // A rotation can move the notch even when this view's size never changes.
        invalidate()
    }

    private val housingRect = RectF()
    private val drumRect = RectF()

    private val housingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0C111B")
        style = Paint.Style.FILL
    }
    private val housingStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(if (keyboardRail) .9f else 1.3f)
    }
    private val drumPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val ridgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap = Paint.Cap.ROUND
    }
    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = dp(if (keyboardRail) 7.5f else 9f)
        isFakeBoldText = true
    }

    private var wheelPhase = 0f
    private var lastY = 0f
    private var accum = 0f
    private var moved = false
    private var isPressed = false

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w <= 0 || h <= 0) return
        val top = dp(1f)
        val bottom = h - dp(1f)
        if (keyboardRail) {
            housingRect.set(dp(.5f), top, w - dp(.5f), bottom)
            drumRect.set(dp(2.25f), dp(13f), w - dp(2.25f), h - dp(13f))
        } else {
            housingRect.set(dp(1f), top, w - dp(1f), bottom)
            val drumPadX = if (embeddedInBar) dp(8f) else dp(9f)
            val drumPadY = if (embeddedInBar) dp(11f) else dp(14f)
            drumRect.set(
                drumPadX.coerceAtMost(w * 0.28f),
                drumPadY,
                (w - drumPadX).coerceAtLeast(w * 0.72f),
                h - drumPadY
            )
        }

        val drumColors = if (UiTheme.isGlassActive) {
            intArrayOf(
                Color.parseColor("#141416"),
                Color.parseColor("#2A2A2E"),
                Color.parseColor("#35353A"),
                Color.parseColor("#2A2A2E"),
                Color.parseColor("#141416")
            )
        } else {
            intArrayOf(
                Color.parseColor("#0A0F1A"),
                Color.parseColor("#243248"),
                Color.parseColor("#2D3D56"),
                Color.parseColor("#243248"),
                Color.parseColor("#0A0F1A")
            )
        }
        drumPaint.shader = LinearGradient(
            0f,
            drumRect.top,
            0f,
            drumRect.bottom,
            drumColors,
            floatArrayOf(0f, 0.25f, 0.5f, 0.75f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (notches.any { it.contains(event.x.toInt(), event.y.toInt()) }) return false
                parent?.requestDisallowInterceptTouchEvent(true)
                lastY = event.y
                accum = 0f
                moved = false
                isPressed = true
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dy = event.y - lastY
                lastY = event.y
                accum += dy
                wheelPhase += dy
                val stepPx = dp((22f - scrollSensitivity.coerceAtMost(5) * 3f).coerceAtLeast(8f) - (scrollSensitivity - 5).coerceIn(0, 5) * 0.8f)
                if (abs(accum) >= stepPx) {
                    moved = true
                    val notches = (accum / stepPx).toInt()
                    accum -= notches * stepPx
                    if (notches != 0) {
                        onScroll(-notches)
                        onScrollTick()
                    }
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                isPressed = false
                if (!moved) {
                    onMiddleClick()
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                isPressed = false
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return

        // Split the grip only over the camera. The clear sections share one scroll gesture.
        if (notches.isNotEmpty()) {
            canvas.save()
            for (i in notches.indices) canvas.clipOutRect(notches[i])
        }
        if (!embeddedInBar) {
            val outerRadius = dp(if (keyboardRail) 7.5f else 16f)
            if (UiTheme.isGlassActive) {
                UiTheme.drawGlassPanelOverlay(
                    canvas = canvas,
                    rect = housingRect,
                    radiusPx = outerRadius,
                    density = density,
                    accentColor = if (isPressed) UiTheme.accentPrimary() else null,
                    fillAlphaScale = 1.05f
                )
            } else {
                canvas.drawRoundRect(housingRect, outerRadius, outerRadius, housingPaint)
                housingStrokePaint.color = if (isPressed) Color.parseColor("#38BDF8") else Color.parseColor("#253247")
                canvas.drawRoundRect(housingRect, outerRadius, outerRadius, housingStrokePaint)
            }
        }

        val drumRadius = dp(when {
            keyboardRail -> 5.5f
            embeddedInBar -> 8f
            else -> 10f
        })
        canvas.drawRoundRect(drumRect, drumRadius, drumRadius, drumPaint)
        if (UiTheme.isGlassActive) {
            UiTheme.drawGlassPanelOverlay(
                canvas = canvas,
                rect = drumRect,
                radiusPx = drumRadius,
                density = density,
                accentColor = if (isPressed) UiTheme.accentPrimary() else null,
                fillAlphaScale = 0.7f
            )
        } else if (embeddedInBar) {
            housingStrokePaint.color = if (isPressed) Color.parseColor("#38BDF8") else Color.parseColor("#2A364B")
            canvas.drawRoundRect(drumRect, drumRadius, drumRadius, housingStrokePaint)
        }

        // 绘制随滑动同步位移的滚轮防滑纹理
        val spacing = dp(9.5f)
        val drumH = drumRect.height().coerceAtLeast(1f)
        val drumCenterY = drumRect.centerY()
        val halfH = drumH * 0.5f
        val mod = ((wheelPhase % spacing) + spacing) % spacing
        var y = drumRect.top + mod + dp(2f)
        while (y < drumRect.bottom - dp(2f)) {
            val normDist = (abs(y - drumCenterY) / halfH).coerceIn(0f, 1f)
            val shade = 1f - normDist * normDist
            val alpha = (70 + shade * 165).toInt().coerceIn(0, 255)
            val inset = if (keyboardRail) dp(2.4f + normDist * 1.55f) else dp(4.5f + normDist * 3.5f)
            ridgePaint.strokeWidth = if (keyboardRail) dp(1f + shade * .65f) else dp(1.4f + shade * 1.1f)
            ridgePaint.color = if (isPressed) {
                Color.argb(alpha, 56, 189, 248)
            } else {
                Color.argb(alpha, 148, 163, 184)
            }
            canvas.drawLine(drumRect.left + inset, y, drumRect.right - inset, y, ridgePaint)
            y += spacing
        }

        // 上下指示微标
        arrowPaint.color = if (isPressed) Color.parseColor("#38BDF8") else Color.parseColor("#64748B")
        val topArrowY = if (embeddedInBar) dp(9.5f) else dp(11f)
        val botArrowY = if (embeddedInBar) height - dp(2.5f) else height - dp(4f)
        val arrowX = if (keyboardRail) housingRect.centerX() else width * 0.5f
        canvas.drawText("▲", arrowX, topArrowY, arrowPaint)
        canvas.drawText("▼", arrowX, botArrowY, arrowPaint)
        if (notches.isNotEmpty()) canvas.restore()
    }
}
