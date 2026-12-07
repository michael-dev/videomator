package org.videomator.presentation.screen.projectlist

import org.videomator.R
import org.videomator.presentation.localizedMessage
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import org.videomator.data.di.AppModule
import org.videomator.domain.model.audio.Project
import org.videomator.domain.model.audio.ProjectFactory
import org.videomator.domain.model.audio.ProjectInfo
import org.videomator.domain.model.result.MediaError
import org.videomator.domain.model.result.Result
import org.videomator.domain.repository.ProjectRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * ViewModel for the Project List screen.
 * 
 * This ViewModel manages:
 * - Loading saved projects
 * - Creating new projects
 * - Deleting projects
 * - Project selection
 * 
 * Uses Clean Architecture with:
 * - Domain models (Project)
 * - Repository pattern for data access
 * - Result types for error handling
 * - StateFlow for reactive UI updates
 */
class ProjectListViewModel(
    private val projectRepository: ProjectRepository = AppModule.projectRepository,
) : ViewModel() {
    
    // State management
    private val _uiState = MutableStateFlow<ProjectListUiState>(ProjectListUiState.Loading)
    val uiState: StateFlow<ProjectListUiState> = _uiState.asStateFlow()
    
    // Selected project
    private val _selectedProject = MutableStateFlow<Project?>(null)
    val selectedProject: StateFlow<Project?> = _selectedProject.asStateFlow()
    
    /**
     * Loads all saved projects.
     */
    fun loadProjects() {
        viewModelScope.launch {
            // Keep the current list on screen when refreshing (e.g. after a
            // delete); show the full-screen spinner only when there is no
            // list to display yet.
            if (_uiState.value !is ProjectListUiState.Loaded) {
                _uiState.value = ProjectListUiState.Loading
            }

            val result = projectRepository.getAllProjects()
            if (result.isSuccess) {
                val projects = result.getOrNull() ?: emptyList<ProjectInfo>()
                _uiState.value = ProjectListUiState.Loaded(projects)
            } else {
                _uiState.value = ProjectListUiState.Error(
                    result.errorOrNull()?.localizedMessage(AppModule.appContext) ?: AppModule.appContext.getString(R.string.failed_load_projects)
                )
            }
        }
    }
    
    /**
     * Creates a new empty project. Projects are unified: audio and video
     * clips can be loaded freely into the same project (no type to choose).
     *
     * @param context Android context
     * @param projectName Name for the new project (default: "Untitled Project")
     * @return Result containing the new project
     */
    suspend fun createNewProject(
        context: Context,
        projectName: String = "Untitled Project",
    ): Result<Project> {
        return try {
            val newProject = ProjectFactory.createUnifiedProject(name = projectName)
            val saveResult = projectRepository.saveProject(newProject)

            if (saveResult.isSuccess) {
                Result.success(newProject)
            } else {
                Result.error(saveResult.errorOrNull() ?: MediaError.Unknown(Exception("Failed to save project")))
            }
        } catch (e: Exception) {
            Result.error(MediaError.Unknown(e))
        }
    }
    
    /**
     * Deletes a project.
     *
     * @param projectInfo Project to delete
     * @return Result indicating success or failure
     */
    suspend fun deleteProject(projectInfo: ProjectInfo): Result<Unit> {
        return try {
            val deleteResult = projectRepository.deleteProject(projectInfo.id)

            if (deleteResult.isSuccess) {
                // Refresh the project list
                loadProjects()
                Result.success(Unit)
            } else {
                Result.error(deleteResult.errorOrNull() ?: MediaError.Unknown(Exception("Failed to delete project")))
            }
        } catch (e: Exception) {
            Result.error(MediaError.Unknown(e))
        }
    }

    /**
     * Deletes several projects at once (multi-selection in the list), then
     * refreshes the list a single time.
     *
     * @param projectInfos Projects to delete
     * @return Result indicating success or the first failure
     */
    suspend fun deleteProjects(projectInfos: List<ProjectInfo>): Result<Unit> {
        return try {
            for (info in projectInfos) {
                val deleteResult = projectRepository.deleteProject(info.id)
                if (deleteResult.isError) {
                    loadProjects()
                    return Result.error(
                        deleteResult.errorOrNull()
                            ?: MediaError.Unknown(Exception("Failed to delete project"))
                    )
                }
            }
            loadProjects()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.error(MediaError.Unknown(e))
        }
    }

    /**
     * Renames a project, keeping its id and file (the JSON is overwritten
     * in place because the loaded project carries its filePath).
     *
     * @param projectInfo Project to rename
     * @param newName New display name (blank input is ignored)
     * @return Result indicating success or failure
     */
    suspend fun renameProject(projectInfo: ProjectInfo, newName: String): Result<Unit> {
        val trimmed = newName.trim()
        if (trimmed.isEmpty() || trimmed == projectInfo.name) return Result.success(Unit)
        return try {
            val loadResult = projectRepository.loadProject(projectInfo.id)
            val project = loadResult.getOrNull()
                ?: return Result.error(
                    loadResult.errorOrNull()
                        ?: MediaError.Unknown(Exception("Project not found"))
                )
            val saveResult = projectRepository.saveProject(project.copy(name = trimmed))
            if (saveResult.isSuccess) {
                loadProjects()
                Result.success(Unit)
            } else {
                Result.error(saveResult.errorOrNull() ?: MediaError.Unknown(Exception("Failed to save project")))
            }
        } catch (e: Exception) {
            Result.error(MediaError.Unknown(e))
        }
    }

    /**
     * Duplicates a project: loads it, gives the copy a new id and a new
     * file ("<name> copy"), and saves it. The original is untouched.
     *
     * @param projectInfo Project to duplicate
     * @return Result containing the new ProjectInfo or an error
     */
    suspend fun duplicateProject(projectInfo: ProjectInfo): Result<ProjectInfo> {
        return try {
            val loadResult = projectRepository.loadProject(projectInfo.id)
            val project = loadResult.getOrNull()
                ?: return Result.error(
                    loadResult.errorOrNull()
                        ?: MediaError.Unknown(Exception("Project not found"))
                )
            val copy = project.copyWithName(AppModule.appContext.getString(R.string.name_copy, projectInfo.name))
            val saveResult = projectRepository.saveProject(copy)
            if (saveResult.isSuccess) {
                loadProjects()
                Result.success(
                    ProjectInfo.fromProject(copy.copy(filePath = saveResult.getOrNull()))
                )
            } else {
                Result.error(saveResult.errorOrNull() ?: MediaError.Unknown(Exception("Failed to save project")))
            }
        } catch (e: Exception) {
            Result.error(MediaError.Unknown(e))
        }
    }
    
    /**
     * Selects a project.
     * 
     * @param project Project to select
     */
    fun selectProject(project: Project) {
        _selectedProject.value = project
    }
    
    /**
     * Clears the selected project.
     */
    fun clearSelection() {
        _selectedProject.value = null
    }
    
    /**
     * Gets a project by ID.
     *
     * @param projectId ID of the project to retrieve
     * @return Result containing the project or error
     */
    suspend fun getProjectById(projectId: String): Result<Project> {
        return projectRepository.loadProject(projectId)
    }
}
