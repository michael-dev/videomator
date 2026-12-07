package org.videomator.presentation.screen.editor

import androidx.compose.ui.res.stringResource
import org.videomator.R
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.sqrt

/**
 * Import-time trim dialog for audio files (TikTok-style cut): the waveform
 * of the picked file is shown with a selection window. One finger drags the
 * left/right edges to resize the window or the middle to slide it along the
 * file; **pinch with two fingers zooms the waveform** (around the pinch
 * center) and a two-finger drag pans the view, for precise cuts on long
 * files. Confirming imports only the selected range (stored as
 * non-destructive trims on the clip).
 */
@Composable
fun AudioImportTrimDialog(
    fileName: String,
    durationMs: Long,
    peaks: FloatArray,
    onConfirm: (startMs: Long, endMs: Long) -> Unit,
    onSkip: () -> Unit,
) {
    val duration = durationMs.coerceAtLeast(1L)
    var selStart by remember(duration) { mutableStateOf(0L) }
    var selEnd by remember(duration) { mutableStateOf(duration) }
    var widthPx by remember { mutableStateOf(1) }
    // Zoomable view over the source (pinch with two fingers)
    val view = remember(duration) { WaveformViewState(duration) }
    var zoom by remember(duration) { mutableStateOf(1f) } // mirror for the label

    fun msToPx(ms: Long): Float = view.msToPx(ms, widthPx)
    fun pxToMs(px: Float): Long = view.pxToMs(px, widthPx)

    fun clampSelection(start: Long, end: Long): Pair<Long, Long> {
        val s = start.coerceIn(0L, duration - MIN_SELECTION_MS)
        val e = end.coerceIn(s + MIN_SELECTION_MS, duration)
        return s to e
    }

    AlertDialog(
        onDismissRequest = onSkip,
        title = { Text(fileName) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    stringResource(R.string.trim_hint),
                    style = MaterialTheme.typography.bodySmall,
                )
                val primary = MaterialTheme.colorScheme.primary
                val dimmed = Color.White.copy(alpha = 0.25f)
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(96.dp)
                        .background(
                            MaterialTheme.colorScheme.surfaceVariant,
                            RoundedCornerShape(8.dp),
                        )
                        .onSizeChanged { widthPx = it.width.coerceAtLeast(1) }
                        .pointerInput(duration, peaks) {
                            // One finger = selection gestures (edge trim / slide);
                            // two fingers = pinch zoom around the centroid +
                            // two-finger pan of the zoomed view.
                            var mode: Int? = null // 0 = left edge, 1 = right edge, 2 = slide selection
                            var lastX = 0f
                            var pinchDist = 0f
                            var lastCentroidX = 0f
                            awaitPointerEventScope {
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val pressed = event.changes.filter { it.pressed }
                                    when {
                                        pressed.size >= 2 -> {
                                            val p0 = pressed[0].position
                                            val p1 = pressed[1].position
                                            val c = Offset((p0.x + p1.x) / 2f, (p0.y + p1.y) / 2f)
                                            val dist = sqrt(
                                                (p0.x - p1.x) * (p0.x - p1.x) +
                                                    (p0.y - p1.y) * (p0.y - p1.y)
                                            )
                                            if (pinchDist > 0f && dist > 0f) {
                                                // ms under the centroid stays fixed while zooming
                                                val msAtCentroid = pxToMs(c.x)
                                                view.zoomAt(dist / pinchDist, msAtCentroid, c.x / widthPx)
                                                zoom = view.zoom
                                                // two-finger pan
                                                if (lastCentroidX != 0f && view.zoom > 1f) {
                                                    view.panBy(c.x - lastCentroidX, widthPx)
                                                }
                                            }
                                            pinchDist = dist
                                            lastCentroidX = c.x
                                            event.changes.forEach { it.consume() }
                                        }
                                        pressed.size == 1 -> {
                                            pinchDist = 0f
                                            lastCentroidX = 0f
                                            val ch = pressed[0]
                                            if (mode == null) {
                                                val x = ch.position.x
                                                val startX = msToPx(selStart)
                                                val endX = msToPx(selEnd)
                                                val zone = (widthPx * 0.06f).coerceAtLeast(24f)
                                                mode = when {
                                                    x < startX + zone -> 0
                                                    x > endX - zone -> 1
                                                    else -> 2
                                                }
                                                lastX = x
                                            }
                                            val x = ch.position.x
                                            when (mode) {
                                                0 -> {
                                                    val (s, e) = clampSelection(pxToMs(x), selEnd)
                                                    selStart = s; selEnd = e
                                                }
                                                1 -> {
                                                    val (s, e) = clampSelection(selStart, pxToMs(x))
                                                    selStart = s; selEnd = e
                                                }
                                                else -> {
                                                    // slide the whole selection
                                                    val dMs = pxToMs(x) - pxToMs(lastX)
                                                    if (dMs != 0L) {
                                                        val w = selEnd - selStart
                                                        val newStart = (selStart + dMs)
                                                            .coerceIn(0L, duration - w)
                                                        selStart = newStart
                                                        selEnd = newStart + w
                                                    }
                                                }
                                            }
                                            lastX = x
                                            ch.consume()
                                        }
                                        else -> {
                                            mode = null
                                            pinchDist = 0f
                                            lastX = 0f
                                            lastCentroidX = 0f
                                        }
                                    }
                                }
                            }
                        },
                ) {
                    val w = size.width
                    val h = size.height
                    val n = peaks.size.coerceAtLeast(1)
                    val visStart = view.viewStartMs
                    val visEnd = view.viewStartMs + view.windowMs()
                    // Dimmed full waveform (only the visible range is drawn)
                    for (i in 0 until n) {
                        val ms = i.toLong() * duration / n
                        if (ms < visStart || ms > visEnd) continue
                        val x = msToPx(ms)
                        if (x < 0f || x > w) continue
                        val barH = (peaks[i] * h * 0.9f).coerceAtLeast(1f)
                        drawLine(
                            color = dimmed,
                            start = Offset(x, h / 2f - barH / 2f),
                            end = Offset(x, h / 2f + barH / 2f),
                            strokeWidth = 2f,
                        )
                    }
                    // Highlighted selection (clamped to the visible window)
                    val sx = msToPx(selStart).coerceIn(0f, w)
                    val ex = msToPx(selEnd).coerceIn(0f, w)
                    if (ex > sx) {
                        drawRect(
                            color = primary.copy(alpha = 0.25f),
                            topLeft = Offset(sx, 0f),
                            size = Size(ex - sx, h),
                        )
                        for (i in 0 until n) {
                            val ms = i.toLong() * duration / n
                            if (ms < visStart || ms > visEnd) continue
                            val x = msToPx(ms)
                            if (x < sx || x > ex) continue
                            val barH = (peaks[i] * h * 0.9f).coerceAtLeast(1f)
                            drawLine(
                                color = primary,
                                start = Offset(x, h / 2f - barH / 2f),
                                end = Offset(x, h / 2f + barH / 2f),
                                strokeWidth = 2f,
                            )
                        }
                    }
                    // Edge handles
                    drawLine(color = primary, start = Offset(sx, 0f), end = Offset(sx, h), strokeWidth = 4f)
                    drawLine(color = primary, start = Offset(ex, 0f), end = Offset(ex, h), strokeWidth = 4f)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        formatMs(selStart),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        "${formatMs(selStart)} – ${formatMs(selEnd)}  (${formatMs(selEnd - selStart)})" +
                            if (view.zoom > 1f) "  ·  ${view.zoom.toInt()}x" else "",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        formatMs(selEnd),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(selStart, selEnd) }) { Text(stringResource(R.string.action_import)) }
        },
        dismissButton = {
            TextButton(onClick = onSkip) { Text(stringResource(R.string.action_skip)) }
        },
    )
}

/** Minimum selectable range in the trim dialog. */
private const val MIN_SELECTION_MS = 100L

/** Formats milliseconds as m:ss.d */
private fun formatMs(ms: Long): String {
    val m = (ms / 60_000).toInt()
    val s = ms / 1000.0 - m * 60
    return String.format(Locale.US, "%d:%04.1f", m, s)
}
