package org.videomator.data.engine.video

import org.junit.Assert.assertEquals
import org.junit.Test

class SlideshowFramesTest {

    /** Uniform frame with the given luma and chroma. */
    private fun flat(w: Int, h: Int, luma: Int, u: Int = 90, v: Int = 200): YuvFrame =
        YuvFrame.solid(w, h, luma = luma, chromaU = u, chromaV = v)

    @Test
    fun `wide picture into square frame gets black bars top and bottom`() {
        val out = SlideshowFrames.fitInto(flat(8, 4, luma = 200), 8, 8)
        assertEquals(8, out.width)
        assertEquals(8, out.height)
        // rows 0..1 and 6..7 black, rows 2..5 picture
        assertEquals(16, out.lumaAt(0, 0))
        assertEquals(16, out.lumaAt(7, 1))
        assertEquals(200, out.lumaAt(0, 2))
        assertEquals(200, out.lumaAt(7, 5))
        assertEquals(16, out.lumaAt(3, 7))
        // chroma: black bars neutral, picture keeps its color
        assertEquals(128, out.chromaUAt(0, 0))
        assertEquals(90, out.chromaUAt(0, 1))
        assertEquals(200, out.chromaVAt(3, 2))
        assertEquals(128, out.chromaVAt(3, 3))
    }

    @Test
    fun `same aspect fills the whole frame`() {
        val out = SlideshowFrames.fitInto(flat(4, 2, luma = 100), 8, 4)
        assertEquals(100, out.lumaAt(0, 0))
        assertEquals(100, out.lumaAt(7, 3))
    }

    @Test
    fun `zoom center crops the middle`() {
        val src = YuvFrame(8, 8, ByteArray(64) { it.toByte() }, ByteArray(16) { 128.toByte() }, ByteArray(16) { 128.toByte() })
        val z = SlideshowFrames.zoomCenter(src, 2f)
        assertEquals(4, z.width)
        assertEquals(4, z.height)
        // top-left of the window is source (2,2) = 2*8+2
        assertEquals(18, z.lumaAt(0, 0))
        assertEquals(src, SlideshowFrames.zoomCenter(src, 1f))
    }
}
