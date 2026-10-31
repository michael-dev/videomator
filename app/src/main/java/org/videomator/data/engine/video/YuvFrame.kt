package org.videomator.data.engine.video

/**
 * A raw video frame in I420-like layout: one full-resolution luma (Y) plane
 * and two quarter-resolution chroma (U, V) planes.
 *
 * This is a pure data holder (no Android dependencies) so the frame
 * transforms in [YuvTransform] can be unit-tested on the JVM.
 *
 * @property width Frame width in pixels (even)
 * @property height Frame height in pixels (even)
 * @property y Luma plane, row-major with [rowStrideY] bytes per row
 * @property u U chroma plane with [rowStrideU] bytes per row and [pixelStrideU] bytes per pixel
 * @property v V chroma plane with [rowStrideV] bytes per row and [pixelStrideV] bytes per pixel
 */
class YuvFrame(
    val width: Int,
    val height: Int,
    val y: ByteArray,
    val u: ByteArray,
    val v: ByteArray,
    val rowStrideY: Int = width,
    val rowStrideU: Int = chromaWidth(width),
    val rowStrideV: Int = chromaWidth(width),
    val pixelStrideU: Int = 1,
    val pixelStrideV: Int = 1,
) {
    val chromaWidth: Int get() = YuvFrame.chromaWidth(width)
    val chromaHeight: Int get() = YuvFrame.chromaHeight(height)

    /** Luma value at (x, y). */
    fun lumaAt(x: Int, y: Int): Int =
        this.y[y * rowStrideY + x].toInt() and 0xFF

    /** U value at chroma coords (cx, cy). */
    fun chromaUAt(cx: Int, cy: Int): Int =
        u[cy * rowStrideU + cx * pixelStrideU].toInt() and 0xFF

    /** V value at chroma coords (cx, cy). */
    fun chromaVAt(cx: Int, cy: Int): Int =
        v[cy * rowStrideV + cx * pixelStrideV].toInt() and 0xFF

    companion object {
        fun chromaWidth(width: Int): Int = (width + 1) / 2
        fun chromaHeight(height: Int): Int = (height + 1) / 2

        /** Rounds down to the nearest even value (YUV420 needs even dimensions). */
        fun even(value: Int): Int = value and 0xFFFFFFFE.toInt()

        /**
         * Creates a solid-color frame (used for black frames and gaps).
         *
         * @param luma Luma value (16 = black, 235 = broadcast black)
         * @param chromaU U value (128 = neutral)
         * @param chromaV V value (128 = neutral)
         */
        fun solid(
            width: Int,
            height: Int,
            luma: Int = 16,
            chromaU: Int = 128,
            chromaV: Int = 128,
        ): YuvFrame {
            val w = even(width).coerceAtLeast(2)
            val h = even(height).coerceAtLeast(2)
            val cw = chromaWidth(w)
            val ch = chromaHeight(h)
            return YuvFrame(
                width = w,
                height = h,
                y = ByteArray(w * h).apply { java.util.Arrays.fill(this, luma.toByte()) },
                u = ByteArray(cw * ch).apply { java.util.Arrays.fill(this, chromaU.toByte()) },
                v = ByteArray(cw * ch).apply { java.util.Arrays.fill(this, chromaV.toByte()) },
            )
        }

        /**
         * Creates a tightly packed I420 copy (Y plane, then U, then V,
         * no padding) — the layout most hardware encoders accept.
         */
        fun packI420(src: YuvFrame): ByteArray {
            val w = src.width
            val h = src.height
            val cw = src.chromaWidth
            val ch = src.chromaHeight
            val out = ByteArray(w * h + 2 * cw * ch)
            var o = 0
            for (row in 0 until h) {
                val srcRow = row * src.rowStrideY
                System.arraycopy(src.y, srcRow, out, o, w)
                o += w
            }
            for (row in 0 until ch) {
                val srcRow = row * src.rowStrideU
                var x = 0
                while (x < cw) {
                    out[o++] = src.u[srcRow + x * src.pixelStrideU]
                    x++
                }
            }
            for (row in 0 until ch) {
                val srcRow = row * src.rowStrideV
                var x = 0
                while (x < cw) {
                    out[o++] = src.v[srcRow + x * src.pixelStrideV]
                    x++
                }
            }
            return out
        }
    }
}
