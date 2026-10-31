package org.videomator.data.engine.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.videomator.domain.model.audio.TrackClip

/**
 * Unit tests for the per-track stereo pan in [AudioMixerEngine.mixClipPcmInto].
 */
class PanMixTest {

    private val sr = 44100
    private val channels = 2

    private fun clip() = TrackClip(
        id = "c",
        uri = "/tmp/x.wav",
        name = "x",
        offsetMs = 0L,
        durationMs = 1000L,
        endTrimMs = 1000L,
        volume = 1f,
    )

    /** Constant PCM: both channels at [v]. */
    private fun constPcm(v: Int, seconds: Float = 1f): ShortArray {
        val frames = (sr * seconds).toInt()
        return ShortArray(frames * channels) { v.toShort() }
    }

    private fun mix(pan: Float): ShortArray {
        val pcm = constPcm(10000)
        val frames = sr / 10 // 100 ms
        val out = ShortArray(frames * channels)
        AudioMixerEngine.mixClipPcmInto(
            clip(), 1f, 0L, frames, pcm, out, trackPan = pan
        )
        return out
    }

    @Test
    fun `center pan keeps both channels`() {
        val out = mix(0f)
        assertEquals(10000, out[0].toInt())
        assertEquals(10000, out[1].toInt())
    }

    @Test
    fun `full left pan silences the right channel`() {
        val out = mix(-1f)
        assertEquals(10000, out[0].toInt())
        assertEquals(0, out[1].toInt())
    }

    @Test
    fun `full right pan silences the left channel`() {
        val out = mix(1f)
        assertEquals(0, out[0].toInt())
        assertEquals(10000, out[1].toInt())
    }

    @Test
    fun `half right pan attenuates the left side`() {
        val out = mix(0.5f)
        // pan=+0.5 leans right: left gain = 1 - 0.5 = 0.5 -> 5000; right stays 10000
        assertEquals(5000, out[0].toInt())
        assertEquals(10000, out[1].toInt())
    }

    @Test
    fun `pan is clamped outside the -1 to 1 range`() {
        val out = mix(5f)
        assertEquals(0, out[0].toInt())
        assertTrue(out[1].toInt() > 0)
    }
}
