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
import com.watch.gyrotouchpad.model.VolumeKeyRouter
import java.util.concurrent.Executor
import java.util.concurrent.Executors

sealed class HidConnectionState {
    data object Stopped : HidConnectionState()
    data object Unsupported : HidConnectionState()
    data object PermissionRequired : HidConnectionState()
    data object BluetoothOff : HidConnectionState()
    data object Initializing : HidConnectionState()
    data object WaitingForHost : HidConnectionState()
    data class Connecting(val hostName: String, val pairing: Boolean = false) : HidConnectionState()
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

/** Service-owned connection state. Bluetooth events and UI commands run on the main thread. */
@SuppressLint("MissingPermission")
class BluetoothHidMouseManager(
    private val context: Context,
    initialDeviceType: HidDeviceType,
    lastHostAddress: String,
    private val onStateChanged: (HidConnectionState) -> Unit,
    private val onHostConnected: (String, String, Int) -> Unit
) {
    interface Observer {
        fun onStateChanged()
        fun onHostsChanged(hosts: List<PairedHost>)
        fun onScanUpdated(scanning: Boolean, devices: List<DiscoveredDevice>)
        fun onConnectFailed(hostName: String, alreadyBonded: Boolean)
    }

    private class Attempt(val device: BluetoothDevice, val alreadyBonded: Boolean) {
        var startedHidConnection = false
    }

    private class ReportSession(val hid: BluetoothHidDevice, val host: BluetoothDevice)

    private val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
    private val mainHandler = Handler(Looper.getMainLooper())
    private val callbackExecutor = Executor { mainHandler.post(it) }
    private val sendExecutor = Executors.newSingleThreadExecutor()
    private var observer: Observer? = null
    private var active = false
    private var receiverRegistered = false
    private var profileListener: BluetoothProfile.ServiceListener? = null
    private var hidDevice: BluetoothHidDevice? = null
    private var registration: BluetoothHidDevice.Callback? = null
    private var registeredType: HidDeviceType? = null
    private var isAppRegistered = false
    private var unregistering = false
    private var attempt: Attempt? = null
    private var failedDevice: BluetoothDevice? = null
    private var disconnectingHost: BluetoothDevice? = null
    private var inboundHost: BluetoothDevice? = null
    private var lastHost = lastHostAddress
    private var triedAutoConnect = false
    private var reconnectTarget: BluetoothDevice? = null
    private val reconnect = Runnable {
        val host = reconnectTarget ?: return@Runnable
        reconnectTarget = null
        if (active && isAppRegistered && !unregistering && !isScanning &&
            attempt == null && inboundHost == null && reportSession == null &&
            disconnectingHost == null && hasBluetoothPermission() &&
            host.bondState == BluetoothDevice.BOND_BONDED) {
            pairAndConnect(host, automatic = true)
        }
    }
    private var automaticAttempt = false
    private fun cancelReconnect() {
        mainHandler.removeCallbacks(reconnect)
        mainHandler.removeCallbacks(autoConnect)
        reconnectTarget = null
    }
    private val discoveredMap = LinkedHashMap<String, DiscoveredDevice>()
    private var isScanning = false

    @Volatile private var reportSession: ReportSession? = null
    @Volatile private var deviceType = initialDeviceType
    @Volatile private var currentButtonMask = 0
    private val volumeMouse = VolumeMouseSender(
        heldButtons = { currentButtonMask },
        send = ::sendCheckedReport,
        schedule = { delay, run -> mainHandler.postDelayed({ run() }, delay) }
    )

    /** Use the live report session and its registered descriptor, not a cached host/UI label. */
    internal val readyReportType: HidDeviceType?
        get() {
            val session = reportSession ?: return null
            if (!active || !isAppRegistered || unregistering || disconnectingHost != null ||
                registeredType != deviceType || sendExecutor.isShutdown || !hasBluetoothPermission()
            ) return null
            if (attempt?.device?.let { it != session.host } == true) return null
            return registeredType
        }

    internal fun clickVolumeMouse(action: VolumeKeyRouter.Action, onFailure: () -> Unit) {
        val type = readyReportType
        if (type == null || type == HidDeviceType.TOUCHSCREEN) return onFailure()
        flushCoalescedMove(fromTimer = false)
        volumeMouse.click(action, onFailure)
    }

    internal fun cancelVolumeMouse() = volumeMouse.reset(release = true)

    private val moveLock = Any()
    private var pendingDx = 0
    private var pendingDy = 0
    private var lastMoveSendMs = 0L
    private var moveFlushScheduled = false
    private val flushMoveRunnable = Runnable { flushCoalescedMove(fromTimer = true) }
    private var leftReleaseRunnable: Runnable? = null
    private var pendingLeftDownRunnable: Runnable? = null

    private val profileTimeout = Runnable {
        resetProfile()
        publishState(HidConnectionState.Unsupported)
    }
    private val connectTimeout = Runnable {
        val pending = attempt
        val hid = hidDevice
        if (pending != null && hid != null && isAppRegistered && !unregistering &&
            hasBluetoothPermission() && hid.getConnectionState(pending.device) == BluetoothProfile.STATE_CONNECTED) {
            confirmConnected(pending.device)
            return@Runnable
        }
        val hostToCancel = if (pending?.startedHidConnection == true) pending.device else inboundHost
        if (pending != null) failAttempt() else {
            inboundHost = null
            disconnectingHost = null
            updateState()
        }
        if (hostToCancel != null && hid != null && hasBluetoothPermission() &&
            hid.getConnectionState(hostToCancel) != BluetoothProfile.STATE_DISCONNECTED &&
            runCatching { hid.disconnect(hostToCancel) }.getOrDefault(false)
        ) {
            disconnectingHost = hostToCancel
            armConnectTimeout()
        }
    }
    private val autoConnect = Runnable { tryAutoConnectLast() }

    var currentState: HidConnectionState = HidConnectionState.Stopped
        private set
    var pairedHosts: List<PairedHost> = emptyList()
        private set
    val connectedDeviceAddress: String?
        get() = reportSession?.host?.address
    val activeConnectingAddress: String?
        get() = attempt?.device?.address ?: inboundHost?.address

    fun observe(observer: Observer) {
        this.observer = observer
        observer.onStateChanged()
        observer.onHostsChanged(pairedHosts)
        publishScan()
    }

    fun removeObserver(observer: Observer) {
        if (this.observer === observer) this.observer = null
    }

    private fun publishState(state: HidConnectionState) {
        if (currentState == state) return
        currentState = state
        onStateChanged(state)
        observer?.onStateChanged()
    }

    private fun updateState() {
        val pending = attempt
        val session = reportSession
        val incoming = inboundHost
        publishState(when {
            !active -> HidConnectionState.Stopped
            !hasBluetoothPermission() -> HidConnectionState.PermissionRequired
            adapter == null -> HidConnectionState.Unsupported
            !adapter.isEnabled -> HidConnectionState.BluetoothOff
            pending != null -> HidConnectionState.Connecting(
                safeDeviceName(pending.device), pending.device.bondState != BluetoothDevice.BOND_BONDED
            )
            session != null -> HidConnectionState.Connected(safeDeviceName(session.host))
            incoming != null -> HidConnectionState.Connecting(safeDeviceName(incoming))
            isAppRegistered && !unregistering -> HidConnectionState.WaitingForHost
            else -> HidConnectionState.Initializing
        })
    }

    private fun publishScan() {
        val snapshot = discoveredMap.values.sortedWith(
            compareByDescending<DiscoveredDevice> { it.majorClass == BluetoothClass.Device.Major.COMPUTER }
                .thenByDescending { it.name != it.address }
                .thenByDescending { it.rssi }
        )
        observer?.onScanUpdated(isScanning, snapshot)
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!active || !hasBluetoothPermission()) return
            when (intent.action) {
                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)) {
                        BluetoothAdapter.STATE_ON -> {
                            triedAutoConnect = false
                            start()
                        }
                        BluetoothAdapter.STATE_TURNING_OFF, BluetoothAdapter.STATE_OFF -> {
                            stopScan()
                            discoveredMap.clear()
                            publishScan()
                            resetProfile()
                            refreshPairedHosts()
                            publishState(HidConnectionState.BluetoothOff)
                        }
                    }
                }
                BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> {
                    if (isScanning && adapter?.isDiscovering != true) {
                        isScanning = false
                        publishScan()
                    }
                }
                BluetoothDevice.ACTION_FOUND -> {
                    if (!isScanning || !hasScanPermission()) return
                    val device = extractDevice(intent) ?: return
                    discoveredMap[device.address] = DiscoveredDevice(
                        safeDeviceName(device), device.address, safeMajorClass(device),
                        intent.getShortExtra(BluetoothDevice.EXTRA_RSSI, -75).toInt(),
                        device.bondState == BluetoothDevice.BOND_BONDED, device
                    )
                    publishScan()
                }
                BluetoothDevice.ACTION_BOND_STATE_CHANGED -> {
                    val device = extractDevice(intent) ?: return
                    refreshPairedHosts()
                    val bond = device.bondState
                    discoveredMap[device.address]?.let {
                        discoveredMap[device.address] = it.copy(bonded = bond == BluetoothDevice.BOND_BONDED)
                        publishScan()
                    }
                    if (attempt?.device == device) {
                        when (bond) {
                            BluetoothDevice.BOND_BONDED -> advanceAttempt()
                            BluetoothDevice.BOND_NONE -> failAttempt()
                        }
                    }
                }
                BluetoothAdapter.ACTION_CONNECTION_STATE_CHANGED,
                BluetoothDevice.ACTION_ACL_CONNECTED,
                BluetoothDevice.ACTION_ACL_DISCONNECTED,
                HID_DEVICE_CONNECTION_CHANGED,
                HID_INPUT_CONNECTION_CHANGED -> {
                    // The ACL can belong to another profile. Read the actual HID connection state.
                    val device = extractDevice(intent) ?: return
                    if (device == reportSession?.host || device == attempt?.device ||
                        device == inboundHost || device == disconnectingHost) {
                        hidDevice?.let {
                            val state = it.getConnectionState(device)
                            if (state == BluetoothProfile.STATE_CONNECTED || device == reportSession?.host ||
                                device == disconnectingHost) {
                                handleHidState(device, state)
                            }
                        }
                    } else {
                        hidDevice?.takeIf { isAppRegistered && !unregistering }
                            ?.connectedDevices?.firstOrNull()?.let { confirmConnected(it) }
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

    private fun registerReceiver() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(BluetoothAdapter.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
            addAction(BluetoothDevice.ACTION_FOUND)
            addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(HID_DEVICE_CONNECTION_CHANGED)
            addAction(HID_INPUT_CONNECTION_CHANGED)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
        } else {
            context.registerReceiver(receiver, filter)
        }
        receiverRegistered = true
    }

    private fun hasBluetoothPermission(): Boolean = canConnect(context)

    fun hasScanPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            hasBluetoothPermission() &&
                context.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
        } else {
            context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        }
    }

    internal fun start() {
        active = true
        if (!hasBluetoothPermission() || adapter == null || !adapter.isEnabled) {
            updateState()
            // The service remains available to observe the adapter turning on.
            if (hasBluetoothPermission() && adapter != null) registerReceiver()
            return
        }
        registerReceiver()
        refreshPairedHosts()
        if (profileListener != null) return

        val listener = object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                val hid = proxy as? BluetoothHidDevice ?: return
                // Post even if a vendor delivers the callback off the main thread.
                mainHandler.post {
                    if (profileListener !== this || !active) {
                        adapter.closeProfileProxy(BluetoothProfile.HID_DEVICE, proxy)
                    } else {
                        hidDevice = hid
                        registerHidApp(hid)
                    }
                }
            }

            override fun onServiceDisconnected(profile: Int) {
                mainHandler.post {
                    if (profileListener !== this || !active) return@post
                    if (reportSession != null) triedAutoConnect = false
                    resetProfile()
                    start()
                }
            }
        }
        profileListener = listener
        updateState()
        if (adapter.getProfileProxy(context, listener, BluetoothProfile.HID_DEVICE)) {
            armProfileTimeout()
        } else {
            profileListener = null
            publishState(HidConnectionState.Unsupported)
        }
    }

    private fun armProfileTimeout() {
        mainHandler.removeCallbacks(profileTimeout)
        mainHandler.postDelayed(profileTimeout, TIMEOUT_MS)
    }

    private fun registerHidApp(hid: BluetoothHidDevice) {
        if (!hasBluetoothPermission()) {
            resetProfile()
            updateState()
            return
        }
        val type = deviceType
        val callback = object : BluetoothHidDevice.Callback() {
            override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, registered: Boolean) {
                if (registration !== this || !active) return
                if (!hasBluetoothPermission()) {
                    resetProfile()
                    updateState()
                    return
                }
                mainHandler.removeCallbacks(profileTimeout)
                if (!registered) {
                    val shouldRegisterAgain = unregistering || isAppRegistered
                    if (!unregistering && reportSession != null) triedAutoConnect = false
                    attempt?.startedHidConnection = false
                    registration = null
                    isAppRegistered = false
                    unregistering = false
                    registeredType = null
                    clearReportSession()
                    inboundHost = null
                    disconnectingHost = null
                    if (shouldRegisterAgain) {
                        updateState()
                        registerHidApp(hid)
                    } else {
                        resetProfile()
                        publishState(HidConnectionState.Unsupported)
                    }
                    return
                }
                isAppRegistered = true
                registeredType = type
                if (type != deviceType) {
                    unregisterForDeviceSwitch()
                    return
                }
                refreshPairedHosts()
                val connected = hid.connectedDevices.firstOrNull()
                    ?: pluggedDevice?.takeIf { hid.getConnectionState(it) == BluetoothProfile.STATE_CONNECTED }
                if (connected != null) confirmConnected(connected)
                advanceAttempt()
                if (attempt == null && reportSession == null && !triedAutoConnect) {
                    mainHandler.postDelayed(autoConnect, 350L)
                }
            }

            override fun onConnectionStateChanged(device: BluetoothDevice?, state: Int) {
                if (registration === this && device != null && hasBluetoothPermission()) {
                    handleHidState(device, state)
                }
            }
        }
        val sdp = BluetoothHidDeviceAppSdpSettings(
            "miaokongjianshu", "Bluetooth HID Remote", "miaokongjianshu",
            BluetoothHidDevice.SUBCLASS1_COMBO, HidKeyMapper.descriptorFor(type)
        )
        registration = callback
        if (hid.registerApp(sdp, null, null, callbackExecutor, callback)) {
            armProfileTimeout()
        } else {
            resetProfile()
            publishState(HidConnectionState.Unsupported)
        }
    }

    private fun resetProfile() {
        mainHandler.removeCallbacks(profileTimeout)
        mainHandler.removeCallbacks(connectTimeout)
        cancelReconnect()
        failedDevice = null
        attempt = null
        inboundHost = null
        disconnectingHost = null
        profileListener = null
        val hid = hidDevice
        val hadRegistration = registration != null
        hidDevice = null
        registration = null
        isAppRegistered = false
        unregistering = false
        registeredType = null
        clearReportSession()
        if (hid != null) {
            if (hadRegistration && hasBluetoothPermission()) runCatching { hid.unregisterApp() }
            adapter?.closeProfileProxy(BluetoothProfile.HID_DEVICE, hid)
        }
    }

    fun startScan(): Boolean {
        val bluetooth = adapter ?: return false
        if (!active || attempt != null || inboundHost != null || !hasScanPermission() || !bluetooth.isEnabled) return false
        cancelReconnect()
        stopScan()
        discoveredMap.clear()
        isScanning = runCatching { bluetooth.startDiscovery() }.getOrDefault(false)
        publishScan()
        return isScanning
    }

    fun stopScan() {
        if (!isScanning) return
        isScanning = false
        cancelDiscovery()
        publishScan()
    }

    private fun cancelDiscovery() {
        val bluetooth = adapter ?: return
        if (hasScanPermission() && bluetooth.isDiscovering) {
            runCatching { bluetooth.cancelDiscovery() }
        }
    }

    fun refreshPairedHosts() {
        val bonded = if (hasBluetoothPermission()) adapter?.bondedDevices.orEmpty() else emptySet()
        pairedHosts = bonded.map {
            PairedHost(safeDeviceName(it), it.address, safeMajorClass(it), it)
        }.sortedWith(
            compareByDescending<PairedHost> { it.majorClass == BluetoothClass.Device.Major.COMPUTER }
                .thenBy { it.name.lowercase() }
        )
        observer?.onHostsChanged(pairedHosts)
    }

    private fun tryAutoConnectLast() {
        if (triedAutoConnect || !isAppRegistered || unregistering ||
            reportSession != null || attempt != null || inboundHost != null || isScanning) return
        triedAutoConnect = true
        val match = pairedHosts.firstOrNull { it.address.equals(lastHost, ignoreCase = true) }
            ?: pairedHosts.filter { it.majorClass == BluetoothClass.Device.Major.COMPUTER }.singleOrNull()
            ?: return
        pairAndConnect(match.device, automatic = true)
    }

    fun retryFailedConnection() {
        val device = failedDevice ?: return
        if (hasBluetoothPermission() && reportSession?.host != device) pairAndConnect(device)
    }

    fun connectToHost(host: PairedHost) = pairAndConnect(host.device)

    fun pairAndConnect(device: BluetoothDevice, automatic: Boolean = false) {
        if (!active || attempt != null || !hasBluetoothPermission() || adapter?.isEnabled != true) return
        cancelReconnect()
        failedDevice = null
        automaticAttempt = automatic
        triedAutoConnect = true
        stopScan()
        cancelDiscovery()
        if (reportSession?.host == device) return
        val bond = device.bondState
        attempt = Attempt(device, bond == BluetoothDevice.BOND_BONDED)
        armConnectTimeout(if (bond == BluetoothDevice.BOND_BONDED) TIMEOUT_MS else 60_000L)
        updateState()
        when (bond) {
            BluetoothDevice.BOND_BONDED -> advanceAttempt()
            BluetoothDevice.BOND_BONDING -> Unit
            else -> if (!runCatching { device.createBond() }.getOrDefault(false)) failAttempt()
        }
    }

    private fun armConnectTimeout(delay: Long = TIMEOUT_MS) {
        mainHandler.removeCallbacks(connectTimeout)
        mainHandler.postDelayed(connectTimeout, delay)
    }

    private fun advanceAttempt() {
        val pending = attempt
        if (pending == null) {
            updateState()
            return
        }
        val device = pending.device
        val hid = hidDevice
        if (device.bondState != BluetoothDevice.BOND_BONDED || pending.startedHidConnection ||
            disconnectingHost != null) return
        updateState()
        if (hid == null || !isAppRegistered || unregistering) {
            start()
            return
        }

        val prior = reportSession?.host ?: inboundHost
        if (prior != null && prior != device) {
            disconnectingHost = prior
            if (hid.getConnectionState(prior) != BluetoothProfile.STATE_DISCONNECTED) {
                if (!hid.disconnect(prior)) failAttempt()
                return
            }
            disconnectingHost = null
            inboundHost = null
            clearReportSession()
        }

        when (hid.getConnectionState(device)) {
            BluetoothProfile.STATE_CONNECTED -> confirmConnected(device)
            BluetoothProfile.STATE_DISCONNECTING -> {
                disconnectingHost = device
                armConnectTimeout()
            }
            BluetoothProfile.STATE_CONNECTING -> {
                pending.startedHidConnection = true
                armConnectTimeout()
            }
            else -> {
                cancelDiscovery()
                pending.startedHidConnection = true
                armConnectTimeout()
                if (!runCatching { hid.connect(device) }.getOrDefault(false)) failAttempt()
            }
        }
    }

    private fun handleHidState(device: BluetoothDevice, state: Int) {
        if (!isAppRegistered || unregistering) return
        when (state) {
            BluetoothProfile.STATE_CONNECTED -> {
                if (disconnectingHost == device) return
                confirmConnected(device)
                advanceAttempt()
            }
            BluetoothProfile.STATE_CONNECTING -> {
                if (attempt == null && reportSession == null && disconnectingHost == null) {
                    if (inboundHost == null) armConnectTimeout()
                    inboundHost = device
                    updateState()
                }
            }
            BluetoothProfile.STATE_DISCONNECTED -> {
                if (reportSession?.host == device) {
                    clearReportSession()
                    if (attempt == null && disconnectingHost == null && !isScanning) {
                        cancelReconnect()
                        reconnectTarget = device
                        mainHandler.postDelayed(reconnect, 2_000L)
                    }
                }
                if (inboundHost == device) {
                    inboundHost = null
                    if (attempt == null) mainHandler.removeCallbacks(connectTimeout)
                }
                if (disconnectingHost == device) {
                    disconnectingHost = null
                    if (attempt == null) mainHandler.removeCallbacks(connectTimeout)
                    advanceAttempt()
                } else if (attempt?.let { it.device == device && it.startedHidConnection } == true) {
                    failAttempt()
                } else {
                    updateState()
                }
            }
        }
    }

    private fun confirmConnected(device: BluetoothDevice) {
        val hid = hidDevice ?: return
        if (disconnectingHost == device) return
        cancelReconnect()
        failedDevice = null
        if (attempt?.device == device) attempt = null
        inboundHost = null
        if (attempt == null) mainHandler.removeCallbacks(connectTimeout)
        if (reportSession?.host != device) {
            clearReportSession()
            reportSession = ReportSession(hid, device)
            triedAutoConnect = true
            lastHost = device.address
            onHostConnected(device.address, safeDeviceName(device), safeMajorClass(device))
            updateState()
            refreshPairedHosts()
        } else {
            updateState()
        }
    }

    private fun failAttempt() {
        val failed = attempt ?: return
        failedDevice = failed.device
        attempt = null
        disconnectingHost = null
        mainHandler.removeCallbacks(connectTimeout)
        updateState()
        if (!automaticAttempt) observer?.onConnectFailed(safeDeviceName(failed.device), failed.alreadyBonded)
        automaticAttempt = false
    }

    fun switchDeviceType(newType: HidDeviceType) {
        if (deviceType == newType) return
        cancelReconnect()
        deviceType = newType
        if (!active) return
        val currentHost = reportSession?.host
        if (currentHost != null && attempt == null) {
            attempt = Attempt(currentHost, alreadyBonded = true)
            armConnectTimeout()
        }
        if (isAppRegistered && registeredType != newType) unregisterForDeviceSwitch()
    }

    private fun unregisterForDeviceSwitch() {
        val hid = hidDevice ?: return
        if (unregistering) return
        unregistering = true
        clearReportSession()
        attempt?.startedHidConnection = false
        updateState()
        if (hid.unregisterApp()) armProfileTimeout() else {
            resetProfile()
            publishState(HidConnectionState.Unsupported)
        }
    }

    fun disconnect() {
        cancelReconnect()
        val pending = attempt
        val host = pending?.device ?: inboundHost ?: reportSession?.host ?: return
        attempt = null
        inboundHost = null
        triedAutoConnect = true
        mainHandler.removeCallbacks(connectTimeout)
        if (pending != null && !pending.startedHidConnection) {
            updateState()
            return
        }
        val hid = hidDevice
        if (hid == null || !hasBluetoothPermission()) {
            clearReportSession()
        } else if (hid.disconnect(host)) {
            disconnectingHost = host
            clearReportSession()
            armConnectTimeout()
        } else if (hid.getConnectionState(host) == BluetoothProfile.STATE_DISCONNECTED) {
            clearReportSession()
        }
        updateState()
    }

    private fun clearReportSession() {
        reportSession = null
        volumeMouse.reset(release = false)
        clearPendingMove()
        currentButtonMask = 0
        pendingLeftDownRunnable?.let(mainHandler::removeCallbacks)
        pendingLeftDownRunnable = null
        leftReleaseRunnable?.let(mainHandler::removeCallbacks)
        leftReleaseRunnable = null
        rightReleaseRunnable?.let(mainHandler::removeCallbacks)
        rightReleaseRunnable = null
    }

    internal fun stop() {
        active = false
        stopScan()
        resetProfile()
        if (receiverRegistered) {
            context.unregisterReceiver(receiver)
            receiverRegistered = false
        }
        triedAutoConnect = false
        updateState()
    }

    internal fun release() {
        observer = null
        stop()
        mainHandler.removeCallbacksAndMessages(null)
        sendExecutor.shutdownNow()
    }

    fun sendMouseMove(dx: Int, dy: Int) {
        if (reportSession == null || deviceType == HidDeviceType.TOUCHSCREEN) return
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

    fun setMiddleButton(down: Boolean) {
        flushCoalescedMove(fromTimer = false)
        currentButtonMask = if (down) currentButtonMask or BUTTON_MIDDLE else currentButtonMask and BUTTON_MIDDLE.inv()
        sendReport(buttons = currentButtonMask, dx = 0, dy = 0, wheel = 0)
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

    /**
     * The platform confirms queue acceptance, not the contents of the remote text field.
     * A result from a previous connection must never advance a new transfer.
     */
    @SuppressLint("MissingPermission")
    fun sendTextReport(report: ByteArray, result: (Boolean) -> Unit) {
        sendCheckedReport(HidKeyMapper.REPORT_ID_KEYBOARD, report, result)
    }

    private fun sendCheckedReport(reportId: Int, report: ByteArray, result: (Boolean) -> Unit) {
        val session = reportSession
        if (session == null || sendExecutor.isShutdown) {
            mainHandler.post { result(false) }
            return
        }
        runCatching {
            sendExecutor.execute {
                val accepted = runCatching {
                    reportSession === session && hasBluetoothPermission() &&
                        session.hid.sendReport(session.host, reportId, report)
                }.getOrDefault(false)
                mainHandler.post { result(accepted && reportSession === session) }
            }
        }.onFailure { mainHandler.post { result(false) } }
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
        val report = HidKeyMapper.buildMouseReport(buttons or volumeMouse.mask, dx, dy, wheel)
        sendRawReport(HidKeyMapper.REPORT_ID_MOUSE, report)
    }

    @SuppressLint("MissingPermission")
    private fun sendRawReport(reportId: Int, report: ByteArray) {
        val session = reportSession ?: return
        if (sendExecutor.isShutdown) return
        runCatching {
            sendExecutor.execute {
                if (reportSession === session && hasBluetoothPermission()) {
                    runCatching { session.hid.sendReport(session.host, reportId, report) }
                }
            }
        }
    }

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
        private const val TIMEOUT_MS = 15_000L
        private const val HID_DEVICE_CONNECTION_CHANGED = "android.bluetooth.hiddevice.profile.action.CONNECTION_STATE_CHANGED"
        private const val HID_INPUT_CONNECTION_CHANGED = "android.bluetooth.input.profile.action.CONNECTION_STATE_CHANGED"

        internal fun canConnect(context: Context): Boolean =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
    }
}
