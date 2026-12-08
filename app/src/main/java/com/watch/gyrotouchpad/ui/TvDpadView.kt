package com.watch.gyrotouchpad.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/**
 * 圆形电视遥控器五向导航盘 View：
 * - 外环四向象限：上(0x26) / 下(0x28) / 左(0x25) / 右(0x27)，支持按住连发
 * - 中心悬浮 OK 确认圆盘：立即发送确定 (Enter)
 */
class TvDpadView(
    context: Context,
    private val onDirection: (vkCode: Int) -> Unit,
    private val onOk: () -> Unit
) : View(context) {

    private enum class Zone {
        NONE, UP, DOWN, LEFT, RIGHT, OK
    }

    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    private val ringFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#161E2E")
        style = Paint.Style.FILL
    }
    private val ringStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#2A3850")
        style = Paint.Style.STROKE
        strokeWidth = dp(1.6f)
    }
    private val sectorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(88, 56, 189, 248)
        style = Paint.Style.FILL
    }
    private val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0D131F")
        strokeWidth = dp(1.8f)
    }
    private val okFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val okStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.8f)
    }
    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = dp(16f)
        isFakeBoldText = true
    }
    private val okTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = dp(16f)
        isFakeBoldText = true
    }

    private val ringRect = RectF()
    private var activeZone: Zone = Zone.NONE

    private val repeatRunnable = object : Runnable {
        override fun run() {
            val vk = zoneToVk(activeZone) ?: return
            onDirection(vk)
            postDelayed(this, REPEAT_INTERVAL_MS)
        }
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(repeatRunnable)
        activeZone = Zone.NONE
        super.onDetachedFromWindow()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                activeZone = resolveZone(event.x, event.y)
                removeCallbacks(repeatRunnable)
                when (activeZone) {
                    Zone.OK -> onOk()
                    Zone.UP, Zone.DOWN, Zone.LEFT, Zone.RIGHT -> {
                        zoneToVk(activeZone)?.let { vk ->
                            onDirection(vk)
                            postDelayed(repeatRunnable, REPEAT_INITIAL_DELAY_MS)
                        }
                    }
                    Zone.NONE -> Unit
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val next = resolveZone(event.x, event.y)
                if (next != activeZone) {
                    removeCallbacks(repeatRunnable)
                    activeZone = next
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                removeCallbacks(repeatRunnable)
                activeZone = Zone.NONE
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun resolveZone(x: Float, y: Float): Zone {
        val cx = width * 0.5f
        val cy = height * 0.5f
        val outerR = min(width, height) * 0.47f
        val innerR = outerR * 0.40f
        val dx = x - cx
        val dy = y - cy
        val dist = hypot(dx, dy)
        if (dist > outerR) return Zone.NONE
        if (dist <= innerR) return Zone.OK

        val deg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble()))
        return when {
            deg >= -135.0 && deg < -45.0 -> Zone.UP
            deg >= -45.0 && deg < 45.0 -> Zone.RIGHT
            deg >= 45.0 && deg < 135.0 -> Zone.DOWN
            else -> Zone.LEFT
        }
    }

    private fun zoneToVk(zone: Zone): Int? = when (zone) {
        Zone.UP -> 0x26
        Zone.DOWN -> 0x28
        Zone.LEFT -> 0x25
        Zone.RIGHT -> 0x27
        else -> null
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0) return

        val cx = width * 0.5f
        val cy = height * 0.5f
        val outerR = min(width, height) * 0.47f
        val innerR = outerR * 0.40f
        ringRect.set(cx - outerR, cy - outerR, cx + outerR, cy + outerR)

        // 1. 外方向盘底座
        ringFillPaint.color = if (UiTheme.isGlassActive) Color.parseColor("#232326") else Color.parseColor("#161E2E")
        canvas.drawCircle(cx, cy, outerR, ringFillPaint)
        if (UiTheme.isGlassActive) {
            UiTheme.drawGlassCircleOverlay(
                canvas = canvas,
                cx = cx,
                cy = cy,
                radius = outerR,
                density = density,
                accentColor = if (activeZone != Zone.NONE && activeZone != Zone.OK) UiTheme.accentPrimary() else null
            )
        }

        // 2. 按下象限高亮扇区
        val startAngle = when (activeZone) {
            Zone.UP -> -135f
            Zone.RIGHT -> -45f
            Zone.DOWN -> 45f
            Zone.LEFT -> 135f
            else -> null
        }
        if (startAngle != null) {
            canvas.drawArc(ringRect, startAngle, 90f, true, sectorPaint)
        }

        // 3. 四象限斜线分隔槽
        val diagAngles = doubleArrayOf(45.0, 135.0, -135.0, -45.0)
        for (deg in diagAngles) {
            val rad = deg * PI / 180.0
            val x1 = cx + (cos(rad) * innerR).toFloat()
            val y1 = cy + (sin(rad) * innerR).toFloat()
            val x2 = cx + (cos(rad) * outerR).toFloat()
            val y2 = cy + (sin(rad) * outerR).toFloat()
            canvas.drawLine(x1, y1, x2, y2, dividerPaint)
        }
        if (!UiTheme.isGlassActive) {
            canvas.drawCircle(cx, cy, outerR, ringStrokePaint)
        }

        // 4. 方向箭头绘制
        val arrowRadius = (outerR + innerR) * 0.52f
        val fontOffset = (arrowPaint.descent() + arrowPaint.ascent()) * 0.5f

        drawArrow(canvas, "▲", Zone.UP, cx, cy - arrowRadius - fontOffset)
        drawArrow(canvas, "▼", Zone.DOWN, cx, cy + arrowRadius - fontOffset)
        drawArrow(canvas, "◀", Zone.LEFT, cx - arrowRadius, cy - fontOffset)
        drawArrow(canvas, "▶", Zone.RIGHT, cx + arrowRadius, cy - fontOffset)

        // 5. 中心 OK 按钮
        val okPressed = activeZone == Zone.OK
        okFillPaint.color = when {
            okPressed -> UiTheme.accentPrimary()
            UiTheme.isGlassActive -> Color.parseColor("#2E2E32")
            else -> Color.parseColor("#1E293B")
        }
        okStrokePaint.color = if (okPressed) Color.parseColor("#7DD3FC") else Color.parseColor("#334155")
        canvas.drawCircle(cx, cy, innerR, okFillPaint)
        if (UiTheme.isGlassActive) {
            UiTheme.drawGlassCircleOverlay(
                canvas = canvas,
                cx = cx,
                cy = cy,
                radius = innerR,
                density = density,
                accentColor = if (okPressed) UiTheme.accentPrimary() else null
            )
        } else {
            canvas.drawCircle(cx, cy, innerR, okStrokePaint)
        }

        okTextPaint.color = if (okPressed) Color.parseColor("#001E2B") else Color.parseColor("#F8FAFC")
        val okOffset = (okTextPaint.descent() + okTextPaint.ascent()) * 0.5f
        canvas.drawText("OK", cx, cy - okOffset, okTextPaint)
    }

    private fun drawArrow(canvas: Canvas, glyph: String, zone: Zone, x: Float, y: Float) {
        arrowPaint.color = if (activeZone == zone) Color.parseColor("#38BDF8") else Color.parseColor("#CBD5E1")
        canvas.drawText(glyph, x, y, arrowPaint)
    }

    companion object {
        private const val REPEAT_INITIAL_DELAY_MS = 360L
        private const val REPEAT_INTERVAL_MS = 115L
    }
}
