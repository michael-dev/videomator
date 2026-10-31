package org.videomator.data.engine.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sin

/**
 * Unit tests for the DSP building blocks of the real-time engine.
 */
class SolaProcessorTest {

    private val sr = 44100
    private val channels = 2

    /** Generates one second of a 440 Hz sine in interleaved stereo PCM. */
    private fun sine(freqHz: Float, seconds: Float, amplitude: Int = Short.MAX_VALUE / 2): ShortArray {
        val frames = (sr * seconds).toInt()
        val out = ShortArray(frames * channels)
        for (f in 0 until frames) {
            val v = (amplitude * sin(2 * Math.PI * freqHz * f / sr)).toInt()
            out[f * channels] = v.toShort()
            out[f * channels + 1] = v.toShort()
        }
        return out
    }

    private fun dominantFrequency(pcm: ShortArray): Float {
        // Zero-crossing based rough frequency estimation (mono mixdown)
        val frames = pcm.size / channels
        var crossings = 0
        var prev = pcm[0].toInt()
        var first = -1
        var last = -1
        for (f in 1 until frames) {
            val v = (pcm[f * channels].toInt() + pcm[f * channels + 1].toInt()) / 2
            if (prev < 0 && v >= 0) {
                crossings++
                if (first < 0) first = f
                last = f
            }
            prev = v
        }
        if (crossings < 2) return 0f
        val cycles = crossings - 1
        return cycles * sr.toFloat() / (last - first)
    }

    @Test
    fun `resample up shortens buffer`() {
        val input = sine(440f, 1f)
        val out = SolaProcessor.resample(input, channels, 2f)
        assertEquals(input.size / 2, out.size)
    }

    @Test
    fun `resample down lengthens buffer`() {
        val input = sine(440f, 1f)
        val out = SolaProcessor.resample(input, channels, 0.5f)
        assertEquals(input.size * 2, out.size)
    }

    @Test
    fun `pitch shift preserves duration`() {
        val input = sine(440f, 1f)
        val out = SolaProcessor.pitchShift(input, channels, 5f)
        // Duration must stay (within the SOLA window tolerance)
        val tolerance = 4096 * channels
        assertTrue(abs(out.size - input.size) <= tolerance)
    }

    @Test
    fun `pitch shift of a sine raises frequency`() {
        val input = sine(440f, 1f)
        val baseFreq = dominantFrequency(input)
        val out = SolaProcessor.pitchShift(input, channels, 12f)
        val shiftedFreq = dominantFrequency(out)
        // One octave up: the measured frequency should roughly double
        assertTrue("expected ~${baseFreq * 2} Hz, got $shiftedFreq Hz", shiftedFreq > baseFreq * 1.6f)
    }

    @Test
    fun `time stretch longer output keeps amplitude`() {
        val input = sine(440f, 1f)
        val out = SolaProcessor.timeStretch(input, channels, 1.5f)
        assertTrue(out.size > input.size)
        val peak = out.maxOf { abs(it.toInt()) }
        assertTrue(peak > 8000)
    }

    @Test
    fun `time stretch preserves the dominant frequency when lengthening`() {
        val input = sine(440f, 2f)
        val out = SolaProcessor.timeStretch(input, channels, 1.5f)
        val f = dominantFrequency(out)
        assertTrue("expected ~440 Hz after 1.5x stretch, got $f Hz", abs(f - 440f) < 440f * 0.05f)
    }

    @Test
    fun `time stretch preserves the dominant frequency when shortening`() {
        val input = sine(440f, 2f)
        val out = SolaProcessor.timeStretch(input, channels, 0.7f)
        assertTrue(out.size < input.size)
        val f = dominantFrequency(out)
        assertTrue("expected ~440 Hz after 0.7x stretch, got $f Hz", abs(f - 440f) < 440f * 0.05f)
    }

    @Test
    fun `resample preserves channel separation`() {
        // Left channel constant +1000, right channel constant -1000:
        // after any resampling the channels must stay separate.
        val frames = sr
        val pcm = ShortArray(frames * channels)
        for (i in 0 until frames) {
            pcm[i * channels] = 1000
            pcm[i * channels + 1] = -1000
        }
        val out = SolaProcessor.resample(pcm, channels, 48000f / 44100f)
        assertTrue(out.size > 0)
        for (i in 0 until out.size / channels) {
            assertEquals(1000, out[i * channels].toInt())
            assertEquals(-1000, out[i * channels + 1].toInt())
        }
    }

    @Test
    fun `resample of identity returns same buffer`() {
        val input = sine(440f, 0.1f)
        val out = SolaProcessor.resample(input, channels, 1f)
        assertEquals(input.size, out.size)
        assertTrue(input contentEquals out)
    }
}
