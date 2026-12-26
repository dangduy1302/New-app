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

/**
 * HeyMelody-style lightweight background monitor for Sony headphones:
 * 1. Always-on low-overhead listener using official A2DP/HEADSET ProfileProxies + ACL broadcasts.
 * 2. Instant popup trigger on connect (0ms wait — never blocked by RFCOMM handshakes).
 * 3. Short, clean, one-shot RFCOMM battery query (plus unsolicited passive listener) with zero spam polling.
 * 4. Seamless OS Bluetooth battery fallback when RFCOMM is busy (e.g. Sony Sound Connect open).
 * 5. Never drops connected state or closes popup on screen lock or transient RFCOMM EOF.
 */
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

        private const val POPUP_DEBOUNCE_MS = 3_500L
        private const val DISCONNECT_DEBOUNCE_MS = 600L
        private const val CONNECT_WAKELOCK_MS = 8_000L
        private const val INIT_ACK_WAIT_MS = 180L
        private const val ACK_WAIT_TIMEOUT_MS = 130L
        private const val SOCKET_CONNECT_TIMEOUT_MS = 2_200L
        private const val OS_FALLBACK_GRACE_MS = 950L
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var settingsRepository: SettingsRepository
    private lateinit var overlayManager: HeyMelodyOverlayManager

    @Volatile private var a2dpProxy: BluetoothA2dp? = null
    @Volatile private var headsetProxy: BluetoothHeadset? = null

    @Volatile private var activeSocket: BluetoothSocket? = null
    @Volatile private var activeAddress: String? = null
    @Volatile private var activeDeviceInfo: SonyDeviceInfo? = null
    @Volatile private var currentBattery = BatteryState()
    @Volatile private var sessionCounter = 0

    @Volatile private var latestSettings = PopupSettings()
    @Volatile private var settingsLoaded = false

    @Volatile private var lastPopupAddress: String? = null
    @Volatile private var lastPopupElapsedMs: Long = 0L
    @Volatile private var popupShownForAddress: String? = null

    @Volatile private var nextSeq = 1

    private val cachedUuidByAddress = ConcurrentHashMap<String, UUID>()
    private val cachedSchemeByAddress = ConcurrentHashMap<String, String>()
    private val cachedSonyInfoByAddress = ConcurrentHashMap<String, SonyDeviceInfo>()

    private val commandMutex = Mutex()
    private var ackChannel = Channel<Int>(Channel.CONFLATED)

    private var batteryQueryJob: Job? = null
    private var osFallbackJob: Job? = null
    private var disconnectJob: Job? = null
    private var connectWakeLock: PowerManager.WakeLock? = null
    private var bluetoothReceiverRegistered = false
    private var startedForeground = false
    private var explicitlyStopped = false

    private val profileListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            when (profile) {
                BluetoothProfile.A2DP -> a2dpProxy = proxy as? BluetoothA2dp
                BluetoothProfile.HEADSET -> headsetProxy = proxy as? BluetoothHeadset
            }
            if (activeAddress == null) {
                checkAlreadyConnectedDevice(showPopup = false)
            }
        }

        override fun onServiceDisconnected(profile: Int) {
            when (profile) {
                BluetoothProfile.A2DP -> a2dpProxy = null
                BluetoothProfile.HEADSET -> headsetProxy = null
            }
        }
    }

    private val bluetoothReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                BluetoothDevice.ACTION_ACL_CONNECTED -> {
                    val device = extractDevice(intent) ?: return
                    onHeadsetConnected(device, triggerPopup = true)
                }
                BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED,
                BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED -> {
                    val state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)
                    val device = extractDevice(intent) ?: return
                    when (state) {
                        BluetoothProfile.STATE_CONNECTED -> onHeadsetConnected(device, triggerPopup = true)
                        BluetoothProfile.STATE_CONNECTING -> onHeadsetConnected(device, triggerPopup = false)
                        BluetoothProfile.STATE_DISCONNECTED -> {
                            val current = activeAddress
                            if (current != null && current == device.address) {
                                scheduleDisconnectCheck(device, "Tai nghe Sony đã ngắt kết nối")
                            }
                        }
                    }
                }
                ACTION_BT_BATTERY_LEVEL_CHANGED -> {
                    val device = extractDevice(intent) ?: return
                    val level = intent.getIntExtra(EXTRA_BT_BATTERY_LEVEL, -1)
                    if (level in 0..100) {
                        onOsBatteryChanged(device, level)
                    }
                }
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                    val device = extractDevice(intent) ?: return
                    val current = activeAddress
                    if (current == device.address || (current == null && identifySonyHeadphone(device) != null)) {
                        scheduleDisconnectCheck(device, "Tai nghe Sony đã ngắt kết nối")
                    }
                }
                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                    if (state == BluetoothAdapter.STATE_OFF || state == BluetoothAdapter.STATE_TURNING_OFF) {
                        clearConnectedDevice("Bluetooth đã tắt")
                    }
                }
            }
        }
    }

    // --- Fast persistent cache for UUID & winning Sony protocol scheme ---

    private fun loadFastCache(address: String) {
        if (cachedUuidByAddress.containsKey(address) && cachedSchemeByAddress.containsKey(address)) return
        val prefs = getSharedPreferences(FAST_CACHE_PREFS, Context.MODE_PRIVATE)
        if (!cachedUuidByAddress.containsKey(address)) {
            prefs.getString("uuid_$address", null)?.let { raw ->
                runCatching { UUID.fromString(raw) }.getOrNull()?.let { cachedUuidByAddress[address] = it }
            }
        }
        if (!cachedSchemeByAddress.containsKey(address)) {
            prefs.getString("scheme_$address", null)?.let { cachedSchemeByAddress[address] = it }
        }
    }

    private fun saveCachedUuid(address: String, uuid: UUID) {
        cachedUuidByAddress[address] = uuid
        getSharedPreferences(FAST_CACHE_PREFS, Context.MODE_PRIVATE)
            .edit().putString("uuid_$address", uuid.toString()).apply()
    }

    private fun saveCachedScheme(address: String, scheme: String) {
        if (cachedSchemeByAddress[address] == scheme) return
        cachedSchemeByAddress[address] = scheme
        getSharedPreferences(FAST_CACHE_PREFS, Context.MODE_PRIVATE)
            .edit().putString("scheme_$address", scheme).apply()
    }

    private fun acquireWakeLock() {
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

    private fun releaseWakeLock() {
        runCatching { connectWakeLock?.let { if (it.isHeld) it.release() } }
    }

    // --- Service Lifecycle ---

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

        // Bind official Bluetooth profile proxies (HeyMelody-style reliable connection awareness)
        val adapter = (getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
        runCatching { adapter?.getProfileProxy(this, profileListener, BluetoothProfile.A2DP) }
        runCatching { adapter?.getProfileProxy(this, profileListener, BluetoothProfile.HEADSET) }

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
        }
        ContextCompat.registerReceiver(
            this,
            bluetoothReceiver,
            filter,
            ContextCompat.RECEIVER_EXPORTED,
        )
        bluetoothReceiverRegistered = true

        checkAlreadyConnectedDevice(showPopup = false)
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
                        onHeadsetConnected(device, triggerPopup = true)
                    } else {
                        serviceScope.launch {
                            latestSettings = settingsRepository.settings.first()
                            settingsLoaded = true
                            onHeadsetConnected(device, triggerPopup = true)
                        }
                    }
                } else {
                    checkAlreadyConnectedDevice(showPopup = true)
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
                refreshActiveBatteryNow()
            }
            ACTION_STOP_SERVICE -> {
                explicitlyStopped = true
                SettingsRepository.setMonitorEnabledSync(applicationContext, false)
                cancelRestartAlarm()
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                explicitlyStopped = false
                if (SettingsRepository.isMonitorEnabledSync(applicationContext) == null) {
                    SettingsRepository.setMonitorEnabledSync(applicationContext, true)
                }
                updateNotification(
                    activeDeviceInfo?.let { info ->
                        if (currentBattery.hasAnyData) formatNotificationBattery(info, currentBattery)
                        else info.displayName
                    } ?: "Đang chờ kết nối tai nghe Sony",
                )
                if (activeAddress == null) {
                    checkAlreadyConnectedDevice(showPopup = false)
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
        if (shouldKeepServiceAlive()) {
            scheduleRestartAlarm(delayMs = 1_200L)
        }
    }

    override fun onDestroy() {
        val shouldRestart = shouldKeepServiceAlive()
        sessionCounter++
        if (bluetoothReceiverRegistered) {
            runCatching { unregisterReceiver(bluetoothReceiver) }
            bluetoothReceiverRegistered = false
        }
        val adapter = (getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
        runCatching { a2dpProxy?.let { adapter?.closeProfileProxy(BluetoothProfile.A2DP, it) } }
        runCatching { headsetProxy?.let { adapter?.closeProfileProxy(BluetoothProfile.HEADSET, it) } }
        a2dpProxy = null
        headsetProxy = null

        if (startedForeground) {
            clearConnectedDevice(if (explicitlyStopped) "Dịch vụ nền đã dừng" else "Đang chờ kết nối tai nghe Sony")
            startedForeground = false
        }
        releaseWakeLock()
        BudsStateRepository.setServiceRunning(false)
        serviceScope.cancel()
        if (shouldRestart) {
            scheduleRestartAlarm(delayMs = 1_500L)
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun scheduleRestartAlarm(delayMs: Long) {
        runCatching {
            val am = getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val pi = PendingIntent.getForegroundService(
                applicationContext,
                RESTART_REQUEST_CODE,
                Intent(applicationContext, BudsMonitorService::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            am.setAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + delayMs,
                pi,
            )
        }
    }

    private fun cancelRestartAlarm() {
        runCatching {
            val am = getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val pi = PendingIntent.getForegroundService(
                applicationContext,
                RESTART_REQUEST_CODE,
                Intent(applicationContext, BudsMonitorService::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE,
            ) ?: return
            am.cancel(pi)
            pi.cancel()
        }
    }

    // --- HeyMelody-style Instant Connect & One-Shot Battery Query ---

    private fun onHeadsetConnected(device: BluetoothDevice, triggerPopup: Boolean) {
        val info = identifySonyHeadphone(device) ?: return
        val address = device.address
        acquireWakeLock()
        disconnectJob?.cancel()
        loadFastCache(address)

        val isNewSession = activeAddress != address || activeDeviceInfo == null
        if (isNewSession) {
            activeAddress = address
            activeDeviceInfo = info
            currentBattery = BatteryState()
            popupShownForAddress = null
            BudsStateRepository.setConnected(info, address)
            updateNotification(info.displayName)
        }

        // Read instant OS Bluetooth battery level if available (for over-ear/neckband apply immediately)
        val osLevel = readOsBatteryLevel(device)
        if (osLevel in 0..100 && info.formFactor != SonyFormFactor.TRUE_WIRELESS && !currentBattery.hasAnyData) {
            applyBatteryUpdate(info, BatteryState(single = osLevel, updatedAtMillis = System.currentTimeMillis()))
        }

        // Step 1 (HeyMelody style): Show popup IMMEDIATELY on connect — zero waiting for RFCOMM!
        if (triggerPopup && latestSettings.autoShowOnConnect && popupShownForAddress != address) {
            val now = SystemClock.elapsedRealtime()
            val debounced = address == lastPopupAddress && (now - lastPopupElapsedMs) < POPUP_DEBOUNCE_MS
            if (!debounced) {
                popupShownForAddress = address
                lastPopupAddress = address
                lastPopupElapsedMs = now
                presentPopupSmart(info, currentBattery, isPreview = false)
            }
        }

        // Step 2: Run clean one-shot Sony RFCOMM battery query (does NOT kill state if unavailable!)
        if (activeSocket?.isConnected != true && batteryQueryJob?.isActive != true) {
            startBatteryQuery(device, info)
        }

        // Step 3: If TWS still has no RFCOMM battery after 950ms, fall back gracefully to real OS battery level
        if (!currentBattery.hasAnyData) {
            scheduleOsBatteryFallback(device, info)
        }
    }

    private fun onOsBatteryChanged(device: BluetoothDevice, level: Int) {
        val info = identifySonyHeadphone(device) ?: return
        if (activeAddress != null && activeAddress != device.address) return
        // Prefer exact L/Case/R RFCOMM reading when present
        if (currentBattery.hasAnyEarbudOrCase) return

        val updated = currentBattery.copy(single = level, updatedAtMillis = System.currentTimeMillis())
        applyBatteryUpdate(info, updated)
    }

    private fun scheduleOsBatteryFallback(device: BluetoothDevice, info: SonyDeviceInfo) {
        osFallbackJob?.cancel()
        osFallbackJob = serviceScope.launch {
            delay(OS_FALLBACK_GRACE_MS)
            if (activeAddress != device.address || currentBattery.hasAnyEarbudOrCase) return@launch
            val osLevel = readOsBatteryLevel(device)
            if (osLevel in 0..100 && !currentBattery.hasAnyData) {
                applyBatteryUpdate(
                    info,
                    BatteryState(single = osLevel, updatedAtMillis = System.currentTimeMillis()),
                )
            }
        }
    }

    private fun applyBatteryUpdate(info: SonyDeviceInfo, battery: BatteryState) {
        currentBattery = battery
        BudsStateRepository.updateBattery(battery)
        updateNotification(formatNotificationBattery(info, battery))
        if (overlayManager.isShowing) {
            overlayManager.showOrUpdate(info, battery, latestSettings, isPreview = false)
        }
    }

    private fun startBatteryQuery(device: BluetoothDevice, initialInfo: SonyDeviceInfo) {
        val mySession = ++sessionCounter
        val address = device.address
        batteryQueryJob?.cancel()

        batteryQueryJob = serviceScope.launch {
            val adapter = (getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
            val advertisedUuids = runCatching {
                device.uuids?.map { it.uuid.toString() }.orEmpty()
            }.getOrDefault(emptyList())
            val cachedUuid = cachedUuidByAddress[address]
            val candidateUuids = SonyProtocol.prioritizeUuids(advertisedUuids, cachedUuid)

            if (runCatching { adapter?.isDiscovering == true }.getOrDefault(false)) {
                runCatching { adapter?.cancelDiscovery() }
            }

            // Single clean pass (no 50s retry loop fighting Sony Sound Connect!)
            var opened: BluetoothSocket? = null
            for (uuid in candidateUuids) {
                if (mySession != sessionCounter || !isActive) {
                    releaseWakeLock()
                    return@launch
                }
                opened = tryOpenRfcommSocket(device, uuid, insecure = false)
                    ?: tryOpenRfcommSocket(device, uuid, insecure = true)
                if (opened != null) {
                    saveCachedUuid(address, uuid)
                    break
                }
            }

            releaseWakeLock()
            val socket = opened ?: run {
                // RFCOMM busy (e.g. Sony Sound Connect owns it) — silently use OS battery, NEVER disconnect!
                val osLevel = readOsBatteryLevel(device)
                if (osLevel in 0..100 && !currentBattery.hasAnyEarbudOrCase) {
                    applyBatteryUpdate(
                        activeDeviceInfo ?: initialInfo,
                        BatteryState(single = osLevel, updatedAtMillis = System.currentTimeMillis()),
                    )
                }
                return@launch
            }

            activeSocket = socket
            listenAndQueryRfcomm(socket, device, initialInfo, mySession, address)
        }
    }

    private suspend fun tryOpenRfcommSocket(
        device: BluetoothDevice,
        uuid: UUID,
        insecure: Boolean,
    ): BluetoothSocket? {
        val socket = runCatching {
            if (insecure) device.createInsecureRfcommSocketToServiceRecord(uuid)
            else device.createRfcommSocketToServiceRecord(uuid)
        }.getOrNull() ?: return null

        val watchdog = serviceScope.launch {
            delay(SOCKET_CONNECT_TIMEOUT_MS)
            if (!socket.isConnected) runCatching { socket.close() }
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

    private suspend fun sendCommand(socket: BluetoothSocket, cmd: SonyProtocol.RawCommand): Boolean =
        commandMutex.withLock {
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

    private suspend fun listenAndQueryRfcomm(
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

        // One-shot clean battery + model query (zero recurring polling spam!)
        val queryJob = serviceScope.launch {
            withTimeoutOrNull(INIT_ACK_WAIT_MS) { ackChannel.receive() }
            if (mySession != sessionCounter || !isActive || !socket.isConnected) return@launch
            sendBatteryQueryOnce(socket, address, resolvedInfo.formFactor)
            sendCommand(socket, SonyProtocol.deviceInfoModelCommand())
        }

        // Passive listener for replies & unsolicited battery pushes — closes silently if dropped!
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

            SonyProtocol.parseModelName(frame.payload)?.let { fwModel ->
                val upgraded = SonyDeviceCatalog.identify(
                    rawName = device.name,
                    hasSonyUuid = true,
                    firmwareModelName = fwModel,
                )
                if (upgraded != null) {
                    resolvedInfo = upgraded
                    activeDeviceInfo = upgraded
                    cachedSonyInfoByAddress[address] = upgraded
                    BudsStateRepository.updateDetectedDevice(upgraded)
                    if (overlayManager.isShowing) {
                        overlayManager.showOrUpdate(upgraded, currentBattery, latestSettings, isPreview = false)
                    }
                    if (currentBattery.hasAnyData) {
                        updateNotification(formatNotificationBattery(upgraded, currentBattery))
                    }
                }
                continue
            }

            SonyProtocol.parseBattery(frame.payload, currentBattery)?.let { updated ->
                SonyProtocol.inferBatteryScheme(frame.type, frame.payload)?.let { scheme ->
                    saveCachedScheme(address, scheme)
                }
                osFallbackJob?.cancel()
                val currentInfo = activeDeviceInfo ?: resolvedInfo
                applyBatteryUpdate(currentInfo, updated)
            }
        }

        queryJob.cancel()
        runCatching { socket.close() }
        if (activeSocket === socket) activeSocket = null
        // IMPORTANT: Do NOT mark headset disconnected or dismiss popup when RFCOMM closes!
        // Only a genuine Bluetooth ACL disconnect dismisses the popup.
    }

    private suspend fun sendBatteryQueryOnce(
        socket: BluetoothSocket,
        address: String,
        formFactor: SonyFormFactor?,
    ) {
        val preferSingle = formFactor == SonyFormFactor.OVER_EAR || formFactor == SonyFormFactor.NECKBAND
        val cachedScheme = cachedSchemeByAddress[address]
        val commands = SonyProtocol.batteryCommandSpecs(preferSingle, cachedScheme)
        for (cmd in commands) {
            if (!socket.isConnected) return
            val done = if (preferSingle) {
                currentBattery.single in 0..100
            } else {
                currentBattery.dualStatusReceived && currentBattery.caseStatusReceived
            }
            if (done) return
            sendCommand(socket, cmd)
        }
    }

    private fun refreshActiveBatteryNow() {
        val socket = activeSocket
        val addr = activeAddress
        if (socket != null && socket.isConnected && addr != null) {
            serviceScope.launch {
                val formFactor = activeDeviceInfo?.formFactor
                val cachedScheme = cachedSchemeByAddress[addr]
                val preferSingle = formFactor == SonyFormFactor.OVER_EAR || formFactor == SonyFormFactor.NECKBAND
                val cmds = if (cachedScheme != null) {
                    SonyProtocol.targetedBatteryCommands(preferSingle, cachedScheme)
                } else {
                    SonyProtocol.batteryCommandSpecs(preferSingle, null)
                }
                cmds.forEach { if (socket.isConnected) sendCommand(socket, it) }
            }
        } else {
            checkAlreadyConnectedDevice(showPopup = false, forceQuery = true)
        }
    }

    private fun scheduleDisconnectCheck(device: BluetoothDevice, reason: String) {
        val targetAddr = device.address
        disconnectJob?.cancel()
        disconnectJob = serviceScope.launch {
            delay(DISCONNECT_DEBOUNCE_MS)
            if (isDeviceConnected(device)) return@launch
            if (activeAddress == null || activeAddress == targetAddr) {
                clearConnectedDevice(reason)
            }
        }
    }

    @Synchronized
    private fun clearConnectedDevice(reason: String) {
        sessionCounter++
        disconnectJob?.cancel()
        osFallbackJob?.cancel()
        batteryQueryJob?.cancel()
        releaseWakeLock()
        runCatching { activeSocket?.close() }
        activeSocket = null
        activeAddress = null
        activeDeviceInfo = null
        currentBattery = BatteryState()
        popupShownForAddress = null
        lastPopupAddress = null
        lastPopupElapsedMs = 0L
        overlayManager.dismiss()
        clearLockScreenNotification()
        BudsStateRepository.setDisconnected(reason)
        if (!explicitlyStopped) {
            updateNotification("Đang chờ kết nối tai nghe Sony")
        }
    }

    private fun checkAlreadyConnectedDevice(showPopup: Boolean, forceQuery: Boolean = false) {
        serviceScope.launch {
            if (!settingsLoaded) {
                latestSettings = settingsRepository.settings.first()
                settingsLoaded = true
            }
            val btManager = getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager ?: return@launch
            val adapter = btManager.adapter ?: return@launch
            if (!adapter.isEnabled) return@launch

            val match = findConnectedSonyDevice(btManager, adapter) ?: return@launch
            val (device, info) = match
            if (forceQuery) {
                batteryQueryJob?.cancel()
                runCatching { activeSocket?.close() }
                activeSocket = null
            }
            onHeadsetConnected(device, triggerPopup = showPopup)
            if (activeAddress == device.address && activeDeviceInfo == null) {
                activeDeviceInfo = info
            }
        }
    }

    private fun findConnectedSonyDevice(
        btManager: BluetoothManager,
        adapter: BluetoothAdapter,
    ): Pair<BluetoothDevice, SonyDeviceInfo>? {
        val proxyDevices = runCatching {
            (a2dpProxy?.connectedDevices.orEmpty() + headsetProxy?.connectedDevices.orEmpty())
        }.getOrDefault(emptyList())
        val managerDevices = runCatching {
            btManager.getConnectedDevices(BluetoothProfile.A2DP) +
                btManager.getConnectedDevices(BluetoothProfile.HEADSET)
        }.getOrDefault(emptyList())

        for (device in (proxyDevices + managerDevices).distinctBy { it.address }) {
            identifySonyHeadphone(device)?.let { return device to it }
        }
        for (device in runCatching { adapter.bondedDevices.orEmpty() }.getOrDefault(emptySet())) {
            if (isDeviceAclConnected(device)) {
                identifySonyHeadphone(device)?.let { return device to it }
            }
        }
        return null
    }

    private fun isDeviceConnected(device: BluetoothDevice): Boolean {
        val addr = device.address
        if (runCatching { a2dpProxy?.connectedDevices?.any { it.address == addr } == true }.getOrDefault(false)) {
            return true
        }
        if (runCatching { headsetProxy?.connectedDevices?.any { it.address == addr } == true }.getOrDefault(false)) {
            return true
        }
        val btManager = getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        if (btManager != null) {
            val connected = runCatching {
                btManager.getConnectedDevices(BluetoothProfile.A2DP).any { it.address == addr } ||
                    btManager.getConnectedDevices(BluetoothProfile.HEADSET).any { it.address == addr }
            }.getOrDefault(false)
            if (connected) return true
        }
        return isDeviceAclConnected(device)
    }

    private fun isDeviceAclConnected(device: BluetoothDevice): Boolean {
        return runCatching {
            device.javaClass.getMethod("isConnected").invoke(device) as? Boolean ?: false
        }.getOrDefault(false)
    }

    private fun readOsBatteryLevel(device: BluetoothDevice): Int {
        return runCatching {
            (device.javaClass.getMethod("getBatteryLevel").invoke(device) as? Int)
                ?.takeIf { it in 0..100 } ?: -1
        }.getOrDefault(-1)
    }

    private fun identifySonyHeadphone(device: BluetoothDevice): SonyDeviceInfo? {
        cachedSonyInfoByAddress[device.address]?.let { return it }
        SonyDeviceCatalog.identify(rawName = device.name, hasSonyUuid = false)?.let {
            cachedSonyInfoByAddress[device.address] = it
            return it
        }
        val uuidStrings = runCatching { device.uuids?.map { it.uuid.toString() }.orEmpty() }.getOrDefault(emptyList())
        if (!SonyProtocol.hasSonyServiceUuid(uuidStrings)) return null
        return SonyDeviceCatalog.identify(rawName = device.name, hasSonyUuid = true)?.also {
            cachedSonyInfoByAddress[device.address] = it
        }
    }

    // --- Popup Presentation ---

    private fun showPreviewInstant(settings: PopupSettings) {
        val preset = SonyDeviceCatalog.previewPresets.firstOrNull {
            it.modelCode.equals(settings.previewModelCode, ignoreCase = true)
        } ?: SonyDeviceCatalog.previewPresets.first()
        val previewBattery = if (preset.formFactor == SonyFormFactor.TRUE_WIRELESS) {
            BatteryState(
                left = 88,
                right = 92,
                case = 65,
                caseCharging = true,
                dualStatusReceived = true,
                caseStatusReceived = true,
                updatedAtMillis = System.currentTimeMillis(),
            )
        } else {
            BatteryState(single = 84, updatedAtMillis = System.currentTimeMillis())
        }
        presentPopupSmart(preset, previewBattery, isPreview = true)
    }

    private fun presentPopupSmart(deviceInfo: SonyDeviceInfo, battery: BatteryState, isPreview: Boolean) {
        if (isDeviceLockedOrScreenOff()) {
            showLockScreenPopup(deviceInfo, isPreview)
        } else {
            overlayManager.showOrUpdate(deviceInfo, battery, latestSettings, isPreview = isPreview)
        }
    }

    private fun isDeviceLockedOrScreenOff(): Boolean {
        val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
        return km?.isKeyguardLocked == true || pm?.isInteractive == false
    }

    private fun showLockScreenPopup(deviceInfo: SonyDeviceInfo, isPreview: Boolean) {
        val popupIntent = Intent(this, LockScreenPopupActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_NO_ANIMATION,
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
            .setContentText("Đang hiển thị mức pin tai nghe Sony")
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setCategory(Notification.CATEGORY_CALL)
            .setFullScreenIntent(fullScreenPending, true)
            .setContentIntent(fullScreenPending)
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify(POPUP_NOTIFICATION_ID, notif) }
    }

    private fun clearLockScreenNotification() {
        runCatching { getSystemService(NotificationManager::class.java)?.cancel(POPUP_NOTIFICATION_ID) }
    }

    // --- Notifications & Utils ---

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
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Theo dõi pin tai nghe Sony", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Giữ dịch vụ theo dõi tai nghe Sony luôn chạy nền ổn định"
                    setSound(null, null)
                    enableVibration(false)
                    setShowBadge(false)
                },
            )
            nm.createNotificationChannel(
                NotificationChannel(POPUP_CHANNEL_ID, "Popup màn hình khóa Sony", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Cho phép thẻ Popup Sony hiển thị tức thì trên màn hình khóa"
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                    setSound(null, null)
                    enableVibration(false)
                },
            )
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
            getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, buildNotification(text))
        }
    }
}
