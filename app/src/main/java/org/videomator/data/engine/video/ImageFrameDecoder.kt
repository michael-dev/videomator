package org.videomator.data.engine.video

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import java.io.File

/**
 * Decodes still images (jpg/png/webp) into [YuvFrame]s for the render
 * pipeline: a PiP overlay clip backed by an image shows the same decoded
 * frame for its whole timeline duration (no MediaExtractor involved).
 *
 * Decoding is capped at [MAX_DECODE_EDGE] on the longest side to keep memory
 * bounded on large photos; the overlay compositor scales down further when
 * placing the frame. EXIF rotation is NOT applied here: it is stored in
 * VideoClip.sourceRotation and applied by [YuvTransform.applyClipTransform]
 * like any other clip rotation.
 */
object ImageFrameDecoder {
    private const val TAG = "ImageFrameDecoder"

    /** Longest decoded side in pixels (overlay frames are scaled down anyway). */
    const val MAX_DECODE_EDGE = 2048

    /**
     * Decodes [filePath] into a [YuvFrame], or null when the file is not a
     * decodable image. The result is meant to be cached per source path.
     */
    fun decodeToYuv(filePath: String): YuvFrame? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(filePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                Log.w(TAG, "Not a decodable image: $filePath")
                return null
            }
            var sample = 1
            val maxEdge = maxOf(bounds.outWidth, bounds.outHeight)
            while (maxEdge / (sample * 2) >= MAX_DECODE_EDGE) sample *= 2
            val bmp = BitmapFactory.decodeFile(
                filePath,
                BitmapFactory.Options().apply { inSampleSize = sample },
            ) ?: return null
            try {
                fromBitmap(bmp)
            } finally {
                bmp.recycle()
            }
        } catch (e: Exception) {
            Log.w(TAG, "Cannot decode image $filePath", e)
            null
        }
    }

    /** Converts a [Bitmap] into a tightly packed I420 frame. */
    fun fromBitmap(bmp: Bitmap): YuvFrame {
        val pixels = IntArray(bmp.width * bmp.height)
        bmp.getPixels(pixels, 0, bmp.width, 0, 0, bmp.width, bmp.height)
        return YuvTransform.fromArgb(pixels, bmp.width, bmp.height)
    }

    /** True when [filePath] looks like a still image we can decode. */
    fun isDecodableImage(filePath: String): Boolean {
        if (!File(filePath).exists()) return false
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        return try {
            BitmapFactory.decodeFile(filePath, bounds)
            bounds.outWidth > 0 && bounds.outHeight > 0
        } catch (e: Exception) {
            false
        }
    }
}
