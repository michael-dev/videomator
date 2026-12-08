package org.videomator.presentation.screen.editor

import androidx.compose.ui.res.stringResource
import org.videomator.presentation.quantityString
import org.videomator.R
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.requiredSize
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.VideoCall
import androidx.compose.material3.IconButton
import androidx.compose.material3.TextButton
import kotlinx.coroutines.flow.StateFlow
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import org.videomator.data.engine.video.OverlayPreviewPlayers
import org.videomator.data.engine.video.VideoPreviewPlayer
import org.videomator.domain.model.audio.Project
import org.videomator.domain.model.state.TimelineState
import org.videomator.domain.model.video.VideoClip
import org.videomator.domain.model.video.VideoPreset
import org.videomator.domain.model.video.VideoTrack
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

// ==========================================================================
// Video preview (muted TextureView; audio comes from the mixer engine)
// ==========================================================================

/**
 * The video preview area of the video editor.
 *
 * Shows the base-track clip under the playhead through a platform
 * MediaPlayer attached to a TextureView, plus the PiP overlay clips active
 * at the playhead (video overlays on their own muted TextureView players,
 * still images as composited bitmaps) scaled/positioned/faded like in the
 * export. All players are always muted: the soundtrack is played by the
 * AudioMixerEngine (audio tracks + video clip audio) on a single clock, so
 * preview audio and video never drift.
 *
 * @param player The shared preview player (from the ViewModel)
 * @param previewStateFlow What to show, derived from the playhead position.
 *   Collected here (not in the parent screen) so that the per-tick preview
 *   updates during playback recompose only this preview, not the whole editor.
 * @param viewModel Used to load still-image overlay frames.
 */
