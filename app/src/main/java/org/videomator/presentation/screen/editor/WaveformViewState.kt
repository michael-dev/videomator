package org.videomator.presentation.screen.editor

import kotlin.math.roundToLong

/**
 * Pure (no Android dependencies) state of the zoomable waveform view used by
 * the audio import trim dialog: a visible window [viewStartMs, viewStartMs +
 * windowMs] over the source [0, durationMs], where windowMs = duration / zoom.
 *
 * Extracted so the pinch-zoom / pan math is unit-testable on the JVM.
 */
class WaveformViewState(
    val durationMs: Long,
    zoom: Float = 1f,
    viewStartMs: Long = 0L,
) {
    var zoom: Float = zoom.coerceIn(1f, MAX_ZOOM)
        private set
    var viewStartMs: Long = 0L
        private set

    init {
        this.viewStartMs = clampView(viewStartMs, zoom, durationMs)
    }

    /** Width of the visible window in source ms. */
    fun windowMs(): Long = (durationMs / zoom).toLong().coerceAtLeast(1L)

    /** Canvas px for a source position (widthPx = full canvas width). */
    fun msToPx(ms: Long, widthPx: Int): Float =
        (ms - viewStartMs).toFloat() / windowMs() * widthPx

    /** Source ms at a canvas px. */
    fun pxToMs(px: Float, widthPx: Int): Long =
        viewStartMs + (px / widthPx * windowMs()).roundToLong()

    /**
     * Pinch zoom by [factor] keeping the source position [anchorMs] fixed at
     * canvas fraction [anchorFraction] (0..1 of the width).
     */
    fun zoomAt(factor: Float, anchorMs: Long, anchorFraction: Float) {
        zoom = (zoom * factor).coerceIn(1f, MAX_ZOOM)
        viewStartMs = clampView(
            anchorMs - (anchorFraction * windowMs()).roundToLong(),
            zoom,
            durationMs,
        )
    }

    /** Pans the view by [dPx] canvas pixels (positive = content moves right). */
    fun panBy(dPx: Float, widthPx: Int) {
        if (zoom <= 1f) {
            viewStartMs = 0L
            return
        }
        viewStartMs = clampView(
            viewStartMs - (dPx / widthPx * windowMs()).roundToLong(),
            zoom,
            durationMs,
        )
    }

    private fun clampView(start: Long, z: Float, duration: Long): Long {
        if (z <= 1f) return 0L
        val window = (duration / z).toLong().coerceAtLeast(1L)
        return start.coerceIn(0L, (duration - window).coerceAtLeast(0L))
    }

    companion object {
        /** Maximum pinch zoom (1 = whole file visible). */
        const val MAX_ZOOM = 50f
    }
}
