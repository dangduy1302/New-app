package com.example.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothSocket
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.bluetooth.BatteryState
import com.example.bluetooth.SonyDeviceCatalog
import com.example.bluetooth.SonyDeviceInfo
import com.example.bluetooth.SonyFormFactor
import com.example.bluetooth.SonyProtocol
import com.example.data.BudsStateRepository
import com.example.data.PopupSettings
import com.example.data.SettingsRepository
import com.example.overlay.HeyMelodyOverlayManager
import com.example.overlay.LockScreenPopupActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

@SuppressLint("MissingPermission")
class BudsMonitorService : Service() {

    companion object {
        const val ACTION_SHOW_PREVIEW = "com.example.sonybuds.ACTION_SHOW_PREVIEW"
        const val ACTION_REFRESH_BATTERY = "com.example.sonybuds.ACTION_REFRESH_BATTERY"
        const val ACTION_STOP_SERVICE = "com.example.sonybuds.ACTION_STOP_SERVICE"
        const val ACTION_WAKE_DEVICE_CONNECTED = "com.example.sonybuds.ACTION_WAKE_DEVICE_CONNECTED"

        private const val ACTION_BT_BATTERY_LEVEL_CHANGED =
            "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED"
        private const val EXTRA_BT_BATTERY_LEVEL =
            "android.bluetooth.device.extra.BATTERY_LEVEL"

        private const val FAST_CACHE_PREFS = SettingsRepository.FAST_CACHE_PREFS
        private const val CHANNEL_ID = "sony_buds_monitor_v2"
        private const val POPUP_CHANNEL_ID = "sony_buds_lockscreen_popup"
        private const val NOTIFICATION_ID = 1001
        private const val POPUP_NOTIFICATION_ID = 1002
        private const val RESTART_REQUEST_CODE = 1003

        private const val POPUP_DEBOUNCE_MS = 4_000L
        private const val DISCONNECT_DEBOUNCE_MS = 450L
        private const val CONNECT_WAKELOCK_MS = 10_000L
        private const val POPUP_BATTERY_WAIT_MS = 420L
        private const val INIT_ACK_WAIT_MS = 150L
        private const val ACK_WAIT_TIMEOUT_MS = 120L
        private const val SOCKET_CONNECT_TIMEOUT_MS = 2_800L
        private const val POLL_INTERVAL_MS = 25_000L
        private const val RFCOMM_RECONNECT_DELAY_MS = 1_500L
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var settingsRepository: SettingsRepository
    private lateinit var overlayManager: HeyMelodyOverlayManager

    @Volatile
    private var activeSocket: BluetoothSocket? = null

    @Volatile
    private var sessionCounter = 0

    @Volatile
    private var connectingAddress: String? = null

    @Volatile
    private var latestSettings = PopupSettings()

    @Volatile
    private var settingsLoaded = false

    @Volatile
    private var lastPopupAddress: String? = null

    @Volatile
    private var lastPopupElapsedMs: Long = 0L

    @Volatile
    private var lastOsBatteryLevel: Int = -1

    @Volatile
    private var lastOsBatteryAddress: String? = null

    @Volatile
    private var currentBattery = BatteryState()

    @Volatile
    private var activeDeviceInfo: SonyDeviceInfo? = null

    @Volatile
    private var popupShownInCurrentSession = false

    @Volatile
    private var nextSeq = 1

    private val cachedUuidByAddress = ConcurrentHashMap<String, UUID>()
    private val cachedSchemeByAddress = ConcurrentHashMap<String, String>()
    private val cachedSonyInfoByAddress = ConcurrentHashMap<String, SonyDeviceInfo>()

    private val commandMutex = Mutex()
    private var ackChannel = Channel<Int>(Channel.CONFLATED)

    private var connectionJob: Job? = null
    private var pollingJob: Job? = null
    private var popupDelayJob: Job? = null
    private var disconnectConfirmJob: Job? = null
    private var reconnectJob: Job? = null
    private var connectWakeLock: PowerManager.WakeLock? = null
    private var bluetoothReceiverRegistered = false
    private var startedForeground = false
    private var explicitlyStopped = false

    private val bluetoothReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                BluetoothDevice.ACTION_ACL_CONNECTED -> {
                    val device = extractDevice(intent) ?: return
                    disconnectConfirmJob?.cancel()
                    handleDeviceConnectedFast(device)
                }
                BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED,
                BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED -> {
                    val profileState = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)
                    val device = extractDevice(intent) ?: return
                    if (profileState == BluetoothProfile.STATE_CONNECTING ||
                        profileState == BluetoothProfile.STATE_CONNECTED
                    ) {
                        disconnectConfirmJob?.cancel()
                        handleDeviceConnectedFast(device)
                    } else if (profileState == BluetoothProfile.STATE_DISCONNECTED) {
                        val activeAddr = connectingAddress ?: BudsStateRepository.state.value.connectedDeviceAddress
                        if (activeAddr != null && activeAddr == device.address) {
                            scheduleDisconnectConfirm(device, "Tai nghe Sony đã ngắt kết nối")
                        }
                    }
                }
                ACTION_BT_BATTERY_LEVEL_CHANGED -> {
                    val device = extractDevice(intent) ?: return
                    val level = intent.getIntExtra(EXTRA_BT_BATTERY_LEVEL, -1)
                    if (level in 0..100) {
                        handleOsBatteryFallback(device, level, forceApplyForTws = false)
                    }
                }
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                    val device = extractDevice(intent) ?: return
                    val activeAddr = connectingAddress ?: BudsStateRepository.state.value.connectedDeviceAddress
                    val matchesActive = activeAddr != null && activeAddr == device.address
                    val noActiveSession = activeAddr == null
                    if (matchesActive || (noActiveSession && identifySonyHeadphone(device) != null)) {
                        scheduleDisconnectConfirm(device, "Tai nghe Sony đã ngắt kết nối")
                    }
                }
                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                    if (state == BluetoothAdapter.STATE_OFF || state == BluetoothAdapter.STATE_TURNING_OFF) {
                        disconnectConfirmJob?.cancel()
                        reconnectJob?.cancel()
                        sessionCounter++
                        closeConnection("Bluetooth đã tắt")
                    }
                }
                Intent.ACTION_SCREEN_ON,
                Intent.ACTION_USER_PRESENT -> {
                    // Refresh silent RFCOMM link after Doze/screen-off without spawning duplicate popups
                    if (activeSocket?.isConnected != true && connectionJob?.isActive != true) {
                        checkAlreadyConnectedDevice(silentReconnect = true)
                    } else {
                        val socket = activeSocket
                        val addr = connectingAddress
                        if (socket != null && socket.isConnected && addr != null) {
                            serviceScope.launch {
                                requestBatteryTargeted(socket, addr, activeDeviceInfo?.formFactor)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun scheduleDisconnectConfirm(device: BluetoothDevice, reason: String) {
        val targetAddr = device.address
        disconnectConfirmJob?.cancel()
        disconnectConfirmJob = serviceScope.launch {
            delay(DISCONNECT_DEBOUNCE_MS)
            if (isDeviceStillConnectedToSystem(device)) {
                return@launch
            }
            val activeAddr = connectingAddress ?: BudsStateRepository.state.value.connectedDeviceAddress
            if (activeAddr == null || activeAddr == targetAddr) {
                sessionCounter++
                closeConnection(reason)
            }
        }
    }

    private fun isDeviceStillConnectedToSystem(device: BluetoothDevice): Boolean {
        if (isDeviceAclConnected(device)) return true
        val btManager = getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager ?: return false
        return runCatching {
            val profileDevices = btManager.getConnectedDevices(BluetoothProfile.HEADSET) +
                btManager.getConnectedDevices(BluetoothProfile.A2DP)
            profileDevices.any { it.address == device.address }
        }.getOrDefault(false)
    }

    private fun loadFastCache(address: String) {
        if (cachedUuidByAddress.containsKey(address) && cachedSchemeByAddress.containsKey(address)) return
        val prefs = getSharedPreferences(FAST_CACHE_PREFS, Context.MODE_PRIVATE)
        if (!cachedUuidByAddress.containsKey(address)) {
            prefs.getString("uuid_$address", null)?.let { raw ->
                runCatching { UUID.fromString(raw) }.getOrNull()?.let {
                    cachedUuidByAddress[address] = it
                }
            }
        }
        if (!cachedSchemeByAddress.containsKey(address)) {
            prefs.getString("scheme_$address", null)?.let { scheme ->
                cachedSchemeByAddress[address] = scheme
            }
        }
    }

    private fun saveCachedUuid(address: String, uuid: UUID) {
        cachedUuidByAddress[address] = uuid
        getSharedPreferences(FAST_CACHE_PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString("uuid_$address", uuid.toString())
            .apply()
    }

    private fun saveCachedScheme(address: String, scheme: String) {
        if (cachedSchemeByAddress[address] == scheme) return
        cachedSchemeByAddress[address] = scheme
        getSharedPreferences(FAST_CACHE_PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString("scheme_$address", scheme)
            .apply()
    }

    private fun acquireConnectWakeLock() {
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            val wl = connectWakeLock ?: pm.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "SonyAudioDeck:ConnectBurst",
            ).apply {
                setReferenceCounted(false)
                connectWakeLock = this
            }
            wl.acquire(CONNECT_WAKELOCK_MS)
        }
    }

    private fun releaseConnectWakeLock() {
        runCatching {
            connectWakeLock?.let { if (it.isHeld) it.release() }
        }
    }

    private fun readOsBatteryLevelReflection(device: BluetoothDevice): Int {
        return runCatching {
            val method = device.javaClass.getMethod("getBatteryLevel")
            (method.invoke(device) as? Int)?.takeIf { it in 0..100 } ?: -1
        }.getOrDefault(-1)
    }

    private fun handleDeviceConnectedFast(device: BluetoothDevice) {
        val info = identifySonyHeadphone(device) ?: return
        acquireConnectWakeLock()
        disconnectConfirmJob?.cancel()
        reconnectJob?.cancel()

        val address = device.address
        loadFastCache(address)
        val isNewDeviceSession = connectingAddress != address || activeDeviceInfo == null

        if (isNewDeviceSession) {
            activeDeviceInfo = info
            currentBattery = BatteryState()
            lastOsBatteryLevel = -1
            lastOsBatteryAddress = address
            popupShownInCurrentSession = false
            BudsStateRepository.setConnecting(info, address)
        }

        val osLevel = readOsBatteryLevelReflection(device)
        if (osLevel in 0..100) {
            handleOsBatteryFallback(device, osLevel, forceApplyForTws = false)
        }

        schedulePopupOnConnect(address, info)

        if (connectingAddress == address && activeSocket?.isConnected == true) {
            releaseConnectWakeLock()
            return
        }
        if (connectingAddress == address && connectionJob?.isActive == true) return

        connectToDevice(device, info, retries = 3)
    }

    private fun schedulePopupOnConnect(address: String, info: SonyDeviceInfo) {
        if (!latestSettings.autoShowOnConnect || popupShownInCurrentSession) return
        val now = SystemClock.elapsedRealtime()
        val isDuplicatePopup = address == lastPopupAddress && (now - lastPopupElapsedMs) < POPUP_DEBOUNCE_MS
        if (isDuplicatePopup) return

        val readyNow = if (info.formFactor == SonyFormFactor.TRUE_WIRELESS) {
            currentBattery.dualStatusReceived && currentBattery.caseStatusReceived
        } else {
            currentBattery.primarySingleLevel in 0..100
        }
        if (readyNow) {
            popupDelayJob?.cancel()
            fireConnectPopupNow(address, info, currentBattery)
            return
        }

        if (popupDelayJob?.isActive == true) return
        popupDelayJob = serviceScope.launch {
            delay(POPUP_BATTERY_WAIT_MS)
            val currentInfo = activeDeviceInfo ?: info
            if (!popupShownInCurrentSession && latestSettings.autoShowOnConnect && connectingAddress == address) {
                fireConnectPopupNow(address, currentInfo, currentBattery)
            }
        }
    }

    private fun fireConnectPopupNow(address: String, info: SonyDeviceInfo, battery: BatteryState) {
        if (popupShownInCurrentSession) return
        popupShownInCurrentSession = true
        lastPopupAddress = address
        lastPopupElapsedMs = SystemClock.elapsedRealtime()
        presentPopupSmart(info, battery, isPreview = false)
    }

    private fun handleOsBatteryFallback(
        device: BluetoothDevice,
        osLevel: Int,
        forceApplyForTws: Boolean,
    ) {
        val info = identifySonyHeadphone(device) ?: return
        lastOsBatteryLevel = osLevel
        lastOsBatteryAddress = device.address

        if (currentBattery.hasAnyEarbudOrCase) return
        if (info.formFactor == SonyFormFactor.TRUE_WIRELESS && !forceApplyForTws) {
            return
        }

        val fallback = currentBattery.copy(
            single = osLevel,
            updatedAtMillis = System.currentTimeMillis(),
        )
        currentBattery = fallback
        BudsStateRepository.updateBattery(fallback)
        updateNotification(formatNotificationBattery(info, fallback))

        if (latestSettings.autoShowOnConnect) {
            if (!popupShownInCurrentSession) {
                popupDelayJob?.cancel()
                fireConnectPopupNow(device.address, info, fallback)
            } else if (overlayManager.isShowing) {
                overlayManager.showOrUpdate(info, fallback, latestSettings, isPreview = false)
            }
        }
    }

    private fun hasBluetoothConnectPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.BLUETOOTH_CONNECT,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    override fun onCreate() {
        super.onCreate()
        settingsRepository = SettingsRepository(applicationContext)
        overlayManager = HeyMelodyOverlayManager(applicationContext)

        createNotificationChannels()

        if (!hasBluetoothConnectPermission()) {
            BudsStateRepository.setServiceRunning(false)
            BudsStateRepository.setError("Thiếu quyền Bluetooth để chạy dịch vụ nền.")
            stopSelf()
            return
        }

        val notification = buildNotification("Đang chờ kết nối tai nghe Sony")
        val started = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            true
        }.getOrElse {
            BudsStateRepository.setServiceRunning(false)
            BudsStateRepository.setError("Không thể bật dịch vụ nền (hãy kiểm tra quyền Bluetooth).")
            stopSelf()
            false
        }
        if (!started) return

        startedForeground = true
        BudsStateRepository.setServiceRunning(true)

        serviceScope.launch {
            settingsRepository.settings.collect {
                latestSettings = it
                settingsLoaded = true
                if (overlayManager.isShowing) {
                    overlayManager.refreshTheme(it)
                }
            }
        }

        val filter = IntentFilter().apply {
            priority = IntentFilter.SYSTEM_HIGH_PRIORITY
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
            addAction(ACTION_BT_BATTERY_LEVEL_CHANGED)
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        ContextCompat.registerReceiver(
            this,
            bluetoothReceiver,
            filter,
            ContextCompat.RECEIVER_EXPORTED,
        )
        bluetoothReceiverRegistered = true

        checkAlreadyConnectedDevice(silentReconnect = false)
    }

    private fun shouldKeepServiceAlive(): Boolean {
        if (explicitlyStopped || !hasBluetoothConnectPermission()) return false
        return SettingsRepository.isMonitorEnabledSync(applicationContext) != false
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_WAKE_DEVICE_CONNECTED -> {
                explicitlyStopped = false
                val device = extractDevice(intent)
                if (device != null) {
                    if (settingsLoaded) {
                        handleDeviceConnectedFast(device)
                    } else {
                        serviceScope.launch {
                            val settings = settingsRepository.settings.first()
                            latestSettings = settings
                            settingsLoaded = true
                            handleDeviceConnectedFast(device)
                        }
                    }
                } else {
                    checkAlreadyConnectedDevice()
                }
            }
            ACTION_SHOW_PREVIEW -> {
                if (settingsLoaded) {
                    showPreviewInstant(latestSettings)
                } else {
                    serviceScope.launch {
                        val settings = settingsRepository.settings.first()
                        latestSettings = settings
                        settingsLoaded = true
                        showPreviewInstant(settings)
                    }
                }
            }
            ACTION_REFRESH_BATTERY -> {
                explicitlyStopped = false
                val socket = activeSocket
                val addr = connectingAddress
                if (socket != null && socket.isConnected && addr != null) {
                    serviceScope.launch {
                        requestBatteryStopAndWait(socket, addr, activeDeviceInfo?.formFactor, forceAll = true)
                    }
                } else {
                    checkAlreadyConnectedDevice()
                }
            }
            ACTION_STOP_SERVICE -> {
                explicitlyStopped = true
                SettingsRepository.setMonitorEnabledSync(applicationContext, false)
                cancelRestartAlarm()
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                // Normal start or START_STICKY restart: stay alive waiting for Sony headset
                explicitlyStopped = false
                if (SettingsRepository.isMonitorEnabledSync(applicationContext) == null) {
                    SettingsRepository.setMonitorEnabledSync(applicationContext, true)
                }
                updateNotification(
                    activeDeviceInfo?.takeIf { currentBattery.hasAnyData }?.let {
                        formatNotificationBattery(it, currentBattery)
                    } ?: "Đang chờ kết nối tai nghe Sony",
                )
                if (activeSocket?.isConnected != true && connectionJob?.isActive != true) {
                    checkAlreadyConnectedDevice()
                }
            }
        }
        return START_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (overlayManager.isShowing) {
            overlayManager.refreshTheme(latestSettings)
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        // Re-wake cleanly after app swipe-away on aggressive Android OEM skins
        if (shouldKeepServiceAlive()) {
            scheduleRestartAlarm(delayMs = 1_200L)
        }
    }

    private fun scheduleRestartAlarm(delayMs: Long) {
        runCatching {
            val am = getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val restartIntent = Intent(applicationContext, BudsMonitorService::class.java)
            val pi = PendingIntent.getForegroundService(
                applicationContext,
                RESTART_REQUEST_CODE,
                restartIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val triggerAt = SystemClock.elapsedRealtime() + delayMs
            am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi)
        }
    }

    private fun cancelRestartAlarm() {
        runCatching {
            val am = getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val restartIntent = Intent(applicationContext, BudsMonitorService::class.java)
            val pi = PendingIntent.getForegroundService(
                applicationContext,
                RESTART_REQUEST_CODE,
                restartIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE,
            ) ?: return
            am.cancel(pi)
            pi.cancel()
        }
    }

    private fun showPreviewInstant(settings: PopupSettings) {
        val preset = SonyDeviceCatalog.previewPresets.firstOrNull {
            it.modelCode.equals(settings.previewModelCode, ignoreCase = true)
        } ?: SonyDeviceCatalog.previewPresets.first()
        val previewBattery = if (preset.formFactor == SonyFormFactor.TRUE_WIRELESS) {
            BatteryState(
                left = 88,
                leftCharging = false,
                right = 92,
                rightCharging = false,
                case = 65,
                caseCharging = true,
                dualStatusReceived = true,
                caseStatusReceived = true,
                updatedAtMillis = System.currentTimeMillis(),
            )
        } else {
            BatteryState(
                single = 84,
                singleCharging = false,
                updatedAtMillis = System.currentTimeMillis(),
            )
        }
        presentPopupSmart(preset, previewBattery, isPreview = true)
    }

    private fun presentPopupSmart(
        deviceInfo: SonyDeviceInfo,
        battery: BatteryState,
        isPreview: Boolean,
    ) {
        if (isDeviceLockedOrScreenOff()) {
            showLockScreenPopup(deviceInfo, isPreview)
        } else {
            overlayManager.showOrUpdate(
                deviceInfo = deviceInfo,
                battery = battery,
                settings = latestSettings,
                isPreview = isPreview,
            )
        }
    }

    private fun isDeviceLockedOrScreenOff(): Boolean {
        val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        val locked = km?.isKeyguardLocked == true
        val screenOff = pm?.isInteractive == false
        return locked || screenOff
    }

    private fun showLockScreenPopup(deviceInfo: SonyDeviceInfo, isPreview: Boolean) {
        val popupIntent = Intent(this, LockScreenPopupActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_NO_ANIMATION
            )
            putExtra(LockScreenPopupActivity.EXTRA_IS_PREVIEW, isPreview)
            putExtra(LockScreenPopupActivity.EXTRA_MODEL_CODE, deviceInfo.modelCode)
        }

        runCatching { startActivity(popupIntent) }

        val fullScreenPending = PendingIntent.getActivity(
            this,
            POPUP_NOTIFICATION_ID,
            popupIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val nm = getSystemService(NotificationManager::class.java)
        val notif = Notification.Builder(this, POPUP_CHANNEL_ID)
            .setContentTitle(deviceInfo.displayName)
            .setContentText("Đang hiển thị mức pin trên màn hình khóa")
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setCategory(Notification.CATEGORY_CALL)
            .setFullScreenIntent(fullScreenPending, true)
            .setContentIntent(fullScreenPending)
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify(POPUP_NOTIFICATION_ID, notif) }
    }

    private fun clearLockScreenNotification() {
        runCatching {
            val nm = getSystemService(NotificationManager::class.java)
            nm.cancel(POPUP_NOTIFICATION_ID)
        }
    }

    private fun checkAlreadyConnectedDevice(silentReconnect: Boolean = false) {
        serviceScope.launch {
            val settings = settingsRepository.settings.first()
            latestSettings = settings
            settingsLoaded = true
            val btManager = getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            val adapter = btManager?.adapter ?: return@launch
            if (!adapter.isEnabled) return@launch

            val match = findConnectedSonyDevice(btManager, adapter)
            if (match != null) {
                val (device, info) = match
                loadFastCache(device.address)
                val osLevel = readOsBatteryLevelReflection(device)
                if (osLevel in 0..100) {
                    handleOsBatteryFallback(device, osLevel, forceApplyForTws = false)
                }
                if (silentReconnect && activeDeviceInfo != null) {
                    popupShownInCurrentSession = true
                }
                connectToDevice(device, info, retries = 3)
            }
        }
    }

    private fun findConnectedSonyDevice(
        btManager: BluetoothManager,
        adapter: BluetoothAdapter,
    ): Pair<BluetoothDevice, SonyDeviceInfo>? {
        val connectedProfileDevices = runCatching {
            btManager.getConnectedDevices(BluetoothProfile.HEADSET) +
                btManager.getConnectedDevices(BluetoothProfile.A2DP)
        }.getOrDefault(emptyList())

        for (device in connectedProfileDevices.distinctBy { it.address }) {
            identifySonyHeadphone(device)?.let { return device to it }
        }

        val bonded = runCatching { adapter.bondedDevices.orEmpty() }.getOrDefault(emptySet())
        for (device in bonded) {
            if (isDeviceAclConnected(device)) {
                identifySonyHeadphone(device)?.let { return device to it }
            }
        }
        return null
    }

    private fun identifySonyHeadphone(device: BluetoothDevice): SonyDeviceInfo? {
        cachedSonyInfoByAddress[device.address]?.let { return it }

        val byName = SonyDeviceCatalog.identify(rawName = device.name, hasSonyUuid = false)
        if (byName != null) {
            cachedSonyInfoByAddress[device.address] = byName
            return byName
        }

        val uuidStrings = runCatching {
            device.uuids?.map { it.uuid.toString() }.orEmpty()
        }.getOrDefault(emptyList())
        if (!SonyProtocol.hasSonyServiceUuid(uuidStrings)) return null

        val byUuid = SonyDeviceCatalog.identify(rawName = device.name, hasSonyUuid = true)
        if (byUuid != null) {
            cachedSonyInfoByAddress[device.address] = byUuid
        }
        return byUuid
    }

    private fun isDeviceAclConnected(device: BluetoothDevice): Boolean {
        return runCatching {
            val method = device.javaClass.getMethod("isConnected")
            method.invoke(device) as? Boolean ?: false
        }.getOrDefault(false)
    }

    private fun connectToDevice(device: BluetoothDevice, initialInfo: SonyDeviceInfo, retries: Int) {
        val mySession = ++sessionCounter
        val isSameAddress = connectingAddress == device.address
        connectingAddress = device.address
        connectionJob?.cancel()
        pollingJob?.cancel()
        activeDeviceInfo = initialInfo
        loadFastCache(device.address)

        connectionJob = serviceScope.launch {
            if (!isSameAddress || !currentBattery.hasAnyData) {
                BudsStateRepository.setConnecting(initialInfo, device.address)
            }
            updateNotification("Đang kết nối ${initialInfo.displayName}…")

            val adapter = (getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
            val advertisedUuids = runCatching {
                device.uuids?.map { it.uuid.toString() }.orEmpty()
            }.getOrDefault(emptyList())
            val cachedUuid = cachedUuidByAddress[device.address]
            val prioritizedUuids = SonyProtocol.prioritizeUuids(
                advertisedUuids = advertisedUuids,
                cachedUuid = cachedUuid,
            )
            // Fast path: only try cached/advertised Sony UUIDs on early attempts (saves 4-10s of SDP timeouts)
            val advertisedSonySet = advertisedUuids.map { it.lowercase() }.toSet()
            val fastUuids = buildList {
                if (cachedUuid != null) add(cachedUuid)
                SonyProtocol.ALL_SONY_UUIDS.forEach { u ->
                    if (u.toString().lowercase() in advertisedSonySet && u !in this) add(u)
                }
            }.ifEmpty { prioritizedUuids }

            if (runCatching { adapter?.isDiscovering == true }.getOrDefault(false)) {
                runCatching { adapter?.cancelDiscovery() }
            }

            for (attempt in 0 until retries) {
                if (mySession != sessionCounter || !isActive) {
                    releaseConnectWakeLock()
                    return@launch
                }
                if (attempt > 0) {
                    delay(if (attempt == 1) 180L else 420L)
                }

                val uuidsForAttempt = if (attempt < retries - 1) fastUuids else prioritizedUuids
                for (uuid in uuidsForAttempt) {
                    if (mySession != sessionCounter || !isActive) {
                        releaseConnectWakeLock()
                        return@launch
                    }
                    val socket = tryOpenRfcommSocketFast(device, uuid, useInsecure = false)
                        ?: tryOpenRfcommSocketFast(device, uuid, useInsecure = true)
                    if (socket != null) {
                        saveCachedUuid(device.address, uuid)
                        activeSocket = socket
                        releaseConnectWakeLock()
                        BudsStateRepository.setConnected(initialInfo, device.address)
                        runSession(socket, device, initialInfo, mySession, device.address)
                        return@launch
                    }
                }
            }

            releaseConnectWakeLock()

            // Fast fallback to real OS battery level if RFCOMM is temporarily held by Sony Sound Connect
            if (mySession == sessionCounter) {
                val stillConnected = isDeviceStillConnectedToSystem(device)
                val osLevel = readOsBatteryLevelReflection(device)
                    .takeIf { it in 0..100 }
                    ?: lastOsBatteryLevel.takeIf { it in 0..100 && lastOsBatteryAddress == device.address }
                    ?: -1
                if (osLevel in 0..100) {
                    handleOsBatteryFallback(device, osLevel, forceApplyForTws = true)
                    BudsStateRepository.setConnected(initialInfo, device.address)
                } else if (stillConnected) {
                    // Keep monitoring state connected and schedule a gentle retry instead of flashing disconnected
                    BudsStateRepository.setConnected(initialInfo, device.address)
                    updateNotification(
                        if (currentBattery.hasAnyData) formatNotificationBattery(initialInfo, currentBattery)
                        else "${initialInfo.displayName}: Đã kết nối",
                    )
                    scheduleSilentRfcommReconnect(device, initialInfo, delayMs = 6_000L)
                } else {
                    connectingAddress = null
                    BudsStateRepository.setDisconnected("Tai nghe Sony đã ngắt kết nối")
                    updateNotification("Đang chờ kết nối tai nghe Sony")
                }
            }
        }
    }

    private fun scheduleSilentRfcommReconnect(
        device: BluetoothDevice,
        info: SonyDeviceInfo,
        delayMs: Long,
    ) {
        if (explicitlyStopped) return
        reconnectJob?.cancel()
        reconnectJob = serviceScope.launch {
            delay(delayMs)
            if (explicitlyStopped || activeSocket?.isConnected == true || connectionJob?.isActive == true) {
                return@launch
            }
            if (isDeviceStillConnectedToSystem(device)) {
                popupShownInCurrentSession = true
                connectToDevice(device, info, retries = 2)
            }
        }
    }

    /**
     * Connects an RFCOMM socket with a strict 2.4s timeout so Android's BT stack never hangs for 10+ seconds.
     */
    private suspend fun tryOpenRfcommSocketFast(
        device: BluetoothDevice,
        uuid: UUID,
        useInsecure: Boolean,
    ): BluetoothSocket? {
        val socket = runCatching {
            if (useInsecure) {
                device.createInsecureRfcommSocketToServiceRecord(uuid)
            } else {
                device.createRfcommSocketToServiceRecord(uuid)
            }
        }.getOrNull() ?: return null

        val watchdog = serviceScope.launch {
            delay(SOCKET_CONNECT_TIMEOUT_MS)
            if (!socket.isConnected) {
                runCatching { socket.close() }
            }
        }

        return try {
            socket.connect()
            watchdog.cancel()
            socket
        } catch (_: IOException) {
            watchdog.cancel()
            runCatching { socket.close() }
            null
        } catch (_: SecurityException) {
            watchdog.cancel()
            runCatching { socket.close() }
            null
        }
    }

    private suspend fun sendCommandAndWaitAck(
        socket: BluetoothSocket,
        cmd: SonyProtocol.RawCommand,
    ): Boolean = commandMutex.withLock {
        if (!socket.isConnected) return false
        while (ackChannel.tryReceive().isSuccess) Unit

        val seq = nextSeq and 1
        nextSeq = (seq + 1) and 1
        val frame = SonyProtocol.build(cmd.type, seq, cmd.payload)
        return runCatching {
            val out = socket.outputStream
            out.write(frame)
            out.flush()
            withTimeoutOrNull(ACK_WAIT_TIMEOUT_MS) {
                ackChannel.receive()
                true
            } ?: false
        }.getOrDefault(false)
    }

    private suspend fun runSession(
        socket: BluetoothSocket,
        device: BluetoothDevice,
        initialInfo: SonyDeviceInfo,
        mySession: Int,
        address: String,
    ) {
        val out = socket.outputStream
        val inp = socket.inputStream
        var resolvedInfo = initialInfo

        ackChannel = Channel(Channel.CONFLATED)
        nextSeq = 1

        runCatching {
            out.write(SonyProtocol.init(seq = 0))
            out.flush()
        }

        val initialQueryJob = serviceScope.launch {
            withTimeoutOrNull(INIT_ACK_WAIT_MS) { ackChannel.receive() }
            if (mySession != sessionCounter || !isActive || !socket.isConnected) return@launch

            requestBatteryStopAndWait(socket, address, resolvedInfo.formFactor, forceAll = false)
            sendCommandAndWaitAck(socket, SonyProtocol.deviceInfoModelCommand())
        }

        pollingJob?.cancel()
        pollingJob = serviceScope.launch {
            while (mySession == sessionCounter && isActive && socket.isConnected) {
                delay(POLL_INTERVAL_MS)
                val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
                val interactive = pm?.isInteractive ?: true
                // Skip polling during screen-off Doze once we already have battery data (Sony pushes updates anyway)
                if (!interactive && currentBattery.hasAnyData) continue
                requestBatteryTargeted(socket, address, activeDeviceInfo?.formFactor)
            }
        }

        while (mySession == sessionCounter && serviceScope.isActive) {
            val frame = SonyProtocol.readFrame(inp) ?: break

            if (frame.type == SonyProtocol.TYPE_ACK) {
                ackChannel.trySend(frame.seq)
                continue
            }

            if (frame.type != -1) {
                runCatching {
                    out.write(SonyProtocol.ack(frame.seq))
                    out.flush()
                }
            }

            val firmwareModel = SonyProtocol.parseModelName(frame.payload)
            if (firmwareModel != null) {
                val upgraded = SonyDeviceCatalog.identify(
                    rawName = device.name,
                    hasSonyUuid = true,
                    firmwareModelName = firmwareModel,
                )
                if (upgraded != null) {
                    resolvedInfo = upgraded
                    activeDeviceInfo = upgraded
                    cachedSonyInfoByAddress[address] = upgraded
                    BudsStateRepository.updateDetectedDevice(upgraded)
                    if (overlayManager.isShowing) {
                        overlayManager.showOrUpdate(
                            deviceInfo = upgraded,
                            battery = currentBattery,
                            settings = latestSettings,
                            isPreview = false,
                        )
                    }
                    if (currentBattery.hasAnyData) {
                        updateNotification(formatNotificationBattery(upgraded, currentBattery))
                    }
                }
                continue
            }

            val updated = SonyProtocol.parseBattery(frame.payload, currentBattery)
            if (updated != null) {
                // Persist winning Sony battery opcode scheme so next reconnect takes ~30-80ms
                SonyProtocol.inferBatteryScheme(frame.type, frame.payload)?.let { scheme ->
                    saveCachedScheme(address, scheme)
                }

                currentBattery = updated
                val currentInfo = activeDeviceInfo ?: resolvedInfo
                BudsStateRepository.updateBattery(updated)
                updateNotification(formatNotificationBattery(currentInfo, updated))

                if (latestSettings.autoShowOnConnect) {
                    val readyToPop = if (currentInfo.formFactor == SonyFormFactor.TRUE_WIRELESS) {
                        updated.dualStatusReceived || updated.hasAnyEarbudOrCase
                    } else {
                        updated.primarySingleLevel in 0..100
                    }

                    if (!popupShownInCurrentSession && readyToPop) {
                        popupDelayJob?.cancel()
                        fireConnectPopupNow(address, currentInfo, updated)
                    } else if (overlayManager.isShowing) {
                        overlayManager.showOrUpdate(
                            deviceInfo = currentInfo,
                            battery = updated,
                            settings = latestSettings,
                            isPreview = false,
                        )
                    }
                }
            }
        }

        initialQueryJob.cancel()
        pollingJob?.cancel()
        if (mySession == sessionCounter) {
            runCatching { socket.close() }
            if (activeSocket === socket) activeSocket = null

            // Check whether the Bluetooth headphone itself is STILL connected (e.g. RFCOMM dropped during screen lock)
            if (isDeviceStillConnectedToSystem(device) && !explicitlyStopped) {
                scheduleSilentRfcommReconnect(device, resolvedInfo, delayMs = RFCOMM_RECONNECT_DELAY_MS)
            } else {
                closeConnection("Tai nghe Sony đã ngắt kết nối", expectedSession = mySession)
            }
        }
    }

    private suspend fun requestBatteryTargeted(
        socket: BluetoothSocket,
        address: String,
        formFactor: SonyFormFactor?,
    ) {
        val preferSingle = formFactor == SonyFormFactor.OVER_EAR || formFactor == SonyFormFactor.NECKBAND
        val cachedScheme = cachedSchemeByAddress[address]
        val commands = SonyProtocol.targetedBatteryCommands(
            preferSingle = preferSingle,
            scheme = cachedScheme,
        )
        for (cmd in commands) {
            if (!socket.isConnected) return
            sendCommandAndWaitAck(socket, cmd)
        }
    }

    private suspend fun requestBatteryStopAndWait(
        socket: BluetoothSocket,
        address: String,
        formFactor: SonyFormFactor?,
        forceAll: Boolean,
    ) {
        val preferSingle = formFactor == SonyFormFactor.OVER_EAR || formFactor == SonyFormFactor.NECKBAND
        val cachedScheme = cachedSchemeByAddress[address]
        val commands = if (forceAll && cachedScheme != null) {
            SonyProtocol.targetedBatteryCommands(preferSingle = preferSingle, scheme = cachedScheme)
        } else {
            SonyProtocol.batteryCommandSpecs(preferSingle = preferSingle, preferredScheme = cachedScheme)
        }
        for (cmd in commands) {
            if (!socket.isConnected) return
            if (!forceAll) {
                val done = if (preferSingle) {
                    currentBattery.single in 0..100
                } else {
                    currentBattery.dualStatusReceived && currentBattery.caseStatusReceived
                }
                if (done) return
            }
            sendCommandAndWaitAck(socket, cmd)
        }
    }

    @Synchronized
    private fun closeConnection(reason: String, expectedSession: Int? = null) {
        if (expectedSession != null && expectedSession != sessionCounter) return
        disconnectConfirmJob?.cancel()
        reconnectJob?.cancel()
        popupDelayJob?.cancel()
        pollingJob?.cancel()
        connectionJob?.cancel()
        releaseConnectWakeLock()
        connectingAddress = null
        lastPopupAddress = null
        lastPopupElapsedMs = 0L
        lastOsBatteryLevel = -1
        lastOsBatteryAddress = null
        runCatching { activeSocket?.close() }
        activeSocket = null
        currentBattery = BatteryState()
        activeDeviceInfo = null
        popupShownInCurrentSession = false
        overlayManager.dismiss()
        clearLockScreenNotification()
        BudsStateRepository.setDisconnected(reason)
        if (!explicitlyStopped) {
            updateNotification("Đang chờ kết nối tai nghe Sony")
        }
    }

    private fun formatNotificationBattery(info: SonyDeviceInfo, bat: BatteryState): String {
        return if (info.formFactor == SonyFormFactor.TRUE_WIRELESS) {
            val parts = buildList {
                if (bat.left in 0..100) add("L ${bat.left}%")
                if (bat.case in 0..100) add("Hộp ${bat.case}%")
                if (bat.right in 0..100) add("R ${bat.right}%")
                if (isEmpty() && bat.single in 0..100) add("Pin ${bat.single}%")
            }
            if (parts.isEmpty()) info.displayName else "${info.displayName}: ${parts.joinToString(" • ")}"
        } else {
            val lvl = bat.primarySingleLevel
            val txt = if (lvl in 0..100) "$lvl%" else "--"
            val chg = if (bat.primarySingleCharging && lvl in 0..100) " (đang sạc)" else ""
            "${info.displayName}: Pin $txt$chg"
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

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            // IMPORTANCE_LOW stays silent (no sound/vibration/heads-up) while avoiding OEM killing of IMPORTANCE_MIN
            val monitorChannel = NotificationChannel(
                CHANNEL_ID,
                "Theo dõi pin tai nghe Sony",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Giữ dịch vụ theo dõi tai nghe Sony luôn chạy nền ổn định"
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
            }
            val lockPopupChannel = NotificationChannel(
                POPUP_CHANNEL_ID,
                "Popup màn hình khóa Sony",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "Cho phép thẻ Popup Sony hiển thị tức thì trên màn hình khóa"
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setSound(null, null)
                enableVibration(false)
            }
            nm.createNotificationChannel(monitorChannel)
            nm.createNotificationChannel(lockPopupChannel)
        }
    }

    private fun buildNotification(text: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .build()
    }

    private fun updateNotification(text: String) {
        runCatching {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            nm.notify(NOTIFICATION_ID, buildNotification(text))
        }
    }

    override fun onDestroy() {
        val shouldRestart = shouldKeepServiceAlive()
        sessionCounter++
        if (bluetoothReceiverRegistered) {
            runCatching { unregisterReceiver(bluetoothReceiver) }
            bluetoothReceiverRegistered = false
        }
        if (startedForeground) {
            closeConnection(if (explicitlyStopped) "Dịch vụ nền đã dừng" else "Đang khởi động lại dịch vụ nền…")
            startedForeground = false
        }
        BudsStateRepository.setServiceRunning(false)
        serviceScope.cancel()
        if (shouldRestart) {
            scheduleRestartAlarm(delayMs = 1_500L)
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
