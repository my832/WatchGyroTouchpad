package com.watch.gyrotouchpad

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.watch.gyrotouchpad.hid.BluetoothHidMouseManager
import com.watch.gyrotouchpad.hid.DiscoveredDevice
import com.watch.gyrotouchpad.hid.HidConnectionService
import com.watch.gyrotouchpad.hid.HidConnectionState
import com.watch.gyrotouchpad.hid.HidKeyMapper
import com.watch.gyrotouchpad.hid.TextPlan
import com.watch.gyrotouchpad.model.TrackpadGesture
import com.watch.gyrotouchpad.model.PresentationClock
import com.watch.gyrotouchpad.ui.PresentationTimerView
import com.watch.gyrotouchpad.hid.PairedHost
import com.watch.gyrotouchpad.model.CustomMacro
import com.watch.gyrotouchpad.model.HidDeviceType
import com.watch.gyrotouchpad.model.MacroRepository
import com.watch.gyrotouchpad.model.SettingsRepository
import com.watch.gyrotouchpad.model.TouchpadSettings
import com.watch.gyrotouchpad.model.UiStyle
import com.watch.gyrotouchpad.model.VibrationLevel
import com.watch.gyrotouchpad.model.VolumeKeyMode
import com.watch.gyrotouchpad.model.VolumeKeyRouter
import com.watch.gyrotouchpad.model.VolumeKeyRouter.Action as VolumeAction
import com.watch.gyrotouchpad.sensor.GyroMouseController
import com.watch.gyrotouchpad.ui.OnboardingOverlayView
import com.watch.gyrotouchpad.ui.PhoneRemotePanel
import com.watch.gyrotouchpad.ui.TouchpadView
import com.watch.gyrotouchpad.ui.UiTheme
import com.watch.gyrotouchpad.ui.VolumeKeyPanel
import com.watch.gyrotouchpad.ui.ModifierModeRow
import com.watch.gyrotouchpad.ui.SettingsGlyph
import com.watch.gyrotouchpad.ui.styleSettingsControls
import com.watch.gyrotouchpad.ui.animatePanelIn
import com.watch.gyrotouchpad.ui.showWithTransition
import kotlin.math.roundToInt

private enum class ScreenPage {
    HOME,
    TOUCHPAD,
    WATCH_REMOTE,
    BT_SCAN,
    DEVICE_TYPE,
    SETTINGS
}

/**
 * 纯原生 Android View 架构（零 Compose / Material3 依赖）：
 * - 手表版 (watch)：一级菜单 + 100% 全屏陀螺仪触控板 + 快捷遥控 + 蓝牙选择 + 设备类型
 * - 手机版 (phone)：极简磨砂触控板 + 电视遥控器 + 横竖屏触摸键盘 + 游戏手柄 + 自定义宏 + 全屏空鼠
 * - 通过前台服务连接经典蓝牙 HID
 */
class MainActivity : Activity() {

    private val isWatch = BuildConfig.IS_WATCH_FLAVOR

    private lateinit var settingsRepository: SettingsRepository
    private lateinit var macroRepository: MacroRepository
    private var hidMouseManager: BluetoothHidMouseManager? = null
    private var hidServiceBound = false
    private var scanAfterBinding = false
    private var activityResumed = false
    private val volumeKeys = VolumeKeyRouter()
    private var volumePanel: VolumeKeyPanel? = null
    private var volumeWarning: Toast? = null
    private var nextVolumeWarningAt = 0L

    private val hidObserver = object : BluetoothHidMouseManager.Observer {
        override fun onStateChanged() {
            if (hidState !is HidConnectionState.Connected) {
                stopText("连接已断开，请核对电脑端最后一个字符")
                if (::touchpadCanvasView.isInitialized) touchpadCanvasView.cancelInteraction()
                phoneRemotePanel?.releaseHeldControls()
                releaseKeyboard()
                resetGamepadState()
            }
            updateConnectionUi()
            if (scanAfterBinding && currentPage == ScreenPage.BT_SCAN && hidState != HidConnectionState.Stopped) {
                scanAfterBinding = false
                beginBtScan()
            }
        }

        override fun onHostsChanged(hosts: List<PairedHost>) {
            updatePairedHostsUi(hosts)
        }

        override fun onScanUpdated(scanning: Boolean, devices: List<DiscoveredDevice>) {
            updateBtScanListUi(scanning, devices)
        }

        override fun onConnectFailed(hostName: String, alreadyBonded: Boolean) {
            if (activityResumed && !isFinishing && currentPage == ScreenPage.BT_SCAN) {
                showBtConnectFailedDialog(hostName, alreadyBonded)
            }
        }
    }

