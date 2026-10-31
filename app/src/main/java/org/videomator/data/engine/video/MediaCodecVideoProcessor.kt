package org.videomator.data.engine.video

import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.util.Log
import org.videomator.data.engine.playback.AudioMixerEngine
import org.videomator.data.engine.playback.AudioPcmCache
import org.videomator.data.engine.playback.M4aEncoder
import org.videomator.data.engine.playback.MediaPcmDecoder
import org.videomator.data.engine.playback.WavEncoder
import org.videomator.domain.model.audio.Project
import org.videomator.domain.model.result.MediaError
import org.videomator.domain.model.result.Result
import org.videomator.domain.model.video.VideoClip
import org.videomator.domain.model.video.VideoTrack
import org.videomator.domain.model.video.VideoTransform
import org.videomator.domain.repository.VideoProcessingRepository
import org.videomator.domain.repository.VideoRenderSpec
import org.videomator.domain.repository.VideoRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.util.UUID
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Video processing engine built on the Android platform codecs only
 * (MediaExtractor / MediaCodec / MediaMuxer) — no native dependencies,
 * fully F-Droid friendly.
 *
 * Render pipeline for [renderProjectVideo]:
 * 1. **Video pass**: every output frame is composited from the base video
 *    track (per-clip rotation/flips/crop/scale/color/fades) plus the
 *    overlay tracks (picture-in-picture, alpha-blended), then encoded
 *    to H.264 into a temporary video-only MP4.
 * 2. **Audio pass**: the whole project soundtrack (audio tracks + video
 *    clip audio) is mixed offline by [AudioMixerEngine] and encoded to AAC.
 * 3. **Mux pass**: video and audio are interleaved into the final MP4
 *    with a sample-copy muxer (no re-encode).
 *
 * The low-level operations (trim, speed, transform, concat) are expressed
 * as single-clip projects rendered through the same pipeline.
 *
 * @property context Android context
 * @property audioMixerEngine Real-time mixer, reused for the offline audio mixdown
 * @property pcmCache Audio decode cache shared with playback
 * @property videoRepository Repository used to probe source files
 */
