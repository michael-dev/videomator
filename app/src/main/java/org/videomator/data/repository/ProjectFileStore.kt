package org.videomator.data.repository

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import org.videomator.domain.model.audio.Project
import org.videomator.domain.model.audio.ProjectInfo
import java.io.File
import java.io.FileReader
import java.io.FileWriter
import java.util.Date

/**
 * Pure-JVM project persistence: one JSON file per project in a directory.
 *
 * Extracted from [ProjectRepositoryImpl] so the save/load/delete logic can be
 * unit-tested on the JVM (no [android.content.Context], no [android.util.Log]).
 *
 * Invariants enforced here:
 * - [saveProject] always writes the resolved file path into the JSON, so a
 *   project file is self-describing.
 * - [deleteProject] locates files by scanning the directory (never trusts the
 *   `filePath` stored in the JSON, which is `null` in files written by older
 *   app versions) and removes **every** file storing the given project id,
 *   because older versions could leave duplicates (one per save with a fresh
 *   timestamped path).
 *
 * @property projectsDir Directory holding the `*.videomator.json` files
 */
class ProjectFileStore(
    private val projectsDir: File,
) {

    companion object {
        /** Extension of project files written by Videomator. */
        const val PROJECT_EXTENSION = ".videomator.json"

        /** Legacy extensions written by the app when it was named Audiomator:
         *  still read (and pruned/deleted) so existing projects keep working. */
        const val LEGACY_EXTENSION = ".audiomator.json"
        const val LEGACY_EXTENSION_V0 = ".audiomator"

        /** Gson instance with custom adapters for serialization */
        private val gson: Gson by lazy {
            GsonBuilder()
                .setPrettyPrinting()
                .registerTypeAdapter(Date::class.java, DateTypeAdapter())
                .create()
        }
    }

    /** Creates the projects directory if missing and returns it. */
    fun ensureDir(): File = projectsDir.apply {
        if (!exists()) {
            mkdirs()
        }
    }

    /**
     * Gets the default project file path for a new project.
     */
    fun defaultProjectPath(project: Project): String {
        val sanitizedName = project.name
            .replace("[^a-zA-Z0-9._-]".toRegex(), "_")
            .replace("^\\.".toRegex(), "_")
        val timestamp = java.text.SimpleDateFormat("yyyyMMdd_HHmmss").format(Date())
        return File(ensureDir(), "${sanitizedName}_$timestamp$PROJECT_EXTENSION").absolutePath
    }

    /**
     * Saves a project and returns the file path it was written to.
     *
     * The resolved path is stored in the JSON (`filePath` field) so the file
     * is self-describing; callers must not rely on the incoming
     * `project.filePath` being persisted as-is.
     *
     * The write is **atomic**: the JSON goes to `<path>.tmp` first and is then
     * renamed over the target, so a crash mid-save can never leave a
     * half-written (unparseable) project file behind.
     */
    fun saveProject(project: Project): String {
        val filePath = project.filePath ?: defaultProjectPath(project)
        File(filePath).parentFile?.mkdirs()
        val json = gson.toJson(project.copy(filePath = filePath))
        val target = File(filePath)
        val tmp = File("$filePath.tmp")
        try {
            FileWriter(tmp).use { writer ->
                writer.write(json)
            }
            if (!tmp.renameTo(target)) {
                // Fallback for filesystems where rename over an existing file fails
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        } catch (e: Exception) {
            // Never leave a stale temp file behind on failure
            tmp.delete()
            throw e
        }
        return filePath
    }

    /**
     * Loads a project from a file.
     *
     * @throws java.io.FileNotFoundException if the file does not exist
     * @throws java.io.IOException if the file cannot be parsed
     */
    fun loadProjectFromFile(filePath: String): Project {
        val file = File(filePath)
        if (!file.exists()) {
            throw java.io.FileNotFoundException("Project file not found: $filePath")
        }
        val json = FileReader(file).use { reader ->
            reader.readText()
        }
        // Use Project::class.java instead of an anonymous TypeToken<Project>:
        // R8 strips the generic Signature of the anonymous subclass in release
        // builds, and Gson then throws "TypeToken must be created with a type
        // argument" — silently skipping every project file (empty home list,
        // "Project not found" right after creating a project).
        return gson.fromJson(json, Project::class.java)
            ?: throw java.io.IOException("Failed to parse project file")
    }

    /**
     * Lists all project files, including duplicates that share a project id.
     */
    fun listProjectFiles(): List<File> {
        if (!projectsDir.exists()) {
            return emptyList()
        }
        // Match the full file suffix: File.extension would return
        // just "json" for "name.videomator.json".
        return projectsDir.listFiles { file ->
            file.isFile && (
                file.name.endsWith(PROJECT_EXTENSION) ||
                file.name.endsWith(LEGACY_EXTENSION) ||
                file.name.endsWith(LEGACY_EXTENSION_V0)
            )
        }?.toList() ?: emptyList()
    }

    /**
     * Lists one [ProjectInfo] per project file, newest first.
     * Unreadable files are skipped.
     */
    fun listAllProjectInfos(): List<ProjectInfo> {
        return listProjectFiles().mapNotNull { file ->
            try {
                val project = loadProjectFromFile(file.absolutePath)
                ProjectInfo.fromProject(project.copy(filePath = file.absolutePath))
            } catch (e: Exception) {
                null
            }
        }.sortedByDescending { it.modifiedAt }
    }

    /**
     * Lists the projects for display: deduplicated by id, keeping the most
     * recently modified file for each id.
     */
    fun listProjects(): List<ProjectInfo> {
        return listAllProjectInfos().distinctBy { it.id }
    }

    /**
     * Loads a project by id. When duplicate files exist, the most recently
     * modified one wins.
     *
     * @throws java.io.FileNotFoundException if no project has this id
     */
    fun loadProject(projectId: String): Project {
        val info = listProjects().find { it.id == projectId }
            ?: throw java.io.FileNotFoundException("Project not found: $projectId")
        return loadProjectFromFile(info.filePath ?: "")
    }

    /**
     * Deletes obsolete duplicate files.
     *
     * Older app versions did not persist the resolved file path into the
     * project JSON, so every editor autosave (including the one fired just
     * after opening a project) wrote a NEW timestamped file with the same
     * project id. This prunes those duplicates: for each id only the most
     * recent file is kept (by project `modifiedAt`, then by file modification
     * time), the others are deleted.
     *
     * Best-effort: a file that cannot be deleted is skipped, never thrown.
     *
     * @return number of files deleted
     */
    fun pruneDuplicateFiles(): Int {
        val byId = listAllProjectInfos().groupBy { it.id }
        var pruned = 0
        for ((_, group) in byId) {
            if (group.size <= 1) continue
            val keep = group.maxWith(
                compareBy(
                    { it.modifiedAt },
                    { File(it.filePath ?: "").lastModified() },
                )
            )
            for (info in group) {
                if (info.filePath == keep.filePath) continue
                try {
                    val file = File(info.filePath ?: continue)
                    if (file.exists() && file.delete()) {
                        pruned++
                    }
                } catch (e: Exception) {
                    // best-effort: skip files that cannot be deleted
                }
            }
        }
        return pruned
    }

    /**
     * Deletes every file storing [projectId].
     *
     * Files are located by scanning [projectsDir] and matching the id stored
     * in each JSON — never by trusting the `filePath` field inside the JSON,
     * which is `null` in files written by older app versions. All duplicates
     * are removed so the project disappears from the list for good.
     *
     * @return true if at least one file was deleted, false if no file stores
     *   this project id
     * @throws java.io.IOException if a matching file exists but cannot be deleted
     */
    fun deleteProject(projectId: String): Boolean {
        var deletedAny = false
        for (info in listAllProjectInfos()) {
            if (info.id != projectId) {
                continue
            }
            val path = info.filePath ?: continue
            val file = File(path)
            if (file.exists()) {
                if (!file.delete()) {
                    throw java.io.IOException("Failed to delete project file: ${file.absolutePath}")
                }
                deletedAny = true
            }
        }
        return deletedAny
    }

    /**
     * Custom Gson type adapter for Date serialization/deserialization.
     */
    private class DateTypeAdapter : com.google.gson.TypeAdapter<Date>() {
        private val dateFormat = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSZ")

        override fun write(out: com.google.gson.stream.JsonWriter, value: Date?) {
            if (value == null) {
                out.nullValue()
            } else {
                out.value(dateFormat.format(value))
            }
        }

        override fun read(`in`: com.google.gson.stream.JsonReader): Date? {
            return if (`in`.peek() == com.google.gson.stream.JsonToken.NULL) {
                `in`.nextNull()
                null
            } else {
                try {
                    dateFormat.parse(`in`.nextString())
                } catch (e: java.text.ParseException) {
                    Date(`in`.nextLong()) // Fallback to timestamp
                }
            }
        }
    }
}
