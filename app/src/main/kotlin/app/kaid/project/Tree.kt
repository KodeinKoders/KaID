package app.kaid.project

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kaid.core.ImageModels
import app.kaid.core.Node
import app.kaid.core.NodeId
import app.kaid.core.cost
import app.kaid.core.Project
import app.kaid.core.ProjectStore
import app.kaid.core.counts
import app.kaid.ui.isShortcutPressed
import app.kaid.ui.HoverRow
import app.kaid.ui.Icon
import app.kaid.ui.IconButton
import app.kaid.ui.Icons
import app.kaid.ui.Kaid
import app.kaid.ui.KaidMenu
import app.kaid.ui.MenuEntry
import app.kaid.ui.ProjectImage
import app.kaid.ui.TextInput
import app.kaid.ui.strings
import org.jetbrains.jewel.ui.component.Text
import org.jetbrains.jewel.ui.component.VerticallyScrollableContainer

/** A row of the tree: a node, at its depth. */
internal data class TreeRow(val node: Node, val depth: Int, val hasChildren: Boolean)

/**
 * The rows of the tree, depth first: the tops of the trees in their order (the roots, and the strips that start from a file), each followed by its
 * children when it is [expanded].
 */
internal fun treeRows(project: Project, expanded: Set<NodeId>): List<TreeRow> {
    val rows = ArrayList<TreeRow>()
    fun add(node: Node, depth: Int) {
        val children = project.children(node.id)
        rows += TreeRow(node, depth, children.isNotEmpty())
        if (node.id in expanded) children.forEach { add(it, depth + 1) }
    }
    project.tops.forEach { add(it, 0) }
    return rows
}

/** The number, from 1, of the image of [node]'s parent that it starts from: its frame in a strip, its place among a root's images. */
internal fun originNumber(project: Project, node: Node): Int? {
    val parent = node.parent?.let { project[it] } ?: return null
    val origin = node.origin ?: return null
    if (parent.isRoot) return parent.rootImages.indexOfFirst { it.id == origin }.takeIf { it >= 0 }?.plus(1)
    return parent.frames.indexOfFirst { frame -> frame.versions.any { it.id == origin } }.takeIf { it >= 0 }?.plus(1)
}

/**
 * The left panel: the project's name, the buttons of a new discussion and of a new strip from an image file ([ProjectUi.importImages]), the tree
 * of the nodes, and the counts at the bottom. A right click on a
 * row opens the node's menu ([nodeMenu]); F2 renames the selected node, ⌫ deletes it. ⌘-click and ⇧-click choose several nodes
 * ([ProjectUi.marked]), whose menu ([nodesMenu]) exports or deletes them all.
 */
@Composable
internal fun TreePanel(
    project: Project,
    projectName: String,
    ui: ProjectUi,
    store: ProjectStore,
    actions: NodeActions,
    modifier: Modifier = Modifier,
) {
    val colors = Kaid.colors
    val s = strings
    Column(modifier.fillMaxHeight().background(colors.panel)) {
        Row(Modifier.fillMaxWidth().height(40.dp).padding(start = 15.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(projectName, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            val scope = rememberCoroutineScope()
            IconButton(Icons.Picture, s.stripFromImage, onClick = { importImages(ui, scope) })
            IconButton(Icons.Plus, s.newDiscussion, onClick = { ui.startNewDiscussion() })
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.separator))
        val rows = treeRows(project, ui.expanded)
        val scroll = rememberScrollState()
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (rows.isEmpty()) {
                Column(Modifier.padding(16.dp)) {
                    Text(s.noDiscussion, color = colors.text, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(4.dp))
                    Text(s.noDiscussionTreeHint, color = colors.muted, fontSize = 12.sp)
                }
            }
            VerticallyScrollableContainer(scrollState = scroll, modifier = Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                    val order = rows.map { it.node.id }
                    for (row in rows) {
                        TreeRowView(project, row, order, ui, store, actions)
                    }
                }
            }
        }
        val counts = project.counts()
        // What the whole project cost, once a call said it.
        val cost = project.cost()
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.separator))
        Text(
            listOfNotNull(
                s.discussions(counts.discussions), s.strips(counts.strips), s.images(counts.images),
                cost.takeIf { it.calls > 0 }?.let { s.money(it.dollars) },
            ).joinToString(" · "),
            color = colors.muted,
            fontSize = 11.sp,
            modifier = Modifier.padding(horizontal = 15.dp, vertical = 10.dp),
        )
    }
}

