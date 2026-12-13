package com.watch.gyrotouchpad.ui

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Build
import com.watch.gyrotouchpad.model.UiStyle

/** Shared surfaces for the classic, liquid glass, and neon themes. */
object UiTheme {

    @Volatile
    var currentStyle: UiStyle = UiStyle.CLASSIC_DARK

    val isGlassActive: Boolean
        get() = currentStyle != UiStyle.CLASSIC_DARK

    fun accentPrimary(): Int = when (currentStyle) {
        UiStyle.LIQUID_GLASS -> Color.parseColor("#3B82F6")
        UiStyle.CLASSIC_DARK -> Color.parseColor("#38BDF8")
        UiStyle.NEON_CYBER -> Color.parseColor("#00F0FF")
    }

    fun accentText(): Int = when (currentStyle) {
        UiStyle.LIQUID_GLASS -> Color.parseColor("#60A5FA")
        UiStyle.CLASSIC_DARK -> Color.parseColor("#38BDF8")
        UiStyle.NEON_CYBER -> Color.parseColor("#00F0FF")
    }

    fun onAccentText(): Int = when (currentStyle) {
        UiStyle.LIQUID_GLASS -> Color.WHITE
        UiStyle.CLASSIC_DARK, UiStyle.NEON_CYBER -> Color.parseColor("#040812")
    }

    fun bgBaseColor(): Int = when (currentStyle) {
        UiStyle.LIQUID_GLASS -> Color.parseColor("#0D0E10")
        UiStyle.CLASSIC_DARK -> Color.BLACK
        UiStyle.NEON_CYBER -> Color.parseColor("#05030D")
    }

    fun cardFillColor(): Int = when (currentStyle) {
        UiStyle.LIQUID_GLASS -> Color.rgb(25, 28, 34)
        UiStyle.NEON_CYBER -> Color.parseColor("#110A22")
        else -> Color.parseColor("#151A23")
    }

    fun buttonFillColor(): Int = when (currentStyle) {
        UiStyle.LIQUID_GLASS -> Color.rgb(34, 38, 46)
        UiStyle.NEON_CYBER -> Color.parseColor("#1B1033")
        else -> Color.parseColor("#222A38")
    }

    fun hairlineColor(): Int = when (currentStyle) {
        UiStyle.LIQUID_GLASS -> Color.argb(28, 255, 255, 255)
        UiStyle.NEON_CYBER -> Color.argb(110, 0, 240, 255)
        else -> Color.argb(34, 179, 201, 233)
    }

