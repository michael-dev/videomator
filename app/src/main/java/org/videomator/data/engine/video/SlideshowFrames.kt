package org.videomator.data.engine.video

import org.videomator.domain.model.video.Slideshow
import org.videomator.domain.model.video.VideoClip

/**
 * Renders photo clips of the base video track for the export: the photo is
 * transformed like any clip (rotation, flips, crop, color), fitted into the
 * output frame with black bars (no stretching), optionally zoomed slowly
 * (Ken Burns) and faded.
 *
 * A photo looks the same for its whole duration, so the expensive part
 * (transform of the full-size decoded image and the fit to the output size)
 * is cached; per frame only the fade (and the zoom, when enabled) is
 * applied. The cache keeps only a few entries to bound memory.
 */
class SlideshowFrames {

    private val cache = object : LinkedHashMap<String, YuvFrame>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, YuvFrame>?): Boolean =
            size > MAX_ENTRIES
    }

    /**
     * Output frame of the base-track photo [clip] at timeline time [tMs].
     *
     * @param raw Supplies the decoded (untransformed) photo, called on a cache miss
     */
    @Synchronized
    fun baseImageFrame(
        clip: VideoClip,
        tMs: Long,
        outW: Int,
        outH: Int,
        raw: () -> YuvFrame?,
    ): YuvFrame? {
        val key = cacheKey(clip, outW, outH)
        val transformed = cache["$key|t"] ?: run {
            val src = raw() ?: return null
            YuvTransform.applyClipTransform(
                src, clip.totalRotation,
                clip.flipHorizontal, clip.flipVertical,
                clip.cropX, clip.cropY, clip.cropW, clip.cropH,
                clip.brightness, clip.contrast, clip.saturation,
                fadeGain = 1f,
            ).also { cache["$key|t"] = it }
        }
        val relativeMs = tMs - clip.offsetMs
        val fitted = if (clip.kenBurns) {
            val zoom = Slideshow.kenBurnsZoom(relativeMs, clip.timelineDurationMs)
            fitInto(zoomCenter(transformed, zoom), outW, outH)
        } else {
            cache["$key|fit"] ?: fitInto(transformed, outW, outH).also { cache["$key|fit"] = it }
        }
        val gain = clip.fadeGainAt(relativeMs, clip.timelineDurationMs)
        return if (gain < 1f) YuvTransform.applyGain(fitted, gain) else fitted
    }

    private fun cacheKey(clip: VideoClip, outW: Int, outH: Int): String =
        listOf(
            clip.uri, clip.totalRotation, clip.flipHorizontal, clip.flipVertical,
            clip.cropX, clip.cropY, clip.cropW, clip.cropH,
            clip.brightness, clip.contrast, clip.saturation, outW, outH,
        ).joinToString("|")

    companion object {
        private const val MAX_ENTRIES = 4

        /**
         * Scales [src] to fit into an [outW] x [outH] frame keeping its
         * aspect ratio, centered on black.
         */
        fun fitInto(src: YuvFrame, outW: Int, outH: Int): YuvFrame {
            val r = Slideshow.fitRect(src.width, src.height, outW, outH)
            val scaled = YuvTransform.scale(src, r[2], r[3])
            val canvas = YuvFrame.solid(outW, outH)
            if (scaled.width == canvas.width && scaled.height == canvas.height) return scaled
            return paste(canvas, scaled, r[0], r[1])
        }

        /** Centered crop of [src] showing it zoomed in by [zoom] (1 = unchanged). */
        fun zoomCenter(src: YuvFrame, zoom: Float): YuvFrame {
            if (zoom <= 1.0001f) return src
            val w = Slideshow.zoomWindow(src.width, src.height, zoom)
            return YuvTransform.crop(src, w[0], w[1], w[2], w[3])
        }

        /**
         * Copies [img] into the tightly packed [canvas] at the even position
         * ([x], [y]); parts outside the canvas are clipped.
         */
        fun paste(canvas: YuvFrame, img: YuvFrame, x: Int, y: Int): YuvFrame {
            val ox = x and 0xFFFFFFFE.toInt()
            val oy = y and 0xFFFFFFFE.toInt()
            val w = minOf(img.width, canvas.width - ox)
            val h = minOf(img.height, canvas.height - oy)
            if (w <= 0 || h <= 0) return canvas
            for (row in 0 until h) {
                System.arraycopy(
                    img.y, row * img.rowStrideY,
                    canvas.y, (oy + row) * canvas.width + ox,
                    w,
                )
            }
            val cw = YuvFrame.chromaWidth(w)
            val ch = YuvFrame.chromaHeight(h)
            val ccw = canvas.chromaWidth
            val ocx = ox / 2
            val ocy = oy / 2
            for (row in 0 until ch) {
                for (cx in 0 until cw) {
                    val dst = (ocy + row) * ccw + ocx + cx
                    canvas.u[dst] = img.u[row * img.rowStrideU + cx * img.pixelStrideU]
                    canvas.v[dst] = img.v[row * img.rowStrideV + cx * img.pixelStrideV]
                }
            }
            return canvas
        }
    }
}
