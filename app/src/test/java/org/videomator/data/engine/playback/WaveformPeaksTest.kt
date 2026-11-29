package org.videomator.data.engine.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [WaveformPeaks.fromPcm] (waveform used by the audio import
 * trim dialog).
 */
class WaveformPeaksTest {

    @Test
    fun `silence produces zero peaks`() {
        val pcm = ShortArray(44100 * 2) // 1s stereo silence
        val peaks = WaveformPeaks.fromPcm(pcm, channels = 2, count = 100)
        assertEquals(100, peaks.size)
        assertTrue(peaks.all { it == 0f })
    }

    @Test
    fun `full-scale signal produces peaks near 1`() {
        val pcm = ShortArray(44100 * 2) { Short.MAX_VALUE }
        val peaks = WaveformPeaks.fromPcm(pcm, channels = 2, count = 50)
        assertEquals(50, peaks.size)
        assertTrue(peaks.all { it > 0.99f })
    }

    @Test
    fun `peak is localized in the right bucket`() {
        // 1s stereo, silent except the second half at half scale
        val pcm = ShortArray(44100 * 2)
        for (f in 22050 until 44100) {
            pcm[f * 2] = 16384
            pcm[f * 2 + 1] = 16384
        }
        val peaks = WaveformPeaks.fromPcm(pcm, channels = 2, count = 10)
        assertEquals(10, peaks.size)
        // first half silent, second half ~0.5
        assertTrue(peaks.take(5).all { it == 0f })
        assertTrue(peaks.drop(5).all { it > 0.49f && it < 0.51f })
    }

    @Test
    fun `empty pcm returns zeroed array of the requested size`() {
        val peaks = WaveformPeaks.fromPcm(ShortArray(0), channels = 2, count = 32)
        assertEquals(32, peaks.size)
        assertTrue(peaks.all { it == 0f })
    }
}
