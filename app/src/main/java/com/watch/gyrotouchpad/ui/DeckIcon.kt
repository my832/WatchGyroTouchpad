package com.watch.gyrotouchpad.ui

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable

/** A consistent, density-independent set of six navigation glyphs. */
class DeckIcon(private val page: Int, sizePx: Int, color: Int) : Drawable() {
    private val size = sizePx
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).also {
        it.color = color
        it.style = Paint.Style.STROKE
        it.strokeWidth = 1.75f
        it.strokeCap = Paint.Cap.ROUND
        it.strokeJoin = Paint.Join.ROUND
    }
    private val outline = Path()
    init { setBounds(0, 0, sizePx, sizePx) }
    fun tint(color: Int) { pen.color = color; invalidateSelf() }

    override fun draw(c: Canvas) {
        val state = c.save()
        c.translate(bounds.left.toFloat(), bounds.top.toFloat())
        c.scale(bounds.width() / 24f, bounds.height() / 24f)
        when (page) {
            0 -> {
                c.drawRoundRect(2f, 4f, 22f, 20f, 3.5f, 3.5f, pen)
                c.drawLine(2f, 15f, 22f, 15f, pen)
                c.drawLine(12f, 15f, 12f, 20f, pen)
            }
            1 -> {
                c.drawRoundRect(6f, 2f, 18f, 22f, 4f, 4f, pen)
                c.drawCircle(12f, 9f, 2.5f, pen)
                c.drawLine(10f, 16f, 14f, 16f, pen)
            }
            2 -> {
                c.drawRoundRect(2f, 4f, 22f, 17f, 2f, 2f, pen)
                c.drawLine(12f, 17f, 12f, 21f, pen)
                c.drawLine(8f, 21f, 16f, 21f, pen)
                outline.reset()
                outline.moveTo(10f, 8f); outline.lineTo(14.5f, 10.5f); outline.lineTo(10f, 13f)
                outline.close(); c.drawPath(outline, pen)
            }
            3 -> {
                c.drawRoundRect(1.8f, 4.5f, 22.2f, 19.5f, 2.8f, 2.8f, pen)
                for (i in 0..3) for (j in 0..1) c.drawPoint(6f + i * 4, 8.5f + 3.2f * j, pen)
                c.drawLine(8f, 15.5f, 16f, 15.5f, pen)
            }
            4 -> {
                outline.reset()
                outline.moveTo(7f, 6f); outline.lineTo(17f, 6f)
                outline.cubicTo(21f, 6f, 22.5f, 15f, 21.5f, 18f)
                outline.cubicTo(20f, 21f, 17.5f, 17f, 16f, 15.5f)
                outline.lineTo(8f, 15.5f)
                outline.cubicTo(6.5f, 17f, 4f, 21f, 2.5f, 18f)
                outline.cubicTo(1.5f, 15f, 3f, 6f, 7f, 6f)
                c.drawPath(outline, pen)
                c.drawLine(5.5f, 10.8f, 9.5f, 10.8f, pen)
                c.drawLine(7.5f, 8.8f, 7.5f, 12.8f, pen)
                c.drawPoint(15f, 11.5f, pen); c.drawPoint(17.4f, 9.5f, pen)
            }
            else -> {
                c.drawRoundRect(3f, 3f, 10f, 10f, 2f, 2f, pen)
                c.drawRoundRect(14f, 3f, 21f, 10f, 2f, 2f, pen)
                c.drawRoundRect(3f, 14f, 10f, 21f, 2f, 2f, pen)
                c.drawLine(14f, 17.5f, 21f, 17.5f, pen)
                c.drawLine(17.5f, 14f, 17.5f, 21f, pen)
            }
        }
        c.restoreToCount(state)
    }
    override fun getIntrinsicWidth() = size
    override fun getIntrinsicHeight() = size
    override fun setAlpha(alpha: Int) { pen.alpha = alpha; invalidateSelf() }
    override fun setColorFilter(filter: ColorFilter?) { pen.colorFilter = filter; invalidateSelf() }
    @Deprecated("Android drawable compatibility") override fun getOpacity() = PixelFormat.TRANSLUCENT
}
