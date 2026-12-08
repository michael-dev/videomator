package org.videomator.presentation.screen.editor

import org.videomator.R
import org.videomator.presentation.localizedMessage
import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import android.graphics.Bitmap
import org.videomator.data.di.AppModule
import org.videomator.data.engine.playback.AudioPcmCache
import org.videomator.data.engine.playback.AudioMixerEngine
import org.videomator.data.engine.playback.M4aEncoder
import org.videomator.data.engine.playback.WavEncoder
import org.videomator.data.engine.playback.WavHeader
import org.videomator.data.engine.video.TextOverlayCompositor
import org.videomator.data.engine.video.TextOverlayRenderer
import org.videomator.data.engine.video.VideoPreviewPlayer
import org.videomator.domain.model.audio.ClipPreset
import org.videomator.domain.model.audio.Project
import org.videomator.domain.model.audio.Track
import org.videomator.domain.model.audio.TrackClip
import org.videomator.domain.model.state.PlaybackState
import org.videomator.domain.model.state.ProcessingState
import org.videomator.domain.model.state.ProjectHistory
import org.videomator.domain.model.state.TimelineMarker
import org.videomator.domain.model.state.TimelineState
import org.videomator.domain.model.video.AspectRatio
import org.videomator.domain.model.video.Slideshow
import org.videomator.domain.model.video.TextOverlay
import org.videomator.domain.model.video.VideoClip
import org.videomator.domain.model.video.VideoPreset
import org.videomator.domain.model.video.VideoResolution
import org.videomator.domain.model.video.VideoTrack
import org.videomator.domain.model.video.outputResolution
import org.videomator.domain.model.video.VideoTransition
import org.videomator.domain.repository.ProjectRepository
import org.videomator.domain.usecase.project.ImportAudioUseCase
import org.videomator.domain.usecase.video.ImportVideoUseCase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * Editor ViewModel for the main audio editing screen.
 *
 * Backed by the real-time [AudioMixerEngine]: every editing operation is
 * non-destructive (model-level) and is heard immediately during playback.
 *
 * @property initialProjectId ID of a saved project to load (null = new project)
 */
