package com.watch.gyrotouchpad.sensor

import com.watch.gyrotouchpad.model.TouchpadSettings
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * 一维 One-Euro 自适应低通滤波器：
 * - 低速 / 静止时截止频率低，强力抑制小范围手部微抖；
 * - 高速转动手腕时截止频率随变化率自动提高，保证跟手、低延迟。
 */
class OneEuroFilter1D(
    private var minCutoff: Float = 1.4f,
    private var beta: Float = 0.08f,
    private val dCutoff: Float = 2.5f
) {
    private var hasPrev = false
    private var prevFilteredX = 0f
    private var prevRawX = 0f
    private var prevDx = 0f

    fun updateParams(minCutoff: Float, beta: Float) {
        this.minCutoff = minCutoff.coerceAtLeast(0.1f)
        this.beta = beta.coerceAtLeast(0f)
    }

    fun filter(value: Float, dtSeconds: Float): Float {
        if (dtSeconds <= 0f) return prevFilteredX
        if (!hasPrev) {
            hasPrev = true
            prevRawX = value
            prevFilteredX = value
            prevDx = 0f
            return value
        }

        val dx = (value - prevRawX) / dtSeconds
        val alphaD = smoothingFactor(dtSeconds, dCutoff)
        val filteredDx = exponentialSmoothing(alphaD, dx, prevDx)

        val adaptiveCutoff = minCutoff + beta * abs(filteredDx)
        val alpha = smoothingFactor(dtSeconds, adaptiveCutoff)
        val filteredX = exponentialSmoothing(alpha, value, prevFilteredX)

        prevRawX = value
        prevFilteredX = filteredX
        prevDx = filteredDx
        return filteredX
    }

    fun reset() {
        hasPrev = false
        prevFilteredX = 0f
        prevRawX = 0f
        prevDx = 0f
    }

    private fun smoothingFactor(dt: Float, cutoffHz: Float): Float {
        val r = 2.0f * PI.toFloat() * cutoffHz * dt
        return r / (r + 1.0f)
    }

    private fun exponentialSmoothing(alpha: Float, current: Float, previous: Float): Float {
        return alpha * current + (1.0f - alpha) * previous
    }
}

data class MouseDelta(
    val dx: Int,
    val dy: Int
)

/**
 * 参考开源项目 WearMouse / AirMouse3D 升级的重力投影空鼠算法：
 * 1. 静态零偏 + 自动微漂移跟踪（消除温漂）
 * 2. 世界坐标系重力投影（Gravity-Aligned Projection）：
 *    无论手表/手机平放、45°倾斜或竖持，左右摆腕永远映射到纯水平方向，
 *    上下俯仰永远映射到纯垂直方向，彻底消除倾斜导致的斜向偏移与串轴！
 * 3. 二维径向软死区（Soft Radial Deadzone）：滤除小范围手抖且出死区无突变感
 * 4. One-Euro 自适应低通滤波：慢速稳、快速不拖尾
 * 5. 非线性指针加速曲线（慢速像素级微调，快速一甩跨全屏）+ 亚像素累加
 */
