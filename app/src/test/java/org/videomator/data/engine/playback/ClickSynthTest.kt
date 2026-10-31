package org.videomator.data.engine.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * Unit tests for [ClickSynth] (the metronome click generator).
 */
class ClickSynthTest {

    private val sr = 44100

    @Test
    fun `click length matches duration and is stereo`() {
        val click = ClickSynth.click(sr, 1200f, 30, accent = false)
        assertEquals(sr * 30 / 1000 * 2, click.size)
    }

    @Test
    fun `stereo channels are identical`() {
        val click = ClickSynth.click(sr, 1200f, 30, accent = true)
        for (f in 0 until click.size / 2) {
            assertEquals(click[f * 2], click[f * 2 + 1])
        }
    }

    @Test
    fun `accent click is louder than a normal click`() {
        val accent = ClickSynth.click(sr, 1800f, 30, accent = true)
        val normal = ClickSynth.click(sr, 1200f, 30, accent = false)
        val accentPeak = accent.maxOf { abs(it.toInt()) }
        val normalPeak = normal.maxOf { abs(it.toInt()) }
        assertTrue(accentPeak > normalPeak)
    }

    @Test
    fun `click decays over time`() {
        val click = ClickSynth.click(sr, 1200f, 50, accent = true)
        val frames = click.size / 2
        val earlyPeak = click.take(frames / 4).maxOf { abs(it.toInt()) }
        val latePeak = click.takeLast(frames / 4).maxOf { abs(it.toInt()) }
        assertTrue("early=$earlyPeak should exceed late=$latePeak", earlyPeak > latePeak)
    }

    @Test
    fun `accent uses a higher pitch than a normal click`() {
        // Zero-crossing count over a fixed window: accent (1800 Hz) > normal (1200 Hz)
        fun crossings(click: ShortArray): Int {
            var n = 0
            var prev = click[0].toInt()
            for (i in 2 until click.size step 2) {
                val v = click[i].toInt()
                if (prev < 0 && v >= 0) n++
                prev = v
            }
            return n
        }
        val accent = ClickSynth.click(sr, 1800f, 30, accent = true)
        val normal = ClickSynth.click(sr, 1200f, 30, accent = false)
        assertTrue(crossings(accent) > crossings(normal))
    }
}
