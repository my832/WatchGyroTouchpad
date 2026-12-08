package com.watch.gyrotouchpad.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.MotionEvent
import android.view.View
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/**
 * 轻量级 8 向游戏手柄虚拟摇杆 View（借鉴 base.apk JoystickView）：
 * - 拖拽摇杆自动映射为 8 向 WASD（或方向键）按下/抬起状态
 * - 松手/取消自动回中并释放所有方向键，杜绝卡键
 */
class VirtualJoystickView(
    context: Context,
    private val onKeyStateChange: (vkCode: Int, down: Boolean) -> Unit,
    private val onAxisChange: ((axisX: Int, axisY: Int) -> Unit)? = null
) : View(context) {

    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0D131F")
        style = Paint.Style.FILL
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#243248")
        style = Paint.Style.STROKE
        strokeWidth = dp(1.8f)
    }
    private val notchPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#2A3950")
        strokeWidth = dp(1.5f)
        strokeCap = Paint.Cap.ROUND
    }
    private val thumbHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(65, 56, 189, 248)
        style = Paint.Style.FILL
    }
    private val thumbCapPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1E293B")
        style = Paint.Style.FILL
    }
    private val thumbRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2.2f)
    }
    private val thumbInnerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(105, 143, 179)
        style = Paint.Style.STROKE
        strokeWidth = dp(1.1f)
    }
    private val knobPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(-0.32f, -0.38f, 1.38f,
            intArrayOf(0xFF8AA9C5.toInt(), 0xFF3A556F.toInt(), 0xFF243447.toInt()),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
    }

    var interactionEnabled: Boolean = true

    var useArrowKeys: Boolean = false
        set(value) {
            if (field != value) {
                resetInput()
                field = value
            }
        }

    private var thumbX = 0f
    private var thumbY = 0f
    private var hasTouch = false

    private var heldUp = false
    private var heldDown = false
    private var heldLeft = false
    private var heldRight = false

    private val keyUp get() = if (useArrowKeys) 0x26 else 'W'.code
    private val keyDown get() = if (useArrowKeys) 0x28 else 'S'.code
    private val keyLeft get() = if (useArrowKeys) 0x25 else 'A'.code
    private val keyRight get() = if (useArrowKeys) 0x27 else 'D'.code

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!interactionEnabled) return false
        val r = (min(width, height) * 0.5f - dp(6f)).coerceAtLeast(dp(20f))
        val capR = (r * 0.35f).coerceIn(dp(12f), dp(36f))
        val cx = width * 0.5f
        val cy = height * 0.5f
        val maxR = (r - capR * 0.65f).coerceAtLeast(dp(14f))

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                hasTouch = true
                val dx = event.x - cx
                val dy = event.y - cy
                val dist = hypot(dx, dy)
                if (dist > maxR) {
                    val angle = atan2(dy, dx)
                    thumbX = cos(angle) * maxR
                    thumbY = sin(angle) * maxR
                } else {
                    thumbX = dx
                    thumbY = dy
                }
                val deadzone = maxR * 0.28f
                updateDirectionStates(
                    up = thumbY < -deadzone,
                    down = thumbY > deadzone,
                    left = thumbX < -deadzone,
                    right = thumbX > deadzone
                )
                val analogDeadzone = maxR * 0.10f
                val travel = hypot(thumbX, thumbY)
                val normalized = ((travel - analogDeadzone) / (maxR - analogDeadzone)).coerceIn(0f, 1f)
                val scale = if (travel > 0f) 127f * normalized / travel else 0f
                onAxisChange?.invoke((thumbX * scale).toInt(), (thumbY * scale).toInt())
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                resetInput()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    fun resetInput() {
        val hadTouch = hasTouch
        hasTouch = false
        thumbX = 0f
        thumbY = 0f
        updateDirectionStates(up = false, down = false, left = false, right = false)
        if (hadTouch) onAxisChange?.invoke(0, 0)
        invalidate()
    }

    private fun updateDirectionStates(up: Boolean, down: Boolean, left: Boolean, right: Boolean) {
        if (up != heldUp) {
            heldUp = up
            onKeyStateChange(keyUp, up)
        }
        if (down != heldDown) {
            heldDown = down
            onKeyStateChange(keyDown, down)
        }
        if (left != heldLeft) {
            heldLeft = left
            onKeyStateChange(keyLeft, left)
        }
        if (right != heldRight) {
            heldRight = right
            onKeyStateChange(keyRight, right)
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width * 0.5f
        val cy = height * 0.5f
        val r = (min(width, height) * 0.5f - dp(6f)).coerceAtLeast(dp(20f))
        val capR = (r * 0.35f).coerceIn(dp(12f), dp(36f))

        basePaint.color = Color.rgb(18, 29, 44)
        canvas.drawCircle(cx, cy, r, basePaint)
        if (UiTheme.isGlassActive) {
            UiTheme.drawGlassCircleOverlay(
                canvas = canvas,
                cx = cx,
                cy = cy,
                radius = r,
                density = density,
                accentColor = if (hasTouch) UiTheme.accentPrimary() else null
            )
        } else {
            canvas.drawCircle(cx, cy, r, borderPaint)
        }
        // 四向凹槽刻度线
        val nIn = r * 0.72f
        val nOut = r * 0.90f
        canvas.drawLine(cx, cy - nOut, cx, cy - nIn, notchPaint)
        canvas.drawLine(cx, cy + nIn, cx, cy + nOut, notchPaint)
        canvas.drawLine(cx - nOut, cy, cx - nIn, cy, notchPaint)
        canvas.drawLine(cx + nIn, cy, cx + nOut, cy, notchPaint)

        val tx = cx + thumbX
        val ty = cy + thumbY
        if (hasTouch) {
            canvas.drawCircle(tx, ty, capR * 1.38f, thumbHaloPaint)
        }
        thumbCapPaint.color = Color.argb(165, 5, 12, 22)
        canvas.drawCircle(tx, ty + dp(2.4f), capR, thumbCapPaint)
        val knobSave = canvas.save()
        canvas.translate(tx, ty)
        canvas.scale(capR, capR)
        canvas.drawCircle(0f, 0f, 1f, knobPaint)
        canvas.restoreToCount(knobSave)
        thumbRingPaint.color = if (hasTouch) UiTheme.accentPrimary() else Color.rgb(109, 138, 168)
        canvas.drawCircle(tx, ty, capR - dp(1f), thumbRingPaint)
        canvas.drawCircle(tx, ty, capR * 0.53f, thumbInnerPaint)
    }
}
