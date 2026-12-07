package org.videomator.data.repository

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.videomator.domain.repository.AppSettingsRepository

/**
 * Repository for managing application settings.
 *
 * This repository handles persistence of user preferences using SharedPreferences.
 * Settings include:
 * - Theme mode (system / dark / light), exposed reactively so the app
 *   re-themes immediately when the user changes it
 * - Editor defaults (autosave, snap-to-grid, waveforms)
 * - Audio settings defaults (sample rate, bit depth, channels)
 *
 * @property context Android context for SharedPreferences access
 */
class AppSettingsRepositoryImpl(
    private val context: Context,
) : AppSettingsRepository {

    companion object {
        private const val PREFS_NAME = "VideomatorSettings"
        private const val KEY_USE_DARK_THEME = "use_dark_theme"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_SAMPLE_RATE = "sample_rate"
        private const val KEY_BIT_DEPTH = "bit_depth"
        private const val KEY_CHANNELS = "channels"
        private const val KEY_AUTOSAVE_ENABLED = "autosave_enabled"
        private const val KEY_SNAP_TO_GRID_DEFAULT = "snap_to_grid_default"
        private const val KEY_WAVEFORMS_ENABLED = "waveforms_enabled"
        private const val KEY_METRONOME_ENABLED = "metronome_enabled"
        private const val KEY_SIMPLE_MODE_ENABLED = "simple_mode_enabled"
        private const val KEY_ONBOARDING_SHOWN = "onboarding_shown"

        // Default values
        private const val DEFAULT_SAMPLE_RATE = 44100
        private const val DEFAULT_BIT_DEPTH = 16
        private const val DEFAULT_CHANNELS = 2
        private const val DEFAULT_AUTOSAVE_ENABLED = true
        private const val DEFAULT_SNAP_TO_GRID = true
        private const val DEFAULT_WAVEFORMS_ENABLED = true
        private const val DEFAULT_SIMPLE_MODE_ENABLED = true
    }

    private val prefs: SharedPreferences by lazy {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    // Reactive state: initialized from prefs, updated on every set* call so
    // the UI (theme, editor toggles) reacts without an app restart.
    private val _themeMode = MutableStateFlow(readThemeMode())
    override val themeModeFlow: StateFlow<Int> = _themeMode.asStateFlow()

    private val _autosaveEnabled = MutableStateFlow(
        prefs.getBoolean(KEY_AUTOSAVE_ENABLED, DEFAULT_AUTOSAVE_ENABLED)
    )
    override val autosaveEnabledFlow: StateFlow<Boolean> = _autosaveEnabled.asStateFlow()

    private val _waveformsEnabled = MutableStateFlow(
        prefs.getBoolean(KEY_WAVEFORMS_ENABLED, DEFAULT_WAVEFORMS_ENABLED)
    )
    override val waveformsEnabledFlow: StateFlow<Boolean> = _waveformsEnabled.asStateFlow()

    private val _metronomeEnabled = MutableStateFlow(
        prefs.getBoolean(KEY_METRONOME_ENABLED, false)
    )
    override val metronomeEnabledFlow: StateFlow<Boolean> = _metronomeEnabled.asStateFlow()

    private val _simpleModeEnabled = MutableStateFlow(
        prefs.getBoolean(KEY_SIMPLE_MODE_ENABLED, DEFAULT_SIMPLE_MODE_ENABLED)
    )
    override val simpleModeEnabledFlow: StateFlow<Boolean> = _simpleModeEnabled.asStateFlow()

    private val _onboardingShown = MutableStateFlow(
        prefs.getBoolean(KEY_ONBOARDING_SHOWN, false)
    )
    override val onboardingShownFlow: StateFlow<Boolean> = _onboardingShown.asStateFlow()

    /**
     * Reads the theme mode, migrating the legacy boolean preference
     * (KEY_USE_DARK_THEME) written by app versions <= 0.3.0.
     */
    private fun readThemeMode(): Int {
        if (prefs.contains(KEY_THEME_MODE)) {
            return AppSettingsRepository.coerceThemeMode(prefs.getInt(KEY_THEME_MODE, AppSettingsRepository.THEME_SYSTEM))
        }
        // Legacy migration: use_dark_theme=true -> DARK, false -> LIGHT
        val legacy = prefs.getBoolean(KEY_USE_DARK_THEME, true)
        val migrated = if (legacy) AppSettingsRepository.THEME_DARK else AppSettingsRepository.THEME_LIGHT
        prefs.edit { putInt(KEY_THEME_MODE, migrated) }
        return migrated
    }

    // ====================================================================
    // Theme
    // ====================================================================

    override fun getThemeMode(): Int = _themeMode.value

    override fun setThemeMode(mode: Int) {
        val coerced = AppSettingsRepository.coerceThemeMode(mode)
        prefs.edit { putInt(KEY_THEME_MODE, coerced) }
        _themeMode.value = coerced
    }

    // ====================================================================
    // Editor defaults
    // ====================================================================

    override fun getAutosaveEnabled(): Boolean = _autosaveEnabled.value

    override fun setAutosaveEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_AUTOSAVE_ENABLED, enabled) }
        _autosaveEnabled.value = enabled
    }

    override fun getSnapToGridDefault(): Boolean =
        prefs.getBoolean(KEY_SNAP_TO_GRID_DEFAULT, DEFAULT_SNAP_TO_GRID)

    override fun setSnapToGridDefault(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_SNAP_TO_GRID_DEFAULT, enabled) }
    }

    override fun getWaveformsEnabled(): Boolean = _waveformsEnabled.value

    override fun setWaveformsEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_WAVEFORMS_ENABLED, enabled) }
        _waveformsEnabled.value = enabled
    }

    override fun getMetronomeEnabled(): Boolean = _metronomeEnabled.value

    override fun setMetronomeEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_METRONOME_ENABLED, enabled) }
        _metronomeEnabled.value = enabled
    }

    // ====================================================================
    // Simple mode / onboarding
    // ====================================================================

    override fun getSimpleModeEnabled(): Boolean = _simpleModeEnabled.value

    override fun setSimpleModeEnabled(enabled: Boolean) {
        prefs.edit { putBoolean(KEY_SIMPLE_MODE_ENABLED, enabled) }
        _simpleModeEnabled.value = enabled
    }

    override fun getOnboardingShown(): Boolean = _onboardingShown.value

    override fun setOnboardingShown(shown: Boolean) {
        prefs.edit { putBoolean(KEY_ONBOARDING_SHOWN, shown) }
        _onboardingShown.value = shown
    }

    // ====================================================================
    // Audio defaults
    // ====================================================================

    /**
     * Gets the default sample rate.
     */
    override fun getSampleRate(): Int {
        return prefs.getInt(KEY_SAMPLE_RATE, DEFAULT_SAMPLE_RATE)
    }

    /**
     * Sets the default sample rate.
     */
    override fun setSampleRate(sampleRate: Int) {
        prefs.edit {
            putInt(KEY_SAMPLE_RATE, sampleRate)
        }
    }

    /**
     * Gets the default bit depth.
     */
    override fun getBitDepth(): Int {
        return prefs.getInt(KEY_BIT_DEPTH, DEFAULT_BIT_DEPTH)
    }

    /**
     * Sets the default bit depth.
     */
    override fun setBitDepth(bitDepth: Int) {
        prefs.edit {
            putInt(KEY_BIT_DEPTH, bitDepth)
        }
    }

    /**
     * Gets the default number of channels.
     */
    override fun getChannels(): Int {
        return prefs.getInt(KEY_CHANNELS, DEFAULT_CHANNELS)
    }

    /**
     * Sets the default number of channels.
     */
    override fun setChannels(channels: Int) {
        prefs.edit {
            putInt(KEY_CHANNELS, channels)
        }
    }

    /**
     * Resets all settings to default values and re-emits the reactive flows.
     */
    override fun resetToDefaults() {
        // Keep the "introduction seen" flag: a settings reset should not
        // pop up the first-start introduction again.
        val onboardingShown = _onboardingShown.value
        prefs.edit {
            clear()
            putBoolean(KEY_ONBOARDING_SHOWN, onboardingShown)
        }
        _simpleModeEnabled.value = DEFAULT_SIMPLE_MODE_ENABLED
        _themeMode.value = AppSettingsRepository.THEME_SYSTEM
        _autosaveEnabled.value = DEFAULT_AUTOSAVE_ENABLED
        _waveformsEnabled.value = DEFAULT_WAVEFORMS_ENABLED
        _metronomeEnabled.value = false
    }
}
