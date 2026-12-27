package app.kaid.project

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kaid.core.Image
import app.kaid.core.Node
import app.kaid.core.NodeId
import app.kaid.core.Notice
import app.kaid.core.Operation
import app.kaid.core.Project
import app.kaid.core.Tool
import app.kaid.mask.maskKeys
import app.kaid.core.deleteFrom
import app.kaid.core.deleteNode
import app.kaid.core.deleteNodes
import app.kaid.core.deleteRootImage
import app.kaid.core.deleteVersion
import app.kaid.core.duplicate
import app.kaid.core.rename
import app.kaid.core.position
import app.kaid.core.retain
import app.kaid.ui.isShortcutPressed
import app.kaid.ui.Kaid
import app.kaid.ui.KaidButton
import app.kaid.ui.Strings
import app.kaid.ui.TextInput
import app.kaid.ui.strings
import kotlinx.coroutines.delay
import org.jetbrains.jewel.ui.component.Text
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * A project's window under its title bar: the tree, the viewer and its composer, the right panel; over them, the notices of the calls that
 * failed, and the questions before a deletion. The image shown big is a window of its own ([ImageWindow]).
 */
@Composable
internal fun ProjectScreen(ui: ProjectUi, projectName: String, onOpenSettings: () -> Unit, modifier: Modifier = Modifier) {
    val colors = Kaid.colors
    val s = strings
    val session = ui.session
    val project by session.project.collectAsState()
    val calls by session.calls.collectAsState()
    val notices by session.notices.collectAsState()
    SideEffect { ui.strings = s }
    LaunchedEffect(project) {
        if (ui.node == null && !ui.drafting) ui.select(project.roots.firstOrNull()?.id, project) else ui.ensureSelection(project)
    }
    val selection = ui.resolve(project)
    // The panel's parameters follow the image shown, when another is (a click, the keys, the first image of a new frame).
    LaunchedEffect(selection?.image?.id) { selection?.let(ui::takeParamsOf) }
    // The action set up on an image lasts while that image is selected and the panel's model offers it; a mask edit decodes its image first.
    val action = ui.actionOn(selection)
    LaunchedEffect(action) {
        if (action == null) ui.action = null
        // A mask already drawn on that image stays, unless the mask edit starts from objects ("Utiliser comme masque").
        val kept = action?.tool == Tool.MaskEdit && ui.mask?.source?.id == action.ref.image && ui.initialMask == null
        if (!kept) {
            ui.mask = null
            if (action?.tool == Tool.MaskEdit) ui.mask = app.kaid.mask.loadMask(ui, action.ref)
        }
    }
    val nodeActions = remember(ui) { WindowNodeActions(ui) }
    val imageActions = remember(ui) { WindowImageActions(ui) }
    CompositionLocalProvider(LocalImageActions provides imageActions) {
        Box(modifier.fillMaxSize().background(colors.background)) {
            Row(Modifier.fillMaxSize()) {
                TreePanel(project, projectName, ui, session.store, nodeActions, Modifier.width(300.dp))
                Box(Modifier.width(1.dp).fillMaxHeight().background(colors.separator))
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    Column(Modifier.fillMaxSize()) {
                        Viewer(project, selection, ui, session.store, calls, imageActions, Modifier.weight(1f))
                        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.separator))
                        Composer(project, selection, ui)
                    }
                    Notices(notices, ui, onOpenSettings, Modifier.align(Alignment.TopEnd).padding(12.dp))
                }
                Box(Modifier.width(1.dp).fillMaxHeight().background(colors.separator))
                SidePanel(project, selection, ui, session.store, calls)
            }
            ui.confirm?.let { confirmation -> ConfirmDialog(confirmation, onDismiss = { ui.confirm = null }) }
            ui.toast?.let { text ->
                LaunchedEffect(text) {
                    delay(2500)
                    ui.toast = null
                }
                Box(
                    Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp).background(Color(0xE61E1F22), RoundedCornerShape(6.dp))
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    Text(text, color = Color.White, fontSize = 12.sp)
                }
            }
        }
    }
}

