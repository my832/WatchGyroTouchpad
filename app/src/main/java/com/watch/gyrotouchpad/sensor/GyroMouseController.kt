package com.watch.gyrotouchpad.sensor

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.view.Surface
import android.view.WindowManager
import com.watch.gyrotouchpad.model.TouchpadSettings

/**
 * 陀螺仪 + 重力传感器融合控制器：
 * - 同时监听 TYPE_GYROSCOPE 与 TYPE_GRAVITY（无独立重力传感器时自动回退至低通加速度计）
 * - 将手腕/手机转动投影到世界坐标系水平/垂直轴，消除任意握持角度带来的斜向漂移
 */
class GyroMouseController(
    context: Context,
    private val onMouseMove: (dx: Int, dy: Int) -> Unit,
    private val onCalibrationProgress: ((progress: Float) -> Unit)? = null,
    private val onCalibrationComplete: ((biasX: Float, biasY: Float, biasZ: Float) -> Unit)? = null
) : SensorEventListener {

    private val appContext = context
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val gyroSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private val gravitySensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY)
    private val accelSensor: Sensor? =
        if (gravitySensor == null) sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) else null

    private val gyroFilter = GyroFilter()

    @Volatile
    var settings: TouchpadSettings = TouchpadSettings()

    @Volatile
    private var isTracking = false

    @Volatile
    private var isCalibrating = false

    private var lastTimestampNs: Long = 0L

    // 当前重力向量（默认假设平放，收到传感器帧后实时更新）
    private var gravX = 0f
    private var gravY = 0f
    private var gravZ = 9.81f
    private var hasGravityInit = false

    private var calibCount = 0
    private var sumX = 0.0
    private var sumY = 0.0
    private var sumZ = 0.0

    @Volatile
    private var freezeUntilMs: Long = 0L

    /**
     * 点击屏幕瞬间短暂冻结陀螺仪位移，防止手指敲击手表/手机造成光标抖动，
     * 确保单击点得准、双击左键 100% 触发！
     */
    fun freezeBriefly(durationMs: Long = 85L) {
        freezeUntilMs = System.currentTimeMillis() + durationMs
    }

    val hasGyroscope: Boolean
        get() = gyroSensor != null

    fun startTracking() {
        if (isTracking || gyroSensor == null) return
        isTracking = true
        lastTimestampNs = 0L
        hasGravityInit = false
        gyroFilter.reset()
        sensorManager.registerListener(this, gyroSensor, 5000)
        gravitySensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        } ?: accelSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
    }

    fun stopTracking() {
        if (!isTracking) return
        isTracking = false
        if (!isCalibrating) {
            sensorManager.unregisterListener(this)
        }
        gyroFilter.reset()
        lastTimestampNs = 0L
    }

    fun startCalibration() {
        if (gyroSensor == null || isCalibrating) return
        isCalibrating = true
        calibCount = 0
        sumX = 0.0
        sumY = 0.0
        sumZ = 0.0
        onCalibrationProgress?.invoke(0f)
        if (!isTracking) {
            sensorManager.registerListener(this, gyroSensor, SensorManager.SENSOR_DELAY_FASTEST)
        }
    }

    fun release() {
        isTracking = false
        isCalibrating = false
        sensorManager.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_GRAVITY -> {
                gravX = event.values[0]
                gravY = event.values[1]
                gravZ = event.values[2]
                hasGravityInit = true
            }

            Sensor.TYPE_ACCELEROMETER -> {
                // 低通滤波提取重力方向，滤除手部线加速度干扰
                if (!hasGravityInit) {
                    gravX = event.values[0]
                    gravY = event.values[1]
                    gravZ = event.values[2]
                    hasGravityInit = true
                } else {
                    val alpha = 0.15f
                    gravX += alpha * (event.values[0] - gravX)
                    gravY += alpha * (event.values[1] - gravY)
                    gravZ += alpha * (event.values[2] - gravZ)
                }
            }

            Sensor.TYPE_GYROSCOPE -> handleGyroEvent(event)
        }
    }

    private fun handleGyroEvent(event: SensorEvent) {
        val rawX = event.values[0]
        val rawY = event.values[1]
        val rawZ = event.values[2]

        if (isCalibrating) {
            sumX += rawX
            sumY += rawY
            sumZ += rawZ
            calibCount++
            onCalibrationProgress?.invoke(calibCount.toFloat() / CALIBRATION_SAMPLES)

            if (calibCount >= CALIBRATION_SAMPLES) {
                isCalibrating = false
                if (!isTracking) {
                    sensorManager.unregisterListener(this)
                }
                val bx = (sumX / calibCount).toFloat()
                val by = (sumY / calibCount).toFloat()
                val bz = (sumZ / calibCount).toFloat()
                onCalibrationComplete?.invoke(bx, by, bz)
            }
            return
        }

        if (!isTracking) return

        if (lastTimestampNs == 0L) {
            lastTimestampNs = event.timestamp
            return
        }

        val dtSeconds = (event.timestamp - lastTimestampNs) * 1e-9f
        lastTimestampNs = event.timestamp

        if (System.currentTimeMillis() < freezeUntilMs) {
            return
        }

        val delta = gyroFilter.process(
            rawGyroX = rawX,
            rawGyroY = rawY,
            rawGyroZ = rawZ,
            dtSeconds = dtSeconds,
            settings = settings,
            gravityX = gravX,
            gravityY = gravY,
            gravityZ = gravZ,
            displayRotation = currentDisplayRotation()
        )

        if (delta.dx != 0 || delta.dy != 0) {
            onMouseMove(delta.dx, delta.dy)
        }
    }

    private fun currentDisplayRotation(): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { appContext.display?.rotation }.getOrNull()?.let { return it }
        }
        @Suppress("DEPRECATION")
        return runCatching { windowManager?.defaultDisplay?.rotation }.getOrNull() ?: Surface.ROTATION_0
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    companion object {
        private const val CALIBRATION_SAMPLES = 60
    }
}
