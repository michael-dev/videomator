package org.videomator.data.engine.video

import org.junit.Assert.assertEquals
import org.junit.Test

class YuvLetterboxTest {

    @Test
    fun `portrait frame in landscape output gets black side bars`() {
        val src = YuvFrame.solid(4, 8, luma = 200, chromaU = 90, chromaV = 60)
        val out = YuvLetterbox.fit(src, 16, 8)
        assertEquals(16, out.width)
        assertEquals(8, out.height)
        // Content 4x8 centered at x = 6..9
        assertEquals(16, out.lumaAt(0, 4))
        assertEquals(16, out.lumaAt(15, 4))
        assertEquals(200, out.lumaAt(6, 0))
        assertEquals(200, out.lumaAt(9, 7))
        assertEquals(16, out.lumaAt(5, 4))
        assertEquals(16, out.lumaAt(10, 4))
        // Chroma: bars neutral, content keeps its color
        assertEquals(128, out.chromaUAt(0, 0))
        assertEquals(90, out.chromaUAt(3, 2))
        assertEquals(60, out.chromaVAt(4, 2))
    }

    @Test
    fun `same shape is plain scaling without bars`() {
        val src = YuvFrame.solid(8, 4, luma = 200)
        val out = YuvLetterbox.fit(src, 16, 8)
        assertEquals(200, out.lumaAt(0, 0))
        assertEquals(200, out.lumaAt(15, 7))
    }
}
