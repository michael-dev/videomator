package org.videomator.domain.model.video

import org.videomator.domain.model.audio.TrackClip
import java.io.Serializable
import java.util.UUID

/**
 * A video track in the editor timeline.
 *
 * The first video track of a project is the **base** track: its clips form
 * the main video. Additional tracks are **overlay** tracks (picture-in-picture
 * style): their clips are composited on top of the base video at their
 * timeline position.
 *
 * @property id Unique identifier for the track
 * @property name Display name of the track
 * @property clips List of video clips in this track
 * @property isMuted Whether the track is muted (hidden from preview and export)
 * @property isSelected Whether the track is currently selected in the UI
 * @property color Track color for visual distinction
 * @property isOverlay True for every track except the first one
 */
data class VideoTrack(
    val id: Int,
    val name: String = "Layer $id",
    val clips: MutableList<VideoClip> = mutableListOf(),
    var isMuted: Boolean = false,
    var isSelected: Boolean = false,
    val color: Long = DEFAULT_VIDEO_TRACK_COLORS[(id - 1).coerceAtLeast(0) % DEFAULT_VIDEO_TRACK_COLORS.size],
    val isOverlay: Boolean = false,
) : Serializable {

    companion object {
        /** Default colors for video tracks in ARGB format */
        val DEFAULT_VIDEO_TRACK_COLORS = arrayOf(
            0xFF1E88E5.toLong(),  // Blue (base track)
            0xFF8E24AA.toLong(),  // Purple (overlay)
            0xFF00897B.toLong(),  // Teal (overlay)
            0xFF7CB342.toLong(),  // Light Green (overlay)
            0xFFFB8C00.toLong(),  // Orange (overlay)
        )
    }

    /** Total duration of all clips in this track, in milliseconds. */
    val totalDurationMs: Long
        get() = clips.maxOfOrNull { it.timelineEndMs } ?: 0L

    val hasClips: Boolean
        get() = clips.isNotEmpty()

    val selectedClips: List<VideoClip>
        get() = clips.filter { it.isSelected }

    /**
     * Returns a copy of this track with [clip] inserted keeping its exact
     * [VideoClip.offsetMs]: clips that overlap it are pushed right after it
     * (the inserted clip always wins its position — used when a linked audio
     * clip drags its video half along).
     */
    fun insertClipAt(clip: VideoClip): VideoTrack {
        val end = clip.offsetMs + clip.timelineDurationMs
        val pushed = clips.filter { it.id != clip.id }.map { c ->
            if (c.timelineStartMs < end && c.timelineEndMs > clip.offsetMs) {
                c.copy(offsetMs = maxOf(c.offsetMs, end))
            } else {
                c
            }
        }
        return copy(clips = (pushed + clip).toMutableList()).withoutOverlaps()
    }

    /**
     * Returns a copy of this track where no two clips overlap: clips are
     * sorted by offset and any clip that would overlap the previous one is
     * pushed to the right (insert behavior). Same rule as audio tracks.
     */
    fun withoutOverlaps(): VideoTrack {
        var lastEnd = 0L
        val resolved = clips.sortedBy { it.offsetMs }.map { clip ->
            val offset = maxOf(clip.offsetMs, lastEnd)
            lastEnd = offset + clip.timelineDurationMs
            if (offset == clip.offsetMs) clip else clip.copy(offsetMs = offset)
        }
        return copy(clips = resolved.toMutableList())
    }

    /**
     * Returns a copy without the given clips. When [closeGaps] is true
     * (**ripple delete**), every clip that started after a removed one is
     * shifted left by the removed timeline length (same rule as
     * [org.videomator.domain.model.audio.Track.removeClips]).
     */
    fun removeClips(clipIds: Set<String>, closeGaps: Boolean = false): VideoTrack {
        if (clipIds.isEmpty()) return this
        val removed = clips.filter { clipIds.contains(it.id) }
        val kept = clips.filterNot { clipIds.contains(it.id) }
        if (!closeGaps || removed.isEmpty()) {
            return copy(clips = kept.toMutableList())
        }
        val resolved = kept.map { clip ->
            val removedBefore = removed
                .filter { it.timelineEndMs <= clip.offsetMs }
                .sumOf { it.timelineDurationMs }
            clip.copy(offsetMs = (clip.offsetMs - removedBefore).coerceAtLeast(0L))
        }
        return copy(clips = resolved.sortedBy { it.offsetMs }.toMutableList())
    }

    override fun toString(): String =
        "VideoTrack(id=$id, name='$name', clips=${clips.size}, muted=$isMuted, overlay=$isOverlay)"
}

