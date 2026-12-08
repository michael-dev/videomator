package org.videomator.presentation

import androidx.compose.runtime.compositionLocalOf

/**
 * Simple mode ("Einfacher Modus"): a school-friendly editor that hides the
 * professional tools (metronome, A-B loop, pitch, frame rate, export quality,
 * snap/grid fine tuning, markers, ...).
 *
 * Provided once at the top of the composition (MainActivity) from the app
 * settings. Screens read it with `LocalSimpleMode.current` or, for a named
 * tool, `EditorTool.X.isVisible(LocalSimpleMode.current)`, so new features
 * can hook in with one line.
 */
val LocalSimpleMode = compositionLocalOf { false }

/**
 * Editor tools that can be hidden in simple mode. [pro] tools are hidden
 * when simple mode is on; all others stay visible.
 */
enum class EditorTool(val pro: Boolean) {
    // Always visible (basic editing)
    IMPORT(false),
    SPLIT(false),
    TRIM(false),
    DELETE(false),
    DUPLICATE(false),
    SELECT_ALL(false),
    CLIP_SETTINGS(false),
    VOLUME(false),
    SPEED(false),
    FADES(false),
    RECORD(false),
    UNDO_REDO(false),
    ZOOM(false),
    EXPORT(false),

    // Professional tools (hidden in simple mode)
    MERGE(true),
    NUDGE(true),
    ZOOM_TO_SELECTION(true),
    MARKERS(true),
    METRONOME(true),
    AB_LOOP(true),
    SNAP_TOGGLE(true),
    PITCH(true),
    TRACK_PAN(true),
    FRAME_RATE(true),
    TEMPO(true),
    EXPORT_QUALITY(true),
    AUDIO_FORMAT_DEFAULTS(true);

    /** Whether this tool is shown for the given simple-mode state. */
    fun isVisible(simpleMode: Boolean): Boolean = !(simpleMode && pro)
}
