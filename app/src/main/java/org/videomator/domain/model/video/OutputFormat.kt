package org.videomator.domain.model.video

import org.videomator.domain.model.audio.Project
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Picture format of the exported video.
 *
 * [AUTO] follows the first base-track clip (the original behavior); the
 * other values force a fixed frame shape. Clips with a different shape are
 * fitted into the frame with black bars (letterbox / pillarbox).
 */
enum class AspectRatio(val ratioW: Int, val ratioH: Int) {
    AUTO(0, 0),
    LANDSCAPE_16_9(16, 9),
    PORTRAIT_9_16(9, 16),
    SQUARE_1_1(1, 1),
}

/** A centered placement rectangle inside an output frame (all values even). */
data class FitRect(val left: Int, val top: Int, val width: Int, val height: Int)

/**
 * Pure output-size math (no Android dependencies, unit-tested on the JVM).
 *
 * The resolution tier chosen in the project settings (720p, 1080p, ...) is
 * interpreted as the length of the **shorter** edge, so "1080p" means
 * 1920×1080 in landscape, 1080×1920 in portrait and 1080×1080 for square.
 */
object OutputSize {
    /** Fallback size when the first clip's size is unknown (matches VideoRenderSpec). */
    const val DEFAULT_WIDTH = 1280
    const val DEFAULT_HEIGHT = 720

    /** Long-edge cap for AUTO without an explicit tier (mobile-friendly 1080p). */
    const val AUTO_MAX_LONG_EDGE = 1920

    /** Short-edge tiers used for encoder fallbacks, largest first. */
    val SHORT_EDGE_TIERS = listOf(2160, 1440, 1080, 720, 480, 360)

    /** Rounds down to an even value, at least 2 (YUV420 needs even sizes). */
    fun even(value: Int): Int = (value and 1.inv()).coerceAtLeast(2)

    /** Short edge of a stored [VideoResolution] (stored as landscape presets). */
    fun shortEdgeOf(resolution: VideoResolution?): Int? =
        resolution?.let { min(it.width, it.height) }?.takeIf { it > 0 }

    /**
     * Computes the export frame size.
     *
     * @param aspect Requested picture format
     * @param shortEdge Resolution tier as short-edge length (null = automatic)
     * @param srcW Display width of the first base clip (0 = unknown)
     * @param srcH Display height of the first base clip (0 = unknown)
     */
    fun compute(aspect: AspectRatio, shortEdge: Int?, srcW: Int, srcH: Int): VideoResolution {
        if (aspect == AspectRatio.AUTO) {
            val known = srcW > 0 && srcH > 0
            val w = if (known) srcW else DEFAULT_WIDTH
            val h = if (known) srcH else DEFAULT_HEIGHT
            val scale = if (shortEdge != null && shortEdge > 0) {
                shortEdge.toDouble() / min(w, h)
            } else {
                min(1.0, AUTO_MAX_LONG_EDGE.toDouble() / max(w, h))
            }
            return VideoResolution(even((w * scale).roundToInt()), even((h * scale).roundToInt()))
        }
        val s = even(shortEdge?.takeIf { it > 0 } ?: 1080)
        val rw = aspect.ratioW
        val rh = aspect.ratioH
        val long = even((s.toDouble() * max(rw, rh) / min(rw, rh)).roundToInt())
        return when {
            rw > rh -> VideoResolution(long, s)
            rw < rh -> VideoResolution(s, long)
            else -> VideoResolution(s, s)
        }
    }

    /**
     * Candidate sizes for the encoder, best first: [size] itself, then the
     * same shape at each smaller short-edge tier. Used when a device encoder
     * cannot handle the requested size (e.g. 1080×1920 on some older chips).
     */
    fun fallbacks(size: VideoResolution): List<VideoResolution> {
        val short = min(size.width, size.height)
        val result = mutableListOf(size)
        for (tier in SHORT_EDGE_TIERS) {
            if (tier >= short) continue
            val scale = tier.toDouble() / short
            val candidate = VideoResolution(
                even((size.width * scale).roundToInt()),
                even((size.height * scale).roundToInt()),
            )
            if (candidate !in result) result.add(candidate)
        }
        return result
    }

    /**
     * Largest rectangle with the source aspect that fits into the destination,
     * centered (black bars on the remaining sides). Sizes and offsets are even
     * so the chroma planes stay aligned.
     */
    fun fitRect(srcW: Int, srcH: Int, dstW: Int, dstH: Int): FitRect {
        if (srcW <= 0 || srcH <= 0) return FitRect(0, 0, dstW, dstH)
        // Compare aspects in integer math to avoid float noise
        val w: Int
        val h: Int
        if (srcW.toLong() * dstH >= srcH.toLong() * dstW) {
            // Source is wider: full width, bars top/bottom
            w = dstW
            h = (dstW.toLong() * srcH / srcW).toInt()
        } else {
            // Source is taller: full height, bars left/right
            h = dstH
            w = (dstH.toLong() * srcW / srcH).toInt()
        }
        val fw = even(w).coerceAtMost(dstW)
        val fh = even(h).coerceAtMost(dstH)
        // Treat near-equal shapes (rounding, odd source sizes) as full-frame:
        // thin bars of < 1 % look like a glitch, a tiny stretch is invisible
        val outW = if (dstW - fw <= max(2, dstW / 100)) dstW else fw
        val outH = if (dstH - fh <= max(2, dstH / 100)) dstH else fh
        val left = ((dstW - outW) / 2) and 1.inv()
        val top = ((dstH - outH) / 2) and 1.inv()
        return FitRect(left, top, outW, outH)
    }
}

/** The project's picture format; unknown/missing values (old projects) mean AUTO. */
val Project.effectiveAspectRatio: AspectRatio
    get() = aspectRatio ?: AspectRatio.AUTO

/**
 * The export frame size of this project: picture format + resolution tier,
 * with AUTO following the first base-track clip.
 */
fun Project.outputResolution(): VideoResolution {
    val first = baseVideoTrack?.clips?.firstOrNull()
    // Photo-led project (slideshow) in AUTO: 16:9 / 9:16 in the photo's
    // orientation instead of the photo's own (often 4:3) shape.
    if (first?.isImage == true && effectiveAspectRatio == AspectRatio.AUTO) {
        val portrait = first.displayWidth > 0 && first.displayHeight > first.displayWidth
        return OutputSize.compute(
            if (portrait) AspectRatio.PORTRAIT_9_16 else AspectRatio.LANDSCAPE_16_9,
            OutputSize.shortEdgeOf(resolution),
            0,
            0,
        )
    }
    return OutputSize.compute(
        effectiveAspectRatio,
        OutputSize.shortEdgeOf(resolution),
        first?.displayWidth ?: 0,
        first?.displayHeight ?: 0,
    )
}
