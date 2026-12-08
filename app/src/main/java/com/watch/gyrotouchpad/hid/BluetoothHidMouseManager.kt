package com.watch.gyrotouchpad.hid

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.watch.gyrotouchpad.model.HidDeviceType
import java.util.concurrent.Executors

sealed class HidConnectionState {
    data object Unsupported : HidConnectionState()
    data object PermissionRequired : HidConnectionState()
    data object BluetoothOff : HidConnectionState()
    data object Initializing : HidConnectionState()
    data object WaitingForHost : HidConnectionState()
    data class Connecting(val hostName: String) : HidConnectionState()
    data class Connected(val hostName: String) : HidConnectionState()
}

data class PairedHost(
    val name: String,
    val address: String,
    val majorClass: Int,
    val device: BluetoothDevice
)

data class DiscoveredDevice(
    val name: String,
    val address: String,
    val majorClass: Int,
    val rssi: Int,
    val bonded: Boolean,
    val device: BluetoothDevice
)

/**
 * 蓝牙 HID 控制器（融合 base.apk BtScanActivity + HidManager + HidDescriptor + DeviceType 逻辑）：
 * - 支持附近设备扫描、配对直连、未注册自动拉起注册后衔接连接 (pendingConnectDevice)
 * - 支持按电脑设备优先排序 + 连接失败/超时重配提示
 * - 支持三种模拟设备类型热切换：键鼠遥控器(146B) / 游戏手柄(50B) / 触摸屏(79B)
 */
