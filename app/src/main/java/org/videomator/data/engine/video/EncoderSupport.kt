package org.videomator.data.engine.video

import android.media.MediaCodecList
import android.util.Log

/**
 * Checks which frame sizes the device's hardware/software encoders accept.
 * Portrait sizes like 1080×1920 are not supported by every AVC encoder, so
 * the renderer asks here before configuring the encoder.
 */
object EncoderSupport {
    private const val TAG = "EncoderSupport"

    /** Cache: "mime:WxH" -> supported. */
    private val cache = mutableMapOf<String, Boolean>()

    /**
     * True when at least one encoder for [mime] reports support for the size.
     * When the capability query fails, assumes support (keeps the old behavior).
     */
    @Synchronized
    fun isSizeSupported(mime: String, width: Int, height: Int): Boolean {
        val key = "$mime:${width}x$height"
        cache[key]?.let { return it }
        val supported = try {
            MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
                .filter { info -> info.isEncoder && info.supportedTypes.any { it.equals(mime, ignoreCase = true) } }
                .any { info ->
                    runCatching {
                        info.getCapabilitiesForType(mime).videoCapabilities
                            ?.isSizeSupported(width, height) == true
                    }.getOrDefault(false)
                }
        } catch (e: Exception) {
            Log.w(TAG, "Capability query failed, assuming ${width}x$height is supported", e)
            true
        }
        cache[key] = supported
        return supported
    }
}
