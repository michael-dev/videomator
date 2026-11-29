package org.videomator.data.engine.video

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import org.videomator.domain.model.video.VideoClip
import org.videomator.domain.repository.VideoRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Two-level (memory + disk) cache for video thumbnails.
 *
 * Thumbnails are keyed by (source path, time, width): the timeline asks for
 * the same frames repeatedly while scrolling, and decoding a frame with
 * MediaMetadataRetriever is expensive. Disk entries survive process death,
 * so reopening a project shows thumbnails instantly.
 *
 * @property context Android context
 * @property videoRepository Repository used to extract frames on a miss
 */
class VideoThumbnailCache(
    private val context: Context,
    private val videoRepository: VideoRepository,
) {
    companion object {
        private const val MEM_ENTRIES = 96
        private const val DISK_DIR = "thumbs"
    }

    private val diskDir: File by lazy {
        File(context.cacheDir, DISK_DIR).apply { mkdirs() }
    }

    private val memCache = object : LruCache<String, Bitmap>(MEM_ENTRIES) {
        override fun sizeOf(key: String, value: Bitmap): Int = 1
    }

    /**
     * Returns the thumbnail for [clip] at [sourceTimeMs], loading or
     * extracting it on a miss. Null when extraction fails.
     */
    suspend fun getThumbnail(
        clip: VideoClip,
        sourceTimeMs: Long,
        width: Int = 320,
    ): Bitmap? = withContext(Dispatchers.IO) {
        // A still image has a single frame: cache it under time 0
        val effectiveTimeMs = if (clip.isImage) 0L else sourceTimeMs
        val key = key(clip.uri, effectiveTimeMs, width)
        memCache.get(key)?.let { return@withContext it }

        // Disk cache
        val file = File(diskDir, diskName(key))
        if (file.exists()) {
            try {
                val bmp = BitmapFactory.decodeFile(file.absolutePath)
                if (bmp != null) {
                    memCache.put(key, bmp)
                    return@withContext bmp
                }
            } catch (e: Exception) {
                file.delete()
            }
        }

        // Extract from the source (still images decode directly, no retriever)
        val result = if (clip.isImage) {
            videoRepository.extractImageFrame(clip.uri, width)
        } else {
            videoRepository.extractFrame(clip.uri, sourceTimeMs, width)
        }
        val bmp = result.getOrNull() ?: return@withContext null
        memCache.put(key, bmp)
        try {
            file.outputStream().use { os ->
                bmp.compress(Bitmap.CompressFormat.JPEG, 85, os)
            }
        } catch (e: Exception) {
            // Disk cache is best-effort
        }
        bmp
    }

    /**
     * Returns a still image (PiP overlay preview) scaled to [width], loading
     * and caching it on a miss. Same two-level cache as [getThumbnail]; a
     * still image has a single frame, so it is cached under time 0.
     */
    suspend fun getImage(uri: String, width: Int = 320): Bitmap? =
        getThumbnail(
            VideoClip(uri = uri, name = uri.substringAfterLast('/'), isImage = true),
            sourceTimeMs = 0L,
            width = width,
        )

    /** Drops every cached thumbnail of the given source (e.g. after an edit). */
    fun invalidate(uri: String) {
        // Memory entries whose key starts with the uri
        val snapshot = memCache.snapshot()
        for ((k, v) in snapshot) {
            if (k.startsWith("$uri|")) {
                memCache.remove(k)
            }
        }
        // Disk entries
        diskDir.listFiles()?.forEach { file ->
            if (file.name.startsWith(safeName(uri))) {
                file.delete()
            }
        }
    }

    /** Releases all memory entries (disk entries are kept). */
    fun clearMemory() {
        memCache.evictAll()
    }

    /** Deletes all cached thumbnail files from the disk cache. */
    fun clearDisk() {
        diskDir.listFiles()?.forEach { it.delete() }
    }

    /** Releases both the memory and the disk cache. */
    fun clearAll() {
        clearMemory()
        clearDisk()
    }

    private fun key(uri: String, timeMs: Long, width: Int): String = "$uri|$timeMs|$width"

    private fun diskName(key: String): String =
        key.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(120) + ".jpg"

    private fun safeName(uri: String): String =
        uri.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(120)
}
