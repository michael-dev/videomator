package org.videomator.presentation.screen.editor

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import org.videomator.R
import org.videomator.domain.model.audio.ClipPreset
import org.videomator.domain.model.video.VideoPreset

/**
 * Localized labels for domain values that carry an English label (presets,
 * export quality). Unknown ids fall back to the domain label.
 */

@Composable
internal fun audioPresetLabel(preset: ClipPreset): String = when (preset.id) {
    "reset" -> stringResource(R.string.preset_audio_reset)
    "deep" -> stringResource(R.string.preset_audio_deep)
    "chipmunk" -> stringResource(R.string.preset_audio_chipmunk)
    "robot" -> stringResource(R.string.preset_audio_robot)
    "slow" -> stringResource(R.string.preset_audio_slow)
    "fast" -> stringResource(R.string.preset_audio_fast)
    "fade" -> stringResource(R.string.preset_audio_fade)
    "quiet" -> stringResource(R.string.preset_audio_quiet)
    "loud" -> stringResource(R.string.preset_audio_loud)
    else -> preset.label
}

@Composable
internal fun videoPresetLabel(preset: VideoPreset): String = when (preset.id) {
    "original" -> stringResource(R.string.preset_video_original)
    "cinematic" -> stringResource(R.string.preset_video_cinematic)
    "bw" -> stringResource(R.string.preset_video_bw)
    "vivid" -> stringResource(R.string.preset_video_vivid)
    "vintage" -> stringResource(R.string.preset_video_vintage)
    "warm" -> stringResource(R.string.preset_video_warm)
    "mute-audio" -> stringResource(R.string.preset_video_mute_audio)
    else -> preset.label
}

/** Label of an export quality preset (see Project.QUALITY_PRESETS). */
@Composable
internal fun qualityLabel(scale: Float, fallback: String): String = when (scale) {
    0.5f -> stringResource(R.string.quality_low)
    0.75f -> stringResource(R.string.quality_medium)
    1.0f -> stringResource(R.string.quality_standard)
    1.5f -> stringResource(R.string.quality_high)
    else -> fallback
}