@Composable
fun VideoPreview(
    player: VideoPreviewPlayer,
    previewStateFlow: StateFlow<VideoPreviewState>,
    viewModel: EditorViewModel,
    pxPerMs: Float = 0.05f,
    onPreviewTap: () -> Unit = {},
    onPreviewScrub: (deltaMs: Long) -> Unit = {},
    fullscreen: Boolean = false,
    onToggleFullscreen: () -> Unit = {},
    onSeekBy: (deltaMs: Long) -> Unit = {},
    playheadMsFlow: StateFlow<Long>? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val density = LocalDensity.current.density
    // TextureView (not SurfaceView): its content follows the Compose
    // graphicsLayer rotation/flip. A SurfaceView is a separate compositor
    // layer that ignores view rotation, so the preview showed the frame
    // squeezed into the rotated box instead of rotated.
    val previewView = remember { TextureView(context) }
    val overlayPlayers = remember { OverlayPreviewPlayers(context) }
    val previewState by previewStateFlow.collectAsState()
    val playerPositionMs by player.positionMs.collectAsState()
    val playheadMs by (playheadMsFlow ?: player.positionMs).collectAsState()

    // Release overlay players when the preview leaves the screen
    DisposableEffect(Unit) {
        onDispose { overlayPlayers.releaseAll() }
    }

    // Drop overlay players whose clip is no longer active at the playhead
    val overlayClipKey = previewState.overlays.joinToString(",") { it.clipId }
    LaunchedEffect(overlayClipKey) {
        overlayPlayers.releaseUnused(overlayClipKey.split(",").filter { it.isNotEmpty() }.toSet())
    }

    // Display (post-rotation) aspect of the clip under the playhead
    val displayRatio = if (previewState.displayWidth > 0 && previewState.displayHeight > 0) {
        previewState.displayWidth.toFloat() / previewState.displayHeight.toFloat()
    } else {
        16f / 9f
    }
    // MediaPlayer renders the source rotation metadata itself (buffer
    // transform, like VideoView), so the preview must apply ONLY the user
    // rotation on top. Applying the total rotation rotated portrait phone
    // videos twice.
    val userRotation = ((previewState.userRotation % 360) + 360) % 360
    val userSwaps = userRotation == 90 || userRotation == 270

    // Container: a box with the display aspect, fitted within the available
    // width and a 45%-of-screen max height (full screen when fullscreen),
    // centered on a black background.
    val maxWDp = (configuration.screenWidthDp - 16).coerceAtLeast(100)
    val maxHDp = if (fullscreen) {
        configuration.screenHeightDp.toFloat()
    } else {
        configuration.screenHeightDp * 0.45f
    }
    // The container has the EXPORT frame shape (picture format); the base
    // clip is fitted inside it with black bars, exactly like the export.
    val frameRatio = if (previewState.frameAspect > 0f) previewState.frameAspect else displayRatio
    var containerW = maxWDp.toFloat()
    var containerH = containerW / frameRatio
    if (containerH > maxHDp) {
        containerH = maxHDp
        containerW = containerH * frameRatio
    }
    // Base clip box: the clip's display aspect fitted into the frame
    var contentW = containerW
    var contentH = contentW / displayRatio
    if (contentH > containerH) {
        contentH = containerH
        contentW = contentH * displayRatio
    }

    // The TextureView is laid out with the aspect BEFORE the user rotation
    // (= source display aspect, the player already rotated by the metadata),
    // so the stretched frame fills it exactly; the graphicsLayer then rotates
    // it by the user rotation. For 90/270 the child is the container swapped
    // and the rotation maps it exactly onto the container.
    val childW = if (userSwaps) contentH else contentW
    val childH = if (userSwaps) contentW else contentH

    Box(
        modifier = modifier
            .then(if (fullscreen) Modifier.fillMaxSize() else Modifier.fillMaxWidth())
            .background(Color.Black)
            .pointerInput(pxPerMs, onPreviewTap, onPreviewScrub) {
                // Tap = play/pause (standard video-player affordance), so the
                // preview always responds.
                detectTapGestures(onTap = { onPreviewTap() })
                // Horizontal drag = relative scrub of the playhead.
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    if (pxPerMs > 0f) onPreviewScrub((dragAmount.x / pxPerMs).toLong())
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(containerW.dp, containerH.dp)
                .clip(RectangleShape),
            contentAlignment = Alignment.Center,
        ) {
            // Flips on the outer box (applied after the rotation, like the
            // export: rotation -> flips), rotation on the view itself.
            Box(
                modifier = Modifier
                    .size(contentW.dp, contentH.dp)
                    .clip(RectangleShape)
                    .graphicsLayer {
                        if (previewState.flipHorizontal) scaleX = -1f
                        if (previewState.flipVertical) scaleY = -1f
                    },
                contentAlignment = Alignment.Center,
            ) {
                AndroidView(
                    factory = { previewView },
                    modifier = Modifier
                        .requiredSize(childW.dp, childH.dp)
                        .graphicsLayer { rotationZ = userRotation.toFloat() },
                )
            }

            // Photo on the base track (slideshow) covers the idle player
            BaseImagePreviewLayer(previewState, viewModel, containerW, containerH)
            // Clip transition (crossfade still / dip to black) over the base frame
            TransitionPreviewLayer(
                state = previewState.transition,
                viewModel = viewModel,
                widthPx = (containerW * density).toInt(),
            )

            // PiP overlays active at the playhead, composited over the base
            // frame in track order (later tracks on top), positioned like in
            // the export: width = overlayScale * container width, aspect from
            // the source display size, centered at (posX, posY).
            previewState.overlays.forEach { ov ->
                var owDp = containerW * ov.overlayScale
                val aspect = if (ov.displayWidth > 0 && ov.displayHeight > 0) {
                    ov.displayWidth.toFloat() / ov.displayHeight
                } else {
                    1f
                }
                var ohDp = owDp / aspect
                // Taller than the frame: shrink both edges (same as export)
                if (ohDp > containerH) {
                    ohDp = containerH
                    owDp = ohDp * aspect
                }
                // Content before the user rotation (player/decoder already
                // applied the source rotation): swapped box for 90/270.
                val ovRot = ((ov.userRotation % 360) + 360) % 360
                val ovSwaps = ovRot == 90 || ovRot == 270
                val innerW = if (ovSwaps) ohDp else owDp
                val innerH = if (ovSwaps) owDp else ohDp
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .offset(
                            x = (ov.posX * containerW - owDp / 2f).dp,
                            y = (ov.posY * containerH - ohDp / 2f).dp,
                        )
                        .size(owDp.dp, ohDp.dp)
                        .graphicsLayer {
                            alpha = ov.opacity
                            if (ov.flipHorizontal) scaleX = -1f
                            if (ov.flipVertical) scaleY = -1f
                        },
                ) {
                  Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .requiredSize(innerW.dp, innerH.dp)
                        .graphicsLayer { rotationZ = ovRot.toFloat() },
                  ) {
                    if (ov.isImage) {
                        // Still image: decoded once (cached) and composited
                        // Decode at the width of the unrotated content box
                        // (= overlay height for 90/270) to stay sharp.
                        val bmp by produceState<Bitmap?>(null, ov.uri, innerW) {
                            value = viewModel.loadOverlayImage(ov.uri, (innerW * density).toInt())
                        }
                        if (bmp != null) {
                            Image(
                                bitmap = bmp!!.asImageBitmap(),
                                contentDescription = null,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    } else {
                        // Video overlay: own muted player on a TextureView
                        // (TextureView supports alpha for the opacity)
                        val textureView = remember(ov.clipId) { TextureView(context) }
                        AndroidView(
                            factory = { textureView },
                            modifier = Modifier.fillMaxSize(),
                        )
                        DisposableEffect(textureView, ov.clipId) {
                            textureView.isOpaque = false
                            val listener = object : TextureView.SurfaceTextureListener {
                                override fun onSurfaceTextureAvailable(
                                    st: SurfaceTexture, w: Int, h: Int,
                                ) {
                                    overlayPlayers.attach(ov.clipId, Surface(st))
                                    overlayPlayers.playClip(
                                        ov.clipId, ov.uri, ov.sourceMs, previewState.isPlaying,
                                    )
                                }

                                override fun onSurfaceTextureSizeChanged(
                                    st: SurfaceTexture, w: Int, h: Int,
                                ) = Unit

                                override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                                    overlayPlayers.attach(ov.clipId, null)
                                    return true
                                }

                                override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
                            }
                            textureView.surfaceTextureListener = listener
                            onDispose {
                                textureView.surfaceTextureListener = null
                                overlayPlayers.release(ov.clipId)
                            }
                        }
                        // Load/switch the clip under this overlay
                        LaunchedEffect(ov.clipId, ov.uri) {
                            overlayPlayers.playClip(
                                ov.clipId, ov.uri, ov.sourceMs, previewState.isPlaying,
                            )
                        }
                        // Scrub while paused: exact frame at the playhead.
                        // While playing: re-sync only on real drift (same
                        // 500 ms threshold as the base player).
                        LaunchedEffect(ov.sourceMs, previewState.isPlaying) {
                            if (!previewState.isPlaying) {
                                overlayPlayers.seekTo(ov.clipId, ov.sourceMs)
                            } else {
                                val drift = abs(overlayPlayers.positionMs(ov.clipId) - ov.sourceMs)
                                if (drift > 500L) {
                                    overlayPlayers.playClip(ov.clipId, ov.uri, ov.sourceMs, true)
                                }
                            }
                        }
                    }
                  }
                }
            }
        }

        // Attach/detach the rendering surface with its lifecycle
        DisposableEffect(previewView) {
            var previewSurface: Surface? = null
            fun attach(st: SurfaceTexture) {
                previewSurface?.release()
                previewSurface = Surface(st).also { player.attachSurface(it) }
            }
            fun detach() {
                player.attachSurface(null)
                previewSurface?.release()
                previewSurface = null
            }
            previewView.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) =
                    attach(st)

                // size changes: TextureView stretches the frame to the view
                override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) = Unit

                override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                    detach()
                    return true
                }

                override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
            }
            previewView.surfaceTexture?.let { attach(it) }
            onDispose {
                previewView.surfaceTextureListener = null
                detach()
            }
        }

        // Load the clip under the playhead (and re-seek when it changes)
        LaunchedEffect(previewState.clipPath) {
            previewState.clipPath?.let { player.playClip(it, previewState.sourceMs) }
        }

        // Preload the next base clip shortly before the cut, so switching at
        // the boundary is an instant player swap instead of a stale-frame gap.
        val preloadedForClip = remember { mutableStateOf<String?>(null) }
        LaunchedEffect(previewState.clipId, previewState.nextClipPath, previewState.msToClipEnd) {
            val next = previewState.nextClipPath
            if (next != null && previewState.clipId != null &&
                previewState.msToClipEnd in 0L..2000L &&
                preloadedForClip.value != previewState.clipId
            ) {
                preloadedForClip.value = previewState.clipId
                player.preloadClip(next)
            }
        }

        // Follow the transport play/pause state
        LaunchedEffect(previewState.isPlaying) {
            player.setPlaying(previewState.isPlaying)
        }

        // Scrub while paused: show the frame at the playhead. Skip while a
        // clip switch is pending (the player still shows the old clip).
        LaunchedEffect(previewState.sourceMs, previewState.isPlaying) {
            if (!previewState.isPlaying && previewState.clipPath != null &&
                player.currentClipPath == previewState.clipPath
            ) {
                player.seekTo(previewState.sourceMs)
            }
        }

        // Drift correction while playing: re-sync only when the player is
        // really off. The position poll itself adds apparent drift (up to
        // POSITION_POLL_MS), so a tight threshold would seek every few
        // hundred ms and make playback stutter; 500 ms absorbs poll jitter
        // and small clock differences while still correcting real desync.
        // Skip while the player is still on the previous clip (switch pending):
        // seeking the old player to the new clip's position would flash a
        // frame of the wrong clip at the cut.
        LaunchedEffect(playerPositionMs, previewState.isPlaying) {
            if (previewState.isPlaying && previewState.clipPath != null &&
                player.currentClipPath == previewState.clipPath
            ) {
                val drift = abs(playerPositionMs - previewState.sourceMs)
                if (drift > 500L) {
                    player.seekTo(previewState.sourceMs)
                }
            }
        }

        // When the playhead leaves the clip (gap), stop the video player so
        // it does not keep playing past the clip end under the gap overlay.
        LaunchedEffect(previewState.clipPath, previewState.isPlaying) {
            if (previewState.clipPath == null && previewState.isPlaying) {
                player.setPlaying(false)
            }
        }

        // Fullscreen toggle, bottom-right of the preview (in the editor) —
        // in fullscreen the same button (FullscreenExit) sits at the right end
        // of the control bar.
        if (!fullscreen) {
            IconButton(
                onClick = onToggleFullscreen,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp)
                    .size(40.dp)
                    .background(Color.Black.copy(alpha = 0.45f), CircleShape),
            ) {
                Icon(
                    Icons.Filled.Fullscreen,
                    contentDescription = stringResource(R.string.fullscreen_preview),
                    tint = Color.White,
                )
            }
        }

        // Fullscreen control bar (video-player style): seek back/forward,
        // play/pause, time; exit-fullscreen button at the bottom-right.
        if (fullscreen) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                IconButton(onClick = { onSeekBy(-10_000L) }, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Filled.Replay10, contentDescription = stringResource(R.string.back_10s), tint = Color.White)
                }
                IconButton(onClick = onPreviewTap, modifier = Modifier.size(44.dp)) {
                    Icon(
                        if (previewState.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (previewState.isPlaying) stringResource(R.string.pause) else stringResource(R.string.play),
                        tint = Color.White,
                        modifier = Modifier.size(28.dp),
                    )
                }
                IconButton(onClick = { onSeekBy(10_000L) }, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Filled.Forward10, contentDescription = stringResource(R.string.forward_10s), tint = Color.White)
                }
                Text(
                    text = formatTimeMs(playheadMs),
                    style = MaterialTheme.typography.labelLarge,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 6.dp),
                )
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onToggleFullscreen, modifier = Modifier.size(40.dp)) {
                    Icon(
                        Icons.Filled.FullscreenExit,
                        contentDescription = stringResource(R.string.exit_fullscreen),
                        tint = Color.White,
                    )
                }
            }
        }
    }
}

