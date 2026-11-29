package org.videomator.data.engine.video

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * Unit tests for the pure YUV frame transforms used by the video render
 * pipeline (rotation, flips, crop, scale, color adjustments, compositing).
 *
 * The frames are small synthetic patterns with distinct values per pixel,
 * so each test can assert the exact expected mapping.
 */
class YuvTransformTest {

    /** 4x4 luma frame with value = y * 4 + x (0..15), neutral chroma. */
    private fun frame4x4(): YuvFrame {
        val y = ByteArray(16) { (it).toByte() } // y*4+x at index y*4+x
        val u = ByteArray(4) { 128.toByte() }
        val v = ByteArray(4) { 128.toByte() }
        return YuvFrame(4, 4, y, u, v)
    }

    private fun luma(frame: YuvFrame, x: Int, y: Int): Int = frame.lumaAt(x, y)

    @Test
    fun `solid frame is filled with the given color`() {
        val f = YuvFrame.solid(4, 2, luma = 16, chromaU = 128, chromaV = 128)
        assertEquals(4, f.width)
        assertEquals(2, f.height)
        assertEquals(16, luma(f, 0, 0))
        assertEquals(16, luma(f, 3, 1))
        assertEquals(128, f.chromaUAt(0, 0))
    }

    @Test
    fun `rotate 90 clockwise maps dst(H-1-y, x) = src(x, y)`() {
        // src top-left (0,0)=0 must land at dst top-right (3,0)
        val r = YuvTransform.rotate90cw(frame4x4())
        assertEquals(4, r.width)  // dims swap: 4x4 stays 4x4
        assertEquals(4, r.height)
        assertEquals(0, luma(r, 3, 0))   // src(0,0)
        assertEquals(1, luma(r, 3, 1))   // src(1,0)
        assertEquals(4, luma(r, 2, 0))   // src(0,1)
        assertEquals(15, luma(r, 0, 3))  // src(3,3)
    }

    @Test
    fun `rotate 180 flips both axes`() {
        val r = YuvTransform.rotate180(frame4x4())
        assertEquals(0, luma(r, 3, 3))
        assertEquals(15, luma(r, 0, 0))
        assertEquals(5, luma(r, 2, 2)) // src(1,1)=5
    }

    @Test
    fun `rotate 270 clockwise maps src(0,0) to dst bottom-left`() {
        val r = YuvTransform.rotate270cw(frame4x4())
        assertEquals(0, luma(r, 0, 3))   // src(0,0)
        assertEquals(3, luma(r, 0, 0))   // src(3,0)
        assertEquals(15, luma(r, 3, 0))  // src(3,3)
    }

    @Test
    fun `rotate swaps dimensions for non-square frames`() {
        val wide = YuvFrame.solid(8, 4)
        val r = YuvTransform.rotate(wide, 90)
        assertEquals(4, r.width)
        assertEquals(8, r.height)
        val r0 = YuvTransform.rotate(wide, 0)
        assertSame(wide, r0)
    }

    @Test
    fun `flip horizontal mirrors left-right`() {
        val f = YuvTransform.flipHorizontal(frame4x4())
        assertEquals(0, luma(f, 3, 0))   // src(0,0)
        assertEquals(3, luma(f, 0, 0))   // src(3,0)
        assertEquals(4, luma(f, 3, 1))   // src(0,1)
    }

    @Test
    fun `flip vertical mirrors top-bottom`() {
        val f = YuvTransform.flipVertical(frame4x4())
        assertEquals(0, luma(f, 0, 3))
        assertEquals(12, luma(f, 0, 0))  // src(0,3)
        assertEquals(15, luma(f, 3, 0))  // src(3,3)
    }

    @Test
    fun `crop extracts the requested window`() {
        val c = YuvTransform.crop(frame4x4(), x = 1, y = 1, width = 2, height = 2)
        assertEquals(2, c.width)
        assertEquals(2, c.height)
        assertEquals(5, luma(c, 0, 0))   // src(1,1)
        assertEquals(6, luma(c, 1, 0))   // src(2,1)
        assertEquals(9, luma(c, 0, 1))   // src(1,2)
        assertEquals(10, luma(c, 1, 1))  // src(2,2)
    }