@Composable
private fun TreeRowView(project: Project, row: TreeRow, order: List<NodeId>, ui: ProjectUi, store: ProjectStore, actions: NodeActions) {
    val colors = Kaid.colors
    val s = strings
    val node = row.node
    val marked = ui.markedIn(project)
    // The strip shown from an image of a root is the one marked, rather than the root; when several are chosen, they are.
    val selected = if (marked.size > 1) node.id in marked else ui.shownNode(project) == node.id
    var menuAt by remember { mutableStateOf<IntOffset?>(null) }
    var menuOfMarked by remember { mutableStateOf(false) }
    // A press with ⌘ or ⇧ chooses the node with the others: the click that follows it does not select it alone.
    var markedByPress by remember { mutableStateOf(false) }
    val model = ImageModels.of(node.model)
    Box {
        HoverRow(
            selected = selected,
            onClick = {
                if (markedByPress) markedByPress = false else ui.select(node.id, project)
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 7.dp, vertical = 0.dp)
                .height(40.dp)
                .onPointerEvent(PointerEventType.Press) { event ->
                    val keys = event.keyboardModifiers
                    if (event.button == PointerButton.Secondary) {
                        menuOfMarked = marked.size > 1 && node.id in marked
                        if (!menuOfMarked) ui.select(node.id, project)
                        val position = event.changes.first().position
                        menuAt = IntOffset(position.x.toInt(), position.y.toInt())
                    } else if (keys.isShortcutPressed || keys.isShiftPressed) {
                        markedByPress = true
                        ui.mark(node.id, order, range = keys.isShiftPressed && !keys.isShortcutPressed, project)
                    }
                },
        ) {
            Spacer(Modifier.width((row.depth * 16).dp))
            Box(Modifier.width(20.dp), contentAlignment = Alignment.Center) {
                if (row.hasChildren) {
                    val open = node.id in ui.expanded
                    Box(
                        Modifier.size(18.dp).clickable { ui.expanded = if (open) ui.expanded - node.id else ui.expanded + node.id },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Chevron, colors.muted, 12.dp, Modifier.rotate(if (open) 90f else 0f))
                    }
                }
            }
            Spacer(Modifier.width(6.dp))
            val thumb = node.thumbnail
            // A node of several images, or of an image in versions, is a stack: two cards behind its picture.
            val stacked = node.turns.sumOf { it.images.size } > 1 || node.frames.size > 1 || node.frames.any { it.versions.size > 1 }
            Box(Modifier.size(48.dp, 29.dp)) {
                if (stacked) {
                    Box(Modifier.offset(4.dp, 0.dp).size(44.dp, 25.dp).background(colors.control, RoundedCornerShape(2.dp)).border(1.dp, colors.line, RoundedCornerShape(2.dp)))
                    Box(Modifier.offset(2.dp, 2.dp).size(44.dp, 25.dp).background(colors.chip, RoundedCornerShape(2.dp)).border(1.dp, colors.line, RoundedCornerShape(2.dp)))
                }
                Box(Modifier.offset(0.dp, if (stacked) 4.dp else 2.dp).size(44.dp, 25.dp).background(colors.chip, RoundedCornerShape(2.dp))) {
                    if (thumb != null) ProjectImage(store.image(thumb.file), Modifier.fillMaxSize(), maxSize = 96, contentScale = ContentScale.Crop)
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                if (ui.renaming == node.id) {
                    RenameField(node.displayName, onDone = { name ->
                        ui.renaming = null
                        if (name != null) actions.rename(node.id, name)
                    })
                } else {
                    // What the node and all that comes from it cost, on the right of its name, which gives way to it.
                    val cost = project.cost(node.id)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            node.displayName.ifEmpty { "…" },
                            color = colors.text,
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (cost.calls > 0) {
                            Spacer(Modifier.width(6.dp))
                            org.jetbrains.jewel.ui.component.Tooltip(tooltip = { Text(s.costTooltip) }) {
                                Text(s.money(cost.dollars), color = colors.muted, fontSize = 11.sp, maxLines = 1, modifier = Modifier.padding(end = 4.dp))
                            }
                        }
                    }
                }
                val sub = if (node.isRoot) {
                    listOf(s.prompts(node.turns.size), s.images(node.rootImages.size), ImageModels.known(node.model).short)
                } else {
                    // A strip that starts from a file says the model of its first image that a model made, none before.
                    val model = if (node.frames.firstOrNull()?.operation == app.kaid.core.Operation.Import) node.frames.getOrNull(1)?.params?.model else node.model
                    listOfNotNull(
                        if (node.frames.size == 1) s.operation(node.frames.first().operation) else s.images(node.frames.size),
                        model?.let { ImageModels.known(it).short },
                        originNumber(project, node)?.let { s.fromImage(it) },
                    )
                }
                Text(sub.joinToString(" · "), color = colors.muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        menuAt?.let { offset ->
            val entries = if (menuOfMarked) nodesMenu(project, ui.markedIn(project), actions, s) else nodeMenu(project, node, actions, s)
            KaidMenu(entries, onDismiss = { menuAt = null }, offset = offset)
        }
    }
}

/** The field that renames a node in its row: ↩ keeps the name, Escape or a click elsewhere forgets it. */
@Composable
private fun RenameField(initial: String, onDone: (String?) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    TextInput(
        text,
        { text = it },
        modifier = Modifier
            .fillMaxWidth()
            .focusRequester(focus)
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && event.key == Key.Escape) {
                    onDone(null)
                    true
                } else {
                    false
                }
            },
        onSubmit = { onDone(text.trim().takeIf { it.isNotEmpty() }) },
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp, vertical = 1.dp),
    )
}

