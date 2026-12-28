package com.example.service

import android.annotation.SuppressLint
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
import android.os.Build
import android.os.IBinder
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

@SuppressLint("MissingPermission")
class BudsMonitorService : Service() {

    companion object {
        const val ACTION_SHOW_PREVIEW = "com.example.sonybuds.ACTION_SHOW_PREVIEW"
        const val ACTION_REFRESH_BATTERY = "com.example.sonybuds.ACTION_REFRESH_BATTERY"
        const val ACTION_STOP_SERVICE = "com.example.sonybuds.ACTION_STOP_SERVICE"
        const val ACTION_YIELD_MODE_CHANGED = "com.example.sonybuds.ACTION_YIELD_MODE_CHANGED"

        private const val CHANNEL_ID = "sony_buds_monitor"
        private const val NOTIFICATION_ID = 1001
        private const val PREFS_YIELD = "sony_buds_yield_state"
        private const val KEY_YIELDED_ADDRESS = "yielded_address"
        private const val KEY_YIELDED_AT_MS = "yielded_at_ms"
        private const val KEY_LAST_SONY_ADDRESS = "last_sony_address"

        // Thời gian chờ ngắn để tai nghe Sony kết thúc đợt gửi và xả sạch bộ đệm MDR trước khi đóng RFCOMM
        private const val YIELD_DRAIN_COMPLETE_MS = 350L
        private const val YIELD_DRAIN_PARTIAL_MS = 650L
        private const val YIELD_MAX_SESSION_MS = 5_500L
        private const val YIELD_STALE_RECONNECT_MS = 4_000L
        // Tránh nháy 2 tai khi BAT_CASE về trước BAT_DUAL
        private const val POPUP_WAIT_BUD_FALLBACK_MS = 450L
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var settingsRepository: SettingsRepository
    private lateinit var overlayManager: HeyMelodyOverlayManager

    @Volatile
    private var activeSocket: BluetoothSocket? = null

    @Volatile
    private var connectingSocket: BluetoothSocket? = null

    @Volatile
    private var sessionCounter = 0

    private val writeLock = Any()

    private var connectionJob: Job? = null
    private var pollingJob: Job? = null
    private var batteryRequestJob: Job? = null
    private var watchdogJob: Job? = null
    private var yieldReleaseJob: Job? = null
    private var yieldTimeoutJob: Job? = null
    private var popupDelayJob: Job? = null

    @Volatile
    private var latestSettings = PopupSettings()
    @Volatile
    private var settingsLoaded = false
    private var currentBattery = BatteryState()
    private var activeDeviceInfo: SonyDeviceInfo? = null
    @Volatile
    private var activeDeviceAddress: String? = null
    @Volatile
    private var connectingDeviceAddress: String? = null
    @Volatile
    private var releasedForAddress: String? = null
    @Volatile
    private var yieldReleaseScheduled = false
    @Volatile
    private var isReleasingSocket = false
    private var popupShownInCurrentSession = false

    private val yieldPrefs by lazy {
        applicationContext.getSharedPreferences(PREFS_YIELD, Context.MODE_PRIVATE)
    }

    @Volatile
    private var lastSocketOpenedAtMs = 0L

    private fun saveYieldedAddress(address: String?) {
        releasedForAddress = address
        runCatching {
            val editor = yieldPrefs.edit()
            if (address == null) {
                editor.remove(KEY_YIELDED_ADDRESS).remove(KEY_YIELDED_AT_MS).apply()
            } else {
                editor.putString(KEY_YIELDED_ADDRESS, address)
                    .putLong(KEY_YIELDED_AT_MS, System.currentTimeMillis())
                    .apply()
            }
        }
    }

    private fun loadYieldedAddress(): String? =
        runCatching { yieldPrefs.getString(KEY_YIELDED_ADDRESS, null) }.getOrNull()

    private fun loadYieldedAtMs(): Long =
        runCatching { yieldPrefs.getLong(KEY_YIELDED_AT_MS, 0L) }.getOrDefault(0L)

    private fun saveLastSonyAddress(address: String?) {
        if (address.isNullOrBlank()) return
        runCatching { yieldPrefs.edit().putString(KEY_LAST_SONY_ADDRESS, address).apply() }
    }

    private fun loadLastSonyAddress(): String? =
        runCatching { yieldPrefs.getString(KEY_LAST_SONY_ADDRESS, null) }.getOrNull()

    private val bluetoothReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                BluetoothDevice.ACTION_ACL_CONNECTED -> {
                    val device = extractDevice(intent) ?: return
                    val info = identifySonyHeadphone(device)
                    if (info != null) {
                        handleDeviceConnectedEvent(device, info, isFreshAclConnect = true)
                    } else {
                        // Một số ROM Android bắn ACL_CONNECTED khi name/uuids chưa kịp nạp -> thử nhận diện lại sau 550ms
                        serviceScope.launch {
                            delay(550L)
                            val retryInfo = identifySonyHeadphone(device) ?: return@launch
                            handleDeviceConnectedEvent(device, retryInfo, isFreshAclConnect = true)
                        }
                    }
                }
                BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED,
                BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED -> {
                    val state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, BluetoothProfile.STATE_DISCONNECTED)
                    val device = extractDevice(intent) ?: return
                    if (state == BluetoothProfile.STATE_CONNECTED) {
                        val info = identifySonyHeadphone(device) ?: return
                        handleDeviceConnectedEvent(device, info, isFreshAclConnect = false)
                    }
                }
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                    val device = extractDevice(intent) ?: return
                    val currentAddress = activeDeviceAddress ?: releasedForAddress ?: BudsStateRepository.state.value.connectedDeviceAddress
                    val isActive = currentAddress != null && currentAddress == device.address
                    if (isActive || identifySonyHeadphone(device) != null) {
                        if (!isDeviceAclConnected(device)) {
                            sessionCounter++
                            saveYieldedAddress(null)
                            isReleasingSocket = false
                            closeConnection("Tai nghe Sony đã ngắt kết nối")
                        }
                    }
                }
                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                    if (state == BluetoothAdapter.STATE_OFF || state == BluetoothAdapter.STATE_TURNING_OFF) {
                        sessionCounter++
                        saveYieldedAddress(null)
                        isReleasingSocket = false
                        closeConnection("Bluetooth đã tắt")
                    } else if (state == BluetoothAdapter.STATE_ON) {
                        checkAlreadyConnectedDevice()
                    }
                }
            }
        }
    }

    private fun handleDeviceConnectedEvent(
        device: BluetoothDevice,
        info: SonyDeviceInfo,
        isFreshAclConnect: Boolean,
    ) {
        serviceScope.launch {
            val settings = ensureSettingsLoaded()
            val addr = device.address
            saveLastSonyAddress(addr)

            val savedYield = releasedForAddress ?: loadYieldedAddress()
            val yieldedElapsed = System.currentTimeMillis() - loadYieldedAtMs()
            val isStaleYieldFromPriorConnection = isFreshAclConnect &&
                savedYield == addr &&
                yieldedElapsed > YIELD_STALE_RECONNECT_MS

            // Nếu đây là lần kết nối Bluetooth vật lý mới (sau khi tháo/đóng hộp), xóa cờ nhường cũ để hiện popup 10/10
            if (isStaleYieldFromPriorConnection) {
                saveYieldedAddress(null)
            } else if (settings.yieldToSoundConnect && savedYield == addr) {
                releasedForAddress = addr
                return@launch
            }

            // Nếu ACL vừa nối lại thực sự nhưng socket cũ bị treo lâu (>4s) thì đóng socket cũ và nối lại
            val socketAgeMs = System.currentTimeMillis() - lastSocketOpenedAtMs
            val hasHealthySocket = activeDeviceAddress == addr &&
                activeSocket?.isConnected == true &&
                !(isFreshAclConnect && socketAgeMs > 4_000L)

            if (hasHealthySocket) {
                if (!popupShownInCurrentSession) {
                    activeSocket?.let { sock ->
                        requestBatteryMinimal(sock, yieldMode = settings.yieldToSoundConnect, formFactor = info.formFactor)
                    }
                }
                return@launch
            }
            if (connectingDeviceAddress == addr && connectionJob?.isActive == true && !isFreshAclConnect) {
                return@launch
            }
            saveYieldedAddress(null)
            isReleasingSocket = false
            popupShownInCurrentSession = false
            val maxRetries = if (settings.yieldToSoundConnect) 4 else 8
            connectToDevice(device, info, retries = maxRetries)
        }
    }

    private suspend fun ensureSettingsLoaded(): PopupSettings {
        if (settingsLoaded) return latestSettings
        return settingsRepository.settings.first().also {
            latestSettings = it
            settingsLoaded = true
        }
    }

    override fun onCreate() {
        super.onCreate()
        settingsRepository = SettingsRepository(applicationContext)
        overlayManager = HeyMelodyOverlayManager(applicationContext)
        releasedForAddress = loadYieldedAddress()

        createNotificationChannel()
        startForeground(
            NOTIFICATION_ID,
            buildNotification("Đang chờ kết nối tai nghe Sony")
        )

        BudsStateRepository.setServiceRunning(true)

        serviceScope.launch {
            settingsRepository.settings.collect {
                latestSettings = it
                settingsLoaded = true
            }
        }

        registerReceiver(
            bluetoothReceiver,
            IntentFilter().apply {
                addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
                addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
                addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
                addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
                addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            }
        )

        serviceScope.launch {
            val settings = ensureSettingsLoaded()
            // Nếu không bật Nhường kênh thì xóa cờ nhường cũ
            if (!settings.yieldToSoundConnect) {
                saveYieldedAddress(null)
            }
            checkAlreadyConnectedDevice()
        }
        startConnectionWatchdog()
    }

    private fun startConnectionWatchdog() {
        watchdogJob?.cancel()
        watchdogJob = serviceScope.launch {
            while (isActive) {
                delay(10_000L)
                val settings = ensureSettingsLoaded()
                // Không bao giờ quét lại để chiếm kênh nếu đang bật Nhường kênh và đã từng nhả/thất bại cho thiết bị này
                if (settings.yieldToSoundConnect && (releasedForAddress != null || loadYieldedAddress() != null)) continue
                if (isReleasingSocket) continue
                val alreadyConnected = activeSocket?.isConnected == true
                val isConnecting = connectionJob?.isActive == true
                if (!alreadyConnected && !isConnecting) {
                    checkAlreadyConnectedDevice()
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_SHOW_PREVIEW -> {
                serviceScope.launch {
                    val settings = ensureSettingsLoaded()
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
                            caseCharging = false,
                            updatedAtMillis = System.currentTimeMillis(),
                        )
                    } else {
                        BatteryState(
                            single = 84,
                            singleCharging = false,
                            updatedAtMillis = System.currentTimeMillis(),
                        )
                    }
                    overlayManager.showOrUpdate(
                        deviceInfo = preset,
                        battery = previewBattery,
                        settings = settings,
                        isPreview = true,
                    )
                }
            }
            ACTION_REFRESH_BATTERY -> {
                serviceScope.launch {
                    val settings = ensureSettingsLoaded()
                    saveYieldedAddress(null)
                    isReleasingSocket = false
                    val socket = activeSocket
                    if (socket != null && socket.isConnected) {
                        val ff = activeDeviceInfo?.formFactor ?: SonyFormFactor.TRUE_WIRELESS
                        requestBatteryMinimal(socket, yieldMode = settings.yieldToSoundConnect, formFactor = ff)
                    } else {
                        checkAlreadyConnectedDevice(forceEvenIfReleased = true)
                    }
                }
            }
            ACTION_YIELD_MODE_CHANGED -> {
                serviceScope.launch {
                    val settings = settingsRepository.settings.first()
                    latestSettings = settings
                    settingsLoaded = true
                    if (settings.yieldToSoundConnect) {
                        val addr = activeDeviceAddress ?: connectingDeviceAddress ?: BudsStateRepository.state.value.connectedDeviceAddress
                        releaseSocketForSoundConnect(addr)
                    } else {
                        yieldReleaseJob?.cancel()
                        yieldTimeoutJob?.cancel()
                        yieldReleaseScheduled = false
                        isReleasingSocket = false
                        saveYieldedAddress(null)
                        if (activeSocket?.isConnected != true) {
                            checkAlreadyConnectedDevice(forceEvenIfReleased = true)
                        } else {
                            activeSocket?.let {
                                val ff = activeDeviceInfo?.formFactor ?: SonyFormFactor.TRUE_WIRELESS
                                requestBatteryMinimal(it, yieldMode = false, formFactor = ff)
                            }
                        }
                    }
                }
            }
            ACTION_STOP_SERVICE -> {
                stopSelf()
            }
        }
        return START_STICKY
    }

    private fun checkAlreadyConnectedDevice(forceEvenIfReleased: Boolean = false) {
        serviceScope.launch {
            val settings = ensureSettingsLoaded()
            val btManager = getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            val adapter = btManager?.adapter ?: return@launch
            if (!adapter.isEnabled) return@launch

            val match = findConnectedSonyDevice(btManager, adapter)
            if (match == null) {
                // Tai nghe không còn kết nối -> dọn cờ nhường kênh cũ để lần kết nối sau hoạt động bình thường
                if (releasedForAddress != null || loadYieldedAddress() != null) {
                    saveYieldedAddress(null)
                }
                return@launch
            }
            val savedYield = releasedForAddress ?: loadYieldedAddress()
            if (!forceEvenIfReleased && settings.yieldToSoundConnect && savedYield == match.first.address) {
                releasedForAddress = savedYield
                return@launch
            }
            if (isReleasingSocket) return@launch
            val maxRetries = if (settings.yieldToSoundConnect) 2 else 3
            connectToDevice(match.first, match.second, retries = maxRetries)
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
        val uuidStrings = runCatching {
            device.uuids?.map { it.uuid.toString() }.orEmpty()
        }.getOrDefault(emptyList())
        val hasSonyUuid = SonyProtocol.hasSonyServiceUuid(uuidStrings)
        val identified = SonyDeviceCatalog.identify(
            rawName = device.name,
            hasSonyUuid = hasSonyUuid,
        )
        if (identified != null) return identified
        // Fallback nếu ROM Android tạm trả null name/uuids cho đúng địa chỉ tai nghe Sony đã nhận diện trước đó
        val cachedAddr = loadLastSonyAddress()
        if (cachedAddr != null && cachedAddr == device.address) {
            return SonyDeviceCatalog.identify(
                rawName = device.name ?: "Sony Headphones",
                hasSonyUuid = true,
            )
        }
        return null
    }

    private fun isDeviceAclConnected(device: BluetoothDevice): Boolean {
        return runCatching {
            val method = device.javaClass.getMethod("isConnected")
            method.invoke(device) as? Boolean ?: false
        }.getOrDefault(false)
    }

    private fun shouldStopForYield(deviceAddress: String, mySession: Int): Boolean {
        return mySession != sessionCounter ||
            isReleasingSocket ||
            (latestSettings.yieldToSoundConnect && releasedForAddress == deviceAddress)
    }

    private fun connectToDevice(device: BluetoothDevice, initialInfo: SonyDeviceInfo, retries: Int) {
        val mySession = ++sessionCounter
        connectionJob?.cancel()
        pollingJob?.cancel()
        batteryRequestJob?.cancel()
        yieldReleaseJob?.cancel()
        yieldTimeoutJob?.cancel()
        popupDelayJob?.cancel()
        yieldReleaseScheduled = false
        isReleasingSocket = false
        closeSocketQuietly(connectingSocket)
        connectingSocket = null
        closeSocketQuietly(activeSocket)
        activeSocket = null
        currentBattery = BatteryState()
        activeDeviceInfo = initialInfo
        activeDeviceAddress = device.address
        connectingDeviceAddress = device.address

        connectionJob = serviceScope.launch {
            val settings = ensureSettingsLoaded()
            if (shouldStopForYield(device.address, mySession)) return@launch

            BudsStateRepository.setConnecting(initialInfo, device.address)
            updateNotification("Đang kết nối ${initialInfo.displayName}…")

            val adapter = (getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
            val uuidList = if (settings.yieldToSoundConnect) {
                // Ở chế độ nhường kênh chỉ thử 2 UUID chính để không spam đá văng Sony Sound Connect
                listOf(SonyProtocol.SONY_UUID, SonyProtocol.SONY_UUID_V2)
            } else {
                SonyProtocol.ALL_SONY_UUIDS
            }

            for (attempt in 0 until retries) {
                if (!isActive || shouldStopForYield(device.address, mySession)) return@launch
                if (attempt > 0 && !isDeviceAclConnected(device)) {
                    break
                }
                delay(if (attempt == 0) 650L else 1100L + attempt * 300L)
                if (!isActive || shouldStopForYield(device.address, mySession)) return@launch

                var openedSession = false
                for (uuid in uuidList) {
                    if (!isActive || shouldStopForYield(device.address, mySession)) return@launch
                    val socket = openRfcommSocket(adapter, device, uuid, mySession) ?: continue
                    if (!isActive || shouldStopForYield(device.address, mySession)) {
                        closeSocketQuietly(socket)
                        return@launch
                    }
                    try {
                        activeSocket = socket
                        lastSocketOpenedAtMs = System.currentTimeMillis()
                        connectingDeviceAddress = null
                        BudsStateRepository.setConnected(initialInfo, device.address)
                        runSession(socket, device.name, initialInfo, mySession, settings.yieldToSoundConnect)
                        openedSession = true
                        break
                    } catch (_: IOException) {
                        closeSocketQuietly(socket)
                        if (activeSocket === socket) activeSocket = null
                        if (shouldStopForYield(device.address, mySession)) {
                            return@launch
                        }
                    } catch (_: SecurityException) {
                        closeSocketQuietly(socket)
                        if (activeSocket === socket) activeSocket = null
                        connectingDeviceAddress = null
                        BudsStateRepository.setError("Thiếu quyền Bluetooth để kết nối RFCOMM.")
                        return@launch
                    }
                }

                if (shouldStopForYield(device.address, mySession)) {
                    return@launch
                }

                if (openedSession) {
                    if (currentBattery.hasAnyData || mySession != sessionCounter || !isDeviceAclConnected(device)) {
                        return@launch
                    }
                    closeSocketQuietly(activeSocket)
                    activeSocket = null
                    connectingDeviceAddress = device.address
                }
            }

            if (mySession == sessionCounter && releasedForAddress != device.address) {
                connectingDeviceAddress = null
                if (settings.yieldToSoundConnect) {
                    // Không mở được kênh -> nhiều khả năng Sony Sound Connect đang giữ kênh; ghi nhận nhường để không đá app Sony
                    saveYieldedAddress(device.address)
                    BudsStateRepository.setDisconnected("Đã nhường kênh cho Sony Sound Connect")
                    updateNotification("${initialInfo.displayName} • Đã nhường kênh")
                } else {
                    activeDeviceAddress = null
                    BudsStateRepository.setDisconnected(
                        "Không mở được kênh RFCOMM với ${initialInfo.displayName} (hãy tạm đóng Sony Sound Connect nếu đang chạy)."
                    )
                    updateNotification("Đang chờ kết nối tai nghe Sony")
                }
            }
        }
    }

    private fun openRfcommSocket(
        adapter: BluetoothAdapter?,
        device: BluetoothDevice,
        uuid: java.util.UUID,
        mySession: Int,
    ): BluetoothSocket? {
        if (shouldStopForYield(device.address, mySession)) return null
        if (runCatching { adapter?.isDiscovering == true }.getOrDefault(false)) {
            runCatching { adapter?.cancelDiscovery() }
        }

        val secure = tryConnectSocket(device, uuid, secure = true, mySession = mySession)
        if (secure != null) return secure

        if (shouldStopForYield(device.address, mySession)) return null
        return tryConnectSocket(device, uuid, secure = false, mySession = mySession)
    }

    private fun tryConnectSocket(
        device: BluetoothDevice,
        uuid: java.util.UUID,
        secure: Boolean,
        mySession: Int,
    ): BluetoothSocket? {
        val candidate = runCatching {
            if (secure) {
                device.createRfcommSocketToServiceRecord(uuid)
            } else {
                device.createInsecureRfcommSocketToServiceRecord(uuid)
            }
        }.getOrNull() ?: return null

        connectingSocket = candidate
        return try {
            candidate.connect()
            if (shouldStopForYield(device.address, mySession)) {
                closeSocketQuietly(candidate)
                null
            } else {
                candidate
            }
        } catch (_: Exception) {
            closeSocketQuietly(candidate)
            null
        } finally {
            if (connectingSocket === candidate) {
                connectingSocket = null
            }
        }
    }

    private suspend fun runSession(
        socket: BluetoothSocket,
        rawBtName: String?,
        initialInfo: SonyDeviceInfo,
        mySession: Int,
        yieldEnabledAtStart: Boolean,
    ) {
        val out = socket.outputStream
        val inp = socket.inputStream
        var resolvedInfo = initialInfo

        writePacket(out, SonyProtocol.init())

        var requested = false
        var pollSeq = 1
        pollingJob?.cancel()
        yieldReleaseJob?.cancel()
        yieldTimeoutJob?.cancel()

        // Giới hạn cứng thời gian giữ kênh ở chế độ Nhường kênh để readFrame không bao giờ treo giữ RFCOMM
        if (yieldEnabledAtStart || latestSettings.yieldToSoundConnect) {
            yieldTimeoutJob = serviceScope.launch {
                delay(YIELD_MAX_SESSION_MS)
                if (mySession == sessionCounter && latestSettings.yieldToSoundConnect && !isReleasingSocket) {
                    releaseSocketForSoundConnect(activeDeviceAddress)
                }
            }
        } else {
            pollingJob = serviceScope.launch {
                while (mySession == sessionCounter && isActive && socket.isConnected) {
                    if (latestSettings.yieldToSoundConnect || isReleasingSocket) break
                    delay(if (overlayManager.isShowing) 3_000L else 6_000L)
                    if (latestSettings.yieldToSoundConnect || isReleasingSocket) break
                    requestBatteryMinimal(socket, yieldMode = false, formFactor = resolvedInfo.formFactor, startSeq = pollSeq++)
                }
            }
        }

        while (mySession == sessionCounter && !isReleasingSocket && serviceScope.isActive) {
            val frame = SonyProtocol.readFrame(inp) ?: break
            if (mySession != sessionCounter || isReleasingSocket) break

            if (frame.type != SonyProtocol.TYPE_ACK && frame.type != -1) {
                runCatching { writePacket(out, SonyProtocol.ack(frame.seq)) }
            }
            if (!requested) {
                requested = true
                val needModelLookup = !latestSettings.yieldToSoundConnect ||
                    initialInfo.modelCode.equals("SONY-GENERIC", ignoreCase = true)
                batteryRequestJob?.cancel()
                batteryRequestJob = serviceScope.launch {
                    if (needModelLookup && !isReleasingSocket && mySession == sessionCounter) {
                        runCatching {
                            writePacket(out, SonyProtocol.deviceInfoModelRequest(1))
                            delay(80L)
                        }
                    }
                    if (!isReleasingSocket && mySession == sessionCounter) {
                        requestBatteryMinimal(
                            socket = socket,
                            yieldMode = latestSettings.yieldToSoundConnect,
                            formFactor = resolvedInfo.formFactor,
                            startSeq = pollSeq++,
                        )
                    }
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
                    BudsStateRepository.updateDetectedDevice(upgraded)
                    if (currentBattery.hasAnyData && overlayManager.isShowing) {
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

                if (latestSettings.autoShowOnConnect) {
                    val hasBudLevel = currentInfo.formFactor != SonyFormFactor.TRUE_WIRELESS ||
                        updated.left in 0..100 || updated.right in 0..100

                    if (hasBudLevel || popupShownInCurrentSession || overlayManager.isShowing) {
                        popupDelayJob?.cancel()
                        popupDelayJob = null
                        if (!popupShownInCurrentSession || overlayManager.isShowing) {
                            popupShownInCurrentSession = true
                            overlayManager.showOrUpdate(
                                deviceInfo = currentInfo,
                                battery = updated,
                                settings = latestSettings,
                                isPreview = false,
                            )
                        }
                    } else if (popupDelayJob == null) {
                        // Chờ tối đa 450ms nếu gói Case về trước gói L/R để tuyệt đối không nháy layout 2 tai
                        popupDelayJob = serviceScope.launch {
                            delay(POPUP_WAIT_BUD_FALLBACK_MS)
                            if (mySession == sessionCounter && !popupShownInCurrentSession && currentBattery.hasAnyData) {
                                popupShownInCurrentSession = true
                                overlayManager.showOrUpdate(
                                    deviceInfo = activeDeviceInfo ?: currentInfo,
                                    battery = currentBattery,
                                    settings = latestSettings,
                                    isPreview = false,
                                )
                            }
                        }
                    }
                }

                if (latestSettings.yieldToSoundConnect) {
                    val hasCompleteBattery = if (currentInfo.formFactor == SonyFormFactor.TRUE_WIRELESS) {
                        val hasBud = updated.left in 0..100 || updated.right in 0..100
                        val hasCase = updated.case in 0..100
                        hasBud && hasCase
                    } else {
                        updated.primarySingleLevel in 0..100
                    }

                    if (hasCompleteBattery) {
                        scheduleYieldRelease(mySession, YIELD_DRAIN_COMPLETE_MS, forceReset = true)
                    } else if (!yieldReleaseScheduled) {
                        scheduleYieldRelease(mySession, YIELD_DRAIN_PARTIAL_MS, forceReset = false)
                    }
                }
            }
        }

        if (mySession == sessionCounter && currentBattery.hasAnyData && releasedForAddress == null && !isReleasingSocket) {
            closeConnection("Mất kết nối RFCOMM với tai nghe Sony")
        }
    }

    /**
     * Ở chế độ Nhường kênh, chỉ gửi lệnh V2 tối thiểu (0x10) đúng theo kiểu tai nghe để không spam firmware Sony;
     * chỉ fallback sang V1 (0x22) nếu sau 450ms chưa có bất kỳ dữ liệu pin nào.
     */
    private suspend fun requestBatteryMinimal(
        socket: BluetoothSocket,
        yieldMode: Boolean,
        formFactor: SonyFormFactor,
        startSeq: Int = 1,
    ) {
        if (!yieldMode) {
            runCatching {
                val out = socket.outputStream
                SonyProtocol.batteryRequests(startSeq).forEach { cmd ->
                    if (isReleasingSocket) return@forEach
                    writePacket(out, cmd)
                    delay(70L)
                }
            }
            return
        }

        runCatching {
            val out = socket.outputStream
            var s = startSeq
            val targets = if (formFactor == SonyFormFactor.TRUE_WIRELESS) {
                intArrayOf(0x09, 0x0A) // Dual L/R + Case
            } else {
                intArrayOf(0x00) // Single WH/WI/MDR
            }
            for (t in targets) {
                if (isReleasingSocket) break
                writePacket(out, SonyProtocol.build(SonyProtocol.TYPE_CMD2, s++ and 1, byteArrayOf(0x10, t.toByte())))
                delay(65L)
            }
            if (!isReleasingSocket && !currentBattery.hasAnyData) {
                delay(420L)
                if (!isReleasingSocket && !currentBattery.hasAnyData) {
                    for (t in targets) {
                        if (isReleasingSocket) break
                        writePacket(out, SonyProtocol.build(SonyProtocol.TYPE_CMD1, s++ and 1, byteArrayOf(0x22, t.toByte())))
                        delay(65L)
                    }
                }
            }
        }
    }

    private fun scheduleYieldRelease(mySession: Int, delayMs: Long, forceReset: Boolean) {
        if (!forceReset && yieldReleaseScheduled) return
        yieldReleaseScheduled = true
        if (forceReset) {
            batteryRequestJob?.cancel()
            batteryRequestJob = null
        }
        yieldReleaseJob?.cancel()
        yieldReleaseJob = serviceScope.launch {
            delay(delayMs)
            if (mySession == sessionCounter && latestSettings.yieldToSoundConnect) {
                releaseSocketForSoundConnect(activeDeviceAddress)
            }
        }
    }

    private fun closeSocketQuietly(socket: BluetoothSocket?) {
        if (socket == null) return
        synchronized(writeLock) {
            runCatching { socket.outputStream?.flush() }
            runCatching { socket.inputStream?.close() }
            runCatching { socket.outputStream?.close() }
            runCatching { socket.close() }
        }
    }

    private fun releaseSocketForSoundConnect(address: String?) {
        isReleasingSocket = true
        sessionCounter++
        pollingJob?.cancel()
        pollingJob = null
        batteryRequestJob?.cancel()
        batteryRequestJob = null
        yieldReleaseJob?.cancel()
        yieldReleaseJob = null
        yieldTimeoutJob?.cancel()
        yieldTimeoutJob = null
        yieldReleaseScheduled = false
        connectionJob?.cancel()
        connectionJob = null

        val addr = address ?: activeDeviceAddress ?: connectingDeviceAddress
        saveYieldedAddress(addr)

        val pendingSock = connectingSocket
        connectingSocket = null
        val sock = activeSocket
        activeSocket = null
        connectingDeviceAddress = null

        closeSocketQuietly(pendingSock)
        closeSocketQuietly(sock)

        isReleasingSocket = false

        val info = activeDeviceInfo
        if (info != null && currentBattery.hasAnyData) {
            updateNotification(formatNotificationBattery(info, currentBattery) + " • Đã nhường kênh")
        }
    }

    private fun writePacket(out: java.io.OutputStream, data: ByteArray) {
        if (isReleasingSocket) return
        synchronized(writeLock) {
            if (isReleasingSocket) return
            out.write(data)
            out.flush()
        }
    }

    private fun closeConnection(reason: String) {
        pollingJob?.cancel()
        batteryRequestJob?.cancel()
        yieldReleaseJob?.cancel()
        yieldTimeoutJob?.cancel()
        popupDelayJob?.cancel()
        popupDelayJob = null
        connectionJob?.cancel()
        closeSocketQuietly(connectingSocket)
        connectingSocket = null
        closeSocketQuietly(activeSocket)
        activeSocket = null
        activeDeviceAddress = null
        connectingDeviceAddress = null
        currentBattery = BatteryState()
        activeDeviceInfo = null
        popupShownInCurrentSession = false
        yieldReleaseScheduled = false
        overlayManager.dismiss()
        BudsStateRepository.setDisconnected(reason)
        updateNotification("Đang chờ kết nối tai nghe Sony")
    }

    private fun formatNotificationBattery(info: SonyDeviceInfo, bat: BatteryState): String {
        return if (info.formFactor == SonyFormFactor.TRUE_WIRELESS) {
            val l = if (bat.left in 0..100) "L ${bat.left}%${if (bat.leftCharging) " ⚡" else ""}" else "L --"
            val c = if (bat.case in 0..100) "Case ${bat.case}%${if (bat.caseCharging) " ⚡" else ""}" else "Case --"
            val r = if (bat.right in 0..100) "R ${bat.right}%${if (bat.rightCharging) " ⚡" else ""}" else "R --"
            "${info.displayName}: $l • $c • $r"
        } else {
            val lvl = bat.primarySingleLevel
            val txt = if (lvl in 0..100) "$lvl%" else "--"
            val chg = if (bat.primarySingleCharging && lvl in 0..100) " ⚡" else ""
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

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Theo dõi pin tai nghe Sony",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "Tự động nhận diện và hiển thị Popup pin cho mọi tai nghe không dây Sony"
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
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
        watchdogJob?.cancel()
        runCatching { unregisterReceiver(bluetoothReceiver) }
        closeConnection("Dịch vụ nền đã dừng")
        BudsStateRepository.setServiceRunning(false)
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
