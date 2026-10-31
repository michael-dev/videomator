package org.videomator.data.engine.video

import android.graphics.ImageFormat
import android.media.Image
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.util.Log
import java.io.Closeable
import java.nio.ByteBuffer

/**
 * Reads decoded video frames from a file with the platform codecs
 * (MediaExtractor + MediaCodec), seeking on demand.
 *
 * The reader decodes forward from the last position: asking for a frame
 * at an earlier time (or after a jump) triggers a seek to the closest
 * preceding keyframe. Frames are returned as [YuvFrame] in the source
 * orientation (rotation metadata is NOT applied here; the renderer applies
 * it with [YuvTransform]).
 *
 * Not thread-safe: one reader per source file, used from a single
 * render thread.
 */
class VideoFrameReader(
    private val path: String,
) : Closeable {

    companion object {
        private const val TAG = "VideoFrameReader"
        private const val TIMEOUT_US = 10_000L
    }

    private var extractor: MediaExtractor? = null
    private var codec: MediaCodec? = null
    private var mime: String = ""

    /** Source frame size (pre-rotation). */
    var width: Int = 0
        private set
    var height: Int = 0
        private set

    /** Rotation metadata of the source, in degrees. */
    var rotation: Int = 0
        private set

    /** Source duration in microseconds (0 when unknown). */
    var durationUs: Long = 0L
        private set

    private var lastPtsUs: Long = -1L
    private var inputDone = false

    init {
        open()
    }

    private fun open() {
        val ex = MediaExtractor()
        ex.setDataSource(path)
        var trackIndex = -1
        var format: MediaFormat? = null
        for (i in 0 until ex.trackCount) {
            val f = ex.getTrackFormat(i)
            val m = f.getString(MediaFormat.KEY_MIME) ?: continue
            if (m.startsWith("video/")) {
                trackIndex = i
                format = f
                break
            }
        }
        if (trackIndex < 0 || format == null) {
            ex.release()
            throw IllegalArgumentException("No video track in $path")
        }
        extractor = ex
        mime = format.getString(MediaFormat.KEY_MIME)!!
        width = format.getInteger(MediaFormat.KEY_WIDTH)
        height = format.getInteger(MediaFormat.KEY_HEIGHT)
        rotation = if (format.containsKey(MediaFormat.KEY_ROTATION)) {
            format.getInteger(MediaFormat.KEY_ROTATION)
        } else {
            0
        }
        durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) {
            format.getLong(MediaFormat.KEY_DURATION)
        } else {
            0L
        }
        ex.selectTrack(trackIndex)

        val dec = MediaCodec.createDecoderByType(mime)
        dec.configure(format, null, null, 0)
        dec.start()
        codec = dec
    }

    /**
     * Returns the frame to show at [timeUs]: the latest decoded frame with
     * pts <= timeUs (so slow-motion duplicates frames and speed-up skips
     * them), or null when the source cannot be decoded.
     */
    fun frameAt(timeUs: Long): YuvFrame? {
        val dec = codec ?: return null
        val ex = extractor ?: return null

        // Seek when going backwards or jumping far forward
        if (lastPtsUs >= 0 && (timeUs < lastPtsUs || timeUs - lastPtsUs > 2_000_000L)) {
            ex.seekTo(timeUs.coerceAtLeast(0L), MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            dec.flush()
            lastPtsUs = -1L
            inputDone = false
        }

        val info = MediaCodec.BufferInfo()
        var idleRounds = 0
        var candidate: YuvFrame? = null
        while (true) {
            if (!inputDone) {
                val inIdx = dec.dequeueInputBuffer(TIMEOUT_US)
                if (inIdx >= 0) {
                    val buf = dec.getInputBuffer(inIdx)!!
                    val size = ex.readSampleData(buf, 0)
                    if (size < 0) {
                        dec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        dec.queueInputBuffer(inIdx, 0, size, ex.sampleTime, 0)
                        ex.advance()
                    }
                }
            }

            val outIdx = dec.dequeueOutputBuffer(info, TIMEOUT_US)
            when {
                outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    // format already known; keep draining
                }
                outIdx >= 0 -> {
                    idleRounds = 0
                    val pts = info.presentationTimeUs
                    val image = dec.getOutputImage(outIdx)
                    if (image != null) {
                        val frame = image.toYuvFrame()
                        dec.releaseOutputBuffer(outIdx, false)
                        if (frame != null) {
                            lastPtsUs = pts
                            if (pts <= timeUs) {
                                // Keep decoding: the next frame may still be
                                // at or before the target time.
                                candidate = frame
                            } else {
                                // First frame past the target: show the latest
                                // frame at or before it (frame hold).
                                return candidate ?: frame
                            }
                        }
                    } else {
                        dec.releaseOutputBuffer(outIdx, false)
                    }
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                        return candidate
                    }
                }
                outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    // After EOS is queued the decoder may report TRY_AGAIN a
                    // few times before delivering the final buffers: retry a
                    // bounded number of rounds before giving up.
                    if (inputDone && ++idleRounds > 100) {
                        return candidate
                    }
                }
            }
        }
    }

    /** Releases the decoder and extractor. */
    override fun close() {
        try {
            codec?.stop()
            codec?.release()
        } catch (e: Exception) {
            Log.w(TAG, "Error releasing decoder", e)
        }
        codec = null
        try {
            extractor?.release()
        } catch (e: Exception) {
            Log.w(TAG, "Error releasing extractor", e)
        }
        extractor = null
    }

    /**
     * Converts a decoder output [Image] (YUV_420_888) into a tightly packed
     * [YuvFrame], handling arbitrary row/pixel strides.
     */
    private fun Image.toYuvFrame(): YuvFrame? {
        if (format != ImageFormat.YUV_420_888 || planes.size < 3) return null
        val w = width
        val h = height
        val yPlane = planes[0]
        val uPlane = planes[1]
        val vPlane = planes[2]

        val y = ByteArray(w * h)
        copyPlane(yPlane, y, w, h)
        val cw = YuvFrame.chromaWidth(w)
        val ch = YuvFrame.chromaHeight(h)
        val u = ByteArray(cw * ch)
        val v = ByteArray(cw * ch)
        copyPlane(uPlane, u, cw, ch)
        copyPlane(vPlane, v, cw, ch)
        return YuvFrame(w, h, y, u, v)
    }

    private fun copyPlane(plane: Image.Plane, dst: ByteArray, w: Int, h: Int) {
        val buffer: ByteBuffer = plane.buffer
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        if (pixelStride == 1 && rowStride == w) {
            buffer.get(dst, 0, w * h)
            return
        }
        val row = ByteArray(rowStride)
        for (y in 0 until h) {
            buffer.get(row, 0, minOf(rowStride, buffer.remaining()).coerceAtLeast(0))
            var srcPos = 0
            var dstPos = y * w
            var x = 0
            while (x < w) {
                dst[dstPos++] = row[srcPos]
                srcPos += pixelStride
                x++
            }
        }
    }
}