/**
 * The keys of a mask edit (its tools, undo, the zoom, Space to move the image, Escape to end it), for the window's preview: before the control that
 * has the focus, so that Space moves the image rather than pressing the button last clicked. They leave the composer's prompt its letters.
 */
internal fun handleMaskKey(ui: ProjectUi, event: KeyEvent): Boolean {
    val editor = ui.maskOn(ui.resolve(ui.session.project.value)) ?: return false
    return maskKeys(editor, event.type == KeyEventType.KeyDown, event.key, event.isShortcutPressed, event.isShiftPressed, onClose = { ui.action = null })
}

/**
 * What a key does in a project's window when nothing else took it (a field takes its letters and ⌫): ↩ makes a variation of the selected image,
 * M sets a mask edit up, F2 renames the node, ⌫ deletes it, ⌘E exports the image, Escape closes what is open. With several nodes chosen in the
 * tree, ⌫ and ⌘E act on them all, and Escape keeps only the one shown.
 */
internal fun handleProjectKey(ui: ProjectUi, event: KeyEvent): Boolean {
    val project = ui.session.project.value
    // The window's keys (⌫ deletes the node, ↩, M, F2) do nothing during a mask edit, even while its image is decoded.
    if (ui.actionOn(ui.resolve(project))?.tool == Tool.MaskEdit) {
        if (event.type == KeyEventType.KeyDown && !event.isShortcutPressed && event.key in setOf(Key.Backspace, Key.Delete, Key.Enter, Key.M, Key.F2)) return true
    }
    if (event.type != KeyEventType.KeyDown) return false
    val node = ui.node ?: return false
    val actions = WindowNodeActions(ui)
    val marked = ui.markedIn(project).takeIf { it.size > 1 }
    return when {
        event.key == Key.Escape && marked != null -> { ui.unmark(); true }
        marked != null && event.key == Key.E && event.isShortcutPressed && !event.isShiftPressed -> { actions.exportAll(marked); true }
        marked != null && (event.key == Key.Backspace || event.key == Key.Delete) && !event.isShortcutPressed -> { actions.deleteAll(marked); true }
        event.key == Key.Escape && ui.actionOn(ui.resolve(project)) != null -> { ui.action = null; true }
        event.key == Key.Escape && ui.rootImage != null -> { ui.selectRootImage(null); true }
        event.key == Key.F2 -> { actions.startRename(node); true }
        event.key == Key.E && event.isShortcutPressed && !event.isShiftPressed -> { actions.export(node); true }
        event.isShortcutPressed -> false
        event.key == Key.Enter -> { actions.variation(node); true }
        event.key == Key.M -> { actions.maskEdit(node); true }
        (event.key == Key.Backspace || event.key == Key.Delete) && project[node] != null -> { actions.delete(node); true }
        else -> false
    }
}

/** The image of a node that its menu acts on: the selected one when the node is the selection, its last one otherwise. */
private fun imageOf(ui: ProjectUi, project: Project, node: Node): Image? {
    if (ui.node == node.id) ui.resolve(project)?.image?.let { return it }
    return node.thumbnail
}

private class WindowNodeActions(private val ui: ProjectUi) : NodeActions {
    private val session get() = ui.session
    private val project get() = session.project.value
    private val s: Strings get() = ui.strings

    private fun withImage(id: NodeId, block: (Node, Image) -> Unit) {
        val node = project[id] ?: return
        val image = imageOf(ui, project, node) ?: return
        block(node, image)
    }

