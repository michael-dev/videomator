package org.videomator.data.engine.playback

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.util.LruCache
import org.videomator.domain.model.audio.TrackClip
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteOrder

/**
 * Decoded PCM data for one audio source, ready for real-time mixing.
 *
 * @property pcm Interleaved stereo 16-bit PCM at [AudioPcmCache.SAMPLE_RATE]
 * @property durationMs Duration of the decoded audio in milliseconds
 * @property peaks Waveform peaks (absolute max amplitude per window) used for drawing
 */
class ClipAudio(
    val pcm: ShortArray,
    val durationMs: Long,
    val peaks: FloatArray,
)

/**
 * Decodes audio files to 44.1 kHz stereo PCM using the platform MediaCodec
 * pipeline, caches the results and pre-computes waveform peaks.
 *
 * A second, size-limited cache keeps pitch-shifted buffers (see [SolaProcessor])
 * so that the real-time mixer can read them without blocking.
 */
class AudioPcmCache(
    private val context: Context,
) {

    companion object {
        const val SAMPLE_RATE = 44100
        const val CHANNELS = 2

        /** Waveform peaks per second of audio. */
        const val PEAKS_PER_SECOND = 50

        /** Rough budget for decoded PCM kept in memory (bytes). */
        private const val MAX_CACHE_BYTES = 96L * 1024 * 1024
    }

    private val decoder = MediaPcmDecoder()

    /** Base decoded buffers, keyed by source path. */
    private val baseCache = object : LruCache<String, ClipAudio>(MAX_CACHE_BYTES.toInt()) {
        override fun sizeOf(key: String, value: ClipAudio): Int = value.pcm.size * 2
    }

    /** Pitch-shifted buffers, keyed by "path|semitones". */
    private val pitchCache = object : LruCache<String, ClipAudio>(MAX_CACHE_BYTES.toInt()) {
        override fun sizeOf(key: String, value: ClipAudio): Int = value.pcm.size * 2
    }

    private val pendingDecodes = mutableMapOf<String, Any>()

    /**
     * Decodes (or retrieves from cache) the source of the given clip.
     */
    suspend fun prepareClip(clip: TrackClip): ClipAudio? = withContext(Dispatchers.IO) {
        prepareBase(clip.uri)
        if (clip.pitch != 0.0f) {
            preparePitchShifted(clip)
        }
        getPlayable(clip)
    }

    private suspend fun prepareBase(path: String): ClipAudio? = withContext(Dispatchers.IO) {
        if (path.isBlank()) return@withContext null
        baseCache.get(path)?.let { return@withContext it }
        synchronized(pendingDecodes) {
            baseCache.get(path)?.let { return@withContext it }
            val lock = Any()
            pendingDecodes[path] = lock
            try {
                synchronized(lock) {
                    val cached = baseCache.get(path)
                    if (cached != null) return@withContext cached
                    val decoded = try {
                        decoder.decodeToStereo44k(path)
                    } catch (e: Exception) {
                        null
                    } ?: return@withContext null
                    val audio = ClipAudio(
                        pcm = decoded,
                        durationMs = (decoded.size / CHANNELS * 1000L) / SAMPLE_RATE,
                        peaks = computePeaks(decoded),
                    )
                    baseCache.put(path, audio)
                    audio
                }
            } finally {
                synchronized(pendingDecodes) { pendingDecodes.remove(path) }
            }
        }
    }

    private suspend fun preparePitchShifted(clip: TrackClip) = withContext(Dispatchers.Default) {
        val key = pitchKey(clip)
        if (pitchCache.get(key) != null) return@withContext
        val base = baseCache.get(clip.uri) ?: prepareBase(clip.uri) ?: return@withContext
        synchronized(pendingDecodes) {
            if (pitchCache.get(key) != null) return@withContext
            val lock = Any()
            pendingDecodes[key] = lock
            try {
                synchronized(lock) {
                    if (pitchCache.get(key) != null) return@withContext
                    val shifted = SolaProcessor.pitchShift(base.pcm, CHANNELS, clip.pitch)
                    pitchCache.put(key, ClipAudio(shifted, base.durationMs, computePeaks(shifted)))
                }
            } finally {
                synchronized(pendingDecodes) { pendingDecodes.remove(key) }
            }
        }
    }

    /**
     * Returns the buffer the mixer should read for the given clip:
     * the pitch-shifted buffer when needed, otherwise the source buffer.
     * May return null when the source has not been decoded yet.
     */
    fun getPlayable(clip: TrackClip): ClipAudio? {
        if (clip.pitch != 0.0f) {
            pitchCache.get(pitchKey(clip))?.let { return it }
        }
        return baseCache.get(clip.uri)
    }

    /** Returns the base (unshifted) buffer, or null when not decoded. */
    fun getBase(path: String): ClipAudio? = baseCache.get(path)

    /** Cache key for the pitch-shifted variant of a clip's source. */
    private fun pitchKey(clip: TrackClip) = "${clip.uri}|${clip.pitch}"

    /**
     * Prepares every clip of the project (decode + pitch buffers),
     * reporting progress through [onProgress] (0..1).
     */
    suspend fun prepareProject(
        clips: List<TrackClip>,
        onProgress: (Float) -> Unit = {},
    ) {
        var done = 0
        for (clip in clips) {
            prepareClip(clip)
            done++
            onProgress(done.toFloat() / clips.size.coerceAtLeast(1))
        }
    }

    /** Computes waveform peaks from interleaved stereo PCM. */
    private fun computePeaks(pcm: ShortArray): FloatArray {
        val frames = pcm.size / CHANNELS
        val window = (SAMPLE_RATE / PEAKS_PER_SECOND).coerceAtLeast(1)
        val peakCount = (frames + window - 1) / window
        val peaks = FloatArray(peakCount)
        var f = 0
        for (p in 0 until peakCount) {
            var max = 0
            val end = minOf(frames, (p + 1) * window)
            while (f < end) {
                val v = maxOf(kotlin.math.abs(pcm[f * CHANNELS].toInt()),
                    kotlin.math.abs(pcm[f * CHANNELS + 1].toInt()))
                if (v > max) max = v
                f++
            }
            peaks[p] = max / 32768f
        }
        return peaks
    }

    /** Clears all cached buffers (e.g. on memory pressure). */
    fun clear() {
        baseCache.evictAll()
        pitchCache.evictAll()
    }
}

