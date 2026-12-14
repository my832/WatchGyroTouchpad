package com.watch.gyrotouchpad.ui

import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.roundToInt

/** One in-app segmented control, shared by the phone's shortcut sheet and feedback settings. */
internal class ModifierModeRow(
    context: Context,
    initial: Boolean,
    private val onChanged: (Boolean) -> Unit
) : LinearLayout(context) {
    private fun dp(n: Int) = (n * resources.displayMetrics.density).roundToInt()
    private val chooser = LinearLayout(context)
    private val lock = option(true)
    private val hold = option(false)

    init {
        gravity = Gravity.CENTER_VERTICAL
        orientation = if (resources.configuration.screenWidthDp < 360 ||
            resources.configuration.fontScale > 1.15f) VERTICAL else HORIZONTAL
        val stacked = orientation == VERTICAL
        val copy = LinearLayout(context).apply {
            orientation = VERTICAL
            addView(TextView(context).apply {
                text = "修饰键模式"
                typeface = Typeface.DEFAULT_BOLD
                textSize = 14f
                setTextColor(0xFFF1F5F9.toInt())
                isAccessibilityHeading = true
            })
            addView(TextView(context).apply {
                text = "Ctrl · Shift · Alt · Win"
                textSize = 11f
                setTextColor(0xFFAAB9CE.toInt())
                setPadding(0, dp(2), 0, 0)
            })
        }
        addView(copy, LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply {
            if (stacked) bottomMargin = dp(6) else marginEnd = dp(12)
        })
        chooser.apply {
            isBaselineAligned = false
            setPadding(dp(3), dp(3), dp(3), dp(3))
            background = UiTheme.pillDrawable(UiTheme.buttonFillColor(), dp(15).toFloat())
            addView(lock, LayoutParams(0, MATCH_PARENT, 1f))
            addView(hold, LayoutParams(0, MATCH_PARENT, 1f))
        }
        addView(chooser, if (stacked) LayoutParams(MATCH_PARENT, WRAP_CONTENT)
            else LayoutParams(0, WRAP_CONTENT, 1f))
        sync(initial)
    }

    private fun option(latched: Boolean) = object : TextView(context) {
        override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(info)
            info.className = "android.widget.RadioButton"
            info.isCheckable = true
            info.isChecked = isSelected
        }
    }.apply {
        text = if (latched) "点按锁定" else "按住生效"
        contentDescription = if (latched) "点按锁定，再点一次解除" else "按住生效，松手释放"
        gravity = Gravity.CENTER
        minimumHeight = dp(48)
        textSize = 13f
        typeface = Typeface.DEFAULT_BOLD
        isFocusable = true
        setOnClickListener {
            if (!isSelected) {
                onChanged(latched)
                sync(latched)
            }
        }
    }

    fun sync(latched: Boolean) {
        fun style(button: TextView, active: Boolean) {
            button.isSelected = active
            button.setTextColor(if (active) UiTheme.onAccentText() else 0xFFCBD5E1.toInt())
            button.background = if (active)
                UiTheme.pressablePillDrawable(UiTheme.accentPrimary(), dp(12).toFloat())
            else UiTheme.pressablePillDrawable(UiTheme.buttonFillColor(), dp(12).toFloat())
        }
        style(lock, latched)
        style(hold, !latched)
    }
}