    @Test
    fun `scale up keeps corner values`() {
        val s = YuvTransform.scale(frame4x4(), 8, 8)
        assertEquals(8, s.width)
        assertEquals(8, s.height)
        assertEquals(0, luma(s, 0, 0))
        assertEquals(15, luma(s, 7, 7))
    }

    @Test
    fun `scale down averages towards the source`() {
        val s = YuvTransform.scale(frame4x4(), 2, 2)
        assertEquals(2, s.width)
        // Top-left of the 2x2 covers roughly src(0..1, 0..1): mean of 0,1,4,5 = 2.5 -> 2 or 3
        val tl = luma(s, 0, 0)
        assertEquals(true, tl in 2..3)
    }

    @Test
    fun `adjustColor applies brightness as a luma offset`() {
        val f = YuvFrame.solid(2, 2, luma = 100)
        val brighter = YuvTransform.adjustColor(f, brightness = 0.5f) // +64
        assertEquals(164, luma(brighter, 0, 0))
        val darker = YuvTransform.adjustColor(f, brightness = -0.5f) // -64
        assertEquals(36, luma(darker, 0, 0))
    }

    @Test
    fun `adjustColor contrast scales around mid-grey`() {
        val f = YuvFrame.solid(2, 2, luma = 100)
        // (100 - 128) * 2 + 128 = 72
        val c = YuvTransform.adjustColor(f, contrast = 2f)
        assertEquals(72, luma(c, 0, 0))
    }

    @Test
    fun `adjustColor saturation scales chroma around neutral`() {
        val f = YuvFrame.solid(2, 2, luma = 128, chromaU = 100, chromaV = 156)
        val s = YuvTransform.adjustColor(f, saturation = 2f)
        // U: (100 - 128) * 2 + 128 = 72 ; V: (156 - 128) * 2 + 128 = 184
        assertEquals(72, s.chromaUAt(0, 0))
        assertEquals(184, s.chromaVAt(0, 0))
    }

    @Test
    fun `identity color adjustment returns the same frame`() {
        val f = frame4x4()
        assertSame(f, YuvTransform.adjustColor(f))
    }

    @Test
    fun `applyGain fades towards black`() {
        val f = YuvFrame.solid(2, 2, luma = 200, chromaU = 100, chromaV = 100)
        val half = YuvTransform.applyGain(f, 0.5f)
        assertEquals(100, luma(half, 0, 0))
        // chroma moves towards neutral 128: 128 + (100-128)*0.5 = 114
        assertEquals(114, half.chromaUAt(0, 0))
        assertSame(f, YuvTransform.applyGain(f, 1f))
    }

    @Test
    fun `blend mixes two frames by opacity`() {
        val black = YuvFrame.solid(2, 2, luma = 0)
        val white = YuvFrame.solid(2, 2, luma = 200)
        val half = YuvTransform.blend(black, white, 0.5f)
        assertEquals(100, luma(half, 0, 0))
        assertSame(black, YuvTransform.blend(black, white, 0f))
        assertSame(white, YuvTransform.blend(black, white, 1f))
    }

    @Test
    fun `placeOverlay composites a small frame at the requested position`() {
        val base = YuvFrame.solid(8, 8, luma = 0)
        val overlay = YuvFrame.solid(2, 2, luma = 200)
        // Centered at (0.5, 0.5) with scale 0.25 -> 2x2 at (3,3)-(4,4)
        val out = YuvTransform.placeOverlay(base, overlay, 0.25f, 0.5f, 0.5f, 1f)
        assertEquals(200, luma(out, 3, 3))
        assertEquals(200, luma(out, 4, 4))
        assertEquals(0, luma(out, 0, 0))
        assertEquals(0, luma(out, 7, 7))
    }

