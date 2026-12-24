package app.kaid

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import app.kaid.core.AppState
import app.kaid.core.AppStateFile
import app.kaid.core.Generator
import app.kaid.core.ImageModels
import app.kaid.core.KaidDirectories
import app.kaid.core.Params
import app.kaid.core.ProjectSession
import app.kaid.core.ProjectStore
import app.kaid.core.SecretStore
import app.kaid.core.Settings
import app.kaid.core.WindowGeometries
import app.kaid.core.WindowGeometriesFile
import app.kaid.core.WindowGeometry
import app.kaid.core.gemini.GeminiClient
import app.kaid.project.DEFAULT_CUSTOM_FORMAT
import app.kaid.project.ProjectUi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

private val logger = LoggerFactory.getLogger("app.kaid.KaidApp")

/** A project open in a window: its session (the tree and the calls), and what the window shows of it. */
internal class OpenProject(val folder: Path, val session: ProjectSession, val scope: CoroutineScope) {
    val ui = ProjectUi(session)

    /** Incremented to bring the window to the front (the project was opened again). */
    var focusRequests by mutableIntStateOf(0)

    val name: String get() = folder.fileName?.toString() ?: folder.toString()
}

/**
 * What KaID holds while it runs, besides its windows: the settings and the projects ([AppState], written to `settings.json` as they change), the
 * API key (in the keychain, [secrets]), and the projects that are open, one window each.
 */
