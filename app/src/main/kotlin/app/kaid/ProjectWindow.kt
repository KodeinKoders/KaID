package app.kaid

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberWindowState
import app.kaid.project.ImageWindow
import app.kaid.core.ThemeChoice
import app.kaid.core.WindowGeometry
import app.kaid.project.NameDialog
import app.kaid.project.ProjectScreen
import app.kaid.project.attachFiles
import app.kaid.project.takesFiles
import app.kaid.project.chooseFolder
import app.kaid.project.handleMaskKey
import app.kaid.project.handleProjectKey
import app.kaid.project.reveal
import app.kaid.ui.isShortcutPressed
import app.kaid.ui.IconButton
import app.kaid.ui.Icons
import app.kaid.ui.Icon
import app.kaid.ui.Kaid
import app.kaid.ui.KaidMenu
import app.kaid.ui.menu
import app.kaid.ui.strings
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import org.jetbrains.jewel.ui.component.Text
import org.jetbrains.jewel.window.DecoratedWindow
import org.jetbrains.jewel.window.TitleBar
import org.jetbrains.jewel.window.utils.clientRegion
import app.kaid.update.UpdateButton
import app.kaid.update.UpdateControls
import org.slf4j.LoggerFactory
import java.awt.datatransfer.DataFlavor
import java.awt.dnd.DnDConstants
import java.awt.dnd.DropTarget
import java.awt.dnd.DropTargetAdapter
import java.awt.dnd.DropTargetDragEvent
import java.awt.dnd.DropTargetDropEvent
import java.awt.dnd.DropTargetEvent
import kotlinx.coroutines.launch
import java.io.File
import java.nio.file.Path


private val logger = LoggerFactory.getLogger("app.kaid.ProjectWindow")
/** What the project's menu and its shortcuts ask: the name of a new project, or of the project renamed. */
private enum class NameQuestion { New, Rename }

/**
 * The window of [project]: the title bar, with the project's name in the middle (a click opens the projects' menu: KaID has no menu bar) and the
 * buttons of the theme and the settings on the right; the project under it ([ProjectScreen]). ⌘N makes a project, ⌘O opens one, ⌘W closes the
 * window, ⌘, opens the settings.
 */
