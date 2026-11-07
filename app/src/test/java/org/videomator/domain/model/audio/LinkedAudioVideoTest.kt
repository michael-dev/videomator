package org.videomator.domain.model.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.videomator.domain.model.video.VideoClip
import org.videomator.domain.model.video.VideoTrack

/**
 * Tests for the linked A/V pairs: a video clip and its audio layer (shadow
 * [TrackClip] with [TrackClip.linkedVideoClipId]) move and are edited as one,
 * while the audio half stays separately editable.
 */
class LinkedAudioVideoTest {

    private fun audioClip(
        id: String,
        offsetMs: Long,
        durationMs: Long,
        linkedVideoClipId: String? = null,
    ) = TrackClip(
        id = id,
        uri = "/test/$id.wav",
        name = id,
        offsetMs = offsetMs,
        durationMs = durationMs,
        endTrimMs = durationMs,
        linkedVideoClipId = linkedVideoClipId,
    )

    private fun videoClip(
        id: String,
        offsetMs: Long,
        durationMs: Long,
        hasAudio: Boolean = true,
    ) = VideoClip(
        id = id,
        uri = "/test/$id.mp4",
        name = id,
        offsetMs = offsetMs,
        durationMs = durationMs,
        endTrimMs = durationMs,
        hasAudio = hasAudio,
    )

    /** Project with 2 audio tracks, 1 base video track and one linked pair. */
    private fun projectWithPair(): Project {
        val video = videoClip("v1", offsetMs = 1000, durationMs = 5000)
        val shadow = audioClip("a1", offsetMs = 1000, durationMs = 5000, linkedVideoClipId = "v1")
        return Project(
            tracks = listOf(
                Track(1, clips = mutableListOf(shadow)),
                Track(2, clips = mutableListOf(audioClip("music", 0, 8000))),
            ),
            videoTracks = listOf(
                VideoTrack(1, clips = mutableListOf(video)),
            ),
        )
    }

    @Test
    fun `findAudioShadowOf and findLinkedVideoOf resolve both directions`() {
        val p = projectWithPair()
        val (track, shadow) = p.findAudioShadowOf("v1")!!
        assertEquals(1, track.id)
        assertEquals("a1", shadow.id)
        val (vTrack, vClip) = p.findLinkedVideoOf("a1")!!
        assertEquals(1, vTrack.id)
        assertEquals("v1", vClip.id)
        assertNull(p.findAudioShadowOf("missing"))
        assertNull(p.findLinkedVideoOf("music"))
    }

    @Test
    fun `expandIdsWithLinks adds the counterpart in both directions`() {
        val p = projectWithPair()
        assertEquals(setOf("v1", "a1"), p.expandIdsWithLinks(setOf("v1")))
        assertEquals(setOf("a1", "v1"), p.expandIdsWithLinks(setOf("a1")))
        // Unlinked clips are returned unchanged
        assertEquals(setOf("music"), p.expandIdsWithLinks(setOf("music")))
    }

    @Test
    fun `allAudibleClips uses the shadow instead of the video soundtrack`() {
        val p = projectWithPair()
        val audible = p.allAudibleClips
        // shadow + music, and NOT the video's implicit asAudioClip (same id "v1")
        assertEquals(2, audible.size)
        assertTrue(audible.none { it.id == "v1" })
        assertTrue(audible.any { it.id == "a1" })
    }

    @Test
    fun `allAudibleClips falls back to the video soundtrack without a shadow`() {
        val p = Project(
            tracks = listOf(Track(1)),
            videoTracks = listOf(VideoTrack(1, clips = mutableListOf(videoClip("v1", 0, 5000)))),
        )
        val audible = p.allAudibleClips
        assertEquals(1, audible.size)
        assertEquals("v1", audible.first().id)
    }

    @Test
    fun `moveClipsBy moves the linked counterpart too`() {
        val p = projectWithPair()
        // Nudge only the VIDEO clip: the audio shadow must follow
        val moved = p.moveClipsBy(setOf("v1"), 500)
        assertEquals(1500L, moved.findVideoClip("v1")!!.second.offsetMs)
        assertEquals(1500L, moved.findClip("a1")!!.second.offsetMs)
        // Nudge only the AUDIO shadow: the video must follow
        val movedBack = p.moveClipsBy(setOf("a1"), -1000)
        assertEquals(0L, movedBack.findVideoClip("v1")!!.second.offsetMs)
        assertEquals(0L, movedBack.findClip("a1")!!.second.offsetMs)
    }

    @Test
    fun `removeVideoTrack also removes the linked audio layers`() {
        val p = projectWithPair()
        val updated = p.removeVideoTrack(1)
        assertTrue(updated.videoTracks.isEmpty())
        // The shadow of the removed video clip is gone; plain audio stays
        assertNull(updated.findClip("a1"))
        assertNotNull(updated.findClip("music"))
    }

    @Test
    fun `paired tracks follow the lane position`() {
        val p = Project(
            tracks = listOf(Track(1), Track(2)),
            videoTracks = listOf(VideoTrack(1), VideoTrack(2, isOverlay = true)),
        )
        // Video lane 0 sits above audio lane 0, video lane 1 above audio lane 1
        assertEquals(1, p.pairedAudioTrackIdFor(1))
        assertEquals(2, p.pairedAudioTrackIdFor(2))
        assertEquals(1, p.pairedVideoTrackIdFor(1))
        assertEquals(2, p.pairedVideoTrackIdFor(2))
        assertNull(p.pairedAudioTrackIdFor(99))
    }