class MediaCodecVideoProcessor(
    private val context: Context,
    private val audioMixerEngine: AudioMixerEngine,
    private val pcmCache: AudioPcmCache,
    private val videoRepository: VideoRepository,
) : VideoProcessingRepository {

    companion object {
        private const val TAG = "MediaCodecVideoProcessor"
        private const val TIMEOUT_US = 10_000L
        private const val MIME_VIDEO = MediaFormat.MIMETYPE_VIDEO_AVC
        private const val RENDER_DIR = "renders"
    }

    // ==================================================================
    // Project rendering
    // ==================================================================

    override suspend fun renderProjectVideo(
        project: Project,
        outputPath: String,
        onProgress: (Float) -> Unit,
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val clips = project.allVideoClips
            if (clips.isEmpty()) {
                return@withContext Result.error(MediaError.VideoError.NoVideoClips)
            }

            val outFile = File(outputPath).apply {
                parentFile?.mkdirs()
                if (exists()) delete()
            }
            val (outW, outH) = deriveOutputSize(project)
            val fps = project.frameRate.coerceIn(1, 60)
            val totalMs = project.totalDurationMs
            if (totalMs <= 0L) {
                return@withContext Result.error(MediaError.VideoError.NoVideoClips)
            }

            val renderDir = File(context.cacheDir, RENDER_DIR).apply { mkdirs() }
            val runId = UUID.randomUUID().toString()
            val videoTmp = File(renderDir, "render_${runId}_video.mp4")
            val audioTmp = File(renderDir, "render_${runId}.m4a")

            try {
                // 1. Video pass (0 .. 0.75)
                Log.d(TAG, "stage 1: video pass start (${outW}x${outH} @ ${fps}fps)")
                encodeVideoPass(project, videoTmp, outW, outH, fps) { p ->
                    onProgress(p * 0.75f)
                }
                Log.d(TAG, "stage 1: video pass done")

                // 2. Audio pass (0.75 .. 0.9)
                Log.d(TAG, "stage 2: audio pass start")
                val hasAudio = encodeAudioPass(project, audioTmp) { p ->
                    onProgress(0.75f + p * 0.15f)
                }
                Log.d(TAG, "stage 2: audio pass done (hasAudio=$hasAudio)")

                // 3. Mux pass (0.9 .. 1.0)
                Log.d(TAG, "stage 3: mux start")
                if (hasAudio) {
                    muxTracks(videoTmp, audioTmp, outFile) { p ->
                        onProgress(0.9f + p * 0.1f)
                    }
                } else {
                    videoTmp.copyTo(outFile, overwrite = true)
                    onProgress(1f)
                }
                Log.d(TAG, "stage 3: mux done")
            } finally {
                videoTmp.delete()
                audioTmp.delete()
            }

            if (!outFile.exists() || outFile.length() == 0L) {
                return@withContext Result.error(
                    MediaError.VideoError.MuxingFailed(outputPath)
                )
            }
            Log.d(TAG, "Rendered ${outFile.absolutePath} (${outFile.length()} bytes)")
            Result.success(outFile.absolutePath)
        } catch (e: Exception) {
            Log.e(TAG, "renderProjectVideo failed", e)
            // Do not leave a partial output file behind on failure
            // (outFile is scoped to the try block, so rebuild it from outputPath)
            try {
                File(outputPath).takeIf { it.exists() }?.delete()
            } catch (_: Exception) {
            }
            Result.error(
                MediaError.VideoError.RenderingFailed("renderProjectVideo", e)
            )
        }
    }

    /**
     * Picks the output size: the project resolution when set, otherwise the
     * first base clip's display size capped at 1080p (mobile-friendly default).
     */
    private fun deriveOutputSize(project: Project): Pair<Int, Int> {
        project.resolution?.let {
            return YuvFrame.even(it.width).coerceAtLeast(2) to
                YuvFrame.even(it.height).coerceAtLeast(2)
        }
        val first = project.baseVideoTrack?.clips?.firstOrNull()
        val w = first?.displayWidth?.takeIf { it > 0 } ?: VideoRenderSpec.DEFAULT_WIDTH
        val h = first?.displayHeight?.takeIf { it > 0 } ?: VideoRenderSpec.DEFAULT_HEIGHT
        // Cap at 1080p keeping the aspect ratio
        val maxDim = 1920
        val scale = minOf(1f, maxDim.toFloat() / maxOf(w, h))
        return YuvFrame.even((w * scale).roundToInt()).coerceAtLeast(2) to
            YuvFrame.even((h * scale).roundToInt()).coerceAtLeast(2)
    }

    // ==================================================================
    // Video pass
    // ==================================================================

    private suspend fun encodeVideoPass(
        project: Project,
        outFile: File,
        outW: Int,
        outH: Int,
        fps: Int,
        onProgress: (Float) -> Unit,
    ) = withContext(Dispatchers.IO) {
        val totalMs = project.totalDurationMs
        val totalFrames = ceil(totalMs * fps / 1000.0).toInt().coerceAtLeast(1)

        val encoder = MediaCodec.createEncoderByType(MIME_VIDEO)
        val colorFormat = selectColorFormat(encoder)
        val format = MediaFormat.createVideoFormat(MIME_VIDEO, outW, outH).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, colorFormat)
            // Project export-quality scale (1.0 = standard bitrate)
            setInteger(
                MediaFormat.KEY_BIT_RATE,
                (VideoRenderSpec.bitRateFor(outW, outH) * project.exportQualityScale)
                    .toInt()
                    .coerceAtLeast(500_000),
            )
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
        }
        encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        encoder.start()

        val muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var muxerStarted = false
        var muxerTrack = -1

        val readers = mutableMapOf<String, VideoFrameReader>()
        try {
            for (i in 0 until totalFrames) {
                currentCoroutineContext().ensureActive()
                val tMs = i * 1000L / fps
                val t0 = System.nanoTime()
                val frame = composeFrameAt(project, readers, tMs, outW, outH)
                val t1 = System.nanoTime()
                val ptsUs = i * 1_000_000L / fps
                feedEncoder(encoder, frame, colorFormat, ptsUs)
                val t2 = System.nanoTime()
                muxerTrack = drainEncoder(
                    encoder, muxer,
                    onFormatChanged = { fmt ->
                        if (!muxerStarted) {
                            val t = muxer.addTrack(fmt)
                            muxer.start()
                            muxerStarted = true
                            t
                        } else {
                            muxerTrack
                        }
                    },
                    muxerTrack = muxerTrack,
                    endOfStream = false,
                )
                if (i % 10 == 0) {
                    Log.d(
                        TAG,
                        "frame $i/$totalFrames: compose=${(t1 - t0) / 1_000_000}ms " +
                            "encode=${(t2 - t1) / 1_000_000}ms",
                    )
                }
                onProgress(i.toFloat() / totalFrames)
            }
            Log.d(TAG, "video pass done: $totalFrames frames")

            // End of stream
            signalEncoderEos(encoder)
            drainEncoder(
                encoder, muxer,
                onFormatChanged = { muxerTrack },
                muxerTrack = muxerTrack,
                endOfStream = true,
            )
            onProgress(1f)
        } finally {
            try {
                if (muxerStarted) muxer.stop()
            } catch (e: Exception) {
                Log.w(TAG, "Muxer stop failed", e)
            }
            muxer.release()
            try {
                encoder.stop()
            } catch (e: Exception) {
                // already stopped
            }
            encoder.release()
            readers.values.forEach { it.close() }
        }
    }

    /**
     * Composites one output frame at timeline time [tMs]: base track clip
     * (transformed and scaled to the output size) plus overlay clips.
     */
    private fun composeFrameAt(
        project: Project,
        readers: MutableMap<String, VideoFrameReader>,
        tMs: Long,
        outW: Int,
        outH: Int,
    ): YuvFrame {
        val baseTrack = project.baseVideoTrack
        var frame: YuvFrame = YuvFrame.solid(outW, outH)

        val baseClip = baseTrack?.clips?.firstOrNull {
            tMs >= it.timelineStartMs && tMs < it.timelineEndMs
        }
        if (baseClip != null && !baseTrack.isMuted) {
            val transformed = readTransformedFrame(baseClip, readers, tMs, outW, outH)
            if (transformed != null) frame = transformed
        }

        // Overlay tracks (picture-in-picture), in track order
        for (overlayTrack in project.overlayVideoTracks) {
            if (overlayTrack.isMuted) continue
            val clip = overlayTrack.clips.firstOrNull {
                tMs >= it.timelineStartMs && tMs < it.timelineEndMs
            } ?: continue
            val overlayFrame = readOverlayFrame(clip, readers, tMs) ?: continue
            val alpha = (clip.opacity * clip.fadeGainAt(
                tMs - clip.offsetMs, clip.timelineDurationMs,
            )).coerceIn(0f, 1f)
            frame = YuvTransform.placeOverlay(
                frame, overlayFrame,
                clip.overlayScale, clip.posX, clip.posY, alpha,
            )
        }
        return frame
    }

    /** Reads a base-track clip frame, applies its transforms and scales to output size. */
    private fun readTransformedFrame(
        clip: VideoClip,
        readers: MutableMap<String, VideoFrameReader>,
        tMs: Long,
        outW: Int,
        outH: Int,
    ): YuvFrame? {
        val reader = readers.getOrPut(clip.uri) { VideoFrameReader(clip.uri) }
        val sourceTimeMs = clip.startTrimMs + ((tMs - clip.offsetMs) * clip.speed).toLong()
            .coerceIn(0L, clip.durationMs.coerceAtLeast(0L))
        val raw = reader.frameAt(sourceTimeMs * 1000L) ?: return null
        val totalRotation = clip.totalRotation
        val fadeGain = clip.fadeGainAt(tMs - clip.offsetMs, clip.timelineDurationMs)
        val transformed = YuvTransform.applyClipTransform(
            raw, totalRotation,
            clip.flipHorizontal, clip.flipVertical,
            clip.cropX, clip.cropY, clip.cropW, clip.cropH,
            clip.brightness, clip.contrast, clip.saturation,
            fadeGain,
        )
        return YuvTransform.scale(transformed, outW, outH)
    }

    /** Reads an overlay clip frame and applies its source-space transforms. */
    private fun readOverlayFrame(
        clip: VideoClip,
        readers: MutableMap<String, VideoFrameReader>,
        tMs: Long,
    ): YuvFrame? {
        val reader = readers.getOrPut(clip.uri) { VideoFrameReader(clip.uri) }
        val sourceTimeMs = clip.startTrimMs + ((tMs - clip.offsetMs) * clip.speed).toLong()
            .coerceIn(0L, clip.durationMs.coerceAtLeast(0L))
        val raw = reader.frameAt(sourceTimeMs * 1000L) ?: return null
        val totalRotation = clip.totalRotation
        return YuvTransform.applyClipTransform(
            raw, totalRotation,
            clip.flipHorizontal, clip.flipVertical,
            clip.cropX, clip.cropY, clip.cropW, clip.cropH,
            clip.brightness, clip.contrast, clip.saturation,
            fadeGain = 1f,
        )
    }

    // ==================================================================
    // Audio pass
    // ==================================================================

    /**
     * Mixes the whole project soundtrack offline and encodes it to AAC.
     *
     * @return true when an audio track was written, false when the project
     *   has no audio content at all
     */
    private suspend fun encodeAudioPass(
        project: Project,
        outFile: File,
        onProgress: (Float) -> Unit,
    ): Boolean = withContext(Dispatchers.IO) {
        val hasAudioContent = project.tracks.any { it.clips.isNotEmpty() } ||
            project.allVideoClips.any { it.hasAudio }
        if (!hasAudioContent) {
            onProgress(1f)
            return@withContext false
        }

        // Decode every audio source (audio clips + video clip soundtracks)
        val audioClips = project.allClips + project.allVideoClips.map { it.asAudioClip() }
        pcmCache.prepareProject(audioClips) { p -> onProgress(p * 0.5f) }

        val rendered = audioMixerEngine.renderOffline(project) { p ->
            onProgress(0.5f + p * 0.5f)
        }
        if (rendered.pcm.isEmpty()) {
            onProgress(1f)
            return@withContext false
        }
        M4aEncoder.encode(
            rendered.pcm,
            outFile,
            bitRate = (M4aEncoder.DEFAULT_BIT_RATE * project.exportQualityScale)
                .toInt()
                .coerceIn(32_000, 512_000),
        )
        onProgress(1f)
        true
    }

    // ==================================================================
    // Mux pass (sample copy, no re-encode)
    // ==================================================================

    private suspend fun muxTracks(
        videoFile: File,
        audioFile: File,
        outFile: File,
        onProgress: (Float) -> Unit,
    ) {
        val muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val videoExtractor = MediaExtractor().apply { setDataSource(videoFile.absolutePath) }
        val audioExtractor = MediaExtractor().apply { setDataSource(audioFile.absolutePath) }
        try {
            val vTrack = findTrack(videoExtractor, "video/")
            val aTrack = findTrack(audioExtractor, "audio/")
            if (vTrack < 0 || aTrack < 0) {
                throw IllegalStateException("Missing track in rendered temp files")
            }
            val muxerVideoTrack = muxer.addTrack(videoExtractor.getTrackFormat(vTrack))
            val muxerAudioTrack = muxer.addTrack(audioExtractor.getTrackFormat(aTrack))
            muxer.start()

            val videoFormat = videoExtractor.getTrackFormat(vTrack)
            val audioFormat = audioExtractor.getTrackFormat(aTrack)
            val videoBuffer = ByteBuffer.allocate(
                maxOf(1024 * 1024, videoFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 0))
            )
            val audioBuffer = ByteBuffer.allocate(
                maxOf(64 * 1024, audioFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 0))
            )
            val info = MediaCodec.BufferInfo()

            videoExtractor.selectTrack(vTrack)
            audioExtractor.selectTrack(aTrack)

            var videoDone = false
            var audioDone = false
            var written = 0L
            val totalEstimate = videoExtractor.sampleTime.coerceAtLeast(0L) +
                audioExtractor.sampleTime.coerceAtLeast(0L)

            while (!videoDone || !audioDone) {
                currentCoroutineContext().ensureActive()
                val writeVideo = when {
                    videoDone -> false
                    audioDone -> true
                    else -> videoExtractor.sampleTime <= audioExtractor.sampleTime
                }
                if (writeVideo) {
                    val size = videoExtractor.readSampleData(videoBuffer, 0)
                    if (size < 0) {
                        videoDone = true
                    } else {
                        info.set(
                            0, size, videoExtractor.sampleTime,
                            if (videoExtractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) {
                                MediaCodec.BUFFER_FLAG_KEY_FRAME
                            } else {
                                0
                            },
                        )
                        muxer.writeSampleData(muxerVideoTrack, videoBuffer, info)
                        videoExtractor.advance()
                        written += size
                    }
                } else {
                    val size = audioExtractor.readSampleData(audioBuffer, 0)
                    if (size < 0) {
                        audioDone = true
                    } else {
                        info.set(
                            0, size, audioExtractor.sampleTime,
                            if (audioExtractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) {
                                MediaCodec.BUFFER_FLAG_KEY_FRAME
                            } else {
                                0
                            },
                        )
                        muxer.writeSampleData(muxerAudioTrack, audioBuffer, info)
                        audioExtractor.advance()
                        written += size
                    }
                }
                if (totalEstimate > 0) {
                    // Rough progress: bytes written vs an estimate based on durations
                    onProgress((written.toFloat() / (totalEstimate / 1000L).coerceAtLeast(1L)).coerceIn(0f, 1f))
                }
            }
            onProgress(1f)
        } finally {
            try {
                muxer.stop()
            } catch (e: Exception) {
                Log.w(TAG, "Muxer stop failed", e)
            }
            muxer.release()
            videoExtractor.release()
            audioExtractor.release()
        }
    }

    private fun findTrack(extractor: MediaExtractor, mimePrefix: String): Int {
        for (i in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith(mimePrefix)) return i
        }
        return -1
    }

    // ==================================================================
    // Encoder plumbing
    // ==================================================================

    /** Picks a YUV input color format the encoder supports. */
    private fun selectColorFormat(encoder: MediaCodec): Int {
        val caps = encoder.codecInfo.getCapabilitiesForType(MIME_VIDEO)
        val formats = caps.colorFormats
        return when {
            formats.contains(MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar) ->
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar
            formats.contains(MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar) ->
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar
            else ->
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
        }
    }

    private fun feedEncoder(
        encoder: MediaCodec,
        frame: YuvFrame,
        colorFormat: Int,
        ptsUs: Long,
    ) {
        val packed = when (colorFormat) {
            MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar -> packNv12(frame)
            else -> YuvFrame.packI420(frame)
        }
        while (true) {
            val inIdx = encoder.dequeueInputBuffer(TIMEOUT_US)
            if (inIdx >= 0) {
                val buf = encoder.getInputBuffer(inIdx)!!
                buf.clear()
                buf.put(packed)
                encoder.queueInputBuffer(inIdx, 0, packed.size, ptsUs, 0)
                return
            }
        }
    }

    private fun signalEncoderEos(encoder: MediaCodec) {
        while (true) {
            val inIdx = encoder.dequeueInputBuffer(TIMEOUT_US)
            if (inIdx >= 0) {
                encoder.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                return
            }
        }
    }

    /**
     * Drains the encoder, writing samples to the muxer.
     *
     * @param onFormatChanged Called with the encoder output format; must
     *   return the muxer track index to write to
     * @param endOfStream When true, keeps draining until the EOS output buffer
     */
    private fun drainEncoder(
        encoder: MediaCodec,
        muxer: MediaMuxer,
        onFormatChanged: (MediaFormat) -> Int,
        muxerTrack: Int,
        endOfStream: Boolean,
    ): Int {
        val info = MediaCodec.BufferInfo()
        var track = muxerTrack
        var idleRounds = 0
        while (true) {
            val outIdx = encoder.dequeueOutputBuffer(info, TIMEOUT_US)
            when {
                outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    track = onFormatChanged(encoder.outputFormat)
                }
                outIdx >= 0 -> {
                    idleRounds = 0
                    val buf = encoder.getOutputBuffer(outIdx)
                    if (buf != null && info.size > 0 && track >= 0) {
                        buf.position(info.offset)
                        buf.limit(info.offset + info.size)
                        muxer.writeSampleData(track, buf, info)
                    }
                    encoder.releaseOutputBuffer(outIdx, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                        return track
                    }
                }
                outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                    if (!endOfStream) return track
                    if (++idleRounds > 200) return track
                }
            }
        }
    }

    /** Packs a frame as NV12 (Y plane + interleaved UV) for semi-planar encoders. */
    private fun packNv12(frame: YuvFrame): ByteArray {
        val w = frame.width
        val h = frame.height
        val cw = frame.chromaWidth
        val ch = frame.chromaHeight
        val out = ByteArray(w * h + 2 * cw * ch)
        var o = 0
        for (row in 0 until h) {
            System.arraycopy(frame.y, row * frame.rowStrideY, out, o, w)
            o += w
        }
        for (row in 0 until ch) {
            val uRow = row * frame.rowStrideU
            val vRow = row * frame.rowStrideV
            var x = 0
            while (x < cw) {
                out[o++] = frame.u[uRow + x * frame.pixelStrideU]
                out[o++] = frame.v[vRow + x * frame.pixelStrideV]
                x++
            }
        }
        return out
    }

    // ==================================================================
    // Single-file operations (expressed as one-clip projects)
    // ==================================================================

    override suspend fun trimVideo(
        inputPath: String,
        outputPath: String,
        startMs: Long,
        endMs: Long,
        onProgress: (Float) -> Unit,
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val info = videoRepository.getVideoInfo(inputPath).getOrNull()
                ?: return@withContext Result.error(MediaError.VideoError.NotFound(inputPath))
            val clip = VideoClip(
                uri = inputPath,
                name = File(inputPath).nameWithoutExtension,
                durationMs = info.durationMs,
                startTrimMs = startMs.coerceIn(0L, info.durationMs),
                endTrimMs = endMs.coerceIn(0L, info.durationMs),
                sourceWidth = info.width,
                sourceHeight = info.height,
                sourceRotation = info.rotation,
                hasAudio = info.hasAudio,
            ).normalized()
            renderSingleClip(clip, outputPath, onProgress)
        } catch (e: Exception) {
            Result.error(MediaError.VideoError.RenderingFailed("trimVideo", e))
        }
    }

    override suspend fun changeVideoSpeed(
        inputPath: String,
        outputPath: String,
        speed: Float,
        onProgress: (Float) -> Unit,
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val info = videoRepository.getVideoInfo(inputPath).getOrNull()
                ?: return@withContext Result.error(MediaError.VideoError.NotFound(inputPath))
            val clip = VideoClip(
                uri = inputPath,
                name = File(inputPath).nameWithoutExtension,
                durationMs = info.durationMs,
                endTrimMs = info.durationMs,
                speed = speed.coerceIn(VideoClip.MIN_SPEED, VideoClip.MAX_SPEED),
                sourceWidth = info.width,
                sourceHeight = info.height,
                sourceRotation = info.rotation,
                hasAudio = info.hasAudio,
            )
            renderSingleClip(clip, outputPath, onProgress)
        } catch (e: Exception) {
            Result.error(MediaError.VideoError.RenderingFailed("changeVideoSpeed", e))
        }
    }

    override suspend fun applyVideoTransform(
        inputPath: String,
        outputPath: String,
        transform: VideoTransform,
        onProgress: (Float) -> Unit,
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val info = videoRepository.getVideoInfo(inputPath).getOrNull()
                ?: return@withContext Result.error(MediaError.VideoError.NotFound(inputPath))
            val clip = VideoClip(
                uri = inputPath,
                name = File(inputPath).nameWithoutExtension,
                durationMs = info.durationMs,
                endTrimMs = info.durationMs,
                rotation = transform.rotation,
                flipHorizontal = transform.flipHorizontal,
                flipVertical = transform.flipVertical,
                cropX = transform.crop?.x ?: 0f,
                cropY = transform.crop?.y ?: 0f,
                cropW = transform.crop?.width ?: 1f,
                cropH = transform.crop?.height ?: 1f,
                brightness = transform.brightness,
                contrast = transform.contrast,
                saturation = transform.saturation,
                sourceWidth = info.width,
                sourceHeight = info.height,
                sourceRotation = info.rotation,
                hasAudio = info.hasAudio,
            ).normalized()
            val project = singleClipProject(clip).let { p ->
                if (transform.scale != null) {
                    p.copy(resolution = transform.scale)
                } else {
                    p
                }
            }
            renderProjectVideo(project, outputPath, onProgress)
        } catch (e: Exception) {
            Result.error(MediaError.VideoError.RenderingFailed("applyVideoTransform", e))
        }
    }

    override suspend fun concatVideos(
        inputPaths: List<String>,
        outputPath: String,
        onProgress: (Float) -> Unit,
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            if (inputPaths.isEmpty()) {
                return@withContext Result.error(MediaError.VideoError.NoVideoClips)
            }
            val clips = mutableListOf<VideoClip>()
            var offsetMs = 0L
            var firstSize: Pair<Int, Int>? = null
            for (path in inputPaths) {
                val info = videoRepository.getVideoInfo(path).getOrNull()
                    ?: return@withContext Result.error(MediaError.VideoError.NotFound(path))
                if (firstSize == null) {
                    firstSize = info.displayWidth to info.displayHeight
                }
                val clip = VideoClip(
                    uri = path,
                    name = File(path).nameWithoutExtension,
                    offsetMs = offsetMs,
                    durationMs = info.durationMs,
                    endTrimMs = info.durationMs,
                    sourceWidth = info.width,
                    sourceHeight = info.height,
                    sourceRotation = info.rotation,
                    hasAudio = info.hasAudio,
                )
                clips.add(clip)
                offsetMs += clip.timelineDurationMs
            }
            val (w, h) = firstSize!!
            val project = singleClipProject(clips.first()).copy(
                videoTracks = listOf(
                    VideoTrack(id = 1, name = "Video 1", clips = clips.toMutableList()),
                ),
                resolution = org.videomator.domain.model.video.VideoResolution(
                    YuvFrame.even(w), YuvFrame.even(h),
                ),
            )
            renderProjectVideo(project, outputPath, onProgress)
        } catch (e: Exception) {
            Result.error(MediaError.VideoError.RenderingFailed("concatVideos", e))
        }
    }

    override suspend fun extractAudioFromVideo(
        inputPath: String,
        outputPath: String,
        onProgress: (Float) -> Unit,
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val pcm = MediaPcmDecoder().decodeToStereo44k(inputPath)
            WavEncoder.write(pcm, File(outputPath))
            onProgress(1f)
            Result.success(outputPath)
        } catch (e: Exception) {
            Result.error(MediaError.VideoError.DecodingFailed(inputPath, e))
        }
    }

    // ==================================================================
    // Helpers
    // ==================================================================

    private suspend fun renderSingleClip(
        clip: VideoClip,
        outputPath: String,
        onProgress: (Float) -> Unit,
    ): Result<String> {
        return renderProjectVideo(singleClipProject(clip), outputPath, onProgress)
    }

    private fun singleClipProject(clip: VideoClip): Project = Project(
        name = clip.name,
        tracks = emptyList(),
        videoTracks = listOf(
            VideoTrack(id = 1, name = "Video 1", clips = mutableListOf(clip)),
        ),
    )
}
