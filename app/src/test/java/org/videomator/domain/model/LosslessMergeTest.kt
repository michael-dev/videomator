package org.videomator.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.videomator.domain.model.audio.TrackClip
import org.videomator.domain.model.video.VideoClip
import java.util.UUID

/**
 * Tests for the instant (lossless) merge of clips that are contiguous
 * segments of the same source — the result of one or more splits.
 *
 * Splitting clip C at srcSplit produces left = C.copy(endTrimMs = srcSplit)
 * and right = C.copy(startTrimMs = srcSplit, offsetMs = split); merging them
 * back must yield a single clip equivalent to C, with no re-render.
 */
class LosslessMergeTest {

    private fun audioClip(
        id: String = UUID.randomUUID().toString(),
        uri: String = "/src/a.wav",
        offsetMs: Long = 0L,
        durationMs: Long = 10_000L,
        startTrimMs: Long = 0L,
        endTrimMs: Long = 0L,
        volume: Float = 1f,
        pitch: Float = 0f,
        speed: Float = 1f,
        fadeInMs: Long = 0L,
        fadeOutMs: Long = 0L,
    ) = TrackClip(
        id = id, uri = uri, name = "clip", offsetMs = offsetMs,
        durationMs = durationMs, startTrimMs = startTrimMs, endTrimMs = endTrimMs,
        volume = volume, pitch = pitch, speed = speed,
        fadeInMs = fadeInMs, fadeOutMs = fadeOutMs,
    )

    private fun videoClip(
        id: String = UUID.randomUUID().toString(),
        uri: String = "/src/v.mp4",
        offsetMs: Long = 0L,
        durationMs: Long = 10_000L,
        startTrimMs: Long = 0L,
        endTrimMs: Long = 0L,
        volume: Float = 1f,
        speed: Float = 1f,
        fadeInMs: Long = 0L,
        fadeOutMs: Long = 0L,
    ) = VideoClip(
        id = id, uri = uri, name = "clip", offsetMs = offsetMs,
        durationMs = durationMs, startTrimMs = startTrimMs, endTrimMs = endTrimMs,
        volume = volume, speed = speed, fadeInMs = fadeInMs, fadeOutMs = fadeOutMs,
    )

    // Simulates Project.splitVideoClipAt: left keeps id, right gets a new one.
    private fun split(clip: VideoClip, atTimelineMs: Long): Pair<VideoClip, VideoClip> {
        val srcSplit = clip.startTrimMs + ((atTimelineMs - clip.timelineStartMs) * clip.speed).toLong()
        val left = clip.copy(endTrimMs = srcSplit, fadeOutMs = 0L)
        val right = clip.copy(
            id = UUID.randomUUID().toString(),
            offsetMs = atTimelineMs,
            startTrimMs = srcSplit,
            fadeInMs = 0L,
        )
        return left to right
    }

    @Test
    fun `video split pair merges back losslessly`() {
        val original = videoClip(durationMs = 10_000L)
        val (left, right) = split(original, atTimelineMs = 4_000L)

        val merged = VideoClip.losslessMergeOrNull(listOf(right, left)) // unordered on purpose
        assertNotNull(merged)
        merged!!
        assertEquals(original.uri, merged.uri)
        assertEquals(original.offsetMs, merged.offsetMs)
        assertEquals(original.startTrimMs, merged.startTrimMs)
        assertEquals(original.effectiveDurationMs, merged.effectiveDurationMs)
        assertEquals(original.timelineDurationMs, merged.timelineDurationMs)
        assertEquals(original.timelineEndMs, merged.timelineEndMs)
    }

    @Test
    fun `video three-way split merges into one clip`() {
        val original = videoClip(durationMs = 12_000L)
        val (a, b) = split(original, 3_000L)
        val (b1, c) = split(b, 8_000L)

        val merged = VideoClip.losslessMergeOrNull(listOf(c, a, b1))
        assertNotNull(merged)
        assertEquals(12_000L, merged!!.effectiveDurationMs)
        assertEquals(0L, merged.startTrimMs)
    }

    @Test
    fun `video merge refuses different sources`() {
        val (left, right) = split(videoClip(uri = "/src/a.mp4"), 4_000L)
        val other = right.copy(uri = "/src/b.mp4")
        assertNull(VideoClip.losslessMergeOrNull(listOf(left, other)))
    }

    @Test
    fun `video merge refuses timeline gap`() {
        val (left, right) = split(videoClip(), 4_000L)
        val gapped = right.copy(offsetMs = right.offsetMs + 500L)
        assertNull(VideoClip.losslessMergeOrNull(listOf(left, gapped)))
    }

    @Test
    fun `video merge refuses differing effects`() {
        val (left, right) = split(videoClip(), 4_000L)
        assertNull(VideoClip.losslessMergeOrNull(listOf(left, right.copy(volume = 0.5f))))
        assertNull(VideoClip.losslessMergeOrNull(listOf(left, right.copy(rotation = 90))))
    }

    @Test
    fun `video merge refuses inner fades`() {
        val (left, right) = split(videoClip(), 4_000L)
        assertNull(VideoClip.losslessMergeOrNull(listOf(left.copy(fadeOutMs = 200L), right)))
        assertNull(VideoClip.losslessMergeOrNull(listOf(left, right.copy(fadeInMs = 200L))))
    }

    @Test
    fun `audio split pair merges back losslessly keeping edge fades`() {
        val original = audioClip(durationMs = 10_000L, fadeInMs = 100L, fadeOutMs = 300L)
        val srcSplit = 4_000L
        val left = original.copy(endTrimMs = srcSplit, fadeOutMs = 0L)
        val right = original.copy(
            id = UUID.randomUUID().toString(),
            offsetMs = 4_000L,
            startTrimMs = srcSplit,
            fadeInMs = 0L,
        )

        val merged = TrackClip.losslessMergeOrNull(listOf(left, right))
        assertNotNull(merged)
        merged!!
        assertEquals(100L, merged.fadeInMs)   // outer fade-in preserved
        assertEquals(300L, merged.fadeOutMs)  // outer fade-out preserved
        assertEquals(10_000L, merged.effectiveDurationMs)
    }

    @Test
    fun `audio merge refuses differing pitch and single clip`() {
        val (left, right) = split(videoClip(), 4_000L).let { (l, r) ->
            audioClip(id = l.id, offsetMs = 0, durationMs = 10_000, endTrimMs = 4_000) to
                audioClip(id = r.id, offsetMs = 4_000, durationMs = 10_000, startTrimMs = 4_000)
        }
        assertNull(TrackClip.losslessMergeOrNull(listOf(left, right.copy(pitch = 2f))))
        assertNull(TrackClip.losslessMergeOrNull(listOf(left)))
    }
}
