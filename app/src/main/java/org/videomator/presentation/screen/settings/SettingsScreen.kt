package org.videomator.presentation.screen.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Info
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import org.videomator.BuildConfig
import org.videomator.domain.repository.AppSettingsRepository

/**
 * Settings Screen for Videomator.
 *
 * This screen provides application settings including:
 * - Appearance (theme: system / dark / light, applied live)
 * - Editor (autosave, default snap-to-grid, waveforms)
 * - Audio defaults for new projects (sample rate, bit depth, channels)
 * - Storage (projects directory, cache cleanup, reset)
 * - Information (version, license)
 *
 * @param viewModel The SettingsViewModel (default: from viewModel())
 * @param onBackClick Callback when back button is clicked
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel = viewModel(),
    onBackClick: () -> Unit = {},
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsState()

    // Dialog state
    var showThemeDialog by remember { mutableStateOf(false) }
    var showSampleRateDialog by remember { mutableStateOf(false) }
    var showBitDepthDialog by remember { mutableStateOf(false) }
    var showChannelsDialog by remember { mutableStateOf(false) }
    var showResetConfirm by remember { mutableStateOf(false) }
    var showClearCacheConfirm by remember { mutableStateOf(false) }
    var infoMessage by remember { mutableStateOf<String?>(null) }

    // One-shot messages from the ViewModel (cache cleared, settings reset...)
    val vmMessage by viewModel.message.collectAsState()
    LaunchedEffect(vmMessage) {
        vmMessage?.let {
            infoMessage = it
            viewModel.consumeMessage()
        }
    }

    // Load settings on startup
    LaunchedEffect(Unit) {
        viewModel.loadSettings(context)
    }

    infoMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = { infoMessage = null },
            title = { Text("Done") },
            text = { Text(msg) },
            confirmButton = {
                Button(onClick = { infoMessage = null }) { Text("OK") }
            }
        )
    }

    // Reset all settings confirmation
    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            title = { Text("Reset settings") },
            text = { Text("Restore all settings to their default values? Projects and imported media are not affected.") },
            confirmButton = {
                Button(onClick = {
                    showResetConfirm = false
                    viewModel.resetSettings(context)
                }) { Text("Reset") }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) { Text("Cancel") }
            }
        )
    }

    // Clear cache confirmation
    if (showClearCacheConfirm) {
        AlertDialog(
            onDismissRequest = { showClearCacheConfirm = false },
            title = { Text("Clear cache") },
            text = { Text("Delete decoded audio, video thumbnails and temporary renders? Projects and imported media are not affected. Playback may need to re-decode clips afterwards.") },
            confirmButton = {
                Button(onClick = {
                    showClearCacheConfirm = false
                    viewModel.clearCaches()
                }) { Text("Clear") }
            },
            dismissButton = {
                TextButton(onClick = { showClearCacheConfirm = false }) { Text("Cancel") }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings", style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(
                            Icons.Filled.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                )
            )
        },
    ) { paddingValues ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .background(MaterialTheme.colorScheme.background)
        ) {
            val state = uiState
            when (state) {
                is SettingsUiState.Loading -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                }

                is SettingsUiState.Loaded -> {
                    SettingsContent(
                        settings = state.settings,
                        onThemeClick = { showThemeDialog = true },
                        onAutosaveChange = { viewModel.setAutosaveEnabled(it) },
                        onSnapDefaultChange = { viewModel.setSnapToGridDefault(it) },
                        onWaveformsChange = { viewModel.setWaveformsEnabled(it) },
                        onSampleRateClick = { showSampleRateDialog = true },
                        onBitDepthClick = { showBitDepthDialog = true },
                        onChannelsClick = { showChannelsDialog = true },
                        onClearCacheClick = { showClearCacheConfirm = true },
                        onResetClick = { showResetConfirm = true },
                        onOpenLink = { url -> openUrl(context, url) },
                    )
                }

                is SettingsUiState.Error -> {
                    ErrorView(
                        message = state.message,
                        onRetry = { viewModel.loadSettings(context) }
                    )
                }
            }
        }
    }

    // Theme Picker Dialog
    if (showThemeDialog) {
        val currentMode = (uiState as? SettingsUiState.Loaded)?.settings?.themeMode
            ?: AppSettingsRepository.THEME_SYSTEM
        ThemePickerDialog(
            currentValue = currentMode,
            onDismiss = { showThemeDialog = false },
            onValueSelected = { newValue ->
                showThemeDialog = false
                viewModel.setThemeMode(newValue)
            }
        )
    }

    // Sample Rate Picker Dialog
    if (showSampleRateDialog) {
        val currentSampleRate = (uiState as? SettingsUiState.Loaded)?.settings?.sampleRate ?: 44100
        val sampleRates = listOf(8000, 11025, 16000, 22050, 24000, 32000, 44100, 48000, 88200, 96000, 176400, 192000)

        SampleRatePickerDialog(
            currentValue = currentSampleRate,
            options = sampleRates,
            onDismiss = { showSampleRateDialog = false },
            onValueSelected = { newValue ->
                showSampleRateDialog = false
                viewModel.setSampleRate(newValue)
            }
        )
    }

    // Bit Depth Picker Dialog
    if (showBitDepthDialog) {
        val currentBitDepth = (uiState as? SettingsUiState.Loaded)?.settings?.bitDepth ?: 16
        val bitDepths = listOf(8, 16, 24, 32)

        BitDepthPickerDialog(
            currentValue = currentBitDepth,
            options = bitDepths,
            onDismiss = { showBitDepthDialog = false },
            onValueSelected = { newValue ->
                showBitDepthDialog = false
                viewModel.setBitDepth(newValue)
            }
        )
    }

    // Channels Picker Dialog
    if (showChannelsDialog) {
        val currentChannels = (uiState as? SettingsUiState.Loaded)?.settings?.channels ?: 2
        val channelOptions = listOf(1, 2, 4, 6, 8)

        ChannelsPickerDialog(
            currentValue = currentChannels,
            options = channelOptions,
            onDismiss = { showChannelsDialog = false },
            onValueSelected = { newValue ->
                showChannelsDialog = false
                viewModel.setChannels(newValue)
            }
        )
    }
}

/** Opens an external link (website, donate page, mailto) in the browser/mail app. */
private fun openUrl(context: android.content.Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (e: Exception) {
        // No app available to handle the intent — fail silently
    }
}

