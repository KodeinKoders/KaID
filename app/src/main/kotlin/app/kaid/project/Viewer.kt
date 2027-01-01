package app.kaid.project

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kaid.core.Frame
import app.kaid.core.Image
import app.kaid.core.ImageModels
import app.kaid.core.Node
import app.kaid.core.NodeId
import app.kaid.core.Operation
import app.kaid.core.Project
import app.kaid.core.ProjectStore
import app.kaid.core.RunningCall
import app.kaid.core.Tool
import app.kaid.core.Turn
import app.kaid.core.canDeleteVersion
import app.kaid.core.hasContinuation
import app.kaid.core.position
import app.kaid.ui.Icon
import app.kaid.ui.IconButton
import app.kaid.ui.Icons
import app.kaid.ui.Kaid
import app.kaid.ui.KaidButton
import app.kaid.ui.KaidColors
import app.kaid.ui.KaidMenu
import app.kaid.ui.NumberBadge
import app.kaid.ui.ProjectImage
import app.kaid.ui.Spinner
import app.kaid.ui.Toggle
import app.kaid.ui.letter
import app.kaid.ui.menu
import app.kaid.ui.strings
import kotlinx.coroutines.launch
import org.jetbrains.jewel.ui.component.Slider
import org.jetbrains.jewel.ui.component.Text
import org.jetbrains.jewel.ui.component.Tooltip
import org.jetbrains.jewel.ui.component.VerticallyScrollableContainer

/** What the viewer's buttons and menus do with an image: they act on the window and its project. */
internal interface ImageActions {
    fun tool(tool: Tool, node: Node, image: Image)
    fun deleteVersion(node: Node, frameIndex: Int, versionIndex: Int)
    fun deleteFrom(node: Node, frameIndex: Int)
    fun deleteRootImage(node: Node, image: Image)
    fun retain(node: Node, frameIndex: Int, versionIndex: Int)
    fun export(image: Image)
    fun copyPrompt(prompt: String)
}

/** The aspect ratio of [image], width over height. */
private fun ratioOf(image: Image?, fallback: String = "16:9"): Float {
    if (image != null && image.width > 0 && image.height > 0) return image.width.toFloat() / image.height
    val (w, h) = fallback.split(':').map { it.toFloatOrNull() ?: 1f }
    return w / h
}

/**
 * The centre of the window: the bar of the tools on the selected image, then a root's conversation, or a strip's image with its film and its
 * versions; the composer is under it ([Composer]).
 */
@Composable
internal fun Viewer(
    project: Project,
    selection: Resolved?,
    ui: ProjectUi,
    store: ProjectStore,
    calls: List<RunningCall>,
    actions: ImageActions,
    modifier: Modifier = Modifier,
) {
    val colors = Kaid.colors
    Column(modifier.fillMaxHeight()) {
        if (selection == null) {
            Box(Modifier.weight(1f).fillMaxWidth().background(colors.stage), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    val empty = project.tops.isEmpty() && !ui.drafting
                    Text(if (empty) strings.noDiscussion else strings.newDiscussion, color = colors.text, fontWeight = FontWeight.Medium, fontSize = 15.sp)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (empty) strings.noDiscussionHint else strings.newDiscussionHint,
                        color = colors.muted,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.widthIn(max = 620.dp).padding(horizontal = 24.dp),
                    )
                    // Or a strip that starts from an image of the user's, rather than from a prompt.
                    Spacer(Modifier.height(16.dp))
                    val scope = androidx.compose.runtime.rememberCoroutineScope()
                    app.kaid.ui.KaidButton(strings.stripFromImageButton, onClick = { importImages(ui, scope) })
                }
            }
            return@Column
        }
        ActionBar(project, selection, ui, actions)
        // A mask edit draws its mask on the stage, in place of the image and its line.
        val maskAction = ui.actionOn(selection)?.takeIf { it.tool == Tool.MaskEdit }
        if (maskAction != null) {
            val editor = ui.mask
            if (editor == null) {
                Box(Modifier.weight(1f).fillMaxWidth().background(colors.stage), contentAlignment = Alignment.Center) { app.kaid.ui.Spinner(28.dp) }
            } else {
                val scope = androidx.compose.runtime.rememberCoroutineScope()
                val params = ui.toolParams(maskAction, selection.image).params
                app.kaid.mask.MaskStage(
                    editor, params, ui.segmentationThinking, { ui.segmentationThinking = it },
                    onFindObject = { x, y -> app.kaid.mask.findObject(editor, ui, maskAction.ref, params, x, y, scope) },
                    modifier = Modifier.weight(1f),
                )
            }
            return@Column
        }
        // An outpainting shows its new frame on the stage, in place of the image and its line.
        val outpaintAction = ui.actionOn(selection)?.takeIf { it.tool == Tool.Outpaint }
        val outpaintSource = selection.image
        if (outpaintAction != null && outpaintSource != null) {
            OutpaintStage(outpaintSource, ui.outpaint.plan(outpaintSource.width, outpaintSource.height), store, Modifier.weight(1f))
            return@Column
        }
        val rootImage = selection.image.takeIf { selection.node.isRoot }
        val shownFrom = if (selection.node.isRoot) null else ui.stripShownFrom(project)
        when {
            rootImage != null -> {
                // An image of a root, first of the strip that starts from it, or of one to come.
                val strip = ui.stripOfRootImage(project)
                OriginStage(
                    rootImage, strings.discussionImage(selection.node.rootImages.indexOfFirst { it.id == rootImage.id } + 1),
                    selection.turnOf(rootImage)?.prompt, ui, store, Modifier.weight(1f),
                )
                FilmSection(project, selection, strip, ui, store, actions)
            }
            shownFrom != null && selection.image != null -> {
                // A frame of a strip, first of the strip that starts from it, where the user stays.
                val title = selection.frame?.title ?: selection.node.displayName
                OriginStage(selection.image, "${selection.node.displayName} · $title", selection.frame?.prompt, ui, store, Modifier.weight(1f))
                FilmSection(project, selection, shownFrom, ui, store, actions)
            }
            selection.node.isRoot -> RootConversation(project, selection, ui, store, calls, Modifier.weight(1f))
            else -> {
                StripStage(project, selection, ui, store, calls, Modifier.weight(1f))
                FilmSection(project, selection, selection.node, ui, store, actions)
            }
        }
    }
}

