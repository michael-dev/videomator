package org.videomator

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.navigation.compose.rememberNavController
import org.videomator.data.di.AppModule
import org.videomator.domain.repository.AppSettingsRepository
import org.videomator.presentation.LocalSimpleMode
import org.videomator.presentation.navigation.VideomatorNavHost
import org.videomator.presentation.onboarding.OnboardingDialog
import org.videomator.ui.theme.VideomatorTheme

/**
 * Main activity for Videomator.
 * 
 * This activity initializes the application and sets up the navigation host.
 * It also initializes the dependency injection module.
 */
class MainActivity : ComponentActivity() {
    
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        // Initialize dependency injection
        AppModule.initialize(applicationContext)
        // Remove stale temp renders/exports/thumbnails from previous sessions
        AppModule.cleanupStaleTempFiles()

        setContent {
            // Theme mode is reactive: changing it in Settings re-themes the
            // whole app immediately, without restarting.
            val themeMode by AppModule.appSettingsRepository.themeModeFlow.collectAsState()
            val useDarkTheme: Boolean? = when (themeMode) {
                AppSettingsRepository.THEME_DARK -> true
                AppSettingsRepository.THEME_LIGHT -> false
                else -> null // system
            }

            // Simple mode (school-friendly UI) and first-start introduction
            val settings = AppModule.appSettingsRepository
            val simpleMode by settings.simpleModeEnabledFlow.collectAsState()
            val onboardingShown by settings.onboardingShownFlow.collectAsState()
            // The metronome toggle is hidden in simple mode: make sure it
            // cannot keep clicking invisibly from an earlier session.
            LaunchedEffect(simpleMode) {
                if (simpleMode && settings.getMetronomeEnabled()) {
                    settings.setMetronomeEnabled(false)
                }
            }

            VideomatorTheme(useDarkTheme = useDarkTheme) {
                CompositionLocalProvider(LocalSimpleMode provides simpleMode) {
                    Surface(
                        modifier = Modifier.fillMaxSize()
                    ) {
                        val navController = rememberNavController()
                        VideomatorNavHost(
                            navController = navController
                        )
                        if (!onboardingShown) {
                            OnboardingDialog(onFinish = { settings.setOnboardingShown(true) })
                        }
                    }
                }
            }
        }
    }
}