    private val hidServiceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            val manager = (binder as HidConnectionService.LocalBinder).controller
            hidMouseManager = manager
            manager.switchDeviceType(settings.hidDeviceType)
            manager.observe(hidObserver)
        }

        override fun onServiceDisconnected(name: ComponentName) {
            stopText("蓝牙服务已中断")
            phoneRemotePanel?.releaseHeldControls()
            releaseKeyboard()
            hidMouseManager?.removeObserver(hidObserver)
            hidMouseManager = null
            updateBtScanListUi(false, emptyList())
            updatePairedHostsUi(emptyList())
            updateConnectionUi()
        }
    }

    private val hidState: HidConnectionState
        get() = if (!BluetoothHidMouseManager.canConnect(this)) HidConnectionState.PermissionRequired
        else hidMouseManager?.currentState ?: HidConnectionState.Initializing
    private lateinit var gyroController: GyroMouseController

    private var toneGenerator: ToneGenerator? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private val heldKeyboardKeys = linkedSetOf<Int>()
    private val presentationClock = PresentationClock()
    private val padPrefs by lazy { getSharedPreferences("gesture_deck", MODE_PRIVATE) }
    private var textJob: TextPlan? = null
    private var acceptedChars = 0
    private var textSession = 0L
    private val sendNextTextKey = Runnable { dispatchNextTextKey() }
    private val textTimeout = Runnable { stopText("蓝牙响应超时，请核对电脑端最后一个字符") }

    private var currentPage: ScreenPage = ScreenPage.HOME
    private var settings: TouchpadSettings = TouchpadSettings()
    private var isCalibrating = false

    private lateinit var rootContainer: FrameLayout
    private lateinit var homePageView: View
    private lateinit var touchpadPageView: View
    private lateinit var watchRemotePageView: View
    private lateinit var btScanPageView: View
    private lateinit var deviceTypePageView: View
    private lateinit var settingsPageView: View
    private var phoneRemotePanel: PhoneRemotePanel? = null
    private var resumeGuideAfterPicker = false
    private var onboardingOverlay: OnboardingOverlayView? = null

    // BT Scan UI refs (仿照 base.apk BtScanActivity)
    private lateinit var btScanBtn: TextView
    private lateinit var btConnectedDot: View
    private lateinit var btScanStatusText: TextView
    private lateinit var btScanSubStatusText: TextView
    private lateinit var btDisconnectBtn: TextView
    private lateinit var btDeviceTypeSummaryBtn: TextView
    private lateinit var btHistoryHeader: TextView
    private lateinit var btHistoryListLayout: LinearLayout
    private lateinit var btPairedListLayout: LinearLayout
    private lateinit var btScannedListLayout: LinearLayout

    // 横屏状态记录（手机端键盘/手柄支持一键横屏与全屏手柄）
    private var isLandscapeRequested = false
    private var isGamepadFullscreenRequested = false

    // Device Type UI refs (仿照 base.apk DeviceTypeActivity)
    private val deviceTypeCards = mutableMapOf<HidDeviceType, LinearLayout>()
    private val deviceTypeBadges = mutableMapOf<HidDeviceType, TextView>()
    private val uiStyleCards = mutableMapOf<UiStyle, LinearLayout>()
    private val uiStyleBadges = mutableMapOf<UiStyle, TextView>()
    private var settingsDeviceTypeBtn: TextView? = null
    private var watchDeviceTypeBtn: TextView? = null

    // 缓存扫描结果与游戏手柄当前状态
    private var lastIsScanning = false
    private var lastScannedDevices: List<DiscoveredDevice> = emptyList()
    private var gamepadButtons = 0
    private var gamepadAxisX = 0
    private var gamepadAxisY = 0

    // Watch Home UI refs
    private lateinit var statusDotView: View
    private lateinit var statusLabelView: TextView
    private lateinit var modeQuickSwitchBtn: TextView
    private lateinit var pairedSectionLayout: LinearLayout
    private lateinit var pairedListLayout: LinearLayout

    // Fullscreen Touchpad UI refs
    private lateinit var touchpadCanvasView: TouchpadView
    private lateinit var touchpadStatusDot: View
    private lateinit var touchpadStatusLabel: TextView

    // Settings UI refs
    private lateinit var sensitivityValueText: TextView
    private lateinit var sensitivitySeekBar: SeekBar
    private lateinit var antiShakeValueText: TextView
    private lateinit var antiShakeSeekBar: SeekBar
    private var touchSensValueText: TextView? = null
    private var touchSensSeekBar: SeekBar? = null
    private lateinit var scrollSensValueText: TextView
    private lateinit var reverseScrollSwitch: Switch
    private lateinit var scrollSensSeekBar: SeekBar
    private lateinit var vibrationBtn: TextView
    private lateinit var keySoundSwitch: Switch
    private lateinit var volumeKeyModeBtn: TextView
    private var modifierModeRow: ModifierModeRow? = null
    private lateinit var calibrateButton: TextView
    private lateinit var invertXSwitch: Switch
    private lateinit var invertYSwitch: Switch

    private val density by lazy { resources.displayMetrics.density }
    private fun dp(v: Int): Int = (v * density).roundToInt()

    private var hasRequestedPermissionsOnce = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        settingsRepository = SettingsRepository(this)
        macroRepository = MacroRepository(this)
        settings = settingsRepository.load()
        UiTheme.currentStyle = settings.uiStyle

        toneGenerator = runCatching { ToneGenerator(AudioManager.STREAM_SYSTEM, 45) }.getOrNull()

        gyroController = GyroMouseController(
            context = this,
            onMouseMove = { dx, dy ->
                dispatchMouseMove(dx, dy)
                if (currentPage == ScreenPage.TOUCHPAD) {
                    touchpadCanvasView.onGyroDelta(dx, dy)
                } else if (!isWatch && currentPage == ScreenPage.HOME) {
                    phoneRemotePanel?.onGyroDelta(dx, dy)
                }
            },
            onCalibrationProgress = { progress ->
                runOnUiThread {
                    calibrateButton.text = "请保持静止 ${(progress * 100).roundToInt()}%"
                }
            },
            onCalibrationComplete = { bx, by, bz ->
                runOnUiThread {
                    isCalibrating = false
                    calibrateButton.isEnabled = true
                    calibrateButton.text = "陀螺仪静止校准（已完成）"
                    updateSettings(settings.copy(biasX = bx, biasY = by, biasZ = bz))
                    triggerFeedback(isLong = false)
                }
            }
        ).apply {
            this.settings = this@MainActivity.settings
        }

        rootContainer = FrameLayout(this).apply {
            background = UiTheme.createBackdropDrawable()
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        homePageView = if (isWatch) buildWatchHomeView() else buildPhoneRemoteView()
        touchpadPageView = buildTouchpadView()
        watchRemotePageView = if (isWatch) buildWatchRemoteView() else View(this)
        btScanPageView = buildBtScanView()
        deviceTypePageView = buildDeviceTypeView()
        settingsPageView = buildSettingsView()

        if (settings.uiStyle == UiStyle.LIQUID_GLASS) {
            rootContainer.addView(frostedBackdrop(), FrameLayout.LayoutParams(-1, -1))
        }
        rootContainer.addView(homePageView)
        rootContainer.addView(touchpadPageView)
        if (isWatch) {
            rootContainer.addView(watchRemotePageView)
        }
        rootContainer.addView(btScanPageView)
        rootContainer.addView(deviceTypePageView)
        rootContainer.addView(settingsPageView)
        setContentView(rootContainer)

        window.decorView.post { runCatching { enableFullScreen() } }

        phoneRemotePanel?.updateMacros(macroRepository.loadAll())
        syncDeviceTypeUi()
        syncSettingsToUi()
        switchTo(ScreenPage.HOME)
        if (!settingsRepository.hasCompletedOnboarding()) {
            showOnboardingGuide()
        }
    }

    override fun onResume() {
        super.onResume()
        activityResumed = true
        window.decorView.post { runCatching { enableFullScreen() } }
        startActiveTransport(allowPermissionPrompt = false)
        if (shouldTrackGyro()) {
            gyroController.startTracking()
        }
    }

    override fun onPause() {
        activityResumed = false
        volumePanel?.let { dismissVolumePanel() }
        volumeKeys.reset()
        volumeWarning?.cancel()
        volumeWarning = null
        nextVolumeWarningAt = 0L
        hidMouseManager?.cancelVolumeMouse()
        super.onPause()
        stopText("已暂停，请核对电脑端最后一个字符")
        touchpadCanvasView.cancelInteraction()
        gyroController.stopTracking()
        phoneRemotePanel?.releaseHeldControls()
        releaseKeyboard()
        resetGamepadState()
        dispatchLeftHold(false)
        dispatchRightHold(false)
        hidMouseManager?.setMiddleButton(false)
    }

    override fun onDestroy() {
        super.onDestroy()
        mainHandler.removeCallbacksAndMessages(null)
        gyroController.release()
        hidMouseManager?.removeObserver(hidObserver)
        if (hidServiceBound) {
            unbindService(hidServiceConnection)
            hidServiceBound = false
        }
        hidMouseManager = null
        runCatching { toneGenerator?.release() }
        toneGenerator = null
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val up = when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> true
            KeyEvent.KEYCODE_VOLUME_DOWN -> false
            else -> return super.dispatchKeyEvent(event)
        }
        if (event.action == KeyEvent.ACTION_UP) {
            return volumeKeys.release(up, event.downTime) || super.dispatchKeyEvent(event)
        }
        if (event.action != KeyEvent.ACTION_DOWN) return super.dispatchKeyEvent(event)

        val controlPage = when (currentPage) {
            ScreenPage.HOME, ScreenPage.TOUCHPAD, ScreenPage.WATCH_REMOTE -> true
            else -> false
        }
        val manager = hidMouseManager
        val mode = settings.volumeKeyMode
        val reportType = manager?.readyReportType
        // Only a resumed control surface receiving the actual key event owns mouse mode.
        // A hidden editor or a stale focus change after rotation must not unbind the keys.
        val active = controlPage && activityResumed && !isFinishing && !isDestroyed &&
            onboardingOverlay?.visibility != View.VISIBLE
        val action = volumeKeys.down(
            up, event.downTime, event.repeatCount, mode, reportType ?: settings.hidDeviceType,
            active = active && (mode == VolumeKeyMode.MOUSE_BUTTONS ||
                (hasWindowFocus() && currentFocus !is EditText && textJob == null)),
            connected = reportType != null
        )
        when (action) {
            VolumeAction.PASS -> return super.dispatchKeyEvent(event)
            VolumeAction.CONSUME -> return true
            VolumeAction.NOT_CONNECTED -> return warnVolumeKey("未连接电脑，音量键无法发送鼠标点击")
            VolumeAction.UNSUPPORTED_DEVICE -> return warnVolumeKey("触屏模式不支持鼠标键，请切换到键鼠模式")
            VolumeAction.LEFT_CLICK, VolumeAction.RIGHT_CLICK -> {
                if (manager == null) return warnVolumeKey("未连接电脑，音量键无法发送鼠标点击")
                manager.clickVolumeMouse(action) {
                    warnVolumeKey("鼠标点击未完成，请检查蓝牙连接或松开触控按键")
                }
            }
            VolumeAction.VOLUME_UP -> dispatchKeyTap(0xAF, 0)
            VolumeAction.VOLUME_DOWN -> dispatchKeyTap(0xAE, 0)
            VolumeAction.PREVIOUS_SLIDE -> dispatchKeyTap(0x21, 0)
            VolumeAction.NEXT_SLIDE -> dispatchKeyTap(0x22, 0)
        }
        triggerFeedback(isLong = false)
        return true
    }

    private fun warnVolumeKey(message: String): Boolean {
        val now = android.os.SystemClock.elapsedRealtime()
        if (activityResumed && now >= nextVolumeWarningAt) {
            nextVolumeWarningAt = now + 2500L
            volumeWarning?.cancel()
            volumeWarning = Toast.makeText(this, message, Toast.LENGTH_SHORT).also { it.show() }
        }
        return true
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        dismissVolumePanel()
        window.decorView.post { runCatching { enableFullScreen() } }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (volumePanel != null) {
            dismissVolumePanel()
            return
        }
        val guide = onboardingOverlay
        if (guide != null && guide.visibility == View.VISIBLE) {
            if (guide.goBack()) return
            settingsRepository.setOnboardingCompleted(true)
            guide.visibility = View.GONE
            setGuideAccessibility(false)
            resumeControls()
            return
        }
        if (!isWatch && isGamepadFullscreenRequested) {
            setGamepadFullscreenMode(false)
            return
        }
        if (!isWatch && isLandscapeRequested) {
            setLandscapeMode(false)
            return
        }
        if (currentPage == ScreenPage.SETTINGS && returnToSettingsMenu != null) {
            returnToSettingsMenu?.invoke()
            return
        }
        if (currentPage != ScreenPage.HOME) {
            switchTo(ScreenPage.HOME)
        } else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    private fun setLandscapeMode(landscape: Boolean) {
        if (isWatch) return
        isLandscapeRequested = landscape
        requestedOrientation = if (landscape) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        phoneRemotePanel?.setLandscapeMode(landscape)
        window.decorView.post { runCatching { enableFullScreen() } }
    }

    private fun setGamepadFullscreenMode(fullscreen: Boolean) {
        if (isWatch) return
        isGamepadFullscreenRequested = fullscreen
        isLandscapeRequested = fullscreen
        requestedOrientation = if (fullscreen) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        phoneRemotePanel?.setGamepadFullscreenMode(fullscreen)
        if (fullscreen || shouldTrackGyro()) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        window.decorView.post { runCatching { enableFullScreen() } }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (grantResults.isEmpty() || grantResults.any { it != PackageManager.PERMISSION_GRANTED }) {
            updateConnectionUi()
            val permission = permissions.firstOrNull { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
            if (permission != null && !shouldShowRequestPermissionRationale(permission) && !isFinishing) {
                AlertDialog.Builder(this)
                    .setTitle("需要蓝牙权限")
                    .setMessage("在应用权限中允许附近设备。旧版系统扫描附近设备还需要位置权限。")
                    .setPositiveButton("应用设置") { _, _ ->
                        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:$packageName")))
                    }
                    .setNegativeButton("稍后", null).show()
            }
            return
        }
        when (requestCode) {
            REQ_BT_PERMISSIONS -> startActiveTransport()
            REQ_BT_SCAN_PERMISSION -> if (currentPage == ScreenPage.BT_SCAN) beginBtScan()
            REQ_BT_DISCOVERABLE -> requestDiscoverable()
        }
    }

    private fun startActiveTransport(allowPermissionPrompt: Boolean = false) {
        if (BluetoothHidMouseManager.canConnect(this)) {
            val intent = Intent(this, HidConnectionService::class.java)
            try {
                startForegroundService(intent)
                if (!hidServiceBound) {
                    hidServiceBound = bindService(intent, hidServiceConnection, Context.BIND_AUTO_CREATE)
                }
            } catch (_: IllegalStateException) {
                // Retry from onResume if Android has put this activity in the background.
            } catch (_: SecurityException) {
                // Permission can be revoked while the app is being brought to the foreground.
            }
        } else if (allowPermissionPrompt && !hasRequestedPermissionsOnce) {
            hasRequestedPermissionsOnce = true
            requestBluetoothPermissionsIfNeeded()
        }
        updateConnectionUi()
    }

    private fun shouldTrackGyro(): Boolean {
        if (volumePanel != null) return false
        if (onboardingOverlay?.visibility == View.VISIBLE) return false
        return when {
            currentPage == ScreenPage.TOUCHPAD -> true
            !isWatch && currentPage == ScreenPage.HOME -> phoneRemotePanel?.shouldTrackGyroNow == true
            else -> false
        }
    }

    private fun switchTo(page: ScreenPage) {
        if (page != ScreenPage.HOME && isGamepadFullscreenRequested) {
            setGamepadFullscreenMode(false)
        } else if (page != ScreenPage.HOME && isLandscapeRequested) {
            setLandscapeMode(false)
        }
        if (currentPage == ScreenPage.DEVICE_TYPE && page == ScreenPage.HOME && resumeGuideAfterPicker) {
            switchTo(ScreenPage.BT_SCAN)
            return
        }
        if (currentPage == ScreenPage.BT_SCAN && page != ScreenPage.BT_SCAN) {
            scanAfterBinding = false
            hidMouseManager?.stopScan()
            if (resumeGuideAfterPicker && page == ScreenPage.HOME) {
                resumeGuideAfterPicker = false
                setGuideAccessibility(true)
                onboardingOverlay?.showWithTransition(true, animateEntrance = true)
                onboardingOverlay?.bringToFront()
            }
        }
        val animatePage = currentPage != page
        if (animatePage) {
            touchpadCanvasView.cancelInteraction()
            phoneRemotePanel?.releaseHeldControls()
            stopText("已离开当前页面")
        }
        currentPage = page
        homePageView.showWithTransition(page == ScreenPage.HOME, animatePage)
        touchpadPageView.showWithTransition(page == ScreenPage.TOUCHPAD, animatePage)
        if (isWatch) {
            watchRemotePageView.showWithTransition(page == ScreenPage.WATCH_REMOTE, animatePage)
        }
        btScanPageView.showWithTransition(page == ScreenPage.BT_SCAN, animatePage)
        deviceTypePageView.showWithTransition(page == ScreenPage.DEVICE_TYPE, animatePage)
        settingsPageView.showWithTransition(page == ScreenPage.SETTINGS, animatePage)

        if (page == ScreenPage.BT_SCAN) {
            hidMouseManager?.refreshPairedHosts()
            syncDeviceTypeUi()
            refreshBtScanSections()
        } else if (page == ScreenPage.DEVICE_TYPE) {
            syncDeviceTypeUi()
        }

        if (shouldTrackGyro()) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            gyroController.startTracking()
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            gyroController.stopTracking()
        }
        updateConnectionUi()
    }

    private fun buildPhoneRemoteView(): View {
        statusDotView = View(this)
        statusLabelView = TextView(this)
        modeQuickSwitchBtn = TextView(this)
        pairedSectionLayout = LinearLayout(this)
        pairedListLayout = LinearLayout(this)

        val panel = PhoneRemotePanel(
            context = this,
            onStatusClick = { handleStatusClick() },
            onOpenBtPicker = {
                switchTo(ScreenPage.BT_SCAN)
                if (hidState == HidConnectionState.PermissionRequired || hidState == HidConnectionState.BluetoothOff) {
                    handleStatusClick()
                }
            },
            onOpenDeviceType = { switchTo(ScreenPage.DEVICE_TYPE) },
            onEnterFullscreenTouchpad = { switchTo(ScreenPage.TOUCHPAD) },
            onOpenSettings = {
                syncSettingsToUi()
                switchTo(ScreenPage.SETTINGS)
            },
            onToggleGyro = { _ ->
                if (shouldTrackGyro()) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    gyroController.startTracking()
                } else {
                    if (!isGamepadFullscreenRequested) {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                    gyroController.stopTracking()
                }
            },
            onToggleLandscape = { land -> setLandscapeMode(land) },
            onToggleGamepadFullscreen = { fs -> setGamepadFullscreenMode(fs) },
            onTouchDownFreeze = { gyroController.freezeBriefly(85L) },
            onMoveDelta = { dx, dy -> dispatchMouseMove(dx, dy) },
            onLeftClick = { isDoubleSecond ->
                dispatchLeftClick()
                if (isDoubleSecond) {
                    triggerDoubleFeedback()
                } else {
                    triggerFeedback(isLong = false)
                }
            },
            onDoubleTapCue = { triggerDoubleFeedback() },
            onRightClick = {
                dispatchRightClick()
                triggerFeedback(isLong = true)
            },
            onMiddleClick = {
                dispatchMiddleClick()
                triggerFeedback(isLong = false)
            },
            onMiddleHoldChanged = { down -> hidMouseManager?.setMiddleButton(down) },
            onLeftHoldChanged = { down -> dispatchLeftHold(down) },
            onLongPressCue = { triggerFeedback(isLong = false) },
            onRightHoldChanged = ::dispatchRightHold,
            onScroll = { wheel -> dispatchScroll(wheel) },
            onScrollTick = { triggerFeedback(isLong = false) },
            onAbsoluteTouch = { down, xn, yn -> dispatchAbsoluteTouch(down, xn, yn) },
            onSendKey = { vk, mod ->
                dispatchKeyTap(vk, mod)
                triggerFeedback(isLong = false)
            },
            onReleaseKeyboard = ::releaseKeyboard,
            onSendKeyState = { vk, down ->
                if (settings.hidDeviceType != HidDeviceType.GAMEPAD) {
                    dispatchKeyState(vk, down)
                }
                if (down) triggerFeedback(isLong = false)
            },
            onGamepadAxis = { ax, ay ->
                if (settings.hidDeviceType == HidDeviceType.GAMEPAD) {
                    gamepadAxisX = ax
                    gamepadAxisY = ay
                    dispatchGamepadState()
                }
            },
            onGamepadButton = { bit, down ->
                if (settings.hidDeviceType == HidDeviceType.GAMEPAD) {
                    gamepadButtons = if (down) (gamepadButtons or bit) else (gamepadButtons and bit.inv())
                    dispatchGamepadState()
                }
            },
            onSendText = { text ->
                dispatchText(text).also { sent ->
                    if (sent) triggerFeedback(isLong = false)
                }
            },
            onCancelText = { stopText("已停止，请核对电脑端最后一个字符") },
            onBrowserGesture = ::dispatchBrowserGesture,
            onGestureConfig = { fine, shortcuts ->
                padPrefs.edit().putBoolean("precision", fine).putBoolean("shortcuts", shortcuts).apply()
                applyGestures()
                triggerFeedback(isLong = false)
            },
            presentationClock = presentationClock,
            onSelectVolumeKeyMode = { anchor -> showVolumeKeyPanel(anchor) },
            onChangeModifierMode = ::changeModifierMode,
            onSaveMacro = { macro: CustomMacro ->
                val list = macroRepository.upsert(macro)
                phoneRemotePanel?.updateMacros(list)
                triggerFeedback(isLong = false)
            },
            onDeleteMacro = { id ->
                val list = macroRepository.delete(id)
                phoneRemotePanel?.updateMacros(list)
            }
        )
        phoneRemotePanel = panel
        panel.pauseGyroWhileTyping = settings.pauseGyroWhileTyping
        return panel
    }

    private fun changeModifierMode(latched: Boolean) {
        if (isWatch || settings.tapToLockModifiers == latched) return
        updateSettings(settings.copy(tapToLockModifiers = latched))
        triggerFeedback(isLong = false)
    }

    private fun showVolumeKeyPanel(anchor: View) {
        if (volumePanel != null || !activityResumed || !anchor.isAttachedToWindow) return
        val panel = VolumeKeyPanel(this, settings.volumeKeyMode, settings.hidDeviceType,
            if (isWatch) null else settings.tapToLockModifiers, ::changeModifierMode) { mode ->
            dismissVolumePanel()
            if (mode != null) {
                if (mode != settings.volumeKeyMode) {
                    updateSettings(settings.copy(volumeKeyMode = mode))
                    syncVolumeKeyLabel()
                }
                triggerFeedback(isLong = false)
            }
        }
        volumePanel = panel
        gyroController.stopTracking()
        panel.updateConnection(hidMouseManager?.readyReportType)
        panel.present(rootContainer)
    }

    private fun dismissVolumePanel() {
        val panel = volumePanel ?: return
        volumePanel = null
        panel.dismiss()
        resumeControls()
    }

    private fun handleStatusClick() {
        when (hidState) {
            HidConnectionState.PermissionRequired -> requestBluetoothPermissionsIfNeeded()
            is HidConnectionState.Connected -> switchTo(ScreenPage.BT_SCAN)
            HidConnectionState.BluetoothOff -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                    requestBluetoothPermissionsIfNeeded()
                    return
                }
                try {
                    startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
                } catch (_: SecurityException) {
                    requestBluetoothPermissionsIfNeeded()
                } catch (_: android.content.ActivityNotFoundException) {
                    runCatching { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
                        .onFailure { Toast.makeText(this, "请在系统设置中开启蓝牙", Toast.LENGTH_SHORT).show() }
                }
            }
            HidConnectionState.Unsupported -> startActiveTransport()
            HidConnectionState.WaitingForHost -> switchTo(ScreenPage.BT_SCAN)
            else -> {
                startActiveTransport()
                hidMouseManager?.refreshPairedHosts()
            }
        }
    }

    private fun dispatchMouseMove(dx: Int, dy: Int) {
        hidMouseManager?.sendMouseMove(dx, dy)
    }

    private fun dispatchLeftClick() {
        hidMouseManager?.clickLeft()
    }

    private fun dispatchRightClick() {
        hidMouseManager?.clickRight()
    }

    private fun dispatchRightHold(down: Boolean) {
        hidMouseManager?.setRightButton(down)
    }

    private fun dispatchMiddleClick() {
        hidMouseManager?.clickMiddle()
    }

    private fun dispatchLeftHold(down: Boolean) {
        hidMouseManager?.setLeftButton(down)
    }

    private fun dispatchScroll(wheel: Int) {
        hidMouseManager?.scroll(if (settings.reverseScroll) -wheel else wheel)
    }

    private fun releaseKeyboard() {
        heldKeyboardKeys.clear()
        hidMouseManager?.releaseShortcuts()
    }

    private fun applyGestures() {
        val fine = padPrefs.getBoolean("precision", false)
        val shortcuts = padPrefs.getBoolean("shortcuts", true)
        val combo = settings.hidDeviceType == HidDeviceType.COMBO_KB_MOUSE
        phoneRemotePanel?.applyGestureOptions(fine, shortcuts, combo)
        if (::touchpadCanvasView.isInitialized) {
            touchpadCanvasView.shortcutGesture = ::dispatchBrowserGesture
            touchpadCanvasView.precision = fine && combo && !isWatch
            touchpadCanvasView.shortcutsEnabled = shortcuts && combo && !isWatch
        }
    }

    private fun dispatchBrowserGesture(action: TrackpadGesture.Action) {
        if (settings.hidDeviceType != HidDeviceType.COMBO_KB_MOUSE || textJob != null ||
            heldKeyboardKeys.isNotEmpty()) return
        when (action) {
            TrackpadGesture.Action.BACK -> dispatchKeyTap(0x25, HidKeyMapper.MOD_ALT)
            TrackpadGesture.Action.FORWARD -> dispatchKeyTap(0x27, HidKeyMapper.MOD_ALT)
            TrackpadGesture.Action.ZOOM_IN -> dispatchKeyTap(0xBB, HidKeyMapper.MOD_CTRL)
            TrackpadGesture.Action.ZOOM_OUT -> dispatchKeyTap(0xBD, HidKeyMapper.MOD_CTRL)
            else -> return
        }
        triggerFeedback(isLong = false)
    }

    private fun dispatchKeyTap(vkCode: Int, modifierMask: Int) {
        if (textJob != null || !activityResumed) return
        hidMouseManager?.sendKeyTap(vkCode, modifierMask, heldKeyboardKeys)
    }

    private fun dispatchKeyState(vkCode: Int, down: Boolean) {
        if (textJob != null || !activityResumed) return
        val changed = if (down) heldKeyboardKeys.add(vkCode) else heldKeyboardKeys.remove(vkCode)
        if (changed) hidMouseManager?.sendHeldKeys(heldKeyboardKeys)
    }

    private fun dispatchGamepadState() {
        hidMouseManager?.sendGamepadReport(gamepadButtons, gamepadAxisX, gamepadAxisY)
    }

    private fun resetGamepadState() {
        if (gamepadButtons != 0 || gamepadAxisX != 0 || gamepadAxisY != 0) {
            gamepadButtons = 0
            gamepadAxisX = 0
            gamepadAxisY = 0
            if (settings.hidDeviceType == HidDeviceType.GAMEPAD) {
                dispatchGamepadState()
            }
        }
    }

    private fun dispatchAbsoluteTouch(down: Boolean, xNorm: Float, yNorm: Float) {
        hidMouseManager?.sendTouchscreenReport(down, xNorm, yNorm)
    }

    private fun dispatchText(text: String): Boolean {
        val plan = TextPlan.prepare(text)
        val error = when {
            textJob != null -> "上一段文字尚未发送完毕"
            plan.text.isEmpty() -> "请输入文字"
            plan.text.length > TextPlan.LIMIT -> "每次最多发送 2000 个字符"
            !plan.valid -> "第 " + (plan.invalidAt + 1) + " 个字符不支持，请使用英文、数字或半角符号"
            settings.hidDeviceType != HidDeviceType.COMBO_KB_MOUSE -> "请先切换为键鼠遥控"
            !isTextHostConnected() -> "请先连接电脑"
            heldKeyboardKeys.isNotEmpty() -> "请先松开键盘按键"
            else -> null
        }
        if (error != null) {
            Toast.makeText(this, error, Toast.LENGTH_LONG).show()
            return false
        }
        textJob = plan
        textSession++
        acceptedChars = 0
        // Do not mix text reports with a shortcut that is still restoring its keys.
        mainHandler.postDelayed(sendNextTextKey, 45L)
        return true
    }

    private fun isTextHostConnected(): Boolean = activityResumed &&
        hidState is HidConnectionState.Connected && settings.hidDeviceType == HidDeviceType.COMBO_KB_MOUSE

    private fun stopText(message: String? = null) {
        val plan = textJob ?: return
        textJob = null
        textSession++
        mainHandler.removeCallbacks(sendNextTextKey)
        mainHandler.removeCallbacks(textTimeout)
        hidMouseManager?.sendKeyboardReport(ByteArray(8))
        val displayed = phoneRemotePanel?.reportTextProgress(acceptedChars, plan.keys.size, message) ?: false
        if (!displayed && message != null && activityResumed) {
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        }
    }

    private fun dispatchNextTextKey() {
        val plan = textJob ?: return
        val manager = hidMouseManager
        if (manager == null || !isTextHostConnected()) {
            stopText("蓝牙连接已断开")
            return
        }
        if (manager.shortcutsBusy) {
            mainHandler.postDelayed(sendNextTextKey, 15L)
            return
        }
        val id = textSession
        val (vk, mod) = plan.keys[acceptedChars]
        mainHandler.postDelayed(textTimeout, 2300L)
        manager.sendTextReport(HidKeyMapper.buildKeyboardReport(vk, mod, true)) down@{ accepted ->
            if (textJob !== plan || id != textSession) return@down
            if (!accepted) {
                stopText("发送中断，请检查蓝牙连接")
                return@down
            }
            mainHandler.postDelayed(release@{
                if (textJob !== plan || id != textSession) return@release
                manager.sendTextReport(ByteArray(8)) up@{ released ->
                    if (textJob !== plan || id != textSession) return@up
                    mainHandler.removeCallbacks(textTimeout)
                    if (!released) {
                        stopText("按键释放失败，请核对电脑端最后一个字符")
                        return@up
                    }
                    acceptedChars++
                    if (acceptedChars == plan.keys.size) {
                        stopText()
                    } else {
                        phoneRemotePanel?.reportTextProgress(acceptedChars, plan.keys.size, null)
                        mainHandler.postDelayed(sendNextTextKey, 14L)
                    }
                }
            }, 25L)
        }
    }

    // ==================== 手表端一级界面：主页 ====================
    private fun buildWatchHomeView(): View {
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_ALWAYS
            if (settings.uiStyle != UiStyle.LIQUID_GLASS) background = UiTheme.createBackdropDrawable()
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            val edge = if (resources.configuration.isScreenRound) dp(16) else dp(8)
            setPadding(edge, dp(12), edge, dp(26))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        container.addView(TextView(this).apply {
            text = getString(R.string.app_name)
            setTextColor(COLOR_TEXT_PRIMARY)
            textSize = 15.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
        })
        container.addView(spacer(8))

        val statusPill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = pillDrawable(COLOR_SURFACE, dp(16))
            setPadding(dp(12), dp(6), dp(12), dp(6))
            setOnClickListener { handleStatusClick() }
        }
        statusDotView = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(8), dp(8)).apply { marginEnd = dp(6) }
            background = circleDrawable(COLOR_ACCENT_AMBER)
        }
        statusLabelView = TextView(this).apply {
            text = "初始化中..."
            setTextColor(COLOR_TEXT_SECONDARY)
            textSize = 11.5f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        statusPill.addView(statusDotView)
        statusPill.addView(statusLabelView)
        container.addView(statusPill)

        container.addView(spacer(6))
        modeQuickSwitchBtn = TextView(this).apply {
            setTextColor(COLOR_ACCENT_CYAN)
            textSize = 11f
            setPadding(dp(8), dp(3), dp(8), dp(3))
            setOnClickListener { switchTo(ScreenPage.BT_SCAN) }
        }
        container.addView(modeQuickSwitchBtn)

        if (!gyroController.hasGyroscope) {
            container.addView(spacer(6))
            container.addView(TextView(this).apply {
                text = "未检测到陀螺仪传感器"
                setTextColor(COLOR_ACCENT_AMBER)
                textSize = 11.5f
            })
        }

        container.addView(spacer(10))

        // 主入口 1：进入全屏触控板（依旧保持完整全屏！）
        container.addView(TextView(this).apply {
            text = "进入全屏触控板"
            maxLines = 1
            setAutoSizeTextTypeUniformWithConfiguration(10, 15, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
            setTextColor(Color.parseColor("#001E2B"))
            textSize = 14.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = pillDrawable(COLOR_ACCENT_CYAN, dp(24))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46))
            setOnClickListener { switchTo(ScreenPage.TOUCHPAD) }
        })
        container.addView(spacer(8))

        // 主入口 2：手表快捷遥控（PPT 翻页 / 音量 / 滚轮 / 媒体）
        container.addView(TextView(this).apply {
            text = "快捷遥控 (PPT / 音量)"
            maxLines = 1
            setAutoSizeTextTypeUniformWithConfiguration(9, 13, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
            setTextColor(COLOR_ACCENT_GREEN)
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = pillDrawable(COLOR_SURFACE_VARIANT, dp(22))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40))
            setOnClickListener { switchTo(ScreenPage.WATCH_REMOTE) }
        })
        container.addView(spacer(8))

        // 主入口 3：蓝牙设备选择（扫描 / 配对 / 连接）
        container.addView(TextView(this).apply {
            text = "选择蓝牙设备"
            setTextColor(COLOR_ACCENT_CYAN)
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = pillDrawable(COLOR_SURFACE, dp(20))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(38))
            setOnClickListener { switchTo(ScreenPage.BT_SCAN) }
        })
        container.addView(spacer(8))

        // 主入口 3.5：设备类型切换（键鼠遥控器 / 游戏手柄 / 触控板）
        watchDeviceTypeBtn = TextView(this).apply {
            text = "设备类型：${settings.hidDeviceType.shortLabel} ›"
            setTextColor(COLOR_TEXT_PRIMARY)
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = pillDrawable(COLOR_SURFACE, dp(20))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(38))
            setOnClickListener { switchTo(ScreenPage.DEVICE_TYPE) }
        }
        container.addView(watchDeviceTypeBtn)
        container.addView(spacer(8))

        // 主入口 4：设置
        container.addView(TextView(this).apply {
            text = "设置（灵敏度 / 防抖 / 连接）"
            maxLines = 1
            setAutoSizeTextTypeUniformWithConfiguration(9, 13, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
            setTextColor(COLOR_TEXT_PRIMARY)
            textSize = 12.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = pillDrawable(COLOR_SURFACE, dp(20))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40))
            setOnClickListener {
                syncSettingsToUi()
                switchTo(ScreenPage.SETTINGS)
            }
        })

        // 已配对蓝牙设备快速连接区
        pairedSectionLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
        }
        val headerRow = buildRow()
        headerRow.addView(TextView(this).apply {
            text = "已配对蓝牙设备"
            setTextColor(COLOR_TEXT_SECONDARY)
            textSize = 11f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        headerRow.addView(TextView(this).apply {
            text = "刷新"
            setTextColor(COLOR_ACCENT_CYAN)
            textSize = 11f
            setPadding(dp(6), dp(2), dp(2), dp(2))
            setOnClickListener { hidMouseManager?.refreshPairedHosts() }
        })
        pairedSectionLayout.addView(headerRow)
        pairedSectionLayout.addView(spacer(6))

        pairedListLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        pairedSectionLayout.addView(pairedListLayout)
        container.addView(pairedSectionLayout)

        scroll.addView(container)
        return scroll
    }

    // ==================== 手表端二级快捷遥控（PPT / 音量 / 滚轮） ====================
    private fun buildWatchRemoteView(): View {
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            if (settings.uiStyle != UiStyle.LIQUID_GLASS) background = UiTheme.createBackdropDrawable()
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            val edge = if (resources.configuration.isScreenRound) dp(14) else dp(10)
            setPadding(edge, dp(12), edge, dp(24))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        container.addView(TextView(this).apply {
            text = "‹ 返回主页"
            setTextColor(COLOR_ACCENT_CYAN)
            textSize = 13.5f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(10), dp(4), dp(10), dp(8))
            setOnClickListener { switchTo(ScreenPage.HOME) }
        })

        // PPT 翻页
        val r1 = buildRow()
        r1.addView(watchKeyBtn("◀ 上一页", COLOR_SURFACE_VARIANT, COLOR_TEXT_PRIMARY, 1f, dp(4)) {
            dispatchKeyTap(0x21, 0)
        })
        r1.addView(watchKeyBtn("下一页 ▶", COLOR_ACCENT_GREEN, Color.parseColor("#001E2B"), 1f, 0) {
            dispatchKeyTap(0x22, 0)
        })
        container.addView(r1)
        container.addView(spacer(8))

        // 音量与播放
        val r2 = buildRow()
        r2.addView(watchKeyBtn("音量 −", COLOR_SURFACE_VARIANT, COLOR_TEXT_PRIMARY, 1f, dp(4)) {
            dispatchKeyTap(0xAE, 0)
        })
        r2.addView(watchKeyBtn("⏯", COLOR_ACCENT_CYAN, Color.parseColor("#001E2B"), 0.8f, dp(4)) {
            dispatchKeyTap(0xB3, 0)
        })
        r2.addView(watchKeyBtn("音量 +", COLOR_SURFACE_VARIANT, COLOR_TEXT_PRIMARY, 1f, 0) {
            dispatchKeyTap(0xAF, 0)
        })
        container.addView(r2)
        container.addView(spacer(8))

        // 滚轮与快捷切曲
        val r3 = buildRow()
        r3.addView(watchKeyBtn("▲ 上滚", COLOR_SURFACE, COLOR_TEXT_PRIMARY, 1f, dp(4)) {
            dispatchScroll(settings.scrollSensitivity)
        })
        r3.addView(watchKeyBtn("▼ 下滚", COLOR_SURFACE, COLOR_TEXT_PRIMARY, 1f, 0) {
            dispatchScroll(-settings.scrollSensitivity)
        })
        container.addView(r3)
        container.addView(spacer(8))

        val r4 = buildRow()
        r4.addView(watchKeyBtn("F5 放映", COLOR_SURFACE, COLOR_ACCENT_CYAN, 1f, dp(4)) {
            dispatchKeyTap(0x74, 0)
        })
        r4.addView(watchKeyBtn("Esc 退出", COLOR_SURFACE, COLOR_ACCENT_AMBER, 1f, 0) {
            dispatchKeyTap(0x1B, 0)
        })
        container.addView(r4)
        container.addView(spacer(8))
        val track = buildRow()
        track.addView(watchKeyBtn("上一曲", COLOR_SURFACE, COLOR_TEXT_PRIMARY, 1f, dp(4)) {
            dispatchKeyTap(0xB1, 0)
        })
        track.addView(watchKeyBtn("下一曲", COLOR_SURFACE, COLOR_TEXT_PRIMARY, 1f, 0) {
            dispatchKeyTap(0xB0, 0)
        })
        container.addView(track)
        container.addView(PresentationTimerView(this, true, presentationClock, ::triggerDoubleFeedback),
            LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(8) })

        scroll.addView(container)
        return scroll
    }

    private fun watchKeyBtn(
        label: String,
        bg: Int,
        fg: Int,
        weight: Float,
        endMargin: Int,
        onClick: () -> Unit
    ): TextView = TextView(this).apply {
        text = label
        maxLines = 1
        setAutoSizeTextTypeUniformWithConfiguration(9, 13, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
        setTextColor(fg)
        textSize = 12.5f
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        background = pillDrawable(bg, dp(16))
        layoutParams = LinearLayout.LayoutParams(0, dp(42), weight).apply { marginEnd = endMargin }
        setOnClickListener {
            onClick()
            triggerFeedback(isLong = false)
        }
    }

    // ==================== 二级界面：完整 100% 全屏陀螺仪触控板（手表/手机通用） ====================
    private fun buildTouchpadView(): View {
        val frame = FrameLayout(this).apply {
            if (settings.uiStyle != UiStyle.LIQUID_GLASS) background = UiTheme.createBackdropDrawable()
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        touchpadCanvasView = TouchpadView(
            context = this,
            enableTouchMove = !isWatch,
            onTouchDownFreeze = { gyroController.freezeBriefly(85L) },
            onLeftClick = { isDoubleSecond ->
                dispatchLeftClick()
                if (isDoubleSecond) {
                    triggerDoubleFeedback()
                } else {
                    triggerFeedback(isLong = false)
                }
            },
            onDoubleTapCue = { triggerDoubleFeedback() },
            onRightClick = {
                dispatchRightClick()
                triggerFeedback(isLong = true)
            },
            onLeftHoldChanged = { down -> dispatchLeftHold(down) },
            onLongPressCue = { triggerFeedback(isLong = false) },
            onTouchMoveDelta = { dx, dy -> dispatchMouseMove(dx, dy) },
            onScrollDelta = if (isWatch) null else { wheel -> dispatchScroll(wheel) },
            onAbsoluteTouch = { down, xn, yn -> dispatchAbsoluteTouch(down, xn, yn) }
        ).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        frame.addView(touchpadCanvasView)

        val backPill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = pillDrawable(Color.argb(215, 20, 24, 31), dp(16))
            setPadding(dp(12), dp(6), dp(12), dp(6))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL
            ).apply {
                topMargin = if (isWatch) dp(8) else dp(44)
            }
            setOnClickListener { switchTo(ScreenPage.HOME) }
        }

        touchpadStatusDot = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(7), dp(7)).apply { marginEnd = dp(6) }
            background = circleDrawable(COLOR_ACCENT_AMBER)
        }
        backPill.addView(touchpadStatusDot)
        touchpadStatusLabel = TextView(this).apply {
            text = if (isWatch) "未连接 · ‹ 返回主页" else "未连接 · ‹ 退出全屏"
            setTextColor(COLOR_TEXT_SECONDARY)
            textSize = if (isWatch) 11f else 12.5f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        backPill.addView(touchpadStatusLabel)
        frame.addView(backPill)

        return frame
    }

    // ==================== 蓝牙设备选择与连接页面（仿照 base.apk BtScanActivity） ====================
    private fun buildBtScanView(): View {
        val hPad = if (isWatch) dp(8) else dp(16)
        val topPad = if (isWatch) dp(10) else dp(26)

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_ALWAYS
            if (settings.uiStyle != UiStyle.LIQUID_GLASS) background = UiTheme.createBackdropDrawable()
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(hPad, topPad, hPad, dp(28))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        // 顶栏：返回 + 标题 + 使用帮助
        val headerRow = buildRow().apply {
            (layoutParams as? ViewGroup.MarginLayoutParams)
        }
        headerRow.addView(TextView(this).apply {
            text = "‹ 返回  |  蓝牙设备连接"
            setTextColor(COLOR_ACCENT_CYAN)
            textSize = if (isWatch) 13.5f else 16f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(4), dp(4), dp(8), dp(8))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { switchTo(ScreenPage.HOME) }
        })
        headerRow.addView(TextView(this).apply {
            text = "使用帮助"
            setTextColor(COLOR_TEXT_SECONDARY)
            textSize = if (isWatch) 11f else 12.5f
            background = pillDrawable(COLOR_SURFACE_VARIANT, dp(12))
            setPadding(dp(10), dp(5), dp(10), dp(5))
            setOnClickListener { showBtHelpDialog() }
        })
        container.addView(headerRow)
        container.addView(spacer(8))

        // 当前已连电脑 / 连接状态大卡片
        val connCard = buildCard()
        val connRow = buildRow()
        btConnectedDot = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(10), dp(10)).apply { marginEnd = dp(8) }
            background = circleDrawable(COLOR_ACCENT_AMBER)
        }
        connRow.addView(btConnectedDot)

        val connTextCol = LinearLayout(this).apply {
            setOnClickListener {
                if (hidState !is HidConnectionState.Connected && hidState !is HidConnectionState.Connecting) {
                    handleStatusClick()
                }
            }
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(6)
            }
        }
        btScanStatusText = TextView(this).apply {
            text = "正在检测连接..."
            setTextColor(COLOR_TEXT_PRIMARY)
            textSize = if (isWatch) 12f else 14f
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        btScanSubStatusText = TextView(this).apply {
            text = "点击下方设备直连电脑"
            setTextColor(COLOR_TEXT_SECONDARY)
            textSize = if (isWatch) 10f else 12f
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        connTextCol.addView(btScanStatusText)
        connTextCol.addView(btScanSubStatusText)
        connRow.addView(connTextCol)

        btDisconnectBtn = TextView(this).apply {
            text = "断开"
            setTextColor(Color.parseColor("#FCA5A5"))
            textSize = if (isWatch) 11f else 12.5f
            typeface = Typeface.DEFAULT_BOLD
            background = pillDrawable(Color.parseColor("#451A21"), dp(12))
            setPadding(dp(10), dp(6), dp(10), dp(6))
            visibility = View.GONE
            setOnClickListener {
                hidMouseManager?.disconnect()
            }
        }
        connRow.addView(btDisconnectBtn)
        connCard.addView(connRow)

        // 设备类型快速切换行（仿照 base.apk 入口）
        connCard.addView(spacer(8))
        btDeviceTypeSummaryBtn = TextView(this).apply {
            text = "模拟设备类型：${settings.hidDeviceType.label}   [切换类型 ›]"
            setTextColor(COLOR_ACCENT_CYAN)
            textSize = if (isWatch) 11.5f else 13f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = pillDrawable(COLOR_SURFACE_VARIANT, dp(12))
            setPadding(dp(10), dp(8), dp(10), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setOnClickListener { switchTo(ScreenPage.DEVICE_TYPE) }
        }
        connCard.addView(btDeviceTypeSummaryBtn)
        container.addView(connCard)
        container.addView(spacer(10))

        // 操作栏：扫描附近设备 + 可被发现 + 系统蓝牙
        val actionRow = buildRow()
        btScanBtn = TextView(this).apply {
            text = "扫描附近设备"
            setTextColor(Color.parseColor("#001E2B"))
            textSize = if (isWatch) 11.5f else 13f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = pillDrawable(COLOR_ACCENT_CYAN, dp(16))
            layoutParams = LinearLayout.LayoutParams(0, dp(38), 1.3f).apply { marginEnd = dp(5) }
            setOnClickListener {
                when {
                    lastIsScanning -> hidMouseManager?.stopScan()
                    hidState == HidConnectionState.BluetoothOff -> handleStatusClick()
                    else -> requestBtScanPermission()
                }
            }
        }
        actionRow.addView(btScanBtn)

        actionRow.addView(TextView(this).apply {
            text = "可被发现"
            setTextColor(COLOR_TEXT_PRIMARY)
            textSize = if (isWatch) 11f else 12.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = pillDrawable(COLOR_SURFACE_VARIANT, dp(16))
            layoutParams = LinearLayout.LayoutParams(0, dp(38), 0.9f).apply { marginEnd = dp(5) }
            setOnClickListener { requestDiscoverable() }
        })

        actionRow.addView(TextView(this).apply {
            text = "系统蓝牙"
            setTextColor(COLOR_ACCENT_AMBER)
            textSize = if (isWatch) 11f else 12.5f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = pillDrawable(COLOR_SURFACE_VARIANT, dp(16))
            layoutParams = LinearLayout.LayoutParams(0, dp(38), 0.9f)
            setOnClickListener {
                runCatching { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
            }
        })
        container.addView(actionRow)
        container.addView(spacer(12))

        // 分区 1：历史记录（仿照 base.apk lishijilu）
        btHistoryHeader = TextView(this).apply {
            text = "历史记录（点击快速回连 · 长按删除）"
            setTextColor(COLOR_ACCENT_GREEN)
            textSize = if (isWatch) 10.5f else 12f
            typeface = Typeface.DEFAULT_BOLD
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(6) }
        }
        container.addView(btHistoryHeader)
        btHistoryListLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
        container.addView(btHistoryListLayout)

        // 分区 2：已配对（仿照 base.apk yipeidui）
        container.addView(TextView(this).apply {
            text = "已配对 · 点选电脑连接"
            setTextColor(COLOR_TEXT_SECONDARY)
            textSize = if (isWatch) 10.5f else 12f
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(6) }
        })
        btPairedListLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
        container.addView(btPairedListLayout)

        // 分区 3：未配对（附近扫描设备，仿照 base.apk weipeidui）
        container.addView(TextView(this).apply {
            text = "附近设备 · 点选后确认配对"
            setTextColor(COLOR_TEXT_SECONDARY)
            textSize = if (isWatch) 10.5f else 12f
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(6) }
        })
        btScannedListLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        container.addView(btScannedListLayout)

        scroll.addView(container)
        return scroll
    }

    // ==================== 设备类型切换页（直接照搬 base.apk DeviceTypeActivity） ====================
    private fun buildDeviceTypeView(): View {
        val hPad = if (isWatch) dp(8) else dp(18)
        val topPad = if (isWatch) dp(10) else dp(28)

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_ALWAYS
            if (settings.uiStyle != UiStyle.LIQUID_GLASS) background = UiTheme.createBackdropDrawable()
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(hPad, topPad, hPad, dp(28))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        container.addView(TextView(this).apply {
            text = "‹ 返回  |  切换类型"
            setTextColor(COLOR_ACCENT_CYAN)
            textSize = if (isWatch) 13.5f else 16f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(8), dp(4), dp(8), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setOnClickListener { switchTo(ScreenPage.HOME) }
        })

        deviceTypeCards.clear()
        deviceTypeBadges.clear()

        for (type in HidDeviceType.entries) {
            val card = buildCard().apply {
                (layoutParams as LinearLayout.LayoutParams).bottomMargin = dp(10)
                setOnClickListener { selectHidDeviceType(type) }
            }
            val top = buildRow()
            top.addView(TextView(this).apply {
                text = type.label
                setTextColor(COLOR_TEXT_PRIMARY)
                textSize = if (isWatch) 13.5f else 15.5f
                typeface = Typeface.DEFAULT_BOLD
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            val badge = TextView(this).apply {
                text = "当前使用"
                textSize = if (isWatch) 10.5f else 12f
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(8), dp(3), dp(8), dp(3))
            }
            deviceTypeBadges[type] = badge
            top.addView(badge)
            card.addView(top)

            card.addView(spacer(6))
            card.addView(TextView(this).apply {
                text = type.description
                setTextColor(COLOR_TEXT_SECONDARY)
                textSize = if (isWatch) 10.5f else 12.5f
            })

            deviceTypeCards[type] = card
            container.addView(card)
        }

        // base.apk qiehuantishi 说明卡片
        val warnCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = borderedRectDrawable(Color.parseColor("#2A1B0E"), COLOR_ACCENT_AMBER, dp(14))
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
        }
        warnCard.addView(TextView(this).apply {
            text = "切换后重新连接"
            setTextColor(COLOR_ACCENT_AMBER)
            textSize = if (isWatch) 12f else 13.5f
            typeface = Typeface.DEFAULT_BOLD
        })
        warnCard.addView(spacer(4))
        warnCard.addView(TextView(this).apply {
            text = "一次使用一种设备类型。如果接收设备仍显示旧类型，请在两端取消原来的蓝牙配对，再重新连接。"
            setTextColor(COLOR_TEXT_PRIMARY)
            textSize = if (isWatch) 10.5f else 12f
        })
        warnCard.addView(spacer(8))
        warnCard.addView(TextView(this).apply {
            text = "打开系统蓝牙设置"
            setTextColor(Color.parseColor("#001E2B"))
            textSize = if (isWatch) 11.5f else 13f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = pillDrawable(COLOR_ACCENT_AMBER, dp(12))
            setPadding(dp(10), dp(7), dp(10), dp(7))
            setOnClickListener {
                runCatching { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
            }
        })
        container.addView(warnCard)

        scroll.addView(container)
        return scroll
    }

    private fun selectHidDeviceType(chosen: HidDeviceType) {
        val changed = settings.hidDeviceType != chosen
        if (changed) {
            phoneRemotePanel?.releaseHeldControls()
            updateSettings(settings.copy(hidDeviceType = chosen))
            hidMouseManager?.switchDeviceType(chosen)
            syncDeviceTypeUi()
            updateConnectionUi()
            triggerFeedback(isLong = false)
            Toast.makeText(this, "已切换为「${chosen.label}」", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, "当前已是「${chosen.label}」", Toast.LENGTH_SHORT).show()
        }
    }

    private fun syncDeviceTypeUi() {
        val active = settings.hidDeviceType
        val isTouchMode = (active == HidDeviceType.TOUCHSCREEN)
        if (this::touchpadCanvasView.isInitialized) {
            touchpadCanvasView.absoluteTouchMode = isTouchMode
        }
        phoneRemotePanel?.setAbsoluteTouchMode(isTouchMode)
        applyGestures()

        for ((type, card) in deviceTypeCards) {
            val selected = (type == active)
            card.background = if (selected) {
                borderedRectDrawable(Color.parseColor("#112233"), COLOR_ACCENT_CYAN, dp(16))
            } else {
                pillDrawable(COLOR_SURFACE, dp(16))
            }
            val badge = deviceTypeBadges[type]
            if (badge != null) {
                if (selected) {
                    badge.text = "✓ 当前使用"
                    badge.setTextColor(Color.parseColor("#001E2B"))
                    badge.background = pillDrawable(COLOR_ACCENT_CYAN, dp(10))
                } else {
                    badge.text = "点击切换"
                    badge.setTextColor(COLOR_TEXT_SECONDARY)
                    badge.background = pillDrawable(COLOR_SURFACE_VARIANT, dp(10))
                }
            }
        }
        if (this::btDeviceTypeSummaryBtn.isInitialized) {
            btDeviceTypeSummaryBtn.text = "模拟设备类型：${active.label}   [切换类型 ›]"
        }
        settingsDeviceTypeBtn?.text = "模拟设备类型：${active.label}   [切换 ›]"
        watchDeviceTypeBtn?.text = "设备类型：${active.shortLabel} ›"
    }

    private fun showBtHelpDialog() {
        AlertDialog.Builder(this)
            .setTitle("使用帮助")
            .setMessage(
                "1、搜索不到电脑蓝牙？\n" +
                    "请先在电脑「设置 -> 蓝牙」打开蓝牙开关并保持可见，再点「扫描附近设备」或用「可被发现」让电脑主动搜索手机/手表。\n\n" +
                    "2、已配对但点击电脑无法连接？\n" +
                    "先唤醒电脑并关闭其他蓝牙遥控应用，再点设备重试。仅在切换设备类型后电脑仍显示旧类型时，才建议在两端取消配对后重配。\n\n" +
                    "3、蓝牙键鼠服务启动失败？\n" +
                    "请确认系统蓝牙已打开，点状态栏重试。若仍然失败，请检查手机或手表是否支持经典蓝牙 HID 设备模式。"
            )
            .setPositiveButton("我知道了", null)
            .show()
    }

    private fun showBtConnectFailedDialog(hostName: String, alreadyBonded: Boolean) {
        val hint = if (alreadyBonded) {
            "请确认电脑已唤醒、蓝牙已打开，并且没有其他遥控应用占用连接。"
        } else {
            "请让电脑保持可被发现，再次连接时在两台设备上确认配对。"
        }
        AlertDialog.Builder(this)
            .setTitle("未能连接「$hostName」")
            .setMessage(hint)
            .setPositiveButton("重试") { _, _ -> hidMouseManager?.retryFailedConnection() }
            .setNeutralButton("系统蓝牙") { _, _ ->
                runCatching { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun updateBtScanListUi(scanning: Boolean, devices: List<DiscoveredDevice>) {
        lastIsScanning = scanning
        lastScannedDevices = devices
        refreshBtScanSections()
    }

    private fun refreshBtScanSections() {
        if (!this::btScanBtn.isInitialized) return
        btScanBtn.text = when {
            lastIsScanning -> "停止扫描"
            hidState == HidConnectionState.BluetoothOff -> "打开蓝牙"
            hidState == HidConnectionState.PermissionRequired -> "授权并扫描"
            else -> "扫描附近设备"
        }

        val connectedAddr = hidMouseManager?.connectedDeviceAddress
        val isBtConnected = hidState is HidConnectionState.Connected
        val connectingAddr = hidMouseManager?.activeConnectingAddress
        val bondedList = hidMouseManager?.pairedHosts.orEmpty()
        val bondedMap = bondedList.associateBy { it.address.uppercase() }

        // 1. 历史记录（仅保留仍在系统已配对列表中的记录）
        val historyEntries = settingsRepository.loadBtHistory()
            .filter { bondedMap.containsKey(it.address.uppercase()) }
        val historyAddrSet = historyEntries.map { it.address.uppercase() }.toSet()

        if (historyEntries.isEmpty()) {
            btHistoryHeader.visibility = View.GONE
            btHistoryListLayout.visibility = View.GONE
        } else {
            btHistoryHeader.visibility = View.VISIBLE
            btHistoryListLayout.visibility = View.VISIBLE
            btHistoryListLayout.removeAllViews()
            for (entry in historyEntries) {
                val host = bondedMap[entry.address.uppercase()] ?: continue
                btHistoryListLayout.addView(
                    buildBtDeviceRowCard(
                        name = host.name,
                        address = host.address,
                        majorClass = if (host.majorClass != 0) host.majorClass else entry.majorClass,
                        isConnected = isBtConnected && host.address.equals(connectedAddr, ignoreCase = true),
                        isConnecting = !isBtConnected && host.address.equals(connectingAddr, ignoreCase = true),
                        subtitleTag = "最近连接",
                        onClick = {
                            if (isBtConnected && host.address.equals(connectedAddr, ignoreCase = true)) {
                                hidMouseManager?.disconnect()
                            } else {
                                hidMouseManager?.connectToHost(host)
                            }
                        },
                        onLongClick = {
                            settingsRepository.removeBtHistory(host.address)
                            refreshBtScanSections()
                            true
                        }
                    )
                )
            }
        }

        // 2. 已配对（排除已在历史记录中的设备）
        btPairedListLayout.removeAllViews()
        val remainingPaired = bondedList.filterNot { historyAddrSet.contains(it.address.uppercase()) }
        if (remainingPaired.isEmpty() && historyEntries.isEmpty()) {
            btPairedListLayout.addView(TextView(this).apply {
                text = when (hidState) {
                    HidConnectionState.PermissionRequired -> "授权后即可查看已配对的电脑。"
                    HidConnectionState.BluetoothOff -> "打开蓝牙后会自动刷新设备列表。"
                    else -> "首次连接时，在电脑上打开蓝牙设置，再点上方扫描按钮。也可以点「可被发现」，从电脑发起配对。"
                }
                setTextColor(COLOR_TEXT_SECONDARY)
                textSize = if (isWatch) 11f else 12.5f
                setPadding(dp(8), dp(4), dp(8), dp(4))
            })
        } else if (remainingPaired.isEmpty()) {
            btPairedListLayout.addView(TextView(this).apply {
                text = "所有已配对设备均在上方「历史记录」中"
                setTextColor(COLOR_TEXT_SECONDARY)
                textSize = if (isWatch) 10.5f else 12f
                setPadding(dp(8), dp(2), dp(8), dp(4))
            })
        } else {
            for (host in remainingPaired) {
                btPairedListLayout.addView(
                    buildBtDeviceRowCard(
                        name = host.name,
                        address = host.address,
                        majorClass = host.majorClass,
                        isConnected = isBtConnected && host.address.equals(connectedAddr, ignoreCase = true),
                        isConnecting = !isBtConnected && host.address.equals(connectingAddr, ignoreCase = true),
                        subtitleTag = "已配对",
                        onClick = {
                            if (isBtConnected && host.address.equals(connectedAddr, ignoreCase = true)) {
                                hidMouseManager?.disconnect()
                            } else {
                                hidMouseManager?.connectToHost(host)
                            }
                        }
                    )
                )
            }
        }

        // 3. 未配对（附近扫描到的未配对设备）
        btScannedListLayout.removeAllViews()
        val unbondedScanned = lastScannedDevices.filterNot { d ->
            d.bonded || bondedMap.containsKey(d.address.uppercase())
        }
        if (unbondedScanned.isEmpty()) {
            btScannedListLayout.addView(TextView(this).apply {
                text = if (lastIsScanning) "正在搜索周围电脑和蓝牙设备..." else "暂无未配对设备，点击上方「扫描附近设备」搜索"
                setTextColor(COLOR_TEXT_SECONDARY)
                textSize = if (isWatch) 11f else 12.5f
                setPadding(dp(8), dp(6), dp(8), dp(6))
            })
        } else {
            for (d in unbondedScanned) {
                btScannedListLayout.addView(
                    buildBtDeviceRowCard(
                        name = d.name,
                        address = d.address,
                        majorClass = d.majorClass,
                        isConnected = false,
                        isConnecting = d.address.equals(connectingAddr, ignoreCase = true),
                        subtitleTag = "${d.rssi}dBm · 未配对",
                        actionOverride = "配对并连接",
                        onClick = {
                            hidMouseManager?.pairAndConnect(d.device)
                        }
                    )
                )
            }
        }
    }

    private fun buildBtDeviceRowCard(
        name: String,
        address: String,
        majorClass: Int,
        isConnected: Boolean,
        isConnecting: Boolean,
        subtitleTag: String,
        actionOverride: String? = null,
        onClick: () -> Unit,
        onLongClick: (() -> Boolean)? = null
    ): LinearLayout {
        val cardBg = when {
            isConnected -> borderedRectDrawable(Color.parseColor("#0D2822"), COLOR_ACCENT_GREEN, dp(16))
            isConnecting -> borderedRectDrawable(Color.parseColor("#2A1D0D"), COLOR_ACCENT_AMBER, dp(16))
            else -> pillDrawable(COLOR_SURFACE, dp(16))
        }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = cardBg
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(6) }
            val busy = hidState is HidConnectionState.Connecting
            isEnabled = !busy || isConnecting
            alpha = if (isEnabled) 1f else 0.55f
            setOnClickListener {
                if (isConnecting) hidMouseManager?.disconnect() else onClick()
            }
            if (onLongClick != null) {
                setOnLongClickListener { onLongClick() }
            }
        }

        val top = buildRow()
        val (typeIcon, typeText) = deviceTypeTag(majorClass)
        top.addView(TextView(this).apply {
            text = "$typeIcon $name"
            setTextColor(COLOR_TEXT_PRIMARY)
            textSize = if (isWatch) 12.5f else 14f
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(6)
            }
        })

        val (statusLabel, statusColor) = when {
            isConnected -> "已连接 · 点此断开" to COLOR_ACCENT_GREEN
            isConnecting -> "点此取消" to COLOR_ACCENT_AMBER
            actionOverride != null -> actionOverride to COLOR_ACCENT_CYAN
            else -> "点击连接" to COLOR_ACCENT_CYAN
        }
        top.addView(TextView(this).apply {
            text = statusLabel
            setTextColor(statusColor)
            textSize = if (isWatch) 10.5f else 12f
            typeface = Typeface.DEFAULT_BOLD
        })
        card.addView(top)

        card.addView(TextView(this).apply {
            text = "$typeText · $subtitleTag · $address"
            setTextColor(COLOR_TEXT_SECONDARY)
            textSize = if (isWatch) 10f else 11.5f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        return card
    }

    private fun deviceTypeTag(majorClass: Int): Pair<String, String> = when (majorClass) {
        BluetoothClass.Device.Major.COMPUTER -> "[电脑]" to "电脑主机"
        BluetoothClass.Device.Major.PHONE -> "[手机]" to "手机/平板"
        BluetoothClass.Device.Major.AUDIO_VIDEO -> "[影音]" to "电视/音箱"
        BluetoothClass.Device.Major.PERIPHERAL -> "[外设]" to "蓝牙外设"
        else -> "[蓝牙]" to "蓝牙设备"
    }


    // ==================== 设置界面（五大分类折叠卡片） ====================
    private var returnToSettingsMenu: (() -> Unit)? = null

    private fun frostedBackdrop() = View(this).apply {
        background = object : android.graphics.drawable.Drawable() {
            private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            override fun draw(c: android.graphics.Canvas) {
                val w = bounds.width().toFloat()
                val h = bounds.height().toFloat()
                if (w < 1 || h < 1) return
                fun glow(x: Float, y: Float, radius: Float, tint: Int) {
                    paint.shader = android.graphics.RadialGradient(x*w, y*h, w*radius, tint, tint and 0xffffff, android.graphics.Shader.TileMode.CLAMP)
                    c.drawCircle(x*w, y*h, w*radius, paint)
                }
                glow(0.1f, 0.18f, 0.66f, 0x86506d91.toInt())
                glow(0.96f, 0.46f, 0.64f, 0x70615b85)
                glow(0.32f, 0.94f, 0.69f, 0x66437377)
            }
            override fun setAlpha(alpha: Int) { paint.alpha = alpha }
            override fun setColorFilter(filter: android.graphics.ColorFilter?) { paint.colorFilter = filter }
            override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
        }
        if (Build.VERSION.SDK_INT >= 31) {
            val radius = dp(22).toFloat()
            setRenderEffect(android.graphics.RenderEffect.createBlurEffect(radius, radius, android.graphics.Shader.TileMode.CLAMP))
        }
    }

    private fun buildSettingsView(expandStyleSection: Boolean = false): View {
        returnToSettingsMenu = null
        val hPad = if (isWatch) dp(8) else dp(16)
        val topPad = if (isWatch) dp(10) else dp(32)

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_ALWAYS
            if (settings.uiStyle != UiStyle.LIQUID_GLASS) background = UiTheme.createBackdropDrawable()
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(hPad, topPad, hPad, dp(28))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        // 顶部返回 + 标题栏
        val headerBar = buildRow().apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(if (isWatch) 34 else 40)
            ).apply { bottomMargin = dp(10) }
        }
        headerBar.addView(TextView(this).apply {
            text = "‹ 返回"
            setTextColor(COLOR_ACCENT_CYAN)
            textSize = if (isWatch) 12.5f else 14f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = pillDrawable(COLOR_SURFACE_VARIANT, dp(12))
            setPadding(dp(12), dp(5), dp(12), dp(5))
            setOnClickListener { returnToSettingsMenu?.invoke() ?: switchTo(ScreenPage.HOME) }
        })
        val settingsTitle = TextView(this).apply {
            text = "设置"
            setTextColor(COLOR_TEXT_PRIMARY)
            textSize = if (isWatch) 14f else 20f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        headerBar.addView(settingsTitle)
        headerBar.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(if (isWatch) 44 else 58), 1)
        })
        container.addView(headerBar)
        val categoryMenu = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        container.addView(categoryMenu, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        var activeDetail: View? = null
        fun openCategory(title: String, detail: View) {
            categoryMenu.showWithTransition(false)
            activeDetail = detail
            detail.showWithTransition(true, animateEntrance = true, horizontalDp = 18f)
            settingsTitle.text = title
            scroll.scrollTo(0, 0)
            returnToSettingsMenu = {
                activeDetail?.showWithTransition(false)
                activeDetail = null
                settingsTitle.text = "设置"
                categoryMenu.showWithTransition(true, animateEntrance = true, horizontalDp = -18f)
                scroll.scrollTo(0, 0)
                returnToSettingsMenu = null
            }
        }

        fun hairline(): View = View(this).apply {
            setBackgroundColor(UiTheme.hairlineColor())
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply {
                topMargin = dp(10)
                bottomMargin = dp(10)
            }
        }

        var group: LinearLayout? = null
        var section = 0
        fun addCategorySection(
            icon: String,
            title: String,
            subtitle: String,
            accentColor: Int,
            defaultExpanded: Boolean = false,
            buildContent: (LinearLayout) -> Unit
        ) {
            if (section in listOf(0, 2, 5)) {
                if (!isWatch) categoryMenu.addView(TextView(this).apply {
                    text = when (section) { 0 -> "外观与连接"; 2 -> "操控体验"; else -> "应用" }
                    textSize = 13f
                    setTextColor(COLOR_TEXT_SECONDARY)
                    setPadding(dp(6), dp(16), 0, dp(8))
                }) else categoryMenu.addView(spacer(6))
                group = buildCard().apply {
                    background = UiTheme.pillDrawable(UiTheme.cardFillColor(), dp(20).toFloat())
                    setPadding(dp(3), dp(3), dp(3), dp(3))
                }
                categoryMenu.addView(group)
            } else {
                group!!.addView(View(this).apply { setBackgroundColor(UiTheme.hairlineColor()) },
                    LinearLayout.LayoutParams(-1, 1).apply { marginStart = dp(if (isWatch) 42 else 64); marginEnd = dp(14) })
            }
            section++
            val header = buildRow().apply {
                val pad = dp(if (isWatch) 6 else 13)
                setPadding(pad, pad, pad, pad)
                minimumHeight = dp(if (isWatch) 48 else 74)
                background = UiTheme.pressablePillDrawable(Color.TRANSPARENT, dp(17).toFloat())
            }
            val side = dp(if (isWatch) 28 else 40)
            header.addView(SettingsGlyph(this, icon, accentColor).apply {
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor((accentColor and 0xffffff) or 0x20000000)
                    cornerRadius = dp(12).toFloat()
                }
            }, LinearLayout.LayoutParams(side, side).apply { marginEnd = dp(if (isWatch) 7 else 13) })

            val titleCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            titleCol.addView(TextView(this).apply {
                text = title
                setTextColor(COLOR_TEXT_PRIMARY)
                textSize = if (isWatch) 13f else 16f
                typeface = Typeface.DEFAULT_BOLD
            })
            titleCol.addView(TextView(this).apply {
                text = subtitle
                setPadding(0, dp(3), 0, 0)
                setTextColor(COLOR_TEXT_SECONDARY)
                textSize = if (isWatch) 10f else 12.5f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            header.addView(titleCol)

            val chevron = TextView(this).apply {
                text = "›"
                setTextColor(COLOR_TEXT_SECONDARY)
                textSize = if (isWatch) 17f else 23f
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(8), 0, dp(4), 0)
            }
            header.addView(chevron)
            group!!.addView(header)

            val detail = buildCard().apply {
                visibility = View.GONE
                if (!isWatch) setPadding(dp(17), dp(16), dp(17), dp(16))
                buildContent(this)
            }
            detail.styleSettingsControls()
            container.addView(detail)
            header.setOnClickListener { openCategory(title, detail) }
            if (defaultExpanded) openCategory(title, detail)
        }

        // 0. 界面风格与外观
        uiStyleCards.clear()
        uiStyleBadges.clear()
        addCategorySection(
            icon = "3 7 12 2 21 7 12 12 3 7;3 12 12 17 21 12;3 17 12 22 21 17",
            title = "界面风格",
            subtitle = "当前：${settings.uiStyle.label}",
            accentColor = COLOR_ACCENT_CYAN,
            defaultExpanded = expandStyleSection
        ) { sec ->
            UiStyle.entries.forEachIndexed { idx, style ->
                val swatchColor = when (style) {
                    UiStyle.LIQUID_GLASS -> Color.parseColor("#3B82F6")
                    UiStyle.CLASSIC_DARK -> Color.parseColor("#475569")
                    UiStyle.NEON_CYBER -> Color.parseColor("#00F0FF")
                }
                val itemCard = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(12), dp(11), dp(12), dp(11))
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply {
                        if (idx > 0) topMargin = dp(6)
                    }
                    setOnClickListener { applyUiStyle(style) }
                }

                val swatch = View(this).apply {
                    background = circleDrawable(swatchColor)
                    layoutParams = LinearLayout.LayoutParams(dp(14), dp(14)).apply {
                        marginEnd = dp(10)
                    }
                }
                itemCard.addView(swatch)

                itemCard.addView(TextView(this).apply {
                    text = style.label
                    setTextColor(COLOR_TEXT_PRIMARY)
                    textSize = if (isWatch) 13f else 14.5f
                    typeface = Typeface.DEFAULT_BOLD
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })

                val badge = TextView(this).apply {
                    textSize = if (isWatch) 10.5f else 11.5f
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    setPadding(dp(8), dp(3), dp(8), dp(3))
                }
                itemCard.addView(badge)

                uiStyleCards[style] = itemCard
                uiStyleBadges[style] = badge
                sec.addView(itemCard)
            }
            syncUiStyleCards()
        }

        // 1. 蓝牙与连接
        addCategorySection(
            icon = "5 6 18 17 12 22 12 2 18 7 5 18",
            title = "蓝牙与连接",
            subtitle = "连接电脑与管理设备",
            accentColor = COLOR_ACCENT_CYAN
        ) { sec ->
            if (!isWatch) {
                sec.addView(spacer(8))
                sec.addView(TextView(this).apply {
                    text = "选择 / 扫描蓝牙设备"
                    setTextColor(Color.parseColor("#001E2B"))
                    textSize = 13.5f
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    background = pillDrawable(COLOR_ACCENT_CYAN, dp(14))
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(38))
                    setOnClickListener { switchTo(ScreenPage.BT_SCAN) }
                })
                sec.addView(spacer(6))
                sec.addView(TextView(this).apply {
                    text = "开启蓝牙可发现（供电脑配对）"
                    setTextColor(COLOR_ACCENT_CYAN)
                    textSize = 13f
                    gravity = Gravity.CENTER
                    background = pillDrawable(COLOR_SURFACE_VARIANT, dp(14))
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(36))
                    setOnClickListener { requestDiscoverable() }
                })
            }
            sec.addView(spacer(6))
            settingsDeviceTypeBtn = TextView(this).apply {
                text = "模拟设备类型：${settings.hidDeviceType.label}   [切换 ›]"
                setTextColor(COLOR_ACCENT_CYAN)
                textSize = if (isWatch) 12f else 13f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                background = pillDrawable(COLOR_SURFACE_VARIANT, dp(14))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(if (isWatch) 34 else 38))
                setOnClickListener { switchTo(ScreenPage.DEVICE_TYPE) }
            }.also { sec.addView(it) }
        }

        // 2. 灵敏度与手感
        addCategorySection(
            icon = "3 6 8 6;12 6 21 6;8 4 12 4 12 8 8 8 8 4;3 17 13 17;17 17 21 17;13 15 17 15 17 19 13 19 13 15",
            title = "灵敏度与手感",
            subtitle = "体感、触控与滚轮方向",
            accentColor = COLOR_ACCENT_GREEN
        ) { sec ->
            // 空鼠灵敏度
            val sensHeader = buildRow()
            sensHeader.addView(TextView(this).apply {
                text = "陀螺仪灵敏度"
                setTextColor(COLOR_TEXT_PRIMARY)
                textSize = if (isWatch) 13f else 14.5f
                typeface = Typeface.DEFAULT_BOLD
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            sensitivityValueText = TextView(this).apply {
                setTextColor(COLOR_ACCENT_CYAN)
                textSize = if (isWatch) 13f else 14.5f
                typeface = Typeface.DEFAULT_BOLD
            }
            sensHeader.addView(sensitivityValueText)
            sec.addView(sensHeader)

            sensitivitySeekBar = SeekBar(this).apply {
                max = 49
                setPadding(dp(4), dp(8), dp(4), dp(8))
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                        if (!fromUser) return
                        val v = ((2 + progress * 2) / 10f)
                            .coerceIn(TouchpadSettings.MIN_SENSITIVITY, TouchpadSettings.MAX_SENSITIVITY)
                        updateSettings(settings.copy(sensitivity = v))
                        sensitivityValueText.text = String.format("%.1fx", v)
                    }
                    override fun onStartTrackingTouch(sb: SeekBar?) = Unit
                    override fun onStopTrackingTouch(sb: SeekBar?) = Unit
                })
            }
            sec.addView(sensitivitySeekBar)

            val sensStepRow = buildRow()
            sensStepRow.addView(miniStepBtn("−") {
                val step = if (settings.sensitivity > 2.0f) 0.4f else 0.2f
                val next = (settings.sensitivity - step)
                    .coerceIn(TouchpadSettings.MIN_SENSITIVITY, TouchpadSettings.MAX_SENSITIVITY)
                updateSettings(settings.copy(sensitivity = (next * 10f).roundToInt() / 10f))
                syncSettingsToUi()
            })
            sensStepRow.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
            sensStepRow.addView(miniStepBtn("+") {
                val step = if (settings.sensitivity >= 2.0f) 0.4f else 0.2f
                val next = (settings.sensitivity + step)
                    .coerceIn(TouchpadSettings.MIN_SENSITIVITY, TouchpadSettings.MAX_SENSITIVITY)
                updateSettings(settings.copy(sensitivity = (next * 10f).roundToInt() / 10f))
                syncSettingsToUi()
            })
            sec.addView(sensStepRow)

            sec.addView(hairline())

            // 防抖降噪
            val shakeHeader = buildRow()
            shakeHeader.addView(TextView(this).apply {
                text = "防抖降噪"
                setTextColor(COLOR_TEXT_PRIMARY)
                textSize = if (isWatch) 13f else 14.5f
                typeface = Typeface.DEFAULT_BOLD
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            antiShakeValueText = TextView(this).apply {
                setTextColor(COLOR_ACCENT_GREEN)
                textSize = if (isWatch) 12.5f else 14f
                typeface = Typeface.DEFAULT_BOLD
            }
            shakeHeader.addView(antiShakeValueText)
            sec.addView(shakeHeader)

            sec.addView(TextView(this).apply {
                text = "重力投影 + 软死区 + One-Euro 自适应滤波"
                setTextColor(COLOR_TEXT_SECONDARY)
                textSize = if (isWatch) 10.5f else 12f
            })

            antiShakeSeekBar = SeekBar(this).apply {
                max = 20
                setPadding(dp(4), dp(8), dp(4), dp(4))
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                        if (!fromUser) return
                        val v = progress / 20f
                        updateSettings(settings.copy(antiShakeStrength = v))
                        updateAntiShakeLabel(v)
                    }
                    override fun onStartTrackingTouch(sb: SeekBar?) = Unit
                    override fun onStopTrackingTouch(sb: SeekBar?) = Unit
                })
            }
            sec.addView(antiShakeSeekBar)

            sec.addView(hairline())

            if (!isWatch) {
                val touchHeader = buildRow()
                touchHeader.addView(TextView(this).apply {
                    text = "触屏滑动灵敏度"
                    setTextColor(COLOR_TEXT_PRIMARY)
                    textSize = 14.5f
                    typeface = Typeface.DEFAULT_BOLD
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                touchSensValueText = TextView(this).apply {
                    setTextColor(COLOR_ACCENT_CYAN)
                    textSize = 14.5f
                    typeface = Typeface.DEFAULT_BOLD
                }.also { touchHeader.addView(it) }
                sec.addView(touchHeader)

                touchSensSeekBar = SeekBar(this).apply {
                    max = 95
                    setPadding(dp(4), dp(6), dp(4), dp(10))
                    setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                            if (!fromUser) return
                            val v = (5 + progress) / 10f
                            updateSettings(settings.copy(touchSensitivity = v))
                            touchSensValueText?.text = String.format("%.1fx", v)
                        }
                        override fun onStartTrackingTouch(sb: SeekBar?) = Unit
                        override fun onStopTrackingTouch(sb: SeekBar?) = Unit
                    })
                }.also { sec.addView(it) }
                sec.addView(TextView(this).apply {
                    text = "触控手势与精细模式  ›"
                    textSize = 13f
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    setTextColor(COLOR_ACCENT_CYAN)
                    background = pillDrawable(COLOR_SURFACE_VARIANT, dp(14))
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(38)).apply {
                        bottomMargin = dp(8)
                    }
                    setOnClickListener { phoneRemotePanel?.openGestureCard() }
                })
            }

            // 滚轮灵敏度
            val scrollHeader = buildRow()
            scrollHeader.addView(TextView(this).apply {
                text = "滚轮灵敏度"
                setTextColor(COLOR_TEXT_PRIMARY)
                textSize = if (isWatch) 13f else 14.5f
                typeface = Typeface.DEFAULT_BOLD
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            scrollSensValueText = TextView(this).apply {
                setTextColor(COLOR_ACCENT_GREEN)
                textSize = if (isWatch) 13f else 14.5f
                typeface = Typeface.DEFAULT_BOLD
            }
            scrollHeader.addView(scrollSensValueText)
            sec.addView(scrollHeader)

            scrollSensSeekBar = SeekBar(this).apply {
                max = TouchpadSettings.MAX_SCROLL_SENS - 1
                setPadding(dp(4), dp(6), dp(4), dp(2))
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                        if (!fromUser) return
                        val v = (1 + progress).coerceIn(TouchpadSettings.MIN_SCROLL_SENS, TouchpadSettings.MAX_SCROLL_SENS)
                        updateSettings(settings.copy(scrollSensitivity = v))
                        scrollSensValueText.text = "${v}档"
                    }
                    override fun onStartTrackingTouch(sb: SeekBar?) = Unit
                    override fun onStopTrackingTouch(sb: SeekBar?) = Unit
                })
            }
            sec.addView(scrollSensSeekBar)
            val direction = buildRow()
            direction.addView(TextView(this).apply {
                text = "反转滚轮方向"
                textSize = if (isWatch) 12f else 15f
                setTextColor(COLOR_TEXT_PRIMARY)
            }, LinearLayout.LayoutParams(0, -2, 1f))
            reverseScrollSwitch = Switch(this).apply {
                contentDescription = "反转滚轮方向"
                setOnCheckedChangeListener { _, checked ->
                    if (settings.reverseScroll != checked) updateSettings(settings.copy(reverseScroll = checked))
                }
            }
            direction.addView(reverseScrollSwitch)
            sec.addView(direction)
        }

        // 3. 陀螺仪与轴向
        addCategorySection(
            icon = "3 12 12 3 21 12 12 21 3 12;9 15 11 11 15 9 13 13 9 15",
            title = "陀螺仪与轴向",
            subtitle = "校准与方向反转",
            accentColor = Color.parseColor("#A78BFA")
        ) { sec ->
            calibrateButton = TextView(this).apply {
                text = "陀螺仪静止校准"
                setTextColor(COLOR_TEXT_PRIMARY)
                textSize = if (isWatch) 12.5f else 14f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                background = pillDrawable(COLOR_SURFACE_VARIANT, dp(16))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    if (isWatch) dp(38) else dp(44)
                )
                setOnClickListener {
                    if (!isCalibrating && gyroController.hasGyroscope) {
                        isCalibrating = true
                        isEnabled = false
                        text = "请保持静止 0%"
                        gyroController.startCalibration()
                    }
                }
            }
            sec.addView(calibrateButton)
            sec.addView(spacer(10))

            val rowX = buildRow()
            rowX.addView(TextView(this).apply {
                text = "反转左右 (X轴)"
                setTextColor(COLOR_TEXT_PRIMARY)
                textSize = if (isWatch) 12.5f else 14f
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            invertXSwitch = Switch(this).apply {
                setOnCheckedChangeListener { _, checked ->
                    if (settings.invertX != checked) {
                        updateSettings(settings.copy(invertX = checked))
                    }
                }
            }
            rowX.addView(invertXSwitch)
            sec.addView(rowX)
            sec.addView(spacer(6))

            val rowY = buildRow()
            rowY.addView(TextView(this).apply {
                text = "反转上下 (Y轴)"
                setTextColor(COLOR_TEXT_PRIMARY)
                textSize = if (isWatch) 12.5f else 14f
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            invertYSwitch = Switch(this).apply {
                setOnCheckedChangeListener { _, checked ->
                    if (settings.invertY != checked) {
                        updateSettings(settings.copy(invertY = checked))
                    }
                }
            }
            rowY.addView(invertYSwitch)
            sec.addView(rowY)
        }

        // 4. 交互与反馈
        addCategorySection(
            icon = "3 10 7 10 10 3 14 21 17 12 21 12",
            title = "交互与反馈",
            subtitle = if (isWatch) "振动、提示音与音量键" else "振动、提示音、音量键与修饰键",
            accentColor = COLOR_ACCENT_AMBER
        ) { sec ->
            val vibRow = buildRow()
            vibRow.addView(TextView(this).apply {
                text = "按键震动强度"
                setTextColor(COLOR_TEXT_PRIMARY)
                textSize = if (isWatch) 12.5f else 14f
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            vibrationBtn = TextView(this).apply {
                setTextColor(COLOR_ACCENT_CYAN)
                textSize = if (isWatch) 12.5f else 13.5f
                typeface = Typeface.DEFAULT_BOLD
                background = pillDrawable(COLOR_SURFACE_VARIANT, dp(12))
                setPadding(dp(12), dp(5), dp(12), dp(5))
                setOnClickListener {
                    val levels = VibrationLevel.entries
                    val next = levels[(settings.vibrationLevel.ordinal + 1) % levels.size]
                    updateSettings(settings.copy(vibrationLevel = next))
                    syncSettingsToUi()
                    triggerFeedback(isLong = false)
                }
            }
            vibRow.addView(vibrationBtn)
            sec.addView(vibRow)
            sec.addView(spacer(8))

            val soundRow = buildRow()
            soundRow.addView(TextView(this).apply {
                text = "按键提示音"
                setTextColor(COLOR_TEXT_PRIMARY)
                textSize = if (isWatch) 12.5f else 14f
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            keySoundSwitch = Switch(this).apply {
                setOnCheckedChangeListener { _, checked ->
                    if (settings.keySoundEnabled != checked) {
                        updateSettings(settings.copy(keySoundEnabled = checked))
                        if (checked) playClickTone()
                    }
                }
            }
            soundRow.addView(keySoundSwitch)
            sec.addView(soundRow)
            sec.addView(spacer(8))

            if (!isWatch) {
                val typingRow = buildRow()
                typingRow.addView(TextView(this).apply {
                    text = "输入文字时暂停体感"
                    setTextColor(COLOR_TEXT_PRIMARY)
                    textSize = 14f
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                typingRow.addView(Switch(this).apply {
                    isChecked = settings.pauseGyroWhileTyping
                    setOnCheckedChangeListener { _, checked ->
                        updateSettings(settings.copy(pauseGyroWhileTyping = checked))
                    }
                })
                sec.addView(typingRow)
                sec.addView(spacer(8))
            }

            val volRow = buildRow()
            volRow.addView(TextView(this).apply {
                text = "实体音量键功能"
                setTextColor(COLOR_TEXT_PRIMARY)
                textSize = if (isWatch) 12.5f else 14f
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            volumeKeyModeBtn = TextView(this).apply {
                setTextColor(COLOR_ACCENT_GREEN)
                textSize = if (isWatch) 11.5f else 13f
                typeface = Typeface.DEFAULT_BOLD
                background = pillDrawable(COLOR_SURFACE_VARIANT, dp(12))
                setPadding(dp(10), dp(5), dp(10), dp(5))
                setOnClickListener { showVolumeKeyPanel(it) }
            }
            volRow.addView(volumeKeyModeBtn)
            sec.addView(volRow)
            if (!isWatch) {
                sec.addView(spacer(12))
                modifierModeRow = ModifierModeRow(this, settings.tapToLockModifiers, ::changeModifierMode)
                    .also { sec.addView(it) }
            }
        }

        // 5. 关于与帮助
        addCategorySection(
            icon = "4 5 20 5 20 17 12 17 7 21 7 17 4 17 4 5;9 9 15 9;9 13 12 13",
            title = "关于与帮助",
            subtitle = "检查更新 · 新手引导 · 重置",
            accentColor = COLOR_ACCENT_CYAN
        ) { sec ->
            sec.addView(TextView(this).apply {
                text = "当前版本 v${BuildConfig.VERSION_NAME} · 免费无广告"
                setTextColor(COLOR_TEXT_SECONDARY)
                textSize = if (isWatch) 11f else 12f
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8) }
            })

            val updateRow = buildRow().apply {
                background = pillDrawable(COLOR_SURFACE_VARIANT, dp(12))
                setPadding(dp(10), dp(8), dp(10), dp(8))
                setOnClickListener {
                    val url = getString(R.string.update_url)
                    if (url.isBlank()) {
                        Toast.makeText(this@MainActivity, "更新地址尚未配置", Toast.LENGTH_SHORT).show()
                    } else {
                        runCatching { startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))) }
                            .onFailure { Toast.makeText(this@MainActivity, "无法打开更新页面", Toast.LENGTH_SHORT).show() }
                    }
                }
            }
            updateRow.addView(TextView(this).apply {
                text = "检查更新"
                setTextColor(COLOR_TEXT_PRIMARY)
                textSize = if (isWatch) 11.5f else 13f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            updateRow.addView(TextView(this).apply {
                text = "›"
                setTextColor(COLOR_ACCENT_CYAN)
                textSize = if (isWatch) 11f else 12f
                typeface = Typeface.DEFAULT_BOLD
                setPadding(dp(8), 0, 0, 0)
            })
            sec.addView(updateRow)
            sec.addView(spacer(8))

            sec.addView(TextView(this).apply {
                text = "查看新手引导"
                setTextColor(COLOR_ACCENT_CYAN)
                textSize = if (isWatch) 12f else 13.5f
                typeface = Typeface.DEFAULT_BOLD
                gravity = Gravity.CENTER
                background = pillDrawable(COLOR_SURFACE_VARIANT, dp(14))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    if (isWatch) dp(36) else dp(40)
                ).apply { bottomMargin = dp(8) }
                setOnClickListener {
                    switchTo(ScreenPage.HOME)
                    showOnboardingGuide()
                }
            })

            sec.addView(TextView(this).apply {
                text = "恢复默认设置"
                setTextColor(COLOR_TEXT_SECONDARY)
                textSize = if (isWatch) 12f else 13.5f
                gravity = Gravity.CENTER
                background = pillDrawable(COLOR_SURFACE_VARIANT, dp(14))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    if (isWatch) dp(36) else dp(40)
                )
                setOnClickListener {
                    val oldStyle = settings.uiStyle
                    val defaults = TouchpadSettings()
                    padPrefs.edit().remove("precision").remove("shortcuts").apply()
                    updateSettings(defaults)
                    applyGestures()
                    hidMouseManager?.switchDeviceType(defaults.hidDeviceType)
                    syncDeviceTypeUi()
                    updateConnectionUi()
                    calibrateButton.text = "陀螺仪静止校准"
                    if (oldStyle != defaults.uiStyle) {
                        applyUiStyle(defaults.uiStyle, showToast = false)
                    } else {
                        syncSettingsToUi()
                    }
                    Toast.makeText(this@MainActivity, "已恢复默认设置", Toast.LENGTH_SHORT).show()
                }
            })
        }

        scroll.addView(container)
        return scroll
    }

    private fun setGuideAccessibility(visible: Boolean) {
        for (i in 0 until rootContainer.childCount) {
            val page = rootContainer.getChildAt(i)
            if (page !== onboardingOverlay) {
                page.importantForAccessibility = if (visible) View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                    else View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
            }
        }
    }

    private fun showOnboardingGuide() {
        setGuideAccessibility(true)
        gyroController.stopTracking()
        phoneRemotePanel?.releaseHeldControls()
        val existing = onboardingOverlay
        if (existing != null) {
            existing.syncSettings(settings)
            existing.resetToFirstStep()
            existing.updateConnection(hidState)
            existing.showWithTransition(true, animateEntrance = true)
            existing.bringToFront()
            return
        }
        val overlay = OnboardingOverlayView(
            context = this,
            isWatch = isWatch,
            initialSettings = settings,
            onSettingsUpdated = { updated ->
                updateSettings(updated)
                syncSettingsToUi()
            },
            onFinish = { openBtPicker ->
                resumeGuideAfterPicker = openBtPicker
                if (!openBtPicker) settingsRepository.setOnboardingCompleted(true)
                onboardingOverlay?.visibility = View.GONE
                setGuideAccessibility(false)
                if (openBtPicker) {
                    switchTo(ScreenPage.BT_SCAN)
                    when (hidState) {
                        HidConnectionState.BluetoothOff, HidConnectionState.PermissionRequired -> handleStatusClick()
                        else -> startActiveTransport(allowPermissionPrompt = true)
                    }
                } else resumeControls()
            }
        )
        onboardingOverlay = overlay
        overlay.updateConnection(hidState)
        rootContainer.addView(overlay)
        overlay.bringToFront()
        overlay.animatePanelIn()
    }

    private fun resumeControls() {
        if (activityResumed && shouldTrackGyro()) gyroController.startTracking()
    }

    private fun syncVolumeKeyLabel() {
        val volumeMode = settings.volumeKeyMode
        volumeKeyModeBtn.text = if (isWatch || volumeMode == VolumeKeyMode.MOUSE_BUTTONS) {
            volumeMode.shortLabel
        } else volumeMode.label
        volumeKeyModeBtn.contentDescription = "音量键功能：${volumeMode.label}"
    }

    private fun syncSettingsToUi() {
        sensitivityValueText.text = String.format("%.1fx", settings.sensitivity)
        sensitivitySeekBar.progress = (((settings.sensitivity * 10f).roundToInt() - 2) / 2).coerceIn(0, 49)

        updateAntiShakeLabel(settings.antiShakeStrength)
        antiShakeSeekBar.progress = (settings.antiShakeStrength * 20f).roundToInt().coerceIn(0, 20)

        touchSensValueText?.text = String.format("%.1fx", settings.touchSensitivity)
        touchSensSeekBar?.progress = ((settings.touchSensitivity * 10f).roundToInt() - 5).coerceIn(0, 95)

        reverseScrollSwitch.isChecked = settings.reverseScroll
        scrollSensValueText.text = "${settings.scrollSensitivity}档"
        scrollSensSeekBar.progress = (settings.scrollSensitivity - 1).coerceIn(0, TouchpadSettings.MAX_SCROLL_SENS - 1)

        vibrationBtn.text = settings.vibrationLevel.label
        keySoundSwitch.isChecked = settings.keySoundEnabled
        syncVolumeKeyLabel()
        modifierModeRow?.sync(settings.tapToLockModifiers)
        phoneRemotePanel?.setModifierMode(settings.tapToLockModifiers)

        invertXSwitch.isChecked = settings.invertX
        invertYSwitch.isChecked = settings.invertY

        applyTouchAndScrollToViews()
        phoneRemotePanel?.updateVolumeKeyHint(settings.volumeKeyMode)
    }

    private fun applyTouchAndScrollToViews() {
        touchpadCanvasView.touchSensitivity = settings.touchSensitivity
        touchpadCanvasView.scrollSensitivity = settings.scrollSensitivity
        phoneRemotePanel?.applyTouchSettings(settings.touchSensitivity, settings.scrollSensitivity)
    }

    private fun updateAntiShakeLabel(strength: Float) {
        val pct = (strength * 100f).roundToInt()
        val level = when {
            pct < 30 -> "低"
            pct < 70 -> "中"
            else -> "高"
        }
        antiShakeValueText.text = "$pct% ($level)"
    }

    private fun updateConnectionUi() {
        val typeLabel = settings.hidDeviceType.label
        val typeShort = settings.hidDeviceType.shortLabel
        val fullscreenExit = if (isWatch) "‹ 返回主页" else "‹ 退出全屏"

        modeQuickSwitchBtn.text = "经典 HID · ${typeShort} ›"
        val state = hidState
        onboardingOverlay?.updateConnection(state)
        volumePanel?.updateConnection(hidMouseManager?.readyReportType)
        val (color, label, subLabel) = when (state) {
            is HidConnectionState.Connected -> Triple(
                COLOR_ACCENT_GREEN,
                "蓝牙已连: ${state.hostName}",
                "经典蓝牙 HID (${hidMouseManager?.connectedDeviceAddress.orEmpty()}) · $typeLabel"
            )
            is HidConnectionState.Connecting -> Triple(
                COLOR_ACCENT_AMBER,
                if (state.pairing) "正在配对 ${state.hostName}…" else "正在连接 ${state.hostName}…",
                if (state.pairing) "在两台设备上确认配对" else "正在等待电脑响应 · $typeLabel"
            )
            is HidConnectionState.WaitingForHost -> Triple(
                COLOR_ACCENT_CYAN,
                "未连接电脑 · 点击选择设备",
                "经典蓝牙 HID 已就绪 · 当前类型：$typeLabel"
            )
            is HidConnectionState.PermissionRequired -> Triple(
                COLOR_ACCENT_AMBER,
                "点击授予蓝牙权限",
                "经典蓝牙 HID 需要蓝牙权限"
            )
            is HidConnectionState.BluetoothOff -> Triple(
                Color.parseColor("#EF4444"),
                "点击开启蓝牙",
                "开启蓝牙后可直连已配对电脑"
            )
            is HidConnectionState.Initializing -> Triple(
                COLOR_TEXT_SECONDARY,
                "正在初始化经典 HID...",
                "正在注册描述符：$typeLabel"
            )
            HidConnectionState.Stopped -> Triple(
                COLOR_TEXT_SECONDARY,
                "蓝牙服务已停止 · 点击启动",
                "经典蓝牙 HID · $typeLabel"
            )
            is HidConnectionState.Unsupported -> Triple(
                Color.parseColor("#EF4444"),
                "经典 HID 启动失败 · 点击重试",
                "确认系统支持经典蓝牙 HID，并关闭其他蓝牙遥控应用"
            )
        }
        val isOk = state is HidConnectionState.Connected
        val pillTitle = when (state) {
            is HidConnectionState.Connected -> "${state.hostName}  |  $fullscreenExit"
            is HidConnectionState.Connecting -> "连接 ${state.hostName}...  |  $fullscreenExit"
            else -> "未连电脑  |  $fullscreenExit"
        }
        statusDotView.background = circleDrawable(color)
        statusLabelView.text = label
        phoneRemotePanel?.updateStatus(color, label, subLabel, typeShort)
        if (this::btConnectedDot.isInitialized) {
            btConnectedDot.background = circleDrawable(color)
            btScanStatusText.text = label
            btScanSubStatusText.text = subLabel
            val busy = state is HidConnectionState.Connecting
            btDisconnectBtn.visibility = if (isOk || busy) View.VISIBLE else View.GONE
            btDisconnectBtn.text = if (busy) "取消" else "断开"
            btScanBtn.isEnabled = !busy
            btScanBtn.alpha = if (busy) 0.5f else 1f
        }
        touchpadStatusDot.background = circleDrawable(if (isOk) COLOR_ACCENT_GREEN else COLOR_ACCENT_AMBER)
        touchpadStatusLabel.text = pillTitle
        pairedSectionLayout.visibility =
            if (hidMouseManager?.pairedHosts.orEmpty().isNotEmpty() && state !is HidConnectionState.Unsupported) {
                View.VISIBLE
            } else {
                View.GONE
            }
        if (currentPage == ScreenPage.BT_SCAN) {
            refreshBtScanSections()
        }
    }

    private fun updatePairedHostsUi(hosts: List<PairedHost>) {
        if (currentPage == ScreenPage.BT_SCAN || this::btPairedListLayout.isInitialized) {
            refreshBtScanSections()
        }

        pairedListLayout.removeAllViews()
        if (hosts.isEmpty()) {
            pairedSectionLayout.visibility = View.GONE
            return
        }
        pairedSectionLayout.visibility = View.VISIBLE
        for (host in hosts) {
            val (tagIcon, _) = deviceTypeTag(host.majorClass)
            val isConnected = hidState is HidConnectionState.Connected &&
                host.address.equals(hidMouseManager?.connectedDeviceAddress, ignoreCase = true)
            val item = TextView(this).apply {
                text = if (isConnected) "$tagIcon ${host.name} (已连)" else "$tagIcon ${host.name}"
                setTextColor(if (isConnected) COLOR_ACCENT_GREEN else COLOR_TEXT_PRIMARY)
                textSize = if (isWatch) 12.5f else 14.5f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                background = pillDrawable(COLOR_SURFACE, dp(14))
                setPadding(dp(12), dp(if (isWatch) 9 else 13), dp(12), dp(if (isWatch) 9 else 13))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(6) }
                setOnClickListener {
                    if (isConnected) hidMouseManager?.disconnect() else hidMouseManager?.connectToHost(host)
                }
            }
            pairedListLayout.addView(item)
        }
    }

    private fun updateSettings(updated: TouchpadSettings) {
        if (settings.tapToLockModifiers != updated.tapToLockModifiers) {
            phoneRemotePanel?.setModifierMode(updated.tapToLockModifiers)
            modifierModeRow?.sync(updated.tapToLockModifiers)
        }
        if (settings.volumeKeyMode != updated.volumeKeyMode) {
            hidMouseManager?.cancelVolumeMouse()
            volumeWarning?.cancel()
            nextVolumeWarningAt = 0L
        }
        settings = updated
        phoneRemotePanel?.pauseGyroWhileTyping = updated.pauseGyroWhileTyping
        gyroController.settings = updated
        settingsRepository.save(updated)
        applyTouchAndScrollToViews()
        phoneRemotePanel?.updateVolumeKeyHint(updated.volumeKeyMode)
    }

    @SuppressLint("MissingPermission")
    private fun requestDiscoverable() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            checkSelfPermission(Manifest.permission.BLUETOOTH_ADVERTISE) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_ADVERTISE), REQ_BT_DISCOVERABLE)
            return
        }
        runCatching {
            startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE)
                .putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 120))
        }
    }

    private fun requestBtScanPermission() {
        val required = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
        } else {
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        val missing = required.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) {
            requestPermissions(missing.toTypedArray(), REQ_BT_SCAN_PERMISSION)
        } else {
            beginBtScan()
        }
    }

    private fun beginBtScan() {
        val manager = hidMouseManager
        if (manager == null || manager.currentState == HidConnectionState.Stopped) {
            scanAfterBinding = true
            startActiveTransport()
        } else if (!manager.startScan()) {
            Toast.makeText(this, "无法开始扫描，请检查系统蓝牙和权限", Toast.LENGTH_SHORT).show()
        }
    }

    private fun requestBluetoothPermissionsIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !BluetoothHidMouseManager.canConnect(this)) {
            requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), REQ_BT_PERMISSIONS)
        } else {
            startActiveTransport()
        }
    }

    private fun enableFullScreen() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val attrs = window.attributes
            if (attrs.layoutInDisplayCutoutMode != WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES) {
                attrs.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                window.attributes = attrs
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false)
            window.insetsController?.let { controller ->
                controller.hide(WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars())
                controller.systemBarsBehavior =
                    WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                    or View.SYSTEM_UI_FLAG_FULLSCREEN
                    or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                )
        }
    }

    private fun triggerFeedback(isLong: Boolean) {
        vibrateClick(isLong)
        if (settings.keySoundEnabled) {
            playClickTone()
        }
    }

    private fun triggerDoubleFeedback() {
        vibrateDoubleClick()
        if (settings.keySoundEnabled) {
            playClickTone()
            mainHandler.postDelayed({ playClickTone() }, 45L)
        }
    }

    private fun playClickTone() {
        runCatching {
            toneGenerator?.startTone(ToneGenerator.TONE_PROP_BEEP, 16)
        }
    }

    private fun vibrateClick(isLong: Boolean) {
        val level = settings.vibrationLevel
        if (level == VibrationLevel.OFF) return

        val vibrator = getSystemVibrator() ?: return
        val ms = if (isLong) level.longMs else level.shortMs
        val effect = VibrationEffect.createOneShot(ms, level.amp)
        vibrator.vibrate(effect)
    }

    private fun vibrateDoubleClick() {
        val level = settings.vibrationLevel
        if (level == VibrationLevel.OFF) return

        val vibrator = getSystemVibrator() ?: return
        val timings = longArrayOf(0L, level.shortMs, 32L, level.shortMs)
        val amps = intArrayOf(0, level.amp, 0, level.amp)
        val effect = VibrationEffect.createWaveform(timings, amps, -1)
        vibrator.vibrate(effect)
    }

    private fun getSystemVibrator(): Vibrator? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = getSystemService(VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(VIBRATOR_SERVICE) as? Vibrator
        }
    }

    private fun buildCard(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = pillDrawable(COLOR_SURFACE, dp(16))
        setPadding(dp(12), dp(10), dp(12), dp(10))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    private fun buildRow(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    private fun miniStepBtn(label: String, onClick: () -> Unit): TextView = TextView(this).apply {
        text = label
        setTextColor(COLOR_TEXT_PRIMARY)
        textSize = 16f
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        background = pillDrawable(COLOR_SURFACE_VARIANT, dp(15))
        layoutParams = LinearLayout.LayoutParams(dp(40), dp(32))
        setOnClickListener { onClick() }
    }

    private fun spacer(heightDp: Int): View = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(1, dp(heightDp))
    }

    private fun syncUiStyleCards() {
        val selected = settings.uiStyle
        for (style in UiStyle.entries) {
            val card = uiStyleCards[style] ?: continue
            val badge = uiStyleBadges[style] ?: continue
            val active = style == selected
            card.background = if (active) {
                if (UiTheme.isGlassActive) {
                    UiTheme.segmentedActiveDrawable(dp(14).toFloat())
                } else {
                    borderedRectDrawable(
                        Color.argb(46, 56, 189, 248),
                        COLOR_ACCENT_CYAN,
                        dp(14)
                    )
                }
            } else {
                pillDrawable(COLOR_SURFACE_VARIANT, dp(14))
            }
            badge.text = if (active) "使用中" else "切换"
            badge.setTextColor(if (active) UiTheme.onAccentText() else COLOR_TEXT_SECONDARY)
            badge.background = pillDrawable(
                if (active) UiTheme.accentPrimary() else COLOR_SURFACE,
                dp(10)
            )
        }
    }

    private fun applyUiStyle(style: UiStyle, showToast: Boolean = true) {
        if (settings.uiStyle == style && UiTheme.currentStyle == style) {
            syncUiStyleCards()
            return
        }
        UiTheme.currentStyle = style
        updateSettings(settings.copy(uiStyle = style))

        val targetPage = currentPage
        phoneRemotePanel?.releaseHeldControls()
        onboardingOverlay = null
        deviceTypeCards.clear()
        deviceTypeBadges.clear()
        uiStyleCards.clear()
        uiStyleBadges.clear()

        rootContainer.background = UiTheme.createBackdropDrawable()
        rootContainer.removeAllViews()

        homePageView = if (isWatch) buildWatchHomeView() else buildPhoneRemoteView()
        touchpadPageView = buildTouchpadView()
        watchRemotePageView = if (isWatch) buildWatchRemoteView() else View(this)
        btScanPageView = buildBtScanView()
        deviceTypePageView = buildDeviceTypeView()
        settingsPageView = buildSettingsView(expandStyleSection = targetPage == ScreenPage.SETTINGS)

        if (settings.uiStyle == UiStyle.LIQUID_GLASS) {
            rootContainer.addView(frostedBackdrop(), FrameLayout.LayoutParams(-1, -1))
        }
        rootContainer.addView(homePageView)
        rootContainer.addView(touchpadPageView)
        if (isWatch) {
            rootContainer.addView(watchRemotePageView)
        }
        rootContainer.addView(btScanPageView)
        rootContainer.addView(deviceTypePageView)
        rootContainer.addView(settingsPageView)

        phoneRemotePanel?.updateMacros(macroRepository.loadAll())
        syncDeviceTypeUi()
        syncSettingsToUi()
        updateConnectionUi()
        updatePairedHostsUi(hidMouseManager?.pairedHosts.orEmpty())
        updateBtScanListUi(lastIsScanning, lastScannedDevices)
        switchTo(targetPage)

        if (showToast) {
            Toast.makeText(this, "已切换为「${style.label}」风格", Toast.LENGTH_SHORT).show()
        }
        triggerFeedback(isLong = false)
    }

    private fun pillDrawable(color: Int, radiusPx: Int): Drawable =
        UiTheme.pillDrawable(color, radiusPx.toFloat())

    private fun borderedRectDrawable(bgColor: Int, strokeColor: Int, radiusPx: Int): Drawable =
        UiTheme.pillDrawable(bgColor, radiusPx.toFloat(), strokeColor, dp(1).toFloat())

    private fun circleDrawable(color: Int): Drawable =
        UiTheme.circleDrawable(color)

    companion object {
        private const val REQ_BT_PERMISSIONS = 1001
        private const val REQ_BT_SCAN_PERMISSION = 1002
        private const val REQ_BT_DISCOVERABLE = 1003
        private val COLOR_BG = Color.BLACK
        private val COLOR_SURFACE = Color.parseColor("#14181F")
        private val COLOR_SURFACE_VARIANT = Color.parseColor("#1E2430")
        private val COLOR_ACCENT_CYAN = Color.parseColor("#38BDF8")
        private val COLOR_ACCENT_AMBER = Color.parseColor("#F59E0B")
        private val COLOR_ACCENT_GREEN = Color.parseColor("#34D399")
        private val COLOR_TEXT_PRIMARY = Color.parseColor("#F8FAFC")
        private val COLOR_TEXT_SECONDARY = Color.parseColor("#94A3B8")
    }
}
