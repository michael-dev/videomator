package org.videomator.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView

/**
 * Light color scheme for Videomator.
 */
private val LightColorScheme = lightColorScheme(
    primary = DarkGreen,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFC9F2E0),
    onPrimaryContainer = Color(0xFF0B3D2A),
    secondary = DarkGreen,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD3F0E4),
    onSecondaryContainer = Color(0xFF123B2E),
    // light azure, NOT violet-indigo
    tertiary = Color(0xFF0288D1),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFB3E5FC),
    onTertiaryContainer = Color(0xFF01344D),
    background = LightBackground,
    surface = SurfaceLight,
    surfaceVariant = SurfaceVariantLight
)

/**
 * Dark color scheme for Videomator.
 */
private val DarkColorScheme = darkColorScheme(
    primary = PrimaryGreen,
    onPrimary = Color(0xFF06281A),
    primaryContainer = Color(0xFF14532D),
    onPrimaryContainer = LightGreen,
    secondary = LightGreen,
    onSecondary = Color(0xFF123B2E),
    secondaryContainer = Color(0xFF1C4A3A),
    onSecondaryContainer = Color(0xFFB9F0D4),
    // light azure, NOT violet-indigo
    tertiary = Color(0xFF03A9F4),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFF0B3A54),
    onTertiaryContainer = Color(0xFFB3E5FC),
    background = DarkBackground,
    surface = SurfaceDark,
    surfaceVariant = SurfaceVariantDark
)

/**
 * Videomator theme with support for light/dark mode.
 * 
 * @param useDarkTheme Whether to use dark theme. If null, uses system preference.
 * @param content The content to display
 */
@Composable
fun VideomatorTheme(
    useDarkTheme: Boolean? = null,
    content: @Composable () -> Unit
) {
    // Determine if we should use dark theme
    val shouldUseDarkTheme = useDarkTheme ?: isSystemInDarkTheme()
    
    val colorScheme = if (shouldUseDarkTheme) {
        DarkColorScheme
    } else {
        LightColorScheme
    }
    
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            window.statusBarColor = colorScheme.background.toArgb()
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}