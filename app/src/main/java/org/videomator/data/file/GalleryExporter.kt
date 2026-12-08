package org.videomator.data.file

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Saves rendered videos straight into the device gallery
 * (Movies/VideomatorNG), so students find them in their photo app without
 * picking a folder. Returns a content:// URI that can be shared or opened.
 *
 * - API 29+: MediaStore insert with RELATIVE_PATH + IS_PENDING (no permission).
 * - API 24–28: file in the public Movies/VideomatorNG folder (needs
 *   WRITE_EXTERNAL_STORAGE, declared with maxSdkVersion 28), then registered
 *   in MediaStore via its DATA column so it shows up in the gallery at once.
 */
object GalleryExporter {

    const val FOLDER_NAME = "VideomatorNG"

    /** True when [saveVideo] needs the legacy storage permission first. */
    val needsLegacyWritePermission: Boolean
        get() = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q

    /**
     * Copies [source] (a finished MP4) into the gallery under [displayName]
     * and returns its content URI.
     */
    fun saveVideo(context: Context, source: File, displayName: String): Uri {
        val resolver = context.contentResolver
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/$FOLDER_NAME")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val uri = resolver.insert(collection, values)
                ?: throw IllegalStateException("Could not create gallery entry")
            try {
                resolver.openOutputStream(uri)?.use { os ->
                    source.inputStream().use { it.copyTo(os) }
                } ?: throw IllegalStateException("Cannot open gallery output stream")
                resolver.update(
                    uri,
                    ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
                    null, null,
                )
            } catch (e: Exception) {
                runCatching { resolver.delete(uri, null, null) }
                throw e
            }
            uri
        } else {
            @Suppress("DEPRECATION")
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES),
                FOLDER_NAME,
            )
            if (!dir.exists() && !dir.mkdirs()) {
                throw IllegalStateException("Cannot create ${dir.absolutePath}")
            }
            val target = uniqueFile(dir, displayName)
            source.inputStream().use { input -> target.outputStream().use { input.copyTo(it) } }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, target.name)
                put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
                @Suppress("DEPRECATION")
                put(MediaStore.MediaColumns.DATA, target.absolutePath)
                put(MediaStore.MediaColumns.SIZE, target.length())
                put(MediaStore.MediaColumns.DATE_ADDED, System.currentTimeMillis() / 1000)
            }
            resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Could not register video in gallery")
        }
    }

    private fun uniqueFile(dir: File, name: String): File {
        var f = File(dir, name)
        if (!f.exists()) return f
        val base = name.substringBeforeLast('.')
        val ext = name.substringAfterLast('.', "")
        var i = 2
        while (f.exists()) {
            f = File(dir, if (ext.isEmpty()) "${base}_$i" else "${base}_$i.$ext")
            i++
        }
        return f
    }
}

/** Pure helpers for export file names (unit-tested). */
object ExportNaming {

    private const val MAX_BASE_LENGTH = 60

    /**
     * Builds "<project name>_<yyyyMMdd_HHmmss>.<ext>". Characters that are
     * unsafe in file names are replaced by "_", blank names fall back to
     * "video".
     */
    fun fileName(projectName: String?, ext: String, date: Date = Date()): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(date)
        return "${sanitize(projectName)}_$stamp.$ext"
    }

    fun sanitize(name: String?): String {
        val cleaned = name.orEmpty()
            .trim()
            .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
            .replace(Regex("\\s+"), " ")
            .trim('.', ' ', '_')
            .take(MAX_BASE_LENGTH)
            .trim()
        return cleaned.ifEmpty { "video" }
    }

    /** MIME type for a known export extension, or null. */
    fun mimeForExtension(ext: String?): String? = when (ext?.lowercase()) {
        "mp4" -> "video/mp4"
        "m4a" -> "audio/mp4"
        "wav" -> "audio/x-wav"
        else -> null
    }
}
