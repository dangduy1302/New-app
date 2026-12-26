package com.example.service

import android.Manifest
import android.annotation.SuppressLint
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

@SuppressLint("MissingPermission")
class BudsMonitorService : Service() {

    companion object {
        const val ACTION_SHOW_PREVIEW = "com.example.sonybuds.ACTION_SHOW_PREVIEW"
        const val ACTION_REFRESH_BATTERY = "com.example.sonybuds.ACTION_REFRESH_BATTERY"
        const val ACTION_STOP_SERVICE = "com.example.sonybuds.ACTION_STOP_SERVICE"

        // Hidden-public Android system broadcast for instant HFP battery percentage fallback
        private const val ACTION_BT_BATTERY_LEVEL_CHANGED =
            "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED"
        private const val EXTRA_BT_BATTERY_LEVEL =
            "android.bluetooth.device.extra.BATTERY_LEVEL"

        private const val CHANNEL_ID = "sony_buds_monitor"
        private const val POPUP_CHANNEL_ID = "sony_buds_lockscreen_popup"
        private const val NOTIFICATION_ID = 1001
        private const val POPUP_NOTIFICATION_ID = 1002
        private const val POPUP_DEBOUNCE_MS = 3_500L
        private const val CONNECT_WAKELOCK_MS = 3_000L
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

    private val cachedUuidByAddress = ConcurrentHashMap<String, UUID>()
    private val cachedSonyInfoByAddress = ConcurrentHashMap<String, SonyDeviceInfo>()

    private var connectionJob: Job? = null
    private var pollingJob: Job? = null
    private var currentBattery = BatteryState()
    private var activeDeviceInfo: SonyDeviceInfo? = null
    private var popupShownInCurrentSession = false
    private var bluetoothReceiverRegistered = false
    private var startedForeground = false

    private val bluetoothReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                BluetoothDevice.ACTION_ACL_CONNECTED -> {
                    val device = extractDevice(intent) ?: return
                    handleDeviceConnectedFast(device, startRfcommImmediately = true)
                }
                BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED,
                BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED -> {
                    val profileState = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)
                    val device = extractDevice(intent) ?: return
                    when (profileState) {
                        // STATE_CONNECTING fires 200-600ms earlier than STATE_CONNECTED on most earbuds
                        BluetoothProfile.STATE_CONNECTING -> {
                            handleDeviceConnectedFast(device, startRfcommImmediately = false)
                        }
                        BluetoothProfile.STATE_CONNECTED -> {
                            handleDeviceConnectedFast(device, startRfcommImmediately = true)
                        }
                    }
                }
                ACTION_BT_BATTERY_LEVEL_CHANGED -> {
                    val device = extractDevice(intent) ?: return
                    val level = intent.getIntExtra(EXTRA_BT_BATTERY_LEVEL, -1)
                    if (level in 0..100) {
                        handleOsBatteryFallback(device, level)
                    }
                }
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                    val device = extractDevice(intent) ?: return
                    val currentAddress = BudsStateRepository.state.value.connectedDeviceAddress
                    val isActive = currentAddress != null && currentAddress == device.address
                    if (isActive || identifySonyHeadphone(device) != null) {
                        sessionCounter++
                        closeConnection("Tai nghe Sony đã ngắt kết nối")
                    }
                }
                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                    if (state == BluetoothAdapter.STATE_OFF || state == BluetoothAdapter.STATE_TURNING_OFF) {
                        sessionCounter++
                        closeConnection("Bluetooth đã tắt")
                    }
                }
            }
        }
    }

    /**
     * Brief partial wake lock so Doze mode never throttles instant popup display or RFCOMM read.
     */
    private fun acquireConnectWakeLock() {
        runCatching {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
            val wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SonyAudioDeck:ConnectBurst")
            wl.setReferenceCounted(false)
            wl.acquire(CONNECT_WAKELOCK_MS)
        }
    }

    private fun handleDeviceConnectedFast(device: BluetoothDevice, startRfcommImmediately: Boolean) {
        val info = identifySonyHeadphone(device) ?: return
        acquireConnectWakeLock()

        val address = device.address
        val now = SystemClock.elapsedRealtime()
        val isDuplicatePopup = address == lastPopupAddress && (now - lastPopupElapsedMs) < POPUP_DEBOUNCE_MS

        if (activeDeviceInfo == null || connectingAddress != address) {
            activeDeviceInfo = info
            currentBattery = BatteryState()
            popupShownInCurrentSession = false
            BudsStateRepository.setConnecting(info, address)
        }

        // Launch popup immediately on the very first signal (0ms delay)
        if (latestSettings.autoShowOnConnect && !isDuplicatePopup && !popupShownInCurrentSession) {
            popupShownInCurrentSession = true
            lastPopupAddress = address
            lastPopupElapsedMs = now
            presentPopupSmart(info, currentBattery, isPreview = false)
        }

        if (!startRfcommImmediately) return
        if (connectingAddress == address && activeSocket?.isConnected == true) return
        if (connectingAddress == address && connectionJob?.isActive == true) return

        connectToDevice(device, info, retries = 6)
    }

    /**
     * Uses Android's fast HFP BATTERY_LEVEL_CHANGED broadcast as an immediate fallback
     * so single-battery headphones (or earbuds while RFCOMM is handshaking) show real % ASAP.
     */
    private fun handleOsBatteryFallback(device: BluetoothDevice, osLevel: Int) {
        val info = identifySonyHeadphone(device) ?: return
        // Never overwrite detailed RFCOMM readings once they arrive
        if (currentBattery.hasAnyData) return
        // Only apply single HFP level for single-battery headphones so we never fake a 2nd earbud
        if (info.formFactor == SonyFormFactor.TRUE_WIRELESS) return

        val fallback = currentBattery.copy(
            single = osLevel,
            updatedAtMillis = System.currentTimeMillis(),
        )
        currentBattery = fallback
        BudsStateRepository.updateBattery(fallback)
        if (overlayManager.isShowing) {
            overlayManager.showOrUpdate(info, fallback, latestSettings, isPreview = false)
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
        }
        ContextCompat.registerReceiver(
            this,
            bluetoothReceiver,
            filter,
            ContextCompat.RECEIVER_EXPORTED,
        )
        bluetoothReceiverRegistered = true

        checkAlreadyConnectedDevice()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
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
                val socket = activeSocket
                if (socket != null && socket.isConnected) {
                    serviceScope.launch {
                        requestBatteryOnce(socket, activeDeviceInfo?.formFactor)
                    }
                } else {
                    checkAlreadyConnectedDevice()
                }
            }
            ACTION_STOP_SERVICE -> {
                stopSelf()
            }
        }
        return START_STICKY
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

        // Launch directly for lowest latency when allowed
        runCatching { startActivity(popupIntent) }

        // Full-screen intent fallback for Android 14-16 Keyguard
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

    private fun checkAlreadyConnectedDevice() {
        serviceScope.launch {
            val settings = settingsRepository.settings.first()
            latestSettings = settings
            settingsLoaded = true
            val btManager = getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            val adapter = btManager?.adapter ?: return@launch
            if (!adapter.isEnabled) return@launch

            val match = findConnectedSonyDevice(btManager, adapter)
            if (match != null) {
                connectToDevice(match.first, match.second, retries = 3)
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

    /**
     * Fast name-first identification (avoids Binder UUID call on hot broadcast path when name matches).
     */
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
        connectingAddress = device.address
        connectionJob?.cancel()
        pollingJob?.cancel()
        activeDeviceInfo = initialInfo

        connectionJob = serviceScope.launch {
            BudsStateRepository.setConnecting(initialInfo, device.address)
            updateNotification("Đang kết nối ${initialInfo.displayName}…")

            val adapter = (getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
            val advertisedUuids = runCatching {
                device.uuids?.map { it.uuid.toString() }.orEmpty()
            }.getOrDefault(emptyList())
            val prioritizedUuids = SonyProtocol.prioritizeUuids(
                advertisedUuids = advertisedUuids,
                cachedUuid = cachedUuidByAddress[device.address],
            )

            // Only cancel discovery if actually scanning (saves Binder overhead)
            if (runCatching { adapter?.isDiscovering == true }.getOrDefault(false)) {
                runCatching { adapter?.cancelDiscovery() }
            }

            for (attempt in 0 until retries) {
                if (mySession != sessionCounter || !isActive) return@launch
                if (attempt > 0) {
                    delay(if (attempt == 1) 240L else 520L)
                }

                for (uuid in prioritizedUuids) {
                    if (mySession != sessionCounter || !isActive) return@launch
                    var socket: BluetoothSocket? = null
                    try {
                        socket = device.createRfcommSocketToServiceRecord(uuid)
                        socket.connect()
                        cachedUuidByAddress[device.address] = uuid
                        activeSocket = socket
                        BudsStateRepository.setConnected(initialInfo, device.address)
                        runSession(socket, device.name, initialInfo, mySession, device.address)
                        return@launch
                    } catch (_: IOException) {
                        runCatching { socket?.close() }
                    } catch (_: SecurityException) {
                        BudsStateRepository.setError("Thiếu quyền Bluetooth để kết nối RFCOMM.")
                        return@launch
                    }
                }
            }

            if (mySession == sessionCounter) {
                connectingAddress = null
                BudsStateRepository.setDisconnected(
                    "Không mở được kênh RFCOMM với ${initialInfo.displayName} (hãy tạm đóng Sony Sound Connect nếu đang chạy)."
                )
                updateNotification("Đang chờ kết nối tai nghe Sony")
            }
        }
    }

    private suspend fun runSession(
        socket: BluetoothSocket,
        rawBtName: String?,
        initialInfo: SonyDeviceInfo,
        mySession: Int,
        address: String,
    ) {
        val out = socket.outputStream
        val inp = socket.inputStream
        var resolvedInfo = initialInfo

        out.write(SonyProtocol.init())
        out.flush()

        var requested = false
        pollingJob?.cancel()
        pollingJob = serviceScope.launch {
            while (mySession == sessionCounter && isActive && socket.isConnected) {
                delay(30_000L)
                requestBatteryOnce(socket, activeDeviceInfo?.formFactor)
            }
        }

        while (mySession == sessionCounter && serviceScope.isActive) {
            val frame = SonyProtocol.readFrame(inp) ?: break
            if (frame.type != SonyProtocol.TYPE_ACK && frame.type != -1) {
                out.write(SonyProtocol.ack(frame.seq))
                out.flush()
            }
            if (!requested) {
                requested = true
                // Immediately burst battery commands + firmware model query
                requestBatteryOnce(socket, resolvedInfo.formFactor)
                runCatching {
                    out.write(SonyProtocol.deviceInfoModelRequest(1))
                    out.flush()
                }
            }

            val firmwareModel = SonyProtocol.parseModelName(frame.payload)
            if (firmwareModel != null) {
                val upgraded = SonyDeviceCatalog.identify(
                    rawName = rawBtName,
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
                currentBattery = updated
                val currentInfo = activeDeviceInfo ?: resolvedInfo
                BudsStateRepository.updateBattery(updated)
                updateNotification(formatNotificationBattery(currentInfo, updated))

                if (latestSettings.autoShowOnConnect && (!popupShownInCurrentSession || overlayManager.isShowing)) {
                    popupShownInCurrentSession = true
                    presentPopupSmart(currentInfo, updated, isPreview = false)
                }
            }
        }

        if (mySession == sessionCounter) {
            closeConnection("Mất kết nối RFCOMM với tai nghe Sony")
        }
    }

    private suspend fun requestBatteryOnce(socket: BluetoothSocket, formFactor: SonyFormFactor?) {
        val preferSingle = formFactor == SonyFormFactor.OVER_EAR || formFactor == SonyFormFactor.NECKBAND
        runCatching {
            val out = socket.outputStream
            SonyProtocol.batteryRequests(1, preferSingle = preferSingle).forEach { cmd ->
                out.write(cmd)
                out.flush()
                delay(8L)
            }
        }
    }

    private fun closeConnection(reason: String) {
        pollingJob?.cancel()
        connectionJob?.cancel()
        connectingAddress = null
        lastPopupAddress = null
        lastPopupElapsedMs = 0L
        runCatching { activeSocket?.close() }
        activeSocket = null
        currentBattery = BatteryState()
        activeDeviceInfo = null
        popupShownInCurrentSession = false
        overlayManager.dismiss()
        clearLockScreenNotification()
        BudsStateRepository.setDisconnected(reason)
        updateNotification("Đang chờ kết nối tai nghe Sony")
    }

    private fun formatNotificationBattery(info: SonyDeviceInfo, bat: BatteryState): String {
        return if (info.formFactor == SonyFormFactor.TRUE_WIRELESS) {
            val parts = buildList {
                if (bat.left in 0..100) add("L ${bat.left}%")
                if (bat.case in 0..100) add("Hộp ${bat.case}%")
                if (bat.right in 0..100) add("R ${bat.right}%")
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
            val monitorChannel = NotificationChannel(
                CHANNEL_ID,
                "Theo dõi pin tai nghe Sony",
                NotificationManager.IMPORTANCE_MIN,
            ).apply {
                description = "Tự động nhận diện và hiển thị Popup pin cho mọi tai nghe không dây Sony"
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
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIFICATION_ID, buildNotification(text))
    }

    override fun onDestroy() {
        sessionCounter++
        if (bluetoothReceiverRegistered) {
            runCatching { unregisterReceiver(bluetoothReceiver) }
            bluetoothReceiverRegistered = false
        }
        if (startedForeground) {
            closeConnection("Dịch vụ nền đã dừng")
            startedForeground = false
        }
        BudsStateRepository.setServiceRunning(false)
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
