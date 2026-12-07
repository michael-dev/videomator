package org.videomator.presentation.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import org.videomator.R

/** One card of the first-start introduction. */
internal data class OnboardingPage(
    val icon: ImageVector,
    val titleRes: Int,
    val textRes: Int,
)

/** The introduction cards, in order. */
internal val ONBOARDING_PAGES = listOf(
    OnboardingPage(Icons.Filled.Movie, R.string.onboarding_welcome_title, R.string.onboarding_welcome_text),
    OnboardingPage(Icons.Filled.AddPhotoAlternate, R.string.onboarding_import_title, R.string.onboarding_import_text),
    OnboardingPage(Icons.Filled.ContentCut, R.string.onboarding_cut_title, R.string.onboarding_cut_text),
    OnboardingPage(Icons.Filled.Mic, R.string.onboarding_audio_title, R.string.onboarding_audio_text),
    OnboardingPage(Icons.Filled.Upload, R.string.onboarding_export_title, R.string.onboarding_export_text),
)

/**
 * Short, skippable introduction shown on the first start (and again from
 * Settings). [onFinish] is called when the user skips or completes it.
 */
@Composable
fun OnboardingDialog(onFinish: () -> Unit) {
    var index by rememberSaveable { mutableIntStateOf(0) }
    val page = ONBOARDING_PAGES[index.coerceIn(0, ONBOARDING_PAGES.lastIndex)]
    val isLast = index >= ONBOARDING_PAGES.lastIndex
    val progressText = stringResource(R.string.onboarding_progress, index + 1, ONBOARDING_PAGES.size)

    Dialog(
        onDismissRequest = onFinish,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            tonalElevation = 6.dp,
            modifier = Modifier
                .padding(24.dp)
                .widthIn(max = 420.dp)
                .fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .size(88.dp)
                        .background(MaterialTheme.colorScheme.primaryContainer, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        page.icon,
                        contentDescription = null, // decorative, the title says it
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(44.dp),
                    )
                }
                Spacer(Modifier.height(20.dp))
                Text(
                    stringResource(page.titleRes),
                    style = MaterialTheme.typography.headlineSmall,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    stringResource(page.textRes),
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(20.dp))
                // Page dots
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.semantics { contentDescription = progressText },
                ) {
                    ONBOARDING_PAGES.indices.forEach { i ->
                        Box(
                            modifier = Modifier
                                .size(if (i == index) 10.dp else 8.dp)
                                .background(
                                    if (i == index) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outlineVariant,
                                    CircleShape,
                                )
                        )
                    }
                }
                Spacer(Modifier.height(20.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (index > 0) {
                        TextButton(onClick = { index-- }) {
                            Text(stringResource(R.string.onboarding_back))
                        }
                    } else {
                        TextButton(onClick = onFinish) {
                            Text(stringResource(R.string.onboarding_skip))
                        }
                    }
                    Button(onClick = { if (isLast) onFinish() else index++ }) {
                        Text(
                            stringResource(
                                if (isLast) R.string.onboarding_start else R.string.onboarding_next
                            )
                        )
                    }
                }
            }
        }
    }
}
