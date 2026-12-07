package org.videomator.presentation.screen.editor

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.videomator.R
import org.videomator.domain.model.audio.Project
import org.videomator.domain.model.video.TransitionType
import org.videomator.domain.model.video.VideoClip
import org.videomator.domain.model.video.VideoTrack
import org.videomator.domain.model.video.VideoTransition
import org.videomator.domain.model.video.VideoTransitions

// ==========================================================================
// Preview
// ==========================================================================

/**
 * What the preview draws on top of the base player inside a transition
 * window. Simplified compared with the export: the "other" clip of a
 * crossfade is shown as a still frame (first frame of the incoming clip,
 * last frame of the outgoing one) faded over the playing video; a dip to
 * black darkens the picture with a black layer.
 */
data class TransitionPreviewState(
    val type: TransitionType,
    /** Opacity of the black layer (dip to black), 0..1. */
    val blackAlpha: Float = 0f,
    /** Clip shown as a still frame over the player (crossfade), or null. */
    val otherClip: VideoClip? = null,
    /** Source position of that still frame in ms. */
    val otherSourceMs: Long = 0L,
    /** Opacity of that still frame, 0..1. */
    val otherWeight: Float = 0f,
)

/** The transition preview at playhead [posMs], or null outside any window. */
internal fun transitionPreviewAt(project: Project, posMs: Long): TransitionPreviewState? {
    val tr = VideoTransitions.activeAt(project.baseVideoTrack, posMs) ?: return null
    return when (tr.type) {
        TransitionType.DIP_TO_BLACK -> TransitionPreviewState(
            type = tr.type,
            blackAlpha = 1f - tr.dipGainAt(posMs),
        )
        TransitionType.CROSSFADE -> {
            val p = tr.progressAt(posMs)
            if (posMs < tr.cutMs) {
                // Player shows the outgoing clip; incoming clip's first frame fades in
                TransitionPreviewState(
                    type = tr.type,
                    otherClip = tr.to,
                    otherSourceMs = tr.to.startTrimMs,
                    otherWeight = p,
                )
            } else {
                // Player shows the incoming clip; outgoing clip's last frame fades out
                val from = tr.from
                val srcEnd = if (from.endTrimMs > from.startTrimMs) from.endTrimMs else from.durationMs
                TransitionPreviewState(
                    type = tr.type,
                    otherClip = from,
                    otherSourceMs = (srcEnd - LAST_FRAME_OFFSET_MS).coerceAtLeast(from.startTrimMs),
                    otherWeight = 1f - p,
                )
            }
        }
    }
}

private const val LAST_FRAME_OFFSET_MS = 40L

/** Draws [state] over the base preview (fills the preview container). */
@Composable
internal fun TransitionPreviewLayer(
    state: TransitionPreviewState?,
    viewModel: EditorViewModel,
    widthPx: Int,
) {
    if (state == null) return
    val other = state.otherClip
    if (other != null && state.otherWeight > 0.01f) {
        val bmp by produceState<Bitmap?>(null, other.uri, state.otherSourceMs, widthPx) {
            value = viewModel.loadTransitionFrame(other, state.otherSourceMs, widthPx)
        }
        bmp?.let { b ->
            Image(
                bitmap = b.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = state.otherWeight },
            )
        }
    }
    if (state.blackAlpha > 0f) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = state.blackAlpha.coerceIn(0f, 1f)))
        )
    }
}

// ==========================================================================
// Timeline markers
// ==========================================================================

/**
 * Small round buttons at every cut of the base track where a transition is
 * possible (two clips touching). Highlighted when a transition is set.
 * Tapping opens the transition dialog for the clip before the cut.
 */
@Composable
internal fun TransitionMarkers(
    track: VideoTrack,
    dpPerMs: Float,
    laneHeight: Dp,
    onClick: (clipId: String) -> Unit,
) {
    if (track.isOverlay) return
    val size = 22.dp
    track.clips.forEach { clip ->
        val next = VideoTransitions.nextAdjacent(track, clip.id) ?: return@forEach
        val active = clip.transitionOut != null
        val description = stringResource(R.string.transition_marker)
        Box(
            modifier = Modifier
                .offset(
                    x = (next.offsetMs * dpPerMs).dp - size / 2,
                    y = laneHeight - size - 2.dp,
                )
                .size(size)
                .clip(CircleShape)
                .background(
                    if (active) MaterialTheme.colorScheme.primary
                    else Color(0xCC424242)
                )
                .clickable { onClick(clip.id) },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Filled.Compare,
                contentDescription = description,
                tint = if (active) MaterialTheme.colorScheme.onPrimary else Color(0xFFBDBDBD),
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

// ==========================================================================
// Dialog
// ==========================================================================

/** Shows the transition dialog while [EditorViewModel.transitionEditClipId] is set. */
@Composable
internal fun TransitionDialogHost(viewModel: EditorViewModel) {
    val clipId by viewModel.transitionEditClipId.collectAsState()
    val id = clipId ?: return
    val current = remember(id) { viewModel.transitionOf(id) }
    TransitionDialog(
        initial = current,
        onDismiss = { viewModel.closeTransitionEditor() },
        onConfirm = { t ->
            viewModel.setTransition(id, t)
            viewModel.closeTransitionEditor()
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TransitionDialog(
    initial: VideoTransition?,
    onDismiss: () -> Unit,
    onConfirm: (VideoTransition?) -> Unit,
) {
    var type by remember { mutableStateOf(initial?.type) }
    var duration by remember {
        mutableLongStateOf(initial?.durationMs ?: VideoTransition.DEFAULT_DURATION_MS)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.transition_to_next)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val options = listOf(
                    null to stringResource(R.string.transition_none),
                    TransitionType.CROSSFADE to stringResource(R.string.transition_crossfade),
                    TransitionType.DIP_TO_BLACK to stringResource(R.string.transition_dip_black),
                )
                options.forEach { (value, label) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { type = value },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = type == value, onClick = { type = value })
                        Text(label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
                if (type != null) {
                    Text(
                        stringResource(R.string.transition_duration),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        VideoTransition.DURATIONS_MS.forEach { ms ->
                            FilterChip(
                                selected = duration == ms,
                                onClick = { duration = ms },
                                label = {
                                    Text(stringResource(R.string.transition_seconds, formatSeconds(ms)))
                                },
                            )
                        }
                    }
                    if (type == TransitionType.CROSSFADE) {
                        Text(
                            stringResource(R.string.transition_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                onConfirm(type?.let { VideoTransition(it, duration) })
            }) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

/** 500 -> "0,5" / "0.5" (locale decimal separator), 1000 -> "1". */
private fun formatSeconds(ms: Long): String {
    return if (ms % 1000L == 0L) {
        (ms / 1000L).toString()
    } else {
        String.format(java.util.Locale.getDefault(), "%.1f", ms / 1000.0)
    }
}
