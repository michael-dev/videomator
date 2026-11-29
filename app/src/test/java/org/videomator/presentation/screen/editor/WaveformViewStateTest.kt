package org.videomator.presentation.screen.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [WaveformViewState], the zoomable waveform view math of the
 * audio import trim dialog (pinch zoom keeps the anchored source position
 * fixed; pan is clamped to the file bounds).
 */
class WaveformViewStateTest {

    private val duration = 10_000L // 10 s file
    private val width = 1000 // canvas px

    @Test
    fun `zoom 1 shows the whole file`() {
        val v = WaveformViewState(duration)
        assertEquals(1f, v.zoom)
        assertEquals(0L, v.viewStartMs)
        assertEquals(duration, v.windowMs())
        assertEquals(0f, v.msToPx(0L, width))
        assertEquals(width.toFloat(), v.msToPx(duration, width))
    }

    @Test
    fun `pinch zoom keeps the anchor position fixed`() {
        val v = WaveformViewState(duration)
        // pinch centered at 50% of the canvas: the ms there must not move
        val anchorMs = v.pxToMs(500f, width) // = 5000ms
        v.zoomAt(2f, anchorMs, 0.5f)
        assertEquals(2f, v.zoom)
        assertEquals(5_000L, v.windowMs())
        assertEquals(2_500L, v.viewStartMs)
        assertEquals(500f, v.msToPx(anchorMs, width), 0.5f)
    }

    @Test
    fun `zoom is clamped to max and view stays inside the file`() {
        val v = WaveformViewState(duration)
        v.zoomAt(1000f, 9_900L, 0.99f) // huge pinch near the end
        assertEquals(WaveformViewState.MAX_ZOOM, v.zoom)
        assertTrue(v.viewStartMs >= 0L)
        assertTrue(v.viewStartMs + v.windowMs() <= duration)
    }

    @Test
    fun `zooming back out to 1 resets the view to the start`() {
        val v = WaveformViewState(duration)
        v.zoomAt(4f, 5_000L, 0.5f)
        v.panBy(300f, width)
        v.zoomAt(0.25f, 5_000L, 0.5f)
        assertEquals(1f, v.zoom)
        assertEquals(0L, v.viewStartMs)
        assertEquals(duration, v.windowMs())
    }

    @Test
    fun `pan is clamped at both ends and ignored at zoom 1`() {
        val v = WaveformViewState(duration)
        v.panBy(500f, width) // zoom 1: no-op
        assertEquals(0L, v.viewStartMs)

        v.zoomAt(4f, 5_000L, 0.5f) // window = 2500ms, viewStart = 3750
        v.panBy(100_000f, width) // content far right -> view clamps to 0
        assertEquals(0L, v.viewStartMs)
        v.panBy(-100_000f, width) // content far left -> view clamps to the end
        assertEquals(duration - v.windowMs(), v.viewStartMs)
    }

    @Test
    fun `pxToMs and msToPx are inverse inside the window`() {
        val v = WaveformViewState(duration)
        v.zoomAt(8f, 3_000L, 0.25f)
        for (px in listOf(0f, 123f, 500f, 999f)) {
            val ms = v.pxToMs(px, width)
            assertEquals(px, v.msToPx(ms, width), 1.5f)
        }
    }
}
