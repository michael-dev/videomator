package org.videomator.data.engine.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tests for alpha blending of text pixels onto YUV frames. */
class TextOverlayCompositorTest {

    private fun gray(w: Int, h: Int) = YuvFrame.solid(w, h, luma = 100)

    @Test
    fun `transparent pixels leave the frame untouched`() {
        val base = gray(8, 8)
        val px = IntArray(4 * 4) { 0x00FFFFFF }
        val out = TextOverlayCompositor.blendArgb(base, px, 4, 4, 2, 2, 1f)
        assertTrue(out.y.contentEquals(base.y))
        assertTrue(out.u.contentEquals(base.u))
        assertTrue(out.v.contentEquals(base.v))
    }

    @Test
    fun `opaque white pixels become white only inside the rect`() {
        val base = gray(8, 8)
        val px = IntArray(4 * 4) { 0xFFFFFFFF.toInt() }
        val out = TextOverlayCompositor.blendArgb(base, px, 4, 4, 2, 2, 1f)
        assertEquals(235, out.lumaAt(3, 3))
        assertEquals(100, out.lumaAt(0, 0))
        assertEquals(100, out.lumaAt(7, 7))
        // White has neutral chroma
        assertEquals(128, out.chromaUAt(1, 1))
    }

    @Test
    fun `half opacity blends halfway`() {
        val base = gray(4, 4)
        val px = IntArray(4 * 4) { 0xFFFFFFFF.toInt() }
        val out = TextOverlayCompositor.blendArgb(base, px, 4, 4, 0, 0, 0.5f)
        val y = out.lumaAt(1, 1)
        assertTrue("luma $y", y in 166..169)
    }

    @Test
    fun `rect outside the frame is clipped`() {
        val base = gray(4, 4)
        val px = IntArray(4 * 4) { 0xFF000000.toInt() }
        val out = TextOverlayCompositor.blendArgb(base, px, 4, 4, 2, 2, 1f)
        assertEquals(16, out.lumaAt(3, 3))
        assertEquals(100, out.lumaAt(1, 1))
    }
}
