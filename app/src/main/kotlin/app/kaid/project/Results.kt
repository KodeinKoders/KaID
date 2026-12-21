package app.kaid.project

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kaid.core.AttachedResult
import app.kaid.core.Continuation
import app.kaid.core.Image
import app.kaid.core.Operation
import app.kaid.core.Project
import app.kaid.core.ProjectStore
import app.kaid.core.RunningCall
import app.kaid.core.StepId
import app.kaid.core.ToolResult
import app.kaid.ui.Icon
import app.kaid.ui.IconButton
import app.kaid.ui.Icons
import app.kaid.ui.Kaid
import app.kaid.ui.KaidButton
import app.kaid.ui.KaidColors
import app.kaid.ui.KaidMenu
import app.kaid.ui.ProjectImage
import app.kaid.ui.Spinner
import app.kaid.ui.Strings
import app.kaid.ui.menu
import app.kaid.ui.strings
import org.jetbrains.jewel.ui.component.Text
import org.jetbrains.jewel.ui.component.Tooltip
import org.jetbrains.jewel.ui.component.VerticallyScrollableContainer

/** The colors of the objects of a segmentation, in turn (the design's blue, orange, red…). */
internal val ObjectColors = listOf(
    Color(0xFF3574F0), Color(0xFFF0A030), Color(0xFFE5484D), Color(0xFF5FB865), Color(0xFFB16CE8), Color(0xFF3FB8C9),
)

/** The title of a tool's result: what the tool is. */
internal fun resultTitle(result: ToolResult, s: Strings): String =
    if (result.operation == Operation.Segmentation) s.segmentationTitle else s.layersTitle

/** The names of the images of [result]: what the model called them, or their number. */
internal fun resultNames(result: ToolResult, s: Strings): List<String> = result.images.mapIndexed { i, image ->
    image.caption?.trim()?.takeIf { it.isNotEmpty() && it.length < 40 }
        ?: when {
            result.operation == Operation.Segmentation -> s.objectNumber(i + 1)
            i == 0 -> s.layerBackground
            else -> s.layerNumber(i + 1)
        }
}

/**
 * A tool's result, on the stage in place of its image: the layers stacked, or the objects over the image they were cut from, and beside them,
 * the thoughts, the list of the images (shown or hidden, checked or not) and what can be done with them. While its call runs, the call.
 */
@Composable
internal fun ResultStage(project: Project, attached: AttachedResult, ui: ProjectUi, store: ProjectStore, calls: List<RunningCall>, modifier: Modifier) {
    val colors = Kaid.colors
    val s = strings
    val result = attached.result
    if (result.images.isEmpty()) {
        Box(modifier.fillMaxWidth().background(colors.stage).padding(horizontal = 24.dp, vertical = 20.dp), contentAlignment = Alignment.Center) {
            GenerationPanel(calls.filter { it.step == result.id }, ui, Modifier.widthIn(max = 780.dp).fillMaxWidth())
        }
        return
    }
    val names = resultNames(result, s)
    var chosen by remember(result.id, result.images.size) { mutableStateOf(result.images.indices.toSet()) }
    val segmentation = result.operation == Operation.Segmentation
    Row(modifier.fillMaxWidth().background(colors.stage)) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxHeight().padding(horizontal = 24.dp, vertical = 20.dp), contentAlignment = Alignment.Center) {
            val source = attached.image
            val ratio = source.width.toFloat() / source.height.coerceAtLeast(1)
            val width = minOf(maxWidth, maxHeight * ratio, 1200.dp)
            Box(Modifier.width(width).aspectRatio(ratio).border(1.dp, colors.line, RoundedCornerShape(4.dp))) {
                if (segmentation) {
                    // The image, with the checked objects over it in their colors.
                    ProjectImage(store.image(source.file), Modifier.fillMaxSize(), maxSize = 2048)
                    result.images.forEachIndexed { i, image ->
                        if (i in chosen) {
                            ProjectImage(
                                store.image(image.file), Modifier.fillMaxSize(), maxSize = 2048, checkerboard = false,
                                colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(
                                    ObjectColors[i % ObjectColors.size].copy(alpha = 0.55f), androidx.compose.ui.graphics.BlendMode.SrcIn,
                                ),
                            )
                        }
                    }
                } else {
                    // The layers that are shown, stacked as an editor stacks them, on the squares of what is transparent.
                    app.kaid.ui.Checkerboard(Modifier.fillMaxSize())
                    result.images.forEachIndexed { i, image ->
                        if (i in chosen) ProjectImage(store.image(image.file), Modifier.fillMaxSize(), maxSize = 2048, checkerboard = false)
                    }
                }
                Box(Modifier.align(Alignment.TopStart).padding(10.dp).background(Color(0xB30F1014), RoundedCornerShape(10.dp)).padding(horizontal = 8.dp, vertical = 2.dp)) {
                    Text(resultTitle(result, s), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        Box(Modifier.width(1.dp).fillMaxHeight().background(colors.separator))
        VerticallyScrollableContainer(scrollState = rememberScrollState(), modifier = Modifier.width(340.dp).fillMaxHeight().background(colors.panel)) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.Top) {
                    Column(Modifier.weight(1f)) {
                        Text(resultTitle(result, s), fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = colors.text)
                        if (result.prompt.isNotBlank()) Text(result.prompt, color = colors.muted, fontSize = 12.sp)
                    }
                    IconButton(Icons.Close, s.close, onClick = { ui.closeResult() }, iconSize = 14.dp, shortcut = s.escapeKey)
                }
                ResultThoughts(result, store)
                if (segmentation) {
                    ObjectList(result, names, chosen, store) { i -> chosen = if (i in chosen) chosen - i else chosen + i }
                } else {
                    LayerList(result, names, chosen, store) { i -> chosen = if (i in chosen) chosen - i else chosen + i }
                }
                ResultActions(project, attached, names, chosen, ui, store)
            }
        }
    }
}

