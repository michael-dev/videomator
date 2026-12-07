package org.videomator.presentation.screen.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.videomator.R
import org.videomator.domain.model.video.TextOverlay

/**
 * Dialog to create or edit a text/title overlay.
 *
 * @param initial Current text parameters (null = new text)
 * @param initialPosition Current position preset (null = custom spot / keep)
 * @param onConfirm Called with the new parameters and the chosen position
 *   preset (null when the user did not pick one while editing)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TextOverlayDialog(
    initial: TextOverlay?,
    initialPosition: TextOverlay.Position?,
    onDismiss: () -> Unit,
    onConfirm: (TextOverlay, TextOverlay.Position?) -> Unit,
) {
    val isNew = initial == null
    var text by remember { mutableStateOf(initial?.text ?: "") }
    var sizeLevel by remember { mutableStateOf(initial?.sizeLevel ?: TextOverlay.DEFAULT_SIZE_LEVEL) }
    var color by remember { mutableStateOf(initial?.colorArgb ?: TextOverlay.COLORS.first()) }
    var background by remember { mutableStateOf(initial?.background ?: true) }
    var position by remember {
        mutableStateOf(initialPosition ?: if (isNew) TextOverlay.Position.BOTTOM else null)
    }

    val sizeLabels = listOf(
        stringResource(R.string.text_size_small),
        stringResource(R.string.text_size_medium),
        stringResource(R.string.text_size_large),
        stringResource(R.string.text_size_xlarge),
    )
    val positionLabels = mapOf(
        TextOverlay.Position.TOP to stringResource(R.string.text_pos_top),
        TextOverlay.Position.CENTER to stringResource(R.string.text_pos_center),
        TextOverlay.Position.BOTTOM to stringResource(R.string.text_pos_bottom),
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(stringResource(if (isNew) R.string.text_add else R.string.text_edit))
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text(stringResource(R.string.text_label)) },
                    placeholder = { Text(stringResource(R.string.text_placeholder)) },
                    minLines = 2,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth(),
                )

                Text(
                    stringResource(R.string.text_size),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                ) {
                    sizeLabels.forEachIndexed { i, label ->
                        FilterChip(
                            selected = sizeLevel == i,
                            onClick = { sizeLevel = i },
                            label = { Text(label) },
                        )
                    }
                }

                Text(
                    stringResource(R.string.text_color),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                val colorNames = listOf(
                    stringResource(R.string.text_color_white),
                    stringResource(R.string.text_color_black),
                    stringResource(R.string.text_color_yellow),
                    stringResource(R.string.text_color_red),
                    stringResource(R.string.text_color_blue),
                    stringResource(R.string.text_color_green),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextOverlay.COLORS.forEachIndexed { i, c ->
                        val selected = c == color
                        val name = colorNames.getOrElse(i) { "" }
                        androidx.compose.foundation.layout.Box(
                            modifier = Modifier
                                .size(32.dp)
                                .background(Color(c.toInt()), CircleShape)
                                .border(
                                    width = if (selected) 3.dp else 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outline,
                                    shape = CircleShape,
                                )
                                .clickable { color = c }
                                .semantics { contentDescription = name },
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { background = !background },
                ) {
                    Checkbox(checked = background, onCheckedChange = { background = it })
                    Text(stringResource(R.string.text_background))
                }

                Text(
                    stringResource(R.string.text_position),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextOverlay.Position.values().forEach { p ->
                        FilterChip(
                            selected = position == p,
                            onClick = { position = p },
                            label = { Text(positionLabels[p] ?: p.name) },
                        )
                    }
                }
                if (isNew) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        stringResource(R.string.text_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = text.isNotBlank(),
                onClick = {
                    onConfirm(
                        TextOverlay(
                            text = text.trimEnd(),
                            sizeLevel = sizeLevel,
                            colorArgb = color,
                            background = background,
                        ),
                        position,
                    )
                },
            ) { Text(stringResource(R.string.text_ok)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.text_cancel)) }
        },
    )
}