    @Test
    fun `moveVideoClipLinked across video tracks drags the audio shadow to the paired audio track`() {
        val p = Project(
            tracks = listOf(
                Track(1, clips = mutableListOf(audioClip("a1", 1000, 5000, linkedVideoClipId = "v1"))),
                Track(2),
            ),
            videoTracks = listOf(
                VideoTrack(1, clips = mutableListOf(videoClip("v1", 1000, 5000))),
                VideoTrack(2, isOverlay = true),
            ),
        )
        val moved = p.moveVideoClipLinked(1, 2, "v1", 3000)
        val (vTrack, vClip) = moved.findVideoClip("v1")!!
        assertEquals(2, vTrack.id)
        assertEquals(3000L, vClip.offsetMs)
        val (aTrack, shadow) = moved.findAudioShadowOf("v1")!!
        assertEquals(2, aTrack.id) // paired with video track 2
        assertEquals(3000L, shadow.offsetMs)
    }

    @Test
    fun `moveAudioClipLinked across audio tracks drags the video to the paired video track`() {
        val p = Project(
            tracks = listOf(
                Track(1, clips = mutableListOf(audioClip("a1", 1000, 5000, linkedVideoClipId = "v1"))),
                Track(2),
            ),
            videoTracks = listOf(
                VideoTrack(1, clips = mutableListOf(videoClip("v1", 1000, 5000))),
                VideoTrack(2, isOverlay = true),
            ),
        )
        val moved = p.moveAudioClipLinked(1, 2, "a1", 4000)
        val (aTrack, aClip) = moved.findClip("a1")!!
        assertEquals(2, aTrack.id)
        assertEquals(4000L, aClip.offsetMs)
        val (vTrack, vClip) = moved.findVideoClip("v1")!!
        assertEquals(2, vTrack.id)
        assertEquals(4000L, vClip.offsetMs)
    }

    @Test
    fun `moveVideoClipLinked within the same track keeps shadow offset in sync`() {
        val p = projectWithPair()
        val moved = p.moveVideoClipLinked(1, 1, "v1", 2500)
        assertEquals(2500L, moved.findVideoClip("v1")!!.second.offsetMs)
        assertEquals(2500L, moved.findClip("a1")!!.second.offsetMs)
        // still on their original tracks
        assertEquals(1, moved.findVideoClip("v1")!!.first.id)
        assertEquals(1, moved.findClip("a1")!!.first.id)
    }

    @Test
    fun `moveVideoClipLinked to the left keeps the shadow in sync`() {
        // Simulate the user dragging the video clip LEFT (from 2000 toward 0)
        val p = projectWithPair().let { base ->
            base.moveVideoClipLinked(1, 1, "v1", 2000) // first drag it right to 2000
        }
        assertEquals(2000L, p.findVideoClip("v1")!!.second.offsetMs)
        val moved = p.moveVideoClipLinked(1, 1, "v1", 300)
        assertEquals(300L, moved.findVideoClip("v1")!!.second.offsetMs)
        assertEquals(300L, moved.findClip("a1")!!.second.offsetMs)
        // all the way to the origin
        val toOrigin = p.moveVideoClipLinked(1, 1, "v1", 0)
        assertEquals(0L, toOrigin.findVideoClip("v1")!!.second.offsetMs)
        assertEquals(0L, toOrigin.findClip("a1")!!.second.offsetMs)
    }

    @Test
    fun `moveVideoClipLinked works when the video has no audio shadow`() {
        val p = Project(
            tracks = listOf(Track(1)),
            videoTracks = listOf(
                VideoTrack(1, clips = mutableListOf(videoClip("v1", 0, 5000, hasAudio = false))),
                VideoTrack(2, isOverlay = true),
            ),
        )
        val moved = p.moveVideoClipLinked(1, 2, "v1", 1000)
        assertEquals(2, moved.findVideoClip("v1")!!.first.id)
        assertEquals(1000L, moved.findVideoClip("v1")!!.second.offsetMs)
        assertTrue(moved.tracks.all { it.clips.isEmpty() })
    }

    @Test
    fun `insertClipAt keeps the inserted clip offset and pushes overlapping clips right`() {
        // music spans [0..8000); the shadow is inserted at 5000 (the video's
        // offset): the shadow must stay at 5000 and music moves to 10000
        val track = Track(
            1,
            clips = mutableListOf(audioClip("music", 0, 8000)),
        )
        val shadow = audioClip("a1", 5000, 5000, linkedVideoClipId = "v1")
        val resolved = track.insertClipAt(shadow)
        val s = resolved.clips.first { it.id == "a1" }
        val m = resolved.clips.first { it.id == "music" }
        assertEquals(5000L, s.offsetMs)
        assertEquals(10000L, m.offsetMs)
    }

    @Test
    fun `userClipCount excludes linked audio shadows, layerCount counts all lanes`() {
        val p = projectWithPair() // 1 video + its shadow + 1 plain audio clip
        assertEquals(2, p.userClipCount) // the video and the music, not the shadow
        assertEquals(3, p.layerCount)    // 2 audio lanes + 1 video lane
        assertEquals(3, p.totalClips)    // raw count includes the shadow
    }

    @Test
    fun `linkedVideoClipIds lists only videos with a shadow`() {
        val p = projectWithPair().let { base ->
            base.updateVideoTrack(1) { t ->
                t.copy(clips = (t.clips + videoClip("v2", 6000, 2000, hasAudio = true)).toMutableList())
            }
        }
        assertEquals(setOf("v1"), p.linkedVideoClipIds)
    }
}
