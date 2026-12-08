package org.videomator.data.engine.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class TransitionFramesTest {

    @Test
    fun `crossfade mixes packed frames`() {
        val a = YuvFrame.solid(4, 4, luma = 0, chromaU = 100, chromaV = 200)
        val b = YuvFrame.solid(4, 4, luma = 200, chromaU = 200, chromaV = 0)
        val out = TransitionFrames.crossfade(a, b, 0.5f)
        assertEquals(100, out.lumaAt(3, 3))
        assertEquals(150, out.chromaUAt(1, 1))
        assertEquals(100, out.chromaVAt(0, 0))
    }

    @Test
    fun `crossfade honours row strides and edge weights`() {
        // 2x2 frame with padded rows (stride 4) like a hardware decoder output
        val a = YuvFrame(
            2, 2,
            y = byteArrayOf(10, 10, 99, 99, 10, 10, 99, 99),
            u = byteArrayOf(50, 99, 99, 99),
            v = byteArrayOf(60, 99, 99, 99),
            rowStrideY = 4, rowStrideU = 4, rowStrideV = 4,
        )
        val b = YuvFrame.solid(2, 2, luma = 110, chromaU = 150, chromaV = 160)
        val out = TransitionFrames.crossfade(a, b, 0.5f)
        assertEquals(60, out.lumaAt(1, 1))
        assertEquals(100, out.chromaUAt(0, 0))
        assertEquals(110, out.chromaVAt(0, 0))
        assertSame(a, TransitionFrames.crossfade(a, b, 0f))
        assertSame(b, TransitionFrames.crossfade(a, b, 1f))
    }

    @Test
    fun `transition reader keys`() {
        assertTrue(TransitionFrames.isTransitionKey("/x/a.mp4" + TransitionFrames.KEY_IN))
        assertTrue(TransitionFrames.isTransitionKey("/x/a.mp4" + TransitionFrames.KEY_OUT))
        assertFalse(TransitionFrames.isTransitionKey("/x/a.mp4"))
    }
}