/**
 * Displays the settings content.
 */
@Composable
private fun SettingsContent(
    settings: SettingsState,
    onThemeClick: () -> Unit,
    onAutosaveChange: (Boolean) -> Unit,
    onSnapDefaultChange: (Boolean) -> Unit,
    onWaveformsChange: (Boolean) -> Unit,
    onSampleRateClick: () -> Unit,
    onBitDepthClick: () -> Unit,
    onChannelsClick: () -> Unit,
    onClearCacheClick: () -> Unit,
    onResetClick: () -> Unit,
    onOpenLink: (String) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Appearance Section
        SettingsSection(title = "Appearance") {
            SettingItem(
                title = "Theme",
                value = when (settings.themeMode) {
                    AppSettingsRepository.THEME_DARK -> "Dark"
                    AppSettingsRepository.THEME_LIGHT -> "Light"
                    else -> "System"
                },
                subtitle = "Applies immediately, no restart needed",
                onClick = onThemeClick
            )
        }

        // Editor Section
        SettingsSection(title = "Editor") {
            SwitchSettingItem(
                title = "Autosave",
                subtitle = "Save the project automatically after each edit",
                checked = settings.autosaveEnabled,
                onCheckedChange = onAutosaveChange
            )
            SwitchSettingItem(
                title = "Snap to grid",
                subtitle = "New editor sessions start with snapping enabled",
                checked = settings.snapToGridDefault,
                onCheckedChange = onSnapDefaultChange
            )
            SwitchSettingItem(
                title = "Waveforms",
                subtitle = "Draw audio waveforms inside the timeline clips",
                checked = settings.waveformsEnabled,
                onCheckedChange = onWaveformsChange
            )
        }

        // Audio Settings Section
        SettingsSection(title = "Audio Settings") {
            SettingItem(
                title = "Sample Rate",
                value = "${settings.sampleRate} Hz",
                subtitle = "Audio sample rate for new projects",
                onClick = onSampleRateClick
            )

            SettingItem(
                title = "Bit Depth",
                value = "${settings.bitDepth}-bit",
                subtitle = "Audio bit depth for new projects",
                onClick = onBitDepthClick
            )

            SettingItem(
                title = "Channels",
                value = when (settings.channels) {
                    1 -> "Mono"
                    2 -> "Stereo"
                    else -> "${settings.channels} channels"
                },
                subtitle = "Audio channels for new projects",
                onClick = onChannelsClick
            )
        }

        // Storage Section
        SettingsSection(title = "Storage") {
            // Full path on its own line (wraps, selectable to copy) — a single
            // ellipsized line would hide most of a long app-specific path.
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 64.dp)
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Text(
                    text = "Projects Directory",
                    style = MaterialTheme.typography.titleMedium
                )
                SelectionContainer {
                    Text(
                        text = settings.projectsDirectory ?: "Not set",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
                    )
                }
            }
            SettingItem(
                title = "Clear cache",
                value = "",
                subtitle = "Decoded audio, thumbnails and temporary renders",
                onClick = onClearCacheClick
            )
            SettingItem(
                title = "Reset settings",
                value = "",
                subtitle = "Restore all preferences to their defaults",
                onClick = onResetClick
            )
        }

        // Information Section
        SettingsSection(title = "Information") {
            InfoItem(
                title = "App Version",
                value = BuildConfig.VERSION_NAME
            )
            InfoItem(
                title = "License",
                value = "AGPL-3.0-only"
            )
        }

        // Links & Support Section (website, source repo, donations, contact)
        SettingsSection(title = "Links & Support") {
            LinkItem(
                title = "Website",
                value = "naxod.com/videomator/",
                onClick = { onOpenLink("https://naxod.com/videomator/") }
            )
            LinkItem(
                title = "Source code",
                value = "git.naxod.com/luca/videomator",
                onClick = { onOpenLink("https://git.naxod.com/luca/videomator") }
            )
            LinkItem(
                title = "Donate — Liberapay",
                value = "liberapay.com/Naxod",
                onClick = { onOpenLink("https://liberapay.com/Naxod/") }
            )
            LinkItem(
                title = "Donate — Ko-fi",
                value = "ko-fi.com/naxod",
                onClick = { onOpenLink("https://ko-fi.com/naxod") }
            )
            LinkItem(
                title = "Contact",
                value = "lab@naxod.com",
                onClick = { onOpenLink("mailto:lab@naxod.com") }
            )
        }
    }
}

