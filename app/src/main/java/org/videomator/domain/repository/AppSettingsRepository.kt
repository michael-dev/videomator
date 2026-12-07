package org.videomator.domain.repository

import kotlinx.coroutines.flow.StateFlow

/**
 * Interface for application settings repository.
 *
 * This repository provides access to user preferences and settings.
 * All settings are persisted with SharedPreferences and the ones that affect
 * the running UI (theme, editor defaults) are also exposed as [StateFlow]s
 * so changes apply immediately, without restarting the app.
 */
interface AppSettingsRepository {

    // ====================================================================
    // Theme
    // ====================================================================

    /**
     * Gets the theme mode: [THEME_SYSTEM], [THEME_DARK] or [THEME_LIGHT].
     */
    fun getThemeMode(): Int

    /**
     * Sets the theme mode (one of the THEME_* constants).
     */
    fun setThemeMode(mode: Int)

    /** Reactive theme mode: emits the current value and every change. */
    val themeModeFlow: StateFlow<Int>

    // ====================================================================
    // Editor defaults
    // ====================================================================

    /** Whether the editor auto-saves the project after each edit (debounced). */
    fun getAutosaveEnabled(): Boolean

    /** Sets the autosave preference. */
    fun setAutosaveEnabled(enabled: Boolean)

    /** Reactive autosave flag. */
    val autosaveEnabledFlow: StateFlow<Boolean>

    /** Whether new editor sessions start with snap-to-grid enabled. */
    fun getSnapToGridDefault(): Boolean

    /** Sets the default snap-to-grid for new editor sessions. */
    fun setSnapToGridDefault(enabled: Boolean)

    /** Whether the timeline draws clip waveforms. */
    fun getWaveformsEnabled(): Boolean

    /** Sets the waveform visibility in the timeline. */
    fun setWaveformsEnabled(enabled: Boolean)

    /** Reactive waveform-visibility flag. */
    val waveformsEnabledFlow: StateFlow<Boolean>

    /** Whether the metronome clicks while playing. */
    fun getMetronomeEnabled(): Boolean

    /** Sets the metronome preference. */
    fun setMetronomeEnabled(enabled: Boolean)

    /** Reactive metronome flag. */
    val metronomeEnabledFlow: StateFlow<Boolean>

    // ====================================================================
    // Simple mode / onboarding (school-friendly UI)
    // ====================================================================

    /** Whether the simplified editor (pro tools hidden) is active. */
    fun getSimpleModeEnabled(): Boolean

    /** Enables/disables the simplified editor. */
    fun setSimpleModeEnabled(enabled: Boolean)

    /** Reactive simple-mode flag. */
    val simpleModeEnabledFlow: StateFlow<Boolean>

    /** Whether the first-start introduction has been shown (or skipped). */
    fun getOnboardingShown(): Boolean

    /** Marks the introduction as shown; false shows it again. */
    fun setOnboardingShown(shown: Boolean)

    /** Reactive onboarding flag (false = introduction should be shown). */
    val onboardingShownFlow: StateFlow<Boolean>

    // ====================================================================
    // Audio defaults (for new projects / exports)
    // ====================================================================

    /**
     * Gets the default sample rate.
     *
     * @return Sample rate in Hz
     */
    fun getSampleRate(): Int

    /**
     * Sets the default sample rate.
     *
     * @param sampleRate Sample rate in Hz
     */
    fun setSampleRate(sampleRate: Int)

    /**
     * Gets the default bit depth.
     *
     * @return Bit depth in bits
     */
    fun getBitDepth(): Int

    /**
     * Sets the default bit depth.
     *
     * @param bitDepth Bit depth in bits
     */
    fun setBitDepth(bitDepth: Int)

    /**
     * Sets the default number of channels.
     *
     * @param channels Number of channels
     */
    fun setChannels(channels: Int)

    /**
     * Gets the default number of channels.
     *
     * @return Number of channels
     */
    fun getChannels(): Int

    /**
     * Resets all settings to their default values.
     */
    fun resetToDefaults()

    companion object {
        /** Follow the system light/dark setting. */
        const val THEME_SYSTEM = 0

        /** Always dark. */
        const val THEME_DARK = 1

        /** Always light. */
        const val THEME_LIGHT = 2

        /** All valid theme modes. */
        val THEME_MODES = intArrayOf(THEME_SYSTEM, THEME_DARK, THEME_LIGHT)

        /** Coerces an arbitrary value into a valid theme mode. */
        fun coerceThemeMode(mode: Int): Int =
            if (mode in THEME_MODES) mode else THEME_SYSTEM
    }
}
