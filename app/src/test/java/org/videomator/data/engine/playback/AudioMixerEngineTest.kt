package org.videomator.data.engine.playback

import org.videomator.domain.model.audio.TrackClip
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sin

/**
 * Regression tests for the mixing math of [AudioMixerEngine].
 *
 * Bug being locked in: the mixer computed the source read position by
 * converting the timeline frame position to whole milliseconds and back
 * (`relMs = frames * 1000 / SAMPLE_RATE` in integer arithmetic). Every ~44
 * consecutive output frames then read the SAME source frame (1 ms
 * sample-and-hold), and chunk boundaries skipped/repeated up to 44 frames:
 * playing a clean file sounded heavily distorted ("unrecognizable"), even
 * though RMS/channel metrics looked plausible — which is why the earlier
 * resampler fix did not catch it.
 */
class AudioMixerEngineTest {

    private val sr = AudioPcmCache.SAMPLE_RATE
    private val ch = AudioPcmCache.CHANNELS
    private val chunkFrames = AudioMixerEngine.CHUNK_FRAMES

    /** Deterministic stereo signal: different sines per channel. */
    private fun stereoSignal(frames: Int): ShortArray {
        val out = ShortArray(frames * ch)
        for (f in 0 until frames) {
            val t = f.toDouble() / sr
            val l = (9000 * sin(2 * Math.PI * 440.0 * t) +
                5000 * sin(2 * Math.PI * 1234.5 * t) +
                2500 * sin(2 * Math.PI * 7777.7 * t)).toInt()
            val r = (7000 * sin(2 * Math.PI * 330.0 * t) +
                3000 * sin(2 * Math.PI * 2222.2 * t)).toInt()
            out[f * ch] = l.toShort()
            out[f * ch + 1] = r.toShort()
        }
        return out
    }

    private fun clip(
        sourceFrames: Int,
        offsetMs: Long = 0L,
        durationMs: Long = sourceFrames * 1000L / sr,
        startTrimMs: Long = 0L,
        endTrimMs: Long = durationMs,
        volume: Float = 1f,
        speed: Float = 1f,
        fadeInMs: Long = 0L,
        fadeOutMs: Long = 0L,
    ): TrackClip = TrackClip(
        id = "test-clip",
        uri = "/dev/null",
        name = "test",
        offsetMs = offsetMs,
        durationMs = durationMs,
        volume = volume,
        pitch = 0f,
        speed = speed,
        startTrimMs = startTrimMs,
        endTrimMs = endTrimMs,
        fadeInMs = fadeInMs,
        fadeOutMs = fadeOutMs,
    )

    /** Renders [frames] timeline frames of the clip, chunked like the real mix loop. */
    private fun render(c: TrackClip, pcm: ShortArray, frames: Int): ShortArray {
        val out = ShortArray(frames * ch)
        var pos = 0
        while (pos < frames) {
            val n = minOf(chunkFrames, frames - pos)
            val chunk = ShortArray(n * ch)
            AudioMixerEngine.mixClipPcmInto(c, 1f, pos.toLong(), n, pcm, chunk)
            System.arraycopy(chunk, 0, out, pos * ch, n * ch)
            pos += n
        }
        return out
    }

    @Test
    fun `default clip renders the source PCM unchanged`() {
        // THE regression test: with default parameters (volume 1, speed 1,
        // no trims/fades) the mix must be bit-exact.
        val frames = 3 * sr // 3 seconds
        val pcm = stereoSignal(frames)
        val c = clip(sourceFrames = frames)
        assertArrayEquals(pcm, render(c, pcm, frames))
    }

    @Test
    fun `speed 2x reads every second source frame`() {
        val frames = sr // 1 second of source
        val pcm = stereoSignal(frames)
        val c = clip(sourceFrames = frames, speed = 2f)
        // Timeline duration halves: 500 ms = frames/2 timeline frames
        val out = render(c, pcm, frames / 2)
        for (k in 0 until frames / 2) {
            assertEquals("L@$k", pcm[(2 * k) * ch].toInt(), out[k * ch].toInt())
            assertEquals("R@$k", pcm[(2 * k) * ch + 1].toInt(), out[k * ch + 1].toInt())
        }
    }

    @Test
    fun `start trim skips the beginning of the source`() {
        val frames = sr
        val pcm = stereoSignal(frames)
        val trimFrames = sr / 2 // 500 ms trimmed away
        val c = clip(
            sourceFrames = frames,
            startTrimMs = 500L,
            endTrimMs = frames * 1000L / sr,
        )
        val out = render(c, pcm, trimFrames)
        for (k in 0 until trimFrames) {
            assertEquals(pcm[(trimFrames + k) * ch].toInt(), out[k * ch].toInt())
        }
    }

    @Test
    fun `clip offset leaves silence before the clip starts`() {
        val frames = sr
        val pcm = stereoSignal(frames)
        val c = clip(sourceFrames = frames, offsetMs = 2000L)
        // 0..500 ms: the clip starts at 2000 ms, so everything is silent
        val before = render(c, pcm, sr / 2)
        assertTrue(before.all { it.toInt() == 0 })
        // From the clip start the source is rendered
        val out = ShortArray(chunkFrames * ch)
        AudioMixerEngine.mixClipPcmInto(c, 1f, 2000L * sr / 1000, chunkFrames, pcm, out)
        assertEquals(pcm[0].toInt(), out[0].toInt())
        assertEquals(pcm[1].toInt(), out[1].toInt())
    }

    @Test
    fun `fade in applies a linear ramp`() {
        val frames = 3 * sr
        val pcm = stereoSignal(frames)
        val c = clip(sourceFrames = frames, fadeInMs = 1000L)
        val out = render(c, pcm, frames)
        assertEquals(0, out[0].toInt()) // gain 0 at t=0
        val half = sr / 2 // 500 ms -> gain ~0.5
        assertTrue(abs(out[half * ch].toInt() - pcm[half * ch] / 2) <= 1)
        assertEquals(pcm[sr * ch].toInt(), out[sr * ch].toInt()) // gain 1 after 1 s
    }

    @Test
    fun `volume scales the output`() {
        val frames = sr
        val pcm = stereoSignal(frames)
        val c = clip(sourceFrames = frames, volume = 0.5f)
        val out = render(c, pcm, frames)
        for (k in 0 until frames) {
            assertTrue(abs(out[k * ch].toInt() - pcm[k * ch] / 2) <= 1)
        }
    }
}
