package org.videomator.data.engine.video

import kotlin.math.roundToInt

/**
 * Pure YUV (I420-like) frame transforms used by the video render pipeline.
 *
 * Everything here is plain Kotlin operating on [YuvFrame] planes — no
 * Android dependencies — so the whole transform chain is unit-testable
 * on the JVM.
 *
 * Conventions:
 * - Rotations are clockwise: 90, 180, 270 degrees.
 * - Crops are in source pixels; results are even-aligned (YUV420).
 * - Color adjustments: brightness in -1..1 (luma offset), contrast and
 *   saturation as multipliers (1.0 = unchanged).
 */
object YuvTransform {

    // ------------------------------------------------------------------
    // Geometry
    // ------------------------------------------------------------------

    /** Crops the frame to the given pixel window (even-aligned). */
    fun crop(src: YuvFrame, x: Int, y: Int, width: Int, height: Int): YuvFrame {
        val w = YuvFrame.even(width.coerceAtMost(src.width - x.coerceAtLeast(0)))
            .coerceAtLeast(2)
        val h = YuvFrame.even(height.coerceAtMost(src.height - y.coerceAtLeast(0)))
            .coerceAtLeast(2)
        val ox = x.coerceIn(0, src.width - w)
        val oy = y.coerceIn(0, src.height - h)
        val cw = YuvFrame.chromaWidth(w)
        val ch = YuvFrame.chromaHeight(h)

        val yOut = ByteArray(w * h)
        val uOut = ByteArray(cw * ch)
        val vOut = ByteArray(cw * ch)

        for (row in 0 until h) {
            System.arraycopy(src.y, (oy + row) * src.rowStrideY + ox, yOut, row * w, w)
        }
        val ocx = ox / 2
        val ocy = oy / 2
        for (row in 0 until ch) {
            var sx = ocx * src.pixelStrideU
            val srcRow = (ocy + row) * src.rowStrideU
            var dx = row * cw
            var cx = 0
            while (cx < cw) {
                uOut[dx++] = src.u[srcRow + sx]
                sx += src.pixelStrideU
                cx++
            }
        }
        for (row in 0 until ch) {
            var sx = ocx * src.pixelStrideV
            val srcRow = (ocy + row) * src.rowStrideV
            var dx = row * cw
            var cx = 0
            while (cx < cw) {
                vOut[dx++] = src.v[srcRow + sx]
                sx += src.pixelStrideV
                cx++
            }
        }
        return YuvFrame(w, h, yOut, uOut, vOut)
    }

    /** Scales the frame to the given size with bilinear interpolation. */
    fun scale(src: YuvFrame, width: Int, height: Int): YuvFrame {
        val w = YuvFrame.even(width).coerceAtLeast(2)
        val h = YuvFrame.even(height).coerceAtLeast(2)
        if (w == src.width && h == src.height) return src

        val yOut = ByteArray(w * h)
        val cw = YuvFrame.chromaWidth(w)
        val ch = YuvFrame.chromaHeight(h)
        val uOut = ByteArray(cw * ch)
        val vOut = ByteArray(cw * ch)

        bilinearPlane(
            src = src.y, srcRowStride = src.rowStrideY, srcPixelStride = 1,
            dst = yOut, dstW = w, dstH = h,
            table = scaleTable(src.width, src.height, w, h),
        )
        bilinearPlane(
            src = src.u, srcRowStride = src.rowStrideU, srcPixelStride = src.pixelStrideU,
            dst = uOut, dstW = cw, dstH = ch,
            table = scaleTable(src.chromaWidth, src.chromaHeight, cw, ch),
        )
        bilinearPlane(
            src = src.v, srcRowStride = src.rowStrideV, srcPixelStride = src.pixelStrideV,
            dst = vOut, dstW = cw, dstH = ch,
            table = scaleTable(src.chromaWidth, src.chromaHeight, cw, ch),
        )
        return YuvFrame(w, h, yOut, uOut, vOut)
    }

