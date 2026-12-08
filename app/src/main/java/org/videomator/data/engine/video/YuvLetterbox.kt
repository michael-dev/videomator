package org.videomator.data.engine.video

import org.videomator.domain.model.video.OutputSize

/**
 * Fits a frame into an output size while keeping its aspect ratio:
 * the frame is scaled to the largest centered rectangle that fits and the
 * remaining area is filled black (letterbox / pillarbox). Replaces the old
 * stretch-to-output scaling, which distorted clips whose shape differed
 * from the export format (e.g. a portrait phone video in a 16:9 export).
 *
 * Pure JVM code (no Android dependencies), unit-tested.
 */
object YuvLetterbox {

    fun fit(src: YuvFrame, outW: Int, outH: Int): YuvFrame {
        val w = YuvFrame.even(outW).coerceAtLeast(2)
        val h = YuvFrame.even(outH).coerceAtLeast(2)
        val rect = OutputSize.fitRect(src.width, src.height, w, h)
        if (rect.width == w && rect.height == h) {
            return YuvTransform.scale(src, w, h)
        }
        val scaled = YuvTransform.scale(src, rect.width, rect.height)
        val out = YuvFrame.solid(w, h)
        // Luma
        for (row in 0 until scaled.height) {
            val srcRow = row * scaled.rowStrideY
            val dstRow = (rect.top + row) * out.rowStrideY + rect.left
            System.arraycopy(scaled.y, srcRow, out.y, dstRow, scaled.width)
        }
        // Chroma (half resolution; rect offsets are even)
        val cLeft = rect.left / 2
        val cTop = rect.top / 2
        val cw = scaled.chromaWidth
        val ch = scaled.chromaHeight
        for (row in 0 until ch) {
            val dstRow = (cTop + row) * out.rowStrideU + cLeft
            val srcRowU = row * scaled.rowStrideU
            val srcRowV = row * scaled.rowStrideV
            for (col in 0 until cw) {
                out.u[dstRow + col] = scaled.u[srcRowU + col * scaled.pixelStrideU]
                out.v[dstRow + col] = scaled.v[srcRowV + col * scaled.pixelStrideV]
            }
        }
        return out
    }
}