internal class KaidApp(
    val directories: KaidDirectories,
    private val stateFile: AppStateFile,
    private val secrets: SecretStore,
    initial: AppState,
    initialKey: String?,
) {
    private val writer = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow(initial)
    val state: StateFlow<AppState> = _state.asStateFlow()

    val settings: Settings get() = _state.value.settings

    private val _key = MutableStateFlow(initialKey)

    /** The API key, read once from the keychain at launch. */
    val key: StateFlow<String?> = _key.asStateFlow()

    val client = GeminiClient({ _key.value })

    /** The projects open, one window each, in the order they were opened. */
    val projects = mutableStateListOf<OpenProject>()

    var settingsOpen by mutableStateOf(false)
    var aboutOpen by mutableStateOf(false)

    /** Where each project's window was, by its folder. */
    private val geometriesFile = WindowGeometriesFile(directories.windowsFile)
    private var geometries = geometriesFile.load()

    init {
        @OptIn(FlowPreview::class)
        writer.launch {
            state.drop(1).debounce(300).collect { save(it) }
        }
    }

    private fun save(state: AppState) {
        try {
            stateFile.save(state)
        } catch (e: Exception) {
            logger.error("Cannot write the settings", e)
        }
    }

    fun update(change: (AppState) -> AppState) = _state.update(change)

    fun updateSettings(change: (Settings) -> Settings) = update { it.copy(settings = change(it.settings)) }

    /** Saves [key] in the keychain (off the UI thread, which a keychain's dialog would block), or deletes it when null. */
    fun saveKey(key: String?) {
        _key.value = key
        writer.launch {
            try {
                if (key == null) secrets.delete() else secrets.write(key)
            } catch (e: Exception) {
                logger.error("Cannot write the API key in the keychain", e)
            }
        }
    }

    /** The folder of the projects (the settings', or `~/Pictures/KaID`). */
    val projectsFolder: Path get() = settings.projectsFolder(directories)

    /** Opens the project [folder] in a window, or brings its window to the front when it is open. Returns false when it cannot be read. */
    fun open(folder: Path): Boolean {
        val normalized = folder.toAbsolutePath().normalize()
        projects.firstOrNull { it.folder == normalized }?.let {
            it.focusRequests++
            return true
        }
        val project = try {
            openSession(normalized)
        } catch (e: Exception) {
            logger.error("Cannot open the project {}", normalized, e)
            return false
        }
        projects += project
        update { state -> state.opened(normalized).copy(open = (state.open + normalized.toString()).distinct()) }
        return true
    }

    private fun openSession(folder: Path): OpenProject {
        val store = if (ProjectStore.isProject(folder)) ProjectStore(folder) else ProjectStore.create(folder)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val session = ProjectSession(store, Generator(client, store) { settings.keepThoughts }, scope)
        return OpenProject(folder, session, scope).also { open ->
            val ui = open.ui
            ui.newDiscussionParams = { Params(includeThoughts = settings.showThoughts).forModel(ImageModels.of(settings.defaultModel)) }
            // The counts in parallel start from the last ones chosen, in any window, and are kept as they change.
            ui.parallel = settings.parallelImages.coerceIn(1, 4)
            ui.versions = settings.parallelVersions.coerceIn(1, 4)
            ui.segmentationThinking = settings.segmentationThinking.takeIf { it in ImageModels.nanoBanana3.thinkingLevels } ?: "minimal"
            settings.customFormat?.takeIf(app.kaid.core.Formats::isCustom)?.let { ui.customFormat = it }
            scope.launch {
                snapshotFlow { ui.parallel to ui.versions }.collect { (images, versions) ->
                    if (settings.parallelImages != images || settings.parallelVersions != versions) {
                        updateSettings { it.copy(parallelImages = images, parallelVersions = versions) }
                    }
                }
            }
            scope.launch {
                snapshotFlow { ui.segmentationThinking }.collect { level ->
                    if (settings.segmentationThinking != level) updateSettings { it.copy(segmentationThinking = level) }
                }
            }
            scope.launch {
                snapshotFlow { ui.customFormat }.collect { format ->
                    if (format != DEFAULT_CUSTOM_FORMAT && settings.customFormat != format) updateSettings { it.copy(customFormat = format) }
                }
            }
        }
    }

    /** Makes a project called [name] in the projects' folder and opens it. */
    fun newProject(name: String): Boolean {
        val folder = try {
            Files.createDirectories(projectsFolder)
            ProjectStore.newFolder(projectsFolder, name).also { ProjectStore.create(it) }
        } catch (e: Exception) {
            logger.error("Cannot create a project in {}", projectsFolder, e)
            return false
        }
        return open(folder)
    }

    /** The projects in the projects' folder, the last modified first. */
    fun projectsInFolder(): List<Path> = try {
        ProjectStore.list(projectsFolder)
    } catch (e: Exception) {
        emptyList()
    }

    /** The recent projects that still exist. */
    fun recentProjects(): List<Path> = state.value.recent.map { Path.of(it) }.filter { ProjectStore.isProject(it) }

    /**
     * Closes [project]'s window, after writing it. When [quitting], it stays in the projects to open again at the next launch.
     */
    fun close(project: OpenProject, quitting: Boolean = false) {
        project.session.flush()
        project.scope.cancel()
        projects.remove(project)
        if (!quitting) update { state -> state.copy(open = state.open - project.folder.toString()) }
    }

    /** Renames [project]'s folder to [name]; the window stays, on the renamed project. Returns an error to show, or null. */
    fun rename(project: OpenProject, name: String): String? {
        val clean = name.trim().replace(Regex("[/\\\\:*?\"<>|]"), "-")
        if (clean.isEmpty() || clean == project.name) return null
        val target = project.folder.resolveSibling(clean)
        if (Files.exists(target)) return clean
        val index = projects.indexOf(project)
        project.session.flush()
        project.scope.cancel()
        try {
            Files.move(project.folder, target, StandardCopyOption.ATOMIC_MOVE)
        } catch (e: Exception) {
            logger.error("Cannot rename {} to {}", project.folder, target, e)
            projects[index] = openSession(project.folder)
            return clean
        }
        projects[index] = openSession(target)
        val old = project.folder.toString()
        update { state ->
            state.copy(
                open = state.open.map { if (it == old) target.toString() else it },
                recent = state.recent.map { if (it == old) target.toString() else it },
            )
        }
        geometries.projects[old]?.let { saveGeometry(target, it) }
        return null
    }

    fun geometry(folder: Path): WindowGeometry? = geometries.projects[folder.toString()]

    fun saveGeometry(folder: Path, geometry: WindowGeometry) {
        geometries = WindowGeometries(projects = geometries.projects + (folder.toString() to geometry))
        val value = geometries
        writer.launch {
            try {
                geometriesFile.save(value)
            } catch (e: Exception) {
                logger.warn("Cannot write the windows' places", e)
            }
        }
    }

    /** Writes everything: KaID quits. */
    fun flush() {
        for (project in projects.toList()) {
            runCatching { project.session.flush() }
        }
        save(state.value)
        runCatching { geometriesFile.save(geometries) }
        writer.cancel()
    }
}