/** What the menus of a node do: they act on the window and its project. */
internal interface NodeActions {
    fun variation(node: NodeId)
    fun maskEdit(node: NodeId)
    fun layers(node: NodeId)
    fun segment(node: NodeId)
    fun upscale(node: NodeId)
    fun duplicate(node: NodeId)
    fun startRename(node: NodeId)
    fun rename(node: NodeId, name: String)
    fun export(node: NodeId)
    fun copyPrompt(node: NodeId)
    fun delete(node: NodeId)

    /** Exports the image of each node of [nodes] (its last one) into a folder that the user chooses. */
    fun exportAll(nodes: List<NodeId>)

    /** Deletes [nodes] and what starts from them, once the user confirmed. */
    fun deleteAll(nodes: List<NodeId>)
}

/** The menu of several nodes chosen together in the tree: what applies to them all, export and delete. */
internal fun nodesMenu(project: Project, nodes: List<NodeId>, actions: NodeActions, s: app.kaid.ui.Strings): List<MenuEntry> {
    val withImage = nodes.count { project[it]?.thumbnail != null }
    return app.kaid.ui.menu {
        action(if (withImage > 1) s.exportImages(withImage) else s.exportImage, "⌘E", enabled = withImage > 0) { actions.exportAll(nodes) }
        divider()
        action(s.deleteNodes(nodes.size), "⌫", danger = true) { actions.deleteAll(nodes) }
    }
}

/**
 * The menu of a node of the tree (the design's "Menu contextuel"): the tools on its image (its last one), which the model may not offer, then what
 * changes the node itself. It acts on the whole strip.
 */
internal fun nodeMenu(project: Project, node: Node, actions: NodeActions, s: app.kaid.ui.Strings): List<MenuEntry> {
    val model = ImageModels.of(node.model)
    val required = s.modelRequired(ImageModels.nanoBanana3.label)
    val hasImage = node.thumbnail != null
    return app.kaid.ui.menu {
        action(s.createVariation, "↩", enabled = hasImage) { actions.variation(node.id) }
        action(s.editWithMask, "M", enabled = hasImage) { actions.maskEdit(node.id) }
        for ((label, tool, run) in listOf(
            Triple(s.decomposeLayers, app.kaid.core.Tool.Layers) { actions.layers(node.id) },
            Triple(s.segmentObjects, app.kaid.core.Tool.Segmentation) { actions.segment(node.id) },
            Triple(s.upscale, app.kaid.core.Tool.Upscaling) { actions.upscale(node.id) },
        )) {
            val offered = model.offers(tool)
            action(label, enabled = offered && hasImage, hint = if (offered) null else required, onClick = run)
        }
        divider()
        if (!node.isRoot) action(s.duplicateBranch) { actions.duplicate(node.id) }
        action(s.renameNode, "F2") { actions.startRename(node.id) }
        action(s.exportImage, "⌘E", enabled = hasImage) { actions.export(node.id) }
        action(s.copyPrompt) { actions.copyPrompt(node.id) }
        divider()
        action(if (node.isRoot) s.deleteDiscussion else s.deleteNode, "⌫", danger = true) { actions.delete(node.id) }
    }
}

/** Asks for image files in the system's dialog and starts a strip from each ([ProjectUi.importImages]). */
internal fun importImages(ui: ProjectUi, scope: CoroutineScope) {
    val chosen = chooseFiles(ui.strings.chooseImages)
    if (chosen.isNotEmpty()) scope.launch { ui.importImages(chosen) }
}