/**
 * A settings section with a title and content.
 */
@Composable
private fun SettingsSection(
    title: String,
    content: @Composable () -> Unit,
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary
        )

        Card(
            shape = RoundedCornerShape(8.dp),
            colors = androidx.compose.material3.CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface,
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                content()
            }
        }
    }
}

/**
 * A setting item with title, value, and subtitle.
 */
@Composable
private fun SettingItem(
    title: String,
    value: String,
    subtitle: String? = null,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium
            )

            subtitle?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                )
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            if (value.isNotEmpty()) {
                Text(
                    text = value,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Icon(
                Icons.Filled.MoreVert,
                contentDescription = "Edit",
                tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
            )
        }
    }
}

/**
 * A link row: title + URL and an "open in new" trailing icon (no overflow
 * menu — links are not settings to edit).
 */
@Composable
private fun LinkItem(
    title: String,
    value: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            Icons.Filled.OpenInNew,
            contentDescription = "Open link",
            tint = MaterialTheme.colorScheme.primary
        )
    }
}

/**
 * A setting item with a switch.
 */
@Composable
private fun SwitchSettingItem(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium
            )

            subtitle?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                )
            }
        }

        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}

/**
 * An information item (read-only).
 */
@Composable
private fun InfoItem(
    title: String,
    value: String,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium
        )

        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Displays an error message.
 */
