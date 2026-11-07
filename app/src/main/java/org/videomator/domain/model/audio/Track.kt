package org.videomator.domain.model.audio

import java.io.Serializable
import java.util.UUID

/**
 * Represents an audio track in the editor timeline.
 *
 * A track contains multiple clips that can be positioned along the timeline.
 * Tracks can have individual properties like volume, pan, and effects.
 *
 * @property id Unique identifier for the track
 * @property name Display name of the track
 * @property clips List of audio clips in this track
 * @property volume Track volume (0.0 to 1.0)
 * @property pan Stereo pan (-1.0 left to 1.0 right)
 * @property isMuted Whether the track is muted
 * @property isSolo Whether the track is soloed
 * @property isSelected Whether the track is currently selected in the UI
 * @property color Track color for visual distinction
 */
data class Track(
    val id: Int,
    val name: String = "Layer $id",
    val clips: MutableList<TrackClip> = mutableListOf(),
    var volume: Float = 1.0f,
    var pan: Float = 0.0f,
    var isMuted: Boolean = false,
    var isSolo: Boolean = false,
    var isSelected: Boolean = false,
    val color: Long = DEFAULT_TRACK_COLORS[id % DEFAULT_TRACK_COLORS.size],
) : Serializable {
    
    companion object {
        /** Default colors for tracks in ARGB format */
        val DEFAULT_TRACK_COLORS = arrayOf(
            0xFF2EC685.toLong(),  // Vivid green (logo)
            0xFF2196F3.toLong(),  // Blue
            0xFF03A9F4.toLong(),  // Light blue (not violet)
            0xFF00BCD4.toLong(),  // Cyan
            0xFFE91E63.toLong(),  // Pink
            0xFF8BC34A.toLong(),  // Lime
            0xFF795548.toLong(),  // Brown
            0xFF607D8B.toLong(),  // Blue Grey
        )
    }
    
    /**
     * Calculates the total duration of all clips in this track.
     * 
     * @return Total duration in milliseconds
     */
    val totalDurationMs: Long
        get() = clips.maxOfOrNull { it.timelineEndMs } ?: 0L
    
    /**
     * Checks if the track has any clips.
     */
    val hasClips: Boolean
        get() = clips.isNotEmpty()
    
    /**
     * Gets all selected clips in this track.
     */
    val selectedClips: List<TrackClip>
        get() = clips.filter { it.isSelected }
    
    /**
     * Adds a clip to this track.
     */
    fun addClip(clip: TrackClip) {
        clips.add(clip)
    }
    
    /**
     * Removes a clip from this track.
     */
    fun removeClip(clipId: String): Boolean {
        return clips.removeIf { it.id == clipId }
    }
    
    /**
     * Removes all selected clips from this track.
     */
    fun removeSelectedClips(): Int {
        val count = selectedClips.size
        clips.removeIf { it.isSelected }
        return count
    }

    /**
     * Returns a copy without the given clips. When [closeGaps] is true
     * (**ripple delete**), every clip that started after a removed one is
     * shifted left by the removed timeline length, so the track closes the
     * gap instead of leaving a hole (relative order and non-overlap of the
     * remaining clips are preserved, because the removed clips occupied
     * exactly those gaps).
     */
    fun removeClips(clipIds: Set<String>, closeGaps: Boolean = false): Track {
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
    
    /**
     * Clears all clips from this track.
     */
    fun clearClips() {
        clips.clear()
    }
    
    /**
     * Creates a copy of this track with new clips list.
     */
    fun copyWithNewClips(newClips: List<TrackClip>): Track {
        return this.copy(clips = newClips.toMutableList())
    }

    /**
     * Returns a copy of this track with [clip] inserted keeping its exact
     * [TrackClip.offsetMs]: clips that overlap it are pushed right after it
     * (the inserted clip always wins its position — used for the linked audio
     * layer of a video, which must stay in sync with the video clip).
     */
    fun insertClipAt(clip: TrackClip): Track {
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
     * pushed to the right (insert behavior).
     *
     * - Extending clip A into clip B pushes B (and any clip after B) forward.
     * - Dragging a clip against the previous one snaps it right after it.
     */
    fun withoutOverlaps(): Track {
        var lastEnd = 0L
        val resolved = clips.sortedBy { it.offsetMs }.map { clip ->
            val offset = maxOf(clip.offsetMs, lastEnd)
            lastEnd = offset + clip.timelineDurationMs
            if (offset == clip.offsetMs) clip else clip.copy(offsetMs = offset)
        }
        return copy(clips = resolved.toMutableList())
    }
    
    override fun toString(): String {
        return "Track(id=$id, name='$name', clips=${clips.size}, volume=$volume, pan=$pan)"
    }
}

/**
 * Represents an audio clip within a track.
 *
 * A clip references an audio file and contains information about its position,
 * duration, and applied effects. Editing is non-destructive: trims and effects
 * are stored as parameters, the source file is never modified.
 *
 * Timeline math:
 * - The clip occupies [offsetMs, offsetMs + timelineDurationMs) on the timeline.
 * - The visible source range is [startTrimMs, endTrimMs) inside the source file.
 * - With speed != 1.0 the source is consumed faster/slower, so
 *   timelineDurationMs = (endTrimMs - startTrimMs) / speed.
 * - Pitch is expressed in semitones (-12..+12) and preserves clip duration
 *   (implemented by the playback engine with resampling + time stretching).
 *
 * @property id Unique identifier for the clip
 * @property uri URI/path of the source audio file (durable app-local copy)
 * @property name Display name of the clip
 * @property offsetMs Position of the clip on the timeline in milliseconds
 * @property durationMs Duration of the whole source file in milliseconds
 * @property volume Clip volume (0.0 to 2.0, where 1.0 is 100%)
 * @property pitch Pitch shift in semitones (-12 to +12, 0 = unchanged)
 * @property speed Speed multiplier (0.25 to 4.0, 1.0 = normal; pitch follows speed)
 * @property startTrimMs Start trim position within the source, in milliseconds
 * @property endTrimMs End trim position within the source, in milliseconds
 * @property fadeInMs Fade-in duration in milliseconds (0 = disabled)
 * @property fadeOutMs Fade-out duration in milliseconds (0 = disabled)
 * @property processedFilePath Path to the processed audio file (legacy, unused by realtime engine)
 * @property isSelected Whether the clip is currently selected
 * @property color Clip color (defaults to track color)
 * @property linkedVideoClipId When this clip is the audio layer of a video
 *   clip (Vegas-style linked A/V pair), the id of that [org.videomator.domain.model.video.VideoClip].
 *   Linked clips move, split, duplicate and delete together; the audio half
 *   can still be edited separately (volume, pitch, fades) by tapping it.
 */
data class TrackClip(
    val id: String,
    val uri: String,
    val name: String,
    var offsetMs: Long = 0L,
    var durationMs: Long = 0L,
    var volume: Float = 1.0f,
    var pitch: Float = 0.0f,
    var speed: Float = 1.0f,
    var startTrimMs: Long = 0L,
    var endTrimMs: Long = 0L,
    var fadeInMs: Long = 0L,
    var fadeOutMs: Long = 0L,
    var processedFilePath: String? = null,
    var isSelected: Boolean = false,
    var color: Long? = null,
    var linkedVideoClipId: String? = null,
) : Serializable {

    /** Visible source duration in milliseconds (within trims). */
    val effectiveDurationMs: Long
        get() = (if (endTrimMs > startTrimMs) endTrimMs else durationMs) - startTrimMs

    /** Duration of the clip on the timeline, accounting for speed. */
    val timelineDurationMs: Long
        get() = (effectiveDurationMs / speed.coerceAtLeast(0.05f)).toLong()

    /** The clip's start position on the timeline. */
    val timelineStartMs: Long
        get() = offsetMs

    /** The clip's end position on the timeline. */
    val timelineEndMs: Long
        get() = offsetMs + timelineDurationMs

    /** Maximum number of milliseconds the clip can still be extended (reveal more source). */
    val maxExtendStartMs: Long
        get() = startTrimMs

    /** How much the clip can be extended on the right (reveal more source). */
    val maxExtendEndMs: Long
        get() = (durationMs - (if (endTrimMs > startTrimMs) endTrimMs else durationMs)).coerceAtLeast(0L)

    /** Checks if the clip has any effects applied. */
    val hasEffects: Boolean
        get() = pitch != 0.0f || speed != 1.0f || volume != 1.0f ||
            fadeInMs > 0 || fadeOutMs > 0 ||
            startTrimMs > 0 || (endTrimMs != 0L && endTrimMs < durationMs)

    /** Checks if the clip has been processed (has a processed file). */
    val isProcessed: Boolean
        get() = processedFilePath != null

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
     * Creates a copy with updated properties.
     */
    fun copyWith(
        id: String = this.id,
        uri: String = this.uri,
        name: String = this.name,
        offsetMs: Long = this.offsetMs,
        durationMs: Long = this.durationMs,
        volume: Float = this.volume,
        pitch: Float = this.pitch,
        speed: Float = this.speed,
        startTrimMs: Long = this.startTrimMs,
        endTrimMs: Long = this.endTrimMs,
        fadeInMs: Long = this.fadeInMs,
        fadeOutMs: Long = this.fadeOutMs,
        processedFilePath: String? = this.processedFilePath,
        isSelected: Boolean = this.isSelected,
        color: Long? = this.color,
        linkedVideoClipId: String? = this.linkedVideoClipId,
    ): TrackClip {
        return this.copy(
            id = id,
            uri = uri,
            name = name,
            offsetMs = offsetMs,
            durationMs = durationMs,
            volume = volume,
            pitch = pitch,
            speed = speed,
            startTrimMs = startTrimMs,
            endTrimMs = endTrimMs,
            fadeInMs = fadeInMs,
            fadeOutMs = fadeOutMs,
            processedFilePath = processedFilePath,
            isSelected = isSelected,
            color = color,
            linkedVideoClipId = linkedVideoClipId,
        )
    }

    /** Normalizes trim values against the source duration. */
    fun normalized(): TrackClip {
        val dur = durationMs.coerceAtLeast(0L)
        val start = startTrimMs.coerceIn(0L, dur)
        var end = if (endTrimMs <= start) dur else endTrimMs.coerceIn(start, dur)
        if (end - start < MIN_VISIBLE_MS) end = (start + MIN_VISIBLE_MS).coerceAtMost(dur)
        return copy(startTrimMs = start, endTrimMs = end)
    }

    /**
     * Resets all effects to default values.
     */
    fun resetEffects(): TrackClip {
        return this.copy(
            volume = 1.0f,
            pitch = 0.0f,
            speed = 1.0f,
            fadeInMs = 0L,
            fadeOutMs = 0L,
            startTrimMs = 0L,
            endTrimMs = durationMs,
            processedFilePath = null,
        )
    }

    override fun toString(): String {
        return "TrackClip(id=$id, name='$name', offset=${offsetMs}ms, timeline=${timelineDurationMs}ms)"
    }

    companion object {
        /** Minimum visible length of a clip on the timeline, in milliseconds. */
        const val MIN_VISIBLE_MS = 10L

        /** Maximum volume as a linear multiplier (200%). */
        const val MAX_VOLUME = 2.0f

        /** Speed limits. */
        const val MIN_SPEED = 0.25f
        const val MAX_SPEED = 4.0f

        /** Pitch limits in semitones. */
        const val MIN_PITCH = -12f
        const val MAX_PITCH = 12f

        /**
         * Merges [clips] into a single clip **without re-rendering**, when they
         * are contiguous segments of the same source file with identical
         * settings — the typical result of one or more splits, which should
         * merge back instantly and losslessly.
         *
         * Returns null when a real render is required (different sources, a
         * gap on the timeline or in the source, differing effects, or inner
         * fades that would change the output).
         */
        fun losslessMergeOrNull(clips: List<TrackClip>): TrackClip? {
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
                if (a.volume != b.volume || a.pitch != b.pitch || a.speed != b.speed) return null
                // Inner fades would apply at the merge boundary: not lossless
                if (a.fadeOutMs != 0L || b.fadeInMs != 0L) return null
            }
            val last = sorted.last()
            val lastSrcEnd = if (last.endTrimMs > last.startTrimMs) last.endTrimMs else last.durationMs
            return first.copy(
                id = UUID.randomUUID().toString(),
                endTrimMs = lastSrcEnd,
                fadeOutMs = last.fadeOutMs,
            )
        }
    }
}

/**
 * Exception thrown when attempting to perform an invalid operation on a track or clip.
 */
open class AudioTrackException(message: String) : Exception(message)

/**
 * Exception thrown when a clip operation would result in an invalid state.
 */
class InvalidClipOperationException(message: String) : AudioTrackException(message)

/**
 * Exception thrown when a track operation would result in an invalid state.
 */
class InvalidTrackOperationException(message: String) : AudioTrackException(message)
