package org.videomator.domain.model.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests for the video clip/track model: timeline math (trims, speed),
 * normalization, overlap resolution and the audio mapping used by the mixer.
 */
class VideoClipTest {

    private fun clip(
        id: String,
        offsetMs: Long = 0L,
        durationMs: Long = 10_000L,
        startTrimMs: Long = 0L,
        endTrimMs: Long = durationMs,
        speed: Float = 1.0f,
        fadeInMs: Long = 0L,
        fadeOutMs: Long = 0L,
    ) = VideoClip(
        id = id,
        uri = "/test/$id.mp4",
        name = id,
        offsetMs = offsetMs,
        durationMs = durationMs,
        startTrimMs = startTrimMs,
        endTrimMs = endTrimMs,
        speed = speed,
        fadeInMs = fadeInMs,
        fadeOutMs = fadeOutMs,
    )

    @Test
    fun `timeline duration accounts for trims and speed`() {
        // 10s source, trimmed to [2s .. 6s) = 4s visible, at 2x = 2s on timeline
        val c = clip("a", durationMs = 10_000L, startTrimMs = 2_000L, endTrimMs = 6_000L, speed = 2.0f)
        assertEquals(4_000L, c.effectiveDurationMs)
        assertEquals(2_000L, c.timelineDurationMs)
        assertEquals(2_000L, c.timelineEndMs)
    }

    @Test
    fun `slow motion stretches the timeline duration`() {
        val c = clip("a", durationMs = 10_000L, speed = 0.5f)
        assertEquals(20_000L, c.timelineDurationMs)
    }

    @Test
    fun `extend limits are bounded by the source`() {
        val c = clip("a", durationMs = 10_000L, startTrimMs = 2_000L, endTrimMs = 8_000L)
        assertEquals(2_000L, c.maxExtendStartMs)
        assertEquals(2_000L, c.maxExtendEndMs)
    }

    @Test
    fun `normalized clamps trims to the source and enforces a minimum`() {
        val c = clip("a", durationMs = 10_000L, startTrimMs = -500L, endTrimMs = 99_999L)
            .normalized()
        assertEquals(0L, c.startTrimMs)
        assertEquals(10_000L, c.endTrimMs)

        // Inverted trims: end falls back to the source end (start is kept)
        val inverted = clip("a", durationMs = 10_000L, startTrimMs = 8_000L, endTrimMs = 2_000L)
            .normalized()
        assertEquals(8_000L, inverted.startTrimMs)
        assertEquals(10_000L, inverted.endTrimMs)
        assertEquals(2_000L, inverted.effectiveDurationMs)
    }

    @Test
    fun `normalized clamps the crop window`() {
        val c = clip("a").copy(cropX = 0.5f, cropY = 0.5f, cropW = 2f, cropH = -1f).normalized()
        assertEquals(0.5f, c.cropX)
        assertEquals(0.5f, c.cropY)
        // Width is clamped to the remaining space right of cropX (1 - 0.5 = 0.5)
        assertEquals(0.5f, c.cropW)
        // Negative height falls back to the minimum crop size
        assertEquals(0.01f, c.cropH)
    }

    @Test
    fun `fade gain follows the envelope`() {
        val c = clip("a", durationMs = 10_000L, fadeInMs = 1_000L, fadeOutMs = 1_000L)
        assertEquals(0f, c.fadeGainAt(0L, 10_000L), 0.001f)
        assertEquals(0.5f, c.fadeGainAt(500L, 10_000L), 0.001f)
        assertEquals(1f, c.fadeGainAt(5_000L, 10_000L), 0.001f)
        assertEquals(0.5f, c.fadeGainAt(9_500L, 10_000L), 0.001f)
    }

    @Test
    fun `hasEffects detects any adjustment`() {
        assertFalse(clip("a").hasEffects)
        assertTrue(clip("a", speed = 1.5f).hasEffects)
        assertTrue(clip("a").copy(rotation = 90).hasEffects)
        assertTrue(clip("a").copy(flipHorizontal = true).hasEffects)
        assertTrue(clip("a").copy(brightness = 0.2f).hasEffects)
        assertTrue(clip("a", startTrimMs = 100L).hasEffects)
    }

