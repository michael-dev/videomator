package org.videomator.presentation.screen.editor

import androidx.compose.material.icons.filled.Compare
import org.videomator.domain.model.video.VideoTransitions
import androidx.compose.ui.res.stringResource
import org.videomator.presentation.quantityString
import org.videomator.R
import org.videomator.domain.model.video.TextOverlay
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CallMerge
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FitScreen
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Redo
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Undo
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.VideoCall
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.videomator.data.engine.playback.AudioPcmCache
import org.videomator.domain.model.audio.ClipPreset
import org.videomator.presentation.EditorTool
import org.videomator.presentation.LocalSimpleMode
import org.videomator.domain.model.audio.Project
import org.videomator.domain.model.state.TimelineMarker
import org.videomator.domain.model.audio.Track
import org.videomator.domain.model.audio.TrackClip
import org.videomator.domain.model.state.PlaybackState
import org.videomator.domain.model.state.ProcessingState
import org.videomator.domain.model.state.TimelineState
import org.videomator.domain.model.video.AspectRatio
import org.videomator.domain.model.video.VideoResolution
import org.videomator.domain.model.video.effectiveAspectRatio
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Main editor screen for Videomator.
 *
 * Professional multi-track timeline with:
 * - drag to move clips and drag edges to trim/extend with fingers;
 * - tap a clip to open its settings (volume, pitch, speed, fades...);
 * - real-time playback of the whole project;
 * - import, split, merge, duplicate, delete;
 * - save (project) and export (WAV/M4A).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
    viewModel: EditorViewModel,
    onBackClick: () -> Unit = {},
    onSettingsClick: () -> Unit = {},
) {
    val context = LocalContext.current

    val uiState by viewModel.uiState.collectAsState()
    val timelineState by viewModel.timelineState.collectAsState()
    val playbackState by viewModel.playbackState.collectAsState()
    val processingState by viewModel.processingState.collectAsState()
    val selectedTrackId by viewModel.selectedTrackId.collectAsState()
    val selectedClipIds by viewModel.selectedClipIds.collectAsState()
    val selectedDropPoint by viewModel.selectedDropPoint.collectAsState()
    val isDirty by viewModel.isDirty.collectAsState()
    val canUndo by viewModel.canUndo.collectAsState()
    val canRedo by viewModel.canRedo.collectAsState()
    val loopRange by viewModel.loopRange.collectAsState()
    val metronomeOn by viewModel.metronomeEnabled.collectAsState()

    // Video state (video projects)
    val selectedVideoTrackId by viewModel.selectedVideoTrackId.collectAsState()
    val selectedVideoClipIds by viewModel.selectedVideoClipIds.collectAsState()
    val selectedVideoDropPoint by viewModel.selectedVideoDropPoint.collectAsState()

    var showClipSettings by remember { mutableStateOf(false) }
    var showExportDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showProjectSettings by remember { mutableStateOf(false) }
    var showSaveAsDialog by remember { mutableStateOf(false) }
    var showTopMenu by remember { mutableStateOf(false) }
    // Text overlays: new text dialog / id of the text clip being edited
    var showAddText by remember { mutableStateOf(false) }
    var editTextClipId by remember { mutableStateOf<String?>(null) }
    var showRecordDialog by remember { mutableStateOf(false) }
    var trackSettingsId by remember { mutableStateOf<Int?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var infoMessage by remember { mutableStateOf<String?>(null) }
    /** URI of the last exported file, to offer an "Open" action. */
    var exportedUri by remember { mutableStateOf<Uri?>(null) }
    /** Video preview in fullscreen (over the whole editor). */
    var previewFullscreen by remember { mutableStateOf(false) }

    // One-shot messages from the ViewModel (import done, ...)
    val vmMessage by viewModel.messages.collectAsState()
    LaunchedEffect(vmMessage) {
        vmMessage?.let {
            infoMessage = it
            viewModel.consumeMessage()
        }
    }

    // Transient info messages auto-dismiss after ~2 s (the dialog stays
    // available for manual dismissal; errors are NOT auto-dismissed)
    LaunchedEffect(infoMessage) {
        if (infoMessage != null) {
            kotlinx.coroutines.delay(2200)
            infoMessage = null
        }
    }

    // Target (track + position) for the next import: set by a per-track "+"
    // before launching the picker; null = resolve via the selected drop point.
    var pendingImportTarget by remember { mutableStateOf<Pair<Int, Long>?>(null) }

    // Audio files picked for import wait here: each one goes through the
    // trim dialog (TikTok-style cut) before being applied to the project.
    var pendingAudioImports by remember {
        mutableStateOf<List<Pair<Uri, Pair<Int, Long>?>>>(emptyList())
    }
    var audioWaveform by remember { mutableStateOf<Pair<Long, FloatArray>?>(null) }
    val currentAudioImport = pendingAudioImports.firstOrNull()
    LaunchedEffect(currentAudioImport?.first) {
        audioWaveform = null
        val entry = currentAudioImport ?: return@LaunchedEffect
        val wave = viewModel.loadAudioWaveform(entry.first)
        if (wave == null) {
            // Cannot probe/decode the file: import it whole, no dialog
            viewModel.importAudio(entry.first, context, entry.second?.first, entry.second?.second)
            pendingAudioImports = pendingAudioImports.drop(1)
        } else {
            audioWaveform = wave
        }
    }

    // File picker (unified: audio + video, multi-select; the ViewModel routes
    // each file by content type — audio files go to the trim dialog first)
    val importPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri>? ->
        val picked = uris.orEmpty().filterNotNull()
        if (picked.isNotEmpty()) {
            val target = pendingImportTarget
            pendingImportTarget = null
            val audio = picked.filter {
                context.contentResolver.getType(it)?.lowercase()?.startsWith("audio/") == true
            }
            val rest = picked.filter { it !in audio }
            if (rest.isNotEmpty()) {
                viewModel.importMediaList(rest, context, target?.first, target?.second)
            }
            if (audio.isNotEmpty()) {
                pendingAudioImports = pendingAudioImports + audio.map { it to target }
            }
        }
    }

    val exportWavPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("audio/x-wav")
    ) { uri: Uri? ->
        if (uri != null) viewModel.exportProject(uri, "wav")
    }

    val exportM4aPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("audio/mp4")
    ) { uri: Uri? ->
        if (uri != null) viewModel.exportProject(uri, "m4a")
    }

    // Video import picker (multi-select; video files + still images, routed
    // by content type — images become PiP overlay clips)
    val importVideoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri>? ->
        val picked = uris.orEmpty().filterNotNull()
        if (picked.isNotEmpty()) {
            val target = pendingImportTarget
            pendingImportTarget = null
            viewModel.importMediaList(picked, context, target?.first, target?.second)
        }
    }

    // Microphone permission (requested on first record tap)
    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            if (viewModel.startRecording()) showRecordDialog = true
        } else {
            errorMessage = context.getString(R.string.err_mic_denied)
        }
    }

    fun requestRecord() {
        val granted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            if (viewModel.startRecording()) showRecordDialog = true
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    // Video export picker (renders the timeline to MP4)
    val exportMp4Picker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("video/mp4")
    ) { uri: Uri? ->
        if (uri != null) viewModel.exportProject(uri, "mp4")
    }

    // Gallery export (Movies/VideomatorNG). Android 7–9 needs the storage
    // permission; if it is denied, fall back to "Save as…".
    val galleryPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) viewModel.exportVideoToGallery()
        else exportMp4Picker.launch(exportFileName("mp4"))
    }

    fun exportToGallery() {
        val needsPermission = org.videomator.data.file.GalleryExporter.needsLegacyWritePermission &&
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) != PackageManager.PERMISSION_GRANTED
        if (needsPermission) {
            galleryPermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            viewModel.exportVideoToGallery()
        }
    }

    // React to one-shot UI states
    LaunchedEffect(uiState) {
        when (val s = uiState) {
            is EditorUiState.Error -> errorMessage = s.message
            is EditorUiState.ExportSuccess -> {
                infoMessage = context.getString(
                    if (s.inGallery) R.string.export_saved_to_gallery else R.string.export_completed
                )
                exportedUri = runCatching { Uri.parse(s.filePath) }.getOrNull()
            }
            else -> {}
        }
    }

    errorMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = { errorMessage = null },
            title = { Text(stringResource(R.string.title_error)) },
            text = { Text(msg) },
            confirmButton = {
                Button(onClick = { errorMessage = null }) { Text(stringResource(R.string.ok)) }
            }
        )
    }

    // Import-time trim dialog (TikTok-style cut) for the audio file at the
    // head of the queue; confirming imports only the selected range.
    val audioEntry = currentAudioImport
    val wave = audioWaveform
    if (audioEntry != null && wave != null) {
        AudioImportTrimDialog(
            fileName = audioEntry.first.lastPathSegment?.substringAfterLast('/') ?: "audio",
            durationMs = wave.first,
            peaks = wave.second,
            onConfirm = { start, end ->
                viewModel.importAudio(
                    audioEntry.first, context,
                    audioEntry.second?.first, audioEntry.second?.second,
                    trimStartMs = start, trimEndMs = end,
                )
                pendingAudioImports = pendingAudioImports.drop(1)
            },
            onSkip = { pendingAudioImports = pendingAudioImports.drop(1) },
        )
    }

    infoMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = { infoMessage = null; exportedUri = null },
            title = { Text(stringResource(R.string.title_done)) },
            text = { Text(msg) },
            confirmButton = {
                TextButton(onClick = { infoMessage = null; exportedUri = null }) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = if (exportedUri != null) {
                {
                    Row {
                        OutlinedButton(onClick = {
                            val uri = exportedUri
                            infoMessage = null
                            exportedUri = null
                            if (uri != null) ExportActions.open(context, uri)
                        }) { Text(stringResource(R.string.action_open)) }
                        Spacer(Modifier.width(8.dp))
                        Button(onClick = {
                            val uri = exportedUri
                            infoMessage = null
                            exportedUri = null
                            if (uri != null) ExportActions.share(context, uri)
                        }) { Text(stringResource(R.string.action_share)) }
                    }
                }
            } else null
        )
    }

    if (showDeleteConfirm) {
        val videoCount = selectedVideoClipIds.size
        val audioCount = selectedClipIds.size
        var ripple by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text(stringResource(R.string.delete_clips_title)) },
            text = {
                Column {
                    Text(quantityString(R.plurals.delete_clips_message, videoCount + audioCount))
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = ripple, onCheckedChange = { ripple = it })
                        Text(
                            stringResource(R.string.ripple_delete),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    showDeleteConfirm = false
                    if (videoCount > 0) viewModel.deleteSelectedVideoClips(ripple)
                    if (audioCount > 0) viewModel.deleteSelectedClips(ripple)
                }) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }

    // Recording dialog: live timer + mic level meter
    if (showRecordDialog) {
        val level by viewModel.micLevel.collectAsState()
        var elapsedMs by remember { mutableStateOf(0L) }
        LaunchedEffect(Unit) {
            val start = System.currentTimeMillis()
            while (true) {
                elapsedMs = System.currentTimeMillis() - start
                kotlinx.coroutines.delay(100)
            }
        }
        AlertDialog(
            onDismissRequest = {
                viewModel.cancelRecording()
                showRecordDialog = false
            },
            title = { Text(stringResource(R.string.recording)) },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        formatTimeMs(elapsedMs),
                        style = MaterialTheme.typography.headlineMedium
                    )
                    Spacer(Modifier.height(12.dp))
                    LinearProgressIndicator(
                        progress = level.coerceIn(0f, 1f),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        stringResource(R.string.mic_level),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    showRecordDialog = false
                    viewModel.stopRecordingAndAdd()
                }) { Text(stringResource(R.string.stop_and_add)) }
            },
            dismissButton = {
                TextButton(onClick = {
                    showRecordDialog = false
                    viewModel.cancelRecording()
                }) { Text(stringResource(R.string.discard)) }
            }
        )
    }

    if (showExportDialog) {
        val project = (uiState as? EditorUiState.Loaded)?.project
        val hasVideo = project?.hasVideoClips == true
        val hasAudio = project?.hasAudioContent == true
        AlertDialog(
            onDismissRequest = { showExportDialog = false },
            title = { Text(stringResource(R.string.export_project)) },
            text = {
                Text(
                    when {
                        hasVideo && hasAudio ->
                            stringResource(R.string.export_hint_both)
                        hasVideo ->
                            stringResource(R.string.export_hint_video)
                        else ->
                            stringResource(R.string.export_hint_audio)
                    }
                )
            },
            confirmButton = {
                Column(modifier = Modifier.padding(bottom = 8.dp)) {
                    if (hasVideo) {
                        Button(onClick = {
                            showExportDialog = false
                            exportToGallery()
                        }) { Text(stringResource(R.string.export_mp4_to_gallery)) }
                        Spacer(Modifier.height(4.dp))
                        OutlinedButton(onClick = {
                            showExportDialog = false
                            exportMp4Picker.launch(exportFileName("mp4"))
                        }) { Text(stringResource(R.string.export_mp4_save_as)) }
                        Spacer(Modifier.height(4.dp))
                    }
                    if (hasAudio) {
                        Button(onClick = {
                            showExportDialog = false
                            exportWavPicker.launch(exportFileName("wav"))
                        }) { Text(stringResource(R.string.wav_lossless)) }
                        Spacer(Modifier.height(4.dp))
                        OutlinedButton(onClick = {
                            showExportDialog = false
                            exportM4aPicker.launch(exportFileName("m4a"))
                        }) { Text("M4A / AAC") }
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showExportDialog = false }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }

    // Project settings dialog (rename, video output resolution / frame rate)
    // "Save as": fork the current project into a new project with a new name
    if (showSaveAsDialog) {
        val project = (uiState as? EditorUiState.Loaded)?.project
        if (project != null) {
            SaveAsDialog(
                initialName = stringResource(R.string.name_copy, project.name),
                onDismiss = { showSaveAsDialog = false },
                onSave = { name ->
                    viewModel.saveProjectAs(name) { path ->
                        infoMessage = if (path != null) context.getString(R.string.saved_as, name) else context.getString(R.string.save_failed)
                    }
                },
            )
        } else {
            showSaveAsDialog = false
        }
    }

    if (showProjectSettings) {
        val project = (uiState as? EditorUiState.Loaded)?.project
        if (project != null) {
            ProjectSettingsDialog(
                project = project,
                onDismiss = { showProjectSettings = false },
                onApply = { name, resolution, frameRate, tempo, quality, aspect ->
                    viewModel.applyProjectSettings(name, resolution, frameRate, tempo, quality, aspect)
                },
            )
        } else {
            showProjectSettings = false
        }
    }

    // Text overlays: add dialog (top menu) and edit dialog (clip settings)
    if (showAddText) {
        TextOverlayDialog(
            initial = null,
            initialPosition = null,
            onDismiss = { showAddText = false },
            onConfirm = { overlay, pos ->
                showAddText = false
                viewModel.addTextOverlay(overlay, pos ?: TextOverlay.Position.BOTTOM)
            },
        )
    }
    editTextClipId?.let { clipId ->
        val textClip = (uiState as? EditorUiState.Loaded)?.project?.findVideoClip(clipId)?.second
        val params = textClip?.textOverlay
        if (textClip == null || params == null) {
            editTextClipId = null
        } else {
            TextOverlayDialog(
                initial = params,
                initialPosition = TextOverlay.Position.fromPosY(textClip.posY),
                onDismiss = { editTextClipId = null },
                onConfirm = { overlay, pos ->
                    editTextClipId = null
                    viewModel.updateTextOverlay(clipId, overlay, pos)
                },
            )
        }
    }

    // Track settings sheet (opened by long-pressing a track header)
    trackSettingsId?.let { tid ->
        TrackSettingsSheet(
            trackId = tid,
            viewModel = viewModel,
            onDismiss = { trackSettingsId = null },
        )
    }

    // Transition dialog (toolbar button or marker at a cut)
    TransitionDialogHost(viewModel)

    // Clip settings sheet (opened by the gear button in the function bar)
    if (showClipSettings && selectedVideoClipIds.isNotEmpty()) {
        VideoClipSettingsSheet(
            viewModel = viewModel,
            onDismiss = { showClipSettings = false },
            onEditText = { clipId ->
                showClipSettings = false
                editTextClipId = clipId
            },
            onDelete = {
                showClipSettings = false
                showDeleteConfirm = true
            }
        )
    } else if (showClipSettings && selectedClipIds.isNotEmpty()) {
        ClipSettingsSheet(
            viewModel = viewModel,
            onDismiss = { showClipSettings = false },
            onDelete = {
                showClipSettings = false
                showDeleteConfirm = true
            }
        )
    }

    // Root Box: the processing overlay is its last child, so it is always
    // composed and drawn above the editor content regardless of the parent
    // layout provided by the NavHost.
    Box(modifier = Modifier.fillMaxSize()) {
        when (val state = uiState) {
            EditorUiState.Loading -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            }

            is EditorUiState.Loaded -> {
                val project = state.project
                // Viewport width in dp (screen minus the track-header column),
                // for the zoom-to-fit button
                val screenDp = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp
                val timelineViewportDp = (screenDp - 88).coerceAtLeast(200).toFloat()
                val selectionCount = selectedClipIds.size + selectedVideoClipIds.size
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                ) {
                    TopAppBar(
                        title = {
                            Column {
                                Text(
                                    project.name,
                                    style = MaterialTheme.typography.titleLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (isDirty) {
                                    Text(
                                        stringResource(R.string.unsaved_changes),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.tertiary
                                    )
                                }
                            }
                        },
                        navigationIcon = {
                            IconButton(onClick = onBackClick) {
                                Icon(Icons.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                            }
                        },
                        actions = {
                            IconButton(onClick = { viewModel.undo() }, enabled = canUndo) {
                                Icon(Icons.Filled.Undo, contentDescription = stringResource(R.string.undo))
                            }
                            IconButton(onClick = { viewModel.redo() }, enabled = canRedo) {
                                Icon(Icons.Filled.Redo, contentDescription = stringResource(R.string.redo))
                            }
                            IconButton(onClick = {
                                viewModel.saveProject { path ->
                                    infoMessage = if (path != null) context.getString(R.string.project_saved) else context.getString(R.string.save_failed)
                                }
                            }) {
                                Icon(Icons.Filled.Save, contentDescription = stringResource(R.string.save_project))
                            }
                            IconButton(onClick = { showExportDialog = true }) {
                                Icon(Icons.Filled.Upload, contentDescription = stringResource(R.string.export))
                            }
                            IconButton(onClick = onSettingsClick) {
                                Icon(Icons.Filled.Settings, contentDescription = stringResource(R.string.settings))
                            }
                            IconButton(onClick = {
                                // Top "+": unified import — audio, video and image
                                // files are accepted and routed by content type
                                // (images land on a PiP overlay track).
                                pendingImportTarget = null
                                importPicker.launch(arrayOf("audio/*", "video/*", "image/*"))
                            }) {
                                Icon(
                                    Icons.Filled.Add,
                                    contentDescription = stringResource(R.string.import_any)
                                )
                            }
                            IconButton(onClick = { showTopMenu = true }) {
                                Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.more))
                            }
                            DropdownMenu(
                                expanded = showTopMenu,
                                onDismissRequest = { showTopMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.text_add)) },
                                    onClick = {
                                        showTopMenu = false
                                        showAddText = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.save_as)) },
                                    onClick = {
                                        showTopMenu = false
                                        showSaveAsDialog = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.project_settings)) },
                                    onClick = {
                                        showTopMenu = false
                                        showProjectSettings = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.split_all)) },
                                    onClick = {
                                        showTopMenu = false
                                        viewModel.splitAllAtPlayhead()
                                    }
                                )
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                        )
                    )

                    // Transport controls sit directly above the preview —
                    // the monitor bar, as in desktop NLEs. Project-level
                    // actions (undo/redo, save, export, import, settings)
                    // live in the top app bar; clip/track editing functions
                    // live in the edit toolbar between preview and timeline.
                    TransportBar(
                        isPlaying = playbackState is PlaybackState.Playing,
                        playheadMsFlow = viewModel.playheadMs,
                        durationMs = project.totalDurationMs,
                        onPlayPause = { viewModel.togglePlayback() },
                        onStop = { viewModel.stopPlayback(0) },
                    )

                    if (project.videoTracks.isNotEmpty()) {
                        // Video section: preview player, then the edit
                        // toolbar, then the video/audio timeline
                        VideoPreview(
                            player = viewModel.videoPreviewPlayer,
                            previewStateFlow = viewModel.previewState,
                            viewModel = viewModel,
                            pxPerMs = with(LocalDensity.current) {
                                BASE_DP_PER_SEC * timelineState.zoomLevel / 1000f * density
                            },
                            onPreviewTap = { viewModel.togglePlayback() },
                            onPreviewScrub = { viewModel.seekBy(it) },
                            fullscreen = false,
                            onToggleFullscreen = { previewFullscreen = true },
                            onSeekBy = { viewModel.seekBy(it) },
                            playheadMsFlow = viewModel.playheadMs,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }

                    // Edit toolbar between the preview and the timeline lanes:
                    // clip/track editing functions (split, merge, delete, ...)
                    // plus timeline session tools (record, markers, loop,
                    // metronome, snap) and view controls (zoom, fit). The strip
                    // is fixed and horizontally scrollable: tools never move,
                    // they only enable/disable with the current selection.
                    EditToolbar(
                        snapEnabled = timelineState.snapToGrid,
                        canSplit = selectionCount > 0,
                        canMerge = selectedClipIds.size >= 2 || selectedVideoClipIds.size >= 2,
                        canOpenClipSettings = selectionCount > 0,
                        selectionCount = selectionCount,
                        loopRange = loopRange,
                        metronomeOn = metronomeOn,
                        onAddTrack = { viewModel.addTrack() },
                        onAddVideoTrack = if (project.videoTracks.isNotEmpty()) ({ viewModel.addVideoTrack() }) else null,
                        onSplit = {
                            if (selectedVideoClipIds.isNotEmpty()) {
                                viewModel.splitSelectedVideoAtPlayhead()
                            } else {
                                viewModel.splitSelectedAtPlayhead()
                            }
                        },
                        onMerge = {
                            if (selectedVideoClipIds.isNotEmpty()) {
                                viewModel.mergeSelectedVideoClips()
                            } else {
                                viewModel.mergeSelectedClips()
                            }
                        },
                        onOpenClipSettings = { showClipSettings = true },
                        onDeleteSelected = { showDeleteConfirm = true },
                        onDuplicateSelected = {
                            if (selectedVideoClipIds.isNotEmpty()) viewModel.duplicateSelectedVideoClips()
                            if (selectedClipIds.isNotEmpty()) viewModel.duplicateSelectedClips()
                        },
                        onSelectAll = { viewModel.selectAllClips() },
                        onRecord = { requestRecord() },
                        onAddMarker = { viewModel.addMarkerAtPlayhead() },
                        onToggleLoopStart = { viewModel.toggleLoopStart() },
                        onToggleLoopEnd = { viewModel.toggleLoopEnd() },
                        onClearLoop = { viewModel.clearLoop() },
                        onToggleMetronome = { viewModel.setMetronomeEnabled(!metronomeOn) },
                        onToggleSnap = { viewModel.toggleSnap() },
                        // Nudge step: one grid step, capped at 1 s so a coarse
                        // grid (zoomed out) does not move clips by minutes
                        onNudgeBack = {
                            viewModel.nudgeSelectedClips(-timelineState.gridSizeMs.coerceIn(10L, 1000L))
                        },
                        onNudgeForward = {
                            viewModel.nudgeSelectedClips(timelineState.gridSizeMs.coerceIn(10L, 1000L))
                        },
                        onZoomIn = { viewModel.setZoom(timelineState.zoomLevel * 1.6f) },
                        onZoomOut = { viewModel.setZoom(timelineState.zoomLevel / 1.6f) },
                        onFit = {
                            // Re-enable adaptive fit: the whole project re-enters the view
                            viewModel.fitToContent(timelineViewportDp)
                        },
                        onZoomToSelection = { viewModel.zoomToSelection(timelineViewportDp) },
                        canTransition = selectedVideoClipIds.size == 1 && project.baseVideoTrack?.let {
                            VideoTransitions.canHaveTransition(it, selectedVideoClipIds.first())
                        } == true,
                        onTransition = if (project.videoTracks.isNotEmpty()) ({
                            selectedVideoClipIds.firstOrNull()?.let { viewModel.openTransitionEditor(it) }
                        }) else null,
                    )

                    if (project.videoTracks.isNotEmpty()) {
                        VideoTimelineArea(
                            project = project,
                            viewModel = viewModel,
                            timelineState = timelineState,
                            selectedVideoTrackId = selectedVideoTrackId,
                            selectedVideoClipIds = selectedVideoClipIds,
                            selectedVideoDropPoint = selectedVideoDropPoint,
                            selectedTrackId = selectedTrackId,
                            selectedClipIds = selectedClipIds,
                            selectedDropPoint = selectedDropPoint,
                            onVideoClipTap = { clipId -> viewModel.selectVideoClip(clipId, true) },
                            onVideoLaneTap = { trackId, ms -> viewModel.selectVideoDropPoint(trackId, ms) },
                            onAudioClipTap = { clipId -> viewModel.selectClip(clipId, true) },
                            onAudioLaneTap = { trackId, ms -> viewModel.selectDropPoint(trackId, ms) },
                            onEmptyTap = { viewModel.clearSelections() },
                            onImportVideoAt = { trackId, ms ->
                                pendingImportTarget = trackId to ms
                                // Video lanes accept videos and still images
                                // (images become PiP overlay clips)
                                importVideoPicker.launch(arrayOf("video/*", "image/*"))
                            },
                            onImportAudioAt = { trackId, ms ->
                                pendingImportTarget = trackId to ms
                                importPicker.launch(arrayOf("audio/*", "video/*"))
                            },
                            onSeek = { viewModel.seekTo(it) },
                            onTrackLongPress = { trackSettingsId = it }
                        )
                    } else {
                        TimelineArea(
                            project = project,
                            viewModel = viewModel,
                            timelineState = timelineState,
                            selectedTrackId = selectedTrackId,
                            selectedClipIds = selectedClipIds,
                            selectedDropPoint = selectedDropPoint,
                            // Tap: toggle the clip in the selection (keeps the other
                            // selected clips, deselects an already selected one).
                            onClipTap = { clipId -> viewModel.selectClip(clipId, true) },
                            onLaneTap = { trackId, ms -> viewModel.selectDropPoint(trackId, ms) },
                            onEmptyTap = { viewModel.clearSelections() },
                            onImportAt = { trackId, ms ->
                                pendingImportTarget = trackId to ms
                                importPicker.launch(arrayOf("audio/*", "video/*"))
                            },
                            onSeek = { viewModel.seekTo(it) },
                            onTrackLongPress = { trackSettingsId = it }
                        )
                    }
                }
            }

            is EditorUiState.Error -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            stringResource(R.string.error_with_message, state.message),
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(16.dp)
                        )
                        Button(onClick = { viewModel.newProject() }) { Text(stringResource(R.string.new_project)) }
                    }
                }
            }

            else -> {}
        }

        // Fullscreen video preview overlay (video projects only): covers the
        // whole editor; the exit button in its control bar returns here.
        val fullscreenProject = (uiState as? EditorUiState.Loaded)?.project
        if (previewFullscreen && fullscreenProject?.videoTracks?.isNotEmpty() == true) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(60f)
                    .background(Color.Black)
            ) {
                VideoPreview(
                    player = viewModel.videoPreviewPlayer,
                    previewStateFlow = viewModel.previewState,
                    viewModel = viewModel,
                    pxPerMs = with(LocalDensity.current) {
                        BASE_DP_PER_SEC * timelineState.zoomLevel / 1000f * density
                    },
                    onPreviewTap = { viewModel.togglePlayback() },
                    onPreviewScrub = { viewModel.seekBy(it) },
                    fullscreen = true,
                    onToggleFullscreen = { previewFullscreen = false },
                    onSeekBy = { viewModel.seekBy(it) },
                    playheadMsFlow = viewModel.playheadMs,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        // Processing overlay — last child of the root Box, so it is always
        // composed and drawn above the editor content (modal while an
        // operation is running). Long operations (export/merge) can be
        // cancelled: the render loops check the coroutine context.
        if (processingState.isProcessing) {
            val processing = processingState as? ProcessingState.Processing
            val message = processing?.message ?: stringResource(R.string.working)
            val progress = processing?.progress?.coerceIn(0f, 1f) ?: 0f
            // Wall clock of the current operation: the overlay is composed only
            // while processing, so remembering the start time here captures the
            // beginning of each run.
            val startMs = remember { System.currentTimeMillis() }
            var nowMs by remember { mutableStateOf(startMs) }
            // ETA (total estimated duration), rounded UP to the whole minute and
            // refreshed at most once per minute: a live estimate jitters (the
            // video/audio/mux phases are not linear in time) and reads as
            // confusing; updating it once a minute keeps it stable but honest.
            var etaMin by remember { mutableStateOf<Long?>(null) }
            var lastEtaUpdateMs by remember { mutableStateOf(0L) }
            LaunchedEffect(progress) {
                val now = System.currentTimeMillis()
                if (progress >= 0.10f && now - lastEtaUpdateMs >= 60_000L) {
                    val totalMs = ((now - startMs) / progress).toLong()
                    etaMin = (totalMs + 59_999L) / 60_000L // ceil to whole minutes
                    lastEtaUpdateMs = now
                }
            }
            LaunchedEffect(Unit) {
                while (true) {
                    nowMs = System.currentTimeMillis()
                    kotlinx.coroutines.delay(200)
                }
            }
            val elapsedMs = nowMs - startMs
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(100f)
                    .background(Color.Black.copy(alpha = 0.5f)),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 6.dp
                ) {
                    Column(
                        modifier = Modifier
                            .padding(24.dp)
                            .widthIn(min = 280.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(message, style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(12.dp))
                        LinearProgressIndicator(
                            progress = progress,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "${(progress * 100).roundToInt()}%",
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Spacer(Modifier.height(4.dp))
                        val eta = etaMin
                        Text(
                            if (eta != null) {
                                stringResource(R.string.elapsed_eta, formatTimeMs(elapsedMs), eta)
                            } else {
                                stringResource(R.string.elapsed, formatTimeMs(elapsedMs))
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))
                        TextButton(onClick = { viewModel.cancelProcessing() }) {
                            Text(stringResource(R.string.action_cancel))
                        }
                    }
                }
            }
        }
    }
}

