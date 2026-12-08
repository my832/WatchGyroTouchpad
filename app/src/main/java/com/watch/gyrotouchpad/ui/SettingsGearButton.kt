package com.watch.gyrotouchpad.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.CornerPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** A steel gear with rounded teeth, a beveled face and a recessed axle. */
internal class SettingsGearButton(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val gear = Path().apply {
        for (tooth in 0 until 8) {
            for ((point, degrees) in listOf(-22.5, -14.0, -9.0, 9.0, 14.0).withIndex()) {
                val radius = if (point == 2 || point == 3) 11.7 else 9.1
                val angle = (tooth * 45.0 + degrees - 90.0) * PI / 180.0
                val x = (cos(angle) * radius).toFloat()
                val y = (sin(angle) * radius).toFloat()
                if (tooth == 0 && point == 0) moveTo(x, y) else lineTo(x, y)
            }
        }
        close()
    }

    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(13, 20, 32)
        pathEffect = CornerPathEffect(0.85f)
    }
    private val metal = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        pathEffect = CornerPathEffect(0.85f)
        shader = LinearGradient(-8f, -11f, 8f, 11f, intArrayOf(
            0xFFF7FAFF.toInt(), 0xFFC7D8E8.toInt(), 0xFF7D96B2.toInt(),
            0xFFBCD1E3.toInt(), 0xFF627891.toInt()
        ), floatArrayOf(0f, 0.28f, 0.53f, 0.74f, 1f), Shader.TileMode.CLAMP)
    }
    private val chamfer = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 0.75f
        pathEffect = CornerPathEffect(0.85f)
        shader = LinearGradient(0f, -11f, 0f, 11f, 0xFFF9FCFF.toInt(), 0xFF40556F.toInt(), Shader.TileMode.CLAMP)
    }
    private val axle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(0f, -4.4f, 0f, 4.4f, 0xFF101B2A.toInt(), 0xFF526B86.toInt(), Shader.TileMode.CLAMP)
    }
    private val axleBevel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 0.85f
        shader = LinearGradient(0f, -4.8f, 0f, 4.8f, 0xFF506882.toInt(), 0xFFE3EDF6.toInt(), Shader.TileMode.CLAMP)
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val size = minOf(density, minOf(width, height) / 28f)
        val save = canvas.save()
        canvas.translate(width * 0.5f, height * 0.5f + if (isPressed) 0.7f * density else 0f)
        canvas.scale(size, size)
        canvas.translate(0f, if (isPressed) 0.7f else 1.6f)
        canvas.drawPath(gear, shadow)
        canvas.translate(0f, if (isPressed) -0.7f else -1.6f)
        canvas.drawPath(gear, metal)
        canvas.drawPath(gear, chamfer)
        canvas.drawCircle(0f, 0f, 4.35f, axle)
        canvas.drawCircle(0f, 0f, 4.55f, axleBevel)
        canvas.restoreToCount(save)
    }
}
