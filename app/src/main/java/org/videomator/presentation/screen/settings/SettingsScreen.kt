package org.videomator.presentation.screen.settings

import androidx.compose.ui.res.stringResource
import org.videomator.R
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
import org.videomator.presentation.EditorTool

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
            title = { Text(stringResource(R.string.title_done)) },
            text = { Text(msg) },
            confirmButton = {
                Button(onClick = { infoMessage = null }) { Text(stringResource(R.string.ok)) }
            }
        )
    }

    // Reset all settings confirmation
    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            title = { Text(stringResource(R.string.reset_settings)) },
            text = { Text(stringResource(R.string.reset_settings_message)) },
            confirmButton = {
                Button(onClick = {
                    showResetConfirm = false
                    viewModel.resetSettings(context)
                }) { Text(stringResource(R.string.action_reset)) }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }

    // Clear cache confirmation
    if (showClearCacheConfirm) {
        AlertDialog(
            onDismissRequest = { showClearCacheConfirm = false },
            title = { Text(stringResource(R.string.clear_cache)) },
            text = { Text(stringResource(R.string.clear_cache_message)) },
            confirmButton = {
                Button(onClick = {
                    showClearCacheConfirm = false
                    viewModel.clearCaches()
                }) { Text(stringResource(R.string.action_clear)) }
            },
            dismissButton = {
                TextButton(onClick = { showClearCacheConfirm = false }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings), style = MaterialTheme.typography.titleLarge) },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(
                            Icons.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.back)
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
                        onSimpleModeChange = { viewModel.setSimpleModeEnabled(it) },
                        onShowIntroClick = { viewModel.showOnboardingAgain() },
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
    onSimpleModeChange: (Boolean) -> Unit = {},
    onShowIntroClick: () -> Unit = {},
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
        // Simple mode / introduction (school-friendly UI)
        SettingsSection(title = stringResource(R.string.simple_mode_section)) {
            SwitchSettingItem(
                title = stringResource(R.string.simple_mode),
                subtitle = stringResource(R.string.simple_mode_sub),
                checked = settings.simpleModeEnabled,
                onCheckedChange = onSimpleModeChange
            )
            SettingItem(
                title = stringResource(R.string.show_intro),
                value = "",
                subtitle = stringResource(R.string.show_intro_sub),
                onClick = onShowIntroClick
            )
        }

        // Appearance Section
        SettingsSection(title = stringResource(R.string.appearance)) {
            SettingItem(
                title = stringResource(R.string.theme),
                value = when (settings.themeMode) {
                    AppSettingsRepository.THEME_DARK -> stringResource(R.string.theme_dark)
                    AppSettingsRepository.THEME_LIGHT -> stringResource(R.string.theme_light)
                    else -> "System"
                },
                onClick = onThemeClick
            )
        }

        // Editor Section
        SettingsSection(title = "Editor") {
            SwitchSettingItem(
                title = stringResource(R.string.autosave),
                subtitle = stringResource(R.string.autosave_sub),
                checked = settings.autosaveEnabled,
                onCheckedChange = onAutosaveChange
            )
            if (EditorTool.SNAP_TOGGLE.isVisible(settings.simpleModeEnabled)) SwitchSettingItem(
                title = stringResource(R.string.snap_to_grid),
                subtitle = stringResource(R.string.snap_to_grid_sub),
                checked = settings.snapToGridDefault,
                onCheckedChange = onSnapDefaultChange
            )
            SwitchSettingItem(
                title = stringResource(R.string.waveforms),
                subtitle = stringResource(R.string.waveforms_sub),
                checked = settings.waveformsEnabled,
                onCheckedChange = onWaveformsChange
            )
        }

        // Audio Settings Section (pro defaults, hidden in simple mode)
        if (EditorTool.AUDIO_FORMAT_DEFAULTS.isVisible(settings.simpleModeEnabled))
        SettingsSection(title = stringResource(R.string.audio_settings)) {
            SettingItem(
                title = stringResource(R.string.sample_rate),
                value = "${settings.sampleRate} Hz",
                subtitle = stringResource(R.string.sample_rate_sub),
                onClick = onSampleRateClick
            )

            SettingItem(
                title = stringResource(R.string.bit_depth),
                value = "${settings.bitDepth}-bit",
                subtitle = stringResource(R.string.bit_depth_sub),
                onClick = onBitDepthClick
            )

            SettingItem(
                title = stringResource(R.string.channels),
                value = when (settings.channels) {
                    1 -> "Mono"
                    2 -> "Stereo"
                    else -> stringResource(R.string.n_channels, settings.channels)
                },
                subtitle = stringResource(R.string.channels_sub),
                onClick = onChannelsClick
            )
        }

        // Storage Section
        SettingsSection(title = stringResource(R.string.storage)) {
            // Full path on its own line (wraps, selectable to copy) — a single
            // ellipsized line would hide most of a long app-specific path.
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 64.dp)
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Text(
                    text = stringResource(R.string.projects_directory),
                    style = MaterialTheme.typography.titleMedium
                )
                SelectionContainer {
                    Text(
                        text = settings.projectsDirectory ?: stringResource(R.string.not_set),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
                    )
                }
            }
            SettingItem(
                title = stringResource(R.string.clear_cache),
                value = "",
                subtitle = stringResource(R.string.clear_cache_sub),
                onClick = onClearCacheClick
            )
            SettingItem(
                title = stringResource(R.string.reset_settings),
                value = "",
                subtitle = stringResource(R.string.reset_settings_sub),
                onClick = onResetClick
            )
        }

        // Information Section
        SettingsSection(title = stringResource(R.string.information)) {
            InfoItem(
                title = stringResource(R.string.app_version),
                value = BuildConfig.VERSION_NAME
            )
            InfoItem(
                title = stringResource(R.string.license),
                value = "AGPL-3.0-only"
            )
        }

        // Links Section (website, source repo, donations, contact)
        SettingsSection(title = "Links") {
            LinkItem(
                title = stringResource(R.string.website),
                value = "naxod.com/videomator/",
                onClick = { onOpenLink("https://naxod.com/videomator/") }
            )
            LinkItem(
                title = stringResource(R.string.source_code),
                value = "git.naxod.com/luca/videomator",
                onClick = { onOpenLink("https://git.naxod.com/luca/videomator") }
            )
            LinkItem(
                title = stringResource(R.string.donate_liberapay),
                value = "liberapay.com/Naxod",
                onClick = { onOpenLink("https://liberapay.com/Naxod/") }
            )
            LinkItem(
                title = stringResource(R.string.donate_kofi),
                value = "ko-fi.com/naxod",
                onClick = { onOpenLink("https://ko-fi.com/naxod") }
            )
            LinkItem(
                title = stringResource(R.string.contact),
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
                contentDescription = stringResource(R.string.edit),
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
            contentDescription = stringResource(R.string.open_link),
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
            stringResource(R.string.error_with_message, message),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.error
        )

        Spacer(modifier = Modifier.height(16.dp))

        androidx.compose.material3.Button(onClick = onRetry) {
            Text(stringResource(R.string.action_retry))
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
        AppSettingsRepository.THEME_DARK to stringResource(R.string.theme_dark),
        AppSettingsRepository.THEME_LIGHT to stringResource(R.string.theme_light),
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.select_theme)) },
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
                Text(stringResource(R.string.action_cancel))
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
        title = { Text(stringResource(R.string.select_sample_rate)) },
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
                Text(stringResource(R.string.action_cancel))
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
        title = { Text(stringResource(R.string.select_bit_depth)) },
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
                Text(stringResource(R.string.action_cancel))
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
        title = { Text(stringResource(R.string.select_channels)) },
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
                        else -> stringResource(R.string.n_channels, channels)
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
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}
