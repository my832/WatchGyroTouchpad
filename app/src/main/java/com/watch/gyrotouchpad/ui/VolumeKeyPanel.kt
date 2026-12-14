package com.watch.gyrotouchpad.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.watch.gyrotouchpad.model.HidDeviceType
import com.watch.gyrotouchpad.model.UiStyle
import com.watch.gyrotouchpad.model.VolumeKeyMode
import kotlin.math.roundToInt

/** In-window picker. No second window, Android menu, native radio indicator or theme popup. */
internal class VolumeKeyPanel(
    context: Context,
    private val selected: VolumeKeyMode,
    private val configured: HidDeviceType,
    modifierLock: Boolean?,
    onModifierChanged: (Boolean) -> Unit,
    private val finish: (VolumeKeyMode?) -> Unit
) : FrameLayout(context) {
    private val accent = UiTheme.accentText()
    private val scale = resources.configuration.fontScale
    private val compact = resources.configuration.screenWidthDp < 270
    private val columns = VolumePanelSpec.columns(
        resources.configuration.screenWidthDp, resources.configuration.screenHeightDp, scale
    )
    private val short = modifierLock != null && columns == 2 && resources.configuration.screenHeightDp < 360
    private val status = label(if (compact) 11 else 12, accent)
    private val hint = label(if (compact) 11 else 13, 0xFFC1CCDD.toInt())
    private val card = ScrollView(context)
    private lateinit var selectedTile: View
    private val a11y = mutableMapOf<View, Int>()

    private fun dp(n: Int) = (n * resources.displayMetrics.density).roundToInt()
    private fun shape(color: Int, radius: Int, line: Int = Color.TRANSPARENT) = GradientDrawable().apply {
        cornerRadius = dp(if (UiTheme.currentStyle == UiStyle.NEON_CYBER) 5 else radius).toFloat()
        setColor(color)
        if (line != Color.TRANSPARENT) setStroke(dp(1).coerceAtLeast(1), line)
    }

    private fun label(size: Int, color: Int, bold: Boolean = false) = TextView(context).apply {
        textSize = size.toFloat()
        setTextColor(color)
        includeFontPadding = false
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    init {
        setBackgroundColor(0xAD030914.toInt())
        setOnClickListener { finish(null) }
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        val edge = dp(if (compact) 3 else 12)
        setPadding(edge, edge, edge, edge)
        @Suppress("DEPRECATION")
        setOnApplyWindowInsetsListener { _, insets ->
            val cutout = insets.displayCutout
            val side = if (resources.configuration.isScreenRound) (width * .10).toInt() else 0
            setPadding(
                edge + maxOf(side, insets.systemWindowInsetLeft, cutout?.safeInsetLeft ?: 0),
                edge + maxOf(insets.systemWindowInsetTop, cutout?.safeInsetTop ?: 0),
                edge + maxOf(side, insets.systemWindowInsetRight, cutout?.safeInsetRight ?: 0),
                edge + maxOf(insets.systemWindowInsetBottom, cutout?.safeInsetBottom ?: 0)
            )
            insets
        }

        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            val pad = dp(if (compact) 5 else 16)
            setPadding(pad, dp(if (compact || short) 0 else 8), pad, if (short) dp(8) else pad)
            isClickable = true // Do not dismiss when tapping blank space inside the card.
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        val head = LinearLayout(context).apply { gravity = Gravity.CENTER_VERTICAL }
        val title = label(if (compact) 14 else 19, Color.WHITE, true).apply {
            text = if (compact) "音量键" else "实体音量键"
            isAccessibilityHeading = true
        }
        head.addView(title, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        status.apply {
            gravity = Gravity.CENTER
            setPadding(dp(9), dp(5), dp(9), dp(5))
            accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
        }
        if (!compact) head.addView(status)
        val close = Mark(context, Mark.Kind.CLOSE, 0xFFD5E0EE.toInt()).apply {
            contentDescription = "关闭音量键设置"
            setOnClickListener { finish(null) }
            isFocusable = true
            background = tileBackground(false, circle = true)
        }
        head.addView(close, LinearLayout.LayoutParams(dp(48), dp(48)).apply {
            marginStart = dp(if (compact) 0 else 8)
        })
        content.addView(head, MATCH_PARENT, WRAP_CONTENT)
        if (compact) content.addView(status)
        content.addView(hint, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
            topMargin = dp(if (compact) 4 else 1)
            bottomMargin = dp(if (compact || short) 8 else 14)
        })
        VolumeKeyMode.entries.chunked(columns).forEachIndexed { index, modes ->
            val row = LinearLayout(context).apply { isBaselineAligned = false }
            modes.forEachIndexed { cell, mode ->
                row.addView(tile(mode), LinearLayout.LayoutParams(0, MATCH_PARENT, 1f).apply {
                    if (cell > 0) marginStart = dp(9)
                })
            }
            content.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                if (index > 0) topMargin = dp(if (compact) 5 else 8)
            })
        }
        if (modifierLock != null) {
            content.addView(ModifierModeRow(context, modifierLock, onModifierChanged),
                LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                    topMargin = dp(if (short) 8 else 15)
                })
        }
        card.apply {
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            overScrollMode = OVER_SCROLL_NEVER
            background = shape(UiTheme.cardFillColor(), 24, UiTheme.hairlineColor())
            clipToOutline = true
            elevation = dp(8).toFloat()
            accessibilityPaneTitle = "实体音量键设置"
            addView(content, MATCH_PARENT, WRAP_CONTENT)
        }
        addView(card, LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.CENTER))
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val available = MeasureSpec.getSize(widthMeasureSpec) - paddingLeft - paddingRight
        card.layoutParams.width = minOf(available.coerceAtLeast(1), dp(if (columns == 2) 516 else 372))
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }

    private fun tileBackground(checked: Boolean, circle: Boolean = false): StateListDrawable {
        val radius = if (circle) 24 else 15
        val normal = when {
            circle -> Color.TRANSPARENT
            checked -> (accent and 0x00FFFFFF) or 0x26000000
            else -> UiTheme.buttonFillColor()
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), shape((accent and 0x00FFFFFF) or 0x41000000, radius, accent))
            addState(intArrayOf(android.R.attr.state_focused), shape(normal, radius, Color.WHITE))
            addState(intArrayOf(), shape(normal, radius, if (checked) accent else Color.TRANSPARENT))
        }
    }

    private fun tile(mode: VolumeKeyMode): View {
        val checked = mode == selected
        val choice = VolumePanelSpec.choice(mode)
        val tile = object : LinearLayout(context) {
            override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(info)
                info.className = "android.widget.RadioButton"
                info.isCheckable = true
                info.isChecked = checked
            }
        }.apply {
            val side = dp(if (compact) 6 else 12)
            val vert = dp(if (short) 6 else if (compact) 7 else 10)
            setPadding(side, vert, side, vert)
            minimumHeight = dp(if (short) 54 else if (compact) 50 else 66)
            gravity = Gravity.CENTER_VERTICAL
            background = tileBackground(checked)
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
            contentDescription = choice.title + "，" + when (mode) {
                VolumeKeyMode.MOUSE_BUTTONS -> "音量加为鼠标左键，音量减为鼠标右键"
                VolumeKeyMode.PPT_SLIDES -> "音量加上一页，音量减下一页"
                else -> choice.detail
            }
            isFocusable = true
            setOnClickListener { finish(mode) }
        }
        val showIcon = !compact && scale <= 1.15f
        if (showIcon) {
            tile.addView(Mark(context, Mark.Kind.forMode(mode), if (checked) accent else 0xFFBBCADD.toInt()),
                LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(11) })
        }
        val copy = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            addView(label(if (compact) 13 else 16, if (checked) accent else Color.WHITE, true).apply {
                text = choice.title
            })
            addView(label(if (compact) 11 else 12, 0xFFC1CCDD.toInt()).apply {
                text = choice.detail
                setPadding(0, dp(3), 0, 0)
            })
        }
        tile.addView(copy, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        if (checked) {
            selectedTile = tile
            tile.addView(Mark(context, Mark.Kind.CHECK, accent), dp(20), dp(20))
        }
        return tile
    }

    fun updateConnection(connected: HidDeviceType?) {
        val color = if (connected != null) 0xFF60E2B0.toInt() else 0xFFFFC977.toInt()
        status.text = if (connected != null) "已连接" else "未连接"
        status.setTextColor(color)
        status.background = shape((color and 0x00FFFFFF) or 0x1F000000, 16)
        hint.text = VolumePanelSpec.help(selected, connected, configured)
    }

    fun present(root: FrameLayout) {
        for (i in 0 until root.childCount) {
            val page = root.getChildAt(i)
            a11y[page] = page.importantForAccessibility
            page.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
        root.addView(this, MATCH_PARENT, MATCH_PARENT)
        if (!isInTouchMode) selectedTile.requestFocus()
        if (ValueAnimator.areAnimatorsEnabled()) {
            card.alpha = 0f
            card.translationY = dp(6).toFloat()
            card.animate().alpha(1f).translationY(0f).setDuration(120).start()
        }
    }

    fun dismiss() {
        card.animate().cancel()
        (parent as? ViewGroup)?.removeView(this)
        a11y.forEach { (page, previous) -> page.importantForAccessibility = previous }
        a11y.clear()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_ESCAPE) {
            if (event.action == KeyEvent.ACTION_UP) finish(null)
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    /** Small vector glyphs painted by the app, independent of OS icon packs and fonts. */
    private class Mark(context: Context, private val kind: Kind, ink: Int) : View(context) {
        enum class Kind {
            PHONE, MONITOR, SLIDES, MOUSE, CHECK, CLOSE;
            companion object {
                fun forMode(mode: VolumeKeyMode) = when (mode) {
                    VolumeKeyMode.OFF -> PHONE
                    VolumeKeyMode.PC_VOLUME -> MONITOR
                    VolumeKeyMode.PPT_SLIDES -> SLIDES
                    VolumeKeyMode.MOUSE_BUTTONS -> MOUSE
                }
            }
        }

        private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = 1.7f
        }

        init {
            importantForAccessibility = if (kind == Kind.CLOSE) IMPORTANT_FOR_ACCESSIBILITY_YES
                else IMPORTANT_FOR_ACCESSIBILITY_NO
        }

        override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(info)
            if (kind == Kind.CLOSE) info.className = "android.widget.Button"
        }

        override fun onDraw(c: Canvas) {
            val factor = minOf(width, height) / (if (kind == Kind.CLOSE) 48f else 24f)
            c.translate(width * .5f, height * .5f)
            c.scale(factor, factor)
            c.translate(-12f, -12f)
            when (kind) {
                Kind.PHONE -> {
                    c.drawRoundRect(5.5f, 2f, 18.5f, 22f, 3f, 3f, pen)
                    c.drawLine(10f, 18.5f, 14f, 18.5f, pen)
                }
                Kind.MONITOR -> {
                    c.drawRoundRect(2f, 4f, 22f, 17f, 2f, 2f, pen)
                    c.drawLine(12f, 17f, 12f, 21f, pen)
                    c.drawLine(8f, 21f, 16f, 21f, pen)
                }
                Kind.SLIDES -> {
                    c.drawRoundRect(3f, 4f, 21f, 16f, 1.5f, 1.5f, pen)
                    c.drawLine(1.5f, 4f, 22.5f, 4f, pen)
                    c.drawLine(12f, 16f, 12f, 21f, pen)
                    c.drawLine(9f, 11.5f, 14.5f, 8.5f, pen)
                }
                Kind.MOUSE -> {
                    c.drawRoundRect(5f, 2f, 19f, 22f, 7f, 7f, pen)
                    c.drawLine(12f, 6f, 12f, 10f, pen)
                }
                Kind.CHECK -> {
                    c.drawCircle(12f, 12f, 10f, pen)
                    c.drawLine(7.5f, 12f, 10.5f, 15f, pen)
                    c.drawLine(10.5f, 15f, 16.5f, 9f, pen)
                }
                Kind.CLOSE -> {
                    c.drawLine(6f, 6f, 18f, 18f, pen)
                    c.drawLine(6f, 18f, 18f, 6f, pen)
                }
            }
        }
    }
}
