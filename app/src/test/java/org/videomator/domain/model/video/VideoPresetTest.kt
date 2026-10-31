package org.videomator.domain.model.video

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Unit tests for [VideoPreset] (one-tap color presets on video clips).
 */
class VideoPresetTest {

    private fun clip(
        brightness: Float = 0f,
        contrast: Float = 1f,
        saturation: Float = 1f,
        volume: Float = 1f,
    ) = VideoClip(
        id = "v1",
        uri = "/tmp/v.mp4",
        name = "v",
        durationMs = 10_000L,
        endTrimMs = 10_000L,
        brightness = brightness,
        contrast = contrast,
        saturation = saturation,
        volume = volume,
    )

    @Test
    fun `black and white preset zeroes saturation and keeps the rest`() {
        val bw = VideoPreset.byId("bw")!!
        val out = bw.applyTo(clip(contrast = 1.3f, volume = 0.7f))
        assertEquals(0f, out.saturation, 0.001f)
        assertEquals(1.3f, out.contrast, 0.001f)
        assertEquals(0.7f, out.volume, 0.001f)
    }

    @Test
    fun `original preset restores neutral color`() {
        val original = VideoPreset.byId("original")!!
        val out = original.applyTo(clip(brightness = 0.4f, contrast = 0.5f, saturation = 1.8f))
        assertEquals(0f, out.brightness, 0.001f)
        assertEquals(1f, out.contrast, 0.001f)
        assertEquals(1f, out.saturation, 0.001f)
    }

    @Test
    fun `mute audio preset zeroes the volume only`() {
        val mute = VideoPreset.byId("mute-audio")!!
        val out = mute.applyTo(clip(saturation = 1.5f))
        assertEquals(0f, out.volume, 0.001f)
        assertEquals(1.5f, out.saturation, 0.001f)
    }

    @Test
    fun `preset values are clamped`() {
        val p = VideoPreset("x", "x", brightness = 5f, contrast = -3f, saturation = 99f)
        val out = p.applyTo(clip())
        assertEquals(1f, out.brightness, 0.001f)
        assertEquals(0f, out.contrast, 0.001f)
        assertEquals(2f, out.saturation, 0.001f)
    }

    @Test
    fun `all video presets have unique ids`() {
        assertEquals(VideoPreset.VIDEO.size, VideoPreset.VIDEO.map { it.id }.toSet().size)
    }
}