class GyroFilter(
    private val baseGainPxPerRad: Float = 860f
) {
    private val filterX = OneEuroFilter1D()
    private val filterY = OneEuroFilter1D()

    private var remainderX = 0f
    private var remainderY = 0f

    // 静止时自动收敛的微小温漂补偿
    private var autoBiasX = 0f
    private var autoBiasY = 0f
    private var autoBiasZ = 0f

    fun process(
        rawGyroX: Float,
        rawGyroY: Float,
        rawGyroZ: Float,
        dtSeconds: Float,
        settings: TouchpadSettings,
        gravityX: Float = 0f,
        gravityY: Float = 0f,
        gravityZ: Float = 9.81f,
        displayRotation: Int = 0
    ): MouseDelta {
        if (dtSeconds <= 0f || dtSeconds > 0.2f) {
            return MouseDelta(0, 0)
        }

        // 1. 零偏补偿 + 静止自动微漂移跟踪
        val bx = rawGyroX - settings.biasX
        val by = rawGyroY - settings.biasY
        val bz = rawGyroZ - settings.biasZ

        val rawMag = sqrt(bx * bx + by * by + bz * bz)
        if (rawMag < 0.03f) {
            autoBiasX += (bx - autoBiasX) * 0.015f
            autoBiasY += (by - autoBiasY) * 0.015f
            autoBiasZ += (bz - autoBiasZ) * 0.015f
        }

        val wx = bx - autoBiasX
        val wy = by - autoBiasY
        val wz = bz - autoBiasZ

        // 2. 重力投影到世界坐标系水平/垂直角速度
        val gNorm = sqrt(gravityX * gravityX + gravityY * gravityY + gravityZ * gravityZ)
        val ux: Float
        val uy: Float
        val uz: Float
        if (gNorm > 1.0f) {
            ux = gravityX / gNorm
            uy = gravityY / gNorm
            uz = gravityZ / gNorm
        } else {
            ux = 0f
            uy = 0f
            uz = 1f
        }

        // 水平左右：绕世界重力竖直轴 u 的角速度
        var vx = -(wx * ux + wy * uy + wz * uz)

        // 垂直上下：随屏幕方向（竖屏/横屏90°/180°/270°）映射设备屏幕向右方向 d，再投影到垂直于重力的水平面
        val dxRight: Float
        val dyRight: Float
        when (displayRotation) {
            1 -> { dxRight = 0f; dyRight = -1f }  // Surface.ROTATION_90
            2 -> { dxRight = -1f; dyRight = 0f }  // Surface.ROTATION_180
            3 -> { dxRight = 0f; dyRight = 1f }   // Surface.ROTATION_270
            else -> { dxRight = 1f; dyRight = 0f }
        }
        val dotDU = dxRight * ux + dyRight * uy
        val rx = dxRight - dotDU * ux
        val ry = dyRight - dotDU * uy
        val rz = -dotDU * uz
        val rNorm = sqrt(rx * rx + ry * ry + rz * rz)
        var vy = if (rNorm > 0.15f) {
            -((wx * rx + wy * ry + wz * rz) / rNorm)
        } else {
            -(wx * dxRight + wy * dyRight)
        }

        if (settings.invertX) vx = -vx
        if (settings.invertY) vy = -vy

        // 3. 根据防抖强度计算软死区与 One-Euro 参数（高频低延迟响应）
        val strength = settings.antiShakeStrength.coerceIn(0f, 1f)
        val deadzoneRadPerSec = 0.02f + strength * 0.12f // 0.02 ~ 0.14 rad/s
        val minCutoffHz = 10.0f - strength * 6.0f          // 10.0 Hz ~ 4.0 Hz
        val beta = 0.35f + (1f - strength) * 0.65f
        filterX.updateParams(minCutoff = minCutoffHz, beta = beta)
        filterY.updateParams(minCutoff = minCutoffHz, beta = beta)

        // 4. 二维径向软死区
        val mag = hypot(vx, vy)
        val deadzonedX: Float
        val deadzonedY: Float
        if (mag <= deadzoneRadPerSec) {
            deadzonedX = 0f
            deadzonedY = 0f
        } else {
            val scale = (mag - deadzoneRadPerSec) / mag
            deadzonedX = vx * scale
            deadzonedY = vy * scale
        }

        // 5. One-Euro 自适应低通滤波
        val filteredVx = filterX.filter(deadzonedX, dtSeconds)
        val filteredVy = filterY.filter(deadzonedY, dtSeconds)

        val cleanVx = if (abs(filteredVx) < 0.005f) 0f else filteredVx
        val cleanVy = if (abs(filteredVy) < 0.005f) 0f else filteredVy

        if (cleanVx == 0f && cleanVy == 0f) {
            remainderX *= 0.5f
            remainderY *= 0.5f
            return MouseDelta(0, 0)
        }

        // 6. 非线性指针加速曲线（慢速精细瞄准，快速一甩跨全屏）
        val speed = hypot(cleanVx, cleanVy)
        val accel = (0.45f + 0.75f * speed.toDouble().pow(0.65).toFloat()).coerceIn(0.45f, 2.2f)
        val gain = baseGainPxPerRad * settings.sensitivity * accel

        remainderX += cleanVx * dtSeconds * gain
        remainderY += cleanVy * dtSeconds * gain

        val intDx = remainderX.toInt().coerceIn(-127, 127)
        val intDy = remainderY.toInt().coerceIn(-127, 127)

        remainderX -= intDx
        remainderY -= intDy

        return MouseDelta(intDx, intDy)
    }

    fun reset() {
        filterX.reset()
        filterY.reset()
        remainderX = 0f
        remainderY = 0f
        autoBiasX = 0f
        autoBiasY = 0f
        autoBiasZ = 0f
    }
}