class EditorViewModel(
    private val initialProjectId: String? = null,
    private val appModule: AppModule = AppModule,
    private val projectRepository: ProjectRepository = AppModule.projectRepository,
) : ViewModel() {

    companion object {
        private const val TAG = "EditorViewModel"
    }

    /** Localized string from the app resources (user-facing messages). */
    private fun str(id: Int, vararg args: Any?): String =
        appModule.appContext.getString(id, *args)

    // Real-time audio engine
    private val mixer: AudioMixerEngine = appModule.audioMixerEngine
    private val pcmCache: AudioPcmCache = appModule.audioPcmCache

    // Video engine (preview player + thumbnail cache)
    val videoPreviewPlayer: VideoPreviewPlayer get() = appModule.videoPreviewPlayer
    private val thumbnailCache get() = appModule.videoThumbnailCache

    // Use cases
    private val importAudioUseCase: ImportAudioUseCase = appModule.importAudioUseCase
    private val importVideoUseCase: ImportVideoUseCase = appModule.importVideoUseCase

    // State management
    private val _uiState = MutableStateFlow<EditorUiState>(EditorUiState.Loading)
    val uiState: StateFlow<EditorUiState> = _uiState.asStateFlow()

    private val _processingState = MutableStateFlow<ProcessingState>(ProcessingState.Idle)
    val processingState: StateFlow<ProcessingState> = _processingState.asStateFlow()

    private val _timelineState = MutableStateFlow(TimelineState())
    val timelineState: StateFlow<TimelineState> = _timelineState.asStateFlow()

    /** Real playback state, straight from the mixing engine. */
    val playbackState: StateFlow<PlaybackState> = mixer.playbackState

    /**
     * Playhead position for the UI, throttled to ~30 fps while playing (the
     * engine emits at ~43 Hz; recomposing the whole timeline per tick would
     * waste frames). Emitted immediately when paused/seeking, so scrubbing
     * stays responsive.
     */
    private val _playheadUi = MutableStateFlow(0L)
    val playheadMs: StateFlow<Long> = _playheadUi.asStateFlow()

    // Selection state
    private val _selectedTrackId = MutableStateFlow<Int?>(null)
    val selectedTrackId: StateFlow<Int?> = _selectedTrackId.asStateFlow()

    private val _selectedClipIds = MutableStateFlow<Set<String>>(emptySet())
    val selectedClipIds: StateFlow<Set<String>> = _selectedClipIds.asStateFlow()

    /**
     * Selected drop point (track id + timeline position) for the next import:
     * set by tapping an empty area of a track lane, consumed by the top "+".
     */
    private val _selectedDropPoint = MutableStateFlow<Pair<Int, Long>?>(null)
    val selectedDropPoint: StateFlow<Pair<Int, Long>?> = _selectedDropPoint.asStateFlow()

    // Video selection state (independent from the audio selection)
    private val _selectedVideoTrackId = MutableStateFlow<Int?>(null)
    val selectedVideoTrackId: StateFlow<Int?> = _selectedVideoTrackId.asStateFlow()

    private val _selectedVideoClipIds = MutableStateFlow<Set<String>>(emptySet())
    val selectedVideoClipIds: StateFlow<Set<String>> = _selectedVideoClipIds.asStateFlow()

    /** Drop point (video track id + timeline position) for the next video import. */
    private val _selectedVideoDropPoint = MutableStateFlow<Pair<Int, Long>?>(null)
    val selectedVideoDropPoint: StateFlow<Pair<Int, Long>?> = _selectedVideoDropPoint.asStateFlow()

    /**
     * What the video preview should show: the base-track clip under the
     * playhead, its source position and the transport state. The preview
     * player is muted; audio always comes from the mixer (single clock).
     */
    private val _previewState = MutableStateFlow(VideoPreviewState.EMPTY)
    val previewState: StateFlow<VideoPreviewState> = _previewState.asStateFlow()

    /** Bumped whenever a new thumbnail is ready (re-renders the timeline). */
    private val _thumbnailVersion = MutableStateFlow(0)
    val thumbnailVersion: StateFlow<Int> = _thumbnailVersion.asStateFlow()

    /** Thumbnails ready to draw, keyed by "clipId|timeMs|width". */
    private val thumbnailBitmaps = mutableMapOf<String, Bitmap>()
    private var thumbnailJob: Job? = null

    /** True when the current project has unsaved changes. */
    private val _isDirty = MutableStateFlow(false)
    val isDirty: StateFlow<Boolean> = _isDirty.asStateFlow()

    /** Whether the timeline draws clip waveforms (app setting, reactive). */
    val showWaveforms: StateFlow<Boolean> =
        appModule.appSettingsRepository.waveformsEnabledFlow

    // Undo/redo history of project snapshots (the model is immutable-by-copy)
    private val history = ProjectHistory()

    private val _canUndo = MutableStateFlow(false)
    val canUndo: StateFlow<Boolean> = _canUndo.asStateFlow()

    private val _canRedo = MutableStateFlow(false)
    val canRedo: StateFlow<Boolean> = _canRedo.asStateFlow()

    private fun refreshHistoryFlags() {
        _canUndo.value = history.canUndo
        _canRedo.value = history.canRedo
    }

    /** Restores the previous project state (undo). */
    fun undo() {
        val current = currentProject ?: return
        val previous = history.undo(current) ?: return
        publishInternal(previous, markDirty = true, recordHistory = false)
    }

    /** Re-applies the last undone state (redo). */
    fun redo() {
        val current = currentProject ?: return
        val next = history.redo(current) ?: return
        publishInternal(next, markDirty = true, recordHistory = false)
    }

    /** One-shot user messages (import done, save done, ...). */
    private val _messages = MutableStateFlow<String?>(null)
    val messages: StateFlow<String?> = _messages.asStateFlow()

    /** Clears the current one-shot message. */
    fun consumeMessage() {
        _messages.value = null
    }

    private var currentProject: Project? = null
    private var prepareJob: Job? = null

    // A-B loop range. Declared before the init block: the position collector
    // below reads it synchronously on the first emission (Main.immediate).
    private val _loopRange = MutableStateFlow<Pair<Long, Long>?>(null)
    val loopRange: StateFlow<Pair<Long, Long>?> = _loopRange.asStateFlow()

    init {
        viewModelScope.launch {
            loadInitialProject()
        }
        // Keep the visible playhead in sync with the engine position.
        // NOTE: _timelineState is NOT updated per tick (its playheadPositionMs
        // is unused by the UI); only the throttled playhead flow and the video
        // preview are, so playback does not recompose the whole timeline.
        viewModelScope.launch {
            var lastUiEmit = 0L
            var lastPreviewEmit = 0L
            mixer.positionMs.collect { pos ->
                // A-B loop: jump back to the loop start when the end is reached
                val loop = _loopRange.value
                if (loop != null && mixer.isPlaying && pos >= loop.second) {
                    mixer.seekTo(loop.first)
                    return@collect
                }
                val now = System.currentTimeMillis()
                // While playing, throttle the preview state to ~30 fps (the
                // mixer emits every audio chunk, ~43 Hz): the drift
                // correction only needs 30 Hz, and every emission would
                // recompose the preview area.
                if (!mixer.isPlaying || now - lastPreviewEmit >= 33L) {
                    updatePreviewState(pos)
                    lastPreviewEmit = now
                }
                if (!mixer.isPlaying || now - lastUiEmit >= 33L) {
                    _playheadUi.value = pos
                    lastUiEmit = now
                }
            }
        }
    }

    /**
     * Loads the initial project (by ID) or creates a new one.
     */
    private suspend fun loadInitialProject() {
        _uiState.value = EditorUiState.Loading
        try {
            val project: Project? = if (initialProjectId != null) {
                val result = projectRepository.loadProject(initialProjectId)
                val loaded = result.getOrNull()
                if (loaded == null) {
                    val cause = result.errorOrNull()?.userMessage() ?: "unknown error"
                    Log.e(TAG, "Cannot load project $initialProjectId: $cause")
                    _uiState.value = EditorUiState.Error(str(R.string.project_not_found, initialProjectId))
                    return
                }
                loaded
            } else {
                null
            }
            var p = project ?: Project(name = str(R.string.untitled_project))
            // Sanitize: resolve any overlapping clips (e.g. projects edited
            // with older app versions that allowed overlaps).
            p = p.copy(tracks = p.tracks.map { it.withoutOverlaps() })
            history.clear()
            publish(p, markDirty = false)
            // Apply the user's default snap-to-grid for this session, with the
            // adaptive grid matching the initial zoom
            val z = _timelineState.value.zoomLevel
            _timelineState.value = _timelineState.value.copy(
                snapToGrid = appModule.appSettingsRepository.getSnapToGridDefault(),
                gridSizeMs = TimelineState.gridSizeForZoom(z),
            )
            // Restore the metronome preference for this session
            appModule.metronome.setEnabled(
                appModule.appSettingsRepository.getMetronomeEnabled(),
                p.tempo,
            )
            prepareProjectAsync(p)
        } catch (e: Exception) {
            _uiState.value = EditorUiState.Error(e.message ?: str(R.string.failed_load_project))
        }
    }

    /**
     * Publishes a new project snapshot to the UI and to the mixer,
     * then schedules a debounced autosave. The previous snapshot is pushed
     * onto the undo history.
     */
    private fun publish(project: Project, markDirty: Boolean = true) {
        publishInternal(project, markDirty, recordHistory = true)
    }

    private fun publishInternal(project: Project, markDirty: Boolean, recordHistory: Boolean) {
        if (recordHistory && currentProject != null) {
            history.record(currentProject!!)
        }
        currentProject = project
        // Drop selected ids that no longer exist (delete, undo, track removal...)
        val liveIds = project.allClips.map { it.id }.toSet() +
            project.allVideoClips.map { it.id }.toSet()
        _selectedClipIds.value = _selectedClipIds.value.intersect(liveIds)
        _selectedVideoClipIds.value = _selectedVideoClipIds.value.intersect(liveIds)
        _uiState.value = EditorUiState.Loaded(project)
        mixer.updateProject(project)
        appModule.metronome.setBpm(project.tempo)
        if (markDirty) _isDirty.value = true
        refreshHistoryFlags()
        updatePreviewState(mixer.positionMs.value)
        scheduleAutosave()
    }

    /** Debounced autosave so edits survive app restarts without manual saving. */
    private var autosaveJob: Job? = null

    /** The running long operation (export / merge), if any — cancellable. */
    private var processingJob: Job? = null

    /**
     * Cancels the running long operation (export, merge). The render loops
     * check the coroutine context, so cancellation stops the work promptly.
     */
    fun cancelProcessing() {
        processingJob?.cancel()
        processingJob = null
        _processingState.value = ProcessingState.Idle
        _messages.value = str(R.string.operation_cancelled)
    }

    private fun scheduleAutosave() {
        // Autosave can be disabled in Settings (manual save still works)
        if (!appModule.appSettingsRepository.getAutosaveEnabled()) return
        autosaveJob?.cancel()
        autosaveJob = viewModelScope.launch {
            delay(800)
            val project = currentProject ?: return@launch
            val savedPath = projectRepository.saveProject(project).getOrNull()
            if (savedPath != null) {
                if (project.filePath == null) {
                    // Remember the file path without republishing (avoid loops)
                    currentProject = project.copy(filePath = savedPath)
                }
                _isDirty.value = false
                ensureProjectThumbnail(project)
            }
        }
    }

    /**
     * Generates the project card thumbnail (first frame of the base video
     * clip) once, and stores its path on the project without republishing
     * (avoids autosave loops). Used by the project list.
     */
    private fun ensureProjectThumbnail(project: Project) {
        if (!project.hasVideoClips || project.thumbnailPath != null) return
        val clip = project.baseVideoTrack?.clips?.firstOrNull() ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val bmp = thumbnailCache.getThumbnail(clip, 0L, 320) ?: return@launch
                val dir = File(appModule.appContext.filesDir, "thumbs").apply { mkdirs() }
                val file = File(dir, "project_${project.id}.jpg")
                java.io.FileOutputStream(file).use { os ->
                    bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, os)
                }
                // Do NOT recycle: the bitmap is owned by the shared
                // VideoThumbnailCache LruCache and may still be referenced by
                // BitmapPainters in the UI — recycling it crashes Compose with
                // "Canvas: trying to use a recycled bitmap".
                if (currentProject?.id == project.id) {
                    currentProject = currentProject?.copy(thumbnailPath = file.absolutePath)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Project thumbnail failed", e)
            }
        }
    }

    /**
     * Decodes all clips (and pitch buffers) in the background so that
     * playback starts without delay. Video clips are decoded too: their
     * soundtracks are mixed by the same engine — via the linked audio layer
     * when the video has one (see [Project.allAudibleClips]).
     */
    private fun prepareProjectAsync(project: Project) {
        prepareJob?.cancel()
        prepareJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                pcmCache.prepareProject(project.allAudibleClips)
            } catch (e: Exception) {
                Log.e(TAG, "Error preparing clips", e)
            }
        }
    }

    /** Gets the current project. */
    fun getCurrentProject(): Project? = currentProject

    // ====================================================================
    // PROJECT MANAGEMENT
    // ====================================================================

    /**
     * Saves the current project (JSON) and reports the file path.
     */
    fun saveProject(onResult: (String?) -> Unit) {
        val project = currentProject ?: run { onResult(null); return }
        viewModelScope.launch {
            val result = projectRepository.saveProject(project)
            val path = result.getOrNull()
            if (path != null) {
                // Only the filePath changes: do not record an undo snapshot
                publishInternal(project.copy(filePath = path), markDirty = false, recordHistory = false)
                _isDirty.value = false
                ensureProjectThumbnail(project)
            }
            onResult(path)
        }
    }

    /**
     * Saves the current project as a NEW project (fork) named [newName],
     * leaving the current project open and untouched. The copy snapshots the
     * current in-memory state (including unsaved edits).
     */
    fun saveProjectAs(newName: String, onResult: (String?) -> Unit) {
        val project = currentProject ?: run { onResult(null); return }
        val name = newName.trim().ifBlank { str(R.string.name_copy, project.name) }
        viewModelScope.launch {
            val result = projectRepository.saveProjectAs(project, name)
            onResult(result.getOrNull())
        }
    }

    /** Creates a new empty project. */
    fun newProject() {
        viewModelScope.launch {
            mixer.stop()
            history.clear()
            refreshHistoryFlags()
            publish(Project(name = str(R.string.untitled_project)), markDirty = false)
            _selectedTrackId.value = null
            _selectedClipIds.value = emptySet()
            _timelineState.value = TimelineState()
        }
    }

    // ====================================================================
    // PROJECT SETTINGS (rename, video output resolution / frame rate)
    // ====================================================================

    /** Renames the current project (blank input keeps the current name). */
    fun renameProject(newName: String) {
        val project = currentProject ?: return
        val name = newName.trim().ifEmpty { project.name }
        if (name == project.name) return
        publish(project.copy(name = name))
    }

    /** Sets the video export resolution (null = keep the source resolution). */
    fun setProjectResolution(resolution: VideoResolution?) {
        val project = currentProject ?: return
        if (project.resolution == resolution) return
        publish(project.copy(resolution = resolution))
    }

    /** Sets the video export frame rate (clamped to 1..60 fps). */
    fun setProjectFrameRate(fps: Int) {
        val project = currentProject ?: return
        val clamped = fps.coerceIn(1, 60)
        if (project.frameRate == clamped) return
        publish(project.copy(frameRate = clamped))
    }

    /** Sets the export quality scale (bitrate multiplier, see Project.QUALITY_PRESETS). */
    fun setProjectQualityScale(scale: Float) {
        val project = currentProject ?: return
        val clamped = scale.coerceIn(0.1f, 4f)
        if (project.exportQualityScale == clamped) return
        publish(project.copy(exportQualityScale = clamped))
    }

    /** Sets the project tempo in BPM (drives the metronome). */
    fun setProjectTempo(bpm: Float) {
        val project = currentProject ?: return
        val clamped = bpm.coerceIn(30f, 300f)
        if (project.tempo == clamped) return
        publish(project.copy(tempo = clamped))
    }

    /**
     * Applies all project settings from the dialog in a **single** publish,
     * so "Apply" is one undo step.
     */
    fun applyProjectSettings(
        name: String,
        resolution: VideoResolution?,
        frameRate: Int,
        tempo: Float,
        qualityScale: Float,
        aspectRatio: AspectRatio? = currentProject?.aspectRatio,
    ) {
        val project = currentProject ?: return
        val updated = project.copy(
            name = name.trim().ifEmpty { project.name },
            resolution = resolution,
            aspectRatio = aspectRatio?.takeIf { it != AspectRatio.AUTO },
            frameRate = frameRate.coerceIn(1, 60),
            tempo = tempo.coerceIn(30f, 300f),
            exportQualityScale = qualityScale.coerceIn(0.1f, 4f),
        )
        if (updated.copy(modifiedAt = project.modifiedAt) == project) return
        publish(updated)
    }

    // ====================================================================
    // MARKERS (flags on the ruler, persisted with the project)
    // ====================================================================

    /** Adds a marker at the playhead. */
    fun addMarkerAtPlayhead() {
        val project = currentProject ?: return
        val n = project.markers.size + 1
        val marker = TimelineMarker(
            positionMs = mixer.positionMs.value,
            name = "M$n",
            color = TimelineMarker.PALETTE[(n - 1) % TimelineMarker.PALETTE.size],
        )
        publish(project.addMarker(marker))
    }

    /** Removes a marker (undoable). */
    fun removeMarker(markerId: String) {
        val project = currentProject ?: return
        if (project.markers.none { it.id == markerId }) return
        publish(project.removeMarker(markerId))
    }

    /** Seeks the playhead to a marker. */
    fun seekToMarker(marker: TimelineMarker) {
        mixer.seekTo(marker.positionMs)
    }

    // ====================================================================
    // A-B LOOP (playback loops between the two marks)
    // ====================================================================

    private val _scrollToMs = MutableStateFlow<Pair<Int, Long>?>(null)
    /** (request id, position ms): asks the timeline to scroll to a position. */
    val scrollToMs: StateFlow<Pair<Int, Long>?> = _scrollToMs.asStateFlow()

    /** Sets/clears the loop start (A) at the playhead. */
    fun toggleLoopStart() {
        val pos = mixer.positionMs.value
        val cur = _loopRange.value
        _loopRange.value = when {
            cur == null -> pos to (pos + 10_000L)
            cur.first == pos -> null
            else -> pos to maxOf(cur.second, pos + 1L)
        }
    }

    /** Sets/clears the loop end (B) at the playhead. */
    fun toggleLoopEnd() {
        val pos = mixer.positionMs.value
        val cur = _loopRange.value
        _loopRange.value = when {
            // A loop needs a meaningful span: refuse B at (almost) the origin
            cur == null && pos < 100L -> {
                _messages.value = str(R.string.loop_end_hint)
                null
            }
            cur == null -> 0L to pos
            cur.second == pos -> null
            pos <= cur.first -> null
            else -> cur.first to pos
        }
    }

    /** Clears the loop. */
    fun clearLoop() {
        _loopRange.value = null
    }

    // ====================================================================
    // METRONOME
    // ====================================================================

    /** Whether the metronome clicks during playback (app setting, reactive). */
    val metronomeEnabled: StateFlow<Boolean> =
        appModule.appSettingsRepository.metronomeEnabledFlow

    /** Enables/disables the metronome. */
    fun setMetronomeEnabled(on: Boolean) {
        appModule.appSettingsRepository.setMetronomeEnabled(on)
        appModule.metronome.setEnabled(on, currentProject?.tempo ?: 120f)
    }

    // ====================================================================
    // RANGE SELECTION / NUDGE / ZOOM TO SELECTION
    // ====================================================================

    /** Selects every clip (audio + video) intersecting the timeline range. */
    fun selectClipsInRange(startMs: Long, endMs: Long) {
        val project = currentProject ?: return
        // Range selection also pulls in the linked halves of any pair
        val ids = project.expandIdsWithLinks(project.clipsInRange(startMs, endMs))
        // A range selection replaces any pending drop point, like a clip tap
        _selectedDropPoint.value = null
        _selectedVideoDropPoint.value = null
        if (ids.isEmpty()) {
            _selectedClipIds.value = emptySet()
            _selectedVideoClipIds.value = emptySet()
            return
        }
        _selectedClipIds.value = project.allClips.filter { ids.contains(it.id) }.map { it.id }.toSet()
        _selectedVideoClipIds.value = project.allVideoClips.filter { ids.contains(it.id) }.map { it.id }.toSet()
    }

    /**
     * Moves all selected clips by [deltaMs] (fine positioning with the
     * on-screen arrows), resolving overlaps per track.
     */
    fun nudgeSelectedClips(deltaMs: Long) {
        val project = currentProject ?: return
        val ids = _selectedClipIds.value + _selectedVideoClipIds.value
        if (ids.isEmpty() || deltaMs == 0L) return
        publish(project.moveClipsBy(ids, deltaMs))
    }

    /**
     * Zooms the timeline so the selected clips fill the viewport.
     *
     * @return the timeline position to scroll to (the selection start), or
     *   null when nothing is selected
     */
    fun zoomToSelection(viewportWidthDp: Float): Long? {
        val project = currentProject ?: return null
        val ids = _selectedClipIds.value + _selectedVideoClipIds.value
        if (ids.isEmpty() || viewportWidthDp <= 0f) return null
        val spans = project.allClips.filter { ids.contains(it.id) }
            .map { it.timelineStartMs to it.timelineEndMs } +
            project.allVideoClips.filter { ids.contains(it.id) }
                .map { it.timelineStartMs to it.timelineEndMs }
        if (spans.isEmpty()) return null
        val start = spans.minOf { it.first }
        val end = spans.maxOf { it.second }
        val spanMs = maxOf(end - start, 1000L)
        setZoom((viewportWidthDp / spanMs) * 1000f / TimelineState.BASE_DP_PER_SEC)
        _scrollToMs.value = ((_scrollToMs.value?.first ?: 0) + 1) to start
        return start
    }

    // ====================================================================
    // TRACK SETTINGS (pan, rename)
    // ====================================================================

    /** Sets the stereo pan of a track (-1 left .. +1 right). */
    fun setTrackPan(trackId: Int, pan: Float) {
        val project = currentProject ?: return
        publish(project.updateTrack(trackId) { it.copy(pan = pan.coerceIn(-1f, 1f)) })
    }

    /** Renames a track. */
    fun renameTrack(trackId: Int, name: String) {
        val project = currentProject ?: return
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        publish(project.updateTrack(trackId) { it.copy(name = trimmed) })
    }

    // ====================================================================
    // TRACK MANAGEMENT
    // ====================================================================

    /** Adds a new empty track. */
    fun addTrack() {
        val project = currentProject ?: return
        val name = "Layer ${project.tracks.size + 1}"
        publish(project.addTrack(Track(project.tracks.size + 1, name)))
    }

    /** Removes a track and all its clips. */
    fun removeTrack(trackId: Int) {
        val project = currentProject ?: return
        val track = project.findTrack(trackId) ?: return
        val updated = project.removeTrack(trackId)
        publish(updated)
        if (_selectedTrackId.value == trackId) _selectedTrackId.value = null
        val removedIds = track.clips.map { it.id }.toSet()
        _selectedClipIds.value = _selectedClipIds.value - removedIds
    }

    /** Toggles the mute state of a track. */
    fun toggleTrackMute(trackId: Int) {
        val project = currentProject ?: return
        publish(project.updateTrack(trackId) { it.copy(isMuted = !it.isMuted) })
    }

    /** Toggles the solo state of a track. */
    fun toggleTrackSolo(trackId: Int) {
        val project = currentProject ?: return
        publish(project.updateTrack(trackId) { it.copy(isSolo = !it.isSolo) })
    }

    /** Sets the volume of a track (0.0 - 2.0). */
    fun setTrackVolume(trackId: Int, volume: Float) {
        val project = currentProject ?: return
        publish(project.updateTrack(trackId) { it.copy(volume = volume.coerceIn(0f, 2f)) })
    }

    /** Selects a track. */
    fun selectTrack(trackId: Int) {
        _selectedTrackId.value = trackId
        // A header tap selects the track, not a point: drop any pending point.
        _selectedDropPoint.value = null
    }

    /**
     * Selects the exact drop point for the next import: tapping an empty area
     * of a lane picks the track and the timeline position where the next
     * imported clip will be inserted.
     */
    fun selectDropPoint(trackId: Int, offsetMs: Long) {
        _selectedTrackId.value = trackId
        _selectedClipIds.value = emptySet()
        _selectedDropPoint.value = trackId to offsetMs.coerceAtLeast(0L)
    }

    // ====================================================================
    // CLIP MANAGEMENT
    // ====================================================================

    /**
     * Imports an audio file into the target track.
     *
     * Placement: when [offsetMs] is given (per-track "+" or a selected drop
     * point) the clip is inserted there and any overlapping later clips are
     * pushed right (insert behavior, same as the rest of the app); otherwise
     * the clip is appended after the last clip of the track. When [trackId]
     * is null, the selected drop point's track is used, then the selected
     * track, then the first track.
     */
    fun importAudio(
        uri: Uri,
        context: Context,
        trackId: Int? = null,
        offsetMs: Long? = null,
        trimStartMs: Long = 0L,
        trimEndMs: Long? = null,
    ) {
        viewModelScope.launch {
            try {
                importAudioInternal(uri, context, trackId, offsetMs, trimStartMs, trimEndMs)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Audio import failed", e)
                _processingState.value = ProcessingState.Idle
                _messages.value = str(R.string.import_failed, e.message)
            }
        }
    }

    /**
     * Loads (durationMs, waveform peaks) of an audio URI for the import trim
     * dialog. Null when the file cannot be probed/decoded.
     */
    suspend fun loadAudioWaveform(uri: Uri, peakCount: Int = 240): Pair<Long, FloatArray>? {
        val repo = appModule.audioRepository
        val ctx = appModule.appContext
        val duration = repo.getAudioDuration(ctx, uri).getOrNull() ?: return null
        val peaks = repo.getWaveformPeaks(ctx, uri, peakCount).getOrNull()
            ?: FloatArray(peakCount)
        return duration to peaks
    }

    /** Suspend core of [importAudio]; also reused by multi-file imports. */
    private suspend fun importAudioInternal(
        uri: Uri,
        context: Context,
        trackId: Int? = null,
        offsetMs: Long? = null,
        trimStartMs: Long = 0L,
        trimEndMs: Long? = null,
    ) {
        run {
            val project = currentProject ?: return@run
            val drop = _selectedDropPoint.value
            val requestedTrackId = trackId
                ?: drop?.first
                ?: _selectedTrackId.value
                ?: project.tracks.firstOrNull()?.id
            // The "+" of a VIDEO lane may be used to import audio (and vice
            // versa): map to the paired lane — A/V pairs are adjacent by design
            val targetTrackId = if (requestedTrackId != null && project.findTrack(requestedTrackId) != null) {
                requestedTrackId
            } else {
                requestedTrackId?.let { project.pairedAudioTrackIdFor(it) }
                    ?: project.tracks.firstOrNull()?.id
            }
            // When null, the use case creates a track (unified projects may
            // have all audio tracks removed).
            val placeAt = offsetMs ?: drop?.second?.takeIf { drop.first == targetTrackId }
            _processingState.value = ProcessingState.Processing(0f, str(R.string.importing_audio))

            val result = importAudioUseCase.importAudio(
                project = project,
                trackId = targetTrackId,
                uri = uri,
                context = context,
                startTrimMs = trimStartMs,
                endTrimMs = trimEndMs,
            )

            _processingState.value = ProcessingState.Idle

            result.onSuccess { updated ->
                // The use case appends the new clip at the end of the track;
                // place it at the requested position (or after the last clip).
                val trackAfter = targetTrackId?.let { updated.findTrack(it) }
                val newClip = trackAfter?.clips?.lastOrNull()
                if (trackAfter != null && newClip != null && targetTrackId != null) {
                    val others = trackAfter.clips.dropLast(1)
                    val placed = when {
                        placeAt != null -> newClip.copy(offsetMs = placeAt)
                        others.isEmpty() -> newClip
                        else -> newClip.copy(
                            offsetMs = others.maxOfOrNull { it.timelineEndMs } ?: 0L
                        )
                    }
                    var withPosition = updated.updateTrack(targetTrackId) { track ->
                        track.copy(clips = (others + placed).toMutableList())
                    }
                    if (placeAt != null) {
                        // Inserting at an arbitrary point can overlap later
                        // clips: push them right (insert behavior).
                        withPosition = withPosition.resolvingOverlapsIn(targetTrackId)
                    }
                    publish(withPosition)
                    prepareProjectAsync(withPosition)
                } else {
                    publish(updated)
                    prepareProjectAsync(updated)
                }
                _messages.value = str(R.string.imported_x, newClip?.name ?: "audio")
                if (placeAt != null) {
                    // The drop point has been consumed by this import.
                    _selectedDropPoint.value = null
                }
            }.onError { error ->
                // Operational errors (import/merge/record) surface as a
                // one-shot message, not as a full-screen error
                _messages.value = error.localizedMessage(appModule.appContext)
            }
        }
    }

    /**
     * Imports a media file, routing by content type: video files go to the
     * video tracks, audio files to the audio tracks. Unified projects load
     * both freely — no project "type" to choose.
     */
    fun importMedia(uri: Uri, context: Context, trackId: Int? = null, offsetMs: Long? = null) {
        val mime = context.contentResolver.getType(uri)?.lowercase().orEmpty()
        when {
            mime.startsWith("video/") -> importVideo(uri, context, trackId, offsetMs)
            mime.startsWith("image/") || isImageFileUri(uri) ->
                importImage(uri, context, trackId, offsetMs)
            else -> importAudio(uri, context, trackId, offsetMs)
        }
    }

    /** Extension-based fallback for providers that return no MIME type. */
    private fun isImageFileUri(uri: Uri): Boolean {
        val ext = uri.lastPathSegment?.substringAfterLast('.', "")?.lowercase().orEmpty()
        return ext in setOf("jpg", "jpeg", "png", "webp")
    }

    /**
     * Imports several media files in one gesture (multi-select picker).
     * The first file honors [offsetMs] (drop point); the rest are appended
     * one after another, each routed by content type like [importMedia].
     */
    fun importMediaList(uris: List<Uri>, context: Context, trackId: Int? = null, offsetMs: Long? = null) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            try {
                for ((index, uri) in uris.withIndex()) {
                    val mime = context.contentResolver.getType(uri)?.lowercase().orEmpty()
                    val placeAt = if (index == 0) offsetMs else null
                    when {
                        mime.startsWith("video/") ->
                            importVideoInternal(uri, context, trackId, placeAt)
                        mime.startsWith("image/") || isImageFileUri(uri) ->
                            importImageInternal(uri, context, trackId, placeAt)
                        else -> importAudioInternal(uri, context, trackId, placeAt)
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Multi-import failed", e)
                _processingState.value = ProcessingState.Idle
                _messages.value = str(R.string.import_failed, e.message)
            }
        }
    }

    /**
     * Selects a clip.
     *
     * With [multiSelect] the clip is toggled in the current selection:
     * selecting a second clip keeps the previous ones, tapping an already
     * selected clip deselects it. Without [multiSelect], only this clip
     * remains selected.
     */
    fun selectClip(clipId: String, multiSelect: Boolean = false) {
        val current = _selectedClipIds.value.toMutableSet()
        if (multiSelect) {
            if (!current.add(clipId)) current.remove(clipId)
        } else {
            current.clear()
            current.add(clipId)
        }
        _selectedClipIds.value = current
        // Selecting a clip replaces a pending drop point.
        _selectedDropPoint.value = null
    }

    /** Clears all selections (audio and video). */
    fun clearSelections() {
        _selectedTrackId.value = null
        _selectedClipIds.value = emptySet()
        _selectedDropPoint.value = null
        _selectedVideoTrackId.value = null
        _selectedVideoClipIds.value = emptySet()
        _selectedVideoDropPoint.value = null
    }

    /** Selects every clip of the project (audio and video). */
    fun selectAllClips() {
        val project = currentProject ?: return
        _selectedClipIds.value = project.allClips.map { it.id }.toSet()
        _selectedVideoClipIds.value = project.allVideoClips.map { it.id }.toSet()
        _selectedDropPoint.value = null
        _selectedVideoDropPoint.value = null
    }

    /** Applies overlap resolution to one track of the project. */
    private fun Project.resolvingOverlapsIn(trackId: Int): Project =
        updateTrack(trackId) { it.withoutOverlaps() }

    /** Moves a clip on the timeline (no overlaps allowed in the track). */
    fun moveClip(trackId: Int, clipId: String, offsetMs: Long) {
        val project = currentProject ?: return
        publish(project.moveAudioClipLinked(trackId, trackId, clipId, offsetMs))
    }

    /**
     * Moves a clip from one track to another (drag & drop between layers).
     * When the clip is the audio layer of a linked video clip, the video moves
     * too, to the video layer paired with the target audio layer.
     */
    fun moveClipToTrack(fromTrackId: Int, toTrackId: Int, clipId: String, newOffsetMs: Long) {
        val project = currentProject ?: return
        publish(project.moveAudioClipLinked(fromTrackId, toTrackId, clipId, newOffsetMs))
        _selectedClipIds.value = setOf(clipId)
    }

    /**
     * Sets non-destructive trims from finger drags on the clip edges.
     * The clip can be shortened and extended again within the source bounds.
     */
    fun trimClipEdges(trackId: Int, clipId: String, startTrimMs: Long, endTrimMs: Long) {
        val project = currentProject ?: return
        publish(project.updateTrack(trackId) { track ->
            track.copy(
                clips = track.clips.map {
                    if (it.id == clipId) {
                        it.copy(startTrimMs = startTrimMs, endTrimMs = endTrimMs).normalized()
                    } else {
                        it
                    }
                }.toMutableList()
            )
        })
    }

    /**
     * Splits a clip at an arbitrary timeline position (non-destructive).
     * The two resulting clips reference the same source with different trims.
     */
    fun splitClip(trackId: Int, clipId: String, atTimelineMs: Long) {
        val project = currentProject ?: return
        val (updated, leftId) = project.splitAudioClipLinked(trackId, clipId, atTimelineMs)
        if (updated === project) return
        publish(updated)
        _selectedClipIds.value = setOf(leftId)
    }

    /**
     * Pure split of one audio clip: returns the updated project plus the ids
     * of the left and right parts (unchanged project + empty ids when the
     * split is invalid).
     */
    private fun Project.splitAudioClipAt(
        trackId: Int,
        clipId: String,
        atTimelineMs: Long,
    ): Triple<Project, String, String> {
        val track = findTrack(trackId) ?: return Triple(this, "", "")
        val clip = track.clips.find { it.id == clipId } ?: return Triple(this, "", "")

        val clipStart = clip.timelineStartMs
        val clipEnd = clip.timelineEndMs
        if (clipEnd - clipStart < 2 * TrackClip.MIN_VISIBLE_MS) return Triple(this, "", "")
        val split = atTimelineMs.coerceIn(clipStart + TrackClip.MIN_VISIBLE_MS, clipEnd - TrackClip.MIN_VISIBLE_MS)

        val relMs = split - clipStart
        val srcSplit = clip.startTrimMs + (relMs * clip.speed).toLong()

        val left = clip.copy(endTrimMs = srcSplit, fadeOutMs = 0L)
        val right = clip.copy(
            id = UUID.randomUUID().toString(),
            offsetMs = split,
            startTrimMs = srcSplit,
            fadeInMs = 0L,
        )

        val newClips = track.clips.flatMap { c ->
            if (c.id == clipId) listOf(left, right) else listOf(c)
        }.toMutableList()

        return Triple(updateTrack(trackId) { it.copy(clips = newClips) }, left.id, right.id)
    }

    /**
     * Split of one audio clip that also splits the linked video clip (when
     * the clip is an audio layer of a video): the two new pairs are re-linked
     * (left-left, right-right).
     */
    private fun Project.splitAudioClipLinked(
        trackId: Int,
        clipId: String,
        atTimelineMs: Long,
    ): Triple<Project, String, String> {
        val (afterAudio, leftId, rightId) = splitAudioClipAt(trackId, clipId, atTimelineMs)
        if (afterAudio === this) return Triple(this, "", "")
        val videoClipId = findClip(clipId)?.second?.linkedVideoClipId ?: return Triple(afterAudio, leftId, rightId)
        val (videoTrack, _) = findVideoClip(videoClipId) ?: return Triple(afterAudio, leftId, rightId)
        val (afterBoth, _, videoRightId) = afterAudio.splitVideoClipAt(videoTrack.id, videoClipId, atTimelineMs)
        if (afterBoth === afterAudio) return Triple(afterAudio, leftId, rightId)
        // The right audio piece must point at the right video piece
        val relinked = afterBoth.updateTrack(trackId) { t ->
            t.copy(
                clips = t.clips.map { c ->
                    if (c.id == rightId) c.copy(linkedVideoClipId = videoRightId) else c
                }.toMutableList(),
            )
        }
        return Triple(relinked, leftId, rightId)
    }

    /**
     * Splits **every** clip (all audio and video tracks) that spans the
     * playhead, in a single undoable edit. Linked A/V pairs are split once,
     * as a unit.
     */
    fun splitAllAtPlayhead() {
        val project = currentProject ?: return
        val playhead = mixer.positionMs.value
        var updated = project
        val audioJobs = project.tracks.flatMap { t ->
            t.clips.filter {
                playhead > it.timelineStartMs + TrackClip.MIN_VISIBLE_MS &&
                    playhead < it.timelineEndMs - TrackClip.MIN_VISIBLE_MS
            }.map { t.id to it.id }
        }
        val videoJobs = project.videoTracks.flatMap { t ->
            t.clips.filter {
                playhead > it.timelineStartMs + VideoClip.MIN_VISIBLE_MS &&
                    playhead < it.timelineEndMs - VideoClip.MIN_VISIBLE_MS
            }.map { t.id to it.id }
        }
        for ((trackId, clipId) in audioJobs) {
            updated = updated.splitAudioClipLinked(trackId, clipId, playhead).first
        }
        for ((trackId, clipId) in videoJobs) {
            // Skip videos already split as the linked counterpart of an audio
            // clip above (their left piece ends exactly at the playhead now)
            val current = updated.findVideoClip(clipId)?.second
            if (current != null &&
                playhead > current.timelineStartMs + VideoClip.MIN_VISIBLE_MS &&
                playhead < current.timelineEndMs - VideoClip.MIN_VISIBLE_MS
            ) {
                updated = updated.splitVideoClipLinked(trackId, clipId, playhead).first
            }
        }
        if (updated !== project) publish(updated)
    }

    /**
     * Splits all selected clips that span the playhead.
     */
    fun splitSelectedAtPlayhead() {
        val project = currentProject ?: return
        val playhead = mixer.positionMs.value
        val ids = _selectedClipIds.value
        for (track in project.tracks) {
            for (clip in track.clips) {
                if (ids.contains(clip.id) &&
                    playhead > clip.timelineStartMs + TrackClip.MIN_VISIBLE_MS &&
                    playhead < clip.timelineEndMs - TrackClip.MIN_VISIBLE_MS
                ) {
                    splitClip(track.id, clip.id, playhead)
                    return
                }
            }
        }
    }

    /**
     * Deletes the selected clips. When [closeGaps] is true (ripple delete)
     * the clips after each removed one shift left, closing the gap.
     */
    fun deleteSelectedClips(closeGaps: Boolean = false) {
        val project = currentProject ?: return
        var ids = _selectedClipIds.value
        if (ids.isEmpty()) return
        // Deleting one half of a linked pair deletes the other half too
        ids = project.expandIdsWithLinks(ids)
        var updated = project
        for (track in project.tracks) {
            updated = updated.updateTrack(track.id) { it.removeClips(ids, closeGaps) }
        }
        for (track in project.videoTracks) {
            updated = updated.updateVideoTrack(track.id) { it.removeClips(ids, closeGaps) }
        }
        publish(updated)
        _selectedClipIds.value = emptySet()
        _selectedVideoClipIds.value = _selectedVideoClipIds.value - ids
    }

    /** Duplicates the selected clips, placing copies right after the originals. */
    fun duplicateSelectedClips() {
        val project = currentProject ?: return
        val ids = _selectedClipIds.value
        if (ids.isEmpty()) return
        var updated = project
        val newIds = mutableSetOf<String>()
        // old audio clip id -> new copy id, for re-linking the video halves
        val newAudioIds = mutableMapOf<String, String>()
        for (track in project.tracks) {
            val duplicates = track.clips.filter { ids.contains(it.id) }.map {
                val copy = it.copy(id = UUID.randomUUID().toString(), offsetMs = it.timelineEndMs)
                newIds.add(copy.id)
                newAudioIds[it.id] = copy.id
                copy
            }
            if (duplicates.isNotEmpty()) {
                updated = updated.updateTrack(track.id) { t ->
                    t.copy(clips = (t.clips + duplicates).toMutableList())
                }
            }
        }
        // Duplicate the linked video clips of the duplicated audio layers
        for ((oldAudioId, newAudioId) in newAudioIds) {
            project.findLinkedVideoOf(oldAudioId)?.let { (videoTrack, videoClip) ->
                val videoDup = videoClip.copy(
                    id = UUID.randomUUID().toString(),
                    offsetMs = videoClip.timelineEndMs,
                )
                updated = updated.updateVideoTrack(videoTrack.id) { t ->
                    t.copy(clips = (t.clips + videoDup).toMutableList())
                }
                // Re-link the new audio copy to the new video copy
                updated = updated.updateTrack(
                    updated.findClip(newAudioId)!!.first.id,
                ) { t ->
                    t.copy(
                        clips = t.clips.map {
                            if (it.id == newAudioId) it.copy(linkedVideoClipId = videoDup.id) else it
                        }.toMutableList(),
                    )
                }
            }
        }
        publish(updated)
        _selectedClipIds.value = newIds
    }

    /**
     * Merges the selected clips of a track into a single rendered clip.
     */
    fun mergeSelectedClips() {
        val project = currentProject ?: return
        val ids = _selectedClipIds.value
        if (ids.size < 2) return

        val track = project.tracks.find { t -> t.clips.count { ids.contains(it.id) } >= 2 } ?: return
        val clips = track.clips.filter { ids.contains(it.id) }.sortedBy { it.timelineStartMs }

        // Fast path: contiguous same-source clips with identical settings (the
        // usual result of one or more splits) merge instantly at the model
        // level — no render, no new file.
        TrackClip.losslessMergeOrNull(clips)?.let { mergedClip ->
            // Keep the link when every merged clip was the audio layer of the
            // same video clip
            val link = clips.map { it.linkedVideoClipId }.distinct()
                .singleOrNull()
            val merged = mergedClip.copy(linkedVideoClipId = link)
            val updated = project.updateTrack(track.id) { t ->
                t.copy(
                    clips = (t.clips.filterNot { ids.contains(it.id) } + merged).toMutableList(),
                )
            }
            publish(updated)
            prepareProjectAsync(updated)
            _selectedClipIds.value = setOf(merged.id)
            return
        }

        val fromMs = clips.first().timelineStartMs
        val toMs = clips.maxOf { it.timelineEndMs }

        processingJob = viewModelScope.launch {
            _processingState.value = ProcessingState.Processing(0f, str(R.string.merging_clips))
            try {
                val rendered = withContext(Dispatchers.Default) {
                    mixer.renderTrackRange(track, fromMs, toMs)
                }
                val mergedFile = File(
                    File(appModule.appContext.filesDir, "renders").apply { mkdirs() },
                    "merged_${UUID.randomUUID()}.wav",
                )
                WavEncoder.write(rendered.pcm, mergedFile)

                val mergedClip = TrackClip(
                    id = UUID.randomUUID().toString(),
                    uri = mergedFile.absolutePath,
                    name = clips.first().name,
                    offsetMs = fromMs,
                    durationMs = rendered.durationMs,
                    endTrimMs = rendered.durationMs,
                )
                val updated = project.updateTrack(track.id) { t ->
                    t.copy(
                        clips = (t.clips.filterNot { ids.contains(it.id) } + mergedClip).toMutableList(),
                    )
                }
                publish(updated)
                prepareProjectAsync(updated)
                _selectedClipIds.value = setOf(mergedClip.id)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Merge failed", e)
                _messages.value = str(R.string.merge_failed_msg, e.message)
            } finally {
                _processingState.value = ProcessingState.Idle
            }
        }
    }

    // ====================================================================
    // CLIP SETTINGS (volume, pitch, speed, fades) — instant, non-destructive
    // ====================================================================

    private fun updateSelectedClips(transform: (TrackClip) -> TrackClip) {
        val project = currentProject ?: return
        val ids = _selectedClipIds.value
        if (ids.isEmpty()) return
        var updated = project
        for (track in project.tracks) {
            updated = updated.updateTrack(track.id) { t ->
                t.copy(
                    clips = t.clips.map { if (ids.contains(it.id)) transform(it) else it }.toMutableList(),
                )
            }
            // Speed changes alter the timeline duration: keep the track overlap-free
            updated = updated.resolvingOverlapsIn(track.id)
        }
        // Single publish: one undo snapshot per logical edit, not per track
        publish(updated)
    }

    /** Sets the volume of the selected clips (0.0 - 2.0). */
    fun setSelectedClipsVolume(volume: Float) {
        updateSelectedClips { it.copy(volume = volume.coerceIn(0f, TrackClip.MAX_VOLUME)) }
    }

    /** Sets the pitch of the selected clips in semitones (-12..+12). */
    fun setSelectedClipsPitch(semitones: Float) {
        updateSelectedClips { it.copy(pitch = semitones.coerceIn(TrackClip.MIN_PITCH, TrackClip.MAX_PITCH)) }
        preparePitchAsync()
    }

    /** Sets the speed of the selected clips (0.25x - 4.0x). */
    fun setSelectedClipsSpeed(speed: Float) {
        updateSelectedClips {
            it.copy(speed = speed.coerceIn(TrackClip.MIN_SPEED, TrackClip.MAX_SPEED))
        }
    }

    /** Sets the fade-in of the selected clips in milliseconds. */
    fun setSelectedClipsFadeIn(fadeMs: Long) {
        updateSelectedClips { it.copy(fadeInMs = fadeMs.coerceAtLeast(0L)) }
    }

    /** Sets the fade-out of the selected clips in milliseconds. */
    fun setSelectedClipsFadeOut(fadeMs: Long) {
        updateSelectedClips { it.copy(fadeOutMs = fadeMs.coerceAtLeast(0L)) }
    }

    /** Resets all settings of the selected clips. */
    fun resetSelectedClips() {
        updateSelectedClips { it.copy(volume = 1f, pitch = 0f, speed = 1f, fadeInMs = 0, fadeOutMs = 0) }
    }

    /**
     * Applies an audio [preset] (volume/pitch/speed/fades bundle) to all
     * selected clips in one step.
     */
    fun applyAudioPresetToSelected(preset: ClipPreset) {
        updateSelectedClips { preset.applyTo(it) }
        if (preset.pitch != null) preparePitchAsync()
    }

    /** Pre-computes pitch-shifted buffers for the selected clips. */
    private fun preparePitchAsync() {
        val project = currentProject ?: return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                pcmCache.prepareProject(project.allClips.filter { it.pitch != 0f })
            } catch (e: Exception) {
                Log.e(TAG, "Pitch preparation failed", e)
            }
        }
    }

    /**
     * Waveform peaks of the clip source (whole file), for timeline drawing.
     * Null while the file has not been decoded yet.
     */
    fun getPeaksForClip(clip: TrackClip): FloatArray? =
        try {
            pcmCache.getBase(clip.uri)?.peaks
        } catch (e: Exception) {
            null
        }

    /**
     * Drags the left edge of a clip: changes both its timeline offset and
     * the start trim (extending reveals more of the source). Overlapping
     * clips in the track are pushed right.
     */
    fun trimClipStartEdge(trackId: Int, clipId: String, newOffsetMs: Long, newStartTrimMs: Long) {
        val project = currentProject ?: return
        val updated = project.updateTrack(trackId) { track ->
            track.copy(
                clips = track.clips.map {
                    if (it.id == clipId) {
                        it.copy(
                            offsetMs = newOffsetMs.coerceAtLeast(0),
                            startTrimMs = newStartTrimMs,
                        ).normalized()
                    } else {
                        it
                    }
                }.toMutableList()
            )
        }
        publish(updated.resolvingOverlapsIn(trackId))
    }

    /**
     * Drags the right edge of a clip: changes the end trim
     * (extending reveals more of the source, up to its full duration).
     * Overlapping clips in the track are pushed right.
     */
    fun trimClipEndEdge(trackId: Int, clipId: String, newEndTrimMs: Long) {
        val project = currentProject ?: return
        val updated = project.updateTrack(trackId) { track ->
            track.copy(
                clips = track.clips.map {
                    if (it.id == clipId) {
                        it.copy(endTrimMs = newEndTrimMs).normalized()
                    } else {
                        it
                    }
                }.toMutableList()
            )
        }
        publish(updated.resolvingOverlapsIn(trackId))
    }

    // ====================================================================
    // RECORDING (microphone -> new clip at the playhead)
    // ====================================================================

    /** True while a microphone recording is in progress. */
    val isRecording: StateFlow<Boolean> = appModule.micRecorder.isRecording

    /** Live microphone level (RMS 0..1) for the recording dialog meter. */
    val micLevel: StateFlow<Float> = appModule.micRecorder.level

    /**
     * Starts a microphone recording. The caller must hold the RECORD_AUDIO
     * runtime permission. Returns false when the mic cannot be opened.
     */
    fun startRecording(): Boolean {
        val dir = File(appModule.appContext.filesDir, "recordings").apply { mkdirs() }
        val file = File(dir, "rec_${UUID.randomUUID()}.wav")
        val started = appModule.micRecorder.start(file)
        if (!started) _messages.value = str(R.string.mic_unavailable)
        return started
    }

    /** Stops the recording and adds it as a clip at the playhead. */
    fun stopRecordingAndAdd() {
        val file = appModule.micRecorder.stop() ?: return
        // Discard recordings that are too short to be a usable clip
        if (file.length() <= WavHeader.HEADER_BYTES + 200) {
            file.delete()
            _messages.value = str(R.string.recording_too_short)
            return
        }
        viewModelScope.launch {
            try {
                addRecordingAsClip(file)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Add recording failed", e)
                _processingState.value = ProcessingState.Idle
                _messages.value = str(R.string.recording_add_failed, e.message)
            }
        }
    }

    /** Stops the recording and discards it. */
    fun cancelRecording() {
        appModule.micRecorder.cancel()
    }

    /**
     * Turns a finished recording file into a clip placed at the playhead on
     * the drop-point track (or selected/first track), pushing overlapping
     * clips right (insert behavior), and selects it.
     */
    private suspend fun addRecordingAsClip(file: File) {
        val project = currentProject ?: return
        val drop = _selectedDropPoint.value
        val trackId = drop?.first ?: _selectedTrackId.value ?: project.tracks.firstOrNull()?.id
        _processingState.value = ProcessingState.Processing(0f, str(R.string.adding_recording))
        val result = appModule.recordAudioUseCase.addRecording(
            project, trackId, file, appModule.appContext
        )
        _processingState.value = ProcessingState.Idle
        result.onSuccess { updated ->
            val targetId = trackId ?: updated.tracks.firstOrNull()?.id
            val trackAfter = targetId?.let { updated.findTrack(it) }
            val newClip = trackAfter?.clips?.lastOrNull()
            if (trackAfter != null && newClip != null && targetId != null) {
                val others = trackAfter.clips.dropLast(1)
                val placed = newClip.copy(offsetMs = mixer.positionMs.value.coerceAtLeast(0))
                var withPosition = updated.updateTrack(targetId) { t ->
                    t.copy(clips = (others + placed).toMutableList())
                }
                withPosition = withPosition.resolvingOverlapsIn(targetId)
                publish(withPosition)
                prepareProjectAsync(withPosition)
                _selectedClipIds.value = setOf(newClip.id)
            } else {
                publish(updated)
                prepareProjectAsync(updated)
            }
            _messages.value = str(R.string.recording_added)
            _selectedDropPoint.value = null
        }.onError { error ->
            _messages.value = error.localizedMessage(appModule.appContext)
        }
    }

    // ====================================================================
    // TIMELINE
    // ====================================================================

    /** Seeks to a timeline position (clamped to the project duration). */
    fun seekTo(positionMs: Long) {
        val maxMs = currentProject?.totalDurationMs ?: Long.MAX_VALUE
        mixer.seekTo(positionMs.coerceIn(0L, maxMs))
    }

    /** Moves the playhead by [deltaMs] (relative scrub, e.g. drag on the preview). */
    fun seekBy(deltaMs: Long) {
        if (deltaMs == 0L) return
        val maxMs = currentProject?.totalDurationMs ?: Long.MAX_VALUE
        mixer.seekTo((mixer.positionMs.value + deltaMs).coerceIn(0L, maxMs))
    }

    // ====================================================================
    // ZOOM (adaptive: auto-fits the whole project until the user zooms)
    // ====================================================================

    /** True once the user has zoomed manually (disables auto-fit). */
    private var hasUserZoomed = false

    /** Multiplies the current zoom by [factor] (pinch-to-zoom), clamped. */
    fun zoomBy(factor: Float) {
        setZoom(_timelineState.value.zoomLevel * factor)
    }

    /** Manual zoom (pinch or buttons): disables auto-fit. */
    fun setZoom(zoom: Float) {
        hasUserZoomed = true
        val z = zoom.coerceIn(TimelineState.MIN_ZOOM, TimelineState.MAX_ZOOM)
        // The snap grid follows the zoom (like the ruler ticks)
        _timelineState.value = _timelineState.value
            .withZoomLevel(z)
            .withGridSize(TimelineState.gridSizeForZoom(z))
    }

    /** Whether the timeline should auto-fit the whole project width. */
    fun shouldAutoFit(): Boolean = !hasUserZoomed

    /**
     * Sets the zoom level that fits the whole project (or a minimum of
     * 10 seconds for empty projects) into the given viewport width in dp.
     */
    fun fitToContent(viewportWidthDp: Float) {
        if (viewportWidthDp <= 0f) return
        hasUserZoomed = false
        val durationMs = maxOf(currentProject?.totalDurationMs ?: 0L, 10_000L)
        val zoom = (viewportWidthDp / durationMs) * 1000f / TimelineState.BASE_DP_PER_SEC
        val z = zoom.coerceIn(TimelineState.MIN_ZOOM, TimelineState.MAX_ZOOM)
        _timelineState.value = _timelineState.value
            .withZoomLevel(z)
            .withGridSize(TimelineState.gridSizeForZoom(z))
    }

    /** Toggles snapping. */
    fun toggleSnap() {
        _timelineState.value = _timelineState.value.withToggledSnapToGrid()
    }

    // ====================================================================
    // PLAYBACK
    // ====================================================================

    /**
     * Toggles play/pause. Missing clips are decoded before playback starts.
     * After completion, playback restarts from the beginning (or from the
     * loop start when an A-B loop is set and the playhead is outside it).
     */
    fun togglePlayback() {
        if (mixer.isPlaying) {
            mixer.pause()
            return
        }
        val project = currentProject ?: return
        if (project.totalDurationMs <= 0) return
        if (mixer.playbackState.value is PlaybackState.Completed) {
            mixer.stop(0)
        }
        viewModelScope.launch {
            try {
                val missing = project.allAudibleClips
                    .filter { pcmCache.getPlayable(it) == null }
                if (missing.isNotEmpty()) {
                    _processingState.value = ProcessingState.Processing(0f, str(R.string.preparing_playback))
                    pcmCache.prepareProject(missing)
                    _processingState.value = ProcessingState.Idle
                }
                var startMs = mixer.positionMs.value
                val loop = _loopRange.value
                if (loop != null && (startMs < loop.first || startMs >= loop.second)) {
                    startMs = loop.first
                }
                mixer.play(startMs)
                updatePreviewState(mixer.positionMs.value)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // A missing/corrupt clip must not crash the app (an uncaught
                // exception in viewModelScope would)
                Log.e(TAG, "Playback failed", e)
                _processingState.value = ProcessingState.Idle
                _messages.value = str(R.string.playback_failed, e.message)
            }
        }
    }

    /** Stops playback and resets the playhead. */
    fun stopPlayback(atMs: Long = 0L) {
        mixer.stop(atMs)
    }

    // ====================================================================
    // EXPORT
    // ====================================================================

    /**
     * Exports the whole project. Unified projects export by format:
     * "mp4" renders the full timeline (video tracks composited + audio
     * mixed); "wav"/"m4a" mix down the audio (audio clips + video clip
     * soundtracks) to a single audio file.
     *
     * @param uri Destination URI (SAF)
     * @param format "mp4", "wav" or "m4a"
     */
    fun exportProject(uri: Uri, format: String) {
        val project = currentProject ?: return
        if (format.equals("mp4", ignoreCase = true)) {
            exportVideo(uri)
            return
        }
        if (project.totalDurationMs <= 0) {
            _messages.value = str(R.string.nothing_to_export)
            return
        }
        processingJob = viewModelScope.launch {
            try {
                _processingState.value = ProcessingState.Processing(0f, str(R.string.preparing_clips))
                pcmCache.prepareProject(project.allClips)

                _processingState.value = ProcessingState.Processing(0.1f, str(R.string.mixing))
                val rendered = withContext(Dispatchers.Default) {
                    mixer.renderOffline(project) { p ->
                        _processingState.value =
                            ProcessingState.Processing(0.1f + p * 0.7f, str(R.string.mixing))
                    }
                }

                _processingState.value =
                    ProcessingState.Processing(0.9f, str(R.string.encoding_x, format.uppercase()))
                val resolver = appModule.appContext.contentResolver
                withContext(Dispatchers.IO) {
                    resolver.openOutputStream(uri)?.use { os ->
                        if (format.equals("m4a", ignoreCase = true)) {
                            M4aEncoder.encodeToStream(
                                rendered.pcm,
                                File(appModule.appContext.cacheDir, "export"),
                                os,
                                bitRate = (M4aEncoder.DEFAULT_BIT_RATE * project.exportQualityScale)
                                    .toInt(),
                            )
                        } else {
                            WavEncoder.write(rendered.pcm, os)
                        }
                    } ?: throw IllegalStateException("Cannot open output stream")
                }

                _processingState.value = ProcessingState.Idle
                _uiState.value = EditorUiState.ExportSuccess(uri.toString())
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Export failed", e)
                _processingState.value = ProcessingState.Idle
                _messages.value = str(R.string.export_failed_msg, e.message)
            }
        }
    }

    // ====================================================================
    // VIDEO — preview state
    // ====================================================================

    /**
     * Recomputes what the video preview should show for the given playhead
     * position: the base-track clip under the playhead and its source time.
     */
    private fun updatePreviewState(posMs: Long) {
        val project = currentProject
        if (project == null || project.videoTracks.isEmpty()) {
            _previewState.value = VideoPreviewState.EMPTY
            return
        }
        val playing = mixer.isPlaying
        val baseClips = project.baseVideoTrack?.clips.orEmpty()
        // Export frame shape (picture format), so the preview shows the bars
        val frameAspect = project.outputResolution().let { it.width.toFloat() / it.height }
        // A clip owns [timelineStartMs, timelineEndMs); the end is exclusive so
        // that a playhead resting exactly on a cut point shows the next clip.
        // Exception: when the playhead rests exactly on a clip's end (e.g. right
        // after playback completes at the project end), show that clip's last
        // frame — otherwise the preview state loses the clip dimensions and
        // rotation and the held frame gets stretched into a 16:9 fallback box.
        val clip = baseClips.firstOrNull {
            posMs >= it.timelineStartMs && posMs < it.timelineEndMs
        } ?: baseClips.lastOrNull { it.timelineEndMs == posMs }
        _previewState.value = if (clip != null) {
            val sourceMs = (clip.startTrimMs + (posMs - clip.offsetMs) * clip.speed)
                .toLong()
                .coerceIn(0L, clip.durationMs.coerceAtLeast(0L))
            // Next base-track clip (for preloading the preview player before
            // the playhead reaches the cut) and time left in the current clip.
            val idx = baseClips.indexOfFirst { it.id == clip.id }
            val nextClip = baseClips.getOrNull(idx + 1)
            VideoPreviewState(
                // Photos are drawn by the preview itself, not the player
                clipPath = if (clip.isImage) null else clip.uri,
                baseImagePath = if (clip.isImage) clip.uri else null,
                baseImageOpacity = if (clip.isImage) {
                    clip.fadeGainAt(posMs - clip.offsetMs, clip.timelineDurationMs)
                } else 1f,
                baseImageZoom = if (clip.isImage && clip.kenBurns) {
                    Slideshow.kenBurnsZoom(posMs - clip.offsetMs, clip.timelineDurationMs)
                } else 1f,
                sourceMs = sourceMs,
                isPlaying = playing,
                clipId = clip.id,
                userRotation = clip.normalizedRotation,
                flipHorizontal = clip.flipHorizontal,
                flipVertical = clip.flipVertical,
                displayWidth = clip.displayWidth,
                displayHeight = clip.displayHeight,
                nextClipPath = nextClip?.takeIf { !it.isImage }?.uri,
                msToClipEnd = (clip.timelineEndMs - posMs).coerceAtLeast(0L),
                overlays = overlayPreviewsAt(project, posMs),
                frameAspect = frameAspect,
                transition = transitionPreviewAt(project, posMs),
            )
        } else {
            VideoPreviewState(
                clipPath = null,
                sourceMs = 0L,
                isPlaying = playing,
                clipId = null,
                overlays = overlayPreviewsAt(project, posMs),
                frameAspect = frameAspect,
            )
        }
    }

    /**
     * The PiP overlay clips active at [posMs] (one per non-muted overlay
     * track, in track order = z-order), with their source position and the
     * composited opacity (user opacity x fade envelope).
     */
    private fun overlayPreviewsAt(project: Project, posMs: Long): List<OverlayPreviewState> {
        return project.overlayVideoTracks
            .filter { !it.isMuted }
            .mapNotNull { track ->
                val clip = track.clips.firstOrNull {
                    posMs >= it.timelineStartMs && posMs < it.timelineEndMs
                } ?: return@mapNotNull null
                val sourceMs = (clip.startTrimMs + (posMs - clip.offsetMs) * clip.speed)
                    .toLong()
                    .coerceIn(0L, clip.durationMs.coerceAtLeast(0L))
                OverlayPreviewState(
                    clipId = clip.id,
                    uri = clip.uri,
                    isImage = clip.isImage,
                    sourceMs = sourceMs,
                    overlayScale = clip.overlayScale,
                    posX = clip.posX,
                    posY = clip.posY,
                    opacity = (clip.opacity * clip.fadeGainAt(
                        posMs - clip.offsetMs, clip.timelineDurationMs,
                    )).coerceIn(0f, 1f),
                    flipHorizontal = clip.flipHorizontal,
                    flipVertical = clip.flipVertical,
                    userRotation = clip.normalizedRotation,
                    displayWidth = clip.displayWidth,
                    displayHeight = clip.displayHeight,
                )
            }
    }

    // ====================================================================
    // VIDEO — clip transitions (UI in TransitionUi.kt)
    // ====================================================================

    private val _transitionEditClipId = MutableStateFlow<String?>(null)

    /** Base-track clip whose transition dialog is open (null = closed). */
    val transitionEditClipId: StateFlow<String?> = _transitionEditClipId.asStateFlow()

    fun openTransitionEditor(clipId: String) {
        _transitionEditClipId.value = clipId
    }

    fun closeTransitionEditor() {
        _transitionEditClipId.value = null
    }

    /** Current transition after [clipId] (null = hard cut). */
    fun transitionOf(clipId: String): VideoTransition? =
        currentProject?.allVideoClips?.firstOrNull { it.id == clipId }?.transitionOut

    /** Sets (or removes, with null) the transition from [clipId] to the next clip. Undoable. */
    fun setTransition(clipId: String, transition: VideoTransition?) {
        val project = currentProject ?: return
        val track = project.videoTracks.firstOrNull { t -> t.clips.any { it.id == clipId } } ?: return
        val updated = project.updateVideoTrack(track.id) { t ->
            t.copy(
                clips = t.clips.map { c ->
                    if (c.id == clipId) c.copy(transitionOut = transition) else c
                }.toMutableList(),
            )
        }
        publish(updated)
    }

    /** Loads a still frame of a clip for the transition preview (thumbnail cache). */
    suspend fun loadTransitionFrame(clip: VideoClip, sourceMs: Long, widthPx: Int): Bitmap? =
        thumbnailCache.getThumbnail(clip, sourceMs, widthPx.coerceIn(64, 1280))

    /** Loads a still-image overlay frame for the preview (cached by the thumbnail cache). */
    suspend fun loadOverlayImage(uri: String, widthPx: Int): Bitmap? =
        if (TextOverlayCompositor.isTextImage(uri)) {
            // Text PNGs need their alpha channel (the thumbnail cache stores JPEG)
            withContext(Dispatchers.IO) { TextOverlayCompositor.loadBitmap(uri) }
        } else {
            thumbnailCache.getImage(uri, widthPx.coerceAtLeast(64))
        }

    // ====================================================================
    // VIDEO — text / title overlays
    // ====================================================================

    /**
     * Adds a text overlay clip at the playhead: the text is rendered to a
     * transparent PNG and placed on the first overlay track that is free for
     * the clip's duration (a new overlay track otherwise).
     */
    fun addTextOverlay(overlay: TextOverlay, position: TextOverlay.Position) {
        val project = currentProject ?: return
        if (overlay.text.isBlank()) return
        if (project.baseVideoTrack == null) {
            _messages.value = str(R.string.text_need_base_video)
            return
        }
        val start = playheadMs.value.coerceAtLeast(0L)
        val duration = VideoClip.DEFAULT_IMAGE_DURATION_MS
        viewModelScope.launch {
            try {
                val rendered = withContext(Dispatchers.IO) {
                    TextOverlayRenderer.renderToFile(appModule.appContext, overlay)
                }
                var working = currentProject ?: return@launch
                var trackId = TextOverlay.findFreeOverlayTrack(working, start, start + duration)
                if (trackId == null) {
                    val newTrack = VideoTrack(
                        id = working.videoTracks.size + 1,
                        name = "Layer ${working.videoTracks.size + 1}",
                        isOverlay = true,
                    )
                    working = working.addVideoTrack(newTrack)
                    trackId = newTrack.id
                }
                val clip = VideoClip(
                    uri = rendered.path,
                    name = overlay.displayName,
                    offsetMs = start,
                    durationMs = duration,
                    endTrimMs = duration,
                    sourceWidth = rendered.width,
                    sourceHeight = rendered.height,
                    hasAudio = false,
                    isImage = true,
                    textOverlay = overlay,
                    overlayScale = TextOverlay.overlayScaleFor(rendered.width),
                    posX = 0.5f,
                    posY = position.posY,
                )
                val updated = working.updateVideoTrack(trackId) { t ->
                    t.copy(clips = (t.clips + clip).toMutableList())
                }
                publish(updated)
                prepareProjectAsync(updated)
                loadThumbnailAsync(clip, 0L)
                selectVideoClip(clip.id)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Text overlay failed", e)
                _messages.value = str(R.string.text_failed, e.message)
            }
        }
    }

    /**
     * Replaces the text of the text clip [clipId]: re-renders the PNG and
     * keeps timing, fades and any user size change (scaled by the new width).
     * [position] moves the text to a preset (null = keep the current spot).
     */
    fun updateTextOverlay(clipId: String, overlay: TextOverlay, position: TextOverlay.Position?) {
        if (overlay.text.isBlank()) return
        viewModelScope.launch {
            try {
                val rendered = withContext(Dispatchers.IO) {
                    TextOverlayRenderer.renderToFile(appModule.appContext, overlay)
                }
                val project = currentProject ?: return@launch
                val (track, old) = project.findVideoClip(clipId) ?: return@launch
                val scale = if (old.sourceWidth > 0) {
                    (old.overlayScale * rendered.width / old.sourceWidth)
                        .coerceIn(VideoClip.MIN_OVERLAY_SCALE, VideoClip.MAX_OVERLAY_SCALE)
                } else {
                    TextOverlay.overlayScaleFor(rendered.width)
                }
                val newClip = old.copy(
                    uri = rendered.path,
                    name = overlay.displayName,
                    sourceWidth = rendered.width,
                    sourceHeight = rendered.height,
                    textOverlay = overlay,
                    overlayScale = scale,
                    posY = position?.posY ?: old.posY,
                )
                val updated = project.updateVideoTrack(track.id) { t ->
                    t.copy(clips = t.clips.map { if (it.id == clipId) newClip else it }.toMutableList())
                }
                publish(updated)
                loadThumbnailAsync(newClip, 0L)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Text overlay update failed", e)
                _messages.value = str(R.string.text_failed, e.message)
            }
        }
    }

    // ====================================================================
    // VIDEO — track management
    // ====================================================================

    /** Adds a new video track (overlay track when a base track exists). */
    fun addVideoTrack() {
        val project = currentProject ?: return
        val name = "Layer ${project.videoTracks.size + 1}"
        publish(project.addVideoTrack(VideoTrack(project.videoTracks.size + 1, name)))
    }

    /** Removes a video track and all its clips. */
    fun removeVideoTrack(trackId: Int) {
        val project = currentProject ?: return
        val track = project.findVideoTrack(trackId) ?: return
        val updated = project.removeVideoTrack(trackId)
        publish(updated)
        if (_selectedVideoTrackId.value == trackId) _selectedVideoTrackId.value = null
        val removedIds = track.clips.map { it.id }.toSet()
        _selectedVideoClipIds.value = _selectedVideoClipIds.value - removedIds
    }

    /** Toggles the mute state of a video track (hidden from preview and export). */
    fun toggleVideoTrackMute(trackId: Int) {
        val project = currentProject ?: return
        publish(project.updateVideoTrack(trackId) { it.copy(isMuted = !it.isMuted) })
    }

    /** Selects a video track. */
    fun selectVideoTrack(trackId: Int) {
        _selectedVideoTrackId.value = trackId
        _selectedVideoDropPoint.value = null
    }

    /**
     * Selects the drop point (video track + timeline position) for the next
     * video import.
     */
    fun selectVideoDropPoint(trackId: Int, offsetMs: Long) {
        _selectedVideoTrackId.value = trackId
        _selectedVideoClipIds.value = emptySet()
        _selectedVideoDropPoint.value = trackId to offsetMs.coerceAtLeast(0L)
    }

    // ====================================================================
    // VIDEO — import
    // ====================================================================

    /**
     * Imports a video file into a video track.
     *
     * Placement mirrors [importAudio]: explicit [offsetMs] (per-track "+" or
     * a selected drop point) inserts the clip there pushing later clips
     * right; otherwise the clip is appended after the last clip of the track.
     * When the project has no video track yet, the use case creates a base
     * track and upgrades the project to video.
     */
    fun importVideo(uri: Uri, context: Context, trackId: Int? = null, offsetMs: Long? = null) {
        viewModelScope.launch {
            try {
                importVideoInternal(uri, context, trackId, offsetMs)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Video import failed", e)
                _processingState.value = ProcessingState.Idle
                _messages.value = str(R.string.import_failed, e.message)
            }
        }
    }

    /** Suspend core of [importVideo]; also reused by multi-file imports. */
    private suspend fun importVideoInternal(
        uri: Uri,
        context: Context,
        trackId: Int? = null,
        offsetMs: Long? = null,
    ) {
        run {
            val project = currentProject ?: return@run
            val drop = _selectedVideoDropPoint.value
            val requestedTrackId = trackId
                ?: drop?.first
                ?: _selectedVideoTrackId.value
                ?: project.baseVideoTrack?.id
                ?: project.videoTracks.firstOrNull()?.id
            // The "+" of an AUDIO lane may be used to import a video (and
            // vice versa): map to the paired lane — A/V pairs are adjacent
            val targetTrackId = if (requestedTrackId != null && project.findVideoTrack(requestedTrackId) != null) {
                requestedTrackId
            } else {
                requestedTrackId?.let { project.pairedVideoTrackIdFor(it) }
                    ?: project.baseVideoTrack?.id
                    ?: project.videoTracks.firstOrNull()?.id
            }
            val placeAt = offsetMs ?: drop?.second?.takeIf { drop.first == targetTrackId }
            _processingState.value = ProcessingState.Processing(0f, str(R.string.importing_video))

            val result = importVideoUseCase.importVideo(
                project = project,
                trackId = targetTrackId,
                uri = uri,
                context = context,
            )

            _processingState.value = ProcessingState.Idle

            result.onSuccess { updated ->
                // The use case appends the new clip at the end of the track;
                // place it at the requested position (or after the last clip).
                val trackAfterId = targetTrackId
                    ?: updated.baseVideoTrack?.id
                    ?: updated.videoTracks.firstOrNull()?.id
                val trackAfter = trackAfterId?.let { updated.findVideoTrack(it) }
                val newClip = trackAfter?.clips?.lastOrNull()
                if (trackAfter != null && newClip != null) {
                    val others = trackAfter.clips.dropLast(1)
                    val placed = when {
                        placeAt != null -> newClip.copy(offsetMs = placeAt)
                        others.isEmpty() -> newClip
                        else -> newClip.copy(
                            offsetMs = others.maxOfOrNull { it.timelineEndMs } ?: 0L
                        )
                    }
                    var withPosition = updated.updateVideoTrack(trackAfter.id) { track ->
                        track.copy(clips = (others + placed).toMutableList())
                    }
                    if (placeAt != null) {
                        // Inserting at an arbitrary point can overlap later
                        // clips: push them right (insert behavior).
                        withPosition = withPosition.updateVideoTrack(trackAfter.id) {
                            it.withoutOverlaps()
                        }
                    }
                    // A video with a soundtrack occupies TWO layers: the video
                    // lane plus a linked audio lane below it (Vegas-style),
                    // so the pair can be moved as one and edited half by half.
                    // Use the clip's actual offset after overlap resolution.
                    val placedFinal = withPosition.findVideoClip(placed.id)?.second ?: placed
                    if (placedFinal.hasAudio) {
                        withPosition = withPosition.addLinkedAudioShadow(trackAfter.id, placedFinal)
                    }
                    publish(withPosition)
                    prepareProjectAsync(withPosition)
                    // Pre-load a thumbnail for the new clip
                    loadThumbnailAsync(newClip, newClip.durationMs / 2)
                } else {
                    publish(updated)
                    prepareProjectAsync(updated)
                }
                _messages.value = str(R.string.imported_x, newClip?.name ?: "video")
                if (placeAt != null) {
                    _selectedVideoDropPoint.value = null
                }
            }.onError { error ->
                // Operational errors (import/merge/record) surface as a
                // one-shot message, not as a full-screen error
                _messages.value = error.localizedMessage(appModule.appContext)
            }
        }
    }

    /**
     * Imports a still image (jpg/png/webp) as a PiP overlay clip: the image is
     * composited on top of the base video for its timeline duration (default
     * [VideoClip.DEFAULT_IMAGE_DURATION_MS]). Images always land on an
     * overlay track — the requested one when it is an overlay, else the first
     * overlay, else a new overlay track (created only when a base video track
     * exists, since PiP needs a base video).
     */
    fun importImage(uri: Uri, context: Context, trackId: Int? = null, offsetMs: Long? = null) {
        viewModelScope.launch {
            try {
                importImageInternal(uri, context, trackId, offsetMs)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Image import failed", e)
                _processingState.value = ProcessingState.Idle
                _messages.value = str(R.string.import_failed, e.message)
            }
        }
    }

    /** Suspend core of [importImage]; also reused by multi-file imports. */
    private suspend fun importImageInternal(
        uri: Uri,
        context: Context,
        trackId: Int? = null,
        offsetMs: Long? = null,
    ) {
        val project = currentProject ?: return
        val drop = _selectedVideoDropPoint.value
        val requestedTrackId = trackId
            ?: drop?.first
            ?: _selectedVideoTrackId.value
        // Slideshow: photos go to the base track unless an overlay (PiP)
        // track is targeted explicitly
        if (requestedTrackId?.let { project.findVideoTrack(it) }?.isOverlay != true) {
            importImageToBaseInternal(uri, context, offsetMs)
            return
        }
        if (project.baseVideoTrack == null) {
            _messages.value = str(R.string.need_base_video)
            return
        }
        // Explicit overlay target: the image becomes a PiP overlay clip
        var targetTrackId = requestedTrackId
            ?.takeIf { project.findVideoTrack(it)?.isOverlay == true }
            ?: project.overlayVideoTracks.firstOrNull()?.id
        var workingProject = project
        if (targetTrackId == null) {
            val newTrack = VideoTrack(
                id = workingProject.videoTracks.size + 1,
                name = "Layer ${workingProject.videoTracks.size + 1}",
                isOverlay = true,
            )
            workingProject = workingProject.addVideoTrack(newTrack)
            targetTrackId = newTrack.id
        }
        val placeAt = offsetMs ?: drop?.second?.takeIf { drop.first == targetTrackId }
        _processingState.value = ProcessingState.Processing(0f, str(R.string.importing_image))

        val result = importVideoUseCase.importImage(
            project = workingProject,
            trackId = targetTrackId,
            uri = uri,
            context = context,
        )

        _processingState.value = ProcessingState.Idle

        result.onSuccess { updated ->
            val trackAfter = updated.findVideoTrack(targetTrackId)
            val newClip = trackAfter?.clips?.lastOrNull()
            if (trackAfter != null && newClip != null) {
                val others = trackAfter.clips.dropLast(1)
                val placed = when {
                    placeAt != null -> newClip.copy(offsetMs = placeAt)
                    others.isEmpty() -> newClip
                    else -> newClip.copy(
                        offsetMs = others.maxOfOrNull { it.timelineEndMs } ?: 0L
                    )
                }
                var withPosition = updated.updateVideoTrack(trackAfter.id) { track ->
                    track.copy(clips = (others + placed).toMutableList())
                }
                if (placeAt != null) {
                    withPosition = withPosition.updateVideoTrack(trackAfter.id) {
                        it.withoutOverlaps()
                    }
                }
                publish(withPosition)
                prepareProjectAsync(withPosition)
                // Pre-load a thumbnail for the new image clip
                loadThumbnailAsync(newClip, 0L)
            } else {
                publish(updated)
                prepareProjectAsync(updated)
            }
            _messages.value = str(R.string.imported_x, newClip?.name ?: "image")
            if (placeAt != null) {
                _selectedVideoDropPoint.value = null
            }
        }.onError { error ->
            _messages.value = error.localizedMessage(appModule.appContext)
        }
    }

    /**
     * Imports a photo onto the base video track (slideshow): appended after
     * the last base clip (or at the drop point), shown for
     * [Slideshow.DEFAULT_SLIDE_DURATION_MS] and extendable with the trim
     * handles. Works in projects without any video (the base track is
     * created on the first import).
     */
    private suspend fun importImageToBaseInternal(uri: Uri, context: Context, offsetMs: Long?) {
        val project = currentProject ?: return
        val baseId = project.baseVideoTrack?.id
        val drop = _selectedVideoDropPoint.value
        val placeAt = offsetMs ?: drop?.second?.takeIf { baseId != null && drop.first == baseId }
        _processingState.value = ProcessingState.Processing(0f, str(R.string.importing_image))

        val result = importVideoUseCase.importImage(
            project = project,
            trackId = baseId,
            uri = uri,
            context = context,
            durationMs = Slideshow.MAX_SLIDE_SOURCE_MS,
        )

        _processingState.value = ProcessingState.Idle

        result.onSuccess { updated ->
            val track = updated.baseVideoTrack
            val newClip = track?.clips?.lastOrNull()
            if (track != null && newClip != null && newClip.isImage) {
                val others = track.clips.dropLast(1)
                val sized = newClip.copy(endTrimMs = Slideshow.DEFAULT_SLIDE_DURATION_MS)
                val placed = when {
                    placeAt != null -> sized.copy(offsetMs = placeAt)
                    others.isEmpty() -> sized
                    else -> sized.copy(offsetMs = others.maxOf { it.timelineEndMs })
                }
                var withPosition = updated.updateVideoTrack(track.id) { t ->
                    t.copy(clips = (others + placed).toMutableList())
                }
                if (placeAt != null) {
                    withPosition = withPosition.updateVideoTrack(track.id) { it.withoutOverlaps() }
                    _selectedVideoDropPoint.value = null
                }
                publish(withPosition)
                prepareProjectAsync(withPosition)
                loadThumbnailAsync(placed, 0L)
                _messages.value = str(R.string.imported_x, placed.name)
            } else {
                publish(updated)
                prepareProjectAsync(updated)
            }
        }.onError { error ->
            _messages.value = error.localizedMessage(appModule.appContext)
        }
    }

    /** Toggles the slow zoom (Ken Burns) of the selected photo clips. */
    fun toggleSelectedVideoClipsKenBurns() {
        updateSelectedVideoClips { if (it.isImage) it.copy(kenBurns = !it.kenBurns) else it }
    }

    // ====================================================================
    // VIDEO — clip management (non-destructive, model-level)
    // ====================================================================

    /**
     * Adds the audio layer linked to an imported video clip: a [TrackClip]
     * mirroring the video soundtrack on the audio track paired with the video
     * track by lane position (a new audio track is created when the project
     * has none), at the same timeline offset. The two clips are hooked via
     * [TrackClip.linkedVideoClipId]: moving, splitting, duplicating or
     * deleting the video involves the audio layer and vice versa, while each
     * half stays editable on its own (tap it).
     */
    private fun Project.addLinkedAudioShadow(videoTrackId: Int, videoClip: VideoClip): Project {
        val shadow = videoClip.asAudioClip().copy(
            id = UUID.randomUUID().toString(),
            linkedVideoClipId = videoClip.id,
            offsetMs = videoClip.offsetMs,
        )
        var p = this
        var audioTrackId = pairedAudioTrackIdFor(videoTrackId) ?: tracks.firstOrNull()?.id
        if (audioTrackId == null) {
            p = p.addTrack(Track(p.tracks.size + 1))
            audioTrackId = p.tracks.last().id
        }
        val targetId = audioTrackId
        // The shadow keeps the video's exact offset and pushes overlapping
        // audio clips right, so the pair never desyncs on import
        return p.updateTrack(targetId) { t -> t.insertClipAt(shadow) }
    }

    /**
     * Applies [transform] to the audio layer linked to the given video clip
     * (used to keep the pair in sync on offset/trims/speed/fades/volume when
     * the video half is edited from the timeline or its settings sheet).
     */
    private fun Project.propagateToShadow(
        videoClipId: String,
        transform: (TrackClip) -> TrackClip,
    ): Project {
        val (shadowTrack, shadow) = findAudioShadowOf(videoClipId) ?: return this
        return updateTrack(shadowTrack.id) { t ->
            t.copy(
                clips = t.clips.map { if (it.id == shadow.id) transform(it) else it }.toMutableList(),
            )
        }
    }

    /**
     * After video clips are merged into [mergedClip], carries their linked
     * audio layers along: the old shadows are removed and, when the merged
     * clip has a soundtrack, a single new shadow linked to [mergedClip] is
     * placed on the same audio track (or the track paired with the video
     * track) at the merged clip's offset.
     */
    private fun Project.relinkMergedVideoShadows(
        oldClips: List<VideoClip>,
        mergedClip: VideoClip,
    ): Project {
        val oldIds = oldClips.map { it.id }.toSet()
        var p = this
        var shadowTrackId: Int? = null
        for (t in tracks) {
            if (t.clips.none { it.linkedVideoClipId in oldIds }) continue
            if (shadowTrackId == null) shadowTrackId = t.id
            p = p.updateTrack(t.id) { tt ->
                tt.copy(
                    clips = tt.clips.filterNot { it.linkedVideoClipId in oldIds }.toMutableList(),
                )
            }
        }
        if (!mergedClip.hasAudio) return p
        val targetId = shadowTrackId
            ?: videoTracks.firstOrNull()?.id?.let { pairedAudioTrackIdFor(it) }
            ?: tracks.firstOrNull()?.id
            ?: return p
        val shadow = mergedClip.asAudioClip().copy(
            id = UUID.randomUUID().toString(),
            linkedVideoClipId = mergedClip.id,
            offsetMs = mergedClip.offsetMs,
        )
        return p.updateTrack(targetId) { t -> t.insertClipAt(shadow) }
    }

    /** Selects a video clip (multi-select with [multiSelect]). */
    fun selectVideoClip(clipId: String, multiSelect: Boolean = false) {
        val current = _selectedVideoClipIds.value.toMutableSet()
        if (multiSelect) {
            if (!current.add(clipId)) current.remove(clipId)
        } else {
            current.clear()
            current.add(clipId)
        }
        _selectedVideoClipIds.value = current
        _selectedVideoDropPoint.value = null
    }

    /** Moves a video clip on the timeline (no overlaps allowed in the track). */
    fun moveVideoClip(trackId: Int, clipId: String, offsetMs: Long) {
        val project = currentProject ?: return
        publish(project.moveVideoClipLinked(trackId, trackId, clipId, offsetMs))
    }

    /**
     * Moves a video clip from one video track to another (drag & drop between
     * layers). When the clip has a linked audio layer, the audio moves too, to
     * the audio layer paired with the target video layer.
     */
    fun moveVideoClipToTrack(fromTrackId: Int, toTrackId: Int, clipId: String, newOffsetMs: Long) {
        val project = currentProject ?: return
        // Still images may sit on the base track too (slideshow photos)
        publish(project.moveVideoClipLinked(fromTrackId, toTrackId, clipId, newOffsetMs))
        _selectedVideoClipIds.value = setOf(clipId)
    }

    /**
     * Sets non-destructive trims from finger drags on the clip edges
     * (same semantics as the audio [trimClipEdges]).
     */
    fun trimVideoClipEdges(trackId: Int, clipId: String, startTrimMs: Long, endTrimMs: Long) {
        val project = currentProject ?: return
        var updated = project.updateVideoTrack(trackId) { track ->
            track.copy(
                clips = track.clips.map {
                    if (it.id == clipId) {
                        it.copy(startTrimMs = startTrimMs, endTrimMs = endTrimMs).normalized()
                    } else {
                        it
                    }
                }.toMutableList()
            )
        }
        // Keep the linked audio layer in sync (same source range)
        updated.findVideoClip(clipId)?.second?.let { clip ->
            updated = updated.propagateToShadow(clip.id) {
                it.copy(startTrimMs = clip.startTrimMs, endTrimMs = clip.endTrimMs)
            }
        }
        publish(updated)
    }

    /** Drags the left edge of a video clip (offset + start trim). */
    fun trimVideoClipStartEdge(trackId: Int, clipId: String, newOffsetMs: Long, newStartTrimMs: Long) {
        val project = currentProject ?: return
        var updated = project.updateVideoTrack(trackId) { track ->
            track.copy(
                clips = track.clips.map {
                    if (it.id == clipId) {
                        it.copy(
                            offsetMs = newOffsetMs.coerceAtLeast(0),
                            startTrimMs = newStartTrimMs,
                        ).normalized()
                    } else {
                        it
                    }
                }.toMutableList()
            )
        }
        updated = updated.updateVideoTrack(trackId) { it.withoutOverlaps() }
        // The linked audio layer follows the same edge
        updated.findVideoClip(clipId)?.second?.let { clip ->
            updated = updated.propagateToShadow(clip.id) {
                it.copy(offsetMs = clip.offsetMs, startTrimMs = clip.startTrimMs)
            }
        }
        publish(updated)
    }

    /** Drags the right edge of a video clip (end trim). */
    fun trimVideoClipEndEdge(trackId: Int, clipId: String, newEndTrimMs: Long) {
        val project = currentProject ?: return
        var updated = project.updateVideoTrack(trackId) { track ->
            track.copy(
                clips = track.clips.map {
                    if (it.id == clipId) {
                        it.copy(endTrimMs = newEndTrimMs).normalized()
                    } else {
                        it
                    }
                }.toMutableList()
            )
        }
        updated = updated.updateVideoTrack(trackId) { it.withoutOverlaps() }
        // The linked audio layer follows the same edge
        updated.findVideoClip(clipId)?.second?.let { clip ->
            updated = updated.propagateToShadow(clip.id) {
                it.copy(endTrimMs = clip.endTrimMs)
            }
        }
        publish(updated)
    }

    /**
     * Splits a video clip at an arbitrary timeline position (non-destructive).
     * The two resulting clips reference the same source with different trims.
     */
    fun splitVideoClip(trackId: Int, clipId: String, atTimelineMs: Long) {
        val project = currentProject ?: return
        val (updated, leftId) = project.splitVideoClipLinked(trackId, clipId, atTimelineMs)
        if (updated === project) return
        publish(updated)
        _selectedVideoClipIds.value = setOf(leftId)
    }

    /**
     * Pure split of one video clip: returns the updated project plus the ids
     * of the left and right parts (unchanged project + empty ids when the
     * split is invalid).
     */
    private fun Project.splitVideoClipAt(
        trackId: Int,
        clipId: String,
        atTimelineMs: Long,
    ): Triple<Project, String, String> {
        val track = findVideoTrack(trackId) ?: return Triple(this, "", "")
        val clip = track.clips.find { it.id == clipId } ?: return Triple(this, "", "")

        val clipStart = clip.timelineStartMs
        val clipEnd = clip.timelineEndMs
        if (clipEnd - clipStart < 2 * VideoClip.MIN_VISIBLE_MS) return Triple(this, "", "")
        val split = atTimelineMs.coerceIn(
            clipStart + VideoClip.MIN_VISIBLE_MS,
            clipEnd - VideoClip.MIN_VISIBLE_MS,
        )

        val relMs = split - clipStart
        val srcSplit = clip.startTrimMs + (relMs * clip.speed).toLong()

        val left = clip.copy(endTrimMs = srcSplit, fadeOutMs = 0L, transitionOut = null)
        val right = clip.copy(
            id = UUID.randomUUID().toString(),
            offsetMs = split,
            startTrimMs = srcSplit,
            fadeInMs = 0L,
        )

        val newClips = track.clips.flatMap { c ->
            if (c.id == clipId) listOf(left, right) else listOf(c)
        }.toMutableList()

        return Triple(updateVideoTrack(trackId) { it.copy(clips = newClips) }, left.id, right.id)
    }

    /**
     * Split of one video clip that also splits its linked audio layer (when
     * present): the two new pairs are re-linked (left-left, right-right).
     */
    private fun Project.splitVideoClipLinked(
        trackId: Int,
        clipId: String,
        atTimelineMs: Long,
    ): Triple<Project, String, String> {
        val (afterVideo, leftId, rightId) = splitVideoClipAt(trackId, clipId, atTimelineMs)
        if (afterVideo === this) return Triple(this, "", "")
        val shadow = findAudioShadowOf(clipId) ?: return Triple(afterVideo, leftId, rightId)
        val (shadowTrack, shadowClip) = shadow
        val (afterBoth, _, shadowRightId) = afterVideo.splitAudioClipAt(shadowTrack.id, shadowClip.id, atTimelineMs)
        if (afterBoth === afterVideo) return Triple(afterVideo, leftId, rightId)
        // The right audio piece must point at the right video piece
        val relinked = afterBoth.updateTrack(shadowTrack.id) { t ->
            t.copy(
                clips = t.clips.map { c ->
                    if (c.id == shadowRightId) c.copy(linkedVideoClipId = rightId) else c
                }.toMutableList(),
            )
        }
        return Triple(relinked, leftId, rightId)
    }

    /** Splits all selected video clips that span the playhead. */
    fun splitSelectedVideoAtPlayhead() {
        val project = currentProject ?: return
        val playhead = mixer.positionMs.value
        val ids = _selectedVideoClipIds.value
        for (track in project.videoTracks) {
            for (clip in track.clips) {
                if (ids.contains(clip.id) &&
                    playhead > clip.timelineStartMs + VideoClip.MIN_VISIBLE_MS &&
                    playhead < clip.timelineEndMs - VideoClip.MIN_VISIBLE_MS
                ) {
                    splitVideoClip(track.id, clip.id, playhead)
                    return
                }
            }
        }
    }

    /**
     * Deletes the selected video clips. When [closeGaps] is true (ripple
     * delete) the clips after each removed one shift left, closing the gap.
     */
    fun deleteSelectedVideoClips(closeGaps: Boolean = false) {
        val project = currentProject ?: return
        var ids = _selectedVideoClipIds.value
        if (ids.isEmpty()) return
        // Deleting one half of a linked pair deletes the other half too
        ids = project.expandIdsWithLinks(ids)
        var updated = project
        for (track in project.videoTracks) {
            updated = updated.updateVideoTrack(track.id) { it.removeClips(ids, closeGaps) }
        }
        for (track in project.tracks) {
            updated = updated.updateTrack(track.id) { it.removeClips(ids, closeGaps) }
        }
        publish(updated)
        _selectedVideoClipIds.value = emptySet()
        _selectedClipIds.value = _selectedClipIds.value - ids
    }

    /** Duplicates the selected video clips, placing copies right after the originals. */
    fun duplicateSelectedVideoClips() {
        val project = currentProject ?: return
        val ids = _selectedVideoClipIds.value
        if (ids.isEmpty()) return
        var updated = project
        val newIds = mutableSetOf<String>()
        // old video clip id -> new copy id, for re-linking the audio halves
        val newVideoIds = mutableMapOf<String, String>()
        for (track in project.videoTracks) {
            val duplicates = track.clips.filter { ids.contains(it.id) }.map {
                val copy = it.copy(id = UUID.randomUUID().toString(), offsetMs = it.timelineEndMs)
                newIds.add(copy.id)
                newVideoIds[it.id] = copy.id
                copy
            }
            if (duplicates.isNotEmpty()) {
                updated = updated.updateVideoTrack(track.id) { t ->
                    t.copy(clips = (t.clips + duplicates).toMutableList())
                }
            }
        }
        // Duplicate the linked audio layers of the duplicated video clips
        for ((oldVideoId, newVideoId) in newVideoIds) {
            project.findAudioShadowOf(oldVideoId)?.let { (shadowTrack, shadow) ->
                val shadowDup = shadow.copy(
                    id = UUID.randomUUID().toString(),
                    offsetMs = shadow.timelineEndMs,
                    linkedVideoClipId = newVideoId,
                )
                updated = updated.updateTrack(shadowTrack.id) { t ->
                    t.copy(clips = (t.clips + shadowDup).toMutableList())
                }
            }
        }
        publish(updated)
        _selectedVideoClipIds.value = newIds
    }

    /**
     * Merges the selected video clips of a track into a single rendered
     * clip (real render through the video pipeline).
     */
    fun mergeSelectedVideoClips() {
        val project = currentProject ?: return
        val ids = _selectedVideoClipIds.value
        if (ids.size < 2) return

        val track = project.videoTracks.find { t -> t.clips.count { ids.contains(it.id) } >= 2 }
            ?: return
        val clips = track.clips.filter { ids.contains(it.id) }.sortedBy { it.timelineStartMs }

        // Fast path: contiguous same-source clips with identical settings (the
        // usual result of one or more splits) merge instantly at the model
        // level — no MediaCodec re-encode of the whole range.
        VideoClip.losslessMergeOrNull(clips)?.let { mergedClip ->
            var updated = project.updateVideoTrack(track.id) { t ->
                t.copy(
                    clips = (t.clips.filterNot { ids.contains(it.id) } + mergedClip).toMutableList(),
                )
            }
            // The linked audio layers follow the merge into a single shadow
            updated = updated.relinkMergedVideoShadows(clips, mergedClip)
            publish(updated)
            prepareProjectAsync(updated)
            _selectedVideoClipIds.value = setOf(mergedClip.id)
            return
        }

        val fromMs = clips.first().timelineStartMs
        val toMs = clips.maxOf { it.timelineEndMs }

        processingJob = viewModelScope.launch {
            _processingState.value = ProcessingState.Processing(0f, str(R.string.merging_video_clips))
            try {
                // Build a temporary project covering the selected range and
                // render it with the video pipeline (transforms included).
                val shiftedClips = clips.map { it.copy(offsetMs = it.offsetMs - fromMs) }
                val tempProject = Project(
                    name = "merge",
                    tracks = emptyList(),
                    videoTracks = listOf(
                        track.copy(id = 1, clips = shiftedClips.toMutableList()),
                    ),
                )
                // Durable storage (filesDir, not cacheDir): the merged clip
                // references this file, so the system must not be allowed to
                // evict it
                val outFile = File(
                    File(appModule.appContext.filesDir, "renders").apply { mkdirs() },
                    "merged_video_${UUID.randomUUID()}.mp4",
                )
                val result = withContext(Dispatchers.IO) {
                    appModule.exportVideoUseCase.exportProject(tempProject, outFile.absolutePath) { p ->
                        _processingState.value =
                            ProcessingState.Processing(p * 0.9f, str(R.string.merging_video_clips))
                    }
                }
                val mergedPath = result.getOrNull()
                if (mergedPath == null) {
                    _messages.value = result.errorOrNull()?.localizedMessage(appModule.appContext) ?: str(R.string.merge_failed)
                    return@launch
                }
                val info = withContext(Dispatchers.IO) {
                    appModule.videoRepository.getVideoInfo(mergedPath).getOrNull()
                }
                val mergedDuration = info?.durationMs ?: (toMs - fromMs)
                val mergedClip = VideoClip(
                    id = UUID.randomUUID().toString(),
                    uri = mergedPath,
                    name = clips.first().name,
                    offsetMs = fromMs,
                    durationMs = mergedDuration,
                    endTrimMs = mergedDuration,
                    sourceWidth = info?.width ?: 0,
                    sourceHeight = info?.height ?: 0,
                    hasAudio = info?.hasAudio ?: true,
                )
                var updated = project.updateVideoTrack(track.id) { t ->
                    t.copy(
                        clips = (t.clips.filterNot { ids.contains(it.id) } + mergedClip)
                            .toMutableList(),
                    )
                }
                // The linked audio layers follow the merge into a single shadow
                updated = updated.relinkMergedVideoShadows(clips, mergedClip)
                publish(updated)
                prepareProjectAsync(updated)
                _selectedVideoClipIds.value = setOf(mergedClip.id)
                _processingState.value = ProcessingState.Idle
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Video merge failed", e)
                _processingState.value = ProcessingState.Idle
                _messages.value = str(R.string.merge_failed_msg, e.message)
            }
        }
    }

    // ====================================================================
    // VIDEO — clip settings (non-destructive)
    // ====================================================================

    private fun updateSelectedVideoClips(transform: (VideoClip) -> VideoClip) {
        val project = currentProject ?: return
        val ids = _selectedVideoClipIds.value
        if (ids.isEmpty()) return
        var updated = project
        for (track in project.videoTracks) {
            updated = updated.updateVideoTrack(track.id) { t ->
                t.copy(
                    clips = t.clips.map { if (ids.contains(it.id)) transform(it) else it }
                        .toMutableList(),
                )
            }
            // Speed changes alter the timeline duration: keep the track overlap-free
            updated = updated.updateVideoTrack(track.id) { it.withoutOverlaps() }
        }
        // Sync-critical fields (position, trims, speed, volume, fades) propagate
        // to the linked audio layers, so the pair never desyncs; audio-only
        // edits (pitch etc.) stay on the audio half
        for (id in ids) {
            updated.findVideoClip(id)?.second?.let { clip ->
                updated = updated.propagateToShadow(clip.id) { shadow ->
                    shadow.copy(
                        offsetMs = clip.offsetMs,
                        startTrimMs = clip.startTrimMs,
                        endTrimMs = clip.endTrimMs,
                        speed = clip.speed,
                        volume = clip.volume,
                        fadeInMs = clip.fadeInMs,
                        fadeOutMs = clip.fadeOutMs,
                    )
                }
            }
        }
        // Single publish: one undo snapshot per logical edit, not per track
        publish(updated)
    }

    /** Sets the speed of the selected video clips (0.25x - 4.0x). */
    fun setSelectedVideoClipsSpeed(speed: Float) {
        updateSelectedVideoClips {
            it.copy(speed = speed.coerceIn(VideoClip.MIN_SPEED, VideoClip.MAX_SPEED))
        }
    }

    /** Sets the audio volume of the selected video clips (0.0 - 2.0). */
    fun setSelectedVideoClipsVolume(volume: Float) {
        updateSelectedVideoClips { it.copy(volume = volume.coerceIn(0f, VideoClip.MAX_VOLUME)) }
    }

    /** Sets the fade-in of the selected video clips in milliseconds. */
    fun setSelectedVideoClipsFadeIn(fadeMs: Long) {
        updateSelectedVideoClips { it.copy(fadeInMs = fadeMs.coerceAtLeast(0L)) }
    }

    /** Sets the fade-out of the selected video clips in milliseconds. */
    fun setSelectedVideoClipsFadeOut(fadeMs: Long) {
        updateSelectedVideoClips { it.copy(fadeOutMs = fadeMs.coerceAtLeast(0L)) }
    }

    /** Rotates the selected video clips clockwise by 90 degrees. */
    fun rotateSelectedVideoClips() {
        updateSelectedVideoClips { it.copy(rotation = (it.rotation + 90) % 360) }
    }

    /** Sets the rotation of the selected video clips (0/90/180/270). */
    fun setSelectedVideoClipsRotation(degrees: Int) {
        updateSelectedVideoClips { it.copy(rotation = ((degrees % 360) + 360) % 360) }
    }

    /** Toggles the horizontal mirror of the selected video clips. */
    fun toggleSelectedVideoClipsFlipHorizontal() {
        updateSelectedVideoClips { it.copy(flipHorizontal = !it.flipHorizontal) }
    }

    /** Toggles the vertical mirror of the selected video clips. */
    fun toggleSelectedVideoClipsFlipVertical() {
        updateSelectedVideoClips { it.copy(flipVertical = !it.flipVertical) }
    }

    /** Sets the brightness of the selected video clips (-1.0 to 1.0). */
    fun setSelectedVideoClipsBrightness(value: Float) {
        updateSelectedVideoClips { it.copy(brightness = value.coerceIn(-1f, 1f)) }
    }

    /** Sets the contrast of the selected video clips (0.0 to 2.0). */
    fun setSelectedVideoClipsContrast(value: Float) {
        updateSelectedVideoClips { it.copy(contrast = value.coerceIn(0f, 2f)) }
    }

    /** Sets the saturation of the selected video clips (0.0 to 2.0). */
    fun setSelectedVideoClipsSaturation(value: Float) {
        updateSelectedVideoClips { it.copy(saturation = value.coerceIn(0f, 2f)) }
    }

    /** Sets the opacity of the selected video clips (overlay tracks, 0..1). */
    fun setSelectedVideoClipsOpacity(value: Float) {
        updateSelectedVideoClips { it.copy(opacity = value.coerceIn(0f, 1f)) }
    }

    /** Sets the overlay scale of the selected video clips (0.1 - 1.0 of base size). */
    fun setSelectedVideoClipsOverlayScale(value: Float) {
        updateSelectedVideoClips {
            it.copy(overlayScale = value.coerceIn(VideoClip.MIN_OVERLAY_SCALE, VideoClip.MAX_OVERLAY_SCALE))
        }
    }

    /** Sets the normalized horizontal center of the overlay (0..1). */
    fun setSelectedVideoClipsPosX(value: Float) {
        updateSelectedVideoClips {
            it.copy(posX = value.coerceIn(VideoClip.MIN_POS, VideoClip.MAX_POS))
        }
    }

    /** Sets the normalized vertical center of the overlay (0..1). */
    fun setSelectedVideoClipsPosY(value: Float) {
        updateSelectedVideoClips {
            it.copy(posY = value.coerceIn(VideoClip.MIN_POS, VideoClip.MAX_POS))
        }
    }

    /** Resets all settings of the selected video clips (position and trims are kept). */
    fun resetSelectedVideoClips() {
        updateSelectedVideoClips { it.resetEffects() }
    }

    /**
     * Applies a video [preset] (brightness/contrast/saturation/volume/speed
     * bundle) to all selected video clips in one step.
     */
    fun applyVideoPresetToSelected(preset: VideoPreset) {
        updateSelectedVideoClips { preset.applyTo(it) }
    }

    /**
     * Sets the normalized crop window (0..1, relative to the source frame)
     * of the selected video clips. Values are clamped by [VideoClip.normalized].
     */
    fun setSelectedVideoClipsCrop(x: Float, y: Float, w: Float, h: Float) {
        updateSelectedVideoClips {
            it.copy(cropX = x, cropY = y, cropW = w, cropH = h).normalized()
        }
    }

    // ====================================================================
    // VIDEO — thumbnails
    // ====================================================================

    /**
     * Returns a cached thumbnail for the clip, or null while it loads.
     * Call [loadThumbnailAsync] first; observe [thumbnailVersion] to redraw.
     */
    fun getThumbnail(clip: VideoClip, sourceTimeMs: Long, width: Int = 320): Bitmap? {
        thumbnailVersion.value // subscribe
        return thumbnailBitmaps["${clip.id}|$sourceTimeMs|$width"]
    }

    /** Loads a thumbnail into the cache in the background. */
    fun loadThumbnailAsync(clip: VideoClip, sourceTimeMs: Long, width: Int = 320) {
        val key = "${clip.id}|$sourceTimeMs|$width"
        if (thumbnailBitmaps.containsKey(key)) return
        thumbnailJob = viewModelScope.launch {
            try {
                val bmp = thumbnailCache.getThumbnail(clip, sourceTimeMs, width)
                if (bmp != null) {
                    thumbnailBitmaps[key] = bmp
                    _thumbnailVersion.value++
                }
            } catch (e: Exception) {
                Log.e(TAG, "Thumbnail load failed", e)
            }
        }
    }

    // ====================================================================
    // VIDEO — export (MP4)
    // ====================================================================

    /**
     * Renders the whole video project (video tracks composited + audio
     * mixed) to an MP4 file and copies it to the destination SAF URI.
     */
    fun exportVideo(uri: Uri) = exportVideoTo(uri)

    /** Renders the project to MP4 and saves it straight into the gallery (Movies/VideomatorNG). */
    fun exportVideoToGallery() = exportVideoTo(null)

    /** [uri] = SAF destination, or null to save into the gallery. */
    private fun exportVideoTo(uri: Uri?) {
        val project = currentProject ?: return
        if (project.allVideoClips.isEmpty()) {
            _messages.value = str(R.string.nothing_to_export)
            return
        }
        processingJob = viewModelScope.launch {
            try {
                Log.d(TAG, "exportVideo: start, setting processing state")
                _processingState.value = ProcessingState.Processing(0f, str(R.string.rendering_video))
                Log.d(TAG, "exportVideo: processing state set: ${_processingState.value}")
                val tempOut = File(
                    File(appModule.appContext.cacheDir, "renders").apply { mkdirs() },
                    "export_${UUID.randomUUID()}.mp4",
                )
                val result = withContext(Dispatchers.IO) {
                    appModule.exportVideoUseCase.exportProject(project, tempOut.absolutePath) { p ->
                        _processingState.value =
                            ProcessingState.Processing(p, str(R.string.rendering_video))
                    }
                }
                val path = result.getOrNull()
                if (path == null) {
                    _messages.value = result.errorOrNull()?.localizedMessage(appModule.appContext) ?: str(R.string.export_failed)
                    return@launch
                }

                _processingState.value = ProcessingState.Processing(0.98f, str(R.string.saving))
                val savedUri = withContext(Dispatchers.IO) {
                    try {
                        if (uri == null) {
                            org.videomator.data.file.GalleryExporter.saveVideo(
                                appModule.appContext,
                                File(path),
                                org.videomator.data.file.ExportNaming.fileName(project.name, "mp4"),
                            )
                        } else {
                            appModule.appContext.contentResolver.openOutputStream(uri)?.use { os ->
                                File(path).inputStream().use { input -> input.copyTo(os) }
                            } ?: throw IllegalStateException("Cannot open output stream")
                            uri
                        }
                    } finally {
                        File(path).delete()
                    }
                }

                _processingState.value = ProcessingState.Idle
                _uiState.value = EditorUiState.ExportSuccess(savedUri.toString(), inGallery = uri == null)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Video export failed", e)
                _processingState.value = ProcessingState.Idle
                _messages.value = str(R.string.export_failed_msg, e.message)
            }
        }
    }

    // ====================================================================
    // CLEANUP
    // ====================================================================

    override fun onCleared() {
        super.onCleared()
        mixer.stop()
        appModule.metronome.setEnabled(false)
        videoPreviewPlayer.setPlaying(false)
        Log.d(TAG, "EditorViewModel cleared")
    }
}

