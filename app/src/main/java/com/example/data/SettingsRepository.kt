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
    ISLAND,
}

data class PopupSettings(
    val themeMode: PopupThemeMode = PopupThemeMode.LIGHT_CERAMIC,
    val autoDismissSeconds: Int = 8,
    val position: PopupPosition = PopupPosition.BOTTOM,
    val autoShowOnConnect: Boolean = true,
    val showProductImages: Boolean = true,
    val previewModelCode: String = "WF-1000XM5",
    val yieldToSoundConnect: Boolean = false,
)

class SettingsRepository(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val AUTO_DISMISS_SECONDS = intPreferencesKey("auto_dismiss_seconds")
        val POSITION = stringPreferencesKey("popup_position")
        val AUTO_SHOW = booleanPreferencesKey("auto_show_on_connect")
        val SHOW_IMAGES = booleanPreferencesKey("show_product_images")
        val PREVIEW_MODEL = stringPreferencesKey("preview_model_code")
        val YIELD_TO_SOUND_CONNECT = booleanPreferencesKey("yield_to_sound_connect")
    }

    val settings: Flow<PopupSettings> = context.budsDataStore.data.map { prefs ->
        val theme = prefs[Keys.THEME_MODE]?.let {
            runCatching { PopupThemeMode.valueOf(it) }.getOrNull()
        } ?: PopupThemeMode.LIGHT_CERAMIC

        val pos = prefs[Keys.POSITION]?.let {
            runCatching { PopupPosition.valueOf(it) }.getOrNull()
        } ?: PopupPosition.BOTTOM

        PopupSettings(
            themeMode = theme,
            autoDismissSeconds = prefs[Keys.AUTO_DISMISS_SECONDS] ?: 8,
            position = pos,
            autoShowOnConnect = true,
            showProductImages = true,
            previewModelCode = prefs[Keys.PREVIEW_MODEL]?.takeIf { it.isNotBlank() } ?: "WF-1000XM5",
            yieldToSoundConnect = prefs[Keys.YIELD_TO_SOUND_CONNECT] ?: false,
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

    suspend fun setYieldToSoundConnect(enabled: Boolean) {
        context.budsDataStore.edit { it[Keys.YIELD_TO_SOUND_CONNECT] = enabled }
    }
}
