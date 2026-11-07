package org.videomator.domain.model.state

import org.videomator.domain.model.audio.Project
import org.videomator.domain.model.audio.ProjectInfo
import java.io.Serializable

/**
 * Represents the state of the timeline in the editor.
 *
 * This class contains all the information needed to render and interact with
 * the timeline, including playhead position, zoom level, and grid settings.
 *
 * @property playheadPositionMs Current position of the playhead in milliseconds
 * @property isPlaying Whether the timeline is currently playing
 * @property zoomLevel Current zoom level (1.0 = default, <1.0 = zoomed out, >1.0 = zoomed in)
 * @property snapToGrid Whether snapping to grid is enabled
 * @property gridSizeMs Size of the grid in milliseconds
 * @property visibleStartMs Start of the visible timeline region in milliseconds
 * @property visibleEndMs End of the visible timeline region in milliseconds
 * @property selectedTrackId ID of the currently selected track (null if none)
 * @property selectedClipIds IDs of the currently selected clips
 */
data class TimelineState(
    val playheadPositionMs: Long = 0L,
    val isPlaying: Boolean = false,
    val zoomLevel: Float = 1.0f,
    val snapToGrid: Boolean = true,
    val gridSizeMs: Long = 1000L,  // 1 second default grid
    val visibleStartMs: Long = 0L,
    val visibleEndMs: Long = 60000L,  // 1 minute default visible range
    val selectedTrackId: Int? = null,
    val selectedClipIds: Set<String> = emptySet(),
) : Serializable {
    
    companion object {
        /** Default timeline state */
        fun default() = TimelineState()

        /** Minimum zoom level (fits ~50 minutes of audio on a phone screen) */
        const val MIN_ZOOM = 0.001f

        /** Maximum zoom level */
        const val MAX_ZOOM = 12.0f

        /** Default zoom level */
        const val DEFAULT_ZOOM = 1.0f

        /**
         * Base horizontal scale at zoom 1: dp per second of audio.
         * zoomLevel scales this linearly (dpPerMs = BASE_DP_PER_SEC * zoom / 1000).
         */
        const val BASE_DP_PER_SEC = 120f
        
        /** Minimum grid size in milliseconds */
        const val MIN_GRID_SIZE = 10L

        /** Maximum grid size in milliseconds */
        const val MAX_GRID_SIZE = 600_000L

        /** Default grid sizes for different zoom levels */
        val DEFAULT_GRID_SIZES = arrayOf(
            1000L,   // 1 second
            500L,    // 500ms
            250L,    // 250ms
            100L,    // 100ms
            50L,     // 50ms
            25L,     // 25ms
        )

        /**
         * Candidate grid steps (ms) for the adaptive snap grid, from fine to
         * coarse.
         */
        val GRID_CANDIDATES = longArrayOf(
            10L, 25L, 50L, 100L, 250L, 500L, 1000L, 2000L, 5000L, 10000L,
            30000L, 60000L, 120000L, 300000L, 600000L,
        )

        /** Minimum on-screen width of a grid step, in dp. */
        const val MIN_GRID_DP = 40f

        /**
         * Cap for the snap grid while DRAGGING a clip with the finger: at low
         * zoom the adaptive grid is coarse (whole seconds), which would make
         * drags jump in big steps. Dragging snaps at most every 100 ms
         * (effectively fluid at low zoom, exact at high zoom); clip edges,
         * playhead and origin still snap magnetically.
         */
        const val DRAG_SNAP_MAX_GRID_MS = 100L

        /**
         * Picks the smallest grid step whose on-screen width at [zoom] is at
         * least [MIN_GRID_DP] dp: the snap grid follows the zoom level exactly
         * like the ruler ticks do, so there is always a sensible snap target.
         */
        fun gridSizeForZoom(zoom: Float): Long {
            val z = zoom.coerceIn(MIN_ZOOM, MAX_ZOOM)
            return GRID_CANDIDATES.firstOrNull { step ->
                step * BASE_DP_PER_SEC * z / 1000f >= MIN_GRID_DP
            } ?: GRID_CANDIDATES.last()
        }
    }
    
    /**
     * Calculates the visible duration in milliseconds.
     */
    val visibleDurationMs: Long
        get() = visibleEndMs - visibleStartMs
    
    /**
     * Checks if there are any selected clips.
     */
    val hasSelectedClips: Boolean
        get() = selectedClipIds.isNotEmpty()
    
    /**
     * Gets the number of selected clips.
     */
    val selectedClipCount: Int
        get() = selectedClipIds.size
    
    /**
     * Checks if a specific clip is selected.
     */
    fun isClipSelected(clipId: String): Boolean {
        return selectedClipIds.contains(clipId)
    }
    
    /**
     * Checks if a specific track is selected.
     */
    fun isTrackSelected(trackId: Int): Boolean {
        return selectedTrackId == trackId
    }
    
    /**
     * Creates a new state with playhead moved to a new position.
     */
    fun withPlayheadPosition(positionMs: Long): TimelineState {
        return this.copy(playheadPositionMs = positionMs.coerceAtLeast(0))
    }
    
    /**
     * Creates a new state with toggled playback.
     */
    fun withToggledPlayback(): TimelineState {
        return this.copy(isPlaying = !isPlaying)
    }
    
    /**
     * Creates a new state with updated zoom level.
     */
    fun withZoomLevel(newZoom: Float): TimelineState {
        return this.copy(zoomLevel = newZoom.coerceIn(MIN_ZOOM, MAX_ZOOM))
    }
    
    /**
     * Creates a new state with zoom level increased.
     */
    fun zoomIn(factor: Float = 1.2f): TimelineState {
        return withZoomLevel(zoomLevel * factor)
    }
    
    /**
     * Creates a new state with zoom level decreased.
     */
    fun zoomOut(factor: Float = 1.2f): TimelineState {
        return withZoomLevel(zoomLevel / factor)
    }
    
    /**
     * Creates a new state with zoom level reset to default.
     */
    fun resetZoom(): TimelineState {
        return this.copy(zoomLevel = DEFAULT_ZOOM)
    }
    
    /**
     * Creates a new state with toggled snap to grid.
     */
    fun withToggledSnapToGrid(): TimelineState {
        return this.copy(snapToGrid = !snapToGrid)
    }
    
    /**
     * Creates a new state with updated grid size.
     */
    fun withGridSize(newSize: Long): TimelineState {
        return this.copy(gridSizeMs = newSize.coerceIn(MIN_GRID_SIZE, MAX_GRID_SIZE))
    }
    
    /**
     * Creates a new state with a track selected.
     */
    fun withSelectedTrack(trackId: Int?): TimelineState {
        return this.copy(selectedTrackId = trackId)
    }
    
    /**
     * Creates a new state with clip selection toggled.
     */
    fun withToggledClipSelection(clipId: String, multiSelect: Boolean = false): TimelineState {
        return if (multiSelect) {
            // Multi-select: toggle the clip
            val newSelections = selectedClipIds.toMutableSet()
            if (newSelections.contains(clipId)) {
                newSelections.remove(clipId)
            } else {
                newSelections.add(clipId)
            }
            this.copy(selectedClipIds = newSelections)
        } else {
            // Single select: select only this clip
            this.copy(selectedClipIds = setOf(clipId))
        }
    }
    
    /**
     * Creates a new state with all selections cleared.
     */
    fun clearSelections(): TimelineState {
        return this.copy(
            selectedTrackId = null,
            selectedClipIds = emptySet(),
        )
    }
    
    /**
     * Creates a new state with updated visible range.
     */
    fun withVisibleRange(startMs: Long, endMs: Long): TimelineState {
        return this.copy(
            visibleStartMs = startMs.coerceAtLeast(0),
            visibleEndMs = endMs.coerceAtLeast(startMs.coerceAtLeast(0)),
        )
    }
    
    /**
     * Scrolls the visible range by a delta.
     */
    fun scrollBy(deltaMs: Long): TimelineState {
        val newStart = visibleStartMs + deltaMs
        val newEnd = visibleEndMs + deltaMs
        return withVisibleRange(newStart, newEnd)
    }
    
    /**
     * Adjusts the visible range to ensure the playhead is visible.
     */
    fun ensurePlayheadVisible(): TimelineState {
        if (playheadPositionMs < visibleStartMs) {
            // Playhead is before visible range, scroll left
            val newStart = playheadPositionMs - visibleDurationMs / 4
            val newEnd = newStart + visibleDurationMs
            return withVisibleRange(newStart, newEnd)
        } else if (playheadPositionMs > visibleEndMs) {
            // Playhead is after visible range, scroll right
            val newEnd = playheadPositionMs + visibleDurationMs / 4
            val newStart = newEnd - visibleDurationMs
            return withVisibleRange(newStart, newEnd)
        }
        return this
    }
    
    /**
     * Snaps a position to the grid if snap to grid is enabled.
     */
    fun snapToGrid(positionMs: Long): Long {
        return if (snapToGrid) {
            val snapped = (positionMs / gridSizeMs) * gridSizeMs
            snapped
        } else {
            positionMs
        }
    }
    
    /**
     * Calculates the pixels per millisecond at current zoom level.
     * 
     * @param pixelsPerSecond Pixels per second at 1x zoom
     */
    fun pixelsPerMs(pixelsPerSecond: Float = 100f): Float {
        return pixelsPerSecond / (1000f * zoomLevel)
    }
    
    /**
     * Calculates the milliseconds per pixel at current zoom level.
     * 
     * @param pixelsPerSecond Pixels per second at 1x zoom
     */
    fun msPerPixel(pixelsPerSecond: Float = 100f): Float {
        return (1000f * zoomLevel) / pixelsPerSecond
    }
    
    override fun toString(): String {
        return "TimelineState(playhead=${playheadPositionMs}ms, playing=$isPlaying, zoom=$zoomLevel, " +
               "snap=$snapToGrid, grid=${gridSizeMs}ms, visible=${visibleStartMs}ms-${visibleEndMs}ms)"
    }
}

