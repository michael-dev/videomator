package org.videomator.data.repository

import org.videomator.domain.model.audio.Project
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.Date

/**
 * Regression tests for project persistence, in particular the "Delete project"
 * flow of the home screen.
 *
 * Bug being locked in: `saveProject` used to serialize the project as-is, so
 * the JSON stored `"filePath": null` for projects saved at creation time and
 * for the editor's first autosave; `deleteProject` then trusted that null
 * path, deleted nothing and still reported success. Worse, creation save and
 * the editor's first autosave produced two files with the same project id
 * (timestamped default paths), so even a successful file deletion left the
 * project visible in the list.
 */
class ProjectFileStoreTest {

    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var store: ProjectFileStore

    @Before
    fun setUp() {
        store = ProjectFileStore(File(temp.root, "projects"))
    }

    @Test
    fun `save then delete removes the project file`() {
        // A project saved at creation time has filePath == null; delete must
        // still find and remove it.
        val project = Project(name = "My Project")
        assertNull(project.filePath)
        val path = store.saveProject(project)

        assertTrue(File(path).exists())
        assertEquals(1, store.listProjects().size)

        assertTrue(store.deleteProject(project.id))

        assertFalse(File(path).exists())
        assertTrue(store.listProjects().isEmpty())
    }

    @Test
    fun `saved json persists the resolved file path`() {
        val project = Project(name = "Path Test")
        val path = store.saveProject(project)

        val loaded = store.loadProjectFromFile(path)
        assertEquals(path, loaded.filePath)
    }

    @Test
    fun `saving a loaded project reuses the same file`() {
        // Editor autosave flow: load (filePath now known), edit, save again.
        // This must overwrite the same file, not create a duplicate.
        val project = Project(name = "Autosave")
        val path = store.saveProject(project)

        val loaded = store.loadProjectFromFile(path)
        assertEquals(path, loaded.filePath)
        store.saveProject(loaded.copy(name = "Autosave v2"))

        assertEquals(1, store.listProjectFiles().size)
        assertEquals(1, store.listProjects().size)
        assertEquals("Autosave v2", store.loadProject(project.id).name)
    }

    @Test
    fun `delete removes every duplicate file with the same id`() {
        // Simulates the old double-save: creation save and the editor's first
        // autosave landed on two different timestamped paths, both storing
        // the same project id.
        val project = Project(name = "Dup")
        val first = store.saveProject(project)
        val secondPath = File(temp.root, "projects/Dup_20000101_000000${ProjectFileStore.PROJECT_EXTENSION}")
            .absolutePath
        store.saveProject(project.copy(filePath = secondPath))

        assertNotEquals(first, secondPath)
        assertEquals(2, store.listProjectFiles().size)
        // The list dedupes so the project is shown once...
        assertEquals(1, store.listProjects().size)

        // ...but delete must remove BOTH files, otherwise the project
        // reappears in the list on the next load.
        assertTrue(store.deleteProject(project.id))

        assertFalse(File(first).exists())
        assertFalse(File(secondPath).exists())
        assertTrue(store.listProjects().isEmpty())
    }

    @Test
    fun `list dedupes by id keeping the most recently modified file`() {
        val project = Project(name = "Dup")
        val olderPath = store.saveProject(project.copy(modifiedAt = Date(1000)))
        val newerPath = File(temp.root, "projects/Dup_20000101_000000${ProjectFileStore.PROJECT_EXTENSION}")
            .absolutePath
        store.saveProject(project.copy(filePath = newerPath, modifiedAt = Date(2000)))

        val listed = store.listProjects()
        assertEquals(1, listed.size)
        assertEquals(newerPath, listed[0].filePath)

        val all = store.listAllProjectInfos()
        assertEquals(2, all.size)
        assertEquals(newerPath, all[0].filePath) // sorted newest first
        assertEquals(olderPath, all[1].filePath)
    }

    @Test
    fun `delete of unknown project returns false`() {
        store.saveProject(Project(name = "Someone Else"))

        assertFalse(store.deleteProject("no-such-id"))
        // The unrelated project is untouched
        assertEquals(1, store.listProjects().size)
    }

    @Test
    fun `delete works on legacy json with null file path`() {
        // Files written by older app versions store "filePath": null; delete
        // must locate them via the directory scan, not via the JSON field.
        val project = Project(name = "Legacy")
        val path = store.saveProject(project)
        File(path).writeText(
            File(path).readText().replace("\"filePath\": \"$path\"", "\"filePath\": null")
        )

        // Still listed (the scan uses the real file location)...
        assertEquals(1, store.listProjects().size)
        // ...and deletable even though the JSON says filePath is null.
        assertTrue(store.deleteProject(project.id))
        assertFalse(File(path).exists())
        assertTrue(store.listProjects().isEmpty())
    }

