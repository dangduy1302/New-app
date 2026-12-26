package com.example.data

import com.example.bluetooth.BatteryState
import com.example.bluetooth.SonyDeviceInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class ConnectionStatus {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    ERROR,
}

data class BudsLiveState(
    val serviceRunning: Boolean = false,
    val connectionStatus: ConnectionStatus = ConnectionStatus.DISCONNECTED,
    val detectedDevice: SonyDeviceInfo? = null,
    val connectedDeviceAddress: String? = null,
    val battery: BatteryState = BatteryState(),
    val statusDetail: String? = null,
) {
    val connectedDeviceName: String?
        get() = detectedDevice?.displayName
}

object BudsStateRepository {
    private val _state = MutableStateFlow(BudsLiveState())
    val state: StateFlow<BudsLiveState> = _state.asStateFlow()

    private val _lockPopupDismissTick = MutableStateFlow(0)
    val lockPopupDismissTick: StateFlow<Int> = _lockPopupDismissTick.asStateFlow()

    fun setServiceRunning(running: Boolean) {
        _state.update {
            if (!running) {
                it.copy(
                    serviceRunning = false,
                    connectionStatus = ConnectionStatus.DISCONNECTED,
                    statusDetail = null,
                )
            } else {
                it.copy(serviceRunning = true)
            }
        }
    }

    fun setConnecting(deviceInfo: SonyDeviceInfo, address: String?) {
        _state.update {
            it.copy(
                connectionStatus = ConnectionStatus.CONNECTING,
                detectedDevice = deviceInfo,
                connectedDeviceAddress = address ?: it.connectedDeviceAddress,
                battery = BatteryState(),
                statusDetail = null,
            )
        }
    }

    fun setConnected(deviceInfo: SonyDeviceInfo, address: String?) {
        _state.update {
            it.copy(
                connectionStatus = ConnectionStatus.CONNECTED,
                detectedDevice = deviceInfo,
                connectedDeviceAddress = address ?: it.connectedDeviceAddress,
                statusDetail = null,
            )
        }
    }

    fun updateDetectedDevice(deviceInfo: SonyDeviceInfo) {
        _state.update {
            it.copy(detectedDevice = deviceInfo)
        }
    }

    fun updateBattery(battery: BatteryState) {
        _state.update {
            it.copy(
                connectionStatus = ConnectionStatus.CONNECTED,
                battery = battery,
                statusDetail = null,
            )
        }
    }

    fun setDisconnected(detail: String? = null) {
        _lockPopupDismissTick.update { it + 1 }
        _state.update {
            it.copy(
                connectionStatus = ConnectionStatus.DISCONNECTED,
                battery = BatteryState(),
                statusDetail = detail,
            )
        }
    }

    fun setError(detail: String) {
        _state.update {
            it.copy(
                connectionStatus = ConnectionStatus.ERROR,
                statusDetail = detail,
            )
        }
    }
}
