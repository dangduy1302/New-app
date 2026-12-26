package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.budsDataStore: DataStore<Preferences> by preferencesDataStore(name = "sony_buds_settings")

enum class PopupThemeMode {
    LIGHT_CERAMIC,
    DARK_OBSIDIAN,
    FOLLOW_SYSTEM,
}

enum class PopupPosition {
    BOTTOM,
    CENTER,
}

data class PopupSettings(
    val themeMode: PopupThemeMode = PopupThemeMode.FOLLOW_SYSTEM,
    val autoDismissSeconds: Int = 8,
    val position: PopupPosition = PopupPosition.BOTTOM,
    val autoShowOnConnect: Boolean = true,
    val showProductImages: Boolean = true,
    val previewModelCode: String = "WF-1000XM5",
    val monitorEnabled: Boolean = false,
)

class SettingsRepository(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val AUTO_DISMISS_SECONDS = intPreferencesKey("auto_dismiss_seconds")
        val POSITION = stringPreferencesKey("popup_position")
        val AUTO_SHOW = booleanPreferencesKey("auto_show_on_connect")
        val SHOW_IMAGES = booleanPreferencesKey("show_product_images")
        val PREVIEW_MODEL = stringPreferencesKey("preview_model_code")
        val MONITOR_ENABLED = booleanPreferencesKey("monitor_enabled")
    }

    val settings: Flow<PopupSettings> = context.budsDataStore.data.map { prefs ->
        val theme = prefs[Keys.THEME_MODE]?.let {
            runCatching { PopupThemeMode.valueOf(it) }.getOrNull()
        } ?: PopupThemeMode.FOLLOW_SYSTEM

        val pos = prefs[Keys.POSITION]?.let {
            runCatching { PopupPosition.valueOf(it) }.getOrNull()
        } ?: PopupPosition.BOTTOM

        PopupSettings(
            themeMode = theme,
            autoDismissSeconds = prefs[Keys.AUTO_DISMISS_SECONDS] ?: 8,
            position = pos,
            autoShowOnConnect = prefs[Keys.AUTO_SHOW] ?: true,
            showProductImages = prefs[Keys.SHOW_IMAGES] ?: true,
            previewModelCode = prefs[Keys.PREVIEW_MODEL]?.takeIf { it.isNotBlank() } ?: "WF-1000XM5",
            monitorEnabled = prefs[Keys.MONITOR_ENABLED] ?: false,
        )
    }

    suspend fun setThemeMode(mode: PopupThemeMode) {
        context.budsDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setAutoDismissSeconds(seconds: Int) {
        context.budsDataStore.edit { it[Keys.AUTO_DISMISS_SECONDS] = seconds }
    }

    suspend fun setPopupPosition(position: PopupPosition) {
        context.budsDataStore.edit { it[Keys.POSITION] = position.name }
    }

    suspend fun setAutoShowOnConnect(enabled: Boolean) {
        context.budsDataStore.edit { it[Keys.AUTO_SHOW] = enabled }
    }

    suspend fun setShowProductImages(show: Boolean) {
        context.budsDataStore.edit { it[Keys.SHOW_IMAGES] = show }
    }

    suspend fun setPreviewModelCode(modelCode: String) {
        context.budsDataStore.edit { it[Keys.PREVIEW_MODEL] = modelCode }
    }

    suspend fun setMonitorEnabled(enabled: Boolean) {
        context.getSharedPreferences(FAST_CACHE_PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_MONITOR_ENABLED_SYNC, enabled)
            .apply()
        context.budsDataStore.edit { it[Keys.MONITOR_ENABLED] = enabled }
    }

    companion object {
        const val FAST_CACHE_PREFS = "sony_fast_cache"
        const val KEY_MONITOR_ENABLED_SYNC = "monitor_enabled_sync"

        fun isMonitorEnabledSync(context: Context): Boolean? {
            val prefs = context.getSharedPreferences(FAST_CACHE_PREFS, Context.MODE_PRIVATE)
            return if (prefs.contains(KEY_MONITOR_ENABLED_SYNC)) {
                prefs.getBoolean(KEY_MONITOR_ENABLED_SYNC, false)
            } else {
                null
            }
        }

        fun setMonitorEnabledSync(context: Context, enabled: Boolean) {
            context.getSharedPreferences(FAST_CACHE_PREFS, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_MONITOR_ENABLED_SYNC, enabled)
                .apply()
        }
    }
}
