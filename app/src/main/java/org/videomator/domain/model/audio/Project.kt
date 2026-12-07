package org.videomator.domain.model.audio

import org.videomator.domain.model.state.TimelineMarker
import org.videomator.domain.model.video.AspectRatio
import org.videomator.domain.model.video.VideoClip
import org.videomator.domain.model.video.VideoResolution
import org.videomator.domain.model.video.VideoTrack
import java.io.Serializable
import java.util.Date
import java.util.UUID

/**
 * Represents a Videomator project.
 *
 * A project contains all the data needed to save and restore an editing session,
 * including tracks, timeline state, and project metadata. A project is
 * **unified**: it holds audio tracks ([tracks], also used as music/voiceover
 * layers) and video tracks ([videoTracks]); the user loads audio or video
 * clips freely — there is no "audio project" vs "video project" choice.
 *
 * @property id Unique identifier for the project
 * @property name Project name
 * @property tracks Audio tracks (also used as sound layers under the video)
 * @property videoTracks Video tracks (base track first, then overlays)
 * @property resolution Output resolution for video projects (null = source)
 * @property aspectRatio Picture format of the export (null = automatic, like the first clip)
 * @property frameRate Output frame rate for video projects
 * @property sampleRate Audio sample rate in Hz
 * @property bitDepth Audio bit depth in bits
 * @property channels Number of audio channels
 * @property tempo Project tempo in BPM (drives the metronome)
 * @property timeSignature Time signature as string (e.g., "4/4")
 * @property createdAt Creation timestamp
 * @property modifiedAt Last modification timestamp
 * @property filePath Path to the project file (if saved)
 * @property thumbnailPath Path to project thumbnail (if available)
 * @property markers Timeline markers (flags on the ruler), persisted
 * @property exportQualityScale Bitrate scale for exports (1.0 = standard,
 *   see [QUALITY_PRESETS]); 0 = auto
 * @property metadata Additional project metadata
 */
