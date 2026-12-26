package com.example.service

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.example.bluetooth.SonyDeviceCatalog
import com.example.bluetooth.SonyProtocol
import com.example.data.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Static manifest-registered receiver that wakes BudsMonitorService immediately when a Sony
 * Bluetooth headset connects—even after the user swipes the app away from Recents.
 */
@SuppressLint("MissingPermission")
class BluetoothWakeReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val isRelevant = when (action) {
            BluetoothDevice.ACTION_ACL_CONNECTED -> true
            BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED,
            BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED -> {
                val state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)
                state == BluetoothProfile.STATE_CONNECTING || state == BluetoothProfile.STATE_CONNECTED
            }
            else -> false
        }
        if (!isRelevant) return

        val appContext = context.applicationContext
        val hasBt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.BLUETOOTH_CONNECT,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        if (!hasBt) return

        val device = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        } ?: return

        // Quick name-first check (or Sony UUID) so non-Sony devices never wake the service
        val byName = SonyDeviceCatalog.identify(rawName = device.name, hasSonyUuid = false)
        val isSony = byName != null || runCatching {
            val uuids = device.uuids?.map { it.uuid.toString() }.orEmpty()
            SonyProtocol.hasSonyServiceUuid(uuids)
        }.getOrDefault(false)
        if (!isSony) return

        val syncEnabled = SettingsRepository.isMonitorEnabledSync(appContext)
        if (syncEnabled == true) {
            val wakeIntent = Intent(appContext, BudsMonitorService::class.java).apply {
                this.action = BudsMonitorService.ACTION_WAKE_DEVICE_CONNECTED
                putExtra(BluetoothDevice.EXTRA_DEVICE, device)
            }
            runCatching {
                ContextCompat.startForegroundService(appContext, wakeIntent)
            }
            return
        }
        if (syncEnabled == false) return

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val settings = SettingsRepository(appContext).settings.first()
                SettingsRepository.setMonitorEnabledSync(appContext, settings.monitorEnabled)
                if (settings.monitorEnabled) {
                    val wakeIntent = Intent(appContext, BudsMonitorService::class.java).apply {
                        this.action = BudsMonitorService.ACTION_WAKE_DEVICE_CONNECTED
                        putExtra(BluetoothDevice.EXTRA_DEVICE, device)
                    }
                    runCatching {
                        ContextCompat.startForegroundService(appContext, wakeIntent)
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