// ==========================================================================
// Video timeline area (video lanes + audio lanes)
// ==========================================================================

/** State of a cross-track video clip drag (long-press and drag). */
private data class VideoClipDragState(
    val clip: VideoClip,
    val fromTrackId: Int,
    val color: Long,
    val xMs: Float,
    val yPx: Float,
)

@Composable
fun VideoTimelineArea(
    project: Project,
    viewModel: EditorViewModel,
    timelineState: TimelineState,
    selectedVideoTrackId: Int?,
    selectedVideoClipIds: Set<String>,
    selectedVideoDropPoint: Pair<Int, Long>?,
    selectedTrackId: Int?,
    selectedClipIds: Set<String>,
    selectedDropPoint: Pair<Int, Long>?,
    onVideoClipTap: (String) -> Unit,
    onVideoLaneTap: (Int, Long) -> Unit,
    onAudioClipTap: (String) -> Unit,
    onAudioLaneTap: (Int, Long) -> Unit,
    onEmptyTap: () -> Unit,
    onImportVideoAt: (Int, Long) -> Unit,
    onImportAudioAt: (Int, Long) -> Unit,
    onSeek: (Long) -> Unit,
    onTrackLongPress: (Int) -> Unit = {},
) {
    val density = LocalDensity.current
    val hScroll = rememberScrollState()
    val vScroll = rememberScrollState()

    val dpPerMs: Float = TimelineState.BASE_DP_PER_SEC * timelineState.zoomLevel / 1000f
    val pxPerMs: Float = dpPerMs * density.density

    val contentWidthMs = maxOf(project.totalDurationMs + 3000L, 30000L)
    val contentWidth = (contentWidthMs * dpPerMs).dp

    val rulerHeight = 36.dp
    val trackHeight = 76.dp
    val headerWidth = 88.dp
    val videoCount = project.videoTracks.size
    val audioCount = project.tracks.size
    // +1 row: the "add layer" row at the bottom of the lanes
    val lanesHeight = (trackHeight.value * (videoCount + audioCount + 1).coerceAtLeast(1)).dp
    val laneHeightPx = with(density) { trackHeight.toPx() }
    // Lanes are interleaved in A/V pairs: video track i sits directly above
    // audio track i, so a linked pair occupies two ADJACENT layers (shown as
    // Layer 2i+1 / Layer 2i+2). laneItems = (isVideoLane, index in its list)
    val laneItems = buildList {
        val n = maxOf(videoCount, audioCount)
        for (i in 0 until n) {
            if (i < videoCount) add(true to i)
            if (i < audioCount) add(false to i)
        }
    }
    val laneCount = laneItems.size
    // Linked A/V pairs: video clips with an audio layer, audio clips linked to a video
    val shadowedVideoClipIds = project.linkedVideoClipIds
    val linkedAudioClipIds = project.allClips.filter { it.linkedVideoClipId != null }
        .map { it.id }.toSet()

    var viewportWidthPx by remember { mutableStateOf(0) }

    var videoDrag by remember { mutableStateOf<VideoClipDragState?>(null) }
    var audioDrag by remember { mutableStateOf<ClipDragState?>(null) }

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
        // Snap to clip edges, playhead and origin when close, else to the grid.
        // The dragged clip's OWN edges (and those of its linked A/V
        // counterpart, same position) are excluded: a clip must not snap to
        // itself (it would feel stuck).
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

    /** Lane position (0-based) under a drag position (yPx = top edge of the lane). */
    fun lanePosAt(yPx: Float): Int =
        ((yPx + laneHeightPx / 2) / laneHeightPx).toInt().coerceIn(0, laneCount - 1)

    /** Position of the nearest lane of the given kind (video/audio) to [pos]. */
    fun nearestLanePos(pos: Int, video: Boolean): Int {
        var best = pos.coerceIn(0, laneCount - 1)
        var bestDist = Int.MAX_VALUE
        laneItems.forEachIndexed { p, (isVideo, _) ->
            if (isVideo == video) {
                val d = kotlin.math.abs(p - pos)
                if (d < bestDist) { bestDist = d; best = p }
            }
        }
        return best
    }

    /** Video track index under a drag position (nearest VIDEO lane). */
    fun videoLaneAt(yPx: Float): Int =
        laneItems[nearestLanePos(lanePosAt(yPx), true)].second

    /** Audio track index under a drag position (nearest AUDIO lane). */
    fun audioLaneAt(yPx: Float): Int =
        laneItems[nearestLanePos(lanePosAt(yPx), false)].second

    /**
     * Snapped timeline position of a drag — exactly where the clip will land.
     * Uses a FINE grid (DRAG_SNAP_MAX_GRID_MS): at low zoom the adaptive grid
     * is whole seconds and would make dragging jump in coarse steps.
     */
    fun dragSnapX(xMs: Float, clipId: String): Long {
        val linkedId = project.findAudioShadowOf(clipId)?.second?.id
            ?: project.findLinkedVideoOf(clipId)?.second?.id
        val excluded = setOfNotNull(clipId, linkedId)
        return snap(
            xMs.toLong(),
            excludeClipIds = excluded,
            maxGridMs = TimelineState.DRAG_SNAP_MAX_GRID_MS,
        ).coerceAtLeast(0)
    }

    fun endVideoClipDrag() {
        val ds = videoDrag ?: return
        videoDrag = null
        if (project.videoTracks.isEmpty()) return
        // ds.yPx is the TOP edge of the dragged lane: the finger sits around
        // the lane center (yPx + h/2), so the target lane is the floor of the
        // center position — a drag must cross half a lane to change layer.
        val targetLane = videoLaneAt(ds.yPx)
        val targetTrackId = project.videoTracks[targetLane].id
        val targetOffset = dragSnapX(ds.xMs, ds.clip.id)
        android.util.Log.d(
            "DragDebug",
            "video END clip=${ds.clip.id.take(8)} from=${ds.fromTrackId} lane=$targetLane track=$targetTrackId " +
                "xMs=${ds.xMs.toLong()} snap=$targetOffset clipOff=${ds.clip.offsetMs} yPx=${ds.yPx.toLong()}",
        )
        if (targetTrackId == ds.fromTrackId && targetOffset == ds.clip.offsetMs) return
        viewModel.moveVideoClipToTrack(ds.fromTrackId, targetTrackId, ds.clip.id, targetOffset)
    }

    fun endAudioClipDrag() {
        val ds = audioDrag ?: return
        audioDrag = null
        if (project.tracks.isEmpty()) return
        // Audio lanes start BELOW the video lanes: subtract the video lane
        // count to get the audio lane index.
        val targetLane = audioLaneAt(ds.yPx)
        val targetTrackId = project.tracks[targetLane].id
        val targetOffset = dragSnapX(ds.xMs, ds.clip.id)
        android.util.Log.d(
            "DragDebug",
            "audio END clip=${ds.clip.id.take(8)} from=${ds.fromTrackId} lane=$targetLane track=$targetTrackId " +
                "xMs=${ds.xMs.toLong()} snap=$targetOffset clipOff=${ds.clip.offsetMs} yPx=${ds.yPx.toLong()}",
        )
        if (targetTrackId == ds.fromTrackId && targetOffset == ds.clip.offsetMs) return
        viewModel.moveClipToTrack(ds.fromTrackId, targetTrackId, ds.clip.id, targetOffset)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Ruler (synchronized with the lanes' horizontal scroll)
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
                // recomposes on playhead ticks, not the whole ruler/lanes
                PlayheadLine(viewModel, pxPerMs, rulerHeight)
            }
        }

        Row(modifier = Modifier.fillMaxSize()) {
            // Track headers in lane order (interleaved A/V pairs)
            Column(
                modifier = Modifier
                    .width(headerWidth)
                    .fillMaxHeight()
                    .verticalScroll(vScroll)
            ) {
                val layerWord = stringResource(R.string.layer)
                laneItems.forEachIndexed { pos, (isVideo, idx) ->
                    if (isVideo) {
                        val track = project.videoTracks[idx]
                        VideoTrackHeader(
                            track = track,
                            displayName = laneDisplayName(
                                track.name, pos, track.clips.isNotEmpty(), idx, isVideo = true, layerWord = layerWord,
                            ),
                            selected = track.id == selectedVideoTrackId,
                            height = trackHeight,
                            onToggleMute = { viewModel.toggleVideoTrackMute(track.id) },
                            onSelect = { viewModel.selectVideoTrack(track.id) },
                            onRemove = { viewModel.removeVideoTrack(track.id) },
                        )
                    } else {
                        val track = project.tracks[idx]
                        TrackHeader(
                            track = track,
                            displayName = laneDisplayName(
                                track.name, pos, track.clips.isNotEmpty(), idx, isVideo = false, layerWord = layerWord,
                            ),
                            selected = track.id == selectedTrackId,
                            height = trackHeight,
                            onToggleMute = { viewModel.toggleTrackMute(track.id) },
                            onToggleSolo = { viewModel.toggleTrackSolo(track.id) },
                            onSelect = { viewModel.selectTrack(track.id) },
                            onRemove = { viewModel.removeTrack(track.id) },
                            onVolumeChange = { viewModel.setTrackVolume(track.id, it) },
                            onLongPress = { onTrackLongPress(track.id) },
                        )
                    }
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

            // Lanes
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .onSizeChanged { viewportWidthPx = it.width }
                    .pinchZoom { viewModel.zoomBy(it) }
                    .horizontalScroll(hScroll)
                    .verticalScroll(vScroll)
            ) {
                Box(
                    modifier = Modifier
                        .width(contentWidth)
                        .height(lanesHeight)
                        // Tap on an empty lane area: select the drop point
                        // (video lane -> video drop point, audio lane -> audio)
                        .pointerInput(pxPerMs) {
                            detectTapGestures { offset ->
                                if (laneCount == 0) {
                                    onEmptyTap()
                                } else {
                                    val pos = (offset.y / laneHeightPx).toInt()
                                        .coerceIn(0, laneCount - 1)
                                    val (isVideo, idx) = laneItems[pos]
                                    val ms = snap((offset.x / pxPerMs).toLong().coerceAtLeast(0))
                                    if (isVideo) {
                                        onVideoLaneTap(project.videoTracks[idx].id, ms)
                                    } else {
                                        onAudioLaneTap(project.tracks[idx].id, ms)
                                    }
                                }
                            }
                        }
                ) {
                    Column {
                        // Lanes in interleaved A/V pair order (video track i
                        // directly above audio track i)
                        laneItems.forEachIndexed { pos, (isVideo, idx) ->
                            if (isVideo) {
                                val track = project.videoTracks[idx]
                                VideoTrackLane(
                                    track = track,
                                    laneHeightPx = laneHeightPx,
                                    viewModel = viewModel,
                                    dpPerMs = dpPerMs,
                                    pxPerMs = pxPerMs,
                                    height = trackHeight,
                                    snapEnabled = timelineState.snapToGrid,
                                    gridSizeMs = timelineState.gridSizeMs,
                                    selectedClipIds = selectedVideoClipIds,
                                    linkedVideoClipIds = shadowedVideoClipIds,
                                    dropPointMs = selectedVideoDropPoint
                                        ?.takeIf { it.first == track.id }?.second,
                                    onImportAt = onImportVideoAt,
                                    onClipTap = onVideoClipTap,
                                    onClipSelect = { viewModel.selectVideoClip(it, false) },
                                    onClipDragStart = { clip ->
                                        android.util.Log.d(
                                            "DragDebug",
                                            "video START clip=${clip.id.take(8)} track=${track.id} off=${clip.offsetMs}",
                                        )
                                        videoDrag = VideoClipDragState(
                                            clip = clip,
                                            fromTrackId = track.id,
                                            color = track.color,
                                            xMs = clip.offsetMs.toFloat(),
                                            yPx = pos * laneHeightPx,
                                        )
                                    },
                                    onClipDragUpdate = { dxMs, dyPx ->
                                        videoDrag = videoDrag?.let { ds ->
                                            ds.copy(
                                                xMs = (ds.xMs + dxMs).coerceAtLeast(0f),
                                                yPx = (ds.yPx + dyPx).coerceIn(
                                                    -laneHeightPx / 2f,
                                                    laneHeightPx * (laneCount - 0.5f),
                                                ),
                                            )
                                        }
                                    },
                                    onClipDragEnd = { endVideoClipDrag() },
                                    onClipDragCancel = {
                                        android.util.Log.d(
                                            "DragDebug",
                                            "video CANCEL clip=${videoDrag?.clip?.id?.take(8)} xMs=${videoDrag?.xMs?.toLong()}",
                                        )
                                        videoDrag = null
                                    },
                                )
                            } else {
                                val track = project.tracks[idx]
                                TrackLane(
                                    track = track,
                                    laneIndex = pos,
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
                                    onImportAt = onImportAudioAt,
                                    onClipTap = onAudioClipTap,
                                    onClipSelect = { viewModel.selectClip(it, false) },
                                    onClipDragStart = { clip ->
                                        android.util.Log.d(
                                            "DragDebug",
                                            "audio START clip=${clip.id.take(8)} track=${track.id} off=${clip.offsetMs}",
                                        )
                                        audioDrag = ClipDragState(
                                            clip = clip,
                                            fromTrackId = track.id,
                                            color = track.color,
                                            xMs = clip.offsetMs.toFloat(),
                                            yPx = pos * laneHeightPx,
                                        )
                                    },
                                    onClipDragUpdate = { dxMs, dyPx ->
                                        audioDrag = audioDrag?.let { ds ->
                                            ds.copy(
                                                xMs = (ds.xMs + dxMs).coerceAtLeast(0f),
                                                yPx = (ds.yPx + dyPx).coerceIn(
                                                    -laneHeightPx / 2f,
                                                    laneHeightPx * (laneCount - 0.5f),
                                                ),
                                            )
                                        }
                                    },
                                    onClipDragEnd = { endAudioClipDrag() },
                                    onClipDragCancel = {
                                        android.util.Log.d(
                                            "DragDebug",
                                            "audio CANCEL clip=${audioDrag?.clip?.id?.take(8)} xMs=${audioDrag?.xMs?.toLong()}",
                                        )
                                        audioDrag = null
                                    },
                                )
                            }
                        }

                        // "Add layer" row at the bottom: appends a new video
                        // layer (PiP overlay) or audio layer to the timeline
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
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            TextButton(onClick = { viewModel.addVideoTrack() }) {
                                Icon(
                                    Icons.Filled.VideoCall,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.add_video_layer))
                            }
                            TextButton(onClick = { viewModel.addTrack() }) {
                                Icon(
                                    Icons.Filled.PlaylistAdd,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.add_audio_layer))
                            }
                        }
                    }

                    // Playhead line over the whole lanes area (+ auto-scroll
                    // while playing, handled inside PlayheadLine)
                    PlayheadLine(
                        viewModel = viewModel,
                        pxPerMs = pxPerMs,
                        height = lanesHeight,
                        followPlayhead = true,
                        hScroll = hScroll,
                        viewportWidthPx = viewportWidthPx,
                    )

                    // Ghost of a video clip being dragged across layers — drawn
                    // at the SNAPPED position and target lane, exactly where the
                    // clip will land on release (what you see is what you get)
                    videoDrag?.let { ds ->
                        val ghostWidth = (ds.clip.timelineDurationMs * dpPerMs).dp
                        val ghostX = dragSnapX(ds.xMs, ds.clip.id)
                        val ghostY = nearestLanePos(lanePosAt(ds.yPx), true) * laneHeightPx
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

                    // Ghost of an audio clip being dragged — snapped position
                    // and target lane, exactly where it will land on release
                    audioDrag?.let { ds ->
                        val ghostWidth = (ds.clip.timelineDurationMs * dpPerMs).dp
                        val ghostX = dragSnapX(ds.xMs, ds.clip.id)
                        val ghostY = nearestLanePos(lanePosAt(ds.yPx), false) * laneHeightPx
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
                            "Tap a \"+\" (on a video lane or in the top bar) to import video files",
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
// Video track header
// ==========================================================================

@Composable
private fun VideoTrackHeader(
    track: VideoTrack,
    displayName: String,
    selected: Boolean,
    height: Dp,
    onToggleMute: () -> Unit,
    onSelect: () -> Unit,
    onRemove: () -> Unit,
) {
    val color = Color(track.color)
    // An EMPTY lane is neutral: no M/PiP controls until a clip is loaded
    // (the name shows "Layer N" for the same reason)
    val isEmpty = track.clips.isEmpty()
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(height)
            .background(if (selected) color.copy(alpha = 0.25f) else Color(0xFF232323))
            .border(0.5.dp, Color(0xFF3A3A3A))
            .clickable { onSelect() }
            .padding(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            displayName,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (!isEmpty) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                HeaderButton(
                    text = "M",
                    active = track.isMuted,
                    color = Color(0xFFE53935),
                    onClick = onToggleMute
                )
                if (track.isOverlay) {
                    Text(
                        "PiP",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF2196F3),
                        modifier = Modifier.align(Alignment.CenterVertically)
                    )
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            // Empty lane: delete aligned right, like the empty audio lane
            if (isEmpty) Spacer(Modifier.weight(1f))
            Icon(
                Icons.Filled.Delete,
                contentDescription = stringResource(R.string.remove_video_track),
                tint = Color(0xFF9E9E9E),
                modifier = Modifier
                    .size(18.dp)
                    .clickable { onRemove() }
            )
            if (!isEmpty) {
                Text(
                    quantityString(R.plurals.n_clips, track.clips.size),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFF9E9E9E)
                )
            }
        }
    }
}

// ==========================================================================
// Video track lane (clips as thumbnail filmstrips)
// ==========================================================================

@Composable
private fun VideoTrackLane(
    track: VideoTrack,
    laneHeightPx: Float,
    viewModel: EditorViewModel,
    dpPerMs: Float,
    pxPerMs: Float,
    height: Dp,
    snapEnabled: Boolean,
    gridSizeMs: Long,
    selectedClipIds: Set<String>,
    linkedVideoClipIds: Set<String>,
    dropPointMs: Long?,
    onImportAt: (Int, Long) -> Unit,
    onClipTap: (String) -> Unit,
    onClipSelect: (String) -> Unit,
    onClipDragStart: (VideoClip) -> Unit,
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
            VideoClipBlock(
                clip = clip,
                track = track,
                viewModel = viewModel,
                dpPerMs = dpPerMs,
                pxPerMs = pxPerMs,
                height = height,
                snapEnabled = snapEnabled,
                gridSizeMs = gridSizeMs,
                selected = selectedClipIds.contains(clip.id),
                isLinked = linkedVideoClipIds.contains(clip.id),
                onClipTap = onClipTap,
                onClipSelect = onClipSelect,
                onClipDragStart = onClipDragStart,
                onClipDragUpdate = onClipDragUpdate,
                onClipDragEnd = onClipDragEnd,
                onClipDragCancel = onClipDragCancel,
            )
        }

        // Transition buttons at the cuts of the base track
        TransitionMarkers(
            track = track,
            dpPerMs = dpPerMs,
            laneHeight = height,
            onClick = { viewModel.openTransitionEditor(it) },
        )

        // Drop-point marker: where the next video import will land
        if (dropPointMs != null) {
            Box(
                modifier = Modifier
                    .offset(x = (dropPointMs * dpPerMs).dp)
                    .width(2.dp)
                    .height(height)
                    .background(Color(0xFF2EC685))
            )
        }

        // "+" affordance for this lane, on the left edge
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
                contentDescription = stringResource(R.string.import_video_here),
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

// ==========================================================================
// Video clip block with thumbnail filmstrip, move and edge-trim gestures
// ==========================================================================

@Composable
private fun VideoClipBlock(
    clip: VideoClip,
    track: VideoTrack,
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
    onClipDragStart: (VideoClip) -> Unit,
    onClipDragUpdate: (Float, Float) -> Unit,
    onClipDragEnd: () -> Unit,
    onClipDragCancel: () -> Unit,
) {
    val trackColor = Color(track.color)

    // Live local state while dragging (committed to the ViewModel on drag end)
    var offsetMs by remember(clip.id, clip.offsetMs) { mutableStateOf(clip.offsetMs) }
    var startTrimMs by remember(clip.id, clip.startTrimMs) { mutableStateOf(clip.startTrimMs) }
    var endTrimMs by remember(clip.id, clip.endTrimMs) {
        mutableStateOf(if (clip.endTrimMs > clip.startTrimMs) clip.endTrimMs else clip.durationMs)
    }

    val visibleDurMs = ((endTrimMs - startTrimMs) / clip.speed.coerceAtLeast(0.05f)).toLong()
    val widthDp = (visibleDurMs * dpPerMs).dp

    // Thumbnails (loaded async by the ViewModel; version bump redraws)
    val version by viewModel.thumbnailVersion.collectAsState()
    LaunchedEffect(clip.id, clip.uri, version) {
        val visible = clip.effectiveDurationMs.coerceAtLeast(1L)
        viewModel.loadThumbnailAsync(clip, clip.startTrimMs)
        viewModel.loadThumbnailAsync(clip, clip.startTrimMs + visible / 2)
        viewModel.loadThumbnailAsync(clip, (clip.endTrimMs - 1).coerceAtLeast(clip.startTrimMs))
    }
    val thumbStart: Bitmap? = viewModel.getThumbnail(clip, clip.startTrimMs)
    val thumbMid: Bitmap? = viewModel.getThumbnail(clip, clip.startTrimMs + clip.effectiveDurationMs / 2)
    val thumbEnd: Bitmap? = viewModel.getThumbnail(clip, (clip.endTrimMs - 1).coerceAtLeast(clip.startTrimMs))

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
            .pointerInput(clip.id, pxPerMs) {
                detectTapGestures(
                    onTap = { onClipTap(clip.id) },
                    onLongPress = { onClipSelect(clip.id) }
                )
            }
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
        // Thumbnail filmstrip (falls back to a flat color while loading)
        Row(modifier = Modifier.fillMaxSize()) {
            listOfNotNull(thumbStart, thumbMid, thumbEnd)
                .ifEmpty { listOf<Bitmap?>(null) }
                .forEach { bmp ->
                    if (bmp != null) {
                        Image(
                            painter = BitmapPainter(bmp.asImageBitmap()),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .background(Color.Black.copy(alpha = 0.35f))
                        )
                    }
                }
        }

        // Dark scrim so the text stays readable over the thumbnails
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.30f))
        )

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
                if (abs(clip.speed - 1f) > 0.01f) add(String.format(Locale.US, "%.2fx", clip.speed))
                if (clip.rotation != 0) add("R${clip.normalizedRotation}°")
                if (clip.flipHorizontal) add("FH")
                if (clip.flipVertical) add("FV")
                if (clip.fadeInMs > 0) add("IN")
                if (clip.fadeOutMs > 0) add("OUT")
                if (clip.opacity < 1f) add("OP${(clip.opacity * 100).roundToInt()}%")
                if (clip.brightness != 0f || clip.contrast != 1f || clip.saturation != 1f) add("FX")
                if (clip.cropX != 0f || clip.cropY != 0f || clip.cropW != 1f || clip.cropH != 1f) add("CR")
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
                tag = "video " + clip.id.take(8) + " L",
                onDrag = { dxMs ->
                    val speed = clip.speed.coerceAtLeast(0.05f)
                    var dt = dxMs
                    val maxLeft = -(startTrimMs / speed)
                    val maxRight = (endTrimMs - VideoClip.MIN_VISIBLE_MS - startTrimMs) / speed
                    dt = dt.coerceIn(maxLeft, maxRight)
                    dt = ((offsetMs + dt).coerceAtLeast(0f)) - offsetMs
                    offsetMs += dt.toLong()
                    startTrimMs += (dt * speed).toLong()
                },
                onDragEnd = {
                    viewModel.trimVideoClipStartEdge(
                        track.id, clip.id, snap(offsetMs).coerceAtLeast(0), startTrimMs
                    )
                }
            )
            TrimHandle(
                modifier = Modifier.align(Alignment.CenterEnd),
                pxPerMs = pxPerMs,
                tag = "video " + clip.id.take(8) + " R",
                onDrag = { dxMs ->
                    val speed = clip.speed.coerceAtLeast(0.05f)
                    var dt = dxMs
                    val maxLeft = -((endTrimMs - VideoClip.MIN_VISIBLE_MS - startTrimMs) / speed)
                    val maxRight = (clip.durationMs - endTrimMs) / speed
                    dt = dt.coerceIn(maxLeft, maxRight)
                    endTrimMs += (dt * speed).toLong()
                },
                onDragEnd = {
                    viewModel.trimVideoClipEndEdge(track.id, clip.id, endTrimMs)
                }
            )
        }
    }
}

