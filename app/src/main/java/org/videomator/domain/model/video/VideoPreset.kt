package org.videomator.domain.model.video

import java.io.Serializable

/**
 * A named color/volume preset for video clips, applied in one tap to every
 * selected video clip (the "filters" of professional editors).
 *
 * Only non-null fields override the clip's current values.
 *
 * @property id Stable identifier
 * @property label User-visible name
 * @property brightness Brightness override (-1..1, null = keep)
 * @property contrast Contrast override (0..2, null = keep)
 * @property saturation Saturation override (0..2, null = keep)
 * @property volume Volume override (0..2, null = keep)
 * @property speed Speed override (null = keep)
 */
data class VideoPreset(
    val id: String,
    val label: String,
    val brightness: Float? = null,
    val contrast: Float? = null,
    val saturation: Float? = null,
    val volume: Float? = null,
    val speed: Float? = null,
) : Serializable {

    /** Applies this preset to a video clip, keeping the fields it does not define. */
    fun applyTo(clip: VideoClip): VideoClip = clip.copy(
        brightness = (brightness ?: clip.brightness).coerceIn(-1f, 1f),
        contrast = (contrast ?: clip.contrast).coerceIn(0f, 2f),
        saturation = (saturation ?: clip.saturation).coerceIn(0f, 2f),
        volume = (volume ?: clip.volume).coerceIn(0f, VideoClip.MAX_VOLUME),
        speed = (speed ?: clip.speed).coerceIn(VideoClip.MIN_SPEED, VideoClip.MAX_SPEED),
    )

    companion object {
        /** Presets offered in the video clip settings sheet. */
        val VIDEO: List<VideoPreset> = listOf(
            VideoPreset("original", "Original", brightness = 0f, contrast = 1f, saturation = 1f),
            VideoPreset("cinematic", "Cinematic", brightness = -0.05f, contrast = 1.15f, saturation = 0.85f),
            VideoPreset("bw", "B&W", saturation = 0f),
            VideoPreset("vivid", "Vivid", saturation = 1.4f, contrast = 1.1f),
            VideoPreset("vintage", "Vintage", saturation = 0.7f, contrast = 0.95f, brightness = 0.06f),
            VideoPreset("warm", "Warm", brightness = 0.08f, saturation = 1.15f, contrast = 1.05f),
            VideoPreset("mute-audio", "Mute audio", volume = 0f),
        )

        fun byId(id: String): VideoPreset? = VIDEO.firstOrNull { it.id == id }
    }
}