    @Test
    fun `prune removes older duplicate files keeping the most recent`() {
        // Simulates the old bug: one file per editor autosave, same project id
        val project = Project(name = "Dup")
        val f1 = store.saveProject(project.copy(modifiedAt = Date(1000)))
        val f2 = File(temp.root, "projects/Dup_20000101_000000${ProjectFileStore.PROJECT_EXTENSION}")
            .absolutePath
            .also { store.saveProject(project.copy(filePath = it, modifiedAt = Date(2000))) }
        val f3 = File(temp.root, "projects/Dup_20000101_000001${ProjectFileStore.PROJECT_EXTENSION}")
            .absolutePath
            .also { store.saveProject(project.copy(filePath = it, modifiedAt = Date(3000))) }

        assertEquals(3, store.listProjectFiles().size)

        assertEquals(2, store.pruneDuplicateFiles())

        assertEquals(1, store.listProjectFiles().size)
        assertEquals(f3, store.listProjects()[0].filePath) // most recent kept
        assertFalse(File(f1).exists())
        assertFalse(File(f2).exists())
        assertTrue(File(f3).exists())
        // A second prune is a no-op
        assertEquals(0, store.pruneDuplicateFiles())
    }

    @Test
    fun `prune is a no-op when there are no duplicates`() {
        store.saveProject(Project(name = "A"))
        store.saveProject(Project(name = "B"))

        assertEquals(0, store.pruneDuplicateFiles())
        assertEquals(2, store.listProjectFiles().size)
    }

    @Test
    fun `loadProject throws for unknown id`() {
        var thrown = false
        try {
            store.loadProject("no-such-id")
        } catch (e: java.io.FileNotFoundException) {
            thrown = true
        }
        assertTrue(thrown)
    }

    // ------------------------------------------------------------------
    // Atomic save (crash safety)
    // ------------------------------------------------------------------

    @Test
    fun `save is atomic and leaves no tmp file behind`() {
        val path = store.saveProject(Project(name = "Atomic"))
        assertTrue(File(path).exists())
        // No leftover .tmp file after a successful save
        assertFalse(File("$path.tmp").exists())
        assertEquals(1, store.listProjectFiles().size)
    }

    @Test
    fun `repeated saves keep only the latest complete content`() {
        val project = Project(name = "V1")
        val path = store.saveProject(project)

        val updated = project.copy(name = "V2", filePath = path, modifiedAt = Date(9999))
        val path2 = store.saveProject(updated)

        assertEquals(path, path2)
        assertFalse(File("$path.tmp").exists())
        // The file parses and holds the LATEST state (a half-written file
        // would fail to parse or show the old name)
        val loaded = store.loadProjectFromFile(path)
        assertEquals("V2", loaded.name)
        assertEquals(1, store.listProjectFiles().size)
    }

    @Test
    fun `save fully replaces a corrupt existing file`() {
        val path = store.saveProject(Project(name = "Good"))
        // Simulate a corrupt file (e.g. crash mid-write in an old app version)
        File(path).writeText("{ this is not json !!!")

        store.saveProject(Project(name = "Recovered", filePath = path))

        val loaded = store.loadProjectFromFile(path)
        assertEquals("Recovered", loaded.name)
        assertFalse(File("$path.tmp").exists())
    }

    @Test
    fun `a stale tmp file from a crashed save is cleaned by the next save`() {
        val path = store.saveProject(Project(name = "X"))
        // Simulate a crash between tmp write and rename
        File("$path.tmp").writeText("{\"partial\": true")

        store.saveProject(Project(name = "Y", filePath = path))

        assertFalse(File("$path.tmp").exists())
        assertEquals("Y", store.loadProjectFromFile(path).name)
    }

    @Test
    fun `loadProjectFromFile throws on a corrupt file`() {
        val path = store.saveProject(Project(name = "Z"))
        File(path).writeText("garbage")
        var thrown = false
        try {
            store.loadProjectFromFile(path)
        } catch (e: Exception) {
            thrown = true
        }
        assertTrue(thrown)
        // ...and the list simply skips the unreadable file
        assertEquals(0, store.listProjects().size)
    }
}
