package com.example.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.Application
import android.app.NotificationManager
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.bluetooth.BatteryState
import com.example.bluetooth.SonyDeviceCatalog
import com.example.bluetooth.SonyDeviceInfo
import com.example.bluetooth.SonyFormFactor
import com.example.bluetooth.SonyProtocol
import com.example.data.BudsLiveState
import com.example.data.BudsStateRepository
import com.example.data.PopupPosition
import com.example.data.PopupSettings
import com.example.data.PopupThemeMode
import com.example.data.SettingsRepository
import com.example.overlay.HeyMelodyOverlayManager
import com.example.service.BudsMonitorService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PermissionStatus(
    val hasBluetoothConnect: Boolean = false,
    val hasOverlayPermission: Boolean = false,
    val hasNotificationPermission: Boolean = true,
    val ignoringBatteryOptimizations: Boolean = false,
    val canUseFullScreenIntent: Boolean = true,
) {
    val allCoreGranted: Boolean
        get() = hasBluetoothConnect && hasOverlayPermission

    val allDeepGranted: Boolean
        get() = allCoreGranted && hasNotificationPermission && ignoringBatteryOptimizations && canUseFullScreenIntent

    val totalCount: Int
        get() {
            var total = 2 // Overlay + Battery optimization
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) total += 1 // Bluetooth
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) total += 1 // Notification
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) total += 1 // Full-screen intent
            return total
        }

    val grantedCount: Int
        get() {
            var granted = 0
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && hasBluetoothConnect) granted += 1
            if (hasOverlayPermission) granted += 1
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && hasNotificationPermission) granted += 1
            if (ignoringBatteryOptimizations) granted += 1
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && canUseFullScreenIntent) granted += 1
            return granted
        }
}

data class PairedDeviceInfo(
    val rawName: String,
    val address: String,
    val sonyInfo: SonyDeviceInfo?,
    val isConnectedNow: Boolean,
) {
    val isSonyHeadphone: Boolean
        get() = sonyInfo != null
}

private data class EnvSnapshot(
    val permissions: PermissionStatus = PermissionStatus(),
    val bluetoothEnabled: Boolean = false,
    val pairedDevices: List<PairedDeviceInfo> = emptyList(),
)