@Composable
internal fun ProjectWindow(
    app: KaidApp,
    project: OpenProject,
    dark: Boolean,
    onClose: () -> Unit,
    updates: UpdateControls = UpdateControls.NONE,
) {
    val s = strings
    val geometry = remember { app.geometry(project.folder) }
    val state = rememberWindowState(
        placement = if (geometry?.maximized == true) WindowPlacement.Maximized else WindowPlacement.Floating,
        position = geometry?.let { WindowPosition(it.x.dp, it.y.dp) } ?: WindowPosition.PlatformDefault,
        size = geometry?.let { DpSize(it.width.dp, it.height.dp) } ?: DpSize(1440.dp, 960.dp),
    )
    // Where the window is, kept as it moves (once it stops).
    @OptIn(FlowPreview::class)
    LaunchedEffect(project.folder) {
        snapshotFlow { Triple(state.position, state.size, state.placement) }.debounce(500).collect { (position, size, placement) ->
            if (position is WindowPosition.Absolute) {
                app.saveGeometry(
                    project.folder,
                    WindowGeometry(position.x.value.toInt(), position.y.value.toInt(), size.width.value.toInt(), size.height.value.toInt(), placement == WindowPlacement.Maximized),
                )
            }
        }
    }
    var question by remember { mutableStateOf<NameQuestion?>(null) }
    var questionError by remember { mutableStateOf<String?>(null) }
    val ui = project.ui
    val openFolder = {
        chooseFolder(s.openProject, app.projectsFolder)?.let { app.open(it) }
        Unit
    }
    DecoratedWindow(
        onCloseRequest = onClose,
        title = "${project.name} · KaID",
        icon = remember { AppIcon.painter() },
        state = state,
        onPreviewKeyEvent = { event ->
            if (handleMaskKey(ui, event)) return@DecoratedWindow true
            if (event.type != KeyEventType.KeyDown || !event.isShortcutPressed || event.isShiftPressed) return@DecoratedWindow false
            when (event.key) {
                Key.N -> { question = NameQuestion.New; true }
                Key.O -> { openFolder(); true }
                Key.W -> { onClose(); true }
                Key.Comma -> { app.settingsOpen = true; true }
                else -> false
            }
        },
        onKeyEvent = { event -> handleProjectKey(ui, event) },
    ) {
        LaunchedEffect(project.focusRequests) { if (project.focusRequests > 0) window.toFront() }
        // Files dropped on the window go with the prompt being written, whose box says so while they are dragged; not while the composer's action
        // takes none (the layers, the objects, an upscale).
        val dropScope = androidx.compose.runtime.rememberCoroutineScope()
        DisposableEffect(window) {
            fun takes(): Boolean = ui.newDiscussion || ui.resolve(ui.session.project.value).let { it != null && takesFiles(ui.actionOn(it)) }
            val target = DropTarget(window.contentPane, DnDConstants.ACTION_COPY, object : DropTargetAdapter() {
                override fun dragEnter(event: DropTargetDragEvent) {
                    if (event.isDataFlavorSupported(DataFlavor.javaFileListFlavor) && takes()) {
                        event.acceptDrag(DnDConstants.ACTION_COPY)
                        ui.draggingFiles = true
                    } else {
                        event.rejectDrag()
                    }
                }

                override fun dragExit(event: DropTargetEvent) {
                    ui.draggingFiles = false
                }

                override fun drop(event: DropTargetDropEvent) {
                    ui.draggingFiles = false
                    if (!takes()) {
                        event.rejectDrop()
                        return
                    }
                    try {
                        event.acceptDrop(DnDConstants.ACTION_COPY)
                        @Suppress("UNCHECKED_CAST")
                        val files = event.transferable.getTransferData(DataFlavor.javaFileListFlavor) as List<File>
                        dropScope.launch { ui.attachFiles(files.map { it.toPath() }) }
                        event.dropComplete(true)
                    } catch (e: Exception) {
                        logger.warn("Cannot take the dropped files", e)
                        event.dropComplete(false)
                    }
                }
            })
            onDispose { target.component = null }
        }
        TitleBar {
            var menuOpen by remember { mutableStateOf(false) }
            // On Windows, the rest of the title bar is the window's caption, where a press moves the window and a double click maximizes it: each
            // control is a client region of Jewel's (KaSH's finding). Nothing changes on macOS.
            Box(Modifier.align(Alignment.CenterHorizontally).clientRegion("title-bar-project")) {
                Row(
                    Modifier.clickable { menuOpen = true }.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("${project.name} · KaID", fontWeight = FontWeight.Medium)
                    Spacer(Modifier.width(4.dp))
                    Icon(Icons.ChevronDown, Kaid.colors.muted, 10.dp)
                }
                if (menuOpen) {
                    KaidMenu(
                        projectMenu(app, project, onNew = { question = NameQuestion.New }, onOpen = openFolder, onRename = { question = NameQuestion.Rename }),
                        onDismiss = { menuOpen = false },
                    )
                }
            }
            Row(Modifier.align(Alignment.End).padding(end = 8.dp).clientRegion("title-bar-buttons"), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                // A new version of KaID: downloaded, or installed by a restart, from here.
                UpdateButton(updates)
                IconButton(if (dark) Icons.Moon else Icons.Sun, s.toggleTheme, onClick = {
                    app.updateSettings { it.copy(theme = if (dark) ThemeChoice.Light else ThemeChoice.Dark) }
                }, size = 30.dp)
                IconButton(Icons.Sliders, s.settings, onClick = { app.settingsOpen = true }, size = 30.dp, shortcut = "⌘,")
            }
        }
        Box {
            ProjectScreen(ui, project.name, onOpenSettings = { app.settingsOpen = true })
            when (question) {
                NameQuestion.New -> NameDialog(s.newProject.removeSuffix("…"), s.untitledProject, s.create, questionError) { name ->
                    if (name == null || app.newProject(name)) {
                        question = null
                        questionError = null
                    }
                }
                NameQuestion.Rename -> NameDialog(s.renameProject.removeSuffix("…"), project.name, s.rename, questionError) { name ->
                    val error = name?.let { app.rename(project, it) }
                    if (error == null) {
                        question = null
                        questionError = null
                    } else {
                        questionError = s.projectExists(error)
                    }
                }
                null -> Unit
            }
        }
        // The image's window is modal: the project's takes nothing while it is open.
        val blocked = ui.zoomed != null
        androidx.compose.runtime.DisposableEffect(blocked) {
            window.isEnabled = !blocked
            if (!blocked) window.toFront()
            onDispose { }
        }
        ui.zoomed?.let { image -> ImageWindow(ui, image, owner = window) }
    }
}

/** The projects' menu, on the project's name: the recent projects, those of the projects' folder, and what makes, opens and renames one. */
@Composable
private fun projectMenu(app: KaidApp, project: OpenProject, onNew: () -> Unit, onOpen: () -> Unit, onRename: () -> Unit) = run {
    val s = strings
    val recent = remember { app.recentProjects().filter { it != project.folder }.take(8) }
    val inFolder = remember { app.projectsInFolder().filter { it != project.folder && it !in recent }.take(12) }
    menu {
        if (recent.isNotEmpty()) {
            header(s.recentProjects)
            for (folder in recent) action(folderName(folder), hint = folder.parent?.toString()) { app.open(folder) }
            divider()
        }
        if (inFolder.isNotEmpty()) {
            header(s.projectsInFolder)
            for (folder in inFolder) action(folderName(folder)) { app.open(folder) }
            divider()
        }
        action(s.newProject, "⌘N", onClick = onNew)
        action(s.openProject, "⌘O", onClick = onOpen)
        divider()
        action(s.renameProject, onClick = onRename)
        action(s.revealProject) { reveal(project.folder) }
    }
}

private fun folderName(folder: Path) = folder.fileName?.toString() ?: folder.toString()