private fun exportFileName(ext: String): String =
    "videomator_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())}.$ext"

// ==========================================================================
// Transport bar
// ==========================================================================

@Composable
internal fun TransportBar(
    isPlaying: Boolean,
    playheadMsFlow: StateFlow<Long>,
    durationMs: Long,
    onPlayPause: () -> Unit,
    onStop: () -> Unit,
) {
    // Collected here (not in the parent) so the transport bar is the only
    // part that recomposes on playhead ticks during playback
    val positionMs by playheadMsFlow.collectAsState()
    Surface(tonalElevation = 2.dp) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            FilledIconButton(
                onClick = onPlayPause,
                modifier = Modifier.size(44.dp),
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.primary
                )
            ) {
                Icon(
                    if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (isPlaying) stringResource(R.string.pause) else stringResource(R.string.play),
                    modifier = Modifier.size(28.dp)
                )
            }
            IconButton(onClick = onStop, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Filled.Stop, contentDescription = stringResource(R.string.stop))
            }
            Text(
                text = "${formatTimeMs(positionMs)} / ${formatTimeMs(durationMs)}",
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(horizontal = 6.dp)
            )
        }
    }
}

/**
 * Edit toolbar shown between the preview and the timeline lanes.
 *
 * Fixed, horizontally scrollable strip of tools grouped like in professional
 * editors: selection/clip editing, timeline session tools, view controls and
 * track creation. Tools never move — they only enable/disable according to
 * the current selection, so the muscle memory stays stable.
 */