/**
 * What the video preview should show at the current playhead position.
 *
 * @property clipPath Source file of the base-track clip under the playhead
 *   (null when the playhead is over a gap)
 * @property sourceMs Position inside that source file, in milliseconds
 * @property isPlaying Whether the transport is playing
 * @property clipId ID of the clip under the playhead
 */
data class VideoPreviewState(
    val clipPath: String?,
    val sourceMs: Long,
    val isPlaying: Boolean,
    val clipId: String?,
    /**
     * User rotation only (0/90/180/270). The preview player already renders
     * the source rotation metadata itself, so the preview applies just this.
     */
    val userRotation: Int = 0,
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false,
    /** Display (post-rotation) dimensions of the clip, for the preview aspect. */
    val displayWidth: Int = 0,
    val displayHeight: Int = 0,
    /** Source path of the next base-track clip (to preload before the cut). */
    val nextClipPath: String? = null,
    /** Milliseconds from the playhead to the end of the current clip. */
    val msToClipEnd: Long = Long.MAX_VALUE,
    /** PiP overlay clips active at the playhead (track order = z-order). */
    val overlays: List<OverlayPreviewState> = emptyList(),
    /** Export frame aspect (width / height), 0 = unknown (use the clip's). */
    val frameAspect: Float = 0f,
    /** Photo on the base track under the playhead (slideshow), else null. */
    val baseImagePath: String? = null,
    /** Fade envelope of that photo (0..1, faded over black). */
    val baseImageOpacity: Float = 1f,
    /** Slow-zoom factor of that photo (1 = no zoom). */
    val baseImageZoom: Float = 1f,
    /** Clip transition active at the playhead (see TransitionUi.kt). */
    val transition: TransitionPreviewState? = null,
) {
    companion object {
        val EMPTY = VideoPreviewState(null, 0L, false, null)
    }
}

/**
 * One active PiP overlay in the preview: which clip, where it sits on the
 * base frame, how big and how transparent.
 */
data class OverlayPreviewState(
    val clipId: String,
    val uri: String,
    val isImage: Boolean,
    /** Position inside the overlay source, in milliseconds (video overlays). */
    val sourceMs: Long,
    val overlayScale: Float,
    val posX: Float,
    val posY: Float,
    /** Composited opacity (user opacity x fade envelope), 0..1. */
    val opacity: Float,
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false,
    /** User rotation only (0/90/180/270); source metadata is applied by the player. */
    val userRotation: Int = 0,
    /** Display (post-rotation) dimensions of the overlay source, for its aspect. */
    val displayWidth: Int = 0,
    val displayHeight: Int = 0,
)

/**
 * UI state for the editor screen.
 */
sealed class EditorUiState {

    /** The editor is loading. */
    object Loading : EditorUiState()

    /** The editor is ready with a loaded project. */
    data class Loaded(val project: Project) : EditorUiState()

    /** An error occurred. */
    data class Error(val message: String) : EditorUiState()

    /** Export completed successfully. */
    data class ExportSuccess(val filePath: String, val inGallery: Boolean = false) : EditorUiState()
}