class BluetoothHidMouseManager(
    private val context: Context,
    private val onStateChanged: (HidConnectionState) -> Unit,
    private val onPairedHostsChanged: (List<PairedHost>) -> Unit,
    private val onScanUpdated: (isScanning: Boolean, devices: List<DiscoveredDevice>) -> Unit = { _, _ -> },
    private val onConnectedHostChanged: (address: String, name: String, majorClass: Int) -> Unit = { _, _, _ -> },
    private val onConnectFailed: (hostName: String, alreadyBonded: Boolean) -> Unit = { _, _ -> }
) {

    private val bluetoothManager =
        context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val bluetoothAdapter: BluetoothAdapter? = bluetoothManager?.adapter

    private val executor = Executors.newCachedThreadPool()
    private val sendExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private val moveLock = Any()
    private var pendingDx = 0
    private var pendingDy = 0
    private var lastMoveSendMs = 0L
    private var moveFlushScheduled = false
    private val flushMoveRunnable = Runnable { flushCoalescedMove(fromTimer = true) }

    private var hidDevice: BluetoothHidDevice? = null
    private var connectedHost: BluetoothDevice? = null
    private var pendingConnectDevice: BluetoothDevice? = null
    private var connectingDeviceAddress: String? = null
    private var connectingHostName: String = ""
    private var connectingWasBonded: Boolean = false
    private var pendingReregister = false
    private var isAppRegistered = false
    private var receiverRegistered = false
    private var pendingBondAddress: String? = null
    private var triedAutoConnect = false

    @Volatile
    var deviceType: HidDeviceType = HidDeviceType.COMBO_KB_MOUSE

    var autoConnectAddress: String = ""

    private val discoveredMap = LinkedHashMap<String, DiscoveredDevice>()
    private var isScanning = false
    private var leftReleaseRunnable: Runnable? = null
    private var pendingLeftDownRunnable: Runnable? = null

    private val initTimeoutRunnable = Runnable {
        if (hidDevice == null && currentState is HidConnectionState.Initializing) {
            pendingConnectDevice = null
            connectingDeviceAddress = null
            postState(HidConnectionState.Unsupported)
        }
    }
    private val connectTimeoutRunnable = Runnable {
        if (currentState is HidConnectionState.Connecting && connectedHost == null) {
            val failedName = connectingHostName.ifBlank { "目标设备" }
            val wasBonded = connectingWasBonded
            connectingDeviceAddress = null
            postState(HidConnectionState.WaitingForHost)
            mainHandler.post { onConnectFailed(failedName, wasBonded) }
        }
    }

    @Volatile
    private var currentButtonMask: Int = 0

    @Volatile
    var currentState: HidConnectionState = HidConnectionState.Initializing
        private set

    var pairedHosts: List<PairedHost> = emptyList()
        private set

    val connectedDeviceAddress: String?
        get() = connectedHost?.address

    val activeConnectingAddress: String?
        get() = connectingDeviceAddress

    private fun postState(state: HidConnectionState) {
        currentState = state
        mainHandler.post { onStateChanged(state) }
    }

    private fun postHosts(hosts: List<PairedHost>) {
        pairedHosts = hosts
        mainHandler.post { onPairedHostsChanged(hosts) }
    }

    private fun postScanUpdate() {
        val snapshot = discoveredMap.values.sortedWith(
            compareByDescending<DiscoveredDevice> { it.majorClass == BluetoothClass.Device.Major.COMPUTER }
                .thenByDescending { it.name != it.address }
                .thenByDescending { it.rssi }
        )
        mainHandler.post { onScanUpdated(isScanning, snapshot) }
    }

    private val btReceiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(ctx: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            when (action) {
                BluetoothDevice.ACTION_FOUND -> {
                    val device = extractDevice(intent) ?: return
                    val addr = device.address ?: return
                    val rssi = intent.getShortExtra(BluetoothDevice.EXTRA_RSSI, -75).toInt()
                    val bonded = try {
                        device.bondState == BluetoothDevice.BOND_BONDED
                    } catch (_: SecurityException) {
                        false
                    }
                    discoveredMap[addr] = DiscoveredDevice(
                        name = safeDeviceName(device),
                        address = addr,
                        majorClass = safeMajorClass(device),
                        rssi = rssi,
                        bonded = bonded,
                        device = device
                    )
                    postScanUpdate()
                }
                BluetoothAdapter.ACTION_DISCOVERY_STARTED -> {
                    isScanning = true
                    postScanUpdate()
                }
                BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> {
                    isScanning = false
                    postScanUpdate()
                }
                BluetoothDevice.ACTION_BOND_STATE_CHANGED -> {
                    val device = extractDevice(intent) ?: return
                    val bondState = try {
                        device.bondState
                    } catch (_: SecurityException) {
                        BluetoothDevice.BOND_NONE
                    }
                    when (bondState) {
                        BluetoothDevice.BOND_BONDING -> {
                            if (device.address == pendingBondAddress) {
                                postState(HidConnectionState.Connecting("配对中: ${safeDeviceName(device)}"))
                            }
                        }
                        BluetoothDevice.BOND_BONDED -> {
                            refreshPairedHosts()
                            discoveredMap[device.address]?.let { old ->
                                discoveredMap[device.address] = old.copy(bonded = true)
                                postScanUpdate()
                            }
                            if (device.address == pendingBondAddress) {
                                pendingBondAddress = null
                                mainHandler.postDelayed({ connectDevice(device) }, 450L)
                            }
                        }
                        BluetoothDevice.BOND_NONE -> {
                            if (device.address == pendingBondAddress) {
                                pendingBondAddress = null
                                postState(HidConnectionState.WaitingForHost)
                            }
                            refreshPairedHosts()
                        }
                    }
                }
                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                    if (state == BluetoothAdapter.STATE_ON) {
                        start()
                    } else if (state == BluetoothAdapter.STATE_OFF) {
                        connectedHost = null
                        isAppRegistered = false
                        postState(HidConnectionState.BluetoothOff)
                    }
                }
            }
        }
    }

    private fun extractDevice(intent: Intent): BluetoothDevice? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }
    }

    private fun ensureReceiverRegistered() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(BluetoothDevice.ACTION_FOUND)
            addAction(BluetoothAdapter.ACTION_DISCOVERY_STARTED)
            addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
            addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(btReceiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                context.registerReceiver(btReceiver, filter)
            }
            receiverRegistered = true
        } catch (_: Exception) {
            // ignore
        }
    }

    private val hidCallback = object : BluetoothHidDevice.Callback() {
        @SuppressLint("MissingPermission")
        override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, registered: Boolean) {
            isAppRegistered = registered
            if (registered) {
                refreshPairedHosts()
                val active = pluggedDevice ?: try {
                    hidDevice?.connectedDevices?.firstOrNull()
                } catch (_: SecurityException) {
                    null
                }
                if (active != null) {
                    pendingConnectDevice = null
                    connectingDeviceAddress = null
                    connectedHost = active
                    val addr = active.address.orEmpty()
                    val name = safeDeviceName(active)
                    val major = safeMajorClass(active)
                    if (addr.isNotBlank()) {
                        mainHandler.post { onConnectedHostChanged(addr, name, major) }
                    }
                    postState(HidConnectionState.Connected(name))
                    return
                }
                val queued = pendingConnectDevice
                if (queued != null) {
                    pendingConnectDevice = null
                    connectDevice(queued)
                    return
                }
                if (connectedHost == null) {
                    postState(HidConnectionState.WaitingForHost)
                    tryAutoConnectLast()
                }
            } else {
                connectedHost = null
                connectingDeviceAddress = null
                val hid = hidDevice
                if (pendingReregister && hid != null) {
                    pendingReregister = false
                    mainHandler.postDelayed({ registerHidApp(hid) }, 220L)
                } else {
                    postState(HidConnectionState.Initializing)
                }
            }
        }

        @SuppressLint("MissingPermission")
        override fun onConnectionStateChanged(device: BluetoothDevice?, state: Int) {
            mainHandler.removeCallbacks(connectTimeoutRunnable)
            when (state) {
                BluetoothProfile.STATE_CONNECTED -> {
                    connectingDeviceAddress = null
                    connectedHost = device
                    val addr = device?.address.orEmpty()
                    val name = safeDeviceName(device)
                    val major = safeMajorClass(device)
                    if (addr.isNotBlank()) {
                        mainHandler.post { onConnectedHostChanged(addr, name, major) }
                    }
                    refreshPairedHosts()
                    postState(HidConnectionState.Connected(name))
                }
                BluetoothProfile.STATE_CONNECTING -> {
                    connectingDeviceAddress = device?.address
                    connectingHostName = safeDeviceName(device)
                    postState(HidConnectionState.Connecting(connectingHostName))
                    mainHandler.postDelayed(connectTimeoutRunnable, CONNECT_TIMEOUT_MS)
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    clearPendingMove()
                    if (connectingDeviceAddress == device?.address) {
                        connectingDeviceAddress = null
                    }
                    if (connectedHost?.address == device?.address) {
                        connectedHost = null
                    }
                    refreshPairedHosts()
                    postState(HidConnectionState.WaitingForHost)
                }
            }
        }
    }

    private val profileListener = object : BluetoothProfile.ServiceListener {
        @SuppressLint("MissingPermission")
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            if (profile != BluetoothProfile.HID_DEVICE) return
            mainHandler.removeCallbacks(initTimeoutRunnable)
            val hid = proxy as? BluetoothHidDevice ?: return
            hidDevice = hid
            registerHidApp(hid)
        }

        override fun onServiceDisconnected(profile: Int) {
            if (profile != BluetoothProfile.HID_DEVICE) return
            hidDevice = null
            connectedHost = null
            isAppRegistered = false
            postState(HidConnectionState.WaitingForHost)
        }
    }

    fun hasBluetoothPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun hasScanPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) ==
                PackageManager.PERMISSION_GRANTED &&
                hasBluetoothPermission()
        } else {
            context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
        }
    }

    @SuppressLint("MissingPermission")
    fun start() {
        ensureReceiverRegistered()
        val adapter = bluetoothAdapter
        if (adapter == null) {
            postState(HidConnectionState.Unsupported)
            return
        }
        if (!hasBluetoothPermission()) {
            postState(HidConnectionState.PermissionRequired)
            return
        }
        if (!adapter.isEnabled) {
            postState(HidConnectionState.BluetoothOff)
            return
        }

        refreshPairedHosts()

        val existingHid = hidDevice
        if (existingHid != null) {
            if (!isAppRegistered) {
                registerHidApp(existingHid)
            }
            return
        }

        postState(HidConnectionState.Initializing)
        mainHandler.removeCallbacks(initTimeoutRunnable)
        val ok = adapter.getProfileProxy(context, profileListener, BluetoothProfile.HID_DEVICE)
        if (!ok) {
            postState(HidConnectionState.Unsupported)
        } else {
            mainHandler.postDelayed(initTimeoutRunnable, INIT_TIMEOUT_MS)
        }
    }

    @SuppressLint("MissingPermission")
    fun startScan(): Boolean {
        ensureReceiverRegistered()
        val adapter = bluetoothAdapter ?: return false
        if (!adapter.isEnabled || !hasScanPermission()) return false
        try {
            if (adapter.isDiscovering) {
                adapter.cancelDiscovery()
            }
            discoveredMap.clear()
            isScanning = true
            postScanUpdate()
            return adapter.startDiscovery()
        } catch (_: SecurityException) {
            isScanning = false
            postScanUpdate()
            return false
        }
    }

    @SuppressLint("MissingPermission")
    fun stopScan() {
        val adapter = bluetoothAdapter ?: return
        if (!hasScanPermission()) return
        try {
            if (adapter.isDiscovering) {
                adapter.cancelDiscovery()
            }
        } catch (_: SecurityException) {
            // ignore
        }
        isScanning = false
        postScanUpdate()
    }

    @SuppressLint("MissingPermission")
    fun refreshPairedHosts() {
        if (!hasBluetoothPermission()) return
        val bonded = try {
            bluetoothAdapter?.bondedDevices.orEmpty()
        } catch (_: SecurityException) {
            emptySet()
        }
        val list = bonded.map { device ->
            PairedHost(
                name = safeDeviceName(device),
                address = device.address,
                majorClass = safeMajorClass(device),
                device = device
            )
        }.sortedWith(
            compareByDescending<PairedHost> { it.majorClass == BluetoothClass.Device.Major.COMPUTER }
                .thenBy { it.name.lowercase() }
        )
        postHosts(list)
    }

    private fun tryAutoConnectLast() {
        if (triedAutoConnect) return
        val addr = autoConnectAddress.trim()
        val match = pairedHosts.firstOrNull { it.address.equals(addr, ignoreCase = true) }
            ?: pairedHosts.filter { it.majorClass == BluetoothClass.Device.Major.COMPUTER }.singleOrNull()
            ?: return
        triedAutoConnect = true
        mainHandler.postDelayed({
            if (isAppRegistered && connectedHost == null && connectingDeviceAddress == null &&
                pendingConnectDevice == null && pendingBondAddress == null) {
                connectDevice(match.device)
            }
        }, 350L)
    }

    fun connectToHost(host: PairedHost) {
        stopScan()
        connectDevice(host.device)
    }

    @SuppressLint("MissingPermission")
    fun pairAndConnect(device: BluetoothDevice) {
        stopScan()
        if (!hasBluetoothPermission()) {
            postState(HidConnectionState.PermissionRequired)
            return
        }
        val bonded = try {
            device.bondState == BluetoothDevice.BOND_BONDED
        } catch (_: SecurityException) {
            false
        }
        if (bonded) {
            connectDevice(device)
        } else {
            try {
                pendingBondAddress = device.address
                connectingDeviceAddress = device.address
                connectingHostName = safeDeviceName(device)
                postState(HidConnectionState.Connecting("配对中: $connectingHostName"))
                device.createBond()
            } catch (_: SecurityException) {
                pendingBondAddress = null
                connectingDeviceAddress = null
                postState(HidConnectionState.PermissionRequired)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun connectDevice(device: BluetoothDevice) {
        stopScan()
        if (!hasBluetoothPermission()) {
            postState(HidConnectionState.PermissionRequired)
            return
        }
        val hid = hidDevice
        if (hid == null || !isAppRegistered) {
            pendingConnectDevice = device
            connectingDeviceAddress = device.address
            connectingHostName = safeDeviceName(device)
            postState(HidConnectionState.Connecting(connectingHostName))
            start()
            return
        }
        try {
            if (hid.getConnectionState(device) == BluetoothProfile.STATE_CONNECTED ||
                hid.getConnectionState(device) == BluetoothProfile.STATE_CONNECTING) return
            pendingConnectDevice = null
            connectingDeviceAddress = device.address
            connectingHostName = safeDeviceName(device)
            connectingWasBonded = try {
                device.bondState == BluetoothDevice.BOND_BONDED
            } catch (_: SecurityException) {
                false
            }
            postState(HidConnectionState.Connecting(connectingHostName))
            mainHandler.removeCallbacks(connectTimeoutRunnable)
            mainHandler.postDelayed(connectTimeoutRunnable, CONNECT_TIMEOUT_MS)
            val initiated = hid.connect(device)
            if (!initiated) {
                mainHandler.removeCallbacks(connectTimeoutRunnable)
                connectingDeviceAddress = null
                postState(HidConnectionState.WaitingForHost)
                val failedName = connectingHostName
                val wasBonded = connectingWasBonded
                mainHandler.post { onConnectFailed(failedName, wasBonded) }
            }
        } catch (_: SecurityException) {
            connectingDeviceAddress = null
            postState(HidConnectionState.PermissionRequired)
        }
    }

    @SuppressLint("MissingPermission")
    fun switchDeviceType(newType: HidDeviceType) {
        if (deviceType == newType) return
        deviceType = newType
        pendingConnectDevice = null
        connectingDeviceAddress = null
        val hid = hidDevice ?: return
        if (!hasBluetoothPermission()) return
        try {
            connectedHost?.let { host -> hid.disconnect(host) }
        } catch (_: SecurityException) {
            // ignore
        }
        connectedHost = null
        if (isAppRegistered) {
            pendingReregister = true
            try {
                hid.unregisterApp()
            } catch (_: Exception) {
                pendingReregister = false
                isAppRegistered = false
                registerHidApp(hid)
            }
        } else {
            registerHidApp(hid)
        }
    }

    @SuppressLint("MissingPermission")
    fun disconnect() {
        val hid = hidDevice ?: return
        val host = connectedHost ?: return
        if (!hasBluetoothPermission()) return
        try {
            hid.disconnect(host)
        } catch (_: SecurityException) {
            // ignore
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
            sendReport(
                buttons = currentButtonMask,
                dx = sx,
                dy = sy,
                wheel = 0
            )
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
            sendReport(
                buttons = currentButtonMask,
                dx = sx,
                dy = sy,
                wheel = 0
            )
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
            sendReport(buttons = currentButtonMask, dx = 0, dy = 0, wheel = 0)
            mainHandler.postDelayed({ pressAndReleaseLeft() }, 6L)
        } else {
            pressAndReleaseLeft()
        }
    }

    private fun pressAndReleaseLeft() {
        currentButtonMask = currentButtonMask or BUTTON_LEFT
        sendReport(buttons = currentButtonMask, dx = 0, dy = 0, wheel = 0)
        val r = Runnable {
            leftReleaseRunnable = null
            currentButtonMask = currentButtonMask and BUTTON_LEFT.inv()
            sendReport(buttons = currentButtonMask, dx = 0, dy = 0, wheel = 0)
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
        sendReport(buttons = currentButtonMask, dx = 0, dy = 0, wheel = 0)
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
                sendReport(buttons = currentButtonMask, dx = 0, dy = 0, wheel = 0)
                val r = Runnable {
                    pendingLeftDownRunnable = null
                    currentButtonMask = currentButtonMask or BUTTON_LEFT
                    sendReport(buttons = currentButtonMask, dx = 0, dy = 0, wheel = 0)
                }
                pendingLeftDownRunnable = r
                mainHandler.postDelayed(r, 6L)
                return
            }
            currentButtonMask = currentButtonMask or BUTTON_LEFT
            sendReport(buttons = currentButtonMask, dx = 0, dy = 0, wheel = 0)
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
            sendReport(buttons = currentButtonMask, dx = 0, dy = 0, wheel = 0)
        }
    }

    fun scroll(wheel: Int) {
        if (wheel == 0) return
        flushCoalescedMove(fromTimer = false)
        sendReport(buttons = currentButtonMask, dx = 0, dy = 0, wheel = wheel.coerceIn(-127, 127))
    }

    fun sendKeyTap(vkCode: Int, modifierMask: Int = 0) {
        if (modifierMask == 0) {
            val consumer = HidKeyMapper.toConsumerUsage(vkCode)
            if (consumer != null) {
                sendConsumerUsage(consumer)
                return
            }
        }
        sendRawReport(HidKeyMapper.REPORT_ID_KEYBOARD, HidKeyMapper.buildKeyboardReport(vkCode, modifierMask, true))
        mainHandler.postDelayed({
            sendRawReport(HidKeyMapper.REPORT_ID_KEYBOARD, HidKeyMapper.buildKeyboardReport(0, 0, false))
        }, CLICK_RELEASE_DELAY_MS)
    }

    fun sendKeyboardReport(report: ByteArray) {
        sendRawReport(HidKeyMapper.REPORT_ID_KEYBOARD, report)
    }

    fun sendKeyState(vkCode: Int, modifierMask: Int = 0, down: Boolean) {
        sendRawReport(HidKeyMapper.REPORT_ID_KEYBOARD, HidKeyMapper.buildKeyboardReport(vkCode, modifierMask, down))
    }

    fun sendGamepadReport(buttonMask: Int, axisX: Int, axisY: Int) {
        sendRawReport(
            HidKeyMapper.REPORT_ID_GAMEPAD,
            HidKeyMapper.buildGamepadReport(buttonMask, axisX, axisY)
        )
    }

    fun sendTouchscreenReport(down: Boolean, xNorm: Float, yNorm: Float) {
        sendRawReport(
            HidKeyMapper.REPORT_ID_TOUCH,
            HidKeyMapper.buildTouchscreenReport(down, xNorm, yNorm)
        )
    }

    private fun sendConsumerUsage(usage: Int) {
        val lo = (usage and 0xFF).toByte()
        val hi = ((usage ushr 8) and 0xFF).toByte()
        sendRawReport(HidKeyMapper.REPORT_ID_MEDIA, byteArrayOf(lo, hi))
        mainHandler.postDelayed({
            sendRawReport(HidKeyMapper.REPORT_ID_MEDIA, byteArrayOf(0x00, 0x00))
        }, CLICK_RELEASE_DELAY_MS)
    }

    private fun performClick(buttonMask: Int) {
        flushCoalescedMove(fromTimer = false)
        currentButtonMask = currentButtonMask or buttonMask
        sendReport(buttons = currentButtonMask, dx = 0, dy = 0, wheel = 0)

        mainHandler.postDelayed({
            currentButtonMask = currentButtonMask and buttonMask.inv()
            sendReport(buttons = currentButtonMask, dx = 0, dy = 0, wheel = 0)
        }, CLICK_RELEASE_DELAY_MS)
    }

    private fun sendReport(buttons: Int, dx: Int, dy: Int, wheel: Int) {
        val report = byteArrayOf(
            buttons.toByte(),
            dx.toByte(),
            dy.toByte(),
            wheel.toByte()
        )
        sendRawReport(HidKeyMapper.REPORT_ID_MOUSE, report)
    }

    @SuppressLint("MissingPermission")
    private fun sendRawReport(reportId: Int, report: ByteArray) {
        val hid = hidDevice ?: return
        val host = connectedHost ?: return
        if (!isAppRegistered || !hasBluetoothPermission() || sendExecutor.isShutdown) return
        try {
            sendExecutor.execute {
                val curHid = hidDevice ?: return@execute
                val curHost = connectedHost ?: return@execute
                if (!isAppRegistered || !hasBluetoothPermission()) return@execute
                try {
                    curHid.sendReport(curHost, reportId, report)
                } catch (_: Exception) {
                    // ignore
                }
            }
        } catch (_: Exception) {
            // ignore
        }
    }

    @SuppressLint("MissingPermission")
    private fun registerHidApp(hid: BluetoothHidDevice) {
        if (!hasBluetoothPermission()) {
            postState(HidConnectionState.PermissionRequired)
            return
        }
        val sdp = BluetoothHidDeviceAppSdpSettings(
            "GyroRemote",
            "HID Remote Control",
            "WatchGyro",
            BluetoothHidDevice.SUBCLASS1_COMBO,
            HidKeyMapper.descriptorFor(deviceType)
        )
        try {
            val registered = hid.registerApp(sdp, null, null, executor, hidCallback)
            if (!registered) {
                postState(HidConnectionState.Unsupported)
            }
        } catch (_: SecurityException) {
            postState(HidConnectionState.PermissionRequired)
        }
    }

    @SuppressLint("MissingPermission")
    fun release() {
        stopScan()
        clearPendingMove()
        mainHandler.removeCallbacksAndMessages(null)
        if (receiverRegistered) {
            try {
                context.unregisterReceiver(btReceiver)
            } catch (_: Exception) {
                // ignore
            }
            receiverRegistered = false
        }
        val hid = hidDevice
        if (hid != null && hasBluetoothPermission()) {
            try {
                if (isAppRegistered) {
                    hid.unregisterApp()
                }
                bluetoothAdapter?.closeProfileProxy(BluetoothProfile.HID_DEVICE, hid)
            } catch (_: SecurityException) {
                // ignore
            }
        }
        hidDevice = null
        connectedHost = null
        isAppRegistered = false
        sendExecutor.shutdown()
        executor.shutdown()
    }

    @SuppressLint("MissingPermission")
    private fun safeDeviceName(device: BluetoothDevice?): String {
        if (device == null) return "未知设备"
        return try {
            device.name?.takeIf { it.isNotBlank() } ?: device.address
        } catch (_: SecurityException) {
            device.address
        }
    }

    @SuppressLint("MissingPermission")
    private fun safeMajorClass(device: BluetoothDevice?): Int {
        if (device == null) return 0
        return try {
            device.bluetoothClass?.majorDeviceClass ?: 0
        } catch (_: SecurityException) {
            0
        }
    }

    companion object {
        private const val BUTTON_LEFT = 0x01
        private const val BUTTON_RIGHT = 0x02
        private const val BUTTON_MIDDLE = 0x04
        private const val CLICK_RELEASE_DELAY_MS = 8L
        private const val MIN_MOVE_INTERVAL_MS = 8L
        private const val INIT_TIMEOUT_MS = 3000L
        private const val CONNECT_TIMEOUT_MS = 6500L
    }
}