/** The layers of a decomposition: each RGBA, full size, shown or not. */
@Composable
private fun LayerList(result: ToolResult, names: List<String>, shown: Set<Int>, store: ProjectStore, onToggle: (Int) -> Unit) {
    val colors = Kaid.colors
    val s = strings
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        result.images.forEachIndexed { i, image ->
            Row(
                Modifier.fillMaxWidth().background(colors.background, RoundedCornerShape(6.dp)).border(1.dp, colors.line, RoundedCornerShape(6.dp)).padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ProjectImage(store.image(image.file), Modifier.size(80.dp, 45.dp), maxSize = 200)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(names[i], fontWeight = FontWeight.SemiBold, color = colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(s.layerRgba, color = colors.muted, fontSize = 11.sp)
                }
                IconButton(if (i in shown) Icons.Eye else Icons.EyeOff, s.showHide, onClick = { onToggle(i) })
            }
        }
    }
}

/** The objects of a segmentation: each a cutout, in its color, checked or not. */
@Composable
private fun ObjectList(result: ToolResult, names: List<String>, checked: Set<Int>, store: ProjectStore, onToggle: (Int) -> Unit) {
    val colors = Kaid.colors
    Column(Modifier.fillMaxWidth().background(colors.background, RoundedCornerShape(6.dp)).border(1.dp, colors.line, RoundedCornerShape(6.dp))) {
        result.images.forEachIndexed { i, image ->
            val color = ObjectColors[i % ObjectColors.size]
            Row(
                Modifier.fillMaxWidth().clickable { onToggle(i) }.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(18.dp).background(if (i in checked) color else Color.Transparent, RoundedCornerShape(3.dp)).border(1.5.dp, color, RoundedCornerShape(3.dp)),
                )
                Spacer(Modifier.width(10.dp))
                ProjectImage(store.image(image.file), Modifier.size(40.dp, 30.dp), maxSize = 120)
                Spacer(Modifier.width(10.dp))
                Text(names[i], fontWeight = FontWeight.Medium, color = colors.text, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("PNG RGBA", color = colors.muted, fontSize = 11.sp)
            }
        }
    }
}

/**
 * What can be done with the images [chosen] of a result: nodes made of them, then the exports (a layered SVG, PNGs in a folder) or, for objects,
 * a mask.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ResultActions(project: Project, attached: AttachedResult, names: List<String>, chosen: Set<Int>, ui: ProjectUi, store: ProjectStore) {
    val s = strings
    val result = attached.result
    val images = result.images.filterIndexed { i, _ -> i in chosen }
    val titles = names.filterIndexed { i, _ -> i in chosen }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        KaidButton(
            createLabel(project, attached, images.size, s),
            onClick = { ui.session.createNodes(result.id, images, titles)?.let { ui.selectTarget(it) } },
            primary = true,
            enabled = images.isNotEmpty(),
        )
        if (result.operation == Operation.Segmentation) {
            KaidButton(
                s.useAsMask,
                onClick = {
                    ui.initialMask = maskOf(images, store, attached.image)
                    ui.maskEditor = ImageRef(attached.node.id, attached.image.id)
                },
                enabled = images.isNotEmpty(),
            )
        } else {
            KaidButton(s.exportLayeredSvg, onClick = { exportLayeredSvg(images, titles, store, ui) }, enabled = images.isNotEmpty())
        }
        KaidButton(s.exportPngs, onClick = { exportPngs(images, titles, store, ui) }, enabled = images.isNotEmpty())
    }
}

/** The label of the button that makes nodes of a result's images: what [Project.place] will do with them. */
private fun createLabel(project: Project, attached: AttachedResult, count: Int, s: Strings): String {
    if (count > 1) return s.createNodes(count)
    return when (project.continuationOf(attached.node, attached.image)) {
        Continuation.RootChild -> s.createChild(1)
        Continuation.Append -> s.addToStrip
        Continuation.SiblingBranch -> s.createSiblingBranch
        else -> s.createBranch
    }
}

