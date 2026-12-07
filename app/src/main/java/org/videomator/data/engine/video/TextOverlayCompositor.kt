package org.videomator.data.engine.video

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import kotlin.math.roundToInt

/**
 * Composites text overlays (transparent PNGs from [TextOverlayRenderer]) onto
 * YUV frames with per-pixel alpha. The regular image overlay path
 * ([YuvTransform.placeOverlay]) has no alpha channel and would draw the
 * transparent area black, so text clips are blended here instead.
 */
object TextOverlayCompositor {

    /** True when [path] is a PNG rendered by [TextOverlayRenderer]. */
    fun isTextImage(path: String): Boolean = path.endsWith("_text.png")

    // Lazy: keeps the object usable from plain JVM unit tests (blendArgb)
    private val bitmapCache by lazy {
        object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
            override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
        }
    }

    /** Loads the full-resolution text PNG (with alpha), cached in memory. */
    fun loadBitmap(path: String): Bitmap? {
        bitmapCache.get(path)?.let { return it }
        val bmp = try {
            BitmapFactory.decodeFile(
                path,
                BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 },
            )
        } catch (e: Exception) {
            null
        } ?: return null
        bitmapCache.put(path, bmp)
        return bmp
    }

    /** Scaled ARGB pixels of a text PNG, ready for [blendArgb]. */
    class Pixels(val argb: IntArray, val width: Int, val height: Int)

    /**
     * Places the text PNG at [path] on [base] like a PiP overlay ([scale] of
     * the base width, centered at [posX]/[posY]) with [opacity].
     * [cache] holds scaled pixels per path and size for the duration of an export.
     */
    fun place(
        base: YuvFrame,
        path: String,
        scale: Float,
        posX: Float,
        posY: Float,
        opacity: Float,
        cache: MutableMap<String, Pixels?>,
    ): YuvFrame {
        if (opacity <= 0f) return base
        val src = loadBitmap(path) ?: return base
        val targetW = (base.width * scale.coerceIn(0.01f, 1f)).roundToInt().coerceIn(1, base.width)
        val targetH = (targetW.toFloat() * src.height / src.width).roundToInt().coerceIn(1, base.height)
        val px = cache.getOrPut("$path|$targetW|$targetH") {
            try {
                val scaled = Bitmap.createScaledBitmap(src, targetW, targetH, true)
                val arr = IntArray(targetW * targetH)
                scaled.getPixels(arr, 0, targetW, 0, 0, targetW, targetH)
                if (scaled !== src) scaled.recycle()
                Pixels(arr, targetW, targetH)
            } catch (e: Exception) {
                null
            }
        } ?: return base
        val left = (posX.coerceIn(0f, 1f) * base.width - px.width / 2f)
            .roundToInt().coerceIn(0, base.width - px.width)
        val top = (posY.coerceIn(0f, 1f) * base.height - px.height / 2f)
            .roundToInt().coerceIn(0, base.height - px.height)
        return blendArgb(base, px.argb, px.width, px.height, left, top, opacity)
    }

    /**
     * Alpha-blends packed ARGB [pixels] ([pw] x [ph]) onto [base] at
     * ([left], [top]) using each pixel's alpha times [opacity]. Pure JVM code
     * (no Android types), unit tested.
     *
     * @return A new frame; [base] is not modified.
     */
    fun blendArgb(
        base: YuvFrame,
        pixels: IntArray,
        pw: Int,
        ph: Int,
        left: Int,
        top: Int,
        opacity: Float,
    ): YuvFrame {
        val op = opacity.coerceIn(0f, 1f)
        val yOut = base.y.copyOf()
        val uOut = base.u.copyOf()
        val vOut = base.v.copyOf()
        val x0 = left.coerceAtLeast(0)
        val y0 = top.coerceAtLeast(0)
        val x1 = (left + pw).coerceAtMost(base.width)
        val y1 = (top + ph).coerceAtMost(base.height)
        if (x0 >= x1 || y0 >= y1) return base

        // Luma, full resolution
        for (row in y0 until y1) {
            val srcRow = (row - top) * pw
            val dstRow = row * base.rowStrideY
            for (col in x0 until x1) {
                val p = pixels[srcRow + col - left]
                val a = ((p ushr 24) and 0xFF) / 255f * op
                if (a <= 0f) continue
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                val oy = 16 + (66 * r + 129 * g + 25 * b + 128) / 256
                val by = base.y[dstRow + col].toInt() and 0xFF
                yOut[dstRow + col] = (by + (oy - by) * a).roundToInt().coerceIn(0, 255).toByte()
            }
        }
        // Chroma, half resolution: average the 2x2 block (alpha-weighted)
        val cx0 = x0 / 2
        val cy0 = y0 / 2
        val cx1 = minOf(YuvFrame.chromaWidth(x1), base.chromaWidth)
        val cy1 = minOf(YuvFrame.chromaHeight(y1), base.chromaHeight)
        for (cy in cy0 until cy1) {
            for (cx in cx0 until cx1) {
                var sumA = 0f
                var sumU = 0f
                var sumV = 0f
                var n = 0
                for (dy in 0..1) {
                    for (dx in 0..1) {
                        val col = cx * 2 + dx
                        val row = cy * 2 + dy
                        n++
                        if (col < x0 || col >= x1 || row < y0 || row >= y1) continue
                        val p = pixels[(row - top) * pw + (col - left)]
                        val a = ((p ushr 24) and 0xFF) / 255f
                        if (a <= 0f) continue
                        val r = (p shr 16) and 0xFF
                        val g = (p shr 8) and 0xFF
                        val b = p and 0xFF
                        sumA += a
                        sumU += a * (128 + ((-38 * r - 74 * g + 112 * b + 128) shr 8))
                        sumV += a * (128 + ((112 * r - 94 * g - 18 * b + 128) shr 8))
                    }
                }
                if (sumA <= 0f) continue
                val a = sumA / n * op
                val ou = sumU / sumA
                val ov = sumV / sumA
                val iu = cy * base.rowStrideU + cx * base.pixelStrideU
                val iv = cy * base.rowStrideV + cx * base.pixelStrideV
                val bu = base.u[iu].toInt() and 0xFF
                val bv = base.v[iv].toInt() and 0xFF
                uOut[iu] = (bu + (ou - bu) * a).roundToInt().coerceIn(0, 255).toByte()
                vOut[iv] = (bv + (ov - bv) * a).roundToInt().coerceIn(0, 255).toByte()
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
}
