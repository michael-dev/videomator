package org.videomator.domain.model.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.videomator.domain.model.state.TimelineMarker
import org.videomator.domain.model.video.VideoClip
import org.videomator.domain.model.video.VideoTrack

/**
 * Unit tests for the project-level helpers added for the pro editor:
 * markers, range selection ([Project.clipsInRange]) and nudging
 * ([Project.moveClipsBy]).
 */
class ProjectMarkersTest {

    private fun audioClip(id: String, offsetMs: Long, durationMs: Long) = TrackClip(
        id = id,
        uri = "/tmp/$id.wav",
        name = id,
        offsetMs = offsetMs,
        durationMs = durationMs,
        endTrimMs = durationMs,
    )

    private fun project() = Project(
        name = "p",
        tracks = listOf(
            Track(
                id = 1,
                clips = mutableListOf(
                    audioClip("a", 0L, 1000L),
                    audioClip("b", 1000L, 2000L),
                    audioClip("c", 3000L, 1000L),
                ),
            )
        ),
        videoTracks = listOf(
            VideoTrack(
                id = 1,
                clips = mutableListOf(
                    VideoClip(
                        id = "v1",
                        uri = "/tmp/v1.mp4",
                        name = "v1",
                        offsetMs = 500L,
                        durationMs = 2000L,
                        endTrimMs = 2000L,
                    )
                ),
            )
        ),
    )

    // ------------------------------------------------------------------
    // Markers
    // ------------------------------------------------------------------

    @Test
    fun `addMarker keeps markers sorted by position`() {
        var p = project()
        p = p.addMarker(TimelineMarker(positionMs = 5000L, name = "M2"))
        p = p.addMarker(TimelineMarker(positionMs = 1000L, name = "M1"))
        assertEquals(listOf("M1", "M2"), p.markers.map { it.name })
        assertEquals(listOf(1000L, 5000L), p.markers.map { it.positionMs })
    }

    @Test
    fun `removeMarker drops only that marker`() {
        var p = project().addMarker(TimelineMarker(id = "m1", positionMs = 100L))
            .addMarker(TimelineMarker(id = "m2", positionMs = 200L))
        p = p.removeMarker("m1")
        assertEquals(listOf("m2"), p.markers.map { it.id })
    }

    @Test
    fun `moveMarker clamps to the timeline origin`() {
        var p = project().addMarker(TimelineMarker(id = "m1", positionMs = 500L))
        p = p.moveMarker("m1", -100L)
        assertEquals(0L, p.markers.first().positionMs)
        p = p.moveMarker("m1", 9000L)
        assertEquals(9000L, p.markers.first().positionMs)
    }

    // ------------------------------------------------------------------
    // Range selection
    // ------------------------------------------------------------------

    @Test
    fun `clipsInRange selects audio and video clips intersecting the range`() {
        val p = project()
        // Range 1500..2600 intersects b (1000-3000) and v1 (500-2500), not a/c
        val ids = p.clipsInRange(1500L, 2600L)
        assertTrue(ids.contains("b"))
        assertTrue(ids.contains("v1"))
        assertTrue(!ids.contains("a"))
        assertTrue(!ids.contains("c"))
    }

    @Test
    fun `clipsInRange boundaries are half-open`() {
        val p = project()
        // Range ending exactly at a clip start does not include it
        assertTrue(p.clipsInRange(0L, 1000L).contains("a"))
        assertTrue(!p.clipsInRange(0L, 1000L).contains("b"))
        // Range starting exactly at a clip end does not include it
        assertTrue(!p.clipsInRange(3000L, 4000L).contains("b"))
        assertTrue(p.clipsInRange(3000L, 4000L).contains("c"))
    }

    @Test
    fun `clipsInRange with empty range selects nothing`() {
        assertEquals(emptySet<String>(), project().clipsInRange(2000L, 2000L))
        assertEquals(emptySet<String>(), project().clipsInRange(3000L, 1000L))
    }

    // ------------------------------------------------------------------
    // Nudge
    // ------------------------------------------------------------------

    @Test
    fun `moveClipsBy shifts only the given clips`() {
        val p = project()
        // Moving c (3000..4000) right by 500 does not touch a or b
        val out = p.moveClipsBy(setOf("c"), 500L)
        val byId = out.tracks[0].clips.associateBy { it.id }
        assertEquals(0L, byId["a"]!!.offsetMs)
        assertEquals(1000L, byId["b"]!!.offsetMs) // untouched
        assertEquals(3500L, byId["c"]!!.offsetMs)
    }

    @Test
    fun `moveClipsBy clamps at the timeline origin`() {
        val out = project().moveClipsBy(setOf("a"), -5000L)
        assertEquals(0L, out.tracks[0].clips.first { it.id == "a" }.offsetMs)
    }

    @Test
    fun `moveClipsBy keeps the track non-overlapping`() {
        val p = project()
        // Move a (0..1000) right by 1500: it lands inside b (1000..3000), so the
        // overlap resolution pushes a after b; c is pushed in turn.
        val out = p.moveClipsBy(setOf("a"), 1500L)
        val clips = out.tracks[0].clips
        val byId = clips.associateBy { it.id }
        assertEquals(1000L, byId["b"]!!.offsetMs) // b keeps its slot (smaller offset)
        assertEquals(3000L, byId["a"]!!.offsetMs) // a pushed after b
        assertEquals(4000L, byId["c"]!!.offsetMs) // c pushed after a
        for (i in 1 until clips.size) {
            assert(clips[i - 1].timelineEndMs <= clips[i].offsetMs)
        }
    }

    @Test
    fun `moveClipsBy handles video clips too`() {
        val out = project().moveClipsBy(setOf("v1"), 1000L)
        assertEquals(1500L, out.videoTracks[0].clips.first { it.id == "v1" }.offsetMs)
    }

    @Test
    fun `moveClipsBy with empty ids or zero delta is a no-op`() {
        val p = project()
        assertEquals(p, p.moveClipsBy(emptySet(), 1000L))
        assertEquals(p, p.moveClipsBy(setOf("a"), 0L))
    }

    // ------------------------------------------------------------------
    // Quality presets
    // ------------------------------------------------------------------

    @Test
    fun `quality presets include the neutral 1x scale`() {
        assertTrue(Project.QUALITY_PRESETS.any { it.first == 1.0f })
        assertEquals(
            Project.QUALITY_PRESETS.size,
            Project.QUALITY_PRESETS.map { it.second }.toSet().size
        )
    }
}
