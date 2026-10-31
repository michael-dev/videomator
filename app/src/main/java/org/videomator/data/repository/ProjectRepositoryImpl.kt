package org.videomator.data.repository

import android.content.Context
import android.util.Log
import org.videomator.domain.model.audio.Project
import org.videomator.domain.model.audio.ProjectInfo
import org.videomator.domain.model.result.MediaError
import org.videomator.domain.model.result.Result
import org.videomator.domain.model.result.Result.Companion.runCatchingSuspend
import org.videomator.domain.repository.ProjectRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Date

/**
 * Concrete implementation of ProjectRepository.
 *
 * Thin suspend/Result wrapper around [ProjectFileStore], which holds the actual
 * file/JSON logic and is unit-testable on the JVM. Projects are stored in a
 * dedicated directory on the device.
 *
 * @property context Android context
 */
class ProjectRepositoryImpl(
    private val context: Context,
) : ProjectRepository {

    companion object {
        private const val TAG = "ProjectRepositoryImpl"
        private const val PROJECTS_DIR = "projects"
    }

    private fun store(): ProjectFileStore = ProjectFileStore(getProjectsDirectory(context))

    override fun getProjectsDirectory(context: Context): File {
        return File(context.getExternalFilesDir(null), PROJECTS_DIR).apply {
            if (!exists()) {
                mkdirs()
            }
        }
    }

    override fun getTempDirectory(context: Context): File {
        return context.cacheDir
    }

    override suspend fun saveProject(project: Project): Result<String> {
        return withContext(Dispatchers.IO) {
            runCatchingSuspend {
                // The store persists the resolved path into the JSON, so the
                // project file stays self-describing.
                val filePath = store().saveProject(project)
                Log.d(TAG, "Project saved: $filePath")
                filePath
            }.mapError { error ->
                MediaError.ProjectError.SaveFailed(project.filePath ?: "", error)
            }
        }
    }

    override suspend fun loadProject(projectId: String): Result<Project> {
        return withContext(Dispatchers.IO) {
            runCatchingSuspend {
                store().loadProject(projectId)
            }.mapError { error ->
                Log.e(TAG, "loadProject($projectId) failed", error)
                when (error) {
                    is java.io.FileNotFoundException -> MediaError.ProjectError.NotFound(projectId)
                    else -> MediaError.ProjectError.LoadFailed(projectId, error)
                }
            }
        }
    }

    override suspend fun loadProjectFromFile(filePath: String): Result<Project> {
        return withContext(Dispatchers.IO) {
            runCatchingSuspend {
                store().loadProjectFromFile(filePath)
            }.mapError { error ->
                Log.e(TAG, "loadProjectFromFile($filePath) failed", error)
                when (error) {
                    is java.io.FileNotFoundException -> MediaError.ProjectError.NotFound(projectId = filePath)
                    else -> MediaError.ProjectError.LoadFailed(filePath, error)
                }
            }
        }
    }

    override suspend fun getAllProjects(): Result<List<ProjectInfo>> {
        return withContext(Dispatchers.IO) {
            runCatchingSuspend {
                val store = store()
                // One-time migration: older app versions wrote a new timestamped
                // file per editor autosave, leaving duplicate files with the same
                // project id. Prune them (keeps the most recent per id).
                val pruned = store.pruneDuplicateFiles()
                if (pruned > 0) {
                    Log.d(TAG, "Pruned $pruned duplicate project file(s)")
                }
                store.listProjects()
            }.mapError { error ->
                MediaError.FileError.ReadFailed("", error)
            }
        }
    }

    override suspend fun deleteProject(projectId: String): Result<Boolean> {
        return withContext(Dispatchers.IO) {
            runCatchingSuspend {
                // The store removes every file storing this id (older app
                // versions could leave duplicates) and reports whether
                // anything was actually deleted; no silent no-ops.
                if (!store().deleteProject(projectId)) {
                    throw java.io.FileNotFoundException("Project not found: $projectId")
                }
                true
            }.mapError { error ->
                when (error) {
                    is java.io.FileNotFoundException -> MediaError.ProjectError.NotFound(projectId)
                    else -> MediaError.ProjectError.DeleteFailed(projectId, error)
                }
            }
        }
    }

    override suspend fun createNewProject(name: String): Result<Project> {
        return withContext(Dispatchers.IO) {
            runCatchingSuspend {
                // Create a new project and save it immediately
                val project = Project(name = name)
                store().saveProject(project)
                project
            }.mapError { error ->
                when (error) {
                    is java.io.IOException -> MediaError.ProjectError.SaveFailed("", error)
                    else -> MediaError.Unknown(error)
                }
            }
        }
    }

    override suspend fun saveProjectAs(
        project: Project,
        newName: String,
    ): Result<String> {
        return withContext(Dispatchers.IO) {
            runCatchingSuspend {
                // Create a copy with new name and no file path
                val newProject = project.copy(
                    name = newName,
                    filePath = null,
                    id = java.util.UUID.randomUUID().toString(),
                    modifiedAt = Date(),
                )
                // Save the new project
                store().saveProject(newProject)
            }.mapError { error ->
                MediaError.ProjectError.SaveFailed("", error)
            }
        }
    }
}
