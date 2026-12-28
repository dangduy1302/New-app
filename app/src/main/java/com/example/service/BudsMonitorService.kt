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
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var settingsRepository: SettingsRepository
    private lateinit var overlayManager: HeyMelodyOverlayManager

    @Volatile
    private var activeSocket: BluetoothSocket? = null

    @Volatile
    private var sessionCounter = 0

    private val writeLock = Any()

    private var connectionJob: Job? = null
    private var pollingJob: Job? = null
    private var watchdogJob: Job? = null
    private var yieldReleaseJob: Job? = null
    private var latestSettings = PopupSettings()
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
    private var popupShownInCurrentSession = false

    private val bluetoothReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                BluetoothDevice.ACTION_ACL_CONNECTED -> {
                    val device = extractDevice(intent) ?: return
                    val info = identifySonyHeadphone(device) ?: return
                    handleDeviceConnectedEvent(device, info)
                }
                BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED,
                BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED -> {
                    val state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, BluetoothProfile.STATE_DISCONNECTED)
                    val device = extractDevice(intent) ?: return
                    if (state == BluetoothProfile.STATE_CONNECTED) {
                        val info = identifySonyHeadphone(device) ?: return
                        handleDeviceConnectedEvent(device, info)
                    }
                }
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                    val device = extractDevice(intent) ?: return
                    val currentAddress = activeDeviceAddress ?: releasedForAddress ?: BudsStateRepository.state.value.connectedDeviceAddress
                    val isActive = currentAddress != null && currentAddress == device.address
                    if (isActive || identifySonyHeadphone(device) != null) {
                        // Tránh ngắt nhầm khi profile còn sống hoặc thiết bị vẫn đang kết nối ACL
                        if (!isDeviceAclConnected(device)) {
                            sessionCounter++
                            releasedForAddress = null
                            closeConnection("Tai nghe Sony đã ngắt kết nối")
                        }
                    }
                }
                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                    if (state == BluetoothAdapter.STATE_OFF || state == BluetoothAdapter.STATE_TURNING_OFF) {
                        sessionCounter++
                        releasedForAddress = null
                        closeConnection("Bluetooth đã tắt")
                    } else if (state == BluetoothAdapter.STATE_ON) {
                        checkAlreadyConnectedDevice()
                    }
                }
            }
        }
    }

    private fun handleDeviceConnectedEvent(device: BluetoothDevice, info: SonyDeviceInfo) {
        val addr = device.address
        // Nếu đã đọc xong & chủ động nhường kênh cho Sony Sound Connect thì không mở lại RFCOMM trên event trùng
        if (latestSettings.yieldToSoundConnect && releasedForAddress == addr) {
            return
        }
        // Bỏ qua sự kiện trùng (ACL + A2DP + HFP cùng nổ) nếu đang kết nối hoặc đã kết nối đúng thiết bị này
        if (activeDeviceAddress == addr && activeSocket?.isConnected == true) {
            if (!popupShownInCurrentSession) {
                activeSocket?.let { sock ->
                    serviceScope.launch { requestBatteryOnce(sock) }
                }
            }
            return
        }
        if (connectingDeviceAddress == addr && connectionJob?.isActive == true) {
            return
        }
        releasedForAddress = null
        popupShownInCurrentSession = false
        connectToDevice(device, info, retries = 8)
    }

    override fun onCreate() {
        super.onCreate()
        settingsRepository = SettingsRepository(applicationContext)
        overlayManager = HeyMelodyOverlayManager(applicationContext)

        createNotificationChannel()
        startForeground(
            NOTIFICATION_ID,
            buildNotification("Đang chờ kết nối tai nghe Sony")
        )

        BudsStateRepository.setServiceRunning(true)

        serviceScope.launch {
            settingsRepository.settings.collect { latestSettings = it }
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

        checkAlreadyConnectedDevice()
        startConnectionWatchdog()
    }

    private fun startConnectionWatchdog() {
        watchdogJob?.cancel()
        watchdogJob = serviceScope.launch {
            while (isActive) {
                delay(10_000L)
                // Không chiếm lại RFCOMM nếu người dùng đang bật chế độ nhường kênh cho Sony Sound Connect
                if (latestSettings.yieldToSoundConnect && releasedForAddress != null) continue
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
                    val settings = settingsRepository.settings.first()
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
                releasedForAddress = null
                val socket = activeSocket
                if (socket != null && socket.isConnected) {
                    serviceScope.launch {
                        requestBatteryOnce(socket)
                    }
                } else {
                    checkAlreadyConnectedDevice()
                }
            }
            ACTION_YIELD_MODE_CHANGED -> {
                serviceScope.launch {
                    val settings = settingsRepository.settings.first()
                    latestSettings = settings
                    if (settings.yieldToSoundConnect) {
                        val addr = activeDeviceAddress ?: connectingDeviceAddress
                        releaseSocketForSoundConnect(addr)
                    } else {
                        yieldReleaseJob?.cancel()
                        yieldReleaseScheduled = false
                        releasedForAddress = null
                        if (activeSocket?.isConnected != true) {
                            checkAlreadyConnectedDevice()
                        } else {
                            activeSocket?.let { requestBatteryOnce(it) }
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

    private fun checkAlreadyConnectedDevice() {
        serviceScope.launch {
            val settings = settingsRepository.settings.first()
            latestSettings = settings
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

    private fun identifySonyHeadphone(device: BluetoothDevice): SonyDeviceInfo? {
        val uuidStrings = runCatching {
            device.uuids?.map { it.uuid.toString() }.orEmpty()
        }.getOrDefault(emptyList())
        val hasSonyUuid = SonyProtocol.hasSonyServiceUuid(uuidStrings)
        return SonyDeviceCatalog.identify(
            rawName = device.name,
            hasSonyUuid = hasSonyUuid,
        )
    }

    private fun isDeviceAclConnected(device: BluetoothDevice): Boolean {
        return runCatching {
            val method = device.javaClass.getMethod("isConnected")
            method.invoke(device) as? Boolean ?: false
        }.getOrDefault(false)
    }

    private fun connectToDevice(device: BluetoothDevice, initialInfo: SonyDeviceInfo, retries: Int) {
        val mySession = ++sessionCounter
        connectionJob?.cancel()
        pollingJob?.cancel()
        yieldReleaseJob?.cancel()
        yieldReleaseScheduled = false
        closeSocketQuietly(activeSocket)
        activeSocket = null
        currentBattery = BatteryState()
        activeDeviceInfo = initialInfo
        activeDeviceAddress = device.address
        connectingDeviceAddress = device.address

        connectionJob = serviceScope.launch {
            BudsStateRepository.setConnecting(initialInfo, device.address)
            updateNotification("Đang kết nối ${initialInfo.displayName}…")

            val adapter = (getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

            for (attempt in 0 until retries) {
                if (mySession != sessionCounter || !isActive) return@launch
                if (latestSettings.yieldToSoundConnect && releasedForAddress == device.address) return@launch
                if (attempt > 0 && !isDeviceAclConnected(device)) {
                    break
                }
                delay(if (attempt == 0) 900L else 1800L)

                var openedSession = false
                for (uuid in SonyProtocol.ALL_SONY_UUIDS) {
                    if (mySession != sessionCounter || !isActive) return@launch
                    if (latestSettings.yieldToSoundConnect && releasedForAddress == device.address) return@launch
                    val socket = openRfcommSocket(adapter, device, uuid) ?: continue
                    if (mySession != sessionCounter || !isActive ||
                        (latestSettings.yieldToSoundConnect && releasedForAddress == device.address)
                    ) {
                        closeSocketQuietly(socket)
                        return@launch
                    }
                    try {
                        activeSocket = socket
                        connectingDeviceAddress = null
                        BudsStateRepository.setConnected(initialInfo, device.address)
                        runSession(socket, device.name, initialInfo, mySession)
                        openedSession = true
                        break
                    } catch (_: IOException) {
                        closeSocketQuietly(socket)
                        if (activeSocket === socket) activeSocket = null
                        if (mySession != sessionCounter ||
                            (latestSettings.yieldToSoundConnect && releasedForAddress == device.address)
                        ) {
                            return@launch
                        }
                    } catch (_: SecurityException) {
                        connectingDeviceAddress = null
                        BudsStateRepository.setError("Thiếu quyền Bluetooth để kết nối RFCOMM.")
                        return@launch
                    }
                }

                // Nếu đã nhả kênh cho Sound Connect thì dừng tuyệt đối, không retry nữa
                if (mySession != sessionCounter ||
                    (latestSettings.yieldToSoundConnect && releasedForAddress == device.address)
                ) {
                    return@launch
                }

                // Nếu phiên kết thúc sớm mà chưa nhận được gói pin nào và tai nghe vẫn kết nối -> thử lại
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
                activeDeviceAddress = null
                BudsStateRepository.setDisconnected(
                    "Không mở được kênh RFCOMM với ${initialInfo.displayName} (hãy tạm đóng Sony Sound Connect nếu đang chạy)."
                )
                updateNotification("Đang chờ kết nối tai nghe Sony")
            }
        }
    }

    private fun openRfcommSocket(
        adapter: BluetoothAdapter?,
        device: BluetoothDevice,
        uuid: java.util.UUID,
    ): BluetoothSocket? {
        runCatching { adapter?.cancelDiscovery() }
        // Ưu tiên secure RFCOMM, nếu lỗi thử insecure RFCOMM (ổn định hơn trên một số bản ROM Android)
        val secure = runCatching {
            device.createRfcommSocketToServiceRecord(uuid).also { it.connect() }
        }.getOrNull()
        if (secure != null) return secure

        return runCatching {
            device.createInsecureRfcommSocketToServiceRecord(uuid).also { it.connect() }
        }.getOrNull()
    }

    private suspend fun runSession(
        socket: BluetoothSocket,
        rawBtName: String?,
        initialInfo: SonyDeviceInfo,
        mySession: Int,
    ) {
        val out = socket.outputStream
        val inp = socket.inputStream
        var resolvedInfo = initialInfo

        writePacket(out, SonyProtocol.init())

        var requested = false
        var pollSeq = 1
        pollingJob?.cancel()
        yieldReleaseJob?.cancel()
        if (!latestSettings.yieldToSoundConnect) {
            pollingJob = serviceScope.launch {
                while (mySession == sessionCounter && isActive && socket.isConnected) {
                    if (latestSettings.yieldToSoundConnect) break
                    delay(if (overlayManager.isShowing) 3_000L else 6_000L)
                    requestBatteryOnce(socket, pollSeq++)
                }
            }
        }

        while (mySession == sessionCounter && serviceScope.isActive) {
            val frame = SonyProtocol.readFrame(inp) ?: break
            if (frame.type != SonyProtocol.TYPE_ACK && frame.type != -1) {
                runCatching { writePacket(out, SonyProtocol.ack(frame.seq)) }
            }
            if (!requested) {
                requested = true
                // Hỏi tên model thật từ firmware trước (nhận diện đúng kể cả khi người dùng đã đổi tên Bluetooth)
                runCatching {
                    writePacket(out, SonyProtocol.deviceInfoModelRequest(1))
                    delay(120L)
                }
                requestBatteryOnce(socket, pollSeq++)
            }

            // Kiểm tra phản hồi tên model từ firmware Sony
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

                if (latestSettings.autoShowOnConnect && (!popupShownInCurrentSession || overlayManager.isShowing)) {
                    popupShownInCurrentSession = true
                    overlayManager.showOrUpdate(
                        deviceInfo = currentInfo,
                        battery = updated,
                        settings = latestSettings,
                        isPreview = false,
                    )
                }

                // Chế độ nhường kênh cho Sony Sound Connect: chỉ lên lịch nhả 1 lần (~900ms sau gói pin đầu tiên)
                // để tránh các gói phản hồi liên tiếp kéo dài thời gian giữ kênh Bluetooth
                if (latestSettings.yieldToSoundConnect && !yieldReleaseScheduled) {
                    yieldReleaseScheduled = true
                    yieldReleaseJob?.cancel()
                    yieldReleaseJob = serviceScope.launch {
                        delay(900L)
                        if (mySession == sessionCounter && latestSettings.yieldToSoundConnect) {
                            releaseSocketForSoundConnect(activeDeviceAddress)
                        }
                    }
                }
            }
        }

        if (mySession == sessionCounter && currentBattery.hasAnyData && releasedForAddress == null) {
            closeConnection("Mất kết nối RFCOMM với tai nghe Sony")
        }
    }

    private fun closeSocketQuietly(socket: BluetoothSocket?) {
        if (socket == null) return
        runCatching { socket.inputStream?.close() }
        runCatching { socket.outputStream?.close() }
        runCatching { socket.close() }
    }

    private fun releaseSocketForSoundConnect(address: String?) {
        // Tăng sessionCounter TRƯỚC khi đóng socket để luồng đọc / vòng retry dừng ngay lập tức,
        // tuyệt đối không tự mở lại UUID V2/ALT chiếm chỗ của Sony Sound Connect
        sessionCounter++
        pollingJob?.cancel()
        yieldReleaseJob?.cancel()
        yieldReleaseScheduled = false
        connectionJob?.cancel()
        releasedForAddress = address
        val sock = activeSocket
        activeSocket = null
        connectingDeviceAddress = null
        closeSocketQuietly(sock)
        val info = activeDeviceInfo
        if (info != null && currentBattery.hasAnyData) {
            updateNotification(formatNotificationBattery(info, currentBattery) + " • Đã nhường kênh")
        }
    }

    private fun writePacket(out: java.io.OutputStream, data: ByteArray) {
        synchronized(writeLock) {
            out.write(data)
            out.flush()
        }
    }

    private suspend fun requestBatteryOnce(socket: BluetoothSocket, startSeq: Int = 1) {
        runCatching {
            val out = socket.outputStream
            SonyProtocol.batteryRequests(startSeq).forEach { cmd ->
                writePacket(out, cmd)
                delay(100L)
            }
        }
    }

    private fun closeConnection(reason: String) {
        pollingJob?.cancel()
        connectionJob?.cancel()
        runCatching { activeSocket?.close() }
        activeSocket = null
        activeDeviceAddress = null
        connectingDeviceAddress = null
        currentBattery = BatteryState()
        activeDeviceInfo = null
        popupShownInCurrentSession = false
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