data class Project(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "Untitled Project",
    val tracks: List<Track> = listOf(
        Track(1, "Layer 1"),
        Track(2, "Layer 2"),
    ),
    val videoTracks: List<VideoTrack> = emptyList(),
    var resolution: VideoResolution? = null,
    var aspectRatio: AspectRatio? = null,
    var frameRate: Int = DEFAULT_FRAME_RATE,
    val sampleRate: Int = 44100,
    val bitDepth: Int = 16,
    val channels: Int = 2,
    var tempo: Float = 120.0f,
    var timeSignature: String = "4/4",
    val createdAt: Date = Date(),
    var modifiedAt: Date = Date(),
    var filePath: String? = null,
    var thumbnailPath: String? = null,
    val markers: List<TimelineMarker> = emptyList(),
    var exportQualityScale: Float = 1.0f,
    val metadata: MutableMap<String, String> = mutableMapOf(),
) : Serializable {

    companion object {
        /** Default output frame rate for video projects. */
        const val DEFAULT_FRAME_RATE = 30

        /** Export quality presets as (bitrate scale, label). */
        val QUALITY_PRESETS: List<Pair<Float, String>> = listOf(
            0.5f to "Low",
            0.75f to "Medium",
            1.0f to "Standard",
            1.5f to "High",
        )
    }

    /**
     * Calculates the total duration of the project (audio and video tracks).
     */
    val totalDurationMs: Long
        get() = maxOf(
            tracks.maxOfOrNull { it.totalDurationMs } ?: 0L,
            videoTracks.maxOfOrNull { it.totalDurationMs } ?: 0L,
        )
    /**
     * Gets the total number of clips across all tracks (audio and video).
     */
    val totalClips: Int
        get() = tracks.sumOf { it.clips.size } + videoTracks.sumOf { it.clips.size }

    /**
     * Number of clips as perceived by the user: video clips plus audio clips
     * that are NOT the linked audio layer of a video (the shadow of a linked
     * A/V pair is not a separate clip for the user).
     */
    val userClipCount: Int
        get() = allVideoClips.size + allClips.count { it.linkedVideoClipId == null }

    /** Number of layers (lanes) in the timeline: audio tracks + video tracks. */
    val layerCount: Int
        get() = tracks.size + videoTracks.size
    
    /**
     * Checks if the project has any clips.
     */
    val hasClips: Boolean
        get() = totalClips > 0
    
    /**
     * Checks if the project has been modified since creation.
     */
    val isModified: Boolean
        get() = createdAt != modifiedAt
    
    /** True when the project contains at least one video clip. */
    val hasVideoClips: Boolean
        get() = allVideoClips.isNotEmpty()

    /** True when the project contains at least one audio clip. */
    val hasAudioClips: Boolean
        get() = allClips.isNotEmpty()

    /**
     * True when the project has any audible content (audio clips or video
     * clips with a soundtrack): used to decide the export formats offered.
     */
    val hasAudioContent: Boolean
        get() = allClips.isNotEmpty() || allVideoClips.any { it.hasAudio }

    /**
     * Gets all clips across all audio tracks.
     */
    val allClips: List<TrackClip>
        get() = tracks.flatMap { it.clips }
    
    /**
     * Gets all video clips across all video tracks.
     */
    val allVideoClips: List<VideoClip>
        get() = videoTracks.flatMap { it.clips }
    
    /**
     * Gets all selected clips across all tracks.
     */
    val selectedClips: List<TrackClip>
        get() = tracks.flatMap { it.selectedClips }
    
    /**
     * Gets all selected video clips across all video tracks.
     */
    val selectedVideoClips: List<VideoClip>
        get() = videoTracks.flatMap { it.clips.filter { c -> c.isSelected } }

    /** The base (primary) video track, or null when the project has none. */
    val baseVideoTrack: VideoTrack?
        get() = videoTracks.firstOrNull { !it.isOverlay }

    /** The overlay video tracks (picture-in-picture layers). */
    val overlayVideoTracks: List<VideoTrack>
        get() = videoTracks.filter { it.isOverlay }
    
    /**
     * Adds a new audio track to the project.
     */
    fun addTrack(track: Track = Track(tracks.size + 1)): Project {
        val newTracks = tracks.toMutableList().apply { add(track) }
        return this.copy(tracks = newTracks, modifiedAt = Date())
    }

    /**
     * Adds a new video track to the project. The first video track is the
     * base track, any further one is an overlay (PiP) track.
     */
    fun addVideoTrack(track: VideoTrack = VideoTrack(videoTracks.size + 1)): Project {
        val withFlags = track.copy(isOverlay = videoTracks.isNotEmpty())
        val newTracks = videoTracks.toMutableList().apply { add(withFlags) }
        return this.copy(videoTracks = newTracks, modifiedAt = Date())
    }
    
    /**
     * Removes an audio track by ID.
     */
    fun removeTrack(trackId: Int): Project {
        val newTracks = tracks.toMutableList().apply { removeIf { it.id == trackId } }
        // Renumber remaining tracks
        val renumberedTracks = newTracks.mapIndexed { index, track ->
            track.copy(id = index + 1)
        }
        return this.copy(tracks = renumberedTracks, modifiedAt = Date())
    }

    /**
     * Removes a video track by ID. The base track cannot be removed while
     * overlay tracks exist (the project always keeps one base track).
     */
    fun removeVideoTrack(trackId: Int): Project {
        val target = videoTracks.find { it.id == trackId } ?: return this
        if (!target.isOverlay && videoTracks.any { it.isOverlay }) return this
        val removedClipIds = target.clips.map { it.id }.toSet()
        val newTracks = videoTracks.toMutableList().apply { removeIf { it.id == trackId } }
        // Renumber remaining tracks, keeping the base track first
        val renumbered = newTracks.mapIndexed { index, track ->
            track.copy(id = index + 1, isOverlay = index > 0)
        }
        // The audio layers linked to the removed video clips go away with them
        val newAudioTracks = tracks.map { track ->
            track.copy(
                clips = track.clips
                    .filterNot { it.linkedVideoClipId in removedClipIds }
                    .toMutableList(),
            )
        }
        return this.copy(videoTracks = renumbered, tracks = newAudioTracks, modifiedAt = Date())
    }
    
    /**
     * Updates an audio track.
     */
    fun updateTrack(trackId: Int, update: (Track) -> Track): Project {
        val newTracks = tracks.map {
            if (it.id == trackId) update(it) else it
        }
        return this.copy(tracks = newTracks, modifiedAt = Date())
    }

    /**
     * Updates a video track.
     */
    fun updateVideoTrack(trackId: Int, update: (VideoTrack) -> VideoTrack): Project {
        val newTracks = videoTracks.map {
            if (it.id == trackId) update(it) else it
        }
        return this.copy(videoTracks = newTracks, modifiedAt = Date())
    }
    
    /**
     * Finds an audio track by ID.
     */
    fun findTrack(trackId: Int): Track? {
        return tracks.find { it.id == trackId }
    }

    /**
     * Finds a video track by ID.
     */
    fun findVideoTrack(trackId: Int): VideoTrack? {
        return videoTracks.find { it.id == trackId }
    }
    
    /**
     * Finds an audio clip by ID across all tracks.
     */
    fun findClip(clipId: String): Pair<Track, TrackClip>? {
        return tracks.firstNotNullOfOrNull { track ->
            track.clips.find { it.id == clipId }?.let { track to it }
        }
    }

    /**
     * Finds a video clip by ID across all video tracks.
     */
    fun findVideoClip(clipId: String): Pair<VideoTrack, VideoClip>? {
        return videoTracks.firstNotNullOfOrNull { track ->
            track.clips.find { it.id == clipId }?.let { track to it }
        }
    }

    // ====================================================================
    // Linked A/V pairs (video clip + its audio layer, Vegas-style)
    // ====================================================================

    /** Ids of the video clips that have a linked audio layer (shadow clip). */
    val linkedVideoClipIds: Set<String>
        get() = allClips.mapNotNullTo(mutableSetOf()) { it.linkedVideoClipId }

    /**
     * All clips that carry audible sound, as [TrackClip]: the audio clips plus
     * the soundtrack of every video clip that has NO linked audio layer. When a
     * video clip has a shadow clip, the shadow is mixed instead, so the video
     * soundtrack is never double-counted in playback or export.
     */
    val allAudibleClips: List<TrackClip>
        get() {
            val shadowed = linkedVideoClipIds
            return allClips + allVideoClips
                .filter { it.id !in shadowed && !it.isImage }
                .map { it.asAudioClip() }
        }

    /** Finds the audio layer (shadow) linked to the given video clip. */
    fun findAudioShadowOf(videoClipId: String): Pair<Track, TrackClip>? {
        return tracks.firstNotNullOfOrNull { track ->
            track.clips.find { it.linkedVideoClipId == videoClipId }?.let { track to it }
        }
    }

    /** Finds the video clip linked to the given audio clip (null when not linked). */
    fun findLinkedVideoOf(audioClipId: String): Pair<VideoTrack, VideoClip>? {
        val videoClipId = findClip(audioClipId)?.second?.linkedVideoClipId ?: return null
        return findVideoClip(videoClipId)
    }

    /**
     * Expands [ids] with the linked counterparts: selecting, moving, deleting,
     * duplicating or splitting one half of a linked pair always involves the
     * other half too.
     */
    fun expandIdsWithLinks(ids: Set<String>): Set<String> {
        if (ids.isEmpty()) return ids
        val out = ids.toMutableSet()
        for (clip in allClips) {
            if (ids.contains(clip.id)) clip.linkedVideoClipId?.let { out.add(it) }
        }
        for (videoClip in allVideoClips) {
            if (ids.contains(videoClip.id)) {
                allClips.firstOrNull { it.linkedVideoClipId == videoClip.id }?.let { out.add(it.id) }
            }
        }
        return out
    }

    /**
     * Audio track paired with the given video track by lane position (video
     * lane i sits directly above audio lane i). Used to keep a linked A/V pair
     * on adjacent layers when the pair is dragged across layers.
     */
    fun pairedAudioTrackIdFor(videoTrackId: Int): Int? {
        val idx = videoTracks.indexOfFirst { it.id == videoTrackId }
        if (idx < 0) return null
        return tracks.getOrNull(idx)?.id
    }

    /** Video track paired with the given audio track by lane position. */
    fun pairedVideoTrackIdFor(audioTrackId: Int): Int? {
        val idx = tracks.indexOfFirst { it.id == audioTrackId }
        if (idx < 0) return null
        return videoTracks.getOrNull(idx)?.id
    }
    
    /**
     * Updates project metadata.
     */
    fun updateMetadata(key: String, value: String): Project {
        metadata[key] = value
        return this.copy(modifiedAt = Date())
    }
    
    /**
     * Updates project audio settings.
     */
    fun updateAudioSettings(
        sampleRate: Int? = null,
        bitDepth: Int? = null,
        channels: Int? = null,
    ): Project {
        return this.copy(
            sampleRate = sampleRate ?: this.sampleRate,
            bitDepth = bitDepth ?: this.bitDepth,
            channels = channels ?: this.channels,
            modifiedAt = Date(),
        )
    }
    
    /**
     * Marks the project as modified.
     */
    fun markAsModified(): Project {
        return this.copy(modifiedAt = Date())
    }

    // ====================================================================
    // Markers
    // ====================================================================

    /** Adds a marker (returns a new project). */
    fun addMarker(marker: TimelineMarker): Project =
        copy(markers = (markers + marker).sortedBy { it.positionMs }, modifiedAt = Date())

    /** Removes a marker by id. */
    fun removeMarker(markerId: String): Project =
        copy(markers = markers.filterNot { it.id == markerId }, modifiedAt = Date())

    /** Moves a marker to a new timeline position. */
    fun moveMarker(markerId: String, positionMs: Long): Project =
        copy(
            markers = markers
                .map { if (it.id == markerId) it.copy(positionMs = positionMs.coerceAtLeast(0L)) else it }
                .sortedBy { it.positionMs },
            modifiedAt = Date(),
        )

    // ====================================================================
    // Range selection / nudging (pure, unit-testable helpers)
    // ====================================================================

    /**
     * Ids of all clips (audio and video) that intersect the timeline range
     * [startMs, endMs).
     */
    fun clipsInRange(startMs: Long, endMs: Long): Set<String> {
        if (endMs <= startMs) return emptySet()
        return allClips
            .filter { it.timelineStartMs < endMs && it.timelineEndMs > startMs }
            .map { it.id }
            .toSet() + allVideoClips
            .filter { it.timelineStartMs < endMs && it.timelineEndMs > startMs }
            .map { it.id }
            .toSet()
    }

    /**
     * Moves every clip whose id is in [clipIds] by [deltaMs] on the timeline
     * (clamped at 0), resolving overlaps inside each affected track.
     * Audio and video clips are handled in one pass.
     */
    fun moveClipsBy(clipIds: Set<String>, deltaMs: Long): Project {
        if (clipIds.isEmpty() || deltaMs == 0L) return this
        // Linked A/V pairs move together: expand with the counterparts
        val ids = expandIdsWithLinks(clipIds)
        var updated = this
        for (track in tracks) {
            if (track.clips.none { ids.contains(it.id) }) continue
            updated = updated.updateTrack(track.id) { t ->
                t.copy(
                    clips = t.clips.map { c ->
                        if (ids.contains(c.id)) {
                            c.copy(offsetMs = (c.offsetMs + deltaMs).coerceAtLeast(0L))
                        } else {
                            c
                        }
                    }.toMutableList()
                ).withoutOverlaps()
            }
        }
        for (track in videoTracks) {
            if (track.clips.none { ids.contains(it.id) }) continue
            updated = updated.updateVideoTrack(track.id) { t ->
                t.copy(
                    clips = t.clips.map { c ->
                        if (ids.contains(c.id)) {
                            c.copy(offsetMs = (c.offsetMs + deltaMs).coerceAtLeast(0L))
                        } else {
                            c
                        }
                    }.toMutableList()
                ).withoutOverlaps()
            }
        }
        return updated
    }
    
    /**
     * Moves a video clip on the timeline or across video tracks (drag &
     * drop between layers). The linked audio layer (when present) moves in
     * symbiosis: on a cross-track drag it lands on the audio track paired
     * with the target video track; in both cases it keeps the video clip's
     * actual (post-overlap-resolution) offset, pushing overlapping clips
     * right so the pair never desyncs.
     */
    fun moveVideoClipLinked(
        fromTrackId: Int,
        toTrackId: Int,
        clipId: String,
        newOffsetMs: Long,
    ): Project {
        val fromTrack = findVideoTrack(fromTrackId) ?: return this
        val clip = fromTrack.clips.find { it.id == clipId } ?: return this
        if (findVideoTrack(toTrackId) == null) return this

        var updated = updateVideoTrack(fromTrackId) { t ->
            t.copy(clips = t.clips.filterNot { it.id == clipId }.toMutableList())
        }
        updated = updated.updateVideoTrack(toTrackId) { t ->
            t.copy(clips = (t.clips + clip.copy(offsetMs = newOffsetMs.coerceAtLeast(0))).toMutableList())
        }.updateVideoTrack(toTrackId) { it.withoutOverlaps() }

        val actualOffset = updated.findVideoClip(clipId)?.second?.offsetMs
            ?: newOffsetMs.coerceAtLeast(0)
        val shadow = findAudioShadowOf(clipId) ?: return updated
        val (shadowTrack, shadowClip) = shadow
        val targetAudioTrackId = if (fromTrackId == toTrackId) {
            shadowTrack.id
        } else {
            pairedAudioTrackIdFor(toTrackId) ?: shadowTrack.id
        }
        var u2 = updated.updateTrack(shadowTrack.id) { t ->
            t.copy(clips = t.clips.filterNot { it.id == shadowClip.id }.toMutableList())
        }
        return u2.updateTrack(targetAudioTrackId) { t ->
            t.insertClipAt(shadowClip.copy(offsetMs = actualOffset))
        }
    }

    /**
     * Moves an audio clip on the timeline or across audio tracks (drag &
     * drop between layers). The linked video clip (when the audio clip is
     * the shadow of a video) moves in symbiosis: on a cross-track drag it
     * lands on the video track paired with the target audio track, at the
     * audio clip's actual (post-overlap-resolution) offset.
     */
    fun moveAudioClipLinked(
        fromTrackId: Int,
        toTrackId: Int,
        clipId: String,
        newOffsetMs: Long,
    ): Project {
        val fromTrack = findTrack(fromTrackId) ?: return this
        val clip = fromTrack.clips.find { it.id == clipId } ?: return this
        if (findTrack(toTrackId) == null) return this

        var updated = updateTrack(fromTrackId) { t ->
            t.copy(clips = t.clips.filterNot { it.id == clipId }.toMutableList())
        }
        updated = updated.updateTrack(toTrackId) { t ->
            t.copy(clips = (t.clips + clip.copy(offsetMs = newOffsetMs.coerceAtLeast(0))).toMutableList())
        }.updateTrack(toTrackId) { it.withoutOverlaps() }

        val actualOffset = updated.findClip(clipId)?.second?.offsetMs
            ?: newOffsetMs.coerceAtLeast(0)
        val linked = findLinkedVideoOf(clipId) ?: return updated
        val (videoTrack, videoClip) = linked
        val targetVideoTrackId = if (fromTrackId == toTrackId) {
            videoTrack.id
        } else {
            pairedVideoTrackIdFor(toTrackId) ?: videoTrack.id
        }
        var u2 = updated.updateVideoTrack(videoTrack.id) { t ->
            t.copy(clips = t.clips.filterNot { it.id == videoClip.id }.toMutableList())
        }
        return u2.updateVideoTrack(targetVideoTrackId) { t ->
            t.insertClipAt(videoClip.copy(offsetMs = actualOffset))
        }
    }

    /**
     * Creates a copy with a new name.
     */
    fun copyWithName(newName: String): Project {
        return this.copy(
            id = UUID.randomUUID().toString(),
            name = newName,
            filePath = null,
            thumbnailPath = null,
            modifiedAt = Date(),
        )
    }
    
    override fun toString(): String {
        return "Project(id=$id, name='$name', tracks=${tracks.size}, clips=$totalClips)"
    }
}