/**
 * A video clip within a track.
 *
 * A clip references a video file and stores every edit as a non-destructive
 * parameter: the source file is never modified. Timeline math matches
 * [TrackClip]: the clip occupies [offsetMs, offsetMs + timelineDurationMs)
 * on the timeline; the visible source range is [startTrimMs, endTrimMs);
 * with speed != 1.0 the source is consumed faster/slower.
 *
 * @property id Unique identifier for the clip
 * @property uri Path of the source video file (durable app-local copy)
 * @property name Display name of the clip
 * @property offsetMs Position of the clip on the timeline in milliseconds
 * @property durationMs Duration of the whole source file in milliseconds
 * @property startTrimMs Start trim position within the source, in milliseconds
 * @property endTrimMs End trim position within the source, in milliseconds
 * @property speed Speed multiplier (0.25 to 4.0, 1.0 = normal)
 * @property volume Audio volume of the clip (0.0 to 2.0, 1.0 = 100%)
 * @property fadeInMs Video+audio fade-in duration in milliseconds (0 = disabled)
 * @property fadeOutMs Video+audio fade-out duration in milliseconds (0 = disabled)
 * @property rotation Clockwise rotation in degrees (0, 90, 180, 270)
 * @property flipHorizontal Mirror the video horizontally
 * @property flipVertical Mirror the video vertically
 * @property cropX Normalized crop window origin X (0..1, 0 = left edge)
 * @property cropY Normalized crop window origin Y (0..1, 0 = top edge)
 * @property cropW Normalized crop window width (0..1)
 * @property cropH Normalized crop window height (0..1)
 * @property brightness Brightness adjustment (-1.0 to 1.0, 0 = unchanged)
 * @property contrast Contrast multiplier (0.0 to 2.0, 1.0 = unchanged)
 * @property saturation Saturation multiplier (0.0 to 2.0, 1.0 = unchanged)
 * @property opacity Opacity when composited on an overlay track (0..1)
 * @property overlayScale Scale relative to the base video on overlay tracks (0.1..1.0)
 * @property posX Normalized horizontal center of the overlay on the base frame (0..1, 0.5 = centered)
 * @property posY Normalized vertical center of the overlay on the base frame (0..1, 0.5 = centered)
 * @property sourceWidth Native width of the source video in pixels
 * @property sourceHeight Native height of the source video in pixels
 * @property sourceRotation Rotation metadata of the source video in degrees
 * @property hasAudio Whether the source file contains an audio track
 * @property isImage True when the source is a still image (jpg/png/webp)
 *   imported as a PiP overlay: the whole image is shown for the whole clip
 *   duration (trims only set how long it stays on the timeline)
 * @property thumbnailPath Path to the cached thumbnail (filled by the thumbnail cache)
 * @property isSelected Whether the clip is currently selected
 * @property color Clip color (defaults to track color)
 * @property transitionOut Transition to the next clip on the same (base)
 *   track, or null for a hard cut (see [VideoTransition] for the timing)
 */
