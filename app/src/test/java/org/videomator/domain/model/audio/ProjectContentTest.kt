package org.videomator.domain.model.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.videomator.domain.model.video.VideoClip
import org.videomator.domain.model.video.VideoTrack

/**
 * Tests for the unified project model: a project holds audio tracks and
 * video tracks together; there is no "audio project" vs "video project"
 * distinction — content flags are derived from the clips.
 */
class ProjectContentTest {

    private fun videoClip(id: String, offsetMs: Long, durationMs: Long, hasAudio: Boolean = true) =
        VideoClip(
            id = id,
            uri = "/test/$id.mp4",
            name = id,
            offsetMs = offsetMs,
            durationMs = durationMs,
            endTrimMs = durationMs,
            hasAudio = hasAudio,
        )

    private fun audioClip(id: String, durationMs: Long = 10_000L) = TrackClip(
        id = id,
        uri = "/test/$id.wav",
        name = id,
        durationMs = durationMs,
        endTrimMs = durationMs,
    )

    @Test
    fun `new project is unified with audio tracks and no video tracks`() {
        val p = ProjectFactory.createUnifiedProject(name = "Mix")
        assertTrue(p.tracks.isNotEmpty())
        assertTrue(p.videoTracks.isEmpty())
        assertFalse(p.hasVideoClips)
        assertFalse(p.hasAudioClips)
        assertFalse(p.hasAudioContent)
    }

    @Test
    fun `first video import creates the base track, later ones are overlays`() {
        var p = ProjectFactory.createUnifiedProject(name = "Mix")
        p = p.addVideoTrack(VideoTrack(1, "Video 1"))
        p = p.addVideoTrack(VideoTrack(2, "Video 2"))
        assertEquals(2, p.videoTracks.size)
        assertFalse(p.videoTracks[0].isOverlay)
        assertTrue(p.videoTracks[1].isOverlay)
        assertEquals(1, p.overlayVideoTracks.size)
    }

    @Test
    fun `content flags derive from the clips`() {
        var p = ProjectFactory.createUnifiedProject(name = "Mix")
            .updateTrack(1) { t -> t.copy(clips = mutableListOf(audioClip("a1"))) }
        assertTrue(p.hasAudioClips)
        assertFalse(p.hasVideoClips)
        assertTrue(p.hasAudioContent)

        p = p.addVideoTrack(VideoTrack(1, "Video 1"))
        p = p.updateVideoTrack(1) { t ->
            t.copy(clips = mutableListOf(videoClip("v1", 0L, 5_000L)))
        }
        assertTrue(p.hasAudioClips)
        assertTrue(p.hasVideoClips)
        assertTrue(p.hasAudioContent)
    }

    @Test
    fun `video clip without audio does not count as audio content by itself`() {
        val p = ProjectFactory.createUnifiedProject(name = "Mix").let { project ->
            val withTrack = project.addVideoTrack(VideoTrack(1, "Video 1"))
            withTrack.updateVideoTrack(1) { t ->
                t.copy(clips = mutableListOf(videoClip("v1", 0L, 5_000L, hasAudio = false)))
            }
        }
        assertTrue(p.hasVideoClips)
        assertFalse(p.hasAudioContent)
    }

    @Test
    fun `total duration spans audio and video tracks`() {
        val p = ProjectFactory.createUnifiedProject(name = "Mix").let { project ->
            val withVideo = project
                .updateTrack(1) { t ->
                    t.copy(clips = mutableListOf(audioClip("a1", 10_000L)))
                }
                .addVideoTrack(VideoTrack(1, "Video 1"))
            withVideo.updateVideoTrack(1) { t ->
                t.copy(clips = mutableListOf(videoClip("v1", 0L, 30_000L)))
            }
        }
        assertEquals(30_000L, p.totalDurationMs)
        assertEquals(2, p.totalClips)
        assertTrue(p.hasClips)
        assertEquals(1, p.allVideoClips.size)
        assertEquals(1, p.allClips.size)
    }

    @Test
    fun `base track cannot be removed while overlays exist`() {
        var p = ProjectFactory.createUnifiedProject(name = "Mix")
            .addVideoTrack(VideoTrack(1, "Video 1"))
            .addVideoTrack(VideoTrack(2, "Video 2"))
        val before = p.videoTracks.size
        p = p.removeVideoTrack(1) // base track: refused
        assertEquals(before, p.videoTracks.size)
        p = p.removeVideoTrack(2) // overlay: allowed
        assertEquals(1, p.videoTracks.size)
        assertFalse(p.videoTracks[0].isOverlay)
    }

    @Test
    fun `project info derives content flags`() {
        val p = ProjectFactory.createUnifiedProject(name = "Mix").let { project ->
            val withVideo = project.addVideoTrack(VideoTrack(1, "Video 1"))
            withVideo
                .updateTrack(1) { t -> t.copy(clips = mutableListOf(audioClip("a1"))) }
                .updateVideoTrack(1) { t ->
                    t.copy(clips = mutableListOf(videoClip("v1", 0L, 5_000L)))
                }
        }
        val info = ProjectInfo.fromProject(p)
        assertTrue(info.hasVideo)
        assertTrue(info.hasAudio)
        // audio + video tracks are both counted
        assertEquals(p.tracks.size + p.videoTracks.size, info.trackCount)
    }

    @Test
    fun `image clip is a video clip but never audible content`() {
        val imageClip = videoClip("img1", 0L, 5_000L, hasAudio = false).copy(isImage = true)
        assertTrue(imageClip.isImage)
        // default stays a plain video clip (old saved projects deserialize as video)
        assertFalse(videoClip("v1", 0L, 5_000L).isImage)

        val p = ProjectFactory.createUnifiedProject(name = "Mix").let { project ->
            val withBase = project.addVideoTrack(VideoTrack(1, "Video 1"))
            val withOverlay = withBase.addVideoTrack(VideoTrack(2, "Video 2"))
            withOverlay
                .updateVideoTrack(1) { t ->
                    t.copy(clips = mutableListOf(videoClip("v1", 0L, 8_000L, hasAudio = false)))
                }
                .updateVideoTrack(2) { t -> t.copy(clips = mutableListOf(imageClip)) }
        }
        assertEquals(1, p.overlayVideoTracks.size)
        assertTrue(p.hasVideoClips)
        // the image clip carries no audio and must not enter the audible set
        assertFalse(p.hasAudioContent)
        assertTrue(p.allAudibleClips.none { it.id == "img1" })
    }
}