    override fun variation(node: NodeId) = withImage(node) { n, image -> WindowImageActions(ui).tool(Tool.Variation, n, image) }
    override fun maskEdit(node: NodeId) = withImage(node) { n, image -> WindowImageActions(ui).tool(Tool.MaskEdit, n, image) }
    override fun layers(node: NodeId) = withImage(node) { n, image -> WindowImageActions(ui).tool(Tool.Layers, n, image) }
    override fun segment(node: NodeId) = withImage(node) { n, image -> WindowImageActions(ui).tool(Tool.Segmentation, n, image) }
    override fun upscale(node: NodeId) = withImage(node) { n, image -> WindowImageActions(ui).tool(Tool.Upscaling, n, image) }

    override fun duplicate(node: NodeId) {
        var copy: NodeId? = null
        session.update { project ->
            val (duplicated, id) = project.duplicate(node, { s.copyOf(it) })
            copy = id
            duplicated
        }
        copy?.let { ui.select(it) }
    }

    override fun startRename(node: NodeId) {
        ui.select(node)
        ui.renaming = node
    }

    override fun rename(node: NodeId, name: String) = session.update { it.rename(node, name) }

    override fun export(node: NodeId) = withImage(node) { _, image -> WindowImageActions(ui).export(image) }

    override fun copyPrompt(node: NodeId) {
        val n = project[node] ?: return
        val prompt = if (n.isRoot) {
            ui.resolve(project)?.image?.let { image -> n.turns.firstOrNull { turn -> turn.images.any { it.id == image.id } }?.prompt } ?: n.turns.lastOrNull()?.prompt
        } else {
            ui.resolve(project)?.frame?.prompt ?: n.frames.lastOrNull()?.prompt
        }
        prompt?.let { WindowImageActions(ui).copyPrompt(it) }
    }

    override fun delete(node: NodeId) {
        val n = project[node] ?: return
        ui.confirm = Confirmation(if (n.isRoot) s.deleteDiscussion else s.deleteNode, s.confirmDelete(n.displayName), s.delete) {
            val parent = n.parent
            session.update { it.deleteNode(node) }
            ui.select(parent ?: session.project.value.roots.firstOrNull()?.id)
        }
    }

    override fun exportAll(nodes: List<NodeId>) {
        val images = nodes.mapNotNull { id -> project[id]?.let { n -> n.thumbnail?.let { n to it } } }
        if (images.isEmpty()) return
        val folder = chooseFolder(s.exportImages(images.size)) ?: return
        val used = HashSet<String>()
        try {
            for ((node, image) in images) {
                // Each file is named after its node, the first free name of the folder.
                val base = safeFileName(node.displayName, image.file.substringBeforeLast('.'))
                val name = freeFileName(folder, base, image.file.substringAfterLast('.', "png"), used)
                Files.copy(session.store.image(image.file), folder.resolve(name))
            }
            ui.toast = "✓ ${s.imagesExported(images.size)}"
        } catch (e: Exception) {
            ui.toast = e.message
        }
    }

    override fun deleteAll(nodes: List<NodeId>) {
        if (nodes.isEmpty()) return
        ui.confirm = Confirmation(s.deleteNodes(nodes.size), s.confirmDeleteNodes(nodes.size), s.delete) {
            val before = project
            val parents = nodes.mapNotNull { before[it]?.parent }
            session.update { it.deleteNodes(nodes) }
            val after = session.project.value
            ui.select(parents.firstOrNull { after[it] != null } ?: after.roots.firstOrNull()?.id)
        }
    }
}

internal class WindowImageActions(private val ui: ProjectUi) : ImageActions {
    private val session get() = ui.session
    private val s: Strings get() = ui.strings

    override fun tool(tool: Tool, node: Node, image: Image) {
        // The image becomes the selection, so that what follows (the composer, the panel) is about it.
        if (ui.node != node.id) ui.select(node.id)
        if (node.isRoot) {
            ui.selectRootImage(image.id)
        } else {
            session.project.value.position(node.id, image.id)?.let { ui.selectFrame(node.frames[it.frameIndex].id, it.versionIndex) }
        }
        // The composer sets it up: a variation is its own, the others are set up in it (and a mask on the stage). The mask's keys are its tools':
        // its prompt does not take the focus.
        ui.action = if (tool == Tool.Variation) null else ImageAction(tool, ImageRef(node.id, image.id))
        ui.upscaleTarget = null
        if (tool != Tool.MaskEdit) ui.focusPrompt++
    }

