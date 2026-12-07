package org.videomator.domain.model.video

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class SlideshowTest {

    @Test
    fun `zoom grows linearly from 1 to max`() {
        assertEquals(1f, Slideshow.kenBurnsZoom(0L, 4000L), 1e-6f)
        assertEquals(1f + (Slideshow.KEN_BURNS_MAX_ZOOM - 1f) / 2f, Slideshow.kenBurnsZoom(2000L, 4000L), 1e-6f)
        assertEquals(Slideshow.KEN_BURNS_MAX_ZOOM, Slideshow.kenBurnsZoom(4000L, 4000L), 1e-6f)
        assertEquals(Slideshow.KEN_BURNS_MAX_ZOOM, Slideshow.kenBurnsZoom(9000L, 4000L), 1e-6f)
        assertEquals(1f, Slideshow.kenBurnsZoom(100L, 0L), 1e-6f)
    }

    @Test
    fun `default output follows photo orientation`() {
        assertEquals(1920 to 1080, Slideshow.defaultOutputSize(4000, 3000))
        assertEquals(1080 to 1920, Slideshow.defaultOutputSize(3000, 4000))
        assertEquals(1920 to 1080, Slideshow.defaultOutputSize(1000, 1000))
        assertEquals(1920 to 1080, Slideshow.defaultOutputSize(0, 0))
    }

    @Test
    fun `fit portrait photo into landscape frame adds side bars`() {
        val r = Slideshow.fitRect(3000, 4000, 1920, 1080)
        // height fills, width = 1080 * 0.75 = 810, centered
        assertArrayEquals(intArrayOf(554, 0, 810, 1080), r)
    }

    @Test
    fun `fit landscape photo into portrait frame adds top and bottom bars`() {
        val r = Slideshow.fitRect(1600, 900, 1080, 1920)
        assertEquals(0, r[0])
        assertEquals(1080, r[2])
        assertEquals(608, r[3])
        assertEquals(656, r[1])
    }

    @Test
    fun `fit rect values are even`() {
        val r = Slideshow.fitRect(1001, 777, 1279, 721)
        r.forEach { assertFalse("odd value $it", it % 2 != 0) }
    }

    @Test
    fun `zoom window is centered and smaller`() {
        val w = Slideshow.zoomWindow(2000, 1000, 2f)
        assertArrayEquals(intArrayOf(500, 250, 1000, 500), w)
        assertArrayEquals(intArrayOf(0, 0, 2000, 1000), Slideshow.zoomWindow(2000, 1000, 1f))
    }
}