@Composable
internal fun EditToolbar(
    snapEnabled: Boolean,
    canSplit: Boolean,
    canMerge: Boolean,
    canOpenClipSettings: Boolean,
    selectionCount: Int,
    loopRange: Pair<Long, Long>?,
    metronomeOn: Boolean,
    onAddTrack: () -> Unit,
    onAddVideoTrack: (() -> Unit)? = null,
    onSplit: () -> Unit,
    onMerge: () -> Unit,
    onOpenClipSettings: () -> Unit,
    onDeleteSelected: () -> Unit,
    onDuplicateSelected: () -> Unit,
    onSelectAll: () -> Unit,
    onRecord: () -> Unit,
    onAddMarker: () -> Unit,
    onToggleLoopStart: () -> Unit,
    onToggleLoopEnd: () -> Unit,
    onClearLoop: () -> Unit,
    onToggleMetronome: () -> Unit,
    onToggleSnap: () -> Unit,
    onNudgeBack: () -> Unit,
    onNudgeForward: () -> Unit,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    onFit: () -> Unit,
    onZoomToSelection: () -> Unit,
    canTransition: Boolean = false,
    onTransition: (() -> Unit)? = null,
) {
    val hasSelection = selectionCount > 0
    // Simple mode hides the pro tools (see EditorTool)
    val simple = LocalSimpleMode.current
    Surface(tonalElevation = 2.dp) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            // --- Clip editing (selection) ---
            if (hasSelection) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        stringResource(R.string.n_selected, selectionCount),
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
            IconButton(onClick = onSelectAll, enabled = hasSelection, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Filled.SelectAll, contentDescription = stringResource(R.string.select_all_clips))
            }
            IconButton(onClick = onSplit, enabled = hasSelection && canSplit, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Filled.ContentCut, contentDescription = stringResource(R.string.split_at_playhead))
            }
            if (EditorTool.MERGE.isVisible(simple)) {
                IconButton(onClick = onMerge, enabled = hasSelection && canMerge, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Filled.CallMerge, contentDescription = stringResource(R.string.merge_selected))
                }
            }
            IconButton(onClick = onDuplicateSelected, enabled = hasSelection, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Filled.ContentCopy, contentDescription = stringResource(R.string.duplicate_selected))
            }
            IconButton(onClick = onDeleteSelected, enabled = hasSelection, modifier = Modifier.size(36.dp)) {
                Icon(
                    Icons.Filled.Delete,
                    contentDescription = stringResource(R.string.delete_selected_clips),
                    tint = MaterialTheme.colorScheme.error
                )
            }
            // Fine positioning of the selection by one grid step
            if (EditorTool.NUDGE.isVisible(simple)) {
                IconButton(onClick = onNudgeBack, enabled = hasSelection, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Filled.ChevronLeft, contentDescription = stringResource(R.string.nudge_left))
                }
                IconButton(onClick = onNudgeForward, enabled = hasSelection, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Filled.ChevronRight, contentDescription = stringResource(R.string.nudge_right))
                }
            }
            IconButton(
                onClick = onOpenClipSettings,
                enabled = hasSelection && canOpenClipSettings,
                modifier = Modifier.size(36.dp),
            ) {
                Icon(
                    Icons.Filled.Settings,
                    contentDescription = stringResource(R.string.clip_functions),
                )
            }
            if (EditorTool.ZOOM_TO_SELECTION.isVisible(simple)) {
                IconButton(onClick = onZoomToSelection, enabled = hasSelection, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Filled.Crop, contentDescription = stringResource(R.string.zoom_to_selection))
                }
            }
            // Transition from the selected base clip to the next one
            if (onTransition != null) {
                IconButton(onClick = onTransition, enabled = canTransition, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Filled.Compare, contentDescription = stringResource(R.string.transition_to_next))
                }
            }

            ToolbarDivider()

            // --- Timeline session tools ---
            IconButton(onClick = onRecord, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Filled.Mic, contentDescription = stringResource(R.string.record_audio))
            }
            if (EditorTool.MARKERS.isVisible(simple)) {
                IconButton(onClick = onAddMarker, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Filled.Flag, contentDescription = stringResource(R.string.add_marker))
                }
            }
            if (EditorTool.METRONOME.isVisible(simple)) IconButton(onClick = onToggleMetronome, modifier = Modifier.size(36.dp)) {
                Icon(
                    Icons.Filled.MusicNote,
                    contentDescription = stringResource(R.string.metronome),
                    tint = if (metronomeOn) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                )
            }
            // A-B loop marks at the playhead (an active loop stays
            // clearable even in simple mode, so it can never get stuck)
            if (EditorTool.AB_LOOP.isVisible(simple)) {
                TextButton(onClick = onToggleLoopStart, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text("A${loopRange?.let { " " + formatTimeMs(it.first) } ?: ""}")
                }
                TextButton(onClick = onToggleLoopEnd, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text("B${loopRange?.let { " " + formatTimeMs(it.second) } ?: ""}")
                }
            }
            if (loopRange != null) {
                IconButton(onClick = onClearLoop, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Filled.Clear, contentDescription = stringResource(R.string.clear_loop))
                }
            }
            if (EditorTool.SNAP_TOGGLE.isVisible(simple)) {
                TextButton(onClick = onToggleSnap, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text(if (snapEnabled) stringResource(R.string.snap_on) else stringResource(R.string.snap_off))
                }
            }

            ToolbarDivider()

            // --- Timeline view ---
            IconButton(onClick = onZoomOut, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Filled.ZoomOut, contentDescription = stringResource(R.string.zoom_out))
            }
            IconButton(onClick = onZoomIn, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Filled.ZoomIn, contentDescription = stringResource(R.string.zoom_in))
            }
            IconButton(onClick = onFit, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Filled.FitScreen, contentDescription = stringResource(R.string.fit_project))
            }

            ToolbarDivider()

            // --- Track creation ---
            TextButton(onClick = onAddTrack, contentPadding = PaddingValues(horizontal = 8.dp)) {
                Icon(Icons.Filled.PlaylistAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(2.dp))
                Text("Audio")
            }
            // Video projects: add an overlay (PiP) video track
            if (onAddVideoTrack != null) {
                TextButton(onClick = onAddVideoTrack, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Icon(Icons.Filled.VideoCall, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(2.dp))
                    Text("Video")
                }
            }
        }
    }
}

