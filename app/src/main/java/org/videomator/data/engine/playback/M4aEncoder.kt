package org.videomator.data.engine.playback

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File

/**
 * M4A (AAC LC) encoder for interleaved stereo 16-bit PCM at 44.1 kHz,
 * built on MediaCodec + MediaMuxer.
 */
object M4aEncoder {

    private const val SAMPLE_RATE = AudioPcmCache.SAMPLE_RATE
    private const val CHANNELS = AudioPcmCache.CHANNELS
    const val DEFAULT_BIT_RATE = 192_000
    private const val MIME = MediaFormat.MIMETYPE_AUDIO_AAC

    /**
     * Encodes the given PCM into an .m4a file.
     *
     * @param pcm Interleaved stereo 16-bit PCM at 44.1 kHz
     * @param outFile Destination file (will be created)
     * @param bitRate Target AAC bitrate in bits per second
     * @throws IllegalStateException when the device has no AAC encoder
     */
    fun encode(pcm: ShortArray, outFile: File, bitRate: Int = DEFAULT_BIT_RATE) {
        outFile.parentFile?.mkdirs()
        val format = MediaFormat.createAudioFormat(MIME, SAMPLE_RATE, CHANNELS).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, bitRate.coerceIn(32_000, 512_000))
        }

        val codec = MediaCodec.createEncoderByType(MIME)
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()

        val muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var muxerStarted = false
        var trackIndex = -1

        val bufferInfo = MediaCodec.BufferInfo()
        val frameSize = 4096 // samples per input submission
        var inputOffset = 0
        var inputDone = false
        var outputDone = false

        try {
            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)!!
                        inBuf.clear()
                        // PCM 16-bit input buffers are little-endian
                        inBuf.order(java.nio.ByteOrder.LITTLE_ENDIAN)
                        val remaining = pcm.size - inputOffset
                        // Never write past the buffer capacity: some codecs
                        // expose input buffers smaller than frameSize * 2
                        // (BufferOverflowException otherwise).
                        val count = minOf(frameSize, remaining, inBuf.remaining() / 2)
                        for (i in 0 until count) {
                            inBuf.putShort(pcm[inputOffset + i])
                        }
                        inputOffset += count
                        val eos = count <= 0
                        codec.queueInputBuffer(
                            inIdx,
                            0,
                            count * 2,
                            ((inputOffset / CHANNELS) * 1_000_000L) / SAMPLE_RATE,
                            if (eos) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0
                        )
                        if (eos) inputDone = true
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(bufferInfo, 10_000)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        trackIndex = muxer.addTrack(codec.outputFormat)
                        muxer.start()
                        muxerStarted = true
                    }
                    outIdx >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIdx)!!
                        outBuf.position(bufferInfo.offset)
                        outBuf.limit(bufferInfo.offset + bufferInfo.size)
                        if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) {
                            bufferInfo.size = 0
                        }
                        if (bufferInfo.size > 0 && muxerStarted) {
                            muxer.writeSampleData(trackIndex, outBuf, bufferInfo)
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if (bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                            outputDone = true
                        }
                    }
                }
            }
        if (!muxerStarted) {
            throw IllegalStateException("AAC encoder never produced an output format")
        }
        } finally {
            try {
                codec.stop()
            } catch (e: Exception) {
                // ignore
            }
            codec.release()
            if (muxerStarted) {
                try {
                    muxer.stop()
                } catch (e: Exception) {
                    // ignore
                }
            }
            muxer.release()
        }
    }

    /**
     * Encodes PCM to a temp file and copies the result to the given stream
     * (SAF output streams are not seekable, MediaMuxer needs a real file).
     */
    fun encodeToStream(
        pcm: ShortArray,
        tempDir: File,
        os: java.io.OutputStream,
        bitRate: Int = DEFAULT_BIT_RATE,
    ) {
        // createTempFile does not create the parent directory: without this
        // the call fails with "No such file or directory" and the SAF output
        // file is left at 0 bytes.
        tempDir.mkdirs()
        val temp = File.createTempFile("export_", ".m4a", tempDir)
        try {
            encode(pcm, temp, bitRate)
            temp.inputStream().use { input ->
                os.use { output ->
                    input.copyTo(output)
                }
            }
        } finally {
            temp.delete()
        }
    }
}
