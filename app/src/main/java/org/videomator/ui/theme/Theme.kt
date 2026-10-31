package org.videomator.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView

/**
 * Light color scheme for Videomator.
 */
private val LightColorScheme = lightColorScheme(
    primary = PrimaryOrange,
    secondary = LightOrange,
    tertiary = DarkOrange,
    background = LightBackground,
    surface = SurfaceLight,
    surfaceVariant = SurfaceVariantLight
)

/**
 * Dark color scheme for Videomator.
 */
private val DarkColorScheme = darkColorScheme(
    primary = PrimaryOrange,
    secondary = LightOrange,
    tertiary = DarkOrange,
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