/** Thin vertical separator between tool groups in [EditToolbar]. */
@Composable
private fun ToolbarDivider() {
    Box(
        modifier = Modifier
            .padding(horizontal = 4.dp)
            .width(1.dp)
            .height(24.dp)
            .background(MaterialTheme.colorScheme.outlineVariant)
    )
}

/**
 * Pinch-to-zoom for the timeline (ruler and lanes).
 *
 * The detector watches the [PointerEventPass.Initial] pass as an OUTER node
 * (place this modifier before the scroll modifiers): with two or more
 * fingers down it consumes the events right away, so the clips/ruler below
 * never see them — a pinch cannot select, move or trim a clip and cannot
 * scroll. With a single finger nothing is consumed, so tap/drag/scroll keep
 * working exactly as before.
 */
internal fun Modifier.pinchZoom(onZoom: (Float) -> Unit): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false)
        var pinching = false
        var lastDist = 0f
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val active = event.changes.filter { it.pressed }
            when {
                active.size >= 2 -> {
                    pinching = true
                    val a = active[0].position
                    val b = active[1].position
                    val d = kotlin.math.hypot(
                        (a.x - b.x).toDouble(), (a.y - b.y).toDouble(),
                    ).toFloat()
                    // consume in the Initial pass: children never see this
                    event.changes.forEach { it.consume() }
                    if (lastDist > 0f && d > 0f) onZoom(d / lastDist)
                    lastDist = d
                }
                pinching -> {
                    // fingers lifting after a pinch: keep consuming so no
                    // pending tap/drag on a child fires at the end
                    event.changes.forEach { it.consume() }
                    if (active.isEmpty()) return@awaitEachGesture
                }
                else -> {
                    if (active.isEmpty()) return@awaitEachGesture
                }
            }
        }
    }
}

/** Small text chip used as a toolbar button. */
@Composable
internal fun AssistChip(text: String, onClick: () -> Unit, enabled: Boolean = true) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (enabled) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceVariant
        },
        modifier = Modifier.clickable(enabled = enabled) { onClick() }
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
        )
    }
}

// ==========================================================================
// Timeline
// ==========================================================================

/** State of a cross-track clip drag (long-press and drag). */
/** Default lane names (legacy "Track N"/"Audio N"/"Video N" or "Layer N"). */
internal val DEFAULT_LANE_NAME_REGEX = Regex("(Video|Audio|Track|Layer) \\d+")

/**
 * Display name of a lane at position [pos] (0-based):
 * - custom name set by the user → kept as-is;
 * - lane WITH clips → typed name "Video N" / "Audio N" (N = index within its
 *   own type list), so Video 1 sits directly above its Audio 1;
 * - empty lane → neutral "Layer <pos+1>" (the app must not presume what the
 *   user will load on an empty lane).
 */
internal fun laneDisplayName(
    name: String,
    pos: Int,
    hasClips: Boolean,
    typeIndex: Int,
    isVideo: Boolean,
    layerWord: String = "Layer",
): String = when {
    !name.matches(DEFAULT_LANE_NAME_REGEX) -> name
    hasClips -> if (isVideo) "Video ${typeIndex + 1}" else "Audio ${typeIndex + 1}"
    else -> "$layerWord ${pos + 1}"
}

internal data class ClipDragState(
    val clip: TrackClip,
    val fromTrackId: Int,
    val color: Long,
    val xMs: Float,
    val yPx: Float,
)

/** Base dp per second of audio at zoom 1 (shared constant). */
private const val BASE_DP_PER_SEC = TimelineState.BASE_DP_PER_SEC

