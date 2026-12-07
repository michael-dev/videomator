package org.videomator.presentation

import android.content.Context
import androidx.annotation.PluralsRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import org.videomator.R
import org.videomator.domain.model.result.MediaError

/**
 * Quantity string (plurals) for Compose. pluralStringResource is still
 * experimental in the Compose version used here, so this reads the
 * resources directly; reading LocalConfiguration recomposes on a locale
 * change.
 */
@Composable
internal fun quantityString(@PluralsRes id: Int, count: Int, vararg args: Any): String {
    LocalConfiguration.current
    val res = LocalContext.current.resources
    return if (args.isEmpty()) {
        res.getQuantityString(id, count, count)
    } else {
        res.getQuantityString(id, count, *args)
    }
}

/** [quantityString] outside of Compose. */
internal fun Context.quantityString(@PluralsRes id: Int, count: Int): String =
    resources.getQuantityString(id, count, count)

/**
 * Localized, user-facing text of a [MediaError]. The domain layer has no
 * Android context, so [MediaError.userMessage] stays English; technical
 * errors without a translation (FFmpeg, validation) fall back to it.
 */
internal fun MediaError.localizedMessage(context: Context): String {
    fun s(id: Int, vararg args: Any?): String = context.getString(id, *args)
    fun unknown(detail: String?): String =
        detail?.let { s(R.string.err_unknown_detail, it) } ?: s(R.string.err_unknown)

    return when (this) {
        is MediaError.Unknown -> unknown(exception?.message)

        is MediaError.FileError.NotFound -> s(R.string.err_file_not_found, path)
        is MediaError.FileError.PermissionDenied -> s(R.string.err_permission_denied, path)
        is MediaError.FileError.InvalidFormat -> s(R.string.err_invalid_format, path)
        is MediaError.FileError.ReadFailed -> s(R.string.err_read_failed, path)
        is MediaError.FileError.WriteFailed -> s(R.string.err_write_failed, path)
        is MediaError.FileError.AlreadyExists -> s(R.string.err_file_exists, path)

        is MediaError.ProcessingError.InvalidParameters -> s(R.string.err_invalid_parameters, message)
        is MediaError.ProcessingError.UnsupportedFormat -> s(R.string.err_unsupported_format, format)
        is MediaError.ProcessingError.ProcessingFailed -> s(R.string.err_processing_failed, operation)
        is MediaError.ProcessingError.Timeout -> s(R.string.err_timeout, operation)
        is MediaError.ProcessingError.Cancelled -> s(R.string.err_cancelled, operation)

        is MediaError.ClipError.NotFound -> s(R.string.err_clip_not_found, clipId)
        is MediaError.ClipError.InvalidPosition -> s(R.string.err_invalid_clip_position, message)
        is MediaError.ClipError.Overlap -> s(R.string.err_clips_overlap)
        is MediaError.ClipError.OutOfBounds -> s(R.string.err_clip_out_of_bounds)

        is MediaError.TrackError.NotFound -> s(R.string.err_track_not_found, trackId)
        is MediaError.TrackError.MaximumReached -> s(R.string.err_max_tracks, maxTracks)

        is MediaError.ProjectError.NotFound -> s(R.string.project_not_found, projectId)
        is MediaError.ProjectError.InvalidName -> s(R.string.err_invalid_project_name, name)
        is MediaError.ProjectError.SaveFailed -> s(R.string.err_save_project)
        is MediaError.ProjectError.LoadFailed -> s(R.string.failed_load_project)
        is MediaError.ProjectError.DeleteFailed -> s(R.string.failed_delete_project)

        MediaError.PlaybackError.NoClips -> s(R.string.err_no_audio_to_play)
        is MediaError.PlaybackError.InvalidPosition -> s(R.string.err_invalid_playback_position)
        is MediaError.PlaybackError.PlayerError -> s(R.string.err_playback, message)
        is MediaError.PlaybackError.DecodingFailed -> s(R.string.err_decode_audio)

        is MediaError.VideoError.Unknown -> unknown(exception?.message)
        is MediaError.VideoError.NotFound -> s(R.string.err_video_not_found, path)
        is MediaError.VideoError.InvalidFormat -> s(R.string.err_video_invalid_format, path)
        is MediaError.VideoError.UnsupportedCodec -> s(R.string.err_unsupported_codec, mimeType)
        is MediaError.VideoError.NoVideoTrack ->
            if (message == MediaError.VideoError.NoVideoTrack().message) {
                s(R.string.err_no_video_track)
            } else {
                message
            }
        MediaError.VideoError.NoVideoClips -> s(R.string.err_no_video_clips)
        is MediaError.VideoError.DecodingFailed -> s(R.string.err_decode_video, path)
        is MediaError.VideoError.EncodingFailed -> s(R.string.err_encode_video, operation)
        is MediaError.VideoError.RenderingFailed -> s(R.string.err_render_video, operation)
        is MediaError.VideoError.MuxingFailed -> s(R.string.err_mux, outputPath)
        is MediaError.VideoError.ThumbnailFailed -> s(R.string.err_thumbnail, path)
        is MediaError.VideoError.Cancelled -> s(R.string.err_cancelled, operation)

        else -> userMessage()
    }
}