    /**
     * Bilinear resampling of a single plane into a tightly packed output,
     * using cached 16.16 fixed-point coefficient tables (the per-axis source
     * positions and weights depend only on the size pair, so they are computed
     * once and reused across frames — the per-pixel loop stays integer-only).
     */
    private fun bilinearPlane(
        src: ByteArray,
        srcRowStride: Int,
        srcPixelStride: Int,
        dst: ByteArray,
        dstW: Int,
        dstH: Int,
        table: ScaleTable,
    ) {
        for (dy in 0 until dstH) {
            // Sample at the source pixel centers (standard bilinear)
            val row0 = table.y0[dy] * srcRowStride
            val row1 = table.y1[dy] * srcRowStride
            val fy = table.fy[dy]
            val dstRow = dy * dstW
            for (dx in 0 until dstW) {
                val xa = table.x0[dx] * srcPixelStride
                val xb = table.x1[dx] * srcPixelStride
                val fx = table.fx[dx]
                val p00 = src[row0 + xa].toInt() and 0xFF
                val p10 = src[row0 + xb].toInt() and 0xFF
                val p01 = src[row1 + xa].toInt() and 0xFF
                val p11 = src[row1 + xb].toInt() and 0xFF
                val top = p00 + ((p10 - p00) * fx shr 16)
                val bottom = p01 + ((p11 - p01) * fx shr 16)
                dst[dstRow + dx] = (top + ((bottom - top) * fy shr 16)).toByte()
            }
        }
    }

    /** 16.16 fixed-point bilinear coefficients for one (src, dst) size pair. */
    private class ScaleTable(dstW: Int, dstH: Int, srcW: Int, srcH: Int) {
        val x0 = IntArray(dstW); val x1 = IntArray(dstW); val fx = IntArray(dstW)
        val y0 = IntArray(dstH); val y1 = IntArray(dstH); val fy = IntArray(dstH)
        init {
            val xRatio = srcW.toFloat() / dstW
            for (dx in 0 until dstW) {
                val sx = (dx + 0.5f) * xRatio - 0.5f
                val a = sx.toInt().coerceIn(0, srcW - 1)
                x0[dx] = a
                x1[dx] = (a + 1).coerceIn(0, srcW - 1)
                fx[dx] = ((sx - a).coerceIn(0f, 1f) * 65536f).toInt()
            }
            val yRatio = srcH.toFloat() / dstH
            for (dy in 0 until dstH) {
                val sy = (dy + 0.5f) * yRatio - 0.5f
                val a = sy.toInt().coerceIn(0, srcH - 1)
                y0[dy] = a
                y1[dy] = (a + 1).coerceIn(0, srcH - 1)
                fy[dy] = ((sy - a).coerceIn(0f, 1f) * 65536f).toInt()
            }
        }
    }

    private val scaleTables = HashMap<Long, ScaleTable>()

    private fun scaleTable(srcW: Int, srcH: Int, dstW: Int, dstH: Int): ScaleTable {
        val key = (srcW.toLong() shl 48) or (srcH.toLong() shl 32) or
            (dstW.toLong() shl 16) or dstH.toLong()
        return synchronized(scaleTables) {
            scaleTables.getOrPut(key) { ScaleTable(dstW, dstH, srcW, srcH) }
        }
    }

    /** Rotates the frame clockwise by [degrees] (0, 90, 180 or 270). */
    fun rotate(src: YuvFrame, degrees: Int): YuvFrame {
        val normalized = ((degrees % 360) + 360) % 360
        return when (normalized) {
            0 -> src
            90 -> rotate90cw(src)
            180 -> rotate180(src)
            270 -> rotate270cw(src)
            else -> src
        }
    }

    /** 90 degrees clockwise: dst(H-1-y, x) = src(x, y). */
    fun rotate90cw(src: YuvFrame): YuvFrame {
        val (yOut, w, h) = rotatePlane90cw(src.y, src.width, src.height, src.rowStrideY, 1)
        val (uOut, cw, ch) = rotatePlane90cw(src.u, src.chromaWidth, src.chromaHeight, src.rowStrideU, src.pixelStrideU)
        val (vOut, _, _) = rotatePlane90cw(src.v, src.chromaWidth, src.chromaHeight, src.rowStrideV, src.pixelStrideV)
        return YuvFrame(w, h, yOut, uOut, vOut, rowStrideU = cw, rowStrideV = cw)
    }