@Composable
private fun TimelineArea(
    project: Project,
    viewModel: EditorViewModel,
    timelineState: TimelineState,
    selectedTrackId: Int?,
    selectedClipIds: Set<String>,
    selectedDropPoint: Pair<Int, Long>?,
    onClipTap: (String) -> Unit,
    onLaneTap: (Int, Long) -> Unit,
    onEmptyTap: () -> Unit,
    onImportAt: (Int, Long) -> Unit,
    onSeek: (Long) -> Unit,
    onTrackLongPress: (Int) -> Unit = {},
) {
    val density = LocalDensity.current
    val hScroll = rememberScrollState()
    val vScroll = rememberScrollState()
    val gestureScope = rememberCoroutineScope()

    // dp per ms, and the same scale in raw pixels (for pointer events)
    val dpPerMs: Float = BASE_DP_PER_SEC * timelineState.zoomLevel / 1000f
    val pxPerMs: Float = dpPerMs * density.density

    val contentWidthMs = maxOf(project.totalDurationMs + 3000L, 30000L)
    val contentWidth = (contentWidthMs * dpPerMs).dp

    val rulerHeight = 36.dp
    val trackHeight = 76.dp
    val headerWidth = 88.dp
    // +1 row: the "add layer" row at the bottom of the lanes
    val tracksHeight = (trackHeight.value * (project.tracks.size + 1)).dp
    val laneHeightPx = with(density) { trackHeight.toPx() }
    // Audio clips that are the linked audio layer of a video clip
    val linkedAudioClipIds = project.allClips.filter { it.linkedVideoClipId != null }
        .map { it.id }.toSet()

    // Visible width of the timeline viewport (for playhead auto-scroll)
    var viewportWidthPx by remember { mutableStateOf(0) }

    // Cross-track drag state (long-press + drag)
    var dragState by remember { mutableStateOf<ClipDragState?>(null) }

    // Adaptive zoom: fit the whole project until the user zooms manually
    LaunchedEffect(project.id, viewportWidthPx) {
        if (viewportWidthPx > 0 && viewModel.shouldAutoFit()) {
            val viewportDp = with(density) { viewportWidthPx.toDp() }.value
            viewModel.fitToContent(viewportDp)
        }
    }

    // Scroll requests from the ViewModel (e.g. zoom-to-selection): each request
    // fires once (keyed only on the request, so later zoom changes do not
    // re-scroll to a stale position)
    val scrollReq by viewModel.scrollToMs.collectAsState()
    LaunchedEffect(scrollReq) {
        val req = scrollReq ?: return@LaunchedEffect
        val targetPx = (req.second * pxPerMs).toInt() - (40f * density.density).toInt()
        hScroll.animateScrollTo(targetPx.coerceAtLeast(0))
    }

    fun snap(t: Long, excludeClipIds: Set<String> = emptySet(), maxGridMs: Long = timelineState.gridSizeMs): Long {
        if (!timelineState.snapToGrid) return t
        // Pro behavior: snap to clip edges, playhead and origin when close,
        // otherwise to the adaptive grid. The dragged clip's OWN edges (and
        // those of its linked A/V counterpart, same position) are excluded:
        // a clip must not snap to itself (it would feel stuck).
        val edges = buildList {
            add(0L)
            add(viewModel.playheadMs.value) // read without subscribing (no recomposition)
            project.allClips.forEach {
                if (it.id !in excludeClipIds) { add(it.timelineStartMs); add(it.timelineEndMs) }
            }
            project.allVideoClips.forEach {
                if (it.id !in excludeClipIds) { add(it.timelineStartMs); add(it.timelineEndMs) }
            }
        }
        val thresholdMs = (12f * density.density) / pxPerMs
        val nearest = edges.minByOrNull { kotlin.math.abs(it - t) }
        if (nearest != null && kotlin.math.abs(nearest - t) <= thresholdMs) return nearest
        val grid = timelineState.gridSizeMs.coerceAtMost(maxGridMs)
        if (grid > 0) {
            return (t.toDouble() / grid).roundToInt() * grid
        }
        return t
    }

    /** Lane under a drag position (yPx = top edge of the dragged lane). */
    fun laneAt(yPx: Float): Int =
        ((yPx + laneHeightPx / 2) / laneHeightPx).toInt().coerceIn(0, project.tracks.lastIndex)

    /**
     * Snapped timeline position of a drag — exactly where the clip will land.
     * Uses a FINE grid (DRAG_SNAP_MAX_GRID_MS): at low zoom the adaptive grid
     * is whole seconds and would make dragging jump in coarse steps.
     */
    fun dragSnapX(ds: ClipDragState): Long {
        // Exclude the dragged clip and its linked A/V counterpart (same edges)
        val linkedId = project.findLinkedVideoOf(ds.clip.id)?.second?.id
        val excluded = setOfNotNull(ds.clip.id, linkedId)
        return snap(
            ds.xMs.toLong(),
            excludeClipIds = excluded,
            maxGridMs = TimelineState.DRAG_SNAP_MAX_GRID_MS,
        ).coerceAtLeast(0)
    }

    fun endClipDrag() {
        val ds = dragState ?: return
        dragState = null
        if (project.tracks.isEmpty()) return
        // ds.yPx is the TOP edge of the dragged lane: the target lane is the
        // floor of the lane-center position, so a drag must cross half a lane
        // to change layer (a purely horizontal drag stays on the same lane).
        val targetLane = laneAt(ds.yPx)
        val targetTrackId = project.tracks[targetLane].id
        val targetOffset = dragSnapX(ds)
        android.util.Log.d(
            "DragDebug",
            "audio END clip=${ds.clip.id.take(8)} from=${ds.fromTrackId} lane=$targetLane track=$targetTrackId " +
                "xMs=${ds.xMs.toLong()} snap=$targetOffset clipOff=${ds.clip.offsetMs} yPx=${ds.yPx.toLong()}",
        )
        // Long-press without movement: nothing to commit.
        if (targetTrackId == ds.fromTrackId && targetOffset == ds.clip.offsetMs) return
        viewModel.moveClipToTrack(ds.fromTrackId, targetTrackId, ds.clip.id, targetOffset)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Ruler (synchronized with the tracks' horizontal scroll)
        Row(modifier = Modifier.fillMaxWidth()) {
            Box(modifier = Modifier.width(headerWidth).height(rulerHeight))
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(rulerHeight)
                    .pinchZoom { viewModel.zoomBy(it) }
                    .horizontalScroll(hScroll)
            ) {
                RulerCanvas(
                    widthDp = contentWidth,
                    pxPerMs = pxPerMs,
                    markers = project.markers,
                    onSeek = onSeek,
                    onMarkerTap = { id ->
                        project.markers.find { it.id == id }?.let { viewModel.seekToMarker(it) }
                    },
                    onMarkerLongPress = { id -> viewModel.removeMarker(id) },
                    onRangeSelect = { a, b -> viewModel.selectClipsInRange(a, b) }
                )
                // Playhead isolated in its own composable: only this line
                // recomposes on playhead ticks, not the whole ruler/tracks
                PlayheadLine(viewModel, pxPerMs, rulerHeight)
            }
        }

        // Tracks
        Row(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .width(headerWidth)
                    .fillMaxHeight()
                    .verticalScroll(vScroll)
            ) {
                project.tracks.forEachIndexed { pos, track ->
                    TrackHeader(
                        track = track,
                        displayName = laneDisplayName(
                            track.name, pos, track.clips.isNotEmpty(), pos, isVideo = false,
                            layerWord = stringResource(R.string.layer),
                        ),
                        selected = track.id == selectedTrackId,
                        height = trackHeight,
                        onToggleMute = { viewModel.toggleTrackMute(track.id) },
                        onToggleSolo = { viewModel.toggleTrackSolo(track.id) },
                        onSelect = { viewModel.selectTrack(track.id) },
                        onRemove = { viewModel.removeTrack(track.id) },
                        onVolumeChange = { viewModel.setTrackVolume(track.id, it) },
                        onLongPress = { onTrackLongPress(track.id) }
                    )
                }
                // Header cell aligned with the "add layer" row
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(trackHeight)
                        .background(Color(0xFF1A1A1A))
                        .border(0.5.dp, Color(0xFF2E2E2E))
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    // NOTE: must stay BEFORE the scroll modifiers — placed
                    // after them it would measure the scrollable content
                    // (contentWidth), not the viewport.
                    .onSizeChanged { viewportWidthPx = it.width }
                    .pinchZoom { viewModel.zoomBy(it) }
                    .horizontalScroll(hScroll)
                    .verticalScroll(vScroll)
            ) {
                Box(
                    modifier = Modifier
                        .width(contentWidth)
                        .height(tracksHeight)
                        .pointerInput(Unit) {
                            detectTapGestures { offset ->
                                // Tap on an empty lane area: select the drop
                                // point (track + position) for the next import.
                                if (project.tracks.isEmpty()) {
                                    onEmptyTap()
                                } else {
                                    val lane = (offset.y / laneHeightPx).toInt()
                                        .coerceIn(0, project.tracks.lastIndex)
                                    val ms = snap((offset.x / pxPerMs).toLong().coerceAtLeast(0))
                                    onLaneTap(project.tracks[lane].id, ms)
                                }
                            }
                        }
                        // Pinch to zoom the timeline (two fingers)
                        .pointerInput(timelineState.zoomLevel) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                var pinch = false
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val pressed = event.changes.filter { it.pressed }
                                    if (pressed.size >= 2) {
                                        val z = event.calculateZoom()
                                        if (z != 1f) {
                                            pinch = true
                                            // Squared factor: one pinch covers
                                            // a wide zoom range without tiring.
                                            val factor = z * z
                                            val oldZoom = timelineState.zoomLevel
                                            viewModel.setZoom(oldZoom * factor)
                                            // Keep the left edge of the viewport stable
                                            val ratio = (oldZoom * z).coerceIn(
                                                TimelineState.MIN_ZOOM,
                                                TimelineState.MAX_ZOOM,
                                            ) / oldZoom
                                            gestureScope.launch {
                                                hScroll.scrollTo(
                                                    (hScroll.value * ratio).toInt().coerceAtLeast(0),
                                                )
                                            }
                                            event.changes.forEach { it.consume() }
                                        }
                                    } else if (pinch && pressed.size < 2) {
                                        break
                                    }
                                    if (pressed.isEmpty()) break
                                }
                            }
                        }
                ) {
                    Column {
                        project.tracks.forEachIndexed { laneIndex, track ->
                            TrackLane(
                                track = track,
                                laneIndex = laneIndex,
                                laneHeightPx = laneHeightPx,
                                viewModel = viewModel,
                                dpPerMs = dpPerMs,
                                pxPerMs = pxPerMs,
                                height = trackHeight,
                                snapEnabled = timelineState.snapToGrid,
                                gridSizeMs = timelineState.gridSizeMs,
                                selectedClipIds = selectedClipIds,
                                linkedAudioClipIds = linkedAudioClipIds,
                                dropPointMs = selectedDropPoint
                                    ?.takeIf { it.first == track.id }?.second,
                                onImportAt = onImportAt,
                                onClipTap = onClipTap,
                                onClipSelect = { clipId -> viewModel.selectClip(clipId, false) },
                                onClipDragStart = { clip ->
                                    android.util.Log.d(
                                        "DragDebug",
                                        "audio START clip=${clip.id.take(8)} track=${track.id} off=${clip.offsetMs}",
                                    )
                                    dragState = ClipDragState(
                                        clip = clip,
                                        fromTrackId = track.id,
                                        color = track.color,
                                        xMs = clip.offsetMs.toFloat(),
                                        yPx = laneIndex * laneHeightPx,
                                    )
                                },
                                onClipDragUpdate = { dxMs, dyPx ->
                                    dragState = dragState?.let { ds ->
                                        ds.copy(
                                            xMs = (ds.xMs + dxMs).coerceAtLeast(0f),
                                            yPx = (ds.yPx + dyPx).coerceIn(
                                                -laneHeightPx / 2f,
                                                laneHeightPx * (project.tracks.size - 0.5f),
                                            ),
                                        )
                                    }
                                },
                                onClipDragEnd = { endClipDrag() },
                                onClipDragCancel = {
                                    android.util.Log.d(
                                        "DragDebug",
                                        "audio CANCEL clip=${dragState?.clip?.id?.take(8)} xMs=${dragState?.xMs?.toLong()}",
                                    )
                                    dragState = null
                                },
                            )
                        }

                        // "Add layer" row at the bottom of the timeline
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(trackHeight)
                                .background(Color(0xFF1A1A1A))
                                .border(0.5.dp, Color(0xFF2E2E2E))
                                // Consume taps: this row is not a clip lane
                                .pointerInput(Unit) { detectTapGestures {} }
                                .padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TextButton(onClick = { viewModel.addTrack() }) {
                                Icon(
                                    Icons.Filled.PlaylistAdd,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.add_layer))
                            }
                        }
                    }

                    // Playhead line over the whole lanes area (+ auto-scroll
                    // while playing, handled inside PlayheadLine)
                    PlayheadLine(
                        viewModel = viewModel,
                        pxPerMs = pxPerMs,
                        height = tracksHeight,
                        followPlayhead = true,
                        hScroll = hScroll,
                        viewportWidthPx = viewportWidthPx,
                    )

                    // Ghost of a clip being dragged across layers — drawn at
                    // the SNAPPED position and target lane, i.e. exactly where
                    // the clip will land on release (what you see is what you get)
                    dragState?.let { ds ->
                        val ghostWidth = (ds.clip.timelineDurationMs * dpPerMs).dp
                        val ghostX = dragSnapX(ds)
                        val ghostY = laneAt(ds.yPx) * laneHeightPx
                        Box(
                            modifier = Modifier
                                .offset(
                                    x = (ghostX * dpPerMs).dp,
                                    y = with(density) { ghostY.toDp() },
                                )
                                .width(ghostWidth.coerceAtLeast(6.dp))
                                .height(trackHeight - 8.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color(ds.color).copy(alpha = 0.65f))
                                .border(2.dp, Color.White, RoundedCornerShape(6.dp))
                                .padding(4.dp)
                        ) {
                            Text(
                                ds.clip.name,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    // Empty project hint
                    if (!project.hasClips) {
                        Text(
                            "Tap a \"+\" (on a track or in the top bar) to import audio files",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color(0xFF9E9E9E),
                            modifier = Modifier
                                .align(Alignment.CenterStart)
                                .padding(start = 16.dp, top = 12.dp)
                        )
                    }
                }
            }
        }
    }
}

