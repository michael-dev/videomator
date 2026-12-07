package org.videomator.domain.model.video

import org.videomator.domain.model.audio.Project
import java.io.Serializable

/**
 * Parameters of a text/title overlay clip.
 *
 * A text clip is stored as an ordinary still-image overlay clip
 * ([VideoClip.isImage] = true) whose image is a PNG rendered from these
 * parameters; preview, export and thumbnails therefore reuse the image
 * overlay pipeline unchanged. The parameters are kept on the clip
 * ([VideoClip.textOverlay]) so the text can be edited and re-rendered.
 *
 * @property text The text (may contain line breaks)
 * @property sizeLevel Index into [SIZES_PX] (0 = small … 3 = very large)
 * @property colorArgb Text color (ARGB), one of [COLORS] by default
 * @property background Draw a semi-transparent dark bar behind the text
 */
data class TextOverlay(
    val text: String = "",
    val sizeLevel: Int = DEFAULT_SIZE_LEVEL,
    val colorArgb: Long = COLORS.first(),
    val background: Boolean = true,
) : Serializable {

    /** Font size in pixels at [REFERENCE_WIDTH]. */
    val fontSizePx: Float
        get() = SIZES_PX[sizeLevel.coerceIn(0, SIZES_PX.lastIndex)]

    /** Short display name for the timeline (first line, max 30 chars). */
    val displayName: String
        get() = text.trim().lineSequence().firstOrNull()?.trim().orEmpty()
            .let { if (it.length > 30) it.take(29) + "…" else it }
            .ifBlank { "Text" }

    /** Vertical placement presets for the text. */
    enum class Position(val posY: Float) {
        TOP(0.12f),
        CENTER(0.5f),
        BOTTOM(0.88f);

        companion object {
            /** Preset matching [posY] (within a small tolerance), or null. */
            fun fromPosY(posY: Float): Position? =
                values().firstOrNull { kotlin.math.abs(it.posY - posY) < 0.01f }
        }
    }

    companion object {
        /**
         * Reference frame width the text is laid out for: a bitmap rendered
         * [REFERENCE_WIDTH] px wide covers the whole base frame width, so the
         * text looks the same at every export resolution.
         */
        const val REFERENCE_WIDTH = 1920

        /** Maximum line width before wrapping, in reference pixels. */
        const val MAX_LINE_WIDTH = 1700

        const val DEFAULT_SIZE_LEVEL = 1

        /** Font sizes (reference pixels) for small / medium / large / very large. */
        val SIZES_PX = floatArrayOf(48f, 72f, 110f, 160f)

        /** Color palette: white, black, yellow, red, blue, green. */
        val COLORS = listOf(
            0xFFFFFFFF,
            0xFF000000,
            0xFFFFD600,
            0xFFE53935,
            0xFF1E88E5,
            0xFF43A047,
        )

        /** Overlay scale (fraction of the base frame width) for a rendered bitmap. */
        fun overlayScaleFor(bitmapWidth: Int): Float =
            (bitmapWidth.toFloat() / REFERENCE_WIDTH)
                .coerceIn(VideoClip.MIN_OVERLAY_SCALE, VideoClip.MAX_OVERLAY_SCALE)

        /**
         * ID of the first overlay track that is free in [startMs, endMs), or
         * null when every overlay track has a clip in that range (a new track
         * is needed then).
         */
        fun findFreeOverlayTrack(project: Project, startMs: Long, endMs: Long): Int? =
            project.overlayVideoTracks.firstOrNull { track ->
                track.clips.none { it.timelineStartMs < endMs && it.timelineEndMs > startMs }
            }?.id
    }
}
