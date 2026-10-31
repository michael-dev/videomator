package org.videomator.data.engine.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile

/**
 * Unit tests for [WavHeader]: canonical RIFF/WAVE header layout and the
 * size patching used by the streamed microphone recorder.
 */
class WavHeaderTest {

    private fun u32le(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)

    private fun u16le(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)

    private fun ascii(bytes: ByteArray, offset: Int, len: Int): String =
        String(bytes.copyOfRange(offset, offset + len), Charsets.US_ASCII)

    @Test
    fun `header has the canonical RIFF layout`() {
        val bos = ByteArrayOutputStream()
        WavHeader.write(bos, channels = 1, sampleRate = 44100, dataBytes = 1000)
        val h = bos.toByteArray()
        assertEquals(WavHeader.HEADER_BYTES, h.size)
        assertEquals("RIFF", ascii(h, 0, 4))
        assertEquals(36 + 1000, u32le(h, 4))
        assertEquals("WAVE", ascii(h, 8, 4))
        assertEquals("fmt ", ascii(h, 12, 4))
        assertEquals(16, u32le(h, 16))
        assertEquals(1, u16le(h, 20))          // PCM
        assertEquals(1, u16le(h, 22))          // mono
        assertEquals(44100, u32le(h, 24))
        assertEquals(44100 * 2, u32le(h, 28))  // byte rate
        assertEquals(2, u16le(h, 32))          // block align
        assertEquals(16, u16le(h, 34))         // bits per sample
        assertEquals("data", ascii(h, 36, 4))
        assertEquals(1000, u32le(h, 40))
    }

    @Test
    fun `stereo header uses the right byte rate and block align`() {
        val bos = ByteArrayOutputStream()
        WavHeader.write(bos, channels = 2, sampleRate = 48000, dataBytes = 0)
        val h = bos.toByteArray()
        assertEquals(2, u16le(h, 22))
        assertEquals(48000, u32le(h, 24))
        assertEquals(48000 * 4, u32le(h, 28))
        assertEquals(4, u16le(h, 32))
    }

    @Test
    fun `patchSizes rewrites the RIFF and data sizes in place`() {
        val file = File.createTempFile("wavtest", ".wav")
        try {
            RandomAccessFile(file, "rw").use { raf ->
                WavHeader.write(raf, channels = 1, sampleRate = 44100, dataBytes = 0)
                raf.write(ByteArray(2000)) // payload
                WavHeader.patchSizes(raf, 2000)
            }
            val bytes = file.readBytes()
            assertEquals(36 + 2000, u32le(bytes, 4))
            assertEquals(2000, u32le(bytes, 40))
            assertEquals(WavHeader.HEADER_BYTES + 2000, bytes.size)
            assertTrue(ascii(bytes, 0, 4) == "RIFF")
        } finally {
            file.delete()
        }
    }
}