    @Test
    fun `asAudioClip maps the audio-relevant fields`() {
        val c = clip("a", offsetMs = 500L, durationMs = 10_000L, startTrimMs = 1_000L,
            endTrimMs = 9_000L, speed = 1.5f)
            .copy(volume = 0.5f, fadeInMs = 100L, fadeOutMs = 200L)
        val audio = c.asAudioClip()
        assertEquals(c.id, audio.id)
        assertEquals(c.uri, audio.uri)
        assertEquals(c.offsetMs, audio.offsetMs)
        assertEquals(c.durationMs, audio.durationMs)
        assertEquals(c.startTrimMs, audio.startTrimMs)
        assertEquals(c.endTrimMs, audio.endTrimMs)
        assertEquals(c.speed, audio.speed)
        assertEquals(c.volume, audio.volume)
        assertEquals(c.fadeInMs, audio.fadeInMs)
        assertEquals(c.fadeOutMs, audio.fadeOutMs)
        assertEquals(c.timelineDurationMs, audio.timelineDurationMs)
    }

    @Test
    fun `video track withoutOverlaps pushes overlapping clips right`() {
        val track = VideoTrack(
            1,
            clips = mutableListOf(
                clip("a", offsetMs = 0L, durationMs = 1_500L),
                clip("b", offsetMs = 1_000L, durationMs = 1_000L),
            ),
        )
        val resolved = track.withoutOverlaps()
        assertEquals(0L, resolved.clips[0].offsetMs)
        assertEquals(1_500L, resolved.clips[1].offsetMs)
    }

    @Test
    fun `non overlapping video clips are untouched`() {
        val track = VideoTrack(
            1,
            clips = mutableListOf(
                clip("a", offsetMs = 0L, durationMs = 1_000L),
                clip("b", offsetMs = 2_000L, durationMs = 1_000L),
            ),
        )
        val resolved = track.withoutOverlaps()
        assertEquals(0L, resolved.clips[0].offsetMs)
        assertEquals(2_000L, resolved.clips[1].offsetMs)
    }

    @Test
    fun `rotation metadata swaps dimensions`() {
        assertFalse(clip("a").swapsDimensions)
        assertTrue(clip("a").copy(rotation = 90).swapsDimensions)
        assertTrue(clip("a").copy(rotation = 270).swapsDimensions)
        assertFalse(clip("a").copy(rotation = 180).swapsDimensions)
        // Normalization handles negative and >360 values
        assertEquals(90, clip("a").copy(rotation = 450).normalizedRotation)
        assertEquals(270, clip("a").copy(rotation = -90).normalizedRotation)
    }

    @Test
    fun `display dimensions swap when the total rotation is 90 or 270`() {
        val landscape = clip("a").copy(sourceWidth = 1280, sourceHeight = 720, sourceRotation = 90)
        // Portrait video: raw 1280x720 + 90° metadata -> displayed as 720x1280
        assertEquals(90, landscape.totalRotation)
        assertTrue(landscape.totalSwapsDimensions)
        assertEquals(720, landscape.displayWidth)
        assertEquals(1280, landscape.displayHeight)

        // User rotation combines with the metadata rotation
        val userRotated = landscape.copy(rotation = 270)
        assertEquals(0, userRotated.totalRotation)
        assertFalse(userRotated.totalSwapsDimensions)
        assertEquals(1280, userRotated.displayWidth)
        assertEquals(720, userRotated.displayHeight)

        // No rotation: display == raw
        val plain = clip("a").copy(sourceWidth = 1920, sourceHeight = 1080, sourceRotation = 0)
        assertEquals(1920, plain.displayWidth)
        assertEquals(1080, plain.displayHeight)

        // Unknown source size -> 0 (callers fall back to defaults)
        val unknown = clip("a")
        assertEquals(0, unknown.displayWidth)
        assertEquals(0, unknown.displayHeight)
    }
}
