package com.watch.gyrotouchpad.sensor

import com.watch.gyrotouchpad.model.TouchpadSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sin

class GyroFilterTest {

    @Test
    fun smallHandTremorIsCompletelySuppressed() {
        val filter = GyroFilter()
        val settings = TouchpadSettings(sensitivity = 1.0f, antiShakeStrength = 0.5f)
        val dt = 0.01f // 100 Hz

        var totalMoveX = 0
        var totalMoveY = 0
        // 模拟 6Hz 小幅度手抖（峰值 0.06 rad/s，位于中档防抖死区 0.08 rad/s 内）
        for (i in 0 until 200) {
            val t = i * dt
            val tremorX = (0.055 * sin(2 * Math.PI * 6.0 * t)).toFloat()
            val tremorZ = (0.055 * sin(2 * Math.PI * 6.5 * t + 1.0)).toFloat()
            val delta = filter.process(
                rawGyroX = tremorX,
                rawGyroY = 0f,
                rawGyroZ = tremorZ,
                dtSeconds = dt,
                settings = settings
            )
            totalMoveX += abs(delta.dx)
            totalMoveY += abs(delta.dy)
        }

        assertEquals(0, totalMoveX)
        assertEquals(0, totalMoveY)
    }

    @Test
    fun intentionalWristRotationMovesCursorAndScalesWithSensitivity() {
        val lowSensFilter = GyroFilter()
        val highSensFilter = GyroFilter()
        val lowSettings = TouchpadSettings(sensitivity = 0.5f, antiShakeStrength = 0.5f)
        val highSettings = TouchpadSettings(sensitivity = 2.0f, antiShakeStrength = 0.5f)
        val dt = 0.01f

        var lowTotalX = 0
        var highTotalX = 0
        // 模拟稳定向右摆腕（rawGyroZ = -1.2 rad/s，持续 0.5 秒）
        for (i in 0 until 50) {
            lowTotalX += lowSensFilter.process(0f, 0f, -1.2f, dt, lowSettings).dx
            highTotalX += highSensFilter.process(0f, 0f, -1.2f, dt, highSettings).dx
        }

        assertTrue("低灵敏度应产生正向移动", lowTotalX > 50)
        assertTrue("高灵敏度移动距离应显著大于低灵敏度", highTotalX > lowTotalX * 3)
    }

    @Test
    fun biasCalibrationRemovesConstantDrift() {
        val filter = GyroFilter()
        val settings = TouchpadSettings(
            sensitivity = 1.5f,
            antiShakeStrength = 0.2f,
            biasX = 0.15f,
            biasY = 0f,
            biasZ = -0.18f
        )
        val dt = 0.01f

        var totalAbsMove = 0
        for (i in 0 until 100) {
            val delta = filter.process(0.15f, 0f, -0.18f, dt, settings)
            totalAbsMove += abs(delta.dx) + abs(delta.dy)
        }

        assertEquals(0, totalAbsMove)
    }

    @Test
    fun invertAxesFlipsCursorDirection() {
        val normalFilter = GyroFilter()
        val invertedFilter = GyroFilter()
        val normal = TouchpadSettings(sensitivity = 1.0f, antiShakeStrength = 0.2f, invertX = false, invertY = false)
        val inverted = normal.copy(invertX = true, invertY = true)
        val dt = 0.01f

        var normalX = 0
        var normalY = 0
        var invX = 0
        var invY = 0
        for (i in 0 until 30) {
            val d1 = normalFilter.process(-1.0f, 0f, -1.0f, dt, normal)
            val d2 = invertedFilter.process(-1.0f, 0f, -1.0f, dt, inverted)
            normalX += d1.dx
            normalY += d1.dy
            invX += d2.dx
            invY += d2.dy
        }

        assertTrue(normalX > 0 && normalY > 0)
        assertEquals(-normalX, invX)
        assertEquals(-normalY, invY)
    }

    @Test
    fun tilted45DegreeHorizontalPanProducesPureHorizontalMovement() {
        val filter = GyroFilter()
        val settings = TouchpadSettings(sensitivity = 1.0f, antiShakeStrength = 0.2f)
        val dt = 0.01f
        // 设备 45° 自然倾斜握持：重力向量为 (0, 6.94, 6.94)
        val g = 6.936f
        // 纯水平向右摆动（绕世界竖直轴旋转）：角速度与重力同向反号 (0, -0.85, -0.85)
        var totalX = 0
        var totalY = 0
        for (i in 0 until 40) {
            val d = filter.process(
                rawGyroX = 0f,
                rawGyroY = -0.85f,
                rawGyroZ = -0.85f,
                dtSeconds = dt,
                settings = settings,
                gravityX = 0f,
                gravityY = g,
                gravityZ = g
            )
            totalX += d.dx
            totalY += d.dy
        }

        assertTrue("45° 倾斜水平摆动应产生明显水平位移", totalX > 100)
        assertEquals("45° 倾斜水平摆动不应产生垂直串轴", 0, totalY)
    }

    @Test
    fun landscapeRotationMapsPitchToVerticalMovement() {
        val rot90Filter = GyroFilter()
        val rot270Filter = GyroFilter()
        val settings = TouchpadSettings(sensitivity = 1.0f, antiShakeStrength = 0.2f)
        val dt = 0.01f

        var rot90Y = 0
        var rot270Y = 0
        for (i in 0 until 30) {
            rot90Y += rot90Filter.process(
                rawGyroX = 0f,
                rawGyroY = -1.2f,
                rawGyroZ = 0f,
                dtSeconds = dt,
                settings = settings,
                displayRotation = 1
            ).dy
            rot270Y += rot270Filter.process(
                rawGyroX = 0f,
                rawGyroY = 1.2f,
                rawGyroZ = 0f,
                dtSeconds = dt,
                settings = settings,
                displayRotation = 3
            ).dy
        }

        assertTrue("ROTATION_90 横屏抬头应使光标上移 (dy < 0)", rot90Y < -100)
        assertTrue("ROTATION_270 横屏抬头应使光标上移 (dy < 0)", rot270Y < -100)
    }
}