/**
 * Represents the playback state of the timeline.
 */
sealed class PlaybackState : Serializable {
    
    /**
     * Playback is stopped.
     */
    object Stopped : PlaybackState()
    
    /**
     * Playback is playing.
     */
    object Playing : PlaybackState()
    
    /**
     * Playback is paused.
     */
    object Paused : PlaybackState()
    
    /**
     * Playback completed (reached end).
     */
    object Completed : PlaybackState()
    
    /**
     * Playback is buffering/loading.
     */
    object Buffering : PlaybackState()
    
    /**
     * Playback error occurred.
     */
    data class Error(val message: String, val exception: Throwable? = null) : PlaybackState()
}

/**
 * Represents the processing state for audio operations.
 */
sealed class ProcessingState : Serializable {
    
    /**
     * No operation in progress.
     */
    object Idle : ProcessingState()
    
    /**
     * Operation is in progress.
     * 
     * @property progress Progress from 0.0 to 1.0
     * @property message Current operation message
     */
    data class Processing(val progress: Float = 0f, val message: String = "Processing...") : ProcessingState()
    
    /**
     * Operation completed successfully.
     */
    data class Success(val message: String = "Operation completed") : ProcessingState()
    
    /**
     * Operation failed.
     */
    data class Error(val message: String, val exception: Throwable? = null) : ProcessingState()
    
