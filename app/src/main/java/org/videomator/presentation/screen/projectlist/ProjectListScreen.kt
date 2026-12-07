package org.videomator.presentation.screen.projectlist

import androidx.compose.ui.res.stringResource
import org.videomator.presentation.localizedMessage
import org.videomator.presentation.quantityString
import org.videomator.R
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.SortByAlpha
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Project List Screen for Videomator.
 * 
 * This screen displays a list of saved projects and provides options to:
 * - Create a new project
 * - Open an existing project
 * - Access settings
 * 
 * @param viewModel The ProjectListViewModel (default: from viewModel())
 * @param onProjectCreated Callback when a new project is created, with its ID
 * @param onProjectClick Callback when a project is selected
 * @param onSettingsClick Callback when settings button is clicked
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectListScreen(
    viewModel: ProjectListViewModel = viewModel(),
    onProjectCreated: (String) -> Unit = {},
    onProjectClick: (org.videomator.domain.model.audio.ProjectInfo) -> Unit = {},
    onSettingsClick: () -> Unit = {},
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsState()
    val coroutineScope = rememberCoroutineScope()

    // Dialog state
    var projectToDelete by remember { mutableStateOf<org.videomator.domain.model.audio.ProjectInfo?>(null) }
    var projectToRename by remember { mutableStateOf<org.videomator.domain.model.audio.ProjectInfo?>(null) }
    var renameText by remember { mutableStateOf("") }
    var showNewProjectDialog by remember { mutableStateOf(false) }
    // List filtering / sorting
    var searchQuery by remember { mutableStateOf("") }
    var sortByName by remember { mutableStateOf(false) }
    var newProjectName by remember { mutableStateOf("") }
    var creating by remember { mutableStateOf(false) }
    var createError by remember { mutableStateOf<String?>(null) }
    // Multi-selection (long-press a card to enter selection mode)
    var selectedIds by remember { mutableStateOf(setOf<String>()) }
    var showDeleteSelectedDialog by remember { mutableStateOf(false) }
    
    // Load projects on startup
    LaunchedEffect(Unit) {
        viewModel.loadProjects()
    }
    
    // Handle new project creation
    LaunchedEffect(showNewProjectDialog) {
        if (!showNewProjectDialog) {
            newProjectName = ""
        }
    }
    
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("VideomatorNG", style = MaterialTheme.typography.titleLarge) },
                actions = {
                    if (selectedIds.isNotEmpty()) {
                        IconButton(onClick = { selectedIds = emptySet() }) {
                            Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.clear_selection))
                        }
                        IconButton(onClick = { showDeleteSelectedDialog = true }) {
                            Icon(
                                Icons.Filled.Delete,
                                contentDescription = stringResource(R.string.delete_selected_projects),
                                tint = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                    IconButton(onClick = onSettingsClick) {
                        Icon(
                            Icons.Filled.Settings,
                            contentDescription = stringResource(R.string.settings)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                )
            )
        },
        floatingActionButton = {
            androidx.compose.material3.FloatingActionButton(
                onClick = { showNewProjectDialog = true },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ) {
                Icon(
                    Icons.Filled.Add,
                    contentDescription = stringResource(R.string.new_project)
                )
            }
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
                is ProjectListUiState.Loading -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                }
                
                is ProjectListUiState.Loaded -> {
                    val allProjects = state.projects
                    val projects = allProjects
                        .filter {
                            searchQuery.isBlank() ||
                                it.name.contains(searchQuery, ignoreCase = true)
                        }
                        .let { list ->
                            if (sortByName) list.sortedBy { it.name.lowercase() }
                            else list.sortedByDescending { it.modifiedAt }
                        }

                    if (allProjects.isEmpty()) {
                        EmptyProjectsView(
                            onNewProjectClick = { showNewProjectDialog = true }
                        )
                    } else {
                        Column(modifier = Modifier.fillMaxSize()) {
                            // Search + sort row
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    placeholder = {
                                        Text(
                                            stringResource(R.string.search_projects),
                                            style = MaterialTheme.typography.bodyMedium
                                        )
                                    },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Filled.Search,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    },
                                    textStyle = MaterialTheme.typography.bodyMedium,
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                                        disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                                        focusedTextColor = MaterialTheme.colorScheme.onSurface,
                                        unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                                        cursorColor = MaterialTheme.colorScheme.primary,
                                        focusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unfocusedPlaceholderColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        focusedLeadingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unfocusedLeadingIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    ),
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(onClick = { sortByName = !sortByName }) {
                                    Icon(
                                        if (sortByName) Icons.Filled.SortByAlpha else Icons.Filled.Sort,
                                        contentDescription = if (sortByName) {
                                            stringResource(R.string.sort_by_date)
                                        } else {
                                            stringResource(R.string.sort_by_name)
                                        }
                                    )
                                }
                            }
                            if (projects.isEmpty()) {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        stringResource(R.string.no_projects_match, searchQuery),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
                                    )
                                }
                            } else {
                                // weight(1f): the list takes the height left by the
                                // search row instead of overflowing the Column
                                Box(modifier = Modifier.weight(1f)) {
                                    ProjectListContent(
                                        projects = projects,
                                        selectedIds = selectedIds,
                                        onProjectClick = { project ->
                                            // In selection mode a tap toggles the
                                            // selection instead of opening the project
                                            if (selectedIds.isNotEmpty()) {
                                                selectedIds = if (project.id in selectedIds) {
                                                    selectedIds - project.id
                                                } else {
                                                    selectedIds + project.id
                                                }
                                            } else {
                                                onProjectClick(project)
                                            }
                                        },
                                        onProjectLongClick = { project ->
                                            selectedIds = selectedIds + project.id
                                        },
                                        onProjectDeleteClick = { project ->
                                            projectToDelete = project
                                        },
                                        onProjectRenameClick = { project ->
                                            projectToRename = project
                                            renameText = project.name
                                        },
                                        onProjectDuplicateClick = { project ->
                                            coroutineScope.launch {
                                                val result = viewModel.duplicateProject(project)
                                                if (result.isError) {
                                                    Toast.makeText(
                                                        context,
                                                        result.errorOrNull()?.localizedMessage(context)
                                                            ?: context.getString(R.string.failed_duplicate_project),
                                                        Toast.LENGTH_LONG,
                                                    ).show()
                                                }
                                            }
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
                
                is ProjectListUiState.Error -> {
                    ErrorView(
                        message = state.message,
                        onRetry = { viewModel.loadProjects() }
                    )
                }
            }
        }
    }
    
    // Delete confirmation dialog
    projectToDelete?.let { project ->
        AlertDialog(
            onDismissRequest = { projectToDelete = null },
            title = { Text(stringResource(R.string.delete_project_title)) },
            text = { Text(stringResource(R.string.confirm_delete_project, project.name)) },
            confirmButton = {
                Button(
                    onClick = {
                        projectToDelete = null
                        coroutineScope.launch {
                            val result = viewModel.deleteProject(project)
                            if (result.isError) {
                                Toast.makeText(
                                    context,
                                    result.errorOrNull()?.localizedMessage(context)
                                        ?: context.getString(R.string.failed_delete_project),
                                    Toast.LENGTH_LONG,
                                ).show()
                            }
                        }
                    },
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text(stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                Button(onClick = { projectToDelete = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
    
    // Delete selected (multi-selection) confirmation dialog
    if (showDeleteSelectedDialog) {
        val targets = (uiState as? ProjectListUiState.Loaded)
            ?.projects?.filter { selectedIds.contains(it.id) } ?: emptyList()
        AlertDialog(
            onDismissRequest = { showDeleteSelectedDialog = false },
            title = {
                Text(
                    if (targets.size == 1) stringResource(R.string.delete_project_title) else stringResource(R.string.delete_n_projects, targets.size)
                )
            },
            text = {
                Text(
                    quantityString(R.plurals.confirm_delete_n_projects, targets.size)
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteSelectedDialog = false
                        val toDelete = targets
                        selectedIds = emptySet()
                        coroutineScope.launch {
                            val result = viewModel.deleteProjects(toDelete)
                            if (result.isError) {
                                Toast.makeText(
                                    context,
                                    result.errorOrNull()?.localizedMessage(context)
                                        ?: context.getString(R.string.failed_delete_projects),
                                    Toast.LENGTH_LONG,
                                ).show()
                            }
                        }
                    },
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text(stringResource(R.string.action_delete))
                }
            },
            dismissButton = {
                Button(onClick = { showDeleteSelectedDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    // Rename Project Dialog
    projectToRename?.let { project ->
        AlertDialog(
            onDismissRequest = { projectToRename = null },
            title = { Text(stringResource(R.string.rename_project)) },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.enter_new_name))
                    Spacer(modifier = Modifier.height(8.dp))
                    BasicTextField(
                        value = renameText,
                        onValueChange = { value: String -> renameText = value },
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color.LightGray.copy(alpha = 0.2f))
                            .padding(8.dp),
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val target = projectToRename
                        projectToRename = null
                        if (target != null) {
                            coroutineScope.launch {
                                val result = viewModel.renameProject(target, renameText)
                                if (result.isError) {
                                    Toast.makeText(
                                        context,
                                        result.errorOrNull()?.localizedMessage(context)
                                            ?: context.getString(R.string.failed_rename_project),
                                        Toast.LENGTH_LONG,
                                    ).show()
                                }
                            }
                        }
                    }
                ) {
                    Text(stringResource(R.string.action_rename))
                }
            },
            dismissButton = {
                Button(onClick = { projectToRename = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    // New Project Dialog
    if (showNewProjectDialog) {
        AlertDialog(
            onDismissRequest = { showNewProjectDialog = false },
            title = { Text(stringResource(R.string.new_project)) },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Text(stringResource(R.string.new_project_hint))
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(stringResource(R.string.enter_project_name))
                    BasicTextField(
                        value = newProjectName,
                        onValueChange = { value: String -> newProjectName = value },
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color.LightGray.copy(alpha = 0.2f))
                            .padding(8.dp),
                        singleLine = true
                    )
                    createError?.let { err ->
                        Text(
                            err,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !creating,
                    onClick = {
                        val projectName = if (newProjectName.isNotBlank()) {
                            newProjectName
                        } else {
                            context.getString(R.string.untitled_project)
                        }

                        // Create new project and navigate to editor with its ID
                        creating = true
                        createError = null
                        coroutineScope.launch {
                            val result = viewModel.createNewProject(context, projectName)
                            creating = false
                            if (result.isSuccess) {
                                showNewProjectDialog = false
                                onProjectCreated(result.getOrThrow().id)
                            } else {
                                createError = result.errorOrNull()?.localizedMessage(context)
                                    ?: context.getString(R.string.failed_create_project)
                            }
                        }
                    }
                ) {
                    Text(if (creating) stringResource(R.string.creating) else stringResource(R.string.action_create))
                }
            },
            dismissButton = {
                Button(onClick = { showNewProjectDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

/**
 * Displays a list of projects.
 */
@Composable
private fun ProjectListContent(
    projects: List<org.videomator.domain.model.audio.ProjectInfo>,
    selectedIds: Set<String>,
    onProjectClick: (org.videomator.domain.model.audio.ProjectInfo) -> Unit,
    onProjectLongClick: (org.videomator.domain.model.audio.ProjectInfo) -> Unit,
    onProjectDeleteClick: (org.videomator.domain.model.audio.ProjectInfo) -> Unit,
    onProjectRenameClick: (org.videomator.domain.model.audio.ProjectInfo) -> Unit,
    onProjectDuplicateClick: (org.videomator.domain.model.audio.ProjectInfo) -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        // Top padding 0: the search row above already has 8.dp vertical
        // padding, so the gap header->search equals search->list (8.dp).
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            start = 16.dp, end = 16.dp, top = 0.dp, bottom = 16.dp,
        )
    ) {
        items(projects, key = { it.id }) { project ->
            ProjectCard(
                project = project,
                isSelected = project.id in selectedIds,
                onClick = { onProjectClick(project) },
                onLongClick = { onProjectLongClick(project) },
                onDeleteClick = { onProjectDeleteClick(project) },
                onRenameClick = { onProjectRenameClick(project) },
                onDuplicateClick = { onProjectDuplicateClick(project) }
            )
        }
    }
}

/**
 * Displays a message when there are no projects.
 */
@Composable
private fun EmptyProjectsView(
    onNewProjectClick: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            Icons.Filled.MoreVert,
            contentDescription = null,
            modifier = Modifier.size(64.dp),
            tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f)
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            stringResource(R.string.no_projects_yet),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            stringResource(R.string.create_first_project),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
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

/**
 * A card displaying a project.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun ProjectCard(
    project: org.videomator.domain.model.audio.ProjectInfo,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onDeleteClick: () -> Unit,
    onRenameClick: () -> Unit,
    onDuplicateClick: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick,
            ),
        shape = MaterialTheme.shapes.medium,
        colors = androidx.compose.material3.CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface,
        ),
        // Selection = outline only (Material 3 style), no fill: the card keeps
        // its surface color and gets a primary border plus a check icon.
        border = if (isSelected) {
            androidx.compose.foundation.BorderStroke(
                2.dp, MaterialTheme.colorScheme.primary,
            )
        } else {
            null
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Project thumbnail (first frame of the base video clip, when
                // available) or a placeholder icon
                var thumb by remember(project.id, project.thumbnailPath) {
                    mutableStateOf<Bitmap?>(null)
                }
                LaunchedEffect(project.thumbnailPath) {
                    val path = project.thumbnailPath
                    if (path != null) {
                        thumb = withContext(Dispatchers.IO) {
                            runCatching { BitmapFactory.decodeFile(path) }.getOrNull()
                        }
                    }
                }
                if (thumb != null) {
                    Image(
                        painter = BitmapPainter(thumb!!.asImageBitmap()),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(40.dp)
                    )
                } else {
                    // Placeholder: audio projects get the waveform icon (same
                    // as the badge), video projects the camera icon while the
                    // first-frame thumbnail is not ready yet
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .background(
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                                MaterialTheme.shapes.small
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            if (project.hasVideo) Icons.Filled.Videocam else Icons.Filled.GraphicEq,
                            contentDescription = stringResource(
                                if (project.hasVideo) R.string.cd_video_project else R.string.cd_audio_project
                            ),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                
                Spacer(modifier = Modifier.padding(8.dp))
                
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = project.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    val trackCount = project.trackCount
                    val clipCount = project.clipCount

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // Content badge (derived from the clips, not declared)
                        // In a video project the audio is implied (linked A/V
                        // layers), so the badge only says "Video"; "Audio" only
                        // for audio-only projects
                        val badgeLabel = if (project.hasVideo) "Video" else "Audio"
                        val badgeIsVideo = project.hasVideo
                        androidx.compose.material3.Surface(
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(4.dp),
                            color = if (badgeIsVideo) {
                                MaterialTheme.colorScheme.tertiaryContainer
                            } else {
                                MaterialTheme.colorScheme.secondaryContainer
                            }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(
                                    if (badgeIsVideo) Icons.Filled.Videocam else Icons.Filled.GraphicEq,
                                    contentDescription = null,
                                    modifier = Modifier.size(12.dp),
                                    tint = if (badgeIsVideo) {
                                        MaterialTheme.colorScheme.onTertiaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    }
                                )
                                Text(
                                    text = badgeLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (badgeIsVideo) {
                                        MaterialTheme.colorScheme.onTertiaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    }
                                )
                            }
                        }
                        Text(
                            // Content first (clips), then structure (layers);
                            // clipCount excludes linked A/V shadows
                            text = stringResource(R.string.clips_layers, quantityString(R.plurals.n_clips, clipCount), quantityString(R.plurals.n_layers, trackCount)),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f)
                        )
                    }
                }
                
                // Actions menu: rename / duplicate / delete (hidden while the
                // card is part of a multi-selection, which shows a check)
                var menuExpanded by remember { mutableStateOf(false) }
                Box {
                    if (isSelected) {
                        Icon(
                            Icons.Filled.CheckCircle,
                            contentDescription = stringResource(R.string.selected),
                            modifier = Modifier
                                .size(40.dp)
                                .padding(8.dp),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    } else {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            Icons.Filled.MoreVert,
                            contentDescription = stringResource(R.string.project_actions)
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_rename)) },
                            onClick = { menuExpanded = false; onRenameClick() }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_duplicate)) },
                            onClick = { menuExpanded = false; onDuplicateClick() }
                        )
                        DropdownMenuItem(
                            text = {
                                Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                            },
                            onClick = { menuExpanded = false; onDeleteClick() }
                        )
                    }
                    }
                }
            }
            
            Spacer(modifier = Modifier.height(8.dp))
            
            // Project metadata
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                val filePath = project.filePath
                if (filePath != null) {
                    val date = Date(File(filePath).lastModified())
                    val formattedDate = SimpleDateFormat("MMM dd, yyyy HH:mm", Locale.getDefault()).format(date)
                    Text(
                        text = formattedDate,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
                    )
                }
                
                // Status indicator
                if (project.modifiedAt.after(project.createdAt)) {
                    Text(
                        text = stringResource(R.string.modified),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

/**
 * UI state for the project list screen.
 */
sealed class ProjectListUiState {
    
    /**
     * The screen is loading projects.
     */
    object Loading : ProjectListUiState()
    
    /**
     * Projects have been loaded successfully.
     */
    data class Loaded(val projects: List<org.videomator.domain.model.audio.ProjectInfo>) : ProjectListUiState()
    
    /**
     * An error occurred while loading projects.
     */
    data class Error(val message: String) : ProjectListUiState()
}
