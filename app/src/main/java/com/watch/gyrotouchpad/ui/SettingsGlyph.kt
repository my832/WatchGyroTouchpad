package com.watch.gyrotouchpad.ui

import android.content.Context
import android.graphics.*
import android.view.View
import android.widget.*

internal open class SettingsGlyph(context: Context, private val shape: Path, tint: Int) : View(context) {
    constructor(context: Context, path: String, tint: Int) : this(context, Path().apply {
        for (part in path.split(";")) {
            val pts = part.split(" ").map { it.toFloat() }
            moveTo(pts[0], pts[1])
            for (i in 2 until pts.size step 2) lineTo(pts[i], pts[i + 1])
        }
    }, tint)
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 1.8f
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = tint
    }
    override fun onDraw(canvas: Canvas) {
        val scale = minOf(width, height) / 38f
        canvas.save()
        canvas.translate(width / 2f, height / 2f)
        canvas.scale(scale, scale)
        canvas.translate(-12f, -12f)
        canvas.drawPath(shape, ink)
        canvas.restore()
    }
}

internal fun View.styleSettingsControls() {
    val accent = UiTheme.accentText()
    val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
    val density = resources.displayMetrics.density
    when (this) {
        is Switch -> {
            thumbTintList = android.content.res.ColorStateList(states, intArrayOf(Color.WHITE, 0xffb3bfd1.toInt()))
            trackTintList = android.content.res.ColorStateList(states, intArrayOf(accent, 0xff485160.toInt()))
            minimumHeight = (42 * density).toInt()
            (parent as? LinearLayout)?.let { row ->
                row.setOnClickListener { toggle() }
                row.background = UiTheme.pressablePillDrawable(Color.TRANSPARENT, 10*density)
            }
        }
        is SeekBar -> {
            thumbTintList = android.content.res.ColorStateList.valueOf(accent)
            progressTintList = thumbTintList
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(0xff384150.toInt())
            minimumHeight = (40*density).toInt()
        }
        is android.view.ViewGroup -> for (i in 0 until childCount) getChildAt(i).styleSettingsControls()
        is TextView -> if (isClickable && background != null) {
            foreground = android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x32ffffff),
                null, android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = 12*density
                    setColor(Color.WHITE)
                })
        }
    }
}