@Composable
private fun ErrorView(
    message: String,
    onRetry: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            Icons.Filled.Info,
            contentDescription = null,
            modifier = Modifier.size(64.dp),
            tint = MaterialTheme.colorScheme.error
        )

        Spacer(modifier = Modifier.height(16.dp))

        Text(
            "Error: $message",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.error
        )

        Spacer(modifier = Modifier.height(16.dp))

        androidx.compose.material3.Button(onClick = onRetry) {
            Text("Retry")
        }
    }
}

// ========================================================================
// Picker Dialogs
// ========================================================================

/**
 * Theme picker dialog (system / dark / light).
 */
@Composable
private fun ThemePickerDialog(
    currentValue: Int,
    onDismiss: () -> Unit,
    onValueSelected: (Int) -> Unit,
) {
    val options = listOf(
        AppSettingsRepository.THEME_SYSTEM to "System",
        AppSettingsRepository.THEME_DARK to "Dark",
        AppSettingsRepository.THEME_LIGHT to "Light",
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Select Theme") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                options.forEach { (mode, label) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onValueSelected(mode) }
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = mode == currentValue,
                            onClick = { onValueSelected(mode) },
                            modifier = Modifier.size(32.dp)
                        )
                        Spacer(modifier = Modifier.padding(4.dp))
                        Text(label)
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

/**
 * Sample rate picker dialog.
 */
@Composable
private fun SampleRatePickerDialog(
    currentValue: Int,
    options: List<Int>,
    onDismiss: () -> Unit,
    onValueSelected: (Int) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Select Sample Rate") },
        text = {
            // Scrollable: the option lists (12 sample rates, ...) are taller
            // than the screen on small devices, and without scroll the bottom
            // options are clipped and unreachable.
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                options.forEach { sampleRate ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onValueSelected(sampleRate)
                            }
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = sampleRate == currentValue,
                            onClick = { onValueSelected(sampleRate) },
                            modifier = Modifier.size(32.dp)
                        )
                        Spacer(modifier = Modifier.padding(4.dp))
                        Text("$sampleRate Hz")
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

/**
 * Bit depth picker dialog.
 */
@Composable
private fun BitDepthPickerDialog(
    currentValue: Int,
    options: List<Int>,
    onDismiss: () -> Unit,
    onValueSelected: (Int) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Select Bit Depth") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                options.forEach { bitDepth ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onValueSelected(bitDepth)
                            }
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = bitDepth == currentValue,
                            onClick = { onValueSelected(bitDepth) },
                            modifier = Modifier.size(32.dp)
                        )
                        Spacer(modifier = Modifier.padding(4.dp))
                        Text("$bitDepth-bit")
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

/**
 * Channels picker dialog.
 */
@Composable
private fun ChannelsPickerDialog(
    currentValue: Int,
    options: List<Int>,
    onDismiss: () -> Unit,
    onValueSelected: (Int) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Select Channels") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                options.forEach { channels ->
                    val channelLabel = when (channels) {
                        1 -> "Mono"
                        2 -> "Stereo"
                        else -> "$channels channels"
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onValueSelected(channels)
                            }
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = channels == currentValue,
                            onClick = { onValueSelected(channels) },
                            modifier = Modifier.size(32.dp)
                        )
                        Spacer(modifier = Modifier.padding(8.dp))
                        Text(channelLabel)
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}