    /** 180 degrees: dst(W-1-x, H-1-y) = src(x, y). */
    fun rotate180(src: YuvFrame): YuvFrame {
        val yOut = rotatePlane180(src.y, src.width, src.height, src.rowStrideY, 1)
        val uOut = rotatePlane180(src.u, src.chromaWidth, src.chromaHeight, src.rowStrideU, src.pixelStrideU)
        val vOut = rotatePlane180(src.v, src.chromaWidth, src.chromaHeight, src.rowStrideV, src.pixelStrideV)
        return YuvFrame(src.width, src.height, yOut, uOut, vOut)
    }

    /** 270 degrees clockwise (= 90 CCW): dst(y, W-1-x) = src(x, y). */
    fun rotate270cw(src: YuvFrame): YuvFrame {
        val (yOut, w, h) = rotatePlane270cw(src.y, src.width, src.height, src.rowStrideY, 1)
        val (uOut, cw, ch) = rotatePlane270cw(src.u, src.chromaWidth, src.chromaHeight, src.rowStrideU, src.pixelStrideU)
        val (vOut, _, _) = rotatePlane270cw(src.v, src.chromaWidth, src.chromaHeight, src.rowStrideV, src.pixelStrideV)
        return YuvFrame(w, h, yOut, uOut, vOut, rowStrideU = cw, rowStrideV = cw)
    }

    private fun rotatePlane90cw(
        src: ByteArray, srcW: Int, srcH: Int, rowStride: Int, pixelStride: Int,
    ): Triple<ByteArray, Int, Int> {
        val dstW = srcH
        val dstH = srcW
        val dst = ByteArray(dstW * dstH)
        for (y in 0 until srcH) {
            for (x in 0 until srcW) {
                val v = src[y * rowStride + x * pixelStride]
                dst[x * dstW + (dstW - 1 - y)] = v
            }
        }
        return Triple(dst, dstW, dstH)
    }

    private fun rotatePlane180(
        src: ByteArray, srcW: Int, srcH: Int, rowStride: Int, pixelStride: Int,
    ): ByteArray {
        val dst = ByteArray(srcW * srcH)
        for (y in 0 until srcH) {
            for (x in 0 until srcW) {
                dst[(srcH - 1 - y) * srcW + (srcW - 1 - x)] =
                    src[y * rowStride + x * pixelStride]
            }
        }
        return dst
    }

    private fun rotatePlane270cw(
        src: ByteArray, srcW: Int, srcH: Int, rowStride: Int, pixelStride: Int,
    ): Triple<ByteArray, Int, Int> {
        val dstW = srcH
        val dstH = srcW
        val dst = ByteArray(dstW * dstH)
        for (y in 0 until srcH) {
            for (x in 0 until srcW) {
                val v = src[y * rowStride + x * pixelStride]
                dst[(dstH - 1 - x) * dstW + y] = v
            }
        }
        return Triple(dst, dstW, dstH)
    }

    /** Mirrors the frame horizontally (left-right). */
    fun flipHorizontal(src: YuvFrame): YuvFrame {
        val yOut = flipPlaneHorizontal(src.y, src.width, src.height, src.rowStrideY, 1)
        val uOut = flipPlaneHorizontal(src.u, src.chromaWidth, src.chromaHeight, src.rowStrideU, src.pixelStrideU)
        val vOut = flipPlaneHorizontal(src.v, src.chromaWidth, src.chromaHeight, src.rowStrideV, src.pixelStrideV)
        return YuvFrame(src.width, src.height, yOut, uOut, vOut)
    }

    /** Mirrors the frame vertically (top-bottom). */
    fun flipVertical(src: YuvFrame): YuvFrame {
        val yOut = flipPlaneVertical(src.y, src.width, src.height, src.rowStrideY, 1)
        val uOut = flipPlaneVertical(src.u, src.chromaWidth, src.chromaHeight, src.rowStrideU, src.pixelStrideU)
        val vOut = flipPlaneVertical(src.v, src.chromaWidth, src.chromaHeight, src.rowStrideV, src.pixelStrideV)
        return YuvFrame(src.width, src.height, yOut, uOut, vOut)
    }

