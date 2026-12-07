package org.videomator.presentation.screen.editor

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.videomator.R
import org.videomator.domain.model.audio.Project
import org.videomator.domain.model.video.AspectRatio
import org.videomator.domain.model.video.VideoResolution
import org.videomator.domain.model.video.outputResolution

/**
 * Picture-format choice in the project settings: automatic, landscape 16:9,
 * portrait 9:16 or square 1:1, each with a small shape icon, plus a line
 * showing the resulting export size for the current selection.
 */
@Composable
internal fun AspectRatioPicker(
    project: Project,
    selected: AspectRatio,
    resolution: VideoResolution?,
    onSelect: (AspectRatio) -> Unit,
) {
    Column {
        Text(
            stringResource(R.string.aspect_ratio_title),
            style = MaterialTheme.typography.labelMedium,
        )
        AspectRatio.values().forEach { ratio ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelect(ratio) }
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = selected == ratio, onClick = { onSelect(ratio) })
                ShapeIcon(ratio)
                Spacer(Modifier.width(8.dp))
                Text(labelFor(ratio), style = MaterialTheme.typography.bodyMedium)
            }
        }
        val size = project.copy(
            aspectRatio = selected.takeIf { it != AspectRatio.AUTO },
            resolution = resolution,
        ).outputResolution()
        Text(
            stringResource(R.string.aspect_output_size, size.width, size.height),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            stringResource(R.string.aspect_bars_hint),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun labelFor(ratio: AspectRatio): String = when (ratio) {
    AspectRatio.AUTO -> stringResource(R.string.aspect_auto)
    AspectRatio.LANDSCAPE_16_9 -> stringResource(R.string.aspect_landscape)
    AspectRatio.PORTRAIT_9_16 -> stringResource(R.string.aspect_portrait)
    AspectRatio.SQUARE_1_1 -> stringResource(R.string.aspect_square)
}

/** Small outlined rectangle in the format's shape (dashed-looking for auto). */
@Composable
private fun ShapeIcon(ratio: AspectRatio) {
    val (w, h) = when (ratio) {
        AspectRatio.AUTO -> 18 to 18
        AspectRatio.LANDSCAPE_16_9 -> 24 to 14
        AspectRatio.PORTRAIT_9_16 -> 14 to 24
        AspectRatio.SQUARE_1_1 -> 18 to 18
    }
    Box(modifier = Modifier.size(26.dp), contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .size(w.dp, h.dp)
                .border(
                    width = 2.dp,
                    color = if (ratio == AspectRatio.AUTO) {
                        MaterialTheme.colorScheme.outline
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                    shape = RoundedCornerShape(2.dp),
                ),
        )
    }
}
