package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.platform.LocalContext

val LocalAppDark = compositionLocalOf { false }

private val DarkColorScheme = darkColorScheme(
    primary = PorcelainText,
    onPrimary = ObsidianNight,
    primaryContainer = IrisAccentSoftDark,
    onPrimaryContainer = PorcelainText,
    secondary = SonyGoldBright,
    onSecondary = ObsidianNight,
    secondaryContainer = ObsidianElevated,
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
    primaryContainer = IrisAccentSoftLight,
    onPrimaryContainer = ObsidianInk,
    secondary = IrisAccent,
    onSecondary = CeramicWhite,
    secondaryContainer = CardMistSurface,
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

    CompositionLocalProvider(LocalAppDark provides darkTheme) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            content = content,
        )
    }
}