    private fun flipPlaneHorizontal(
        src: ByteArray, w: Int, h: Int, rowStride: Int, pixelStride: Int,
    ): ByteArray {
        val dst = ByteArray(w * h)
        for (y in 0 until h) {
            val row = y * rowStride
            val dstRow = y * w
            for (x in 0 until w) {
                dst[dstRow + x] = src[row + (w - 1 - x) * pixelStride]
            }
        }
        return dst
    }

    private fun flipPlaneVertical(
        src: ByteArray, w: Int, h: Int, rowStride: Int, pixelStride: Int,
    ): ByteArray {
        val dst = ByteArray(w * h)
        for (y in 0 until h) {
            val row = y * rowStride
            val dstRow = (h - 1 - y) * w
            for (x in 0 until w) {
                dst[dstRow + x] = src[row + x * pixelStride]
            }
        }
        return dst
    }

    // ------------------------------------------------------------------
    // Color
    // ------------------------------------------------------------------

    /**
     * Applies brightness/contrast/saturation adjustments.
     *
     * - brightness: -1..1, added as a luma offset (±128)
     * - contrast: 0..2 multiplier around mid-grey (1 = unchanged)
     * - saturation: 0..2 multiplier around neutral chroma (1 = unchanged)
     */
    fun adjustColor(
        src: YuvFrame,
        brightness: Float = 0f,
        contrast: Float = 1f,
        saturation: Float = 1f,
    ): YuvFrame {
        if (brightness == 0f && contrast == 1f && saturation == 1f) return src
        val yTable = IntArray(256)
        val lumaOffset = brightness.coerceIn(-1f, 1f) * 128f
        val c = contrast.coerceIn(0f, 2f)
        for (i in 0..255) {
            yTable[i] = ((i - 128) * c + 128 + lumaOffset).roundToInt().coerceIn(0, 255)
        }
        val cTable = IntArray(256)
        val s = saturation.coerceIn(0f, 2f)
        for (i in 0..255) {
            cTable[i] = ((i - 128) * s + 128).roundToInt().coerceIn(0, 255)
        }
        val yOut = applyTable(src.y, yTable)
        val uOut = applyTable(src.u, cTable)
        val vOut = applyTable(src.v, cTable)
        return YuvFrame(
            src.width, src.height, yOut, uOut, vOut,
            rowStrideU = src.chromaWidth, rowStrideV = src.chromaWidth,
            pixelStrideU = 1, pixelStrideV = 1,
        )
    }

    private fun applyTable(src: ByteArray, table: IntArray): ByteArray {
        val out = ByteArray(src.size)
        for (i in src.indices) {
            out[i] = table[src[i].toInt() and 0xFF].toByte()
        }
        return out
    }

    /**
     * Multiplies the frame by [gain] towards black (used for fades).
     * Luma scales towards 0, chroma towards neutral (128).
     */
    fun applyGain(src: YuvFrame, gain: Float): YuvFrame {
        val g = gain.coerceIn(0f, 1f)
        if (g >= 1f) return src
        val yOut = ByteArray(src.y.size)
        for (i in src.y.indices) {
            yOut[i] = ((src.y[i].toInt() and 0xFF) * g).roundToInt().toByte()
        }
        val uOut = ByteArray(src.u.size)
        val vOut = ByteArray(src.v.size)
        for (i in src.u.indices) {
            uOut[i] = (128 + ((src.u[i].toInt() and 0xFF) - 128) * g).roundToInt().coerceIn(0, 255).toByte()
        }
        for (i in src.v.indices) {
            vOut[i] = (128 + ((src.v[i].toInt() and 0xFF) - 128) * g).roundToInt().coerceIn(0, 255).toByte()
        }
        return YuvFrame(
            src.width, src.height, yOut, uOut, vOut,
            rowStrideU = src.chromaWidth, rowStrideV = src.chromaWidth,
            pixelStrideU = 1, pixelStrideV = 1,
        )
    }

    // ------------------------------------------------------------------
    // Compositing
    // ------------------------------------------------------------------