data class MainUiState(
    val liveState: BudsLiveState = BudsLiveState(),
    val settings: PopupSettings = PopupSettings(),
    val permissions: PermissionStatus = PermissionStatus(),
    val bluetoothEnabled: Boolean = false,
    val pairedDevices: List<PairedDeviceInfo> = emptyList(),
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val settingsRepository = SettingsRepository(appContext)
    private val overlayManager = HeyMelodyOverlayManager(appContext)

    private val envTrigger = MutableStateFlow(0)

    // Optimistic in-memory override so toggles/theme/chips respond in 0ms without waiting on DataStore I/O
    private val optimisticSettings = MutableStateFlow<PopupSettings?>(null)

    init {
        viewModelScope.launch {
            var checkedAutoStart = false
            settingsRepository.settings.collect { persisted ->
                val currentOpt = optimisticSettings.value
                if (currentOpt == null || currentOpt == persisted) {
                    optimisticSettings.value = persisted
                }
                if (!checkedAutoStart) {
                    checkedAutoStart = true
                    val syncEnabled = SettingsRepository.isMonitorEnabledSync(appContext)
                    val shouldStart = syncEnabled != false && (syncEnabled == true || persisted.monitorEnabled || syncEnabled == null)
                    if (shouldStart && !BudsStateRepository.state.value.serviceRunning && readPermissions().hasBluetoothConnect) {
                        startMonitorService()
                    }
                }
            }
        }
    }

    // Runs expensive Bluetooth Binder + Reflection + Regex strictly on Dispatchers.IO and ONLY when envTrigger bumps
    private val envSnapshotFlow: StateFlow<EnvSnapshot> = envTrigger
        .map {
            val perms = readPermissions()
            val (btEnabled, bonded) = readBluetoothEnvironment(perms.hasBluetoothConnect)
            EnvSnapshot(
                permissions = perms,
                bluetoothEnabled = btEnabled,
                pairedDevices = bonded,
            )
        }
        .flowOn(Dispatchers.IO)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = EnvSnapshot(),
        )

    private val effectiveSettingsFlow: StateFlow<PopupSettings> = combine(
        settingsRepository.settings,
        optimisticSettings,
    ) { persisted, optimistic ->
        optimistic ?: persisted
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = PopupSettings(),
    )

    val uiState: StateFlow<MainUiState> = combine(
        BudsStateRepository.state,
        effectiveSettingsFlow,
        envSnapshotFlow,
    ) { live, settings, env ->
        MainUiState(
            liveState = live,
            settings = settings,
            permissions = env.permissions,
            bluetoothEnabled = env.bluetoothEnabled,
            pairedDevices = env.pairedDevices,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = MainUiState(),
    )

    fun refreshEnvironment() {
        envTrigger.update { it + 1 }
    }

    fun refreshAndGetPermissions(): PermissionStatus {
        val perms = readPermissions()
        envTrigger.update { it + 1 }
        return perms
    }

    private fun readPermissions(): PermissionStatus {
        val hasBt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        val hasNotif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        val hasOverlay = Settings.canDrawOverlays(appContext)

        val powerManager = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val ignoringBattery = runCatching {
            powerManager?.isIgnoringBatteryOptimizations(appContext.packageName) ?: false
        }.getOrDefault(false)

        val canFullScreen = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val nm = appContext.getSystemService(NotificationManager::class.java)
            runCatching { nm?.canUseFullScreenIntent() ?: true }.getOrDefault(true)
        } else {
            true
        }

        return PermissionStatus(
            hasBluetoothConnect = hasBt,
            hasOverlayPermission = hasOverlay,
            hasNotificationPermission = hasNotif,
            ignoringBatteryOptimizations = ignoringBattery,
            canUseFullScreenIntent = canFullScreen,
        )
    }

    @SuppressLint("MissingPermission")
    private fun readBluetoothEnvironment(
        hasBtPermission: Boolean,
    ): Pair<Boolean, List<PairedDeviceInfo>> {
        val btManager = appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val adapter = btManager?.adapter ?: return false to emptyList()
        val enabled = runCatching { adapter.isEnabled }.getOrDefault(false)
        if (!hasBtPermission || !enabled) {
            return enabled to emptyList()
        }

        val devices = runCatching {
            adapter.bondedDevices.orEmpty().map { dev ->
                val devName = dev.name ?: "Thiết bị không tên"
                val uuids = runCatching {
                    dev.uuids?.map { it.uuid.toString() }.orEmpty()
                }.getOrDefault(emptyList())
                val sonyInfo = SonyDeviceCatalog.identify(
                    rawName = devName,
                    hasSonyUuid = SonyProtocol.hasSonyServiceUuid(uuids),
                )
                PairedDeviceInfo(
                    rawName = devName,
                    address = dev.address ?: "",
                    sonyInfo = sonyInfo,
                    isConnectedNow = isDeviceConnected(dev),
                )
            }.sortedWith(
                compareByDescending<PairedDeviceInfo> { it.isSonyHeadphone }
                    .thenByDescending { it.isConnectedNow }
                    .thenBy { it.sonyInfo?.displayName ?: it.rawName }
            )
        }.getOrDefault(emptyList())

        return enabled to devices
    }

    private fun isDeviceConnected(device: BluetoothDevice): Boolean {
        return runCatching {
            val method = device.javaClass.getMethod("isConnected")
            method.invoke(device) as? Boolean ?: false
        }.getOrDefault(false)
    }

    fun startMonitorService() {
        val perms = readPermissions()
        if (!perms.hasBluetoothConnect) {
            BudsStateRepository.setError("Cần cấp quyền Bluetooth trước khi bật dịch vụ nền.")
            refreshEnvironment()
            return
        }
        SettingsRepository.setMonitorEnabledSync(appContext, true)
        viewModelScope.launch(Dispatchers.IO) { settingsRepository.setMonitorEnabled(true) }
        val intent = Intent(appContext, BudsMonitorService::class.java)
        runCatching {
            ContextCompat.startForegroundService(appContext, intent)
        }.onFailure {
            BudsStateRepository.setError("Không thể khởi động dịch vụ nền.")
        }
    }

    fun stopMonitorService() {
        SettingsRepository.setMonitorEnabledSync(appContext, false)
        viewModelScope.launch(Dispatchers.IO) { settingsRepository.setMonitorEnabled(false) }
        if (!uiState.value.liveState.serviceRunning) return
        val intent = Intent(appContext, BudsMonitorService::class.java).apply {
            action = BudsMonitorService.ACTION_STOP_SERVICE
        }
        runCatching { appContext.startService(intent) }
    }

    fun refreshBattery(): Boolean {
        val perms = readPermissions()
        if (!perms.hasBluetoothConnect) {
            refreshEnvironment()
            return false
        }
        val intent = Intent(appContext, BudsMonitorService::class.java).apply {
            action = BudsMonitorService.ACTION_REFRESH_BATTERY
        }
        runCatching {
            if (uiState.value.liveState.serviceRunning) {
                appContext.startService(intent)
            } else {
                ContextCompat.startForegroundService(appContext, intent)
            }
        }
        refreshEnvironment()
        return true
    }

    fun resolvePreviewDevice(state: MainUiState = uiState.value): SonyDeviceInfo {
        state.liveState.detectedDevice?.let { return it }
        return SonyDeviceCatalog.previewPresets.firstOrNull {
            it.modelCode.equals(state.settings.previewModelCode, ignoreCase = true)
        } ?: SonyDeviceCatalog.previewPresets.first()
    }

    fun resolvePreviewBattery(device: SonyDeviceInfo, state: MainUiState = uiState.value): BatteryState {
        if (state.liveState.battery.hasAnyData && state.liveState.detectedDevice?.modelCode == device.modelCode) {
            return state.liveState.battery
        }
        return if (device.formFactor == SonyFormFactor.TRUE_WIRELESS) {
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
    }

    fun triggerSystemPopupPreview(overrideDevice: SonyDeviceInfo? = null): Boolean {
        if (!Settings.canDrawOverlays(appContext)) return false
        val state = uiState.value
        val device = overrideDevice ?: resolvePreviewDevice(state)
        val bat = resolvePreviewBattery(device, state)
        val isRealData = state.liveState.battery.hasAnyData &&
            state.liveState.detectedDevice?.modelCode == device.modelCode &&
            overrideDevice == null

        overlayManager.showOrUpdate(
            deviceInfo = device,
            battery = bat,
            settings = state.settings,
            isPreview = !isRealData,
        )
        return true
    }

    private inline fun updateSettingOptimistically(
        crossinline transform: (PopupSettings) -> PopupSettings,
        crossinline persist: suspend () -> Unit,
    ) {
        optimisticSettings.update { current ->
            transform(current ?: uiState.value.settings)
        }
        viewModelScope.launch(Dispatchers.IO) { persist() }
    }

    fun setThemeMode(mode: PopupThemeMode) {
        val updated = uiState.value.settings.copy(themeMode = mode)
        updateSettingOptimistically(
            transform = { it.copy(themeMode = mode) },
            persist = { settingsRepository.setThemeMode(mode) },
        )
        if (overlayManager.isShowing) {
            overlayManager.refreshTheme(updated)
        }
    }

    fun setAutoDismissSeconds(seconds: Int) {
        updateSettingOptimistically(
            transform = { it.copy(autoDismissSeconds = seconds) },
            persist = { settingsRepository.setAutoDismissSeconds(seconds) },
        )
    }

    fun setPopupPosition(position: PopupPosition) {
        updateSettingOptimistically(
            transform = { it.copy(position = position) },
            persist = { settingsRepository.setPopupPosition(position) },
        )
    }

    fun setAutoShowOnConnect(enabled: Boolean) {
        updateSettingOptimistically(
            transform = { it.copy(autoShowOnConnect = enabled) },
            persist = { settingsRepository.setAutoShowOnConnect(enabled) },
        )
    }

    fun setShowProductImages(show: Boolean) {
        updateSettingOptimistically(
            transform = { it.copy(showProductImages = show) },
            persist = { settingsRepository.setShowProductImages(show) },
        )
    }

    fun setPreviewModelCode(modelCode: String) {
        updateSettingOptimistically(
            transform = { it.copy(previewModelCode = modelCode) },
            persist = { settingsRepository.setPreviewModelCode(modelCode) },
        )
    }
}