/**
 * Minimal project information for display in a list.
 */
data class ProjectInfo(
    val id: String,
    val name: String,
    val filePath: String?,
    val createdAt: Date,
    val modifiedAt: Date,
    val thumbnailPath: String? = null,
    val trackCount: Int = 0,
    val clipCount: Int = 0,
    val totalDurationMs: Long = 0L,
    val hasVideo: Boolean = false,
    val hasAudio: Boolean = false,
) : Serializable {
    
    /**
     * Creates a ProjectInfo from a full Project.
     */
    companion object {
        fun fromProject(project: Project): ProjectInfo {
            return ProjectInfo(
                id = project.id,
                name = project.name,
                filePath = project.filePath,
                createdAt = project.createdAt,
                modifiedAt = project.modifiedAt,
                thumbnailPath = project.thumbnailPath,
                trackCount = project.layerCount,
                clipCount = project.userClipCount,
                totalDurationMs = project.totalDurationMs,
                hasVideo = project.hasVideoClips,
                hasAudio = project.hasAudioClips,
            )
        }
    }
}

/**
 * Factory for creating new projects with various configurations.
 */
object ProjectFactory {
    
    /**
     * Creates a new empty project.
     */
    fun createEmptyProject(name: String = "Untitled Project"): Project {
        return Project(name = name)
    }
    
