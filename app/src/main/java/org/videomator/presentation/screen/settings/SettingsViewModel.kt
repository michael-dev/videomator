package org.videomator.presentation.screen.settings

import org.videomator.R
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import org.videomator.data.di.AppModule
import org.videomator.domain.repository.AppSettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

/**
 * ViewModel for the Settings screen.
 *
 * This ViewModel manages:
 * - Appearance (theme mode: system / dark / light — applied live)
 * - Editor defaults (autosave, snap-to-grid, waveforms)
 * - Audio defaults for new projects (sample rate, bit depth, channels)
 * - Storage (projects directory, cache cleanup)
 *
 * Uses Clean Architecture with:
 * - Domain models
 * - Repository pattern for data access
 * - Result types for error handling
 * - StateFlow for reactive UI updates
 */
class SettingsViewModel(
    private val appSettingsRepository: AppSettingsRepository = AppModule.appSettingsRepository,
) : ViewModel() {

    companion object {
        private const val TAG = "SettingsViewModel"
    }

    // State management
    private val _uiState = MutableStateFlow<SettingsUiState>(SettingsUiState.Loading)
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    /** One-shot user messages (cache cleared, settings reset, ...). */
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    /** Clears the current one-shot message. */
    fun consumeMessage() {
        _message.value = null
    }

    // Current settings (for quick access without state observation)
    private var currentSettings: SettingsState = SettingsState()

    /**
     * Loads all settings.
     *
     * @param context Android context
     */
    fun loadSettings(context: Context) {
        viewModelScope.launch {
            _uiState.value = SettingsUiState.Loading

            try {
                // Get projects directory
                val projectsDirectory = try {
                    AppModule.projectRepository.getProjectsDirectory(context).absolutePath
                } catch (e: Exception) {
                    null
                }

                val settings = SettingsState(
                    themeMode = appSettingsRepository.getThemeMode(),
                    sampleRate = appSettingsRepository.getSampleRate(),
                    bitDepth = appSettingsRepository.getBitDepth(),
                    channels = appSettingsRepository.getChannels(),
                    autosaveEnabled = appSettingsRepository.getAutosaveEnabled(),
                    snapToGridDefault = appSettingsRepository.getSnapToGridDefault(),
                    waveformsEnabled = appSettingsRepository.getWaveformsEnabled(),
                    simpleModeEnabled = appSettingsRepository.getSimpleModeEnabled(),
                    projectsDirectory = projectsDirectory,
                )
                emit(settings)
            } catch (e: Exception) {
                _uiState.value = SettingsUiState.Error(
                    e.message ?: AppModule.appContext.getString(R.string.failed_load_settings)
                )
            }
        }
    }

    private fun emit(settings: SettingsState) {
        currentSettings = settings
        _uiState.value = SettingsUiState.Loaded(settings)
    }

    /**
     * Sets the theme mode (system / dark / light). The change is emitted
     * reactively by the repository and re-themes the app immediately.
     */
    fun setThemeMode(mode: Int) {
        appSettingsRepository.setThemeMode(mode)
        emit(currentSettings.copy(themeMode = appSettingsRepository.getThemeMode()))
    }

    /**
     * Sets the sample rate.
     *
     * @param sampleRate Sample rate in Hz (e.g., 44100, 48000)
     */
    fun setSampleRate(sampleRate: Int) {
        appSettingsRepository.setSampleRate(sampleRate)
        emit(currentSettings.copy(sampleRate = sampleRate))
    }

    /**
     * Sets the bit depth.
     *
     * @param bitDepth Bit depth in bits (e.g., 16, 24, 32)
     */
    fun setBitDepth(bitDepth: Int) {
        appSettingsRepository.setBitDepth(bitDepth)
        emit(currentSettings.copy(bitDepth = bitDepth))
    }

    /**
     * Sets the number of channels.
     *
     * @param channels Number of channels (1 = Mono, 2 = Stereo)
     */
    fun setChannels(channels: Int) {
        appSettingsRepository.setChannels(channels)
        emit(currentSettings.copy(channels = channels))
    }

    /** Enables/disables the editor autosave (debounced save after each edit). */
    fun setAutosaveEnabled(enabled: Boolean) {
        appSettingsRepository.setAutosaveEnabled(enabled)
        emit(currentSettings.copy(autosaveEnabled = enabled))
    }

    /** Sets the default snap-to-grid state of new editor sessions. */
    fun setSnapToGridDefault(enabled: Boolean) {
        appSettingsRepository.setSnapToGridDefault(enabled)
        emit(currentSettings.copy(snapToGridDefault = enabled))
    }

    /** Enables/disables waveform drawing in the timeline. */
    fun setWaveformsEnabled(enabled: Boolean) {
        appSettingsRepository.setWaveformsEnabled(enabled)
        emit(currentSettings.copy(waveformsEnabled = enabled))
    }

    /** Enables/disables the simple (school-friendly) editor mode. */
    fun setSimpleModeEnabled(enabled: Boolean) {
        appSettingsRepository.setSimpleModeEnabled(enabled)
        emit(currentSettings.copy(simpleModeEnabled = enabled))
    }

    /** Shows the first-start introduction again (picked up by MainActivity). */
    fun showOnboardingAgain() {
        appSettingsRepository.setOnboardingShown(false)
    }

    /**
     * Clears the app caches (decoded PCM audio, video thumbnails, temporary
     * renders/exports). Project files and imported media are NOT touched.
     *
     * @return freed space in megabytes
     */
    fun clearCaches(): Double {
        val context = AppModule.appContext
        AppModule.audioPcmCache.clear()
        AppModule.videoThumbnailCache.clearAll()
        var bytes = 0L
        listOf(
            File(context.cacheDir, "renders"),
            File(context.cacheDir, "export"),
            File(context.cacheDir, "thumbs"),
            File(context.filesDir, "renders"),
        ).forEach { dir ->
            bytes += dir.deleteRecursivelyWithSize()
        }
        val mb = bytes / (1024.0 * 1024.0)
        _message.value = if (mb >= 0.1) {
            context.getString(R.string.cache_cleared_mb, String.format(java.util.Locale.US, "%.1f", mb))
        } else {
            context.getString(R.string.cache_cleared)
        }
        return mb
    }

    /** Resets all settings to their defaults and reloads the screen state. */
    fun resetSettings(context: Context) {
        appSettingsRepository.resetToDefaults()
        loadSettings(context)
        _message.value = context.getString(R.string.settings_reset)
    }

    /**
     * Gets the current settings.
     */
    fun getCurrentSettings(): SettingsState {
        return currentSettings
    }

    /** Deletes a file tree, returning the total size in bytes of what was removed. */
    private fun File.deleteRecursivelyWithSize(): Long {
        if (!exists()) return 0L
        var size = 0L
        if (isDirectory) {
            listFiles()?.forEach { size += it.deleteRecursivelyWithSize() }
        } else {
            size = length()
        }
        delete()
        return size
    }
}

/**
 * UI state for the settings screen.
 */
sealed class SettingsUiState {

    /**
     * Settings are being loaded.
     */
    object Loading : SettingsUiState()

    /**
     * Settings have been loaded successfully.
     */
    data class Loaded(val settings: SettingsState) : SettingsUiState()

    /**
     * An error occurred while loading settings.
     */
    data class Error(val message: String) : SettingsUiState()
}

/**
 * State containing all settings values.
 */
data class SettingsState(
    val themeMode: Int = AppSettingsRepository.THEME_SYSTEM,
    val sampleRate: Int = 44100,
    val bitDepth: Int = 16,
    val channels: Int = 2,
    val autosaveEnabled: Boolean = true,
    val snapToGridDefault: Boolean = true,
    val waveformsEnabled: Boolean = true,
    val simpleModeEnabled: Boolean = true,
    val projectsDirectory: String? = null,
)
