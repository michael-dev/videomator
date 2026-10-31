package org.videomator.domain.model.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests for non-overlapping clip resolution within a track
 * (insert/push-right behavior).
 */
class TrackOverlapTest {

    private fun clip(
        id: String,
        offsetMs: Long,
        durationMs: Long,
        startTrimMs: Long = 0,
        endTrimMs: Long = durationMs,
    ) = TrackClip(
        id = id,
        uri = "/test/$id.wav",
        name = id,
        offsetMs = offsetMs,
        durationMs = durationMs,
        startTrimMs = startTrimMs,
        endTrimMs = endTrimMs,
    )

    @Test
    fun `non overlapping clips are untouched`() {
        val track = Track(1, clips = mutableListOf(clip("a", 0, 1000), clip("b", 2000, 1000)))
        val resolved = track.withoutOverlaps()
        assertEquals(0L, resolved.clips[0].offsetMs)
        assertEquals(2000L, resolved.clips[1].offsetMs)
    }

    @Test
    fun `extending a clip pushes the next one right`() {
        // a: [0 .. 1500), b: [1000 .. 2000) -> b must move to 1500
        val track = Track(1, clips = mutableListOf(clip("a", 0, 1500), clip("b", 1000, 1000)))
        val resolved = track.withoutOverlaps()
        assertEquals(0L, resolved.clips[0].offsetMs)
        assertEquals(1500L, resolved.clips[1].offsetMs)
    }

    @Test
    fun `pushing is transitive across chains`() {
        // a: [0..1500), b: [1000..2000), c: [1800..2600)
        // -> b to 1500, then c must move to 2500
        val track = Track(
            1,
            clips = mutableListOf(
                clip("a", 0, 1500),
                clip("b", 1000, 1000),
                clip("c", 1800, 800),
            ),
        )
        val resolved = track.withoutOverlaps()
        assertEquals(0L, resolved.clips[0].offsetMs)
        assertEquals(1500L, resolved.clips[1].offsetMs)
        assertEquals(2500L, resolved.clips[2].offsetMs)
    }

    @Test
    fun `dragging onto the previous clip snaps after it`() {
        // a: [0..1000), b dragged to [500..1500) -> b must start at 1000
        val track = Track(1, clips = mutableListOf(clip("a", 0, 1000), clip("b", 500, 1000)))
        val resolved = track.withoutOverlaps()
        assertEquals(1000L, resolved.clips[1].offsetMs)
        // No overlap remains
        assertTrue(resolved.clips[1].offsetMs >= resolved.clips[0].offsetMs + resolved.clips[0].timelineDurationMs)
    }

    @Test
    fun `out of order clips are sorted by offset`() {
        val track = Track(
            1,
            clips = mutableListOf(clip("late", 5000, 1000), clip("early", 0, 1000)),
        )
        val resolved = track.withoutOverlaps()
        assertEquals("early", resolved.clips[0].id)
        assertEquals("late", resolved.clips[1].id)
    }

    @Test
    fun `trims affect the occupied span`() {
        // a shows 600ms of source (trimmed), so b at 500 must move to 600
        val a = clip("a", 0, 1000, startTrimMs = 200, endTrimMs = 800)
        val b = clip("b", 500, 1000)
        val track = Track(1, clips = mutableListOf(a, b))
        val resolved = track.withoutOverlaps()
        assertEquals(600L, resolved.clips[1].offsetMs)
    }
}
