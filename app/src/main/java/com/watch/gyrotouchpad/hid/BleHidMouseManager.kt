package com.watch.gyrotouchpad.hid

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.bluetooth.le.BluetoothLeAdvertiser
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import android.os.SystemClock
import com.watch.gyrotouchpad.model.HidDeviceType
import java.util.UUID
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors

sealed class BleHidState {
    data object Unsupported : BleHidState()
    data object PermissionRequired : BleHidState()
    data object BluetoothOff : BleHidState()
    data object Starting : BleHidState()
    data object Advertising : BleHidState()
    data class Connected(val hostName: String) : BleHidState()
    data class Error(val message: String) : BleHidState()
}

/**
 * 基于开源项目 kshoji/BLE-HID-Peripheral-for-Android 与 WowMouse 架构实现的
 * 标准 BLE HID over GATT (HOGP, UUID 0x1812) 鼠标外设：
 *
 * 优势：直接基于标准 Android BluetoothGattServer + BluetoothLeAdvertiser，
 * 不依赖系统是否开放经典蓝牙 HidDeviceService，可在 OPPO Watch 3 Pro 等
 * ColorOS Watch 手表及任意 Android 9+ 手机上作为标准无线鼠标被电脑/手机搜索并配对。
 */
class BleHidMouseManager(
    private val context: Context,
    private val onStateChanged: (BleHidState) -> Unit
) {

    private val bluetoothManager =
        context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val bluetoothAdapter: BluetoothAdapter? = bluetoothManager?.adapter
    private val mainHandler = Handler(Looper.getMainLooper())
    private val sendExecutor = Executors.newSingleThreadExecutor()

    private val moveLock = Any()
    private var pendingDx = 0
    private var pendingDy = 0
    private var lastMoveSendMs = 0L
    private var moveFlushScheduled = false
    private val flushMoveRunnable = Runnable { flushCoalescedMove(fromTimer = true) }

    private var gattServer: BluetoothGattServer? = null
    private var advertiser: BluetoothLeAdvertiser? = null
    private var mouseReportCharacteristic: BluetoothGattCharacteristic? = null
    private var keyboardReportCharacteristic: BluetoothGattCharacteristic? = null
    private var mediaReportCharacteristic: BluetoothGattCharacteristic? = null
    private var gamepadReportCharacteristic: BluetoothGattCharacteristic? = null
    private var touchReportCharacteristic: BluetoothGattCharacteristic? = null

    private val subscribedDevices = CopyOnWriteArraySet<BluetoothDevice>()
    private val connectedDevices = CopyOnWriteArraySet<BluetoothDevice>()

    @Volatile
    var deviceType: HidDeviceType = HidDeviceType.COMBO_KB_MOUSE

    @Volatile
    private var currentButtonMask: Int = 0
    private var leftReleaseRunnable: Runnable? = null
    private var pendingLeftDownRunnable: Runnable? = null

    @Volatile
    private var protocolMode: Byte = 0x01 // 0x01 = Report Protocol

    @Volatile
    var currentState: BleHidState = BleHidState.Starting
        private set

    private var pendingServices: ArrayDeque<BluetoothGattService> = ArrayDeque()
    private var isAdvertising = false

    private fun postState(state: BleHidState) {
        currentState = state
        mainHandler.post { onStateChanged(state) }
    }

    fun hasBlePermissions(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) ==
                PackageManager.PERMISSION_GRANTED &&
                context.checkSelfPermission(Manifest.permission.BLUETOOTH_ADVERTISE) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private val advertiseCallback = object : AdvertiseCallback() {
        override fun onStartSuccess(settingsInEffect: AdvertiseSettings?) {
            isAdvertising = true
            if (connectedDevices.isEmpty()) {
                postState(BleHidState.Advertising)
            }
        }

        override fun onStartFailure(errorCode: Int) {
            isAdvertising = false
            postState(BleHidState.Error("BLE 广播失败 (code=$errorCode)"))
        }
    }

    private val gattCallback = object : BluetoothGattServerCallback() {
        @SuppressLint("MissingPermission")
        override fun onServiceAdded(status: Int, service: BluetoothGattService?) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                postState(BleHidState.Error("添加 GATT 服务失败 ($status)"))
                return
            }
            addNextServiceOrAdvertise()
        }

        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) {
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    connectedDevices.add(device)
                    postState(BleHidState.Connected(safeDeviceName(device)))
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    connectedDevices.remove(device)
                    subscribedDevices.remove(device)
                    if (connectedDevices.isEmpty()) {
                        clearPendingMove()
                        postState(if (isAdvertising) BleHidState.Advertising else BleHidState.Starting)
                    } else {
                        postState(BleHidState.Connected(safeDeviceName(connectedDevices.first())))
                    }
                }
            }
        }

        @SuppressLint("MissingPermission")
        override fun onCharacteristicReadRequest(
            device: BluetoothDevice,
            requestId: Int,
            offset: Int,
            characteristic: BluetoothGattCharacteristic
        ) {
            val data = when (characteristic.uuid) {
                UUID_HID_INFORMATION -> HID_INFO_BYTES
                UUID_REPORT_MAP -> HidKeyMapper.descriptorFor(deviceType)
                UUID_PROTOCOL_MODE -> byteArrayOf(protocolMode)
                UUID_REPORT -> when {
                    characteristic === keyboardReportCharacteristic -> ByteArray(8)
                    characteristic === mediaReportCharacteristic -> ByteArray(2)
                    characteristic === gamepadReportCharacteristic -> ByteArray(3)
                    characteristic === touchReportCharacteristic -> ByteArray(7)
                    else -> ByteArray(4)
                }
                UUID_BATTERY_LEVEL -> byteArrayOf(100)
                UUID_PNP_ID -> PNP_ID_BYTES
                UUID_MANUFACTURER_NAME -> "WatchGyro".toByteArray()
                else -> ByteArray(0)
            }
            val sliced = if (offset >= data.size) ByteArray(0) else data.copyOfRange(offset, data.size)
            gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, sliced)
        }

        @SuppressLint("MissingPermission")
        override fun onCharacteristicWriteRequest(
            device: BluetoothDevice,
            requestId: Int,
            characteristic: BluetoothGattCharacteristic,
            preparedWrite: Boolean,
            responseNeeded: Boolean,
            offset: Int,
            value: ByteArray?
        ) {
            if (characteristic.uuid == UUID_PROTOCOL_MODE && value != null && value.isNotEmpty()) {
                protocolMode = value[0]
            }
            if (responseNeeded) {
                gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, value)
            }
        }

        @SuppressLint("MissingPermission")
        override fun onDescriptorReadRequest(
            device: BluetoothDevice,
            requestId: Int,
            offset: Int,
            descriptor: BluetoothGattDescriptor
        ) {
            val data = when (descriptor.uuid) {
                UUID_CCCD -> {
                    if (subscribedDevices.contains(device)) {
                        BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                    } else {
                        BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE
                    }
                }
                UUID_REPORT_REF -> {
                    val reportId = when {
                        descriptor.characteristic === keyboardReportCharacteristic -> HidKeyMapper.REPORT_ID_KEYBOARD
                        descriptor.characteristic === mediaReportCharacteristic -> HidKeyMapper.REPORT_ID_MEDIA
                        descriptor.characteristic === gamepadReportCharacteristic -> HidKeyMapper.REPORT_ID_GAMEPAD
                        descriptor.characteristic === touchReportCharacteristic -> HidKeyMapper.REPORT_ID_TOUCH
                        else -> HidKeyMapper.REPORT_ID_MOUSE
                    }
                    byteArrayOf(reportId.toByte(), 0x01)
                }
                else -> ByteArray(0)
            }
            val sliced = if (offset >= data.size) ByteArray(0) else data.copyOfRange(offset, data.size)
            gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, sliced)
        }

        @SuppressLint("MissingPermission")
        override fun onDescriptorWriteRequest(
            device: BluetoothDevice,
            requestId: Int,
            descriptor: BluetoothGattDescriptor,
            preparedWrite: Boolean,
            responseNeeded: Boolean,
            offset: Int,
            value: ByteArray?
        ) {
            if (descriptor.uuid == UUID_CCCD && value != null) {
                if (value.contentEquals(BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)) {
                    subscribedDevices.add(device)
                    connectedDevices.add(device)
                    postState(BleHidState.Connected(safeDeviceName(device)))
                } else {
                    subscribedDevices.remove(device)
                }
            }
            if (responseNeeded) {
                gattServer?.sendResponse(device, requestId, BluetoothGatt.GATT_SUCCESS, offset, value)
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun start() {
        val manager = bluetoothManager
        val adapter = bluetoothAdapter
        if (manager == null || adapter == null) {
            postState(BleHidState.Unsupported)
            return
        }
        if (!hasBlePermissions()) {
            postState(BleHidState.PermissionRequired)
            return
        }
        if (!adapter.isEnabled) {
            postState(BleHidState.BluetoothOff)
            return
        }

        val leAdv = adapter.bluetoothLeAdvertiser
        if (leAdv == null) {
            postState(BleHidState.Unsupported)
            return
        }
        advertiser = leAdv

        if (gattServer != null && isAdvertising) {
            if (connectedDevices.isEmpty()) {
                postState(BleHidState.Advertising)
            }
            return
        }

        stop()
        postState(BleHidState.Starting)

        val server = try {
            manager.openGattServer(context, gattCallback)
        } catch (_: SecurityException) {
            postState(BleHidState.PermissionRequired)
            return
        }
        if (server == null) {
            postState(BleHidState.Unsupported)
            return
        }
        gattServer = server

        pendingServices = ArrayDeque(
            listOf(
                buildDeviceInfoService(),
                buildBatteryService(),
                buildHidService()
            )
        )
        addNextServiceOrAdvertise()
    }

    @SuppressLint("MissingPermission")
    private fun addNextServiceOrAdvertise() {
        val server = gattServer ?: return
        if (pendingServices.isNotEmpty()) {
            val next = pendingServices.removeFirst()
            try {
                server.addService(next)
            } catch (_: SecurityException) {
                postState(BleHidState.PermissionRequired)
            }
            return
        }
        startAdvertising()
    }

    @SuppressLint("MissingPermission")
    private fun startAdvertising() {
        val adv = advertiser ?: return
        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
            .setConnectable(true)
            .setTimeout(0)
            .build()

        val data = AdvertiseData.Builder()
            .setIncludeDeviceName(false)
            .setIncludeTxPowerLevel(false)
            .addServiceUuid(ParcelUuid(UUID_SERVICE_HID))
            .build()

        val scanResponse = AdvertiseData.Builder()
            .setIncludeDeviceName(true)
            .build()

        try {
            adv.startAdvertising(settings, data, scanResponse, advertiseCallback)
        } catch (e: Throwable) {
            postState(BleHidState.Error("BLE 不可用"))
        }
    }

    fun sendMouseMove(dx: Int, dy: Int) {
        if (dx == 0 && dy == 0) return
        var sx = 0
        var sy = 0
        var shouldSendNow = false
        synchronized(moveLock) {
            pendingDx += dx
            pendingDy += dy
            val now = SystemClock.elapsedRealtime()
            val elapsed = now - lastMoveSendMs
            if (elapsed >= MIN_MOVE_INTERVAL_MS) {
                sx = pendingDx.coerceIn(-127, 127)
                sy = pendingDy.coerceIn(-127, 127)
                pendingDx -= sx
                pendingDy -= sy
                lastMoveSendMs = now
                shouldSendNow = sx != 0 || sy != 0
                if ((pendingDx != 0 || pendingDy != 0) && !moveFlushScheduled) {
                    moveFlushScheduled = true
                    mainHandler.postDelayed(flushMoveRunnable, MIN_MOVE_INTERVAL_MS)
                }
            } else if (!moveFlushScheduled) {
                moveFlushScheduled = true
                mainHandler.postDelayed(flushMoveRunnable, (MIN_MOVE_INTERVAL_MS - elapsed).coerceAtLeast(1L))
            }
        }
        if (shouldSendNow) {
            notifyReport(currentButtonMask, sx, sy, 0)
        }
    }

    private fun flushCoalescedMove(fromTimer: Boolean) {
        var sx = 0
        var sy = 0
        var shouldSend = false
        synchronized(moveLock) {
            if (fromTimer) {
                moveFlushScheduled = false
            }
            if (pendingDx == 0 && pendingDy == 0) return
            sx = pendingDx.coerceIn(-127, 127)
            sy = pendingDy.coerceIn(-127, 127)
            pendingDx -= sx
            pendingDy -= sy
            lastMoveSendMs = SystemClock.elapsedRealtime()
            shouldSend = sx != 0 || sy != 0
            if ((pendingDx != 0 || pendingDy != 0) && !moveFlushScheduled) {
                moveFlushScheduled = true
                mainHandler.postDelayed(flushMoveRunnable, MIN_MOVE_INTERVAL_MS)
            }
        }
        if (shouldSend) {
            notifyReport(currentButtonMask, sx, sy, 0)
        }
    }

    private fun clearPendingMove() {
        mainHandler.removeCallbacks(flushMoveRunnable)
        synchronized(moveLock) {
            pendingDx = 0
            pendingDy = 0
            moveFlushScheduled = false
        }
    }

    fun clickLeft() {
        flushCoalescedMove(fromTimer = false)
        pendingLeftDownRunnable?.let {
            mainHandler.removeCallbacks(it)
            pendingLeftDownRunnable = null
        }
        val prev = leftReleaseRunnable
        if (prev != null) {
            mainHandler.removeCallbacks(prev)
            leftReleaseRunnable = null
            currentButtonMask = currentButtonMask and BUTTON_LEFT.inv()
            notifyReport(currentButtonMask, 0, 0, 0)
            mainHandler.postDelayed({ pressAndReleaseLeft() }, 6L)
        } else {
            pressAndReleaseLeft()
        }
    }

    private fun pressAndReleaseLeft() {
        currentButtonMask = currentButtonMask or BUTTON_LEFT
        notifyReport(currentButtonMask, 0, 0, 0)
        val r = Runnable {
            leftReleaseRunnable = null
            currentButtonMask = currentButtonMask and BUTTON_LEFT.inv()
            notifyReport(currentButtonMask, 0, 0, 0)
        }
        leftReleaseRunnable = r
        mainHandler.postDelayed(r, CLICK_RELEASE_DELAY_MS)
    }

    fun doubleClickLeft() {
        clickLeft()
        mainHandler.postDelayed({ clickLeft() }, 30L)
    }

    private var rightReleaseRunnable: Runnable? = null

    fun clickRight() {
        setRightButton(true)
        val release = Runnable { setRightButton(false) }
        rightReleaseRunnable = release
        mainHandler.postDelayed(release, CLICK_RELEASE_DELAY_MS)
    }

    fun setRightButton(down: Boolean) {
        rightReleaseRunnable?.let { mainHandler.removeCallbacks(it) }
        rightReleaseRunnable = null
        flushCoalescedMove(fromTimer = false)
        currentButtonMask = if (down) currentButtonMask or BUTTON_RIGHT else currentButtonMask and BUTTON_RIGHT.inv()
        notifyReport(currentButtonMask, 0, 0, 0)
    }

    fun clickMiddle() {
        performClick(BUTTON_MIDDLE)
    }

    fun setLeftButton(down: Boolean) {
        flushCoalescedMove(fromTimer = false)
        if (down) {
            pendingLeftDownRunnable?.let {
                mainHandler.removeCallbacks(it)
                pendingLeftDownRunnable = null
            }
            val prev = leftReleaseRunnable
            if (prev != null) {
                mainHandler.removeCallbacks(prev)
                leftReleaseRunnable = null
                currentButtonMask = currentButtonMask and BUTTON_LEFT.inv()
                notifyReport(currentButtonMask, 0, 0, 0)
                val r = Runnable {
                    pendingLeftDownRunnable = null
                    currentButtonMask = currentButtonMask or BUTTON_LEFT
                    notifyReport(currentButtonMask, 0, 0, 0)
                }
                pendingLeftDownRunnable = r
                mainHandler.postDelayed(r, 6L)
                return
            }
            currentButtonMask = currentButtonMask or BUTTON_LEFT
            notifyReport(currentButtonMask, 0, 0, 0)
        } else {
            val pendingDown = pendingLeftDownRunnable
            if (pendingDown != null) {
                mainHandler.removeCallbacks(pendingDown)
                pendingLeftDownRunnable = null
                pressAndReleaseLeft()
                return
            }
            leftReleaseRunnable?.let {
                mainHandler.removeCallbacks(it)
                leftReleaseRunnable = null
            }
            currentButtonMask = currentButtonMask and BUTTON_LEFT.inv()
            notifyReport(currentButtonMask, 0, 0, 0)
        }
    }

    fun scroll(wheel: Int) {
        if (wheel == 0) return
        flushCoalescedMove(fromTimer = false)
        notifyReport(currentButtonMask, 0, 0, wheel.coerceIn(-127, 127))
    }

    fun sendKeyTap(vkCode: Int, modifierMask: Int = 0) {
        if (modifierMask == 0) {
            val consumer = HidKeyMapper.toConsumerUsage(vkCode)
            if (consumer != null) {
                val lo = (consumer and 0xFF).toByte()
                val hi = ((consumer ushr 8) and 0xFF).toByte()
                notifyCharacteristic(mediaReportCharacteristic, byteArrayOf(lo, hi))
                mainHandler.postDelayed({
                    notifyCharacteristic(mediaReportCharacteristic, byteArrayOf(0x00, 0x00))
                }, CLICK_RELEASE_DELAY_MS)
                return
            }
        }
        notifyCharacteristic(
            keyboardReportCharacteristic,
            HidKeyMapper.buildKeyboardReport(vkCode, modifierMask, true)
        )
        mainHandler.postDelayed({
            notifyCharacteristic(
                keyboardReportCharacteristic,
                HidKeyMapper.buildKeyboardReport(0, 0, false)
            )
        }, CLICK_RELEASE_DELAY_MS)
    }

    fun sendKeyboardReport(report: ByteArray) {
        notifyCharacteristic(keyboardReportCharacteristic, report)
    }

    fun sendKeyState(vkCode: Int, modifierMask: Int = 0, down: Boolean) {
        notifyCharacteristic(
            keyboardReportCharacteristic,
            HidKeyMapper.buildKeyboardReport(vkCode, modifierMask, down)
        )
    }

    fun sendGamepadReport(buttonMask: Int, axisX: Int, axisY: Int) {
        notifyCharacteristic(
            gamepadReportCharacteristic,
            HidKeyMapper.buildGamepadReport(buttonMask, axisX, axisY)
        )
    }

    fun sendTouchscreenReport(down: Boolean, xNorm: Float, yNorm: Float) {
        notifyCharacteristic(
            touchReportCharacteristic,
            HidKeyMapper.buildTouchscreenReport(down, xNorm, yNorm)
        )
    }

    fun switchDeviceType(newType: HidDeviceType) {
        if (deviceType == newType) return
        deviceType = newType
        if (gattServer != null || isAdvertising) {
            stop()
            start()
        }
    }

    private fun performClick(buttonMask: Int) {
        flushCoalescedMove(fromTimer = false)
        currentButtonMask = currentButtonMask or buttonMask
        notifyReport(currentButtonMask, 0, 0, 0)
        mainHandler.postDelayed({
            currentButtonMask = currentButtonMask and buttonMask.inv()
            notifyReport(currentButtonMask, 0, 0, 0)
        }, CLICK_RELEASE_DELAY_MS)
    }

    private fun notifyReport(buttons: Int, dx: Int, dy: Int, wheel: Int) {
        val payload = byteArrayOf(
            buttons.toByte(),
            dx.toByte(),
            dy.toByte(),
            wheel.toByte()
        )
        notifyCharacteristic(mouseReportCharacteristic, payload)
    }

    @SuppressLint("MissingPermission")
    private fun notifyCharacteristic(ch: BluetoothGattCharacteristic?, payload: ByteArray) {
        val server = gattServer ?: return
        val characteristic = ch ?: return
        if (!hasBlePermissions() || sendExecutor.isShutdown) return

        val targets = (if (subscribedDevices.isNotEmpty()) subscribedDevices else connectedDevices).toList()
        if (targets.isEmpty()) return

        try {
            sendExecutor.execute {
                val curServer = gattServer ?: return@execute
                if (!hasBlePermissions()) return@execute
                for (device in targets) {
                    try {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            curServer.notifyCharacteristicChanged(device, characteristic, false, payload)
                        } else {
                            @Suppress("DEPRECATION")
                            characteristic.value = payload
                            @Suppress("DEPRECATION")
                            curServer.notifyCharacteristicChanged(device, characteristic, false)
                        }
                    } catch (_: Exception) {
                        // ignore transient disconnect
                    }
                }
            }
        } catch (_: Exception) {
            // ignore
        }
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        clearPendingMove()
        mainHandler.removeCallbacksAndMessages(null)
        if (hasBlePermissions()) {
            try {
                if (isAdvertising) {
                    advertiser?.stopAdvertising(advertiseCallback)
                }
            } catch (_: Exception) {
                // ignore
            }
            try {
                gattServer?.close()
            } catch (_: Exception) {
                // ignore
            }
        }
        isAdvertising = false
        gattServer = null
        mouseReportCharacteristic = null
        keyboardReportCharacteristic = null
        mediaReportCharacteristic = null
        gamepadReportCharacteristic = null
        touchReportCharacteristic = null
        connectedDevices.clear()
        subscribedDevices.clear()
    }

    fun release() {
        stop()
        sendExecutor.shutdown()
    }

    private fun buildHidService(): BluetoothGattService {
        val service = BluetoothGattService(UUID_SERVICE_HID, BluetoothGattService.SERVICE_TYPE_PRIMARY)

        // 1. HID Information (0x2A4A)
        val hidInfo = BluetoothGattCharacteristic(
            UUID_HID_INFORMATION,
            BluetoothGattCharacteristic.PROPERTY_READ,
            BluetoothGattCharacteristic.PERMISSION_READ_ENCRYPTED
        )
        service.addCharacteristic(hidInfo)

        // 2. Report Map (0x2A4B)
        val reportMap = BluetoothGattCharacteristic(
            UUID_REPORT_MAP,
            BluetoothGattCharacteristic.PROPERTY_READ,
            BluetoothGattCharacteristic.PERMISSION_READ_ENCRYPTED
        )
        service.addCharacteristic(reportMap)

        // 3. HID Control Point (0x2A4C)
        val controlPoint = BluetoothGattCharacteristic(
            UUID_HID_CONTROL_POINT,
            BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE,
            BluetoothGattCharacteristic.PERMISSION_WRITE_ENCRYPTED
        )
        service.addCharacteristic(controlPoint)

        // 4. Protocol Mode (0x2A4E)
        val protoMode = BluetoothGattCharacteristic(
            UUID_PROTOCOL_MODE,
            BluetoothGattCharacteristic.PROPERTY_READ or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE,
            BluetoothGattCharacteristic.PERMISSION_READ_ENCRYPTED or BluetoothGattCharacteristic.PERMISSION_WRITE_ENCRYPTED
        )
        service.addCharacteristic(protoMode)

        // 5. 按当前模拟设备类型添加 Report 特征
        when (deviceType) {
            HidDeviceType.COMBO_KB_MOUSE -> {
                mouseReportCharacteristic = createInputReportCharacteristic().also { service.addCharacteristic(it) }
                keyboardReportCharacteristic = createInputReportCharacteristic().also { service.addCharacteristic(it) }
                mediaReportCharacteristic = createInputReportCharacteristic().also { service.addCharacteristic(it) }
            }
            HidDeviceType.GAMEPAD -> {
                gamepadReportCharacteristic = createInputReportCharacteristic().also { service.addCharacteristic(it) }
            }
            HidDeviceType.TOUCHSCREEN -> {
                touchReportCharacteristic = createInputReportCharacteristic().also { service.addCharacteristic(it) }
            }
        }

        return service
    }

    private fun createInputReportCharacteristic(): BluetoothGattCharacteristic {
        val report = BluetoothGattCharacteristic(
            UUID_REPORT,
            BluetoothGattCharacteristic.PROPERTY_READ or BluetoothGattCharacteristic.PROPERTY_NOTIFY,
            BluetoothGattCharacteristic.PERMISSION_READ_ENCRYPTED
        )
        report.addDescriptor(
            BluetoothGattDescriptor(
                UUID_CCCD,
                BluetoothGattDescriptor.PERMISSION_READ_ENCRYPTED or BluetoothGattDescriptor.PERMISSION_WRITE_ENCRYPTED
            )
        )
        report.addDescriptor(
            BluetoothGattDescriptor(
                UUID_REPORT_REF,
                BluetoothGattDescriptor.PERMISSION_READ_ENCRYPTED
            )
        )
        return report
    }

    private fun buildBatteryService(): BluetoothGattService {
        val service = BluetoothGattService(UUID_SERVICE_BATTERY, BluetoothGattService.SERVICE_TYPE_PRIMARY)
        val level = BluetoothGattCharacteristic(
            UUID_BATTERY_LEVEL,
            BluetoothGattCharacteristic.PROPERTY_READ or BluetoothGattCharacteristic.PROPERTY_NOTIFY,
            BluetoothGattCharacteristic.PERMISSION_READ
        )
        level.addDescriptor(
            BluetoothGattDescriptor(
                UUID_CCCD,
                BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE
            )
        )
        service.addCharacteristic(level)
        return service
    }

    private fun buildDeviceInfoService(): BluetoothGattService {
        val service = BluetoothGattService(UUID_SERVICE_DEVICE_INFO, BluetoothGattService.SERVICE_TYPE_PRIMARY)
        service.addCharacteristic(
            BluetoothGattCharacteristic(
                UUID_MANUFACTURER_NAME,
                BluetoothGattCharacteristic.PROPERTY_READ,
                BluetoothGattCharacteristic.PERMISSION_READ
            )
        )
        service.addCharacteristic(
            BluetoothGattCharacteristic(
                UUID_PNP_ID,
                BluetoothGattCharacteristic.PROPERTY_READ,
                BluetoothGattCharacteristic.PERMISSION_READ
            )
        )
        return service
    }

    @SuppressLint("MissingPermission")
    private fun safeDeviceName(device: BluetoothDevice): String {
        return try {
            device.name?.takeIf { it.isNotBlank() } ?: device.address
        } catch (_: SecurityException) {
            device.address
        }
    }

    companion object {
        private const val BUTTON_LEFT = 0x01
        private const val BUTTON_RIGHT = 0x02
        private const val BUTTON_MIDDLE = 0x04
        private const val CLICK_RELEASE_DELAY_MS = 8L
        private const val MIN_MOVE_INTERVAL_MS = 12L

        private fun uuid16(shortHex: String): UUID =
            UUID.fromString("0000$shortHex-0000-1000-8000-00805f9b34fb")

        private val UUID_SERVICE_HID = uuid16("1812")
        private val UUID_SERVICE_BATTERY = uuid16("180f")
        private val UUID_SERVICE_DEVICE_INFO = uuid16("180a")

        private val UUID_HID_INFORMATION = uuid16("2a4a")
        private val UUID_REPORT_MAP = uuid16("2a4b")
        private val UUID_HID_CONTROL_POINT = uuid16("2a4c")
        private val UUID_REPORT = uuid16("2a4d")
        private val UUID_PROTOCOL_MODE = uuid16("2a4e")

        private val UUID_BATTERY_LEVEL = uuid16("2a19")
        private val UUID_MANUFACTURER_NAME = uuid16("2a29")
        private val UUID_PNP_ID = uuid16("2a50")

        private val UUID_CCCD = uuid16("2902")
        private val UUID_REPORT_REF = uuid16("2908")

        // HID v1.11, Country 0, Flags: RemoteWake | NormallyConnectable
        private val HID_INFO_BYTES = byteArrayOf(0x11, 0x01, 0x00, 0x03)

        // Vendor ID Source (Bluetooth SIG = 0x01), VID, PID, Version
        private val PNP_ID_BYTES = byteArrayOf(0x01, 0x0D, 0x00, 0x01, 0x00, 0x10, 0x01)
    }
}
