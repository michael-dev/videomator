package org.videomator.data.engine.playback

import java.io.File
import java.io.OutputStream

/**
 * WAV (RIFF) encoder for interleaved stereo 16-bit PCM at 44.1 kHz.
 * Writes a complete file in one shot; sizes are patched after the payload.
 */
object WavEncoder {

    private const val SAMPLE_RATE = AudioPcmCache.SAMPLE_RATE
    private const val CHANNELS = AudioPcmCache.CHANNELS

    /**
     * Writes the given PCM data as a WAV file.
     */
    fun write(pcm: ShortArray, outFile: File) {
        outFile.parentFile?.mkdirs()
        outFile.outputStream().use { os ->
            writeHeader(os, pcm.size * 2)
            writePayload(os, pcm)
        }
    }

    /**
     * Streams the WAV into the given [OutputStream].
     */
    fun write(pcm: ShortArray, os: OutputStream) {
        writeHeader(os, pcm.size * 2)
        writePayload(os, pcm)
    }

    private fun writeHeader(os: OutputStream, dataBytes: Int) {
        WavHeader.write(os, CHANNELS, SAMPLE_RATE, dataBytes)
    }

    private fun writePayload(os: OutputStream, pcm: ShortArray) {
        val buf = java.nio.ByteBuffer.allocate(8192)
        buf.order(java.nio.ByteOrder.LITTLE_ENDIAN)
        var i = 0
        while (i < pcm.size) {
            buf.clear()
            val count = minOf(pcm.size - i, buf.capacity() / 2)
            for (k in 0 until count) {
                buf.putShort(pcm[i + k])
            }
            os.write(buf.array(), 0, count * 2)
            i += count
        }
    }
}