// ==========================================================================
// Ruler
// ==========================================================================

@Composable
internal fun RulerCanvas(
    widthDp: Dp,
    pxPerMs: Float,
    markers: List<TimelineMarker> = emptyList(),
    onSeek: (Long) -> Unit,
    onMarkerTap: ((String) -> Unit)? = null,
    onMarkerLongPress: ((String) -> Unit)? = null,
    onRangeSelect: ((Long, Long) -> Unit)? = null,
) {
    val density = LocalDensity.current
    // Active range selection (long-press + drag on the ruler), in px
    var rangeSel by remember { mutableStateOf<Pair<Float, Float>?>(null) }

    Box(
        modifier = Modifier
            .width(widthDp)
            .height(36.dp)
            .background(Color(0xFF2B2B2B))
            .pointerInput(pxPerMs, markers, onRangeSelect != null) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val startX = down.position.x
                    var rangeStartX: Float? = null
                    var scrubbing = false
                    while (true) {
                        val event = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                            awaitPointerEvent()
                        }
                        if (event == null) {
                            // Long-press elapsed: delete a marker when pressed on
                            // one, otherwise begin a range selection.
                            val marker = markers.minByOrNull {
                                kotlin.math.abs(it.positionMs * pxPerMs - startX)
                            }
                            val hitMarker = marker != null &&
                                kotlin.math.abs(marker.positionMs * pxPerMs - startX) <= 10f * density.density
                            if (hitMarker && onMarkerLongPress != null) {
                                onMarkerLongPress(marker!!.id)
                                while (true) {
                                    val ev = awaitPointerEvent()
                                    if (ev.changes.none { it.pressed }) break
                                    ev.changes.forEach { it.consume() }
                                }
                                break
                            }
                            if (onRangeSelect != null && !scrubbing) {
                                rangeStartX = startX
                                rangeSel = startX to startX
                            }
                            while (true) {
                                val ev = awaitPointerEvent()
                                if (ev.changes.none { it.pressed }) {
                                    val r = rangeSel
                                    val start = rangeStartX
                                    if (r != null && start != null && onRangeSelect != null) {
                                        val endX = ev.changes.firstOrNull()?.position?.x ?: r.second
                                        val a = (minOf(start, endX) / pxPerMs).toLong().coerceAtLeast(0)
                                        val b = (maxOf(start, endX) / pxPerMs).toLong().coerceAtLeast(0)
                                        if (b - a >= 20L) onRangeSelect(a, b)
                                    }
                                    rangeSel = null
                                    break
                                }
                                ev.changes.forEach { it.consume() }
                                if (rangeStartX != null) {
                                    rangeSel = rangeStartX to ev.changes.first().position.x
                                } else if (scrubbing) {
                                    // Long scrub: keep seeking after the long-press timeout
                                    onSeek((ev.changes.first().position.x / pxPerMs).toLong().coerceAtLeast(0))
                                }
                            }
                            break
                        }
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.isEmpty()) {
                            // Released: plain tap (seek or marker tap)
                            if (!scrubbing && rangeStartX == null) {
                                val x = event.changes.first().position.x
                                val marker = markers.minByOrNull {
                                    kotlin.math.abs(it.positionMs * pxPerMs - x)
                                }
                                val hitMarker = marker != null &&
                                    kotlin.math.abs(marker.positionMs * pxPerMs - x) <= 10f * density.density
                                if (hitMarker && onMarkerTap != null) {
                                    onMarkerTap(marker!!.id)
                                } else {
                                    onSeek((x / pxPerMs).toLong().coerceAtLeast(0))
                                }
                            }
                            break
                        }
                        val c = pressed.first()
                        if (!scrubbing &&
                            kotlin.math.abs(c.position.x - startX) > viewConfiguration.touchSlop
                        ) {
                            scrubbing = true
                        }
                        c.consume()
                        if (scrubbing) {
                            onSeek((c.position.x / pxPerMs).toLong().coerceAtLeast(0))
                        }
                    }
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val width = size.width
            // Tick spacing: smallest candidate >= 60 dp
            val minSpacingPx = 60f * density.density
            val candidateSteps = longArrayOf(
                100, 250, 500, 1000, 2000, 5000, 10000, 30000, 60000,
                120000, 300000, 600000, 1800000, 3600000,
            )
            val stepMs = candidateSteps.firstOrNull { s -> s * pxPerMs >= minSpacingPx } ?: 3600000L

            val paint = android.graphics.Paint().apply {
                color = android.graphics.Color.WHITE
                textSize = 11f * density.density
                isAntiAlias = true
            }
            var t = 0L
            while (true) {
                val x = t * pxPerMs
                if (x > width) break
                drawLine(
                    color = Color(0xFF666666),
                    start = Offset(x, size.height * 0.55f),
                    end = Offset(x, size.height),
                    strokeWidth = 1f
                )
                drawContext.canvas.nativeCanvas.drawText(
                    formatTimeMs(t),
                    x + 4f * density.density,
                    size.height * 0.45f,
                    paint
                )
                t += stepMs
                if (t > 24L * 60 * 60 * 1000) break
            }

            // Range selection highlight
            rangeSel?.let { (a, b) ->
                drawRect(
                    color = Color(0x662EC685),
                    topLeft = Offset(minOf(a, b), 0f),
                    size = androidx.compose.ui.geometry.Size(kotlin.math.abs(b - a), size.height),
                )
            }

            // Marker flags
            for (m in markers) {
                val x = m.positionMs * pxPerMs
                if (x < -12f || x > width + 12f) continue
                val c = Color(m.color)
                drawLine(
                    color = c,
                    start = Offset(x, size.height),
                    end = Offset(x, size.height * 0.3f),
                    strokeWidth = 2f
                )
                val path = androidx.compose.ui.graphics.Path().apply {
                    moveTo(x, size.height * 0.3f)
                    lineTo(x + 11f, size.height * 0.3f + 5.5f)
                    lineTo(x, size.height * 0.3f + 11f)
                    close()
                }
                drawPath(path, c)
            }
        }
    }
}

/**
 * The red playhead line. It collects [EditorViewModel.playheadMs] itself, so
 * during playback only this tiny composable recomposes — not the ruler ticks
 * or the clip lanes. With [followPlayhead] it also auto-scrolls the shared
 * [hScroll] to keep the playhead visible while playing.
 */
@Composable
internal fun PlayheadLine(
    viewModel: EditorViewModel,
    pxPerMs: Float,
    height: Dp,
    followPlayhead: Boolean = false,
    hScroll: ScrollState? = null,
    viewportWidthPx: Int = 0,
) {
    val density = LocalDensity.current
    val playheadMs by viewModel.playheadMs.collectAsState()

    LaunchedEffect(playheadMs) {
        if (followPlayhead && hScroll != null && viewportWidthPx > 0 &&
            viewModel.playbackState.value is PlaybackState.Playing
        ) {
            val x = playheadMs * pxPerMs
            val viewStart = hScroll.value
            val viewEnd = viewStart + viewportWidthPx
            val margin = 60f * density.density
            if (x < viewStart || x > viewEnd - margin) {
                val target = (x - 40f * density.density).toLong().coerceAtLeast(0).toInt()
                hScroll.animateScrollTo(target)
            }
        }
    }

    Box(
        modifier = Modifier
            .offset(x = (playheadMs * pxPerMs / density.density).dp)
            .width(2.dp)
            .height(height)
            .background(Color(0xFF2EC685))
    )
}

// ==========================================================================
// Track header
// ==========================================================================

@Composable
internal fun TrackHeader(
    track: Track,
    displayName: String = track.name,
    selected: Boolean,
    height: Dp,
    onToggleMute: () -> Unit,
    onToggleSolo: () -> Unit,
    onSelect: () -> Unit,
    onRemove: () -> Unit,
    onVolumeChange: (Float) -> Unit = {},
    onLongPress: () -> Unit = {},
) {
    val color = Color(track.color)
    // An EMPTY lane is neutral: no type-specific controls (M/S/volume) until
    // a clip is loaded — the name shows "Layer N" for the same reason
    val isEmpty = track.clips.isEmpty()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(height)
            .background(if (selected) color.copy(alpha = 0.25f) else Color(0xFF232323))
            .border(0.5.dp, Color(0xFF3A3A3A))
            .clickable { onSelect() }
            // Long-press opens the track settings sheet (rename, pan, ...)
            .pointerInput(Unit) {
                detectTapGestures(onLongPress = { onLongPress() })
            }
            .padding(4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            displayName,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (isEmpty) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Spacer(Modifier.weight(1f))
                Icon(
                    Icons.Filled.Delete,
                    contentDescription = stringResource(R.string.remove_layer),
                    tint = Color(0xFF9E9E9E),
                    modifier = Modifier
                        .size(16.dp)
                        .clickable { onRemove() }
                )
            }
        } else {
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                HeaderButton(
                    text = "M",
                    active = track.isMuted,
                    color = Color(0xFFE53935),
                    onClick = onToggleMute
                )
                HeaderButton(
                    text = "S",
                    active = track.isSolo,
                    color = Color(0xFF2EC685),
                    onClick = onToggleSolo
                )
                Text(
                    quantityString(R.plurals.n_clips, track.clips.size),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFF9E9E9E),
                    maxLines = 1
                )
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Track volume (0..200%): the mixer applies it in real time
                MiniVolumeSlider(
                    value = (track.volume / 2f).coerceIn(0f, 1f),
                    onValueChange = { onVolumeChange((it * 2f).coerceIn(0f, 2f)) },
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    Icons.Filled.Delete,
                    contentDescription = stringResource(R.string.remove_track),
                    tint = Color(0xFF9E9E9E),
                    modifier = Modifier
                        .size(16.dp)
                        .clickable { onRemove() }
                )
            }
        }
    }
}

/**
 * Compact horizontal slider with a 0..1 normalized value, used in the narrow
 * track headers for the track volume (Material3 [Slider] would not fit in
 * the 76 dp lane height).
 */
