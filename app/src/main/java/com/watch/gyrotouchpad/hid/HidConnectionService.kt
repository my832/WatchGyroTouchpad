package com.watch.gyrotouchpad.hid

import android.Manifest
import android.content.pm.PackageManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Binder
import android.os.Build
import com.watch.gyrotouchpad.MainActivity
import com.watch.gyrotouchpad.R
import com.watch.gyrotouchpad.model.SettingsRepository

class HidConnectionService : Service() {
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }
    private lateinit var manager: BluetoothHidMouseManager
    private val binder = LocalBinder()
    private var foreground = false

    inner class LocalBinder : Binder() {
        internal val controller: BluetoothHidMouseManager
            get() = manager
    }

    override fun onCreate() {
        super.onCreate()
        val repository = SettingsRepository(this)
        manager = BluetoothHidMouseManager(
            context = this,
            initialDeviceType = repository.load().hidDeviceType,
            lastHostAddress = repository.lastBtAddress,
            onStateChanged = ::refreshNotification,
            onHostConnected = { address, name, majorClass ->
                repository.recordBtHistory(address, name, majorClass)
                repository.lastBtAddress = address
            }
        )
    }

    private fun refreshNotification(state: HidConnectionState) {
        if (!foreground) return
        // The foreground connection does not require optional notification updates.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        try {
            notifications.notify(NOTIFICATION_ID, notification(state))
        } catch (_: SecurityException) {
            // The permission can be revoked between checking and posting.
        }
    }

    override fun onBind(intent: Intent): Binder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP || !BluetoothHidMouseManager.canConnect(this)) {
            stopConnectionService()
            return START_NOT_STICKY
        }
        if (!foreground) {
            notifications.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "蓝牙键鼠连接", NotificationManager.IMPORTANCE_LOW)
            )
            val notice = notification(HidConnectionState.Initializing)
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(NOTIFICATION_ID, notice, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
                } else {
                    startForeground(NOTIFICATION_ID, notice)
                }
            } catch (_: RuntimeException) {
                stopConnectionService()
                return START_NOT_STICKY
            }
            foreground = true
        }
        manager.start()
        return START_NOT_STICKY
    }

    private fun stopConnectionService() {
        foreground = false
        manager.stop()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        foreground = false
        manager.release()
        super.onDestroy()
    }

    private fun notification(state: HidConnectionState): Notification {
        val text = when (state) {
            is HidConnectionState.Connected -> "已连接 ${state.hostName}"
            is HidConnectionState.Connecting ->
                if (state.pairing) "正在与 ${state.hostName} 配对" else "正在连接 ${state.hostName}"
            HidConnectionState.BluetoothOff -> "等待系统蓝牙开启"
            HidConnectionState.PermissionRequired -> "需要蓝牙连接权限"
            HidConnectionState.Unsupported -> "经典 HID 注册失败"
            HidConnectionState.WaitingForHost -> "等待连接蓝牙设备"
            HidConnectionState.Initializing, HidConnectionState.Stopped -> "正在启动经典 HID"
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, HidConnectionService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_bluetooth_status)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setContentIntent(open)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .addAction(Notification.Action.Builder(null, "停止蓝牙连接", stop).build())
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "classic_hid_connection"
        private const val NOTIFICATION_ID = 1001
        private const val ACTION_STOP = "com.watch.gyrotouchpad.hid.STOP"
    }
}