/**
 * Synchronous MediaExtractor + MediaCodec decoder that converts any
 * platform-supported audio file into interleaved stereo 16-bit PCM
 * at 44.1 kHz.
 */
class MediaPcmDecoder {

    /**
     * Decodes the given local file path to stereo 44.1 kHz PCM.
     *
     * @return Interleaved stereo PCM samples
     * @throws IllegalArgumentException when the file has no audio track
     * @throws Exception for decoder failures
     */
    fun decodeToStereo44k(path: String): ShortArray {
        val extractor = MediaExtractor()
        extractor.setDataSource(path)
        return decodeWith(extractor)
    }

    /** Same as [decodeToStereo44k] but reads from a content URI. */
    fun decodeToStereo44k(context: android.content.Context, uri: android.net.Uri): ShortArray {
        val extractor = MediaExtractor()
        extractor.setDataSource(context, uri, null)
        return decodeWith(extractor)
    }

    private fun decodeWith(extractor: MediaExtractor): ShortArray {
        var codec: MediaCodec? = null
        try {
            var trackIndex = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    trackIndex = i
                    format = f
                    break
                }
            }
            if (trackIndex < 0 || format == null) {
                throw IllegalArgumentException("No audio track in the source")
            }
            extractor.selectTrack(trackIndex)

            val mime = format.getString(MediaFormat.KEY_MIME)!!
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val chunks = ArrayList<ShortArray>(64)
            var totalSamples = 0
            var srcRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var srcChannels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var inputDone = false
            var outputDone = false
            val info = MediaCodec.BufferInfo()

            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        val buf = codec.getInputBuffer(inIdx)!!
                        val size = extractor.readSampleData(buf, 0)
                        if (size < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val outIdx = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    outIdx >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIdx)!!
                        outBuf.position(info.offset)
                        outBuf.limit(info.offset + info.size)
                        val sampleCount = info.size / 2
                        val arr = ShortArray(sampleCount)
                        outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(arr)
                        chunks.add(arr)
                        totalSamples += sampleCount
                        codec.releaseOutputBuffer(outIdx, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            outputDone = true
                        }
                    }
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val of = codec.outputFormat
                        srcRate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        srcChannels = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    }
                }
            }

            // Concatenate chunks
            val raw = ShortArray(totalSamples)
            var pos = 0
            for (c in chunks) {
                c.copyInto(raw, pos)
                pos += c.size
            }

            // Convert channel count if needed
            val stereo = when {
                srcChannels == 1 -> {
                    val out = ShortArray(raw.size * 2)
                    for (i in raw.indices) {
                        out[i * 2] = raw[i]
                        out[i * 2 + 1] = raw[i]
                    }
                    out
                }
                srcChannels == 2 -> raw
                else -> {
                    // Downmix (or upmix) to stereo
                    val frames = raw.size / srcChannels
                    val out = ShortArray(frames * 2)
                    for (f in 0 until frames) {
                        var sum = 0
                        for (c in 0 until srcChannels) sum += raw[f * srcChannels + c]
                        val v = (sum / srcChannels).toShort()
                        out[f * 2] = v
                        out[f * 2 + 1] = v
                    }
                    out
                }
            }

            // Resample to 44100 if needed (frame-aware, per channel)
            if (srcRate == AudioPcmCache.SAMPLE_RATE) {
                return stereo
            }
            val factor = srcRate.toFloat() / AudioPcmCache.SAMPLE_RATE
            return SolaProcessor.resample(stereo, AudioPcmCache.CHANNELS, factor)
        } finally {
            try {
                codec?.stop()
            } catch (e: Exception) {
                // ignore
            }
            try {
                codec?.release()
            } catch (e: Exception) {
                // ignore
            }
            try {
                extractor.release()
            } catch (e: Exception) {
                // ignore
            }
        }
    }
}