    /**
     * Checks if processing is in progress.
     */
    val isProcessing: Boolean
        get() = this is Processing
    
    /**
     * Checks if an error occurred.
     */
    val isError: Boolean
        get() = this is Error
    
    /**
     * Gets the error message if this is an error state.
     */
    val errorMessage: String?
        get() = (this as? Error)?.message
}

/**
 * Represents the application state.
 */
data class AppState(
    val currentProjectId: String? = null,
    val projects: List<ProjectInfo> = emptyList(),
    val currentProject: Project? = null,
    val timelineState: TimelineState = TimelineState(),
    val playbackState: PlaybackState = PlaybackState.Stopped,
    val processingState: ProcessingState = ProcessingState.Idle,
    val isLoading: Boolean = false,
    val lastError: Throwable? = null,
) : Serializable {
    
    /**
     * Checks if there's a project currently loaded.
     */
    val hasProject: Boolean
        get() = currentProject != null
    
    /**
     * Checks if processing is in progress.
     */
    val isProcessing: Boolean
        get() = processingState.isProcessing
    
    /**
     * Creates a new state with a project loaded.
     */
    fun withProject(project: Project): AppState {
        return this.copy(
            currentProjectId = project.id,
            currentProject = project,
            isLoading = false,
            lastError = null,
        )
    }
    
    /**
     * Creates a new state with no project loaded.
     */
    fun withNoProject(): AppState {
        return this.copy(
            currentProjectId = null,
            currentProject = null,
        )
    }
    
    /**
     * Creates a new state with updated timeline state.
     */
    fun withTimelineState(newTimelineState: TimelineState): AppState {
        return this.copy(timelineState = newTimelineState)
    }
    
    /**
     * Creates a new state with updated playback state.
     */
    fun withPlaybackState(newPlaybackState: PlaybackState): AppState {
        return this.copy(playbackState = newPlaybackState)
    }
    
    /**
     * Creates a new state with updated processing state.
     */
    fun withProcessingState(newProcessingState: ProcessingState): AppState {
        return this.copy(processingState = newProcessingState)
    }
    
    /**
     * Creates a new state with an error.
     */
    fun withError(error: Throwable): AppState {
        return this.copy(
            lastError = error,
            isLoading = false,
        )
    }
    
    /**
     * Clears any error.
     */
    fun clearError(): AppState {
        return this.copy(lastError = null)
    }
}
