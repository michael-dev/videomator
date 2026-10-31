package org.videomator.domain.model.audio

import org.junit.Assert.assertEquals
import org.junit.Test
import org.videomator.domain.model.video.VideoClip
import org.videomator.domain.model.video.VideoTrack

/**
 * Unit tests for ripple delete ([Track.removeClips] / [VideoTrack.removeClips]
 * with closeGaps = true): removing a clip shifts the following ones left by
 * the removed duration, closing the gap.
 */
class RippleDeleteTest {

    private fun audioClip(id: String, offsetMs: Long, durationMs: Long) = TrackClip(
        id = id,
        uri = "/tmp/$id.wav",
        name = id,
        offsetMs = offsetMs,
        durationMs = durationMs,
        endTrimMs = durationMs,
    )

    private fun videoClip(id: String, offsetMs: Long, durationMs: Long) = VideoClip(
        id = id,
        uri = "/tmp/$id.mp4",
        name = id,
        offsetMs = offsetMs,
        durationMs = durationMs,
        endTrimMs = durationMs,
    )

    private fun track() = Track(
        id = 1,
        clips = mutableListOf(
            audioClip("a", 0L, 1000L),
            audioClip("b", 1000L, 2000L),
            audioClip("c", 3000L, 1000L),
            audioClip("d", 4000L, 500L),
        ),
    )

    @Test
    fun `plain delete keeps the offsets of the remaining clips`() {
        val out = track().removeClips(setOf("b"), closeGaps = false)
        val byId = out.clips.associateBy { it.id }
        assertEquals(3, out.clips.size)
        assertEquals(0L, byId["a"]!!.offsetMs)
        assertEquals(3000L, byId["c"]!!.offsetMs)
        assertEquals(4000L, byId["d"]!!.offsetMs)
    }

    @Test
    fun `ripple delete closes the gap left by the removed clip`() {
        val out = track().removeClips(setOf("b"), closeGaps = true)
        val byId = out.clips.associateBy { it.id }
        assertEquals(0L, byId["a"]!!.offsetMs)
        // c and d shift left by b's 2000 ms
        assertEquals(1000L, byId["c"]!!.offsetMs)
        assertEquals(2000L, byId["d"]!!.offsetMs)
    }

    @Test
    fun `ripple delete of the first clip shifts everything to the origin`() {
        val out = track().removeClips(setOf("a"), closeGaps = true)
        val byId = out.clips.associateBy { it.id }
        assertEquals(0L, byId["b"]!!.offsetMs)
        assertEquals(2000L, byId["c"]!!.offsetMs)
        assertEquals(3000L, byId["d"]!!.offsetMs)
    }

    @Test
    fun `ripple delete of multiple clips accumulates the shift`() {
        val out = track().removeClips(setOf("a", "b"), closeGaps = true)
        val byId = out.clips.associateBy { it.id }
        assertEquals(2, out.clips.size)
        // 3000 ms of removed audio before c
        assertEquals(0L, byId["c"]!!.offsetMs)
        assertEquals(1000L, byId["d"]!!.offsetMs)
    }

    @Test
    fun `ripple delete of the last clip does not move the others`() {
        val out = track().removeClips(setOf("d"), closeGaps = true)
        val byId = out.clips.associateBy { it.id }
        assertEquals(0L, byId["a"]!!.offsetMs)
        assertEquals(1000L, byId["b"]!!.offsetMs)
        assertEquals(3000L, byId["c"]!!.offsetMs)
    }

    @Test
    fun `remaining clips stay sorted and non-overlapping after ripple`() {
        val out = track().removeClips(setOf("b", "c"), closeGaps = true)
        val offsets = out.clips.map { it.offsetMs }
        assertEquals(offsets, offsets.sorted())
        for (i in 1 until out.clips.size) {
            val prev = out.clips[i - 1]
            val cur = out.clips[i]
            assert(prev.timelineEndMs <= cur.offsetMs)
        }
    }

    @Test
    fun `video track ripple delete mirrors the audio behavior`() {
        val vt = VideoTrack(
            id = 1,
            clips = mutableListOf(
                videoClip("a", 0L, 1000L),
                videoClip("b", 1000L, 2000L),
                videoClip("c", 3000L, 1000L),
            ),
        )
        val plain = vt.removeClips(setOf("b"), closeGaps = false)
        assertEquals(3000L, plain.clips.first { it.id == "c" }.offsetMs)
        val rippled = vt.removeClips(setOf("b"), closeGaps = true)
        assertEquals(1000L, rippled.clips.first { it.id == "c" }.offsetMs)
    }

    @Test
    fun `removing unknown ids is a no-op`() {
        val t = track()
        assertEquals(t.clips.map { it.id to it.offsetMs }, t.removeClips(setOf("zzz"), true).clips.map { it.id to it.offsetMs })
    }
}
