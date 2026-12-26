package com.example.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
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

    private var connectionJob: Job? = null
    private var pollingJob: Job? = null
    private var latestSettings = PopupSettings()
    private var currentBattery = BatteryState()
    private var activeDeviceInfo: SonyDeviceInfo? = null
    private var popupShownInCurrentSession = false

    private val bluetoothReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                BluetoothDevice.ACTION_ACL_CONNECTED -> {
                    val device = extractDevice(intent) ?: return
                    val info = identifySonyHeadphone(device) ?: return
                    popupShownInCurrentSession = false
                    connectToDevice(device, info, retries = 6)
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
                addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            }
        )

        checkAlreadyConnectedDevice()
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
                val socket = activeSocket
                if (socket != null && socket.isConnected) {
                    serviceScope.launch {
                        requestBatteryOnce(socket)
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
        currentBattery = BatteryState()
        activeDeviceInfo = initialInfo

        connectionJob = serviceScope.launch {
            BudsStateRepository.setConnecting(initialInfo, device.address)
            updateNotification("Đang kết nối ${initialInfo.displayName}…")

            val adapter = (getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

            for (attempt in 0 until retries) {
                if (mySession != sessionCounter || !isActive) return@launch
                delay(if (attempt == 0) 1200L else 2400L)

                for (uuid in SonyProtocol.ALL_SONY_UUIDS) {
                    if (mySession != sessionCounter || !isActive) return@launch
                    var socket: BluetoothSocket? = null
                    try {
                        runCatching { adapter?.cancelDiscovery() }
                        socket = device.createRfcommSocketToServiceRecord(uuid)
                        socket.connect()
                        activeSocket = socket
                        BudsStateRepository.setConnected(initialInfo, device.address)
                        runSession(socket, device.name, initialInfo, mySession)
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
                delay(35_000L)
                requestBatteryOnce(socket)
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
                // Hỏi tên model thật từ firmware trước (nhận diện đúng kể cả khi người dùng đã đổi tên Bluetooth)
                runCatching {
                    out.write(SonyProtocol.deviceInfoModelRequest(1))
                    out.flush()
                    delay(120L)
                }
                requestBatteryOnce(socket)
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
            }
        }

        if (mySession == sessionCounter) {
            closeConnection("Mất kết nối RFCOMM với tai nghe Sony")
        }
    }

    private suspend fun requestBatteryOnce(socket: BluetoothSocket) {
        runCatching {
            val out = socket.outputStream
            SonyProtocol.batteryRequests(1).forEach { cmd ->
                out.write(cmd)
                out.flush()
                delay(150L)
            }
        }
    }

    private fun closeConnection(reason: String) {
        pollingJob?.cancel()
        connectionJob?.cancel()
        runCatching { activeSocket?.close() }
        activeSocket = null
        currentBattery = BatteryState()
        activeDeviceInfo = null
        popupShownInCurrentSession = false
        overlayManager.dismiss()
        BudsStateRepository.setDisconnected(reason)
        updateNotification("Đang chờ kết nối tai nghe Sony")
    }

    private fun formatNotificationBattery(info: SonyDeviceInfo, bat: BatteryState): String {
        return if (info.formFactor == SonyFormFactor.TRUE_WIRELESS) {
            val l = if (bat.left in 0..100) "L ${bat.left}%" else "L --"
            val c = if (bat.case in 0..100) "Hộp ${bat.case}%" else "Hộp --"
            val r = if (bat.right in 0..100) "R ${bat.right}%" else "R --"
            "${info.displayName}: $l • $c • $r"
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

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Theo dõi pin tai nghe Sony",
                NotificationManager.IMPORTANCE_MIN,
            ).apply {
                description = "Tự động nhận diện và hiển thị Popup pin cho mọi tai nghe không dây Sony"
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
            .setContentTitle("Sony Buds")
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
        runCatching { unregisterReceiver(bluetoothReceiver) }
        closeConnection("Dịch vụ nền đã dừng")
        BudsStateRepository.setServiceRunning(false)
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
