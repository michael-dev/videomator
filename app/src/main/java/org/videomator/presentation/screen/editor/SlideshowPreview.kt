package org.videomator.presentation.screen.editor

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp

/**
 * Preview of a photo on the base video track (slideshow), drawn on top of
 * the (idle) video player inside the preview container: black background,
 * photo fitted, with the clip's user rotation, flips, fade and slow zoom —
 * like the export. The decoded bitmap already carries the EXIF rotation.
 *
 * @param containerW Width of the preview container in dp
 * @param containerH Height of the preview container in dp
 */
@Composable
fun BaseImagePreviewLayer(
    state: VideoPreviewState,
    viewModel: EditorViewModel,
    containerW: Float,
    containerH: Float,
) {
    val path = state.baseImagePath ?: return
    val density = LocalDensity.current.density
    val rotation = ((state.userRotation % 360) + 360) % 360
    val swaps = rotation == 90 || rotation == 270
    val innerW = if (swaps) containerH else containerW
    val innerH = if (swaps) containerW else containerH
    val decodeWidth = (maxOf(innerW, innerH) * density).toInt().coerceIn(64, MAX_PREVIEW_EDGE)
    val bmp by produceState<Bitmap?>(null, path, decodeWidth) {
        value = viewModel.loadOverlayImage(path, decodeWidth)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .graphicsLayer {
                if (state.flipHorizontal) scaleX = -1f
                if (state.flipVertical) scaleY = -1f
            },
        contentAlignment = Alignment.Center,
    ) {
        val image = bmp
        if (image != null) {
            Image(
                bitmap = image.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .requiredSize(innerW.dp, innerH.dp)
                    .graphicsLayer {
                        rotationZ = rotation.toFloat()
                        scaleX = state.baseImageZoom
                        scaleY = state.baseImageZoom
                        alpha = state.baseImageOpacity.coerceIn(0f, 1f)
                    },
            )
        }
    }
}

/** Longest decoded edge of preview photos, in pixels. */
private const val MAX_PREVIEW_EDGE = 1440
