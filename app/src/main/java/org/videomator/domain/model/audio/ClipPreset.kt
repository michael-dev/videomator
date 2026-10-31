package org.videomator.domain.model.audio

import java.io.Serializable

/**
 * A named bundle of clip settings that can be applied in one tap to every
 * selected clip (like the voice/effect presets of professional editors).
 *
 * Only the fields that are non-null override the clip's current values, so a
 * preset can change a single aspect (e.g. just the pitch) and leave the rest
 * untouched.
 *
 * @property id Stable identifier
 * @property label User-visible name
 * @property volume Clip volume override (null = keep)
 * @property pitch Pitch in semitones override (null = keep)
 * @property speed Speed override (null = keep)
 * @property fadeInMs Fade-in override in ms (null = keep)
 * @property fadeOutMs Fade-out override in ms (null = keep)
 */
data class ClipPreset(
    val id: String,
    val label: String,
    val volume: Float? = null,
    val pitch: Float? = null,
    val speed: Float? = null,
    val fadeInMs: Long? = null,
    val fadeOutMs: Long? = null,
) : Serializable {

    /** Applies this preset to a clip, keeping the fields it does not define. */
    fun applyTo(clip: TrackClip): TrackClip = clip.copy(
        volume = (volume ?: clip.volume).coerceIn(0f, TrackClip.MAX_VOLUME),
        pitch = (pitch ?: clip.pitch).coerceIn(TrackClip.MIN_PITCH, TrackClip.MAX_PITCH),
        speed = (speed ?: clip.speed).coerceIn(TrackClip.MIN_SPEED, TrackClip.MAX_SPEED),
        fadeInMs = (fadeInMs ?: clip.fadeInMs).coerceAtLeast(0L),
        fadeOutMs = (fadeOutMs ?: clip.fadeOutMs).coerceAtLeast(0L),
    )

    /** True when the preset changes nothing on the given clip. */
    fun isNoOpOn(clip: TrackClip): Boolean =
        applyTo(clip) == clip

    companion object {
        /** Presets offered in the audio clip settings sheet. */
        val AUDIO: List<ClipPreset> = listOf(
            ClipPreset("reset", "Reset", volume = 1f, pitch = 0f, speed = 1f, fadeInMs = 0L, fadeOutMs = 0L),
            ClipPreset("deep", "Deep voice", pitch = -6f),
            ClipPreset("chipmunk", "Chipmunk", pitch = 7f),
            ClipPreset("robot", "Robot", pitch = -12f, volume = 0.8f),
            ClipPreset("slow", "Slow 0.5x", speed = 0.5f),
            ClipPreset("fast", "Fast 2x", speed = 2f),
            ClipPreset("fade", "Fade 1s", fadeInMs = 1000L, fadeOutMs = 1000L),
            ClipPreset("quiet", "Quiet", volume = 0.5f),
            ClipPreset("loud", "Loud", volume = 1.5f),
        )

        fun byId(id: String): ClipPreset? = AUDIO.firstOrNull { it.id == id }
    }
}
