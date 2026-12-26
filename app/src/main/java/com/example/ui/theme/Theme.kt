package com.example.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.example.data.PopupThemeMode

private val DarkColorScheme = darkColorScheme(
    primary = PorcelainText,
    onPrimary = ObsidianNight,
    primaryContainer = ObsidianElevated,
    onPrimaryContainer = PorcelainText,
    secondary = SonyGold,
    onSecondary = ObsidianNight,
    secondaryContainer = ColorTokens.DarkGoldTint,
    onSecondaryContainer = PorcelainText,
    background = ObsidianNight,
    onBackground = PorcelainText,
    surface = ObsidianCard,
    onSurface = PorcelainText,
    surfaceVariant = ObsidianElevated,
    onSurfaceVariant = CoolSilverMuted,
    outline = SubtleOutlineDark,
    error = BatteryLowCoral,
)

private val LightColorScheme = lightColorScheme(
    primary = ObsidianInk,
    onPrimary = CeramicWhite,
    primaryContainer = CardMistSurface,
    onPrimaryContainer = ObsidianInk,
    secondary = SonyGold,
    onSecondary = CeramicWhite,
    secondaryContainer = SonyGoldSoft,
    onSecondaryContainer = ObsidianInk,
    background = SoftMistBackground,
    onBackground = ObsidianInk,
    surface = CeramicWhite,
    onSurface = ObsidianInk,
    surfaceVariant = CardMistSurface,
    onSurfaceVariant = SlateMuted,
    outline = SubtleOutlineLight,
    error = BatteryLowCoral,
)

private object ColorTokens {
    val DarkGoldTint = androidx.compose.ui.graphics.Color(0xFF2B2217)
}

@Composable
fun resolveDarkTheme(themeMode: PopupThemeMode): Boolean {
    return when (themeMode) {
        PopupThemeMode.LIGHT_CERAMIC -> false
        PopupThemeMode.DARK_OBSIDIAN -> true
        PopupThemeMode.FOLLOW_SYSTEM -> isSystemInDarkTheme()
    }
}

@Composable
fun SonyBudsTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content,
    )
}
