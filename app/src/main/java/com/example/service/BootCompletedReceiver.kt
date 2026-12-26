package com.example.service

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.example.data.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Tự động khởi chạy lại dịch vụ theo dõi tai nghe Sony sau khi khởi động lại máy hoặc cập nhật app
 * (chỉ chạy khi người dùng đã bật dịch vụ trước đó và đã cấp quyền Bluetooth).
 */
class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }

        val hasBt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        if (!hasBt) return

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val settings = SettingsRepository(context.applicationContext).settings.first()
                if (settings.monitorEnabled) {
                    val serviceIntent = Intent(context.applicationContext, BudsMonitorService::class.java)
                    runCatching {
                        ContextCompat.startForegroundService(context.applicationContext, serviceIntent)
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
