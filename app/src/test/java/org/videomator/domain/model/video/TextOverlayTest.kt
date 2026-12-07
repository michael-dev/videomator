package org.videomator.domain.model.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.videomator.domain.model.audio.Project

/** Tests for text overlay parameters and their placement on overlay tracks. */
class TextOverlayTest {

    private fun clip(id: String, offsetMs: Long, durationMs: Long) = VideoClip(
        id = id, uri = "/t/$id.png", name = id,
        offsetMs = offsetMs, durationMs = durationMs, endTrimMs = durationMs, isImage = true,
    )

    @Test
    fun `overlay scale follows the reference width and is clamped`() {
        assertEquals(0.5f, TextOverlay.overlayScaleFor(960), 1e-4f)
        assertEquals(VideoClip.MAX_OVERLAY_SCALE, TextOverlay.overlayScaleFor(5000), 1e-4f)
        assertEquals(VideoClip.MIN_OVERLAY_SCALE, TextOverlay.overlayScaleFor(10), 1e-4f)
    }

    @Test
    fun `display name uses the first line and is shortened`() {
        assertEquals("Hallo", TextOverlay(text = "  Hallo\nWelt").displayName)
        assertEquals("Text", TextOverlay(text = "   ").displayName)
        val long = TextOverlay(text = "x".repeat(50)).displayName
        assertEquals(30, long.length)
        assertTrue(long.endsWith("…"))
    }

    @Test
    fun `size level is clamped to the available sizes`() {
        assertEquals(TextOverlay.SIZES_PX.first(), TextOverlay(sizeLevel = -3).fontSizePx, 0f)
        assertEquals(TextOverlay.SIZES_PX.last(), TextOverlay(sizeLevel = 99).fontSizePx, 0f)
    }

    @Test
    fun `position preset is recognized from posY`() {
        assertEquals(TextOverlay.Position.BOTTOM, TextOverlay.Position.fromPosY(0.88f))
        assertEquals(TextOverlay.Position.TOP, TextOverlay.Position.fromPosY(0.12f))
        assertNull(TextOverlay.Position.fromPosY(0.3f))
    }

    @Test
    fun `free overlay track is found or null when all are busy`() {
        val project = Project(
            videoTracks = listOf(
                VideoTrack(1, clips = mutableListOf(clip("base", 0, 20_000))),
                VideoTrack(2, isOverlay = true, clips = mutableListOf(clip("a", 0, 6_000))),
                VideoTrack(3, isOverlay = true, clips = mutableListOf(clip("b", 8_000, 2_000))),
            ),
        )
        // 1s..4s: track 2 busy, track 3 free
        assertEquals(3, TextOverlay.findFreeOverlayTrack(project, 1_000, 4_000))
        // 6s..8s: track 2 free again (clip ends exactly at 6s)
        assertEquals(2, TextOverlay.findFreeOverlayTrack(project, 6_000, 8_000))
        // 5s..9s: both busy
        assertNull(TextOverlay.findFreeOverlayTrack(project, 5_000, 9_000))
    }

    @Test
    fun `clip is a text clip only with text parameters`() {
        assertFalse(clip("a", 0, 1000).isText)
        assertTrue(clip("a", 0, 1000).copy(textOverlay = TextOverlay(text = "Hi")).isText)
    }
}
