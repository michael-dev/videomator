package org.videomator.domain.model.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.videomator.domain.model.audio.Project
import org.videomator.domain.model.audio.TrackClip

/** Timing rules of clip transitions (see [VideoTransition]). */
class VideoTransitionTest {

    private fun clip(
        id: String,
        offsetMs: Long,
        lengthMs: Long,
        durationMs: Long = lengthMs,
        startTrimMs: Long = 0L,
        transition: VideoTransition? = null,
    ) = VideoClip(
        id = id,
        uri = "/test/$id.mp4",
        name = id,
        offsetMs = offsetMs,
        durationMs = durationMs,
        startTrimMs = startTrimMs,
        endTrimMs = startTrimMs + lengthMs,
        transitionOut = transition,
    )

    private fun track(vararg clips: VideoClip) = VideoTrack(1, clips = clips.toMutableList())

    @Test
    fun `transition is centred on the cut and keeps the timeline`() {
        val a = clip("a", 0, 5000, transition = VideoTransition(TransitionType.CROSSFADE, 1000))
        val b = clip("b", 5000, 5000)
        val t = track(a, b)
        val r = VideoTransitions.resolve(t).single()
        assertEquals(5000L, r.cutMs)
        assertEquals(500L, r.halfMs)
        assertEquals(4500L, r.startMs)
        assertEquals(5500L, r.endMs)
        assertEquals(10_000L, t.totalDurationMs)
        assertTrue(r.contains(4500))
        assertFalse(r.contains(5500))
        assertFalse(r.contains(4499))
    }

    @Test
    fun `window is limited to half of the shorter clip`() {
        val a = clip("a", 0, 600, transition = VideoTransition(TransitionType.DIP_TO_BLACK, 2000))
        val b = clip("b", 600, 5000)
        val r = VideoTransitions.resolve(track(a, b)).single()
        assertEquals(300L, r.halfMs)
    }

    @Test
    fun `no transition across a gap or at the last clip`() {
        val a = clip("a", 0, 5000, transition = VideoTransition())
        val b = clip("b", 6000, 5000, transition = VideoTransition())
        val t = track(a, b)
        assertTrue(VideoTransitions.resolve(t).isEmpty())
        assertNull(VideoTransitions.nextAdjacent(t, "a"))
        assertFalse(VideoTransitions.canHaveTransition(t, "b"))
    }

    @Test
    fun `overlay tracks never get transitions`() {
        val a = clip("a", 0, 5000, transition = VideoTransition())
        val b = clip("b", 5000, 5000)
        val t = VideoTrack(2, clips = mutableListOf(a, b), isOverlay = true)
        assertTrue(VideoTransitions.resolve(t).isEmpty())
        assertFalse(VideoTransitions.canHaveTransition(t, "a"))
    }

    @Test
    fun `progress and dip gain`() {
        val r = ResolvedTransition(
            clip("a", 0, 5000), clip("b", 5000, 5000), TransitionType.DIP_TO_BLACK, 5000, 500,
        )
        assertEquals(0f, r.progressAt(4500), 1e-4f)
        assertEquals(0.5f, r.progressAt(5000), 1e-4f)
        assertEquals(1f, r.progressAt(5500), 1e-4f)
        assertEquals(1f, r.dipGainAt(4500), 1e-4f)
        assertEquals(0f, r.dipGainAt(5000), 1e-4f)
        assertEquals(0.5f, r.dipGainAt(5250), 1e-4f)
    }

    @Test
    fun `source time reads into handles and clamps to the source`() {
        val b = clip("b", 5000, 3000, durationMs = 10_000, startTrimMs = 2000)
        assertEquals(1500L, VideoTransitions.sourceTimeMs(b, 4500))
        val noHandle = clip("c", 5000, 3000, durationMs = 3000)
        assertEquals(0L, VideoTransitions.sourceTimeMs(noHandle, 4500))
        assertEquals(2999L, VideoTransitions.sourceTimeMs(noHandle, 9000))
    }

    @Test
    fun `crossfade audio overlaps using handles`() {
        val a = clip("a", 0, 5000, durationMs = 8000, transition = VideoTransition(TransitionType.CROSSFADE, 1000))
        val b = clip("b", 5000, 5000, durationMs = 8000, startTrimMs = 2000)
        val p = Project(videoTracks = listOf(track(a, b)))
        val plan = VideoTransitions.audioPlan(p)

        val aAudio = VideoTransitions.adjustAudio(a.asAudioClip(), "a", plan)
        assertEquals(0L, aAudio.offsetMs)
        assertEquals(5500L, aAudio.timelineEndMs)
        assertEquals(1000L, aAudio.fadeOutMs)

        val bAudio = VideoTransitions.adjustAudio(b.asAudioClip(), "b", plan)
        assertEquals(4500L, bAudio.offsetMs)
        assertEquals(1500L, bAudio.startTrimMs)
        assertEquals(10_000L, bAudio.timelineEndMs)
        assertEquals(1000L, bAudio.fadeInMs)
    }

    @Test
    fun `crossfade audio without handles fades at the cut`() {
        val a = clip("a", 0, 5000, transition = VideoTransition(TransitionType.CROSSFADE, 1000))
        val b = clip("b", 5000, 5000)
        val plan = VideoTransitions.audioPlan(Project(videoTracks = listOf(track(a, b))))
        val aAudio = VideoTransitions.adjustAudio(a.asAudioClip(), "a", plan)
        assertEquals(5000L, aAudio.timelineEndMs)
        assertEquals(500L, aAudio.fadeOutMs)
        val bAudio = VideoTransitions.adjustAudio(b.asAudioClip(), "b", plan)
        assertEquals(5000L, bAudio.offsetMs)
        assertEquals(500L, bAudio.fadeInMs)
    }

    @Test
    fun `dip to black keeps clip bounds and keeps longer own fades`() {
        val a = clip("a", 0, 5000, durationMs = 8000, transition = VideoTransition(TransitionType.DIP_TO_BLACK, 2000))
        val b = clip("b", 5000, 5000, durationMs = 8000, startTrimMs = 2000)
        val plan = VideoTransitions.audioPlan(Project(videoTracks = listOf(track(a, b))))
        val shadow = TrackClip(
            id = "s", uri = "/test/b.mp4", name = "s", offsetMs = 5000, durationMs = 8000,
            startTrimMs = 2000, endTrimMs = 7000, fadeInMs = 3000, linkedVideoClipId = "b",
        )
        val adjusted = VideoTransitions.adjustAudio(shadow, shadow.linkedVideoClipId, plan)
        assertEquals(5000L, adjusted.offsetMs)
        assertEquals(3000L, adjusted.fadeInMs)
        val aAudio = VideoTransitions.adjustAudio(a.asAudioClip(), "a", plan)
        assertEquals(5000L, aAudio.timelineEndMs)
        assertEquals(1000L, aAudio.fadeOutMs)
    }

    @Test
    fun `inner transition blocks lossless merge`() {
        val a = clip("a", 0, 5000, durationMs = 10_000, transition = VideoTransition())
        val b = clip("b", 5000, 5000, durationMs = 10_000, startTrimMs = 5000).copy(uri = a.uri)
        assertNull(VideoClip.losslessMergeOrNull(listOf(a, b)))
        assertTrue(VideoClip.losslessMergeOrNull(listOf(a.copy(transitionOut = null), b)) != null)
    }
}