    /**
     * Alpha-blends two same-size frames: out = base * (1 - opacity) + overlay * opacity.
     */
    fun blend(base: YuvFrame, overlay: YuvFrame, opacity: Float): YuvFrame {
        val a = opacity.coerceIn(0f, 1f)
        if (a <= 0f) return base
        if (a >= 1f) return overlay
        val inv = 1f - a
        fun mixPlane(b: ByteArray, o: ByteArray): ByteArray {
            val out = ByteArray(b.size)
            for (i in b.indices) {
                val bv = b[i].toInt() and 0xFF
                val ov = o[i].toInt() and 0xFF
                out[i] = (bv * inv + ov * a).roundToInt().coerceIn(0, 255).toByte()
            }
            return out
        }
        return YuvFrame(
            base.width, base.height,
            mixPlane(base.y, overlay.y),
            mixPlane(base.u, overlay.u),
            mixPlane(base.v, overlay.v),
        )
    }

    /**
     * Composites [overlay] on top of [base] (picture-in-picture).
     *
     * The overlay is scaled to [scale] * base size (keeping its aspect ratio)
     * and centered at the normalized position ([posX], [posY], 0..1).
     *
     * @return A new base-sized frame with the overlay blended in.
     */
    fun placeOverlay(
        base: YuvFrame,
        overlay: YuvFrame,
        scale: Float,
        posX: Float,
        posY: Float,
        opacity: Float,
    ): YuvFrame {
        if (opacity <= 0f) return base
        var targetW = (base.width * scale.coerceIn(0.01f, 1f)).roundToInt()
        var targetH = (targetW.toFloat() * overlay.height / overlay.width).roundToInt()
        // Taller than the frame (e.g. portrait overlay in a landscape export):
        // shrink both edges instead of squashing the height only
        if (targetH > base.height) {
            targetW = (targetW.toFloat() * base.height / targetH).roundToInt()
            targetH = base.height
        }
        targetW = YuvFrame.even(targetW.coerceIn(2, base.width))
        targetH = YuvFrame.even(targetH.coerceIn(2, base.height))

        val scaled = if (targetW == overlay.width && targetH == overlay.height) {
            overlay
        } else {
            scale(overlay, targetW, targetH)
        }

        val left = (posX.coerceIn(0f, 1f) * base.width - targetW / 2f)
            .roundToInt().coerceIn(0, base.width - targetW)
        val top = (posY.coerceIn(0f, 1f) * base.height - targetH / 2f)
            .roundToInt().coerceIn(0, base.height - targetH)

        // Blend the luma plane pixel by pixel over the target rect
        val yOut = base.y.copyOf()
        val a = opacity.coerceIn(0f, 1f)
        val inv = 1f - a
        for (row in 0 until targetH) {
            val dstRow = (top + row) * base.rowStrideY + left
            val srcRow = row * targetW
            for (col in 0 until targetW) {
                val b = base.y[dstRow + col].toInt() and 0xFF
                val o = scaled.y[srcRow + col].toInt() and 0xFF
                yOut[dstRow + col] = (b * inv + o * a).roundToInt().coerceIn(0, 255).toByte()
            }
        }
        // Chroma planes work at half resolution
        val cw = YuvFrame.chromaWidth(targetW)
        val chh = YuvFrame.chromaHeight(targetH)
        val cLeft = left / 2
        val cTop = top / 2
        val uOut = base.u.copyOf()
        val vOut = base.v.copyOf()
        for (row in 0 until chh) {
            val dstRow = (cTop + row) * base.rowStrideU + cLeft * base.pixelStrideU
            val srcRow = row * cw
            for (col in 0 until cw) {
                val b = base.u[dstRow + col * base.pixelStrideU].toInt() and 0xFF
                val o = scaled.u[srcRow + col].toInt() and 0xFF
                uOut[dstRow + col * base.pixelStrideU] =
                    (b * inv + o * a).roundToInt().coerceIn(0, 255).toByte()
                val b2 = base.v[dstRow + col * base.pixelStrideV].toInt() and 0xFF
                val o2 = scaled.v[srcRow + col].toInt() and 0xFF
                vOut[dstRow + col * base.pixelStrideV] =
                    (b2 * inv + o2 * a).roundToInt().coerceIn(0, 255).toByte()
            }
        }
        return YuvFrame(
            base.width, base.height, yOut, uOut, vOut,
            rowStrideY = base.rowStrideY,
            rowStrideU = base.rowStrideU,
            rowStrideV = base.rowStrideV,
            pixelStrideU = base.pixelStrideU,
            pixelStrideV = base.pixelStrideV,
        )
    }

