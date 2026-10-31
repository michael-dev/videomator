package org.videomator.data.engine.playback

import java.io.OutputStream
import java.io.RandomAccessFile

/**
 * RIFF/WAVE header writer for 16-bit PCM files.
 *
 * Pure JVM (no Android APIs) so it can be unit-tested. Used both for one-shot
 * exports (via [WavEncoder]) and for streamed microphone recordings, where the
 * sizes are unknown at start and patched on stop with [patchSizes].
 */
object WavHeader {

    /** Size in bytes of a canonical 16-bit PCM WAV header. */
    const val HEADER_BYTES = 44

    /**
     * Writes a canonical 44-byte WAV header for 16-bit PCM.
     *
     * @param os Destination stream
     * @param channels Number of channels
     * @param sampleRate Sample rate in Hz
     * @param dataBytes Size of the PCM payload in bytes (0 for a placeholder)
     */
    fun write(os: OutputStream, channels: Int, sampleRate: Int, dataBytes: Int) {
        os.write(headerBytes(channels, sampleRate, dataBytes))
    }

    /** Same as [write] but for a seekable file (streaming recorder). */
    fun write(file: RandomAccessFile, channels: Int, sampleRate: Int, dataBytes: Int) {
        file.write(headerBytes(channels, sampleRate, dataBytes))
    }

    private fun headerBytes(channels: Int, sampleRate: Int, dataBytes: Int): ByteArray {
        val header = ByteArray(HEADER_BYTES)
        var p = 0

        fun ascii(s: String) {
            for (c in s) header[p++] = c.code.toByte()
        }
        fun u16(v: Int) {
            header[p++] = (v and 0xFF).toByte()
            header[p++] = ((v shr 8) and 0xFF).toByte()
        }
        fun u32(v: Int) {
            header[p++] = (v and 0xFF).toByte()
            header[p++] = ((v shr 8) and 0xFF).toByte()
            header[p++] = ((v shr 16) and 0xFF).toByte()
            header[p++] = ((v shr 24) and 0xFF).toByte()
        }

        ascii("RIFF")
        u32(36 + dataBytes)
        ascii("WAVE")
        ascii("fmt ")
        u32(16)                          // fmt chunk size
        u16(1)                           // PCM
        u16(channels)
        u32(sampleRate)
        u32(sampleRate * channels * 2)   // byte rate
        u16(channels * 2)                // block align
        u16(16)                          // bits per sample
        ascii("data")
        u32(dataBytes)
        return header
    }

    /**
     * Patches the RIFF chunk size (offset 4) and the data chunk size
     * (offset 40) of an already-written header — used when streaming a
     * recording whose final length is only known at stop.
     */
    fun patchSizes(file: RandomAccessFile, dataBytes: Int) {
        file.seek(4)
        writeU32(file, 36 + dataBytes)
        file.seek(40)
        writeU32(file, dataBytes)
    }

    private fun writeU32(file: RandomAccessFile, v: Int) {
        file.write(v and 0xFF)
        file.write((v shr 8) and 0xFF)
        file.write((v shr 16) and 0xFF)
        file.write((v shr 24) and 0xFF)
    }
}