    @Test
    fun `placeOverlay with zero opacity leaves the base untouched`() {
        val base = YuvFrame.solid(4, 4, luma = 50)
        val overlay = YuvFrame.solid(2, 2, luma = 200)
        val out = YuvTransform.placeOverlay(base, overlay, 0.5f, 0.5f, 0.5f, 0f)
        assertEquals(50, luma(out, 1, 1))
    }

    @Test
    fun `packI420 produces tightly packed planes`() {
        val f = frame4x4()
        val packed = YuvFrame.packI420(f)
        // 4*4 luma + 2 * (2*2) chroma = 16 + 8 = 24 bytes
        assertEquals(24, packed.size)
        assertEquals(0, packed[0].toInt())              // Y(0,0)
        assertEquals(15, packed[15].toInt())            // Y(3,3)
        assertEquals(128, packed[16].toInt() and 0xFF)  // U(0,0)
        assertEquals(128, packed[23].toInt() and 0xFF)  // V(1,1)
    }

    @Test
    fun `applyClipTransform chains rotation flips crop and color`() {
        val f = YuvFrame.solid(4, 4, luma = 100)
        val out = YuvTransform.applyClipTransform(
            f,
            rotationDegrees = 90,
            flipHorizontal = false,
            flipVertical = false,
            cropX = 0f, cropY = 0f, cropW = 0.5f, cropH = 0.5f,
            brightness = 0f, contrast = 1f, saturation = 1f,
            fadeGain = 1f,
        )
        // rotate 90 of 4x4 -> 4x4; crop top-left 2x2 -> 2x2
        assertEquals(2, out.width)
        assertEquals(2, out.height)
        assertEquals(100, luma(out, 0, 0))
    }

    // ------------------------------------------------------------------
    // fromArgb (still-image PiP overlays)
    // ------------------------------------------------------------------

    /** Solid-color ARGB pixel array. */
    private fun argb(w: Int, h: Int, r: Int, g: Int, b: Int): IntArray {
        val p = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        return IntArray(w * h) { p }
    }

    @Test
    fun `fromArgb converts pure red with BT-601 studio swing`() {
        val f = YuvTransform.fromArgb(argb(2, 2, 255, 0, 0), 2, 2)
        assertEquals(2, f.width)
        assertEquals(2, f.height)
        // Y = 16 + (66*255 + 128)/256 = 82; U: 128 + (4*-9690 + 512)/1024 = 128 - 37 = 91; V: 128 + 112 = 240
        assertEquals(82, f.lumaAt(0, 0))
        assertEquals(82, f.lumaAt(1, 1))
        assertEquals(91, f.chromaUAt(0, 0))
        assertEquals(240, f.chromaVAt(0, 0))
    }

    @Test
    fun `fromArgb converts white to neutral bright and gray to neutral chroma`() {
        val white = YuvTransform.fromArgb(argb(2, 2, 255, 255, 255), 2, 2)
        // Y = 16 + (220*255 + 128)/256 = 16 + 219 = 235
        assertEquals(235, white.lumaAt(0, 0))
        assertEquals(128, white.chromaUAt(0, 0))
        assertEquals(128, white.chromaVAt(0, 0))

        val gray = YuvTransform.fromArgb(argb(4, 4, 128, 128, 128), 4, 4)
        // Y = 16 + (220*128+128)/256 = 16 + 110 = 126, chroma neutral
        assertEquals(126, gray.lumaAt(2, 2))
        assertEquals(128, gray.chromaUAt(1, 1))
        assertEquals(128, gray.chromaVAt(1, 1))
    }

    @Test
    fun `fromArgb crops odd dimensions to even`() {
        val f = YuvTransform.fromArgb(argb(3, 5, 255, 255, 255), 3, 5)
        assertEquals(2, f.width)
        assertEquals(4, f.height)
        assertEquals(1, f.chromaWidth)
        assertEquals(2, f.chromaHeight)
    }
}