@Composable
internal fun MiniVolumeSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    var widthPx by remember { mutableStateOf(1f) }
    Box(
        modifier = modifier
            .height(22.dp)
            .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
            // Distinct keys: with the same key the second pointerInput would
            // replace the first and taps would stop working
            .pointerInput("tap") {
                detectTapGestures { offset ->
                    onValueChange((offset.x / widthPx).coerceIn(0f, 1f))
                }
            }
            .pointerInput("drag") {
                detectDragGestures { change, _ ->
                    change.consume()
                    onValueChange((change.position.x / widthPx).coerceIn(0f, 1f))
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val cy = size.height / 2f
            val x = value.coerceIn(0f, 1f) * w
            drawLine(
                color = Color(0xFF555555),
                start = Offset(0f, cy),
                end = Offset(w, cy),
                strokeWidth = 4f,
                cap = StrokeCap.Round
            )
            drawLine(
                color = Color.White,
                start = Offset(0f, cy),
                end = Offset(x, cy),
                strokeWidth = 4f,
                cap = StrokeCap.Round
            )
            drawCircle(Color.White, radius = 6f, center = Offset(x, cy))
        }
    }
}

@Composable
internal fun HeaderButton(
    text: String,
    active: Boolean,
    color: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(24.dp)
            .background(if (active) color else Color(0xFF3A3A3A), CircleShape)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text,
            color = Color.White,
            style = MaterialTheme.typography.labelSmall
        )
    }
}

// ==========================================================================
// Track lane (clips)
// ==========================================================================

@Composable
internal fun TrackLane(
    track: Track,
    laneIndex: Int,
    laneHeightPx: Float,
    viewModel: EditorViewModel,
    dpPerMs: Float,
    pxPerMs: Float,
    height: Dp,
    snapEnabled: Boolean,
    gridSizeMs: Long,
    selectedClipIds: Set<String>,
    linkedAudioClipIds: Set<String> = emptySet(),
    dropPointMs: Long?,
    onImportAt: (Int, Long) -> Unit,
    onClipTap: (String) -> Unit,
    onClipSelect: (String) -> Unit,
    onClipDragStart: (TrackClip) -> Unit,
    onClipDragUpdate: (Float, Float) -> Unit,
    onClipDragEnd: () -> Unit,
    onClipDragCancel: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(height)
            .background(if (track.id % 2 == 0) Color(0xFF1D1D1D) else Color(0xFF212121))
            .border(0.5.dp, Color(0xFF2E2E2E))
    ) {
        track.clips.forEach { clip ->
            ClipBlock(
                clip = clip,
                track = track,
                viewModel = viewModel,
                dpPerMs = dpPerMs,
                pxPerMs = pxPerMs,
                height = height,
                snapEnabled = snapEnabled,
                gridSizeMs = gridSizeMs,
                selected = selectedClipIds.contains(clip.id),
                isLinked = linkedAudioClipIds.contains(clip.id),
                onClipTap = onClipTap,
                onClipSelect = onClipSelect,
                onClipDragStart = onClipDragStart,
                onClipDragUpdate = onClipDragUpdate,
                onClipDragEnd = onClipDragEnd,
                onClipDragCancel = onClipDragCancel,
            )
        }

        // Drop-point marker: where the next import via the top "+" will land
        if (dropPointMs != null) {
            Box(
                modifier = Modifier
                    .offset(x = (dropPointMs * dpPerMs).dp)
                    .width(2.dp)
                    .height(height)
                    .background(Color(0xFF2EC685))
            )
        }

        // "+" affordance for this lane, on the left edge: imports a new clip
        // at the start of the timeline (offset 0), pushing any existing
        // clips to the right (insert behavior).
        Box(
            modifier = Modifier
                .offset(x = 4.dp)
                .align(Alignment.CenterStart)
                .size(28.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.9f))
                .clickable { onImportAt(track.id, 0L) },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Filled.Add,
                contentDescription = stringResource(R.string.import_audio_here),
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

// ==========================================================================
// Clip block with waveform, move and edge-trim gestures
// ==========================================================================

@Composable
internal fun ClipBlock(
    clip: TrackClip,
    track: Track,
    viewModel: EditorViewModel,
    dpPerMs: Float,
    pxPerMs: Float,
    height: Dp,
    snapEnabled: Boolean,
    gridSizeMs: Long,
    selected: Boolean,
    isLinked: Boolean = false,
    onClipTap: (String) -> Unit,
    onClipSelect: (String) -> Unit,
    onClipDragStart: (TrackClip) -> Unit,
    onClipDragUpdate: (Float, Float) -> Unit,
    onClipDragEnd: () -> Unit,
    onClipDragCancel: () -> Unit,
) {
    val trackColor = Color(track.color)
    // Waveform drawing can be disabled in Settings (perf on big projects)
    val showWaveforms by viewModel.showWaveforms.collectAsState()
    val peaks by remember(clip.uri, showWaveforms) {
        mutableStateOf(if (showWaveforms) viewModel.getPeaksForClip(clip) else null)
    }

    // Live local state while dragging (committed to the ViewModel on drag end)
    var offsetMs by remember(clip.id, clip.offsetMs) { mutableStateOf(clip.offsetMs) }
    var startTrimMs by remember(clip.id, clip.startTrimMs) { mutableStateOf(clip.startTrimMs) }
    var endTrimMs by remember(clip.id, clip.endTrimMs) {
        mutableStateOf(if (clip.endTrimMs > clip.startTrimMs) clip.endTrimMs else clip.durationMs)
    }

    val visibleDurMs = ((endTrimMs - startTrimMs) / clip.speed.coerceAtLeast(0.05f)).toLong()
    val widthDp = (visibleDurMs * dpPerMs).dp

    fun snap(t: Long): Long =
        if (snapEnabled && gridSizeMs > 0) {
            (t.toDouble() / gridSizeMs).roundToInt() * gridSizeMs
        } else {
            t
        }

    Box(
        modifier = Modifier
            .offset(x = (offsetMs * dpPerMs).dp)
            .width(widthDp.coerceAtLeast(6.dp))
            .height(height - 8.dp)
            .padding(vertical = 4.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(trackColor.copy(alpha = if (selected) 0.95f else 0.7f))
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) Color.White else trackColor,
                shape = RoundedCornerShape(6.dp)
            )
            // Tap toggles the clip in the selection. The long-press is
            // reserved for moving the clip (gesture below): selecting here
            // also keeps a plain long-press from firing a tap.
            .pointerInput(clip.id, pxPerMs) {
                detectTapGestures(
                    onTap = { onClipTap(clip.id) },
                    onLongPress = { onClipSelect(clip.id) }
                )
            }
            // Long-press and drag: the clip follows the finger in time AND
            // across layers (ghost preview, committed on release). A plain
            // drag without long-press is left to the timeline scroll.
            .pointerInput(clip.id, pxPerMs) {
                detectDragGesturesAfterLongPress(
                    onDragStart = {
                        onClipSelect(clip.id)
                        onClipDragStart(clip)
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        onClipDragUpdate(dragAmount.x / pxPerMs, dragAmount.y)
                    },
                    onDragEnd = { onClipDragEnd() },
                    onDragCancel = { onClipDragCancel() }
                )
            }
    ) {
        // Waveform
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            if (showWaveforms) {
                if (peaks != null && visibleDurMs > 0) {
                    val p = peaks!!
                    val startIdx = (startTrimMs * AudioPcmCache.PEAKS_PER_SECOND / 1000).toInt()
                    val endIdx = (endTrimMs * AudioPcmCache.PEAKS_PER_SECOND / 1000).toInt()
                    val span = (endIdx - startIdx).coerceAtLeast(1)
                    val step = w / span
                    var x = 0f
                    var i = 0
                    while (x < w && i < span) {
                        val v = p[(startIdx + i).coerceIn(0, p.size - 1)]
                        val half = (v * h * 0.92f) / 2f
                        drawLine(
                            color = Color.White.copy(alpha = 0.75f),
                            start = Offset(x, h / 2 - half),
                            end = Offset(x, h / 2 + half),
                            strokeWidth = step.coerceAtLeast(2f)
                        )
                        x += step
                        i++
                    }
                } else {
                    // Placeholder bars until the source is decoded
                    var x = 4f
                    while (x < w) {
                        drawLine(
                            color = Color.White.copy(alpha = 0.25f),
                            start = Offset(x, h / 2 - 6f),
                            end = Offset(x, h / 2 + 6f),
                            strokeWidth = 4f
                        )
                        x += 16f
                    }
                }
            }
        }

        // Info overlay
        Column(modifier = Modifier.padding(start = 4.dp, top = 2.dp)) {
            Text(
                clip.name,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.width((widthDp - 8.dp).coerceAtLeast(2.dp))
            )
            val badges = buildList {
                if (isLinked) add("A/V")
                if (abs(clip.volume - 1f) > 0.01f) add("V${(clip.volume * 100).roundToInt()}%")
                if (clip.pitch != 0f) add("P${clip.pitch.roundToInt()}st")
                if (abs(clip.speed - 1f) > 0.01f) add("${clip.speed}x")
                if (clip.fadeInMs > 0) add("IN")
                if (clip.fadeOutMs > 0) add("OUT")
            }
            if (badges.isNotEmpty()) {
                Text(
                    badges.joinToString(" "),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.9f),
                    maxLines = 1
                )
            }
        }

        // Edge trim handles (visible when selected)
        if (selected) {
            TrimHandle(
                modifier = Modifier.align(Alignment.CenterStart),
                pxPerMs = pxPerMs,
                tag = "audio " + clip.id.take(8) + " L",
                onDrag = { dxMs ->
                    val speed = clip.speed.coerceAtLeast(0.05f)
                    var dt = dxMs
                    // Left edge limits: cannot extend past the source start
                    // (startTrim >= 0) nor before the timeline origin.
                    val maxLeft = -(startTrimMs / speed)
                    val maxRight = (endTrimMs - TrackClip.MIN_VISIBLE_MS - startTrimMs) / speed
                    dt = dt.coerceIn(maxLeft, maxRight)
                    dt = ((offsetMs + dt).coerceAtLeast(0f)) - offsetMs
                    offsetMs += dt.toLong()
                    startTrimMs += (dt * speed).toLong()
                },
                onDragEnd = {
                    viewModel.trimClipStartEdge(
                        track.id, clip.id, snap(offsetMs).coerceAtLeast(0), startTrimMs
                    )
                }
            )
            TrimHandle(
                modifier = Modifier.align(Alignment.CenterEnd),
                pxPerMs = pxPerMs,
                tag = "audio " + clip.id.take(8) + " R",
                onDrag = { dxMs ->
                    val speed = clip.speed.coerceAtLeast(0.05f)
                    var dt = dxMs
                    // Right edge limits: cannot extend past the source end.
                    val maxLeft = -((endTrimMs - TrackClip.MIN_VISIBLE_MS - startTrimMs) / speed)
                    val maxRight = (clip.durationMs - endTrimMs) / speed
                    dt = dt.coerceIn(maxLeft, maxRight)
                    endTrimMs += (dt * speed).toLong()
                },
                onDragEnd = {
                    viewModel.trimClipEndEdge(track.id, clip.id, endTrimMs)
                }
            )
        }
    }
}