data class VideoClip(
    val id: String = UUID.randomUUID().toString(),
    val uri: String,
    val name: String,
    var offsetMs: Long = 0L,
    var durationMs: Long = 0L,
    var startTrimMs: Long = 0L,
    var endTrimMs: Long = 0L,
    var speed: Float = 1.0f,
    var volume: Float = 1.0f,
    var fadeInMs: Long = 0L,
    var fadeOutMs: Long = 0L,
    var rotation: Int = 0,
    var flipHorizontal: Boolean = false,
    var flipVertical: Boolean = false,
    var cropX: Float = 0f,
    var cropY: Float = 0f,
    var cropW: Float = 1f,
    var cropH: Float = 1f,
    var brightness: Float = 0f,
    var contrast: Float = 1f,
    var saturation: Float = 1f,
    var opacity: Float = 1f,
    var overlayScale: Float = 0.4f,
    var posX: Float = 0.5f,
    var posY: Float = 0.5f,
    val sourceWidth: Int = 0,
    val sourceHeight: Int = 0,
    val sourceRotation: Int = 0,
    val hasAudio: Boolean = false,
    val isImage: Boolean = false,
    /** Slow zoom over the clip duration (photos on the base track, slideshow). */
    var kenBurns: Boolean = false,
    /** Text parameters when this image clip is a rendered text overlay (null otherwise). */
    val textOverlay: TextOverlay? = null,
    var thumbnailPath: String? = null,
    var isSelected: Boolean = false,
    var color: Long? = null,
    var transitionOut: VideoTransition? = null,
) : Serializable {

    /** True when this clip is a text/title overlay (rendered to an image). */
    val isText: Boolean
        get() = textOverlay != null

    /** Visible source duration in milliseconds (within trims). */
    val effectiveDurationMs: Long
        get() = (if (endTrimMs > startTrimMs) endTrimMs else durationMs) - startTrimMs

    /** Duration of the clip on the timeline, accounting for speed. */
    val timelineDurationMs: Long
        get() = (effectiveDurationMs / speed.coerceAtLeast(0.05f)).toLong()

    val timelineStartMs: Long
        get() = offsetMs

    val timelineEndMs: Long
        get() = offsetMs + timelineDurationMs

    /** Maximum number of milliseconds the clip can still be extended (reveal more source). */
    val maxExtendStartMs: Long
        get() = startTrimMs

    /** How much the clip can be extended on the right (reveal more source). */
    val maxExtendEndMs: Long
        get() = (durationMs - (if (endTrimMs > startTrimMs) endTrimMs else durationMs)).coerceAtLeast(0L)

    /** Checks if the clip has any visual or audio adjustment applied. */
    val hasEffects: Boolean
        get() = speed != 1.0f || volume != 1.0f ||
            fadeInMs > 0 || fadeOutMs > 0 ||
            rotation != 0 || flipHorizontal || flipVertical ||
            cropX != 0f || cropY != 0f || cropW != 1f || cropH != 1f ||
            brightness != 0f || contrast != 1f || saturation != 1f ||
            opacity != 1f || startTrimMs > 0 || (endTrimMs != 0L && endTrimMs < durationMs)

    /** Normalized rotation in degrees (0/90/180/270). */
    val normalizedRotation: Int
        get() = ((rotation % 360) + 360) % 360

    /** True when the rotation swaps width and height. */
    val swapsDimensions: Boolean
        get() = normalizedRotation == 90 || normalizedRotation == 270

    /** Total rotation applied to the source frame (metadata + user edit), normalized 0/90/180/270. */
    val totalRotation: Int
        get() = ((sourceRotation + rotation) % 360 + 360) % 360

    /** True when the total rotation swaps width and height. */
    val totalSwapsDimensions: Boolean
        get() = totalRotation == 90 || totalRotation == 270

    /** Width after applying the total rotation (0 when the source size is unknown). */
    val displayWidth: Int
        get() = when {
            sourceWidth <= 0 || sourceHeight <= 0 -> 0
            totalSwapsDimensions -> sourceHeight
            else -> sourceWidth
        }

    /** Height after applying the total rotation (0 when the source size is unknown). */
    val displayHeight: Int
        get() = when {
            sourceWidth <= 0 || sourceHeight <= 0 -> 0
            totalSwapsDimensions -> sourceWidth
            else -> sourceHeight
        }

    /** Amplitude envelope (fade in/out) at the given timeline-relative position. */
    fun fadeGainAt(relativeMs: Long, totalMs: Long): Float {
        var gain = 1.0f
        if (fadeInMs > 0 && relativeMs < fadeInMs) {
            gain *= (relativeMs.toFloat() / fadeInMs).coerceIn(0f, 1f)
        }
        if (fadeOutMs > 0) {
            val toEnd = totalMs - relativeMs
            if (toEnd < fadeOutMs) {
                gain *= (toEnd.toFloat() / fadeOutMs).coerceIn(0f, 1f)
            }
        }
        return gain
    }

    /**
     * Views this video clip as an audio clip, so the real-time mixer and the
     * audio cache can process the clip's soundtrack with the exact same math
     * used for audio clips (trim, speed, volume, fades).
     */
    fun asAudioClip(): TrackClip = TrackClip(
        id = id,
        uri = uri,
        name = name,
        offsetMs = offsetMs,
        durationMs = durationMs,
        volume = volume,
        pitch = 0f,
        speed = speed,
        startTrimMs = startTrimMs,
        endTrimMs = endTrimMs,
        fadeInMs = fadeInMs,
        fadeOutMs = fadeOutMs,
        isSelected = isSelected,
        color = color,
    )

    /** Normalizes trim and crop values against the source bounds. */
    fun normalized(): VideoClip {
        val dur = durationMs.coerceAtLeast(0L)
        val start = startTrimMs.coerceIn(0L, dur)
        var end = if (endTrimMs <= start) dur else endTrimMs.coerceIn(start, dur)
        if (end - start < MIN_VISIBLE_MS) end = (start + MIN_VISIBLE_MS).coerceAtMost(dur)
        return copy(
            startTrimMs = start,
            endTrimMs = end,
            cropX = cropX.coerceIn(0f, 1f),
            cropY = cropY.coerceIn(0f, 1f),
            cropW = cropW.coerceIn(0.01f, 1f - cropX.coerceIn(0f, 1f)),
            cropH = cropH.coerceIn(0.01f, 1f - cropY.coerceIn(0f, 1f)),
        )
    }

    /** Resets all effects to default values (position and trims are kept). */
    fun resetEffects(): VideoClip = copy(
        speed = 1.0f,
        volume = 1.0f,
        fadeInMs = 0L,
        fadeOutMs = 0L,
        rotation = 0,
        flipHorizontal = false,
        flipVertical = false,
        cropX = 0f,
        cropY = 0f,
        cropW = 1f,
        cropH = 1f,
        brightness = 0f,
        contrast = 1f,
        saturation = 1f,
        opacity = 1f,
    )

    override fun toString(): String =
        "VideoClip(id=$id, name='$name', offset=${offsetMs}ms, timeline=${timelineDurationMs}ms)"

    companion object {
        /** Minimum visible length of a clip on the timeline, in milliseconds. */
        const val MIN_VISIBLE_MS = 10L

        /** Default timeline duration of an imported still image (PiP overlay). */
        const val DEFAULT_IMAGE_DURATION_MS = 5000L

        /** Speed limits. */
        const val MIN_SPEED = 0.25f
        const val MAX_SPEED = 4.0f

        /** Maximum volume as a linear multiplier (200%). */
        const val MAX_VOLUME = 2.0f

        /** Overlay scale limits (relative to the base video size). */
        const val MIN_OVERLAY_SCALE = 0.1f
        const val MAX_OVERLAY_SCALE = 1.0f

        /** Normalized overlay position limits. */
        const val MIN_POS = 0f
        const val MAX_POS = 1f

        /**
         * Merges [clips] into a single clip **without re-encoding**, when they
         * are contiguous segments of the same source file with identical
         * visual/audio settings — the typical result of one or more splits,
         * which should merge back instantly and losslessly (no MediaCodec
         * render pass).
         *
         * Returns null when a real render is required (different sources, a
         * gap on the timeline or in the source, differing effects, or inner
         * fades that would change the output).
         */
        fun losslessMergeOrNull(clips: List<VideoClip>): VideoClip? {
            if (clips.size < 2) return null
            val sorted = clips.sortedBy { it.timelineStartMs }
            val first = sorted.first()
            for (i in 1 until sorted.size) {
                val a = sorted[i - 1]
                val b = sorted[i]
                if (a.uri != b.uri) return null
                if (a.timelineEndMs != b.timelineStartMs) return null
                val aSrcEnd = if (a.endTrimMs > a.startTrimMs) a.endTrimMs else a.durationMs
                if (aSrcEnd != b.startTrimMs) return null
                if (a.speed != b.speed || a.volume != b.volume ||
                    a.rotation != b.rotation ||
                    a.flipHorizontal != b.flipHorizontal || a.flipVertical != b.flipVertical ||
                    a.cropX != b.cropX || a.cropY != b.cropY ||
                    a.cropW != b.cropW || a.cropH != b.cropH ||
                    a.brightness != b.brightness || a.contrast != b.contrast ||
                    a.saturation != b.saturation || a.opacity != b.opacity ||
                    a.overlayScale != b.overlayScale || a.posX != b.posX || a.posY != b.posY
                ) return null
                // Inner fades would apply at the merge boundary: not lossless
                if (a.fadeOutMs != 0L || b.fadeInMs != 0L) return null
                // Same for an inner transition
                if (a.transitionOut != null) return null
            }
            val last = sorted.last()
            val lastSrcEnd = if (last.endTrimMs > last.startTrimMs) last.endTrimMs else last.durationMs
            return first.copy(
                id = UUID.randomUUID().toString(),
                endTrimMs = lastSrcEnd,
                fadeOutMs = last.fadeOutMs,
                transitionOut = last.transitionOut,
            )
        }
    }
}

/**
 * Exception thrown when attempting to perform an invalid operation on a video track or clip.
 */
open class VideoTrackException(message: String) : Exception(message)

/**
 * Exception thrown when a video clip operation would result in an invalid state.
 */
class InvalidVideoClipOperationException(message: String) : VideoTrackException(message)
