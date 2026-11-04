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

    /** Last frame returned by [frameAt] and its pts (frame-hold cache). */
    private var lastReturned: YuvFrame? = null
    private var lastReturnedPts: Long = -1L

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

        // Frame hold: the target lies between the last returned frame and the
        // next already-decoded frame, so the cached frame is still the latest
        // one at or before the target — return it without decoding anything.
        val cached = lastReturned
        if (cached != null && lastReturnedPts >= 0 && timeUs >= lastReturnedPts && timeUs < lastPtsUs) {
            return cached
        }

        // Seek only on a genuine backward request (before the last RETURNED
        // frame) or a large forward jump. Comparing against the last decoded
        // pts instead would seek on every output frame whenever the source
        // frame rate is at/below the output rate (or VFR): after a frame-hold
        // the decoder is always slightly past the target, and each spurious
        // seek re-decodes everything from the previous keyframe.
        if (lastPtsUs >= 0 && (timeUs < lastReturnedPts || timeUs - lastPtsUs > 2_000_000L)) {
            ex.seekTo(timeUs.coerceAtLeast(0L), MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            dec.flush()
            lastPtsUs = -1L
            lastReturnedPts = -1L
            lastReturned = null
            inputDone = false
        }

        val info = MediaCodec.BufferInfo()
        var idleRounds = 0
        var candidate: YuvFrame? = null
        var candidatePts = -1L
        while (true) {
            if (!inputDone) {
                val inIdx = dec.dequeueInputBuffer(TIMEOUT_US)
                if (inIdx >= 0) {
                    idleRounds = 0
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
                    lastPtsUs = pts
                    val image = dec.getOutputImage(outIdx)
                    try {
                        val frame = image?.toYuvFrame()
                        if (frame != null) {
                            if (pts <= timeUs) {
                                // Keep decoding: the next frame may still be
                                // at or before the target time.
                                candidate = frame
                                candidatePts = pts
                            } else {
                                // First frame past the target: show the latest
                                // frame at or before it (frame hold).
                                val result = candidate ?: frame
                                lastReturned = result
                                lastReturnedPts = if (candidate != null) candidatePts else pts
                                return result
                            }
                        }
                    } finally {
                        image?.close()
                        dec.releaseOutputBuffer(outIdx, false)
                    }
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                        if (candidate != null) {
                            lastReturned = candidate
                            lastReturnedPts = candidatePts
                        }
                        return candidate
                    }
                }
                outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    // Bounded stall: after EOS is queued the decoder may report
                    // TRY_AGAIN a few times before the final buffers; a wedged
                    // decoder must not spin forever (each round waits
                    // TIMEOUT_US), so give up and return what we have.
                    if (++idleRounds > if (inputDone) 100 else 300) {
                        return candidate ?: lastReturned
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
        val w = this.width
        val h = this.height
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
        if (pixelStride == 1) {
            // Planar plane: bulk-copy row by row (fast even when the rows are
            // padded, i.e. rowStride > w).
            if (rowStride == w) {
                buffer.get(dst, 0, w * h)
            } else {
                for (y in 0 until h) {
                    buffer.position(y * rowStride)
                    buffer.get(dst, y * w, w)
                }
            }
            return
        }
        // Interleaved plane (pixelStride > 1): per-pixel gather.
        val row = ByteArray(rowStride)
        for (y in 0 until h) {
            buffer.position(y * rowStride)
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