    fun createBackdropDrawable(): Drawable {
        return when (currentStyle) {
            UiStyle.CLASSIC_DARK -> GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xff101723.toInt(), 0xff080b11.toInt(), 0xff06080c.toInt()))
            else -> NeutralAmbientBackdropDrawable(currentStyle)
        }
    }

    /**
     * 内凹暗色分段轨道（参考「静谧 | 智能 | 狂暴」外层凹槽）
     */
    fun segmentedTrackDrawable(radiusPx: Float): Drawable {
        if (currentStyle == UiStyle.CLASSIC_DARK) {
            return pillDrawable(Color.parseColor("#151A23"), radiusPx)
        }
        return NeutralGlassDrawable(
            baseColor = Color.parseColor("#131417"),
            radiusPx = radiusPx,
            isOval = false,
            strokeColorOverride = Color.argb(26, 255, 255, 255),
            strokeWidthPx = 1.1f,
            style = currentStyle,
            forceNeutral = true
        )
    }

    /**
     * 分段控制器选中态浮起胶囊（参考「智能」选中态：柔和烟灰玻璃 + 细微顶光）
     */
    fun segmentedActiveDrawable(radiusPx: Float): Drawable {
        if (currentStyle == UiStyle.CLASSIC_DARK) {
            return pillDrawable(Color.parseColor("#38BDF8"), radiusPx)
        }
        val fill = when (styleSafe()) {
            UiStyle.NEON_CYBER -> Color.parseColor("#231242")
            else -> Color.parseColor("#2E3036")
        }
        val stroke = when (styleSafe()) {
            UiStyle.NEON_CYBER -> Color.parseColor("#00F0FF")
            else -> Color.argb(46, 255, 255, 255)
        }
        return NeutralGlassDrawable(
            baseColor = fill,
            radiusPx = if (currentStyle == UiStyle.NEON_CYBER) radiusPx.coerceAtMost(5f) else radiusPx,
            isOval = false,
            strokeColorOverride = stroke,
            strokeWidthPx = if (currentStyle == UiStyle.NEON_CYBER) 2.2f else 1.2f,
            style = currentStyle,
            forceNeutral = true
        )
    }

    private fun styleSafe(): UiStyle = currentStyle

    fun pillDrawable(
        color: Int,
        radiusPx: Float,
        strokeColor: Int? = null,
        strokeWidthPx: Float = 1.35f
    ): Drawable {
        if (currentStyle == UiStyle.CLASSIC_DARK) {
            return GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = radiusPx
                setColor(color)

            }
        }
        return NeutralGlassDrawable(
            baseColor = color,
            radiusPx = radiusPx,
            isOval = false,
            strokeColorOverride = strokeColor,
            strokeWidthPx = strokeWidthPx,
            style = currentStyle,
            forceNeutral = false
        )
    }

    fun pressablePillDrawable(
        color: Int,
        radiusPx: Float,
        strokeColor: Int? = null,
        strokeWidthPx: Float = 1.35f
    ): Drawable {
        if (Color.alpha(color) == 0 && strokeColor == null) {
            return android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x29ffffff), null,
                GradientDrawable().apply { cornerRadius = radiusPx; setColor(Color.WHITE) }
            )
        }
        val normal = pillDrawable(color, radiusPx, strokeColor, strokeWidthPx)
        val r = Color.red(color)
        val g = Color.green(color)
        val b = Color.blue(color)
        val maxCh = maxOf(r, g, b)
        val minCh = minOf(r, g, b)
        val saturation = if (maxCh == 0) 0f else (maxCh - minCh).toFloat() / maxCh.toFloat()
        val isAccent = saturation > 0.38f && (0.299f * r + 0.587f * g + 0.114f * b) > 70f

        val pressedDrawable: Drawable = if (currentStyle == UiStyle.CLASSIC_DARK) {
            GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = radiusPx
                setColor(if (isAccent) Color.parseColor("#7DD3FC") else Color.parseColor("#334155"))

            }
        } else {
            val pressedFill = when {
                isAccent && currentStyle == UiStyle.NEON_CYBER -> Color.parseColor("#FF2AE6")
                isAccent -> Color.parseColor("#60A5FA")
                currentStyle == UiStyle.NEON_CYBER -> Color.parseColor("#3B1668")
                else -> Color.parseColor("#3C3E46")
            }
            val pressedStroke = when {
                isAccent -> Color.argb(195, 255, 255, 255)
                currentStyle == UiStyle.NEON_CYBER -> Color.parseColor("#FF2AE6")
                else -> Color.argb(95, 255, 255, 255)
            }
            NeutralGlassDrawable(
                baseColor = pressedFill,
                radiusPx = radiusPx,
                isOval = false,
                strokeColorOverride = pressedStroke,
                strokeWidthPx = strokeWidthPx + 0.3f,
                style = currentStyle,
                forceNeutral = !isAccent
            )
        }

        return StateListDrawable().apply {
            setExitFadeDuration(105)
            addState(intArrayOf(android.R.attr.state_pressed), pressedDrawable)
            addState(intArrayOf(), normal)
        }
    }

    fun circleDrawable(
        color: Int,
        strokeColor: Int? = null,
        strokeWidthPx: Float = 1.35f
    ): Drawable {
        if (currentStyle == UiStyle.CLASSIC_DARK) {
            return GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(color)
                if (strokeColor != null) {
                    setStroke(strokeWidthPx.toInt().coerceAtLeast(1), strokeColor)
                }
            }
        }
        return NeutralGlassDrawable(
            baseColor = color,
            radiusPx = 0f,
            isOval = true,
            strokeColorOverride = strokeColor,
            strokeWidthPx = strokeWidthPx,
            style = currentStyle,
            forceNeutral = false
        )
    }

    /**
     * Canvas 自绘圆角面板（触控板、滚轮底座等）：克制深炭玻璃 + 刀锋细边
     */
    fun drawGlassPanelOverlay(
        canvas: Canvas,
        rect: RectF,
        radiusPx: Float,
        density: Float,
        accentColor: Int? = null,
        fillAlphaScale: Float = 1f,
        useRequestedRadius: Boolean = false,
        drawRim: Boolean = true
    ) {
        if (!isGlassActive || rect.width() <= 2f || rect.height() <= 2f) return
        val style = currentStyle

        val (topFill, botFill) = when (style) {
            UiStyle.LIQUID_GLASS -> Pair(
                Color.argb((205 * fillAlphaScale).toInt().coerceIn(0, 255), 49, 54, 63),
                Color.argb((188 * fillAlphaScale).toInt().coerceIn(0, 255), 23, 26, 33)
            )
            UiStyle.NEON_CYBER -> Pair(
                Color.argb((215 * fillAlphaScale).toInt().coerceIn(0, 255), 20, 11, 42),
                Color.argb((215 * fillAlphaScale).toInt().coerceIn(0, 255), 10, 6, 24)
            )
            UiStyle.CLASSIC_DARK -> return
        }

        val effectiveRadius = if (style == UiStyle.NEON_CYBER && !useRequestedRadius) radiusPx.coerceAtMost(5f * density) else radiusPx
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                rect.left, rect.top, rect.right, rect.bottom,
                topFill, botFill, Shader.TileMode.CLAMP
            )
        }
        canvas.drawRoundRect(rect, effectiveRadius, effectiveRadius, fillPaint)

        if (!drawRim || style != UiStyle.NEON_CYBER) return

        // 刀锋级微光细边（液态玻璃克制细边 / 炫彩霓虹高对比青紫棱边）
        val rimColors = when {
            accentColor != null -> intArrayOf(
                Color.argb(165, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)),
                Color.argb(56, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)),
                Color.argb(110, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
            )
            style == UiStyle.NEON_CYBER -> intArrayOf(
                Color.parseColor("#00F0FF"),
                Color.parseColor("#7C3AED"),
                Color.parseColor("#FF2AE6")
            )
            else -> intArrayOf(
                Color.argb(48, 255, 255, 255),
                Color.argb(14, 255, 255, 255),
                Color.argb(26, 255, 255, 255)
            )
        }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.STROKE
            strokeWidth = if (style == UiStyle.NEON_CYBER) 1.35f * density else 0.65f * density
            shader = LinearGradient(
                rect.left, rect.top, rect.right, rect.bottom,
                rimColors,
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRoundRect(rect, effectiveRadius, effectiveRadius, strokePaint)
    }

    /**
     * 圆形 Canvas 控件（方向盘、摇杆、圆钮）：柔和石墨玻璃体 + 刀锋细环
     */
    fun drawGlassCircleOverlay(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        density: Float,
        accentColor: Int? = null
    ) {
        if (!isGlassActive || radius <= 2f) return
        val style = currentStyle

        val innerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                cx - radius * 0.25f,
                cy - radius * 0.25f,
                radius * 1.15f,
                intArrayOf(
                    Color.argb(if (style == UiStyle.NEON_CYBER) 22 else 12, 255, 255, 255),
                    Color.argb(0, 255, 255, 255)
                ),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(cx, cy, (radius - density * 0.5f).coerceAtLeast(1f), innerPaint)

        val rimColors = when {
            accentColor != null -> intArrayOf(
                Color.argb(150, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)),
                Color.argb(48, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)),
                Color.argb(100, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor))
            )
            style == UiStyle.NEON_CYBER -> intArrayOf(
                Color.parseColor("#00F0FF"),
                Color.parseColor("#7C3AED"),
                Color.parseColor("#FF2AE6")
            )
            else -> intArrayOf(
                Color.argb(54, 255, 255, 255),
                Color.argb(16, 255, 255, 255),
                Color.argb(30, 255, 255, 255)
            )
        }
        val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.STROKE
            strokeWidth = 0.7f * density
            shader = LinearGradient(
                cx - radius * 0.72f, cy - radius * 0.72f,
                cx + radius * 0.72f, cy + radius * 0.72f,
                rimColors,
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(cx, cy, radius, rimPaint)
    }

    private class NeutralAmbientBackdropDrawable(
        private val style: UiStyle
    ) : Drawable() {

        private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val subtleGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val liquidBackdrop by lazy {
            if (style == UiStyle.LIQUID_GLASS && Build.VERSION.SDK_INT >= 33) {
                LiquidGlassSurface(refract = false)
            } else null
        }
        private var gx = 0f
        private var gy = 0f
        private var gr = 1f

        override fun onBoundsChange(bounds: Rect) {
            super.onBoundsChange(bounds)
            val w = bounds.width().toFloat().coerceAtLeast(1f)
            val h = bounds.height().toFloat().coerceAtLeast(1f)
            val maxDim = maxOf(w, h)

            when (style) {
                UiStyle.LIQUID_GLASS -> {
                    basePaint.shader = LinearGradient(
                        0f, 0f, 0f, h,
                        intArrayOf(
                            Color.rgb(24, 27, 33),
                            Color.rgb(15, 17, 21),
                            Color.rgb(17, 18, 23)
                        ),
                        floatArrayOf(0f, 0.5f, 1f),
                        Shader.TileMode.CLAMP
                    )
                    gx = w * 0.13f; gy = h * 0.17f; gr = maxDim * 0.54f
                    subtleGlowPaint.shader = RadialGradient(
                        gx, gy, gr,
                        intArrayOf(Color.argb(50, 72, 83, 98), Color.TRANSPARENT),
                        floatArrayOf(0f, 1f),
                        Shader.TileMode.CLAMP
                    )
                }
                UiStyle.NEON_CYBER -> {
                    basePaint.shader = LinearGradient(
                        0f, 0f, w, h,
                        intArrayOf(
                            Color.parseColor("#060312"),
                            Color.parseColor("#0E0624"),
                            Color.parseColor("#040914")
                        ),
                        floatArrayOf(0f, 0.5f, 1f),
                        Shader.TileMode.CLAMP
                    )
                    gx = w * 0.16f; gy = h * 0.10f; gr = maxDim * 0.56f
                    subtleGlowPaint.shader = RadialGradient(
                        gx, gy, gr,
                        intArrayOf(Color.argb(56, 0, 240, 255), Color.argb(24, 255, 42, 230), Color.TRANSPARENT),
                        floatArrayOf(0f, 0.55f, 1f),
                        Shader.TileMode.CLAMP
                    )
                }
                UiStyle.CLASSIC_DARK -> Unit
            }
        }

        override fun draw(canvas: Canvas) {
            val b = bounds
            if (b.width() <= 0 || b.height() <= 0) return
            if (Build.VERSION.SDK_INT >= 33 && canvas.isHardwareAccelerated && basePaint.alpha == 255) {
                liquidBackdrop?.let {
                    it.drawBackground(canvas, b.left.toFloat(), b.top.toFloat(), b.width().toFloat(), b.height().toFloat())
                    return
                }
            }
            canvas.drawRect(b, basePaint)
            canvas.drawCircle(gx, gy, gr, subtleGlowPaint)
        }

        override fun setAlpha(alpha: Int) {
            basePaint.alpha = alpha
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            basePaint.colorFilter = colorFilter
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.OPAQUE
    }

    private class NeutralGlassDrawable(
        private val baseColor: Int,
        private val radiusPx: Float,
        private val isOval: Boolean,
        private val strokeColorOverride: Int?,
        private val strokeWidthPx: Float,
        private val style: UiStyle,
        private val forceNeutral: Boolean
    ) : Drawable() {

        private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.STROKE
            strokeWidth = if (this@NeutralGlassDrawable.style == UiStyle.NEON_CYBER) {
                (strokeWidthPx * 1.45f).coerceIn(2.0f, 3.0f)
            } else {
                strokeWidthPx.coerceIn(1.0f, 1.8f)
            }
        }

        private val rectF = RectF()

        override fun onBoundsChange(bounds: Rect) {
            super.onBoundsChange(bounds)
            val w = bounds.width().toFloat()
            val h = bounds.height().toFloat()
            if (w <= 1f || h <= 1f) return

            val inset = if (isOval) rimPaint.strokeWidth * 0.5f else 0f
            rectF.set(
                bounds.left + inset,
                bounds.top + inset,
                bounds.right - inset,
                bounds.bottom - inset
            )

            val alpha = Color.alpha(baseColor)
            val r = Color.red(baseColor)
            val g = Color.green(baseColor)
            val b = Color.blue(baseColor)
            val luminance = (0.299f * r + 0.587f * g + 0.114f * b) / 255f
            val maxCh = maxOf(r, g, b)
            val minCh = minOf(r, g, b)
            val saturation = if (maxCh == 0) 0f else (maxCh - minCh).toFloat() / maxCh.toFloat()

            val isVibrantAccent = !forceNeutral && saturation > 0.38f && luminance > 0.28f
            val isContainerSurface = !forceNeutral && !isVibrantAccent && luminance < 0.125f

            if (style == UiStyle.LIQUID_GLASS && !isVibrantAccent && saturation < 0.62f && alpha > 0) {
                val surfaceLift = if (forceNeutral) 0 else 5
                bodyPaint.shader = LinearGradient(rectF.left, rectF.top, rectF.right, rectF.bottom,
                    intArrayOf(
                        Color.argb(alpha * 66 / 100, (r + 15 + surfaceLift).coerceAtMost(255), (g + 21).coerceAtMost(255), (b + 30).coerceAtMost(255)),
                        Color.argb(alpha * 57 / 100, r, g, b),
                        Color.argb(alpha * 74 / 100, (r - 4).coerceAtLeast(0), (g - 4).coerceAtLeast(0), (b - 5).coerceAtLeast(0))
                    ), floatArrayOf(0f, 0.38f, 1f), Shader.TileMode.CLAMP
                )
                val rim = strokeColorOverride ?: Color.argb(minOf(alpha, 72), 191, 214, 240)
                val rimShade = Color.argb(Color.alpha(rim) * 35 / 100, Color.red(rim), Color.green(rim), Color.blue(rim))
                rimPaint.shader = LinearGradient(rectF.left, rectF.top, rectF.right, rectF.bottom,
                    intArrayOf(rim, rimShade, rim), floatArrayOf(0f, 0.56f, 1f), Shader.TileMode.CLAMP
                )
                return
            }

            val topFill: Int
            val botFill: Int
            val rimColors: IntArray

            if (forceNeutral) {
                topFill = baseColor
                botFill = Color.argb(
                    alpha,
                    (r * 0.92f).toInt(),
                    (g * 0.92f).toInt(),
                    (b * 0.92f).toInt()
                )
                rimColors = strokeColorOverride?.let {
                    intArrayOf(it, Color.argb((Color.alpha(it) * 0.3f).toInt(), Color.red(it), Color.green(it), Color.blue(it)), Color.argb((Color.alpha(it) * 0.55f).toInt(), Color.red(it), Color.green(it), Color.blue(it)))
                } ?: intArrayOf(
                    Color.argb(48, 255, 255, 255),
                    Color.argb(14, 255, 255, 255),
                    Color.argb(26, 255, 255, 255)
                )
            } else if (isVibrantAccent) {
                val (ar, ag, ab) = if (style == UiStyle.LIQUID_GLASS && b > r && g > 150 && r < 100) {
                    Triple(59, 130, 246)
                } else if (style == UiStyle.LIQUID_GLASS && g > r && g > 180 && b > 120) {
                    Triple(46, 168, 122)
                } else {
                    Triple(r, g, b)
                }
                topFill = Color.argb(
                    alpha.coerceIn(220, 248),
                    (ar + (255 - ar) * 0.08f).toInt().coerceIn(0, 255),
                    (ag + (255 - ag) * 0.08f).toInt().coerceIn(0, 255),
                    (ab + (255 - ab) * 0.08f).toInt().coerceIn(0, 255)
                )
                botFill = Color.argb(
                    alpha.coerceIn(210, 240),
                    (ar * 0.84f).toInt().coerceIn(0, 255),
                    (ag * 0.84f).toInt().coerceIn(0, 255),
                    (ab * 0.92f).toInt().coerceIn(0, 255)
                )
                rimColors = strokeColorOverride?.let { intArrayOf(it, it, it) } ?: intArrayOf(
                    Color.argb(95, 255, 255, 255),
                    Color.argb(22, 255, 255, 255),
                    Color.argb(55, 255, 255, 255)
                )
            } else if (isContainerSurface) {
                when (style) {
                    UiStyle.NEON_CYBER -> {
                        topFill = Color.parseColor("#140B29")
                        botFill = Color.parseColor("#0B061A")
                        rimColors = strokeColorOverride?.let { intArrayOf(it, it, it) } ?: intArrayOf(
                            Color.parseColor("#00F0FF"),
                            Color.parseColor("#7C3AED"),
                            Color.parseColor("#FF2AE6")
                        )
                    }
                    else -> {
                        topFill = Color.parseColor("#1D1E22")
                        botFill = Color.parseColor("#17181B")
                        rimColors = strokeColorOverride?.let { intArrayOf(it, it, it) } ?: intArrayOf(
                            Color.argb(48, 255, 255, 255),
                            Color.argb(14, 255, 255, 255),
                            Color.argb(26, 255, 255, 255)
                        )
                    }
                }
            } else {
                when (style) {
                    UiStyle.NEON_CYBER -> {
                        topFill = Color.parseColor("#1E113A")
                        botFill = Color.parseColor("#120926")
                        rimColors = strokeColorOverride?.let { intArrayOf(it, it, it) } ?: intArrayOf(
                            Color.parseColor("#00F0FF"),
                            Color.parseColor("#A855F7"),
                            Color.parseColor("#FF2AE6")
                        )
                    }
                    else -> {
                        topFill = Color.parseColor("#27282D")
                        botFill = Color.parseColor("#1F2025")
                        rimColors = strokeColorOverride?.let { intArrayOf(it, it, it) } ?: intArrayOf(
                            Color.argb(52, 255, 255, 255),
                            Color.argb(14, 255, 255, 255),
                            Color.argb(28, 255, 255, 255)
                        )
                    }
                }
            }

            bodyPaint.shader = LinearGradient(
                rectF.left, rectF.top, rectF.right, rectF.bottom,
                topFill, botFill, Shader.TileMode.CLAMP
            )

            rimPaint.shader = LinearGradient(
                rectF.left, rectF.top, rectF.right, rectF.bottom,
                rimColors,
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP
            )
        }

        override fun draw(canvas: Canvas) {
            if (rectF.width() <= 0f || rectF.height() <= 0f) return
            if (isOval) {
                val cx = rectF.centerX()
                val cy = rectF.centerY()
                val rad = minOf(rectF.width(), rectF.height()) * 0.5f
                canvas.drawCircle(cx, cy, rad, bodyPaint)
                canvas.drawCircle(cx, cy, rad, rimPaint)
            } else {
                // 炫彩霓虹采用棱角分明的硬朗小圆角块 (<= 6px)，其余风格保持圆润胶囊
                val rawR = if (style == UiStyle.NEON_CYBER) radiusPx.coerceAtMost(6f) else radiusPx
                val r = rawR.coerceAtMost(minOf(rectF.width(), rectF.height()) * 0.5f)
                canvas.drawRoundRect(rectF, r, r, bodyPaint)

            }
        }

        override fun setAlpha(alpha: Int) {
            bodyPaint.alpha = alpha
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            bodyPaint.colorFilter = colorFilter
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }
}