    // ------------------------------------------------------------------
    // Full per-clip transform chain (used by the renderer)
    // ------------------------------------------------------------------

    /**
     * Applies the full per-clip visual chain in source space:
     * rotation (metadata + user) → flips → crop → color adjust → fade gain.
     * The result keeps the source size (rotation may swap width/height).
     */
    fun applyClipTransform(
        frame: YuvFrame,
        rotationDegrees: Int,
        flipHorizontal: Boolean,
        flipVertical: Boolean,
        cropX: Float,
        cropY: Float,
        cropW: Float,
        cropH: Float,
        brightness: Float,
        contrast: Float,
        saturation: Float,
        fadeGain: Float,
    ): YuvFrame {
        var out = rotate(frame, rotationDegrees)
        if (flipHorizontal) out = flipHorizontal(out)
        if (flipVertical) out = flipVertical(out)
        if (cropX != 0f || cropY != 0f || cropW != 1f || cropH != 1f) {
            val cx = (cropX.coerceIn(0f, 1f) * out.width).toInt()
            val cy = (cropY.coerceIn(0f, 1f) * out.height).toInt()
            val cw = (cropW.coerceIn(0.01f, 1f) * out.width).toInt()
            val ch = (cropH.coerceIn(0.01f, 1f) * out.height).toInt()
            out = crop(out, cx, cy, cw, ch)
        }
        out = adjustColor(out, brightness, contrast, saturation)
        if (fadeGain < 1f) out = applyGain(out, fadeGain)
        return out
    }

    // ------------------------------------------------------------------
    // Still images (PiP overlay imports)
    // ------------------------------------------------------------------

    /**
     * Converts packed ARGB pixels (as returned by Bitmap.getPixels) into an
     * I420 frame using BT.601 studio-swing coefficients, matching the range
     * of decoded video frames. Chroma is subsampled by averaging 2x2 blocks.
     * Odd dimensions are cropped to even (YUV420 requires even sizes).
     */
    fun fromArgb(pixels: IntArray, width: Int, height: Int): YuvFrame {
        val w = YuvFrame.even(width).coerceAtLeast(2)
        val h = YuvFrame.even(height).coerceAtLeast(2)
        val cw = YuvFrame.chromaWidth(w)
        val ch = YuvFrame.chromaHeight(h)
        val y = ByteArray(w * h)
        val u = ByteArray(cw * ch)
        val v = ByteArray(cw * ch)
        for (row in 0 until h) {
            for (col in 0 until w) {
                val p = pixels[row * width + col]
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                y[row * w + col] = (16 + (66 * r + 129 * g + 25 * b + 128) / 256)
                    .coerceIn(0, 255).toByte()
            }
        }
        for (cy in 0 until ch) {
            for (cx in 0 until cw) {
                var sumU = 0
                var sumV = 0
                for (dy in 0..1) {
                    for (dx in 0..1) {
                        val col = cx * 2 + dx
                        val row = cy * 2 + dy
                        if (col < w && row < h) {
                            val p = pixels[row * width + col]
                            val r = (p shr 16) and 0xFF
                            val g = (p shr 8) and 0xFF
                            val b = p and 0xFF
                            sumU += -38 * r - 74 * g + 112 * b
                            sumV += 112 * r - 94 * g - 18 * b
                        }
                    }
                }
                // Average of the 2x2 block: (sum + 4*128) / (4*256) = (sum + 512) / 1024
                u[cy * cw + cx] = (128 + (sumU + 512) / 1024).coerceIn(0, 255).toByte()
                v[cy * cw + cx] = (128 + (sumV + 512) / 1024).coerceIn(0, 255).toByte()
            }
        }
        return YuvFrame(w, h, y, u, v)
    }
}
