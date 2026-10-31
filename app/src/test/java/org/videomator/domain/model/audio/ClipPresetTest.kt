package org.videomator.domain.model.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for [ClipPreset] (one-tap effect presets on audio clips).
 */
class ClipPresetTest {

    private fun clip(
        volume: Float = 1f,
        pitch: Float = 0f,
        speed: Float = 1f,
        fadeInMs: Long = 0L,
        fadeOutMs: Long = 0L,
    ) = TrackClip(
        id = "c1",
        uri = "/tmp/a.wav",
        name = "a",
        durationMs = 10_000L,
        endTrimMs = 10_000L,
        volume = volume,
        pitch = pitch,
        speed = speed,
        fadeInMs = fadeInMs,
        fadeOutMs = fadeOutMs,
    )

    @Test
    fun `preset overrides only the fields it defines`() {
        val deep = ClipPreset.byId("deep")!!
        val out = deep.applyTo(clip(volume = 1.5f, speed = 2f))
        assertEquals(-6f, out.pitch, 0.001f)
        // Untouched fields keep the clip's values
        assertEquals(1.5f, out.volume, 0.001f)
        assertEquals(2f, out.speed, 0.001f)
        assertEquals(0L, out.fadeInMs)
    }

    @Test
    fun `reset preset restores defaults`() {
        val reset = ClipPreset.byId("reset")!!
        val out = reset.applyTo(clip(volume = 1.8f, pitch = 7f, speed = 3f, fadeInMs = 900L, fadeOutMs = 400L))
        assertEquals(1f, out.volume, 0.001f)
        assertEquals(0f, out.pitch, 0.001f)
        assertEquals(1f, out.speed, 0.001f)
        assertEquals(0L, out.fadeInMs)
        assertEquals(0L, out.fadeOutMs)
    }

    @Test
    fun `preset values are clamped to the clip limits`() {
        val loud = ClipPreset("x", "x", volume = 99f)
        assertEquals(TrackClip.MAX_VOLUME, loud.applyTo(clip()).volume, 0.001f)
        val highPitch = ClipPreset("x", "x", pitch = 99f)
        assertEquals(TrackClip.MAX_PITCH, highPitch.applyTo(clip()).pitch, 0.001f)
        val fast = ClipPreset("x", "x", speed = 99f)
        assertEquals(TrackClip.MAX_SPEED, fast.applyTo(clip()).speed, 0.001f)
    }

    @Test
    fun `isNoOpOn detects a preset that changes nothing`() {
        val reset = ClipPreset.byId("reset")!!
        assertTrue(reset.isNoOpOn(clip()))
        assertFalse(reset.isNoOpOn(clip(volume = 0.5f)))
    }

    @Test
    fun `all audio presets have unique ids and labels`() {
        assertEquals(ClipPreset.AUDIO.size, ClipPreset.AUDIO.map { it.id }.toSet().size)
        assertEquals(ClipPreset.AUDIO.size, ClipPreset.AUDIO.map { it.label }.toSet().size)
    }
}
