package org.videomator.data.engine.video

/**
 * Frame helpers for clip transitions (crossfade) in the export pipeline.
 * Pure JVM code, unit-tested.
 */
object TransitionFrames {

    /** Reader-map key suffix for the incoming clip read before the cut. */
    const val KEY_IN = "|transition-in"

    /** Reader-map key suffix for the outgoing clip read after the cut. */
    const val KEY_OUT = "|transition-out"

    /** True for reader keys that only live during a transition window. */
    fun isTransitionKey(key: String): Boolean = key.endsWith(KEY_IN) || key.endsWith(KEY_OUT)

    /**
     * Crossfades two frames: out = a * (1 - weightB) + b * weightB.
     * Works with any row/pixel strides (decoder frames are not always
     * tightly packed); the result is a packed I420 frame of a's size.
     * When the sizes differ, [b] is scaled to [a]'s size first.
     */
    fun crossfade(a: YuvFrame, b: YuvFrame, weightB: Float): YuvFrame {
        val wB = weightB.coerceIn(0f, 1f)
        if (wB <= 0f) return a
        if (wB >= 1f) return b
        val bb = if (b.width != a.width || b.height != a.height) {
            YuvTransform.scale(b, a.width, a.height)
        } else {
            b
        }
        val w = a.width
        val h = a.height
        val cw = a.chromaWidth
        val ch = a.chromaHeight
        // 8.8 fixed point weights
        val kb = (wB * 256f + 0.5f).toInt().coerceIn(0, 256)
        val ka = 256 - kb

        val y = ByteArray(w * h)
        var o = 0
        for (row in 0 until h) {
            val ra = row * a.rowStrideY
            val rb = row * bb.rowStrideY
            for (x in 0 until w) {
                val va = a.y[ra + x].toInt() and 0xFF
                val vb = bb.y[rb + x].toInt() and 0xFF
                y[o++] = ((va * ka + vb * kb + 128) shr 8).toByte()
            }
        }
        val u = ByteArray(cw * ch)
        val v = ByteArray(cw * ch)
        o = 0
        for (row in 0 until ch) {
            val rua = row * a.rowStrideU
            val rva = row * a.rowStrideV
            val rub = row * bb.rowStrideU
            val rvb = row * bb.rowStrideV
            for (x in 0 until cw) {
                val ua = a.u[rua + x * a.pixelStrideU].toInt() and 0xFF
                val ub = bb.u[rub + x * bb.pixelStrideU].toInt() and 0xFF
                val va = a.v[rva + x * a.pixelStrideV].toInt() and 0xFF
                val vb = bb.v[rvb + x * bb.pixelStrideV].toInt() and 0xFF
                u[o] = ((ua * ka + ub * kb + 128) shr 8).toByte()
                v[o] = ((va * ka + vb * kb + 128) shr 8).toByte()
                o++
            }
        }
        return YuvFrame(w, h, y, u, v)
    }
}