// ==========================================================================
// Video clip settings bottom sheet
// ==========================================================================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoClipSettingsSheet(
    viewModel: EditorViewModel,
    onDismiss: () -> Unit,
    onDelete: () -> Unit,
    onEditText: (String) -> Unit = {},
) {
    val selectedClipIds by viewModel.selectedVideoClipIds.collectAsState()
    val uiState by viewModel.uiState.collectAsState()
    val loaded = uiState as? EditorUiState.Loaded
    val clip = loaded?.project?.allVideoClips?.firstOrNull { selectedClipIds.contains(it.id) }
        ?: run { onDismiss(); return }
    val isOverlay = loaded?.project?.findVideoClip(clip.id)?.first?.isOverlay == true

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 32.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Text(
                clip.name,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                stringResource(R.string.clip_summary, formatTimeMs(clip.timelineDurationMs), selectedClipIds.size) +
                    if (isOverlay) stringResource(R.string.overlay_suffix) else "",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))
            if (clip.isText) {
                Button(
                    onClick = { onEditText(clip.id) },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.text_edit)) }
                Spacer(Modifier.height(12.dp))
            }

            // Rotate + flips
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(onClick = { viewModel.rotateSelectedVideoClips() }) {
                    Text(stringResource(R.string.rotate_90))
                }
                OutlinedButton(onClick = { viewModel.toggleSelectedVideoClipsFlipHorizontal() }) {
                    Text(if (clip.flipHorizontal) stringResource(R.string.flip_h_on) else stringResource(R.string.flip_h))
                }
                OutlinedButton(onClick = { viewModel.toggleSelectedVideoClipsFlipVertical() }) {
                    Text(if (clip.flipVertical) stringResource(R.string.flip_v_on) else stringResource(R.string.flip_v))
                }
            }
            // Slow zoom for photos on the base track (slideshow)
            if (clip.isImage && !isOverlay) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = { viewModel.toggleSelectedVideoClipsKenBurns() }) {
                    Text(
                        if (clip.kenBurns) stringResource(R.string.slideshow_zoom_on)
                        else stringResource(R.string.slideshow_zoom_off)
                    )
                }
            }
            Spacer(Modifier.height(12.dp))

            SettingSlider(
                label = stringResource(R.string.volume),
                valueText = "${(clip.volume * 100).roundToInt()}%",
                value = clip.volume,
                range = 0f..VideoClip.MAX_VOLUME,
                onCommit = { viewModel.setSelectedVideoClipsVolume(it) }
            )
            SettingSlider(
                label = stringResource(R.string.speed),
                valueText = String.format(Locale.US, "%.2fx", clip.speed),
                value = clip.speed,
                range = VideoClip.MIN_SPEED..VideoClip.MAX_SPEED,
                onCommit = { viewModel.setSelectedVideoClipsSpeed(it) }
            )
            SettingSlider(
                label = stringResource(R.string.fade_in),
                valueText = String.format(Locale.US, "%.1fs", clip.fadeInMs / 1000f),
                value = clip.fadeInMs.toFloat(),
                range = 0f..5000f,
                onCommit = { viewModel.setSelectedVideoClipsFadeIn(it.toLong()) }
            )
            SettingSlider(
                label = stringResource(R.string.fade_out),
                valueText = String.format(Locale.US, "%.1fs", clip.fadeOutMs / 1000f),
                value = clip.fadeOutMs.toFloat(),
                range = 0f..5000f,
                onCommit = { viewModel.setSelectedVideoClipsFadeOut(it.toLong()) }
            )
            SettingSlider(
                label = stringResource(R.string.brightness),
                valueText = String.format(Locale.US, "%+.2f", clip.brightness),
                value = clip.brightness,
                range = -1f..1f,
                onCommit = { viewModel.setSelectedVideoClipsBrightness(it) }
            )
            SettingSlider(
                label = stringResource(R.string.contrast),
                valueText = String.format(Locale.US, "%.2fx", clip.contrast),
                value = clip.contrast,
                range = 0f..2f,
                onCommit = { viewModel.setSelectedVideoClipsContrast(it) }
            )
            SettingSlider(
                label = stringResource(R.string.saturation),
                valueText = String.format(Locale.US, "%.2fx", clip.saturation),
                value = clip.saturation,
                range = 0f..2f,
                onCommit = { viewModel.setSelectedVideoClipsSaturation(it) }
            )

            // One-tap color presets, applied to every selected clip
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.presets),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                VideoPreset.VIDEO.forEach { preset ->
                    AssistChip(
                        text = videoPresetLabel(preset),
                        onClick = { viewModel.applyVideoPresetToSelected(preset) }
                    )
                }
            }

            // Crop window over the source frame (normalized 0..1)
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.crop_source),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            SettingSlider(
                label = stringResource(R.string.crop_left),
                valueText = String.format(Locale.US, "%.2f", clip.cropX),
                value = clip.cropX,
                range = 0f..1f,
                onCommit = { viewModel.setSelectedVideoClipsCrop(it, clip.cropY, clip.cropW, clip.cropH) }
            )
            SettingSlider(
                label = stringResource(R.string.crop_top),
                valueText = String.format(Locale.US, "%.2f", clip.cropY),
                value = clip.cropY,
                range = 0f..1f,
                onCommit = { viewModel.setSelectedVideoClipsCrop(clip.cropX, it, clip.cropW, clip.cropH) }
            )
            SettingSlider(
                label = stringResource(R.string.crop_width),
                valueText = String.format(Locale.US, "%.2f", clip.cropW),
                value = clip.cropW,
                // The window must stay inside the frame: max width = 1 - Left
                range = 0.05f..(1f - clip.cropX).coerceAtLeast(0.05f),
                onCommit = { viewModel.setSelectedVideoClipsCrop(clip.cropX, clip.cropY, it, clip.cropH) }
            )
            SettingSlider(
                label = stringResource(R.string.crop_height),
                valueText = String.format(Locale.US, "%.2f", clip.cropH),
                value = clip.cropH,
                range = 0.05f..(1f - clip.cropY).coerceAtLeast(0.05f),
                onCommit = { viewModel.setSelectedVideoClipsCrop(clip.cropX, clip.cropY, clip.cropW, it) }
            )

            // Overlay (PiP) controls
            if (isOverlay) {
                Spacer(Modifier.height(4.dp))
                Text(
                    stringResource(R.string.overlay_pip),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                SettingSlider(
                    label = stringResource(R.string.opacity),
                    valueText = "${(clip.opacity * 100).roundToInt()}%",
                    value = clip.opacity,
                    range = 0f..1f,
                    onCommit = { viewModel.setSelectedVideoClipsOpacity(it) }
                )
                SettingSlider(
                    label = stringResource(R.string.size),
                    valueText = "${(clip.overlayScale * 100).roundToInt()}%",
                    value = clip.overlayScale,
                    range = VideoClip.MIN_OVERLAY_SCALE..VideoClip.MAX_OVERLAY_SCALE,
                    onCommit = { viewModel.setSelectedVideoClipsOverlayScale(it) }
                )
                SettingSlider(
                    label = "Position X",
                    valueText = String.format(Locale.US, "%.2f", clip.posX),
                    value = clip.posX,
                    range = 0f..1f,
                    onCommit = { viewModel.setSelectedVideoClipsPosX(it) }
                )
                SettingSlider(
                    label = "Position Y",
                    valueText = String.format(Locale.US, "%.2f", clip.posY),
                    value = clip.posY,
                    range = 0f..1f,
                    onCommit = { viewModel.setSelectedVideoClipsPosY(it) }
                )
            }

            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(onClick = { viewModel.splitSelectedVideoAtPlayhead() }) {
                    Text(stringResource(R.string.action_split))
                }
                OutlinedButton(onClick = { viewModel.duplicateSelectedVideoClips() }) {
                    Text(stringResource(R.string.action_duplicate))
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(onClick = { viewModel.resetSelectedVideoClips() }) {
                    Text(stringResource(R.string.action_reset))
                }
                OutlinedButton(onClick = onDelete) {
                    Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}
