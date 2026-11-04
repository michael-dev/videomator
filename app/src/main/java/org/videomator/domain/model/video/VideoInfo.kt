package org.videomator.domain.model.video

import java.io.Serializable

/**
 * Information about a video file, probed with platform APIs
 * (MediaMetadataRetriever).
 */
data class VideoFileInfo(
    val path: String,
    val name: String,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val fps: Float,
    val rotation: Int,
    val hasAudio: Boolean,
    val sizeBytes: Long,
    val mimeType: String? = null,
    val videoBitRate: Long = 0L,
    val audioBitRate: Long = 0L,
) : Serializable {

    val durationSec: Double
        get() = durationMs / 1000.0

    /** Formatted duration string (m:ss). */
    val formattedDuration: String
        get() {
            val seconds = durationMs / 1000
            val minutes = seconds / 60
            val remainingSeconds = seconds % 60
            return String.format("%d:%02d", minutes, remainingSeconds)
        }

    val sizeMB: Double
        get() = sizeBytes / (1024.0 * 1024.0)

    /** True when the rotation metadata swaps width and height. */
    val swapsDimensions: Boolean
        get() = rotation == 90 || rotation == 270

    /** Display width/height after applying the rotation metadata. */
    val displayWidth: Int
        get() = if (swapsDimensions) height else width

    val displayHeight: Int
        get() = if (swapsDimensions) width else height

    /** Megapixels, useful to pick encoding bitrates. */
    val megapixels: Double
        get() = (displayWidth * displayHeight) / 1_000_000.0
}

/**
 * Output resolution of a video project.
 */
data class VideoResolution(
    val width: Int,
    val height: Int,
) : Serializable {
    companion object {
        val HD_720 = VideoResolution(1280, 720)
        val HD_1080 = VideoResolution(1920, 1080)
        val HD_1440 = VideoResolution(2560, 1440)
        val UHD_4K = VideoResolution(3840, 2160)

        val ALL = listOf(HD_720, HD_1080, HD_1440, UHD_4K)

        /** Picks the standard resolution closest to (but not above) the given size. */
        fun closestTo(width: Int, height: Int): VideoResolution {
            val target = width.toLong() * height
            return ALL.minByOrNull { kotlin.math.abs(it.width.toLong() * it.height - target) }
                ?: HD_1080
        }
    }
}