    override fun deleteVersion(node: Node, frameIndex: Int, versionIndex: Int) {
        val frame = node.frames[frameIndex]
        // A layer or an object is named, as in its list.
        val what = if (frame.hasParts) versionName(frame, versionIndex, s) else app.kaid.ui.letter(versionIndex).toString()
        ui.confirm = Confirmation(deleteVersionLabel(frame, s), s.confirmDelete("${frame.title} · $what"), s.delete) {
            session.update { it.deleteVersion(node.id, frameIndex, versionIndex) }
            ui.partDeleted(frame.id, versionIndex)
            ui.selectFrame(frame.id)
        }
    }

    override fun deleteFrom(node: Node, frameIndex: Int) {
        ui.confirm = Confirmation(s.deleteImageAndAfter, s.confirmDelete(node.frames[frameIndex].title), s.delete) {
            val parent = node.parent
            session.update { it.deleteFrom(node.id, frameIndex) }
            val project = session.project.value
            if (project[node.id] == null) ui.select(parent ?: project.roots.firstOrNull()?.id) else ui.select(node.id)
        }
    }

    override fun deleteRootImage(node: Node, image: Image) {
        ui.confirm = Confirmation(s.deleteRootImage, s.confirmDelete(node.displayName), s.delete) {
            session.update { it.deleteRootImage(node.id, image.id) }
            ui.selectRootImage(null)
        }
    }

    override fun retain(node: Node, frameIndex: Int, versionIndex: Int) = session.update { it.retain(node.id, frameIndex, versionIndex) }

    override fun export(image: Image) {
        val target = chooseSaveFile(s.exportImage, image.file) ?: return
        try {
            Files.copy(session.store.image(image.file), target, StandardCopyOption.REPLACE_EXISTING)
        } catch (e: Exception) {
            ui.toast = e.message
        }
    }

    override fun copyPrompt(prompt: String) {
        copyToClipboard(prompt)
        ui.toast = "✓ ${s.copyPrompt}"
    }
}

/** The notices of the calls that failed, the design's cards: red for what stops every call, amber for one that can be made again. */
@Composable
private fun Notices(notices: List<Notice>, ui: ProjectUi, onOpenSettings: () -> Unit, modifier: Modifier) {
    val colors = Kaid.colors
    val s = strings
    Column(modifier.widthIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (notice in notices) {
            // A failure that the user cannot act on is said, then forgotten: the others of its batch are kept ("Garder les autres").
            if (notice !is Notice.InvalidKey && notice !is Notice.CreditExhausted) {
                LaunchedEffect(notice.id) {
                    delay(12_000)
                    ui.session.dismiss(notice)
                }
            }
            val error = notice is Notice.InvalidKey || notice is Notice.Offline || notice is Notice.CreditExhausted || notice is Notice.Other
            val tint = if (error) colors.error else colors.warning
            val background = if (error) colors.errorBackground else colors.warningBackground
            val (title, text) = when (notice) {
                is Notice.InvalidKey -> s.errorInvalidKey to s.errorInvalidKeyText
                is Notice.RateLimited -> s.errorRateLimit to s.errorRateLimitText
                is Notice.NoImage -> s.errorNoImage to s.errorNoImageText(notice.reason)
                is Notice.Offline -> s.errorOffline to s.errorOfflineText
                is Notice.CreditExhausted -> s.errorCredit to s.errorCreditText
                is Notice.Other -> s.errorOther to notice.message
            }
            Column(
                Modifier.fillMaxWidth().background(background, RoundedCornerShape(6.dp)).border(1.dp, tint, RoundedCornerShape(6.dp)).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(title, color = tint, fontWeight = FontWeight.SemiBold)
                Text(text, color = colors.text, fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    when (notice) {
                        is Notice.InvalidKey -> KaidButton(s.openSettings, onClick = { onOpenSettings(); ui.session.dismiss(notice) }, color = tint)
                        is Notice.RateLimited -> notice.retry?.let { retry ->
                            RetryButton(notice.retryAfterSeconds, tint) { ui.session.dismiss(notice); retry() }
                        }
                        is Notice.NoImage -> KaidButton(s.editPrompt, onClick = {
                            ui.prompt = notice.prompt
                            ui.focusPrompt++
                            ui.session.dismiss(notice)
                        }, color = tint)
                        is Notice.Offline -> notice.retry?.let { retry -> KaidButton(s.retry, onClick = { ui.session.dismiss(notice); retry() }, color = tint) }
                        is Notice.CreditExhausted -> KaidButton("Google AI Studio", onClick = { browse("https://aistudio.google.com/") }, color = tint)
                        is Notice.Other -> Unit
                    }
                    KaidButton(s.dismiss, onClick = { ui.session.dismiss(notice) })
                }
            }
        }
    }
}

