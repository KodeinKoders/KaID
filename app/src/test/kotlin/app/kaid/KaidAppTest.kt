package app.kaid

import app.kaid.core.AppState
import app.kaid.core.AppStateFile
import app.kaid.core.KaidDirectories
import app.kaid.core.MemorySecretStore
import app.kaid.core.Node
import app.kaid.core.NodeId
import app.kaid.core.NodeKind
import app.kaid.core.ProjectStore
import java.nio.file.Files
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteRecursively
import kotlin.io.path.exists
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The projects of the application: made, renamed, closed, and opened again at the next launch. */
@OptIn(ExperimentalPathApi::class)
class KaidAppTest {
    private val home = Files.createTempDirectory("kaid-app")
    private val directories = KaidDirectories(home.resolve("support"), home, home.resolve("Projects"))

    @AfterTest
    fun clean() {
        runCatching { home.deleteRecursively() }
    }

    private fun app(state: AppState = AppStateFile(directories.stateFile).load()) =
        KaidApp(directories, AppStateFile(directories.stateFile), MemorySecretStore("k"), state, "k")

    @Test
    fun projectsAreMadeRenamedClosedAndOpenedAgain() {
        val app = app(AppState())
        assertTrue(app.newProject("Phares"))
        assertTrue(app.newProject("Phares"))
        val (first, second) = app.projects.toList()
        assertEquals("Phares", first.name)
        assertEquals("Phares 2", second.name)
        assertTrue(ProjectStore.isProject(first.folder))
        assertEquals(listOf(first.folder.toString(), second.folder.toString()), app.state.value.open)

        // Renamed with a change that was not written yet: it goes with the folder.
        first.session.update { it.copy(nodes = it.nodes + Node(NodeId("r"), NodeKind.Root, name = "Phare au crépuscule")) }
        assertNull(app.rename(first, "Bretagne"))
        val renamed = app.projects.first()
        assertEquals("Bretagne", renamed.name)
        assertFalse(first.folder.exists())
        assertEquals("Phare au crépuscule", renamed.session.project.value[NodeId("r")]?.name)
        assertEquals(renamed.folder.toString(), app.state.value.open.first())
        assertTrue(app.state.value.recent.contains(renamed.folder.toString()))

        // A name that is taken is refused, and nothing moves.
        assertNotNull(app.rename(app.projects[1], "Bretagne"))
        assertTrue(second.folder.exists())

        // Opening an open project brings it forward rather than opening it twice.
        val requests = renamed.focusRequests
        assertTrue(app.open(renamed.folder))
        assertEquals(2, app.projects.size)
        assertNotEquals(requests, renamed.focusRequests)

        // A window closed by the user does not open again; the one open when KaID quits does.
        app.close(app.projects[1])
        assertEquals(listOf(renamed.folder.toString()), app.state.value.open)
        app.close(renamed, quitting = true)
        app.flush()

        val next = app()
        assertEquals(listOf(renamed.folder.toString()), next.state.value.open)
        assertTrue(next.open(java.nio.file.Path.of(next.state.value.open.single())))
        assertEquals("Phare au crépuscule", next.projects.single().session.project.value[NodeId("r")]?.name)
    }

    @Test
    fun theCountsInParallelStartAtOneAndAreTheLastChosen() {
        val app = app(AppState())
        assertTrue(app.newProject("Phares"))
        val ui = app.projects.single().ui
        assertEquals(1 to 1, ui.parallel to ui.versions)
        // Both at once, applied as a whole: written one by one in the global snapshot from the test's thread, the flow that saves them may see
        // the first alone and miss the second's notification.
        androidx.compose.runtime.snapshots.Snapshot.withMutableSnapshot {
            ui.parallel = 3
            ui.versions = 2
        }
        val deadline = System.currentTimeMillis() + 5_000
        while (app.settings.parallelImages != 3 || app.settings.parallelVersions != 2) {
            assertTrue(System.currentTimeMillis() < deadline, "The settings keep the counts: ${app.settings}")
            Thread.sleep(20)
        }
        // Another window, and the next launch, start from them.
        assertTrue(app.newProject("Phares"))
        assertEquals(3 to 2, app.projects.last().ui.let { it.parallel to it.versions })
        app.flush()
        assertEquals(3 to 2, app().settings.let { it.parallelImages to it.parallelVersions })
    }
}
