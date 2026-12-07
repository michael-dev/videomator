package org.videomator.presentation.screen.editor

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import org.videomator.R
import org.videomator.data.file.ExportNaming

/**
 * "Share" and "Open" actions for an exported file (gallery MediaStore URI
 * or a document picked via "Save as…").
 */
internal object ExportActions {

    /** MIME type of an exported file: resolver type first, then extension. */
    fun mimeOf(context: Context, uri: Uri): String {
        runCatching { context.contentResolver.getType(uri) }.getOrNull()
            ?.takeIf { it.isNotBlank() && it != "application/octet-stream" }
            ?.let { return it }
        val name = runCatching {
            context.contentResolver.query(
                uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null
            )?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull()
        val ext = name?.substringAfterLast('.', "")
            ?: uri.lastPathSegment?.substringAfterLast('.', "")
        return ExportNaming.mimeForExtension(ext) ?: "*/*"
    }

    fun share(context: Context, uri: Uri) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeOf(context, uri)
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, context.getString(R.string.share_export_title))
        runCatching { context.startActivity(chooser) }
    }

    fun open(context: Context, uri: Uri) {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeOf(context, uri))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching {
            context.startActivity(Intent.createChooser(intent, context.getString(R.string.open_with)))
        }
    }
}