    /**
     * Creates a project with a single track and clip.
     */
    fun createProjectWithSampleClip(
        name: String = "Sample Project",
        clipName: String = "Sample Clip",
        clipDurationMs: Long = 5000L,
    ): Project {
        val track = Track(
            id = 1,
            name = "Layer 1",
            clips = mutableListOf(
                TrackClip(
                    id = UUID.randomUUID().toString(),
                    uri = "file:///sample.mp3",
                    name = clipName,
                    durationMs = clipDurationMs,
                )
            ),
        )
        return Project(
            name = name,
            tracks = listOf(track),
        )
    }
    
    /**
     * Creates a project with multiple empty tracks.
     */
    fun createProjectWithTracks(
        name: String = "Multi-Track Project",
        trackCount: Int = 4,
    ): Project {
        val tracks = (1..trackCount).map { Track(it, "Layer $it") }
        return Project(
            name = name,
            tracks = tracks,
        )
    }

    /**
     * Creates a new unified project: two audio tracks (music / voiceover
     * layers); the base video track is created automatically on the first
     * video import.
     */
    fun createUnifiedProject(
        name: String = "Untitled Project",
        audioTracks: Int = 2,
    ): Project {
        return Project(
            name = name,
            tracks = (1..audioTracks).map { Track(it, "Audio $it") },
        )
    }
}

/**
 * Exception thrown when attempting to perform an invalid operation on a project.
 */
open class ProjectException(message: String) : Exception(message)

/**
 * Exception thrown when a project cannot be found.
 */
class ProjectNotFoundException(id: String) : ProjectException("Project not found: $id")

/**
 * Exception thrown when a project file cannot be loaded or saved.
 */
class ProjectFileException(message: String, cause: Throwable? = null) : ProjectException(message)