/** The thumbnail of a tool's result: half a step, so that two side by side are as wide as one. */
private val ResultThumbWidth = 50.dp
private val ResultThumbHeight = 27.dp

/**
 * The results of tools on the image of a step of a strip's line, hanging under it: each a thumbnail of its first image with the tool's icon, its
 * tooltip what it is. A click shows it on the stage ([onClick]); its menu deletes it.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ResultThumbs(results: List<ToolResult>, selected: StepId?, ui: ProjectUi, store: ProjectStore, onClick: (StepId) -> Unit) {
    if (results.isEmpty()) return
    FlowRow(Modifier.width(104.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (result in results) ResultThumb(result, result.id == selected, ui, store) { onClick(result.id) }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun ResultThumb(result: ToolResult, selected: Boolean, ui: ProjectUi, store: ProjectStore, onClick: () -> Unit) {
    val colors = Kaid.colors
    val s = strings
    val shape = RoundedCornerShape(4.dp)
    val title = resultTitle(result, s)
    val text = if (result.images.isEmpty()) title else "$title · ${s.images(result.images.size)}"
    var menuAt by remember { mutableStateOf<IntOffset?>(null) }
    Box {
        Tooltip(tooltip = { Text(text) }) {
            Box(
                Modifier
                    .size(ResultThumbWidth, ResultThumbHeight)
                    .clip(shape)
                    .background(colors.stage, shape)
                    .border(if (selected) 2.dp else 1.dp, if (selected) KaidColors.Accent else colors.line, shape)
                    .clickable(onClick = onClick)
                    .onPointerEvent(PointerEventType.Press) { event ->
                        if (event.button == PointerButton.Secondary) {
                            val p = event.changes.first().position
                            menuAt = IntOffset(p.x.toInt(), p.y.toInt())
                        }
                    }
                    .semantics { contentDescription = text },
                contentAlignment = Alignment.Center,
            ) {
                val first = result.images.firstOrNull()
                if (first != null) {
                    ProjectImage(store.image(first.file), Modifier.fillMaxSize(), maxSize = 120, contentScale = ContentScale.Crop)
                } else {
                    Spinner(10.dp)
                }
                Box(Modifier.align(Alignment.TopStart).padding(2.dp).background(Color(0xB30F1014), RoundedCornerShape(3.dp)).padding(2.dp)) {
                    Icon(if (result.operation == Operation.Segmentation) Icons.Segment else Icons.Layers, Color.White, 9.dp)
                }
            }
        }
        menuAt?.let { offset ->
            KaidMenu(
                menu { action(s.deleteResult, danger = true) { ui.session.deleteResult(result.id) } },
                onDismiss = { menuAt = null },
                offset = offset,
            )
        }
    }
}

/**
 * The thoughts of the call that made [result], in a box that the user opens: closed at first, the results come first. Nothing when the call
 * brought none (the thoughts were not asked, or not kept).
 */
@Composable
private fun ResultThoughts(result: ToolResult, store: ProjectStore) {
    val colors = Kaid.colors
    val s = strings
    val thoughts = result.thoughts.filter { it.text.isNotBlank() || it.image != null }
    if (thoughts.isEmpty()) return
    var open by remember(result.id) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().background(colors.background, RoundedCornerShape(6.dp)).border(1.dp, colors.line, RoundedCornerShape(6.dp))) {
        Row(
            Modifier.fillMaxWidth().clickable { open = !open }.pointerHoverIcon(PointerIcon.Hand).padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Chevron, colors.muted, 12.dp, Modifier.rotate(if (open) 90f else 0f))
            Spacer(Modifier.width(8.dp))
            Text(s.resultThoughts, fontWeight = FontWeight.SemiBold, color = colors.text, modifier = Modifier.weight(1f))
        }
        if (open) {
            Box(Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, bottom = 10.dp)) { ThoughtList(thoughts, store) }
        }
    }
}

/** A binary mask of [source]'s size, white where [objects] (cutouts on a transparent ground) are opaque. */
internal fun maskOf(objects: List<Image>, store: ProjectStore, source: Image): java.awt.image.BufferedImage {
    val mask = java.awt.image.BufferedImage(source.width, source.height, java.awt.image.BufferedImage.TYPE_BYTE_GRAY)
    for (image in objects) {
        val cut = runCatching { javax.imageio.ImageIO.read(store.image(image.file).toFile()) }.getOrNull() ?: continue
        val scaled = if (cut.width != source.width || cut.height != source.height) {
            val s = java.awt.image.BufferedImage(source.width, source.height, java.awt.image.BufferedImage.TYPE_INT_ARGB)
            s.createGraphics().apply { drawImage(cut, 0, 0, source.width, source.height, null); dispose() }
            s
        } else {
            cut
        }
        for (y in 0 until source.height) {
            for (x in 0 until source.width) {
                if ((scaled.getRGB(x, y) ushr 24) > 127) mask.raster.setSample(x, y, 0, 255)
            }
        }
    }
    return mask
}