/** "Réessayer dans 30 s", counting down, and enabled once the time is over. */
@Composable
private fun RetryButton(seconds: Long, tint: Color, onRetry: () -> Unit) {
    val s = strings
    var left by remember { mutableStateOf(seconds) }
    LaunchedEffect(Unit) {
        while (left > 0) {
            delay(1000)
            left--
        }
    }
    KaidButton(if (left > 0) s.retryIn(left) else s.retry, onClick = onRetry, color = tint, enabled = left == 0L)
}

/** A question in the window, over a veil: its action button, red, and Annuler. */
@Composable
internal fun ConfirmDialog(confirmation: Confirmation, onDismiss: () -> Unit) {
    val colors = Kaid.colors
    val s = strings
    val focus = remember { FocusRequester() }
    Box(
        Modifier.fillMaxSize().background(Color(0x80000000)).clickable(remember { MutableInteractionSource() }, null, onClick = onDismiss),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.widthIn(max = 420.dp).background(colors.panel, RoundedCornerShape(8.dp)).border(1.dp, colors.line, RoundedCornerShape(8.dp))
                .clickable(remember { MutableInteractionSource() }, null) {}.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(confirmation.title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = colors.text)
            Text(confirmation.text, color = colors.text)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                KaidButton(s.cancel, onClick = onDismiss, modifier = Modifier.focusRequester(focus))
                KaidButton(confirmation.action, onClick = { onDismiss(); confirmation.onConfirm() }, danger = true)
            }
        }
    }
}

/** A question of a name in the window (a new project, a project renamed): its field, and its button. */
@Composable
internal fun NameDialog(title: String, initial: String, action: String, error: String?, onDone: (String?) -> Unit) {
    val colors = Kaid.colors
    val s = strings
    var name by remember { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Box(
        Modifier.fillMaxSize().background(Color(0x80000000)).clickable(remember { MutableInteractionSource() }, null) { onDone(null) },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.width(400.dp).background(colors.panel, RoundedCornerShape(8.dp)).border(1.dp, colors.line, RoundedCornerShape(8.dp))
                .clickable(remember { MutableInteractionSource() }, null) {}.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = colors.text)
            Text(s.projectName, color = colors.muted, fontSize = 12.sp)
            TextInput(name, { name = it }, Modifier.fillMaxWidth().focusRequester(focus), onSubmit = { onDone(name.trim().takeIf { it.isNotEmpty() }) })
            error?.let { Text(it, color = colors.error, fontSize = 12.sp) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                KaidButton(s.cancel, onClick = { onDone(null) })
                KaidButton(action, onClick = { onDone(name.trim().takeIf { it.isNotEmpty() }) }, primary = true, enabled = name.isNotBlank(), shortcut = "↩")
            }
        }
    }
}
