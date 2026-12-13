package com.watch.gyrotouchpad.ui

import android.annotation.TargetApi
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.view.View

/**
 * Draws and refracts the same procedural background. Sampling only the theme background
 * keeps keyboard labels out of the glass and avoids taking a screenshot on each frame.
 */
@TargetApi(33)
internal class LiquidGlassSurface(refract: Boolean) {
    private val shader = RuntimeShader(BACKDROP + if (refract) LENS else BACKGROUND)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.shader = this@LiquidGlassSurface.shader }
    private val viewPosition = IntArray(2)
    private val backgroundPosition = IntArray(2)

    fun drawBackground(canvas: Canvas, left: Float, top: Float, width: Float, height: Float) {
        shader.setFloatUniform("origin", left, top)
        shader.setFloatUniform("viewport", width, height)
        canvas.drawRect(left, top, left + width, top + height, paint)
    }

    fun drawLens(canvas: Canvas, view: View, frame: RectF, radius: Float, density: Float): Boolean {
        if (!canvas.isHardwareAccelerated || frame.width() <= 0f || frame.height() <= 0f) return false

        var ancestor = view.parent
        while (ancestor is View && ancestor !is PhoneRemotePanel) ancestor = ancestor.parent
        val backdrop = ancestor as? View ?: view.rootView
        if (backdrop.width <= 0 || backdrop.height <= 0) return false

        view.getLocationInWindow(viewPosition)
        backdrop.getLocationInWindow(backgroundPosition)
        shader.setFloatUniform("origin",
            (backgroundPosition[0] - viewPosition[0]).toFloat(),
            (backgroundPosition[1] - viewPosition[1]).toFloat()
        )
        shader.setFloatUniform("viewport", backdrop.width.toFloat(), backdrop.height.toFloat())
        shader.setFloatUniform("center", frame.centerX(), frame.centerY())
        shader.setFloatUniform("halfSize", frame.width() * 0.5f, frame.height() * 0.5f)
        shader.setFloatUniform("corner", radius)
        shader.setFloatUniform("density", density)
        canvas.drawRoundRect(frame, radius, radius, paint)
        return true
    }

    private companion object {
        private const val BACKDROP = """
            uniform float2 origin;
            uniform float2 viewport;

            float3 ambient(float2 pixel) {
                float2 uv = clamp((pixel - origin) / viewport, 0.0, 1.0);
                float2 cool = (uv - float2(0.13, 0.17)) * float2(1.35, 1.65);
                float2 warm = (uv - float2(0.87, 0.79)) * float2(1.55, 1.45);
                float3 base = mix(float3(0.070, 0.074, 0.085), float3(0.034, 0.036, 0.043), uv.y);
                return base + float3(0.047, 0.058, 0.073) * exp(-5.0 * dot(cool, cool))
                            + float3(0.036, 0.031, 0.052) * exp(-5.0 * dot(warm, warm));
            }
        """

        private const val BACKGROUND = """
            half4 main(float2 pixel) {
                return half4(ambient(pixel), 1.0);
            }
        """

        private const val LENS = """
            uniform float2 center;
            uniform float2 halfSize;
            uniform float corner;
            uniform float density;

            half4 main(float2 pixel) {
                float2 local = pixel - center;
                float2 q = abs(local) - (halfSize - corner);
                float distanceToEdge = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - corner;
                float2 normal = max(q, 0.0) * sign(local);
                normal = normal / max(length(normal), 0.001);
                float bevel = 1.0 - smoothstep(0.0, 13.0 * density, -distanceToEdge);
                float2 samplePoint = pixel - normal * (bevel * bevel * 18.0 * density);
                float2 blur = float2(10.0, 6.0) * density;
                float2 crossBlur = float2(-blur.y, blur.x);
                float3 glass = 0.32 * ambient(samplePoint) +
                    0.17 * (ambient(samplePoint + blur) + ambient(samplePoint - blur)
                          + ambient(samplePoint + crossBlur) + ambient(samplePoint - crossBlur));
                float vertical = clamp(0.5 + local.y / (2.0 * halfSize.y), 0.0, 1.0);
                float lighting = clamp(dot(normal, float2(-0.55, -0.83)), 0.0, 1.0);
                glass = mix(glass, float3(0.13, 0.14, 0.16), 0.28);
                glass += (1.0 - vertical) * 0.035 + bevel * bevel * (0.025 + 0.12 * lighting);
                return half4(glass, 1.0);
            }
        """
    }
}
