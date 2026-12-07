package org.videomator.domain.model.video

/**
 * Pure helpers for photo clips on the base video track (slideshow):
 * default durations, output size of photo-only projects, letterbox fitting
 * and the optional slow zoom ("Ken Burns" effect).
 *
 * No Android dependencies, so the math is unit-tested on the JVM.
 */
object Slideshow {

    /** Default timeline duration of a photo added to the base track. */
    const val DEFAULT_SLIDE_DURATION_MS = 4000L

    /**
     * Source length given to base-track photos: a still image has no
     * intrinsic duration, so a long virtual source lets the right trim
     * handle extend the photo freely (up to 10 minutes).
     */
    const val MAX_SLIDE_SOURCE_MS = 600_000L

    /** Zoom reached at the end of a photo with the zoom effect enabled. */
    const val KEN_BURNS_MAX_ZOOM = 1.12f

    /** Long edge / short edge of the default output for photo-led projects (1080p). */
    const val DEFAULT_LONG_EDGE = 1920
    const val DEFAULT_SHORT_EDGE = 1080

    /**
     * Zoom factor of the slow zoom at [relativeMs] into a clip lasting
     * [totalMs] on the timeline: 1.0 at the start, [KEN_BURNS_MAX_ZOOM] at
     * the end, linear in between.
     */
    fun kenBurnsZoom(relativeMs: Long, totalMs: Long): Float {
        if (totalMs <= 0L) return 1f
        val p = (relativeMs.toFloat() / totalMs).coerceIn(0f, 1f)
        return 1f + (KEN_BURNS_MAX_ZOOM - 1f) * p
    }

    /**
     * Output size for a project whose first base clip is a photo of
     * [displayWidth] x [displayHeight] (after EXIF/user rotation): Full HD,
     * portrait when the photo is portrait, landscape otherwise.
     */
    fun defaultOutputSize(displayWidth: Int, displayHeight: Int): Pair<Int, Int> {
        val portrait = displayWidth > 0 && displayHeight > displayWidth
        return if (portrait) {
            DEFAULT_SHORT_EDGE to DEFAULT_LONG_EDGE
        } else {
            DEFAULT_LONG_EDGE to DEFAULT_SHORT_EDGE
        }
    }

    /**
     * Rectangle (x, y, width, height) of a [srcW] x [srcH] picture fitted
     * into a [dstW] x [dstH] frame keeping its aspect ratio, centered
     * (black bars on the remaining sides). All values are even, as needed
     * by YUV 4:2:0 frames.
     */
    fun fitRect(srcW: Int, srcH: Int, dstW: Int, dstH: Int): IntArray {
        if (srcW <= 0 || srcH <= 0 || dstW <= 0 || dstH <= 0) {
            return intArrayOf(0, 0, even(dstW), even(dstH))
        }
        val scale = minOf(dstW.toFloat() / srcW, dstH.toFloat() / srcH)
        val w = even(Math.round(srcW * scale)).coerceIn(2, even(dstW).coerceAtLeast(2))
        val h = even(Math.round(srcH * scale)).coerceIn(2, even(dstH).coerceAtLeast(2))
        val x = even((dstW - w) / 2).coerceAtLeast(0)
        val y = even((dstH - h) / 2).coerceAtLeast(0)
        return intArrayOf(x, y, w, h)
    }

    /**
     * Centered window (x, y, width, height) of a [srcW] x [srcH] picture
     * that shows it zoomed in by [zoom] (>= 1). Values are even.
     */
    fun zoomWindow(srcW: Int, srcH: Int, zoom: Float): IntArray {
        val z = zoom.coerceAtLeast(1f)
        val w = even((srcW / z).toInt()).coerceIn(2, even(srcW).coerceAtLeast(2))
        val h = even((srcH / z).toInt()).coerceIn(2, even(srcH).coerceAtLeast(2))
        val x = even((srcW - w) / 2).coerceAtLeast(0)
        val y = even((srcH - h) / 2).coerceAtLeast(0)
        return intArrayOf(x, y, w, h)
    }

    private fun even(v: Int): Int = v and 0xFFFFFFFE.toInt()
}