/** Vertical handle on a clip edge for trimming with the finger. */
@Composable
internal fun TrimHandle(
    modifier: Modifier,
    pxPerMs: Float,
    onDrag: (Float) -> Unit,
    onDragEnd: () -> Unit,
    tag: String = "",
) {
    Box(
        modifier = modifier
            .width(22.dp)
            .height(60.dp)
            .background(Color.White.copy(alpha = 0.9f), RoundedCornerShape(4.dp))
            .pointerInput(Unit) {
                var lastX = 0f
                detectDragGestures(
                    onDragStart = {
                        lastX = it.x
                        android.util.Log.d("DragDebug", "TRIM START $tag")
                    },
                    onDragEnd = {
                        android.util.Log.d("DragDebug", "TRIM END $tag")
                        onDragEnd()
                    }
                ) { change, _ ->
                    change.consume()
                    val dxMs = (change.position.x - lastX) / pxPerMs
                    lastX = change.position.x
                    onDrag(dxMs)
                }
            }
    )
}

// ==========================================================================
// Project settings dialog (rename + video output config)
// ==========================================================================

/**
 * "Save as" dialog: saves the current project as a NEW project (a fork) with
 * the given name, like "Save a copy" in professional editors. The current
 * project stays open and untouched.
 */
@Composable
private fun SaveAsDialog(
    initialName: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var name by remember { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.save_as_new_project)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.project_name)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(name.trim())
                    onDismiss()
                },
                enabled = name.trim().isNotEmpty(),
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

/**
 * Project-level settings: name, and — for projects with video clips — the
 * export output resolution and frame rate (used by the MP4 renderer).
 * Changes are committed with "Apply" so the undo history gets one snapshot.
 */
@Composable
private fun ProjectSettingsDialog(
    project: Project,
    onDismiss: () -> Unit,
    onApply: (name: String, resolution: VideoResolution?, frameRate: Int, tempo: Float, quality: Float, aspect: AspectRatio) -> Unit,
) {
    var name by remember(project.id) { mutableStateOf(project.name) }
    var resolution by remember(project.id) { mutableStateOf(project.resolution) }
    var aspect by remember(project.id) { mutableStateOf(project.effectiveAspectRatio) }
    var frameRate by remember(project.id) { mutableStateOf(project.frameRate) }
    var tempo by remember(project.id) { mutableStateOf(project.tempo) }
    var quality by remember(project.id) { mutableStateOf(project.exportQualityScale) }
    val simple = LocalSimpleMode.current

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.project_settings)) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.project_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    stringResource(
                        R.string.project_summary,
                        quantityString(R.plurals.n_tracks, project.tracks.size + project.videoTracks.size),
                        quantityString(R.plurals.n_clips, project.totalClips),
                        formatTimeMs(project.totalDurationMs),
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (project.hasVideoClips) {
                    Text(
                        stringResource(R.string.video_output),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    // Picture format (16:9 / 9:16 / 1:1 / auto) + resulting size
                    AspectRatioPicker(
                        project = project,
                        selected = aspect,
                        resolution = resolution,
                        onSelect = { aspect = it },
                    )
                    // Tier = shorter edge, so the label works for every format
                    val resolutions = listOf(null to stringResource(R.string.source_resolution)) +
                        VideoResolution.ALL.map { it to "${minOf(it.width, it.height)}p" }
                    resolutions.forEach { (res, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { resolution = res }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = resolution == res,
                                onClick = { resolution = res }
                            )
                            Text(label, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    if (EditorTool.FRAME_RATE.isVisible(simple)) Text(
                        stringResource(R.string.frame_rate),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (EditorTool.FRAME_RATE.isVisible(simple)) listOf(24, 25, 30, 50, 60).forEach { fps ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { frameRate = fps }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = frameRate == fps,
                                onClick = { frameRate = fps }
                            )
                            Text("$fps fps", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }

                // Tempo (drives the metronome) and export quality: pro settings
                if (!simple) {
                Text(
                    "Tempo",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                SettingSlider(
                    label = "BPM",
                    valueText = "${tempo.roundToInt()}",
                    value = tempo,
                    range = 40f..240f,
                    onCommit = { tempo = it }
                )

                // Export quality (bitrate scale for MP4/M4A)
                Text(
                    stringResource(R.string.export_quality),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Project.QUALITY_PRESETS.forEach { (scale, label) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { quality = scale }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = kotlin.math.abs(quality - scale) < 0.001f,
                            onClick = { quality = scale }
                        )
                        Text(qualityLabel(scale, label), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                } // !simple
            }
        },
        confirmButton = {
            // One apply call = one publish = one undo step
            Button(onClick = {
                onApply(name, resolution, frameRate, tempo, quality, aspect)
                onDismiss()
            }) { Text(stringResource(R.string.action_apply)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}

// ==========================================================================
// Track settings bottom sheet (long-press on a track header)
// ==========================================================================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TrackSettingsSheet(
    trackId: Int,
    viewModel: EditorViewModel,
    onDismiss: () -> Unit,
) {
    val uiState by viewModel.uiState.collectAsState()
    val track = (uiState as? EditorUiState.Loaded)?.project?.findTrack(trackId)
        ?: run { onDismiss(); return }
    var name by remember(track.id) { mutableStateOf(track.name) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 32.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Text(stringResource(R.string.track_settings), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(12.dp))
            SettingSlider(
                label = stringResource(R.string.volume),
                valueText = "${(track.volume * 100).roundToInt()}%",
                value = track.volume,
                range = 0f..2f,
                onCommit = { viewModel.setTrackVolume(track.id, it) }
            )
            if (EditorTool.TRACK_PAN.isVisible(LocalSimpleMode.current)) SettingSlider(
                label = stringResource(R.string.pan),
                valueText = when {
                    track.pan < -0.5f -> "L ${track.pan}"
                    track.pan > 0.5f -> "R ${track.pan}"
                    else -> "C ${track.pan}"
                },
                value = track.pan,
                range = -1f..1f,
                steps = 20,
                onCommit = { viewModel.setTrackPan(track.id, it) }
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(
                        checked = track.isMuted,
                        onCheckedChange = { viewModel.toggleTrackMute(track.id) }
                    )
                    Text(stringResource(R.string.mute), style = MaterialTheme.typography.labelLarge)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(
                        checked = track.isSolo,
                        onCheckedChange = { viewModel.toggleTrackSolo(track.id) }
                    )
                    Text("Solo", style = MaterialTheme.typography.labelLarge)
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(onClick = {
                    viewModel.renameTrack(track.id, name)
                    onDismiss()
                }) { Text(stringResource(R.string.action_apply)) }
                OutlinedButton(
                    onClick = {
                        viewModel.removeTrack(track.id)
                        onDismiss()
                    }
                ) {
                    Text(stringResource(R.string.delete_track), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

// ==========================================================================
// Clip settings bottom sheet
// ==========================================================================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ClipSettingsSheet(
    viewModel: EditorViewModel,
    onDismiss: () -> Unit,
    onDelete: () -> Unit,
) {
    val selectedClipIds by viewModel.selectedClipIds.collectAsState()
    val uiState by viewModel.uiState.collectAsState()
    val clip = (uiState as? EditorUiState.Loaded)?.project
        ?.allClips?.firstOrNull { selectedClipIds.contains(it.id) }
        ?: run { onDismiss(); return }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 32.dp)
        ) {
            Text(
                clip.name,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                stringResource(R.string.clip_summary, formatTimeMs(clip.timelineDurationMs), selectedClipIds.size),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))

            SettingSlider(
                label = stringResource(R.string.volume),
                valueText = "${(clip.volume * 100).roundToInt()}%",
                value = clip.volume,
                range = 0f..TrackClip.MAX_VOLUME,
                onCommit = { viewModel.setSelectedClipsVolume(it) }
            )
            if (EditorTool.PITCH.isVisible(LocalSimpleMode.current)) SettingSlider(
                label = stringResource(R.string.pitch),
                valueText = if (clip.pitch == 0f) "0 st" else "${clip.pitch.roundToInt()} st",
                value = clip.pitch,
                range = TrackClip.MIN_PITCH..TrackClip.MAX_PITCH,
                steps = 23,
                onCommit = { viewModel.setSelectedClipsPitch(it) }
            )
            SettingSlider(
                label = stringResource(R.string.speed),
                valueText = String.format(Locale.US, "%.2fx", clip.speed),
                value = clip.speed,
                range = TrackClip.MIN_SPEED..TrackClip.MAX_SPEED,
                onCommit = { viewModel.setSelectedClipsSpeed(it) }
            )
            SettingSlider(
                label = stringResource(R.string.fade_in),
                valueText = String.format(Locale.US, "%.1fs", clip.fadeInMs / 1000f),
                value = clip.fadeInMs.toFloat(),
                range = 0f..5000f,
                onCommit = { viewModel.setSelectedClipsFadeIn(it.toLong()) }
            )
            SettingSlider(
                label = stringResource(R.string.fade_out),
                valueText = String.format(Locale.US, "%.1fs", clip.fadeOutMs / 1000f),
                value = clip.fadeOutMs.toFloat(),
                range = 0f..5000f,
                onCommit = { viewModel.setSelectedClipsFadeOut(it.toLong()) }
            )

            // One-tap effect presets, applied to every selected clip
            Spacer(Modifier.height(12.dp))
            Text(
                stringResource(R.string.presets),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                ClipPreset.AUDIO.forEach { preset ->
                    AssistChip(
                        text = audioPresetLabel(preset),
                        onClick = { viewModel.applyAudioPresetToSelected(preset) }
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(onClick = { viewModel.splitSelectedAtPlayhead() }) {
                    Text(stringResource(R.string.action_split))
                }
                OutlinedButton(onClick = { viewModel.duplicateSelectedClips() }) {
                    Text(stringResource(R.string.action_duplicate))
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(onClick = { viewModel.resetSelectedClips() }) {
                    Text(stringResource(R.string.action_reset))
                }
                OutlinedButton(onClick = onDelete) {
                    Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
internal fun SettingSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    onCommit: (Float) -> Unit,
) {
    var local by remember(value, label) {
        mutableFloatStateOf(value.coerceIn(range.start, range.endInclusive))
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(label, style = MaterialTheme.typography.labelLarge)
            Text(valueText, style = MaterialTheme.typography.labelLarge)
        }
        Slider(
            value = local,
            onValueChange = { local = it },
            onValueChangeFinished = { onCommit(local) },
            valueRange = range,
            steps = steps
        )
    }
}

// ==========================================================================
// Helpers
// ==========================================================================

/** Formats milliseconds as h:mm:ss.d, m:ss.d, or s.d. */
fun formatTimeMs(ms: Long): String {
    val totalSec = ms / 1000.0
    val min = (totalSec / 60).toLong()
    val sec = totalSec - min * 60
    return when {
        min >= 60 -> {
            val h = min / 60
            String.format(Locale.US, "%d:%02d:%04.1f", h, min % 60, sec)
        }
        min >= 1 -> String.format(Locale.US, "%d:%04.1f", min, sec)
        else -> String.format(Locale.US, "%.1fs", totalSec)
    }
}