/** The tools on the selected image, the design's buttons with icons, greyed when the node's model does not offer them. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ActionBar(project: Project, selection: Resolved, ui: ProjectUi, actions: ImageActions, toggles: Boolean = true) {
    val colors = Kaid.colors
    val s = strings
    val node = selection.node
    val image = selection.image ?: if (node.isRoot) null else selection.frame?.shown
    val model = ImageModels.of(ui.params.model)
    FlowRow(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(if (node.isRoot) s.actionsFromRootImage else s.actionsOnImage, color = colors.muted, fontSize = 12.sp, modifier = Modifier.padding(end = 4.dp))
        // The window's keys (handleProjectKey) of the tools that have one.
        val keys = mapOf(Tool.Variation to "↩", Tool.MaskEdit to "M")
        // The action that the composer sets up, a variation unless another is: a second click on it goes back to a variation.
        val active = ui.actionOn(selection)?.tool ?: Tool.Variation
        val tools = listOf(
            Triple(Tool.Variation, s.variation, Icons.Variation),
            Triple(Tool.MaskEdit, s.maskEdit, Icons.Edit),
            Triple(Tool.Layers, s.layers, Icons.Layers),
            Triple(Tool.Segmentation, s.segment, Icons.Segment),
            Triple(Tool.Upscaling, s.upscale, Icons.Upscale),
            Triple(Tool.Outpaint, s.outpaint, Icons.Outpaint),
        )
        for ((tool, label, icon) in tools) {
            val offered = model.offers(tool)
            val button = @Composable {
                KaidButton(
                    label,
                    onClick = {
                        if (toggles && tool == active && tool != Tool.Variation) ui.action = null else if (image != null) actions.tool(tool, node, image)
                    },
                    icon = icon, enabled = image != null && offered, height = 30.dp,
                    shortcut = keys[tool]?.takeIf { offered }, selected = image != null && tool == active,
                )
            }
            // What the model does not offer is greyed, and says which model does.
            if (offered) button() else Tooltip(tooltip = { Text(s.requires(label, model.label)) }) { button() }
        }
        // The image as a file, whatever the model: ⌘E, as in the menus.
        KaidButton(s.export, onClick = { if (image != null) actions.export(image) }, icon = Icons.Export, enabled = image != null, height = 30.dp, shortcut = "⌘E")
        Spacer(Modifier.weight(1f))
        val shown = image ?: node.rootImages.lastOrNull()
        val params = shown?.params ?: selection.frame?.params ?: shown?.let { selection.turnOf(it) }?.params ?: ui.params
        // An image that the user brought was made by no model: its size in pixels, rather than the panel's size and model that it took.
        val imported = selection.frame?.operation == app.kaid.core.Operation.Import && shown != null
        Text(
            if (imported) "${params.aspectRatio} · ${shown.width} × ${shown.height}" else {
                listOfNotNull(params.aspectRatio, params.imageSize, ImageModels.known(params.model).label).joinToString(" · ")
            },
            color = colors.muted,
            fontSize = 12.sp,
        )
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(colors.separator))
}

/** The image of the selected frame and version, big, on the stage; the live generation when it is not there yet. */
@Composable
private fun StripStage(project: Project, selection: Resolved, ui: ProjectUi, store: ProjectStore, calls: List<RunningCall>, modifier: Modifier) {
    val colors = Kaid.colors
    val s = strings
    val frame = selection.frame
    val image = selection.image
    if (frame != null && image == null) {
        Box(modifier.fillMaxWidth().background(colors.stage).padding(horizontal = 24.dp, vertical = 20.dp), contentAlignment = Alignment.Center) {
            GenerationPanel(calls.filter { it.step == frame.id }, ui, Modifier.widthIn(max = 780.dp).fillMaxWidth())
        }
        return
    }
    if (frame != null && frame.hasParts && ui.version == null) {
        PartsStage(project, selection, frame, ui, store, modifier)
        return
    }
    Stage(frame?.prompt, ui, modifier) {
        if (frame == null || image == null) return@Stage
        val ratio = ratioOf(image)
        // A cutout of a segmentation is shown on a checkerboard, or over the image it was cut from ("Show the segmentation").
        val segmentation = frame.operation == Operation.Segmentation
        val source = if (segmentation) sourceOf(project, selection) else null
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val upscaled = if (frame.operation == Operation.Upscaling) sourceOf(project, selection) else null
            if (upscaled != null) {
                // An upscale is compared with the image it enlarged, by a slider under them.
                var split by remember(frame.id) { mutableFloatStateOf(0.5f) }
                val compared = minOf(maxWidth, (maxHeight - 40.dp) * ratio, 1200.dp)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    // A click shows the enlarged image alone, big, as any image of the stage.
                    Box(
                        Modifier.width(compared).border(1.dp, colors.line, RoundedCornerShape(4.dp)).clickable { ui.zoomed = image }
                            .semantics { contentDescription = frame.title },
                    ) {
                        BeforeAfter(store, upscaled, image, split)
                    }
                    Row(Modifier.width(compared).padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(s.compare, color = colors.text, fontSize = 13.sp)
                        Spacer(Modifier.width(10.dp))
                        Slider(split, { split = it }, Modifier.weight(1f))
                        Spacer(Modifier.width(10.dp))
                        Text("${upscaled.width} × ${upscaled.height} → ${image.width} × ${image.height}", color = colors.muted, fontSize = 12.sp)
                    }
                }
                return@BoxWithConstraints
            }
            val width = minOf(maxWidth, maxHeight * ratio, 1200.dp)
            if (segmentation && ui.showSegmentation && source != null) {
                ProjectImage(store.image(source.file), Modifier.width(width).aspectRatio(ratio).alpha(0.35f), maxSize = 2048)
            }
            // No menu (the user's choice): Export is in the bar of the actions, a click on the prompt copies it, the rest is in the menus of the
            // frame in the line and of its versions.
            ProjectImage(
                store.image(image.file),
                Modifier.width(width).aspectRatio(ratio).border(1.dp, colors.line, RoundedCornerShape(4.dp)).clickable { ui.zoomed = image },
                maxSize = 2048,
                description = frame.title,
                checkerboard = segmentation && !ui.showSegmentation,
            ) {
                val position = buildString {
                    append(s.imageOf(selection.frameIndex + 1, selection.node.frames.size))
                    if (frame.versions.size > 1 || frame.hasParts) append(" · ").append(versionName(frame, selection.versionIndex, s))
                }
                Box(Modifier.align(Alignment.TopStart).padding(10.dp).background(Color(0xB30F1014), RoundedCornerShape(10.dp)).padding(horizontal = 8.dp, vertical = 2.dp)) {
                    Text(position, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
                if (segmentation && source != null) {
                    Row(
                        Modifier.align(Alignment.TopEnd).padding(8.dp).background(Color(0xB30F1014), RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(s.showSegmentation, color = Color.White, fontSize = 11.sp)
                        Spacer(Modifier.width(8.dp))
                        Toggle(ui.showSegmentation, { ui.showSegmentation = it })
                    }
                }
            }
        }
    }
}

/**
 * A frame of layers or objects as a whole, on the stage: all of them stacked in their order (the background under), on the squares of what is
 * transparent, or over the image they were cut from ("Show the segmentation"); on the right, the list of them from the top down, each shown or
 * hidden by its eye ([ProjectUi.hiddenParts]).
 */
@Composable
private fun PartsStage(project: Project, selection: Resolved, frame: Frame, ui: ProjectUi, store: ProjectStore, modifier: Modifier) {
    val colors = Kaid.colors
    val s = strings
    val hidden = ui.hiddenParts[frame.id].orEmpty()
    val segmentation = frame.operation == Operation.Segmentation
    Row(modifier.fillMaxWidth().background(colors.stage)) {
        Stage(frame.prompt, ui, Modifier.weight(1f)) {
            val first = frame.versions.first()
            val ratio = ratioOf(first)
            val source = if (segmentation) sourceOf(project, selection) else null
            BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val width = minOf(maxWidth, maxHeight * ratio, 1200.dp)
                Box(
                    Modifier.width(width).aspectRatio(ratio).border(1.dp, colors.line, RoundedCornerShape(4.dp))
                        .semantics { contentDescription = frame.title },
                ) {
                    if (segmentation && ui.showSegmentation && source != null) {
                        ProjectImage(store.image(source.file), Modifier.fillMaxSize().alpha(0.35f), maxSize = 2048)
                    } else {
                        app.kaid.ui.Checkerboard(Modifier.fillMaxSize())
                    }
                    frame.versions.forEachIndexed { v, image ->
                        if (v !in hidden) ProjectImage(store.image(image.file), Modifier.fillMaxSize(), maxSize = 2048, checkerboard = false)
                    }
                    Box(Modifier.align(Alignment.TopStart).padding(10.dp).background(Color(0xB30F1014), RoundedCornerShape(10.dp)).padding(horizontal = 8.dp, vertical = 2.dp)) {
                        Text(s.imageOf(selection.frameIndex + 1, selection.node.frames.size), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                    if (segmentation && source != null) {
                        Row(
                            Modifier.align(Alignment.TopEnd).padding(8.dp).background(Color(0xB30F1014), RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(s.showSegmentation, color = Color.White, fontSize = 11.sp)
                            Spacer(Modifier.width(8.dp))
                            Toggle(ui.showSegmentation, { ui.showSegmentation = it })
                        }
                    }
                }
            }
        }
        Box(Modifier.width(1.dp).fillMaxHeight().background(colors.separator))
        VerticallyScrollableContainer(scrollState = rememberScrollState(), modifier = Modifier.width(280.dp).fillMaxHeight().background(colors.panel)) {
            Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    if (segmentation) s.objectsOf(selection.frameIndex + 1) else s.layersOf(selection.frameIndex + 1),
                    fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.text, modifier = Modifier.padding(start = 2.dp, bottom = 2.dp),
                )
                // The top layer first, as an editor lists them.
                for (v in frame.versions.indices.reversed()) {
                    val image = frame.versions[v]
                    val shown = v !in hidden
                    val name = versionName(frame, v, s)
                    var menuAt by remember { mutableStateOf<IntOffset?>(null) }
                    Row(
                        Modifier.fillMaxWidth().background(colors.background, RoundedCornerShape(6.dp)).border(1.dp, colors.line, RoundedCornerShape(6.dp))
                            .onSecondaryPress { menuAt = it }.padding(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        // The layer's own menu: exported, shown alone as a version, or deleted.
                        val actions = LocalImageActions.current
                        menuAt?.let { offset ->
                            KaidMenu(
                                menu {
                                    action(s.exportImage) { actions?.export(image) }
                                    action(if (segmentation) s.showObject else s.showLayer) { ui.selectFrame(frame.id, v) }
                                    if (actions != null) {
                                        divider()
                                        action(
                                            deleteVersionLabel(frame, s), danger = true,
                                            enabled = project.canDeleteVersion(selection.node.id, selection.frameIndex, v),
                                        ) { actions.deleteVersion(selection.node, selection.frameIndex, v) }
                                    }
                                },
                                onDismiss = { menuAt = null },
                                offset = offset,
                            )
                        }
                        IconButton(if (shown) Icons.Eye else Icons.EyeOff, "${s.showHide} · $name", onClick = { ui.togglePart(frame.id, v) })
                        Spacer(Modifier.width(6.dp))
                        ProjectImage(store.image(image.file), Modifier.size(56.dp, 32.dp).alpha(if (shown) 1f else 0.4f), maxSize = 120)
                        Spacer(Modifier.width(8.dp))
                        Text(name, color = if (shown) colors.text else colors.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                // The exports of those that are shown, in their order: what the stage shows.
                val visible = frame.versions.indices.filter { it !in hidden }
                val images = visible.map { frame.versions[it] }
                val names = visible.map { versionName(frame, it, s) }
                Spacer(Modifier.height(4.dp))
                if (!segmentation) {
                    KaidButton(
                        s.exportLayersSvg(images.size), onClick = { exportLayeredSvg(images, names, store, ui) }, enabled = images.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                KaidButton(
                    s.exportPngsCount(images.size), onClick = { exportPngs(images, names, store, ui) }, enabled = images.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/** An image of [root], big on the stage, as the first image of a strip: the one that starts from it, or one to come. */
@Composable
private fun OriginStage(image: Image, label: String, prompt: String?, ui: ProjectUi, store: ProjectStore, modifier: Modifier) {
    Stage(prompt, ui, modifier) {
        val ratio = ratioOf(image)
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            val width = minOf(maxWidth, maxHeight * ratio, 1200.dp)
            ProjectImage(
                store.image(image.file),
                Modifier.width(width).aspectRatio(ratio).border(1.dp, Kaid.colors.line, RoundedCornerShape(4.dp)).clickable { ui.zoomed = image },
                maxSize = 2048,
                description = label,
            ) {
                Box(Modifier.align(Alignment.TopStart).padding(10.dp).background(Color(0xB30F1014), RoundedCornerShape(10.dp)).padding(horizontal = 8.dp, vertical = 2.dp)) {
                    Text(label, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

/** Calls [onPress] with where the secondary button (the right click) pressed this element. */
private fun Modifier.onSecondaryPress(onPress: (IntOffset) -> Unit): Modifier = onPointerEvent(PointerEventType.Press) { event ->
    if (event.button == PointerButton.Secondary) {
        val p = event.changes.first().position
        onPress(IntOffset(p.x.toInt(), p.y.toInt()))
    }
}

/**
 * The stage of an image: the image, big, then the prompt that made it, under it, on three lines at most ([PromptCaption]).
 */
@Composable
private fun Stage(prompt: String?, ui: ProjectUi, modifier: Modifier, image: @Composable () -> Unit) {
    Column(
        modifier.fillMaxWidth().background(Kaid.colors.stage).padding(horizontal = 24.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { image() }
        if (!prompt.isNullOrBlank()) {
            Spacer(Modifier.height(12.dp))
            PromptCaption(prompt, ui, Modifier.widthIn(max = 780.dp))
        }
    }
}

/**
 * The prompt that made the image on the stage, on three lines at most: a click copies it whole, which its tooltip says, with the whole prompt
 * when it does not fit. It is copied rather than selected, the user's choice.
 */
@Composable
private fun PromptCaption(prompt: String, ui: ProjectUi, modifier: Modifier = Modifier) {
    val colors = Kaid.colors
    val s = strings
    val clipboard = androidx.compose.ui.platform.LocalClipboard.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var cut by remember(prompt) { mutableStateOf(false) }
    Tooltip(
        tooltip = {
            Column(Modifier.widthIn(max = 480.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (cut) Text(prompt)
                Text(s.clickToCopyPrompt, color = colors.muted)
            }
        },
        modifier = modifier,
    ) {
        Text(
            prompt,
            color = colors.muted,
            fontSize = 13.sp,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            onTextLayout = { cut = it.hasVisualOverflow },
            modifier = Modifier
                .clickable {
                    scope.launch {
                        clipboard.setClipEntry(androidx.compose.ui.platform.ClipEntry(java.awt.datatransfer.StringSelection(prompt)))
                        ui.toast = "✓ ${s.promptCopied}"
                    }
                }
                .pointerHoverIcon(PointerIcon.Hand),
        )
    }
}

/** The image that the frame of [selection] was made from: the one before it in its strip, or the image of the parent that the strip starts from. */
private fun sourceOf(project: Project, selection: Resolved): Image? {
    val node = selection.node
    if (selection.frameIndex > 0) return node.frames[selection.frameIndex - 1].shown
    val parent = node.parent ?: return null
    val origin = node.origin ?: return null
    return project.position(parent, origin)?.image
}

/** Whether the versions of [this] frame are the parts of one image, its layers or its objects, rather than versions of one image. */
/** What deleting the version of [frame] is called: a layer, an object, or a version. */
internal fun deleteVersionLabel(frame: Frame, s: app.kaid.ui.Strings): String = when (frame.operation) {
    Operation.Layers -> s.deleteLayer
    Operation.Segmentation -> s.deleteObject
    else -> s.deleteVersion
}

internal val Frame.hasParts: Boolean get() = operation == Operation.Layers || operation == Operation.Segmentation

/** The name of the version [v] of [frame]: for a layer or an object, what the model called it, or its number; its letter otherwise. */
internal fun versionName(frame: Frame, v: Int, s: app.kaid.ui.Strings): String {
    if (!frame.hasParts) return s.version(letter(v))
    return frame.versions.getOrNull(v)?.caption?.trim()?.takeIf { it.isNotEmpty() && it.length < 40 }
        ?: when {
            frame.operation == Operation.Segmentation -> s.objectNumber(v + 1)
            v == 0 -> s.layerBackground
            else -> s.layerNumber(v + 1)
        }
}

/** The image that the frame [frameIndex] of [node] was made from, with its node: the frame before it, or the image of the parent it starts from. */
internal fun sourceRefOf(project: Project, node: Node, frameIndex: Int): Pair<NodeId, Image>? {
    if (frameIndex > 0) return node.frames[frameIndex - 1].shown?.let { node.id to it }
    val parent = node.parent ?: return null
    val image = node.origin?.let { project.position(parent, it)?.image } ?: return null
    return parent to image
}

/**
 * What the menus of a frame of objects add: the object [image] as a mask of the image they were cut from. The exports of the layers and the
 * objects are buttons under their list ([PartsStage]), of those that are shown.
 */
private fun app.kaid.ui.MenuBuilder.partsEntries(
    project: Project, node: Node, frame: Frame, frameIndex: Int, image: Image?, ui: ProjectUi, store: ProjectStore, s: app.kaid.ui.Strings, actions: ImageActions,
) {
    if (!frame.hasParts || frame.versions.isEmpty()) return
    val source = sourceRefOf(project, node, frameIndex)
    if (frame.operation == Operation.Segmentation && image != null && source != null) {
        action(s.useAsMask) {
            // The image the objects were cut from, selected, with its mask edit set up from them.
            ui.initialMask = maskOf(listOf(image), store, source.second)
            project[source.first]?.let { actions.tool(Tool.MaskEdit, it, source.second) }
        }
    }
}

/**
 * The line of [strip] (its first image, the one it starts from, then its frames, their numbers, their versions, where the next call would branch)
 * and the versions of the selected frame, under the stage. [strip] is null for the strip to come from a selected image of a root: its film has that
 * image only.
 */
@Composable
private fun FilmSection(project: Project, selection: Resolved, strip: Node?, ui: ProjectUi, store: ProjectStore, actions: ImageActions) {
    val colors = Kaid.colors
    Box(Modifier.fillMaxWidth().height(1.dp).background(colors.separator))
    // No header: the strip's name is in the tree, its images and branches on its line.
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Film(project, selection, strip, ui, store, actions)
        val frame = selection.frame
        if (strip != null && strip.id == selection.node.id && frame != null && (frame.versions.size > 1 || frame.count > 1 || frame.hasParts)) {
            Versions(project, selection, ui, store, actions)
        }
    }
}

/** The height of an image on the strip's line, and where the line runs through it. */
private val StepHeight = 58.dp

@Composable
private fun Film(project: Project, selection: Resolved, strip: Node?, ui: ProjectUi, store: ProjectStore, actions: ImageActions) {
    val colors = Kaid.colors
    val s = strings
    // The selection is the strip's first image when it is not in the strip (an image of a root, or of the strip before).
    val onOrigin = strip == null || selection.node.id != strip.id
    val origin = if (strip == null) selection.image?.let { it to selection.node } else originOf(project, strip)
    // What the branch says: what the next call does to the strip, as the composer plans it.
    val note = composerPlan(project, selection, ui, s).note
    val children = strip?.let { project.children(it.id) }.orEmpty()
    val frames = strip?.frames.orEmpty()
    val branchAfter = selection.frameIndex.takeIf { !onOrigin && it < frames.lastIndex && selection.versionIndex == selection.frame?.retained }
    val branchBefore = selection.frameIndex.takeIf {
        !onOrigin && strip != null && selection.frame != null && selection.versionIndex != selection.frame.retained && project.hasContinuation(strip, it)
    }
    // A line of progression: the images are its steps, joined by the line; a branch leaves it where the next call would.
    Box(Modifier.fillMaxWidth().background(colors.background, RoundedCornerShape(6.dp)).border(1.dp, colors.line, RoundedCornerShape(6.dp))) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.Top,
        ) {
            if (origin != null) {
                // The way back to where the strip comes from: its discussion, or the strip before at the image this one starts from.
                val from = origin.second
                ParentButton(if (from.isRoot) s.backToDiscussion(from.displayName) else s.backToParentStrip(from.displayName)) {
                    if (strip != null) ui.showOriginInParent(strip, project) else ui.selectRootImage(null)
                }
                Link()
                OriginFrame(project, origin.first, origin.second, selected = onOrigin, store) {
                    if (strip != null) ui.selectOrigin(strip, project)
                }
                // From the first image, a new branch goes beside the strip: what a branch before its first image would make.
                when {
                    onOrigin && frames.isNotEmpty() -> BranchMarker(note)
                    frames.isNotEmpty() || children.isEmpty() -> Link(dashed = frames.isEmpty())
                }
            }
            frames.forEachIndexed { index, frame ->
                if (index == branchBefore) BranchMarker(note)
                FilmFrame(strip!!, frame, index, selected = !onOrigin && index == selection.frameIndex, store, ui, actions, project) {
                    if (onOrigin) ui.select(strip.id, project)
                    ui.selectFrame(frame.id)
                }
                when {
                    index == branchAfter -> BranchMarker(note)
                    index < frames.lastIndex -> Link()
                    children.isEmpty() -> Link(dashed = true)
                    else -> ForkLink(rows = minOf(children.size, 2))
                }
            }
            if (children.isEmpty()) {
                Box(Modifier.size(104.dp, StepHeight).dashedBorder(colors.control, 1.5.dp), contentAlignment = Alignment.Center) {
                    Text(s.nextImage(frames.size + 1), color = colors.muted, fontSize = 11.sp)
                }
            } else {
                BranchesGrid(project, children, ui, store)
            }
        }
    }
}

/** Before the first step of a strip: back to the node that it starts from, where the line comes from, as [text] says. */
@Composable
private fun ParentButton(text: String, onClick: () -> Unit) {
    val colors = Kaid.colors
    val shape = RoundedCornerShape(6.dp)
    Tooltip(tooltip = { Text(text) }) {
        Box(
            Modifier
                .size(32.dp, StepHeight)
                .clip(shape)
                .background(colors.stage, shape)
                .border(1.dp, colors.line, shape)
                .clickable(onClick = onClick)
                .semantics { contentDescription = text },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Chevron, colors.muted, 16.dp, Modifier.rotate(180f))
        }
    }
}

/** The size of a branch's thumbnail at the end of a strip's line: half a step, so that two, one above the other, are as high as a step. */
private val BranchThumbWidth = 50.dp
private val BranchThumbHeight = 27.dp
private val BranchThumbGap = StepHeight - BranchThumbHeight * 2

/**
 * The strips that go on from the end of a strip's line, each as the thumbnail of its last image, half a step: in a grid of two rows, filled
 * down then across. A click shows the strip; its tooltip names it.
 */
@Composable
private fun BranchesGrid(project: Project, children: List<Node>, ui: ProjectUi, store: ProjectStore) {
    Row(horizontalArrangement = Arrangement.spacedBy(BranchThumbGap)) {
        for (column in children.chunked(2)) {
            Column(verticalArrangement = Arrangement.spacedBy(BranchThumbGap)) {
                for (child in column) BranchThumb(child, store) { ui.select(child.id, project) }
            }
        }
    }
}

@Composable
private fun BranchThumb(strip: Node, store: ProjectStore, onClick: () -> Unit) {
    val colors = Kaid.colors
    val shape = RoundedCornerShape(4.dp)
    val last = strip.frames.lastOrNull()?.shown
    Tooltip(tooltip = { Text(strip.displayName) }) {
        Box(
            Modifier
                .size(BranchThumbWidth, BranchThumbHeight)
                .clip(shape)
                .background(colors.stage, shape)
                .border(1.dp, colors.line, shape)
                .clickable(onClick = onClick)
                .semantics { contentDescription = strip.displayName },
            contentAlignment = Alignment.Center,
        ) {
            if (last != null) {
                ProjectImage(store.image(last.file), Modifier.fillMaxSize(), maxSize = 120, contentScale = ContentScale.Crop)
            } else {
                Spinner(10.dp)
            }
        }
    }
}

/** The line from the last step of a strip to the grid of its branches ([BranchesGrid]): it forks to each of its [rows]. */
@Composable
private fun ForkLink(rows: Int) {
    val color = Kaid.colors.control
    Canvas(Modifier.width(20.dp).height(StepHeight)) {
        val stroke = 2.dp.toPx()
        val y = size.height / 2
        val middle = size.width / 2
        val top = BranchThumbHeight.toPx() / 2
        val bottom = (BranchThumbHeight * 1.5f + BranchThumbGap).toPx()
        if (rows < 2) {
            // One branch, in the top row: the line goes up to it.
            drawLine(color, Offset(0f, y), Offset(middle, y), strokeWidth = stroke)
            drawLine(color, Offset(middle, y + stroke / 2), Offset(middle, top - stroke / 2), strokeWidth = stroke)
            drawLine(color, Offset(middle - stroke / 2, top), Offset(size.width, top), strokeWidth = stroke)
            return@Canvas
        }
        drawLine(color, Offset(0f, y), Offset(middle, y), strokeWidth = stroke)
        drawLine(color, Offset(middle, top - stroke / 2), Offset(middle, bottom + stroke / 2), strokeWidth = stroke)
        drawLine(color, Offset(middle, top), Offset(size.width, top), strokeWidth = stroke)
        drawLine(color, Offset(middle, bottom), Offset(size.width, bottom), strokeWidth = stroke)
    }
}

/** The line between two steps of a strip; dashed towards the step to come. */
@Composable
private fun Link(dashed: Boolean = false) {
    val color = Kaid.colors.control
    Canvas(Modifier.width(20.dp).height(StepHeight)) {
        val y = size.height / 2
        drawLine(
            color, Offset(0f, y), Offset(size.width, y), strokeWidth = 2.dp.toPx(),
            pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())) else null,
        )
    }
}

/** The image that [strip] starts from, with the node it is in: an image of a root, or a frame's version of the strip before. */
private fun originOf(project: Project, strip: Node): Pair<Image, Node>? {
    val parent = strip.parent?.let { project[it] } ?: return null
    val image = strip.origin?.let { project.position(parent.id, it)?.image } ?: return null
    return image to parent
}

/** The first step of a strip: the image that it starts from, in its parent, marked ↳ rather than numbered. */
@Composable
private fun OriginFrame(project: Project, image: Image, parent: Node, selected: Boolean, store: ProjectStore, onClick: () -> Unit) {
    val s = strings
    val title = if (parent.isRoot) {
        s.discussionImage(parent.rootImages.indexOfFirst { it.id == image.id } + 1)
    } else {
        parent.frames.firstOrNull { frame -> frame.versions.any { it.id == image.id } }?.title ?: parent.displayName
    }
    Column(Modifier.width(104.dp).clickable(onClick = onClick), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Step(selected) {
            ProjectImage(store.image(image.file), Modifier.fillMaxSize(), maxSize = 220, contentScale = ContentScale.Crop)
            NumberBadge("↳", Modifier.align(Alignment.BottomStart).padding(3.dp), small = true)
        }
        StepTitle(title, selected)
    }
}

/** The thumbnail of a step of a strip: rounded, its border in the accent when it is the selection. */
@Composable
private fun Step(selected: Boolean, content: @Composable androidx.compose.foundation.layout.BoxScope.() -> Unit) {
    val colors = Kaid.colors
    val shape = RoundedCornerShape(6.dp)
    Box(
        Modifier
            .size(104.dp, StepHeight)
            .background(colors.stage, shape)
            .border(if (selected) 2.dp else 1.dp, if (selected) KaidColors.Accent else colors.line, shape)
            .padding(if (selected) 2.dp else 1.dp)
            .clip(RoundedCornerShape(5.dp)),
        content = content,
    )
}

@Composable
private fun StepTitle(title: String, selected: Boolean) {
    val colors = Kaid.colors
    Text(
        title,
        color = if (selected) colors.text else colors.muted,
        fontSize = 11.sp,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/**
 * Where the next call leaves the strip's line: a branch, the line forking down from it, under the icon of a branch. Its tooltip says what the call
 * does to the strip ([note]): a new strip beside it, or the strip cut there.
 */
@Composable
private fun BranchMarker(note: String?) {
    val colors = Kaid.colors
    val text = note ?: strings.branchPoint
    Tooltip(tooltip = { Text(text, modifier = Modifier.widthIn(max = 360.dp)) }) {
        Box(Modifier.width(40.dp).height(StepHeight + 18.dp).semantics { contentDescription = text }) {
            val line = colors.control
            val branch = colors.warning
            Canvas(Modifier.fillMaxSize()) {
                val y = StepHeight.toPx() / 2
                val stroke = 2.dp.toPx()
                // The strip's line goes on; the branch leaves it at the fork, and curves down.
                drawLine(line, Offset(0f, y), Offset(size.width, y), strokeWidth = stroke)
                val fork = Offset(size.width * 0.3f, y)
                val path = androidx.compose.ui.graphics.Path().apply {
                    moveTo(fork.x, fork.y)
                    cubicTo(size.width * 0.6f, y, size.width * 0.75f, y + 8.dp.toPx(), size.width * 0.78f, size.height - 2.dp.toPx())
                }
                drawPath(
                    path, branch,
                    style = androidx.compose.ui.graphics.drawscope.Stroke(stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))),
                )
                drawCircle(branch, radius = 3.5.dp.toPx(), center = fork)
            }
            Icon(Icons.Fork, branch, 14.dp, Modifier.align(Alignment.TopCenter).padding(top = 2.dp))
        }
    }
}

@Composable
private fun FilmFrame(
    node: Node, frame: Frame, index: Int, selected: Boolean, store: ProjectStore, ui: ProjectUi, actions: ImageActions, project: Project, onClick: () -> Unit,
) {
    val s = strings
    val shown = frame.shown
    var menuAt by remember { mutableStateOf<IntOffset?>(null) }
    val pending = frame.count - frame.versions.size
    Box {
        Column(
            Modifier
                .width(104.dp)
                .clickable(onClick = onClick)
                .onPointerEvent(PointerEventType.Press) { event ->
                    if (event.button == PointerButton.Secondary) {
                        val p = event.changes.first().position
                        menuAt = IntOffset(p.x.toInt(), p.y.toInt())
                    }
                },
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Step(selected) {
                if (shown != null) {
                    ProjectImage(store.image(shown.file), Modifier.fillMaxSize(), maxSize = 220, contentScale = ContentScale.Crop)
                } else {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Spinner(16.dp) }
                }
                if (frame.versions.size > 1 || pending > 0) {
                    Box(Modifier.align(Alignment.TopEnd).padding(3.dp).background(KaidColors.Accent, RoundedCornerShape(8.dp)).padding(horizontal = 5.dp)) {
                        Text("×${maxOf(frame.versions.size, frame.count)}", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                NumberBadge("${index + 1}", Modifier.align(Alignment.BottomStart).padding(3.dp), small = true)
            }
            StepTitle(frame.title, selected)
        }
        menuAt?.let { offset ->
            KaidMenu(
                menu {
                    if (shown != null) {
                        action(s.exportImage) { actions.export(shown) }
                        partsEntries(project, node, frame, index, shown, ui, store, s, actions)
                        action(s.copyPrompt, enabled = frame.prompt.isNotEmpty()) { actions.copyPrompt(frame.prompt) }
                        divider()
                    }
                    action(s.deleteImageAndAfter, danger = true) { actions.deleteFrom(node, index) }
                },
                onDismiss = { menuAt = null },
                offset = offset,
            )
        }
    }
}

/** The versions of the selected frame, A to D, the one of the strip's continuation marked "suite", with what choosing another one does. */
@Composable
private fun Versions(project: Project, selection: Resolved, ui: ProjectUi, store: ProjectStore, actions: ImageActions) {
    val colors = Kaid.colors
    val s = strings
    val node = selection.node
    val frame = selection.frame ?: return
    val continued = project.hasContinuation(node, selection.frameIndex)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val title = when (frame.operation) {
            Operation.Layers -> s.layersOf(selection.frameIndex + 1)
            Operation.Segmentation -> s.objectsOf(selection.frameIndex + 1)
            else -> s.versionsOf(selection.frameIndex + 1)
        }
        Text(title, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.text)
        // The layers and the objects may be more than a row holds: it scrolls.
        Row(Modifier.weight(1f, fill = false).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (v in 0 until maxOf(frame.versions.size, frame.count)) {
                val image = frame.versions.getOrNull(v)
                // A frame of layers or objects shown whole has none of them checked.
                val checked = v == selection.versionIndex && image != null && !(frame.hasParts && ui.version == null)
                var menuAt by remember { mutableStateOf<IntOffset?>(null) }
                val name = versionName(frame, v, s)
                // A layer or an object is named under its thumbnail, as the model called it.
                Column(Modifier.width(72.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Box {
                        Box(
                            Modifier
                                .size(72.dp, 42.dp)
                                .background(colors.panel, RoundedCornerShape(4.dp))
                                .border(2.dp, if (checked) KaidColors.Accent else colors.control, RoundedCornerShape(4.dp))
                                .padding(2.dp)
                                .clickable(enabled = image != null) { ui.selectFrame(frame.id, v) }
                                .onPointerEvent(PointerEventType.Press) { event ->
                                    if (event.button == PointerButton.Secondary && image != null) {
                                        val p = event.changes.first().position
                                        menuAt = IntOffset(p.x.toInt(), p.y.toInt())
                                    }
                                }
                                .semantics { contentDescription = name },
                        ) {
                            if (image != null) {
                                ProjectImage(store.image(image.file), Modifier.fillMaxSize(), maxSize = 160, contentScale = ContentScale.Crop)
                            } else {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Spinner(16.dp, strokeWidth = 2.4f) }
                            }
                            NumberBadge("${letter(v)}", Modifier.align(Alignment.BottomStart).padding(1.dp), small = true)
                            if (continued && v == frame.retained && image != null) {
                                Box(Modifier.align(Alignment.TopEnd).padding(1.dp).background(KaidColors.Accent, RoundedCornerShape(3.dp)).padding(horizontal = 4.dp)) {
                                    Text(s.continuation, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                        if (image != null) {
                            menuAt?.let { offset ->
                                KaidMenu(
                                    menu {
                                        if (!continued && v != frame.retained) action(s.retainThisVersion) { actions.retain(node, selection.frameIndex, v) }
                                        action(s.exportImage) { actions.export(image) }
                                        partsEntries(project, node, frame, selection.frameIndex, image, ui, store, s, actions)
                                        divider()
                                        action(deleteVersionLabel(frame, s), danger = true, enabled = project.canDeleteVersion(node.id, selection.frameIndex, v)) {
                                            actions.deleteVersion(node, selection.frameIndex, v)
                                        }
                                    },
                                    onDismiss = { menuAt = null },
                                    offset = offset,
                                )
                            }
                        }
                    }
                    if (frame.hasParts) {
                        Text(name, fontSize = 11.sp, color = if (checked) colors.text else colors.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        Text(
            // A layer or an object is named, not lettered.
            when {
                frame.hasParts && continued -> s.retainedPartHint(frame.operation == Operation.Layers, versionName(frame, frame.retained, s))
                frame.hasParts -> s.waitingPartsHint(frame.operation == Operation.Layers)
                continued -> s.retainedHint(letter(frame.retained))
                else -> s.waitingVersionsHint
            },
            color = colors.muted,
            fontSize = 12.sp,
            modifier = Modifier.widthIn(max = 360.dp),
        )
    }
}

/**
 * A root's conversation: each prompt in a bubble on the right, its images under it in a grid of twelve columns (one image takes half of it, two
 * halves, three thirds, four quarters), with the number of the children that start from each, and a card for each image still drawn.
 */
@Composable
private fun RootConversation(project: Project, selection: Resolved, ui: ProjectUi, store: ProjectStore, calls: List<RunningCall>, modifier: Modifier) {
    val colors = Kaid.colors
    val scroll = rememberScrollState()
    val node = selection.node
    // The last prompt is the one to see: the conversation starts at its end, and goes there again when a prompt is added.
    androidx.compose.runtime.LaunchedEffect(node.id, node.turns.size) {
        // The new turn is measured in the next frame: its end is not there before.
        androidx.compose.runtime.withFrameNanos { }
        scroll.scrollTo(scroll.maxValue)
    }
    VerticallyScrollableContainer(scrollState = scroll, modifier = modifier.fillMaxWidth().background(colors.stage)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(Modifier.widthIn(max = 860.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                var number = 0
                node.turns.forEachIndexed { index, turn ->
                    // New images of the prompt before ("Générer N nouvelles images"): the prompt is not said again, only what they were made with.
                    val again = index > 0 && turn.prompt.isNotBlank() && turn.prompt == node.turns[index - 1].prompt
                    if (again) {
                        Text(turnMeta(turn, strings), color = colors.muted, fontSize = 11.sp, modifier = Modifier.align(Alignment.End).padding(top = 4.dp))
                    } else {
                        PromptBubble(turn, ui, Modifier.align(Alignment.End).padding(top = if (index == 0) 0.dp else 18.dp))
                    }
                    val cells = turn.images.map { image -> number++; image to number } + List((turn.count - turn.images.size).coerceAtLeast(0)) { null }
                    ImageGrid(cells, turn, project, selection, ui, store)
                }
            }
        }
    }
}

@Composable
private fun PromptBubble(turn: Turn, ui: ProjectUi, modifier: Modifier) {
    val colors = Kaid.colors
    val s = strings
    Column(
        modifier
            .widthIn(max = 600.dp)
            .background(colors.selection, RoundedCornerShape(12.dp, 12.dp, 2.dp, 12.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        // A prompt can be selected and copied, a part of it as well as the whole.
        SelectionContainer { Text(turn.prompt, color = colors.text) }
        // The files given with it, which open with a click.
        PromptFilesList(turn.params.files, ui, Modifier.padding(top = 8.dp))
        Spacer(Modifier.height(4.dp))
        Text(turnMeta(turn, s), color = colors.muted, fontSize = 11.sp)
    }
}

/** What the images of [turn] were made with: the model, the format, the size, and how many calls. */
private fun turnMeta(turn: Turn, s: app.kaid.ui.Strings): String =
    (
        listOf(ImageModels.known(turn.params.model).label, turn.params.aspectRatio, turn.params.imageSize) +
            if (turn.count > 1) listOf(s.parallelCallsPreview(turn.count).removePrefix("× ")) else emptyList()
        ).joinToString(" · ")

@Composable
private fun ImageGrid(cells: List<Pair<Image, Int>?>, turn: Turn, project: Project, selection: Resolved, ui: ProjectUi, store: ProjectStore) {
    val colors = Kaid.colors
    val s = strings
    val perRow = if (cells.size <= 1) 2 else cells.size.coerceAtMost(4)
    for (row in cells.chunked(perRow)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (cell in row) {
                Box(Modifier.weight(1f)) {
                    if (cell == null) {
                        Column(
                            Modifier.fillMaxWidth().aspectRatio(ratioOf(null, turn.params.aspectRatio)).border(1.dp, colors.line, RoundedCornerShape(6.dp)),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Spinner(20.dp)
                            Spacer(Modifier.height(8.dp))
                            Text(s.generating, color = colors.muted, fontSize = 12.sp)
                        }
                    } else {
                        val (image, number) = cell
                        RootImage(image, number, project, selection, ui, store)
                    }
                }
            }
            repeat(perRow - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun RootImage(image: Image, number: Int, project: Project, selection: Resolved, ui: ProjectUi, store: ProjectStore) {
    val s = strings
    val kids = project.childrenOf(selection.node.id, image.id)
    var menuAt by remember { mutableStateOf<IntOffset?>(null) }
    Box {
        ProjectImage(
            store.image(image.file),
            Modifier
                .fillMaxWidth()
                .aspectRatio(ratioOf(image))
                .padding(2.dp)
                // A click shows it as the first image of its strip, or of a strip to come: nothing is made until a call starts from it.
                .clickable { ui.selectRootImage(image.id) }
                .onPointerEvent(PointerEventType.Press) { event ->
                    if (event.button == PointerButton.Secondary) {
                        val p = event.changes.first().position
                        menuAt = IntOffset(p.x.toInt(), p.y.toInt())
                    }
                },
            maxSize = 1024,
            contentScale = ContentScale.Crop,
            description = s.discussionImage(number),
        ) {
            NumberBadge("$number", Modifier.align(Alignment.BottomStart).padding(8.dp))
            if (kids.isNotEmpty()) {
                Row(
                    Modifier.align(Alignment.TopEnd).padding(8.dp).background(KaidColors.Accent, RoundedCornerShape(8.dp)).padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("↪ ${kids.size}", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        menuAt?.let { offset ->
            val actions = LocalImageActions.current
            KaidMenu(
                menu {
                    action(s.exportImage) { actions?.export(image) }
                    selection.turnOf(image)?.let { turn -> action(s.copyPrompt) { actions?.copyPrompt(turn.prompt) } }
                    divider()
                    action(s.deleteRootImage, danger = true) { actions?.deleteRootImage(selection.node, image) }
                },
                onDismiss = { menuAt = null },
                offset = offset,
            )
        }
    }
}

/** The actions of the viewer, for the menus deep in it. */
internal val LocalImageActions = androidx.compose.runtime.staticCompositionLocalOf<ImageActions?> { null }

/**
 * What a call that runs shows while the image is not there: the model, the time it takes, a button that stops it, and the thoughts that come,
 * the last one's text growing as it arrives (the design's "Génération en cours").
 */
@Composable
internal fun GenerationPanel(calls: List<RunningCall>, ui: ProjectUi, modifier: Modifier = Modifier) {
    val colors = Kaid.colors
    val s = strings
    val call = calls.firstOrNull()
    val now by produceNow()
    Column(
        modifier.background(colors.panel, RoundedCornerShape(8.dp)).border(1.dp, colors.line, RoundedCornerShape(8.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Spinner(18.dp)
            Spacer(Modifier.width(10.dp))
            val model = call?.let { ImageModels.known(it.model).label } ?: ImageModels.of(ui.params.model).label
            // In a narrow panel (a tool's), the title goes on two lines, never the chronometer next to it.
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    s.thinkingAndDrawing(model), Modifier.weight(1f, fill = false),
                    fontWeight = FontWeight.SemiBold, color = colors.text, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                if (call != null) {
                    Spacer(Modifier.width(10.dp))
                    val waiting = call.waitingUntil
                    Text(
                        if (waiting != null) s.retryIn(((waiting - now) / 1000).coerceAtLeast(0)) else s.seconds((now - call.startedAt) / 1000),
                        color = colors.muted, maxLines = 1, softWrap = false,
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            if (calls.isNotEmpty()) KaidButton(s.cancel, onClick = { calls.forEach { ui.session.cancel(it.id) } })
        }
        // The thoughts of one call: those of the other versions are the same reasoning, made apart, and would repeat it.
        val thoughts = calls.firstOrNull()?.thoughts.orEmpty().trim()
        if (thoughts.isNotEmpty()) {
            Column(Modifier.fillMaxWidth().background(colors.background, RoundedCornerShape(6.dp)).padding(12.dp)) {
                Text(s.liveThoughts, color = colors.muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                ThoughtText(thoughts.takeLast(1200))
            }
        }
    }
}

/** The time now, every second: what a chronometer shows. */
@Composable
internal fun produceNow() = androidx.compose.runtime.produceState(System.currentTimeMillis()) {
    while (true) {
        value = System.currentTimeMillis()
        kotlinx.coroutines.delay(1000)
    }
}

/** A thought, with its bold title (`**Title**`) in bold, as the design writes them. */
@Composable
internal fun ThoughtText(text: String, modifier: Modifier = Modifier) {
    val colors = Kaid.colors
    val annotated = androidx.compose.ui.text.buildAnnotatedString {
        val bold = Regex("""\*\*(.+?)\*\*""")
        var last = 0
        for (match in bold.findAll(text)) {
            append(text.substring(last, match.range.first))
            pushStyle(androidx.compose.ui.text.SpanStyle(fontWeight = FontWeight.SemiBold, color = colors.text))
            append(match.groupValues[1])
            pop()
            last = match.range.last + 1
        }
        append(text.substring(last))
    }
    Text(annotated, color = colors.muted, fontSize = 13.sp, modifier = modifier)
}

/** A dashed border of [color], [width] wide: the slot of the next image. */
internal fun Modifier.dashedBorder(color: Color, width: Dp): Modifier = drawBehind {
    val stroke = width.toPx()
    drawRoundRect(
        color,
        topLeft = Offset(stroke / 2, stroke / 2),
        size = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke),
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()),
        style = androidx.compose.ui.graphics.drawscope.Stroke(stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 4f))),
    )
}
