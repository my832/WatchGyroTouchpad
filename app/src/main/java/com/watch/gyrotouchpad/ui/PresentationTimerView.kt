package com.watch.gyrotouchpad.ui

import android.app.AlertDialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import com.watch.gyrotouchpad.model.PresentationClock
import kotlin.math.roundToInt

/** Local-only speaking timer. The small-screen layout leaves the slide keys within thumb reach. */
class PresentationTimerView(
    context: Context,
    private val watch: Boolean,
    private val clock: PresentationClock,
    private val onCue: () -> Unit
) : LinearLayout(context) {
    private fun dp(size: Int) = (size * resources.displayMetrics.density).roundToInt()
    private var ready = false
    private val time = label(if (watch) 16 else 23, true)
    private val target = label(if (watch) 10 else 12, false)
    private val play = label(if (watch) 11 else 13, true)
    private val reset = label(if (watch) 11 else 13, false)
    private val beat = Runnable { render() }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val margin = if (watch) 3 else 7
        setPadding(dp(if (watch) 4 else 14), dp(margin), dp(margin), dp(margin))
        background = UiTheme.pillDrawable(UiTheme.cardFillColor(), dp(18).toFloat(), UiTheme.hairlineColor())
        val labels = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            addView(time, LayoutParams(-1, 0, 1.5f))
            addView(target, LayoutParams(-1, 0, 1f))
            setOnClickListener { pickTarget() }
            contentDescription = "选择演示目标时长"
        }
        time.typeface = Typeface.MONOSPACE
        target.setTextColor(0xffaabbd1.toInt())
        addView(labels, LayoutParams(0, -1, 1f))
        addView(play, LayoutParams(dp(if (watch) 42 else 76), -1))
        reset.text = "重置"
        reset.background = UiTheme.pressablePillDrawable(UiTheme.buttonFillColor(), dp(13).toFloat())
        addView(reset, LayoutParams(dp(if (watch) 40 else 62), -1).apply { marginStart = dp(margin) })
        play.setOnClickListener { clock.toggle(SystemClock.elapsedRealtime()); render() }
        reset.setOnClickListener { clock.reset(); render() }
        ready = true
        render()
    }

    private fun label(size: Int, bold: Boolean) = TextView(context).apply {
        gravity = Gravity.CENTER
        includeFontPadding = false
        maxLines = 1
        if (bold) typeface = Typeface.DEFAULT_BOLD
        setTextColor(Color.WHITE)
        setAutoSizeTextTypeUniformWithConfiguration(9, size, 1, TypedValue.COMPLEX_UNIT_SP)
    }

    private fun pickTarget() {
        val minutes = intArrayOf(0, 3, 5, 10, 15, 20, 30, 45, 60)
        val options = minutes.map { if (it == 0) "仅计时" else it.toString() + " 分钟" }.toTypedArray()
        AlertDialog.Builder(context)
            .setTitle("演示时长")
            .setSingleChoiceItems(options, minutes.indexOf(clock.targetMinutes)) { dialog, index ->
                clock.setTarget(minutes[index]); dialog.dismiss(); render()
            }.show()
    }

    private fun render() {
        if (!ready) return
        removeCallbacks(beat)
        val now = SystemClock.elapsedRealtime()
        val reached = clock.reached(now)
        time.text = clock.display(now)
        time.setTextColor(if (reached) 0xffffbd5a.toInt() else Color.WHITE)
        val limit = clock.targetMinutes
        target.text = when {
            reached -> "已到时"
            limit > 0 -> limit.toString() + " 分钟  ›"
            watch -> "目标  ›"
            else -> "设定时长  ›"
        }
        val display = if (clock.running) "暂停" else if (clock.elapsed(now) == 0L) "计时" else "继续"
        if (play.text.toString() != display) {
            play.text = display
            play.setTextColor(if (clock.running) Color.WHITE else UiTheme.onAccentText())
            play.background = UiTheme.pressablePillDrawable(
                if (clock.running) UiTheme.buttonFillColor() else UiTheme.accentPrimary(), dp(13).toFloat())
        }
        if (isShown && windowVisibility == VISIBLE && clock.running) {
            if (clock.consumeCue(now)) onCue()
            postDelayed(beat, 1000L - clock.elapsed(now) % 1000L)
        }
    }

    override fun onVisibilityAggregated(visible: Boolean) {
        super.onVisibilityAggregated(visible)
        if (ready) {
            if (visible) render() else removeCallbacks(beat)
        }
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(beat)
        super.onDetachedFromWindow()
    }
}
