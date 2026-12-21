package app.kaid.project

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kaid.core.Action
import app.kaid.core.Continuation
import app.kaid.core.Image
import app.kaid.core.ImageModels
import app.kaid.core.Operation
import app.kaid.core.Project
import app.kaid.core.ProjectStore
import app.kaid.core.RunningCall
import app.kaid.core.ToolResult
import app.kaid.core.position
import app.kaid.ui.ChoiceRow
import app.kaid.ui.FieldLabel
import app.kaid.ui.Icon
import app.kaid.ui.IconButton
import app.kaid.ui.Icons
import app.kaid.ui.Kaid
import app.kaid.ui.KaidButton
import app.kaid.ui.ProjectImage
import app.kaid.ui.Spinner
import app.kaid.ui.TextInput
import app.kaid.ui.strings
import org.jetbrains.jewel.ui.component.Slider
import org.jetbrains.jewel.ui.component.Text
import org.jetbrains.jewel.ui.component.VerticallyScrollableContainer

/** The colors of the objects of a segmentation, in turn (the design's blue, orange, red…). */
internal val ObjectColors = listOf(
    Color(0xFF3574F0), Color(0xFFF0A030), Color(0xFFE5484D), Color(0xFF5FB865), Color(0xFFB16CE8), Color(0xFF3FB8C9),
)

/** The upscaling's targets: the longer side of each size. */
internal val UpscaleSides = mapOf("2K" to 2048, "4K" to 4096, "8K" to 8192)

/**
 * The panel of a tool on an image, in place of the right panel's tabs: what it asks before it runs (details, a target size), the call while it
 * runs, then its results, which the user puts in the tree or not.
 */
@Composable
internal fun ToolPanelView(project: Project, tool: ToolPanel, ui: ProjectUi, store: ProjectStore, calls: List<RunningCall>) {
    val colors = Kaid.colors
    val s = strings
    val position = project.position(tool.ref.node, tool.ref.image)
    val (title, text) = when (tool.operation) {
        Operation.Layers -> s.layersTitle to s.layersText
        Operation.Segmentation -> s.segmentationTitle to s.segmentationText
        else -> s.upscaleTitle to s.upscaleText
    }
    val close = {
        ui.toolPanel = null
        ui.session.dismissResults()
    }
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = colors.text)
            Spacer(Modifier.height(2.dp))
            Text(text, color = colors.muted, fontSize = 12.sp)
        }
        IconButton(Icons.Close, s.close, onClick = close, iconSize = 14.dp, shortcut = s.escapeKey)
    }
    if (position == null) {
        Text(s.noImage, color = colors.muted, modifier = Modifier.padding(16.dp))
        return
    }
    val source = position.image
    val result by ui.session.results.collectAsState()
    val running = calls.filter { it.step == null && it.node == tool.ref.node }
    val scroll = rememberScrollState()
    Column(Modifier.fillMaxSize()) {
        VerticallyScrollableContainer(scrollState = scroll, modifier = Modifier.weight(1f).fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when {
                    running.isNotEmpty() -> RunningTool(running, ui)
                    result != null && result!!.source == source.id -> when (tool.operation) {
                        Operation.Segmentation -> SegmentationResults(project, result!!, ui, store, source)
                        Operation.Layers -> LayersResults(project, result!!, ui, store)
                        else -> UpscaleResults(project, result!!, ui, store, source)
                    }
                    else -> ToolSetup(tool, ui, store, source)
                }
            }
        }
    }
}

@Composable
private fun RunningTool(calls: List<RunningCall>, ui: ProjectUi) {
    GenerationPanel(calls, ui, Modifier.fillMaxWidth())
}

/** What a tool asks before it runs: details for the layers and the objects, the target size of an upscaling. */
@Composable
private fun ToolSetup(tool: ToolPanel, ui: ProjectUi, store: ProjectStore, source: Image) {
    val colors = Kaid.colors
    val s = strings
    var details by remember(tool) { mutableStateOf("") }
    val params = ui.params.forModel(ImageModels.nanoBanana3)
    ProjectImage(store.image(source.file), Modifier.fillMaxWidth().aspectRatio(source.width.toFloat() / source.height.coerceAtLeast(1)), maxSize = 800)
    when (tool.operation) {
        Operation.Upscaling -> {
            val longer = maxOf(source.width, source.height)
            var target by remember(tool) { mutableStateOf(UpscaleSides.entries.firstOrNull { it.value > longer }?.key ?: "4K") }
            FieldLabel(s.targetSize)
            val disabled = buildSet {
                // 8K from an image under 2K would invent too much: the API refuses it (the deviations' file says why).
                if (longer < 2048) add("8K")
                UpscaleSides.forEach { (k, v) -> if (v <= longer) add(k) }
            }
            ChoiceRow(UpscaleSides.keys.toList(), target, { target = it }, fill = true, height = 30.dp, disabled = disabled, disabledHint = s.upscale8kNeeds2k)
            val factor = (UpscaleSides[target] ?: 4096).toDouble() / longer
            Text(
                s.upscaleNote(source.width, source.height, (source.width * factor).toInt(), (source.height * factor).toInt()),
                color = colors.muted, fontSize = 12.sp,
            )
            if (longer < 2048) Text(s.upscale8kNeeds2k, color = colors.faint, fontSize = 11.sp)
            KaidButton(
                s.runUpscale(target),
                onClick = { ui.session.runTool(Action.Upscale(tool.ref.node, source.id, params.copy(imageSize = target))) },
                primary = true,
                enabled = target !in disabled,
            )
        }
        else -> {
            FieldLabel(s.instructions)
            TextInput(details, { details = it }, Modifier.fillMaxWidth(), placeholder = s.instructionsPlaceholder, singleLine = false, minLines = 2)
            if (tool.operation == Operation.Segmentation) Text(s.segmentationHint, color = colors.muted, fontSize = 12.sp)
            KaidButton(
                s.run,
                onClick = {
                    val action = if (tool.operation == Operation.Layers) {
                        Action.Layers(tool.ref.node, source.id, details.trim(), params)
                    } else {
                        Action.Segmentation(tool.ref.node, source.id, details.trim(), params)
                    }
                    ui.session.runTool(action)
                },
                primary = true,
            )
        }
    }
}

/** The label of the button that puts results in the tree: what [Project.place] will do with them. */
private fun acceptLabel(project: Project, result: ToolResult, count: Int, s: app.kaid.ui.Strings): String {
    val node = project[result.node] ?: return s.createNodes(count)
    if (count > 1) return s.createNodes(count)
    return when (project.continuationOf(node, project.position(node.id, result.source)?.image)) {
        Continuation.RootChild -> s.createChild(1)
        Continuation.Append -> s.addToStrip
        Continuation.SiblingBranch -> s.createSiblingBranch
        else -> s.createBranch
    }
}

/** The objects of a segmentation: each a cutout, checked to become a node or a mask. */
@Composable
private fun SegmentationResults(project: Project, result: ToolResult, ui: ProjectUi, store: ProjectStore, source: Image) {
    val colors = Kaid.colors
    val s = strings
    var checked by remember(result) { mutableStateOf(result.images.indices.toSet()) }
    val names = result.images.mapIndexed { i, image -> image.caption?.trim()?.takeIf { it.isNotEmpty() && it.length < 40 } ?: s.objectNumber(i + 1) }
    ResultThoughts(result, store)
    // The image, with the checked objects over it in their colors.
    Box(Modifier.fillMaxWidth().aspectRatio(source.width.toFloat() / source.height.coerceAtLeast(1))) {
        ProjectImage(store.image(source.file), Modifier.fillMaxSize(), maxSize = 800)
        result.images.forEachIndexed { i, image ->
            if (i in checked) {
                val tint = ObjectColors[i % ObjectColors.size].copy(alpha = 0.55f)
                ProjectImage(
                    store.image(image.file), Modifier.fillMaxSize(), maxSize = 800, checkerboard = false,
                    colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(tint, androidx.compose.ui.graphics.BlendMode.SrcIn),
                )
            }
        }
    }
    Column(Modifier.fillMaxWidth().border(1.dp, colors.line, RoundedCornerShape(6.dp))) {
        result.images.forEachIndexed { i, image ->
            val color = ObjectColors[i % ObjectColors.size]
            Row(
                Modifier.fillMaxWidth().clickable { checked = if (i in checked) checked - i else checked + i }.padding(horizontal = 12.dp, vertical = 8.dp),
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
    val chosen = result.images.filterIndexed { i, _ -> i in checked }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        KaidButton(
            acceptLabel(project, result, chosen.size, s),
            onClick = {
                ui.session.acceptResults(chosen, names.filterIndexed { i, _ -> i in checked })?.let { ui.selectTarget(it) }
                ui.toolPanel = null
            },
            primary = true,
            enabled = chosen.isNotEmpty(),
        )
        KaidButton(
            s.useAsMask,
            onClick = {
                ui.initialMask = maskOf(chosen, store, source)
                ui.maskEditor = ImageRef(result.node, result.source)
                ui.session.dismissResults()
                ui.toolPanel = null
            },
            enabled = chosen.isNotEmpty(),
        )
        KaidButton(s.exportPngs, onClick = { exportPngs(chosen, names.filterIndexed { i, _ -> i in checked }, store, ui) }, enabled = chosen.isNotEmpty())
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

/** The layers of a decomposition: each RGBA, full size, shown or not, and put in the tree or exported as a layered SVG. */
@Composable
private fun LayersResults(project: Project, result: ToolResult, ui: ProjectUi, store: ProjectStore) {
    val colors = Kaid.colors
    val s = strings
    var shown by remember(result) { mutableStateOf(result.images.indices.toSet()) }
    val names = result.images.mapIndexed { i, image ->
        image.caption?.trim()?.takeIf { it.isNotEmpty() && it.length < 40 } ?: if (i == 0) s.layerBackground else s.layerNumber(i + 1)
    }
    ResultThoughts(result, store)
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
                IconButton(
                    if (i in shown) Icons.Eye else Icons.EyeOff, s.showHide,
                    onClick = { shown = if (i in shown) shown - i else shown + i },
                )
            }
        }
    }
    val chosen = result.images.filterIndexed { i, _ -> i in shown }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        KaidButton(
            acceptLabel(project, result, chosen.size, s),
            onClick = {
                ui.session.acceptResults(chosen, names.filterIndexed { i, _ -> i in shown })?.let { ui.selectTarget(it) }
                ui.toolPanel = null
            },
            primary = true,
            enabled = chosen.isNotEmpty(),
        )
        KaidButton(s.exportLayeredSvg, onClick = { exportLayeredSvg(chosen, names.filterIndexed { i, _ -> i in shown }, store, ui) }, enabled = chosen.isNotEmpty())
        KaidButton(s.exportPngs, onClick = { exportPngs(chosen, names.filterIndexed { i, _ -> i in shown }, store, ui) }, enabled = chosen.isNotEmpty())
    }
}

/**
 * The thoughts of the call that made [result] (layers, objects), in a box that the user opens: closed at first, the results come first. Nothing when the call
 * brought none (the thoughts were not asked, or not kept).
 */
@Composable
private fun ResultThoughts(result: ToolResult, store: ProjectStore) {
    val colors = Kaid.colors
    val s = strings
    // The images of one call share its thoughts.
    val thoughts = result.images.firstOrNull()?.thoughts.orEmpty().filter { it.text.isNotBlank() || it.image != null }
    if (thoughts.isEmpty()) return
    var open by remember(result) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().background(colors.background, RoundedCornerShape(6.dp)).border(1.dp, colors.line, RoundedCornerShape(6.dp))) {
        Row(
            Modifier.fillMaxWidth().clickable { open = !open }.pointerHoverIcon(PointerIcon.Hand).padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Chevron, colors.muted, 12.dp, Modifier.rotate(if (open) 90f else 0f))
            Spacer(Modifier.width(8.dp))
            Text(s.tabThoughts, fontWeight = FontWeight.SemiBold, color = colors.text, modifier = Modifier.weight(1f))
        }
        if (open) {
            Box(Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, bottom = 10.dp)) { ThoughtList(thoughts, store) }
        }
    }
}

/**
 * Writes each of [images] (layers, objects) as a PNG file of a folder that the user chooses, named after [names] and numbered in their order
 * ("01 Arrière-plan.png"…): layers keep their stacking, the background first, objects the order of their list.
 */
internal fun exportPngs(images: List<Image>, names: List<String>, store: ProjectStore, ui: ProjectUi) {
    val folder = chooseFolder(ui.strings.exportPngs) ?: return
    val used = HashSet<String>()
    val digits = images.size.toString().length.coerceAtLeast(2)
    try {
        images.forEachIndexed { i, image ->
            val number = (i + 1).toString().padStart(digits, '0')
            val name = freeFileName(folder, "$number ${safeFileName(names.getOrElse(i) { "" }, "${i + 1}")}", "png", used)
            val source = store.image(image.file)
            if (image.file.endsWith(".png", ignoreCase = true)) {
                java.nio.file.Files.copy(source, folder.resolve(name))
            } else {
                // An image the model gave in another format is written as a PNG all the same.
                val picture = javax.imageio.ImageIO.read(source.toFile()) ?: error(image.file)
                javax.imageio.ImageIO.write(picture, "png", folder.resolve(name).toFile())
            }
        }
        ui.toast = "✓ ${ui.strings.imagesExported(images.size)}"
    } catch (e: Exception) {
        ui.toast = e.message
    }
}

/** An upscaled image, compared with its source by a slider, and put in the tree. */
@Composable
private fun UpscaleResults(project: Project, result: ToolResult, ui: ProjectUi, store: ProjectStore, source: Image) {
    val colors = Kaid.colors
    val s = strings
    val after = result.images.firstOrNull() ?: return
    var split by remember(result) { mutableFloatStateOf(0.5f) }
    // No thoughts here: an upscale is a task of the API, which refuses any thinkingConfig (ECARTS-API.adoc).
    BeforeAfter(store, source, after, split)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(s.compare, color = colors.text, fontSize = 13.sp)
        Spacer(Modifier.width(10.dp))
        Slider(split, { split = it }, Modifier.weight(1f))
    }
    Text("${source.width} × ${source.height} → ${after.width} × ${after.height}", color = colors.muted, fontSize = 12.sp)
    KaidButton(
        acceptLabel(project, result, 1, s),
        onClick = {
            ui.session.acceptResults(listOf(after), listOf("Upscale ${result.params.imageSize}"))?.let { ui.selectTarget(it) }
            ui.toolPanel = null
        },
        primary = true,
    )
}

/** The design's comparator: the source on the left of [split], the result on its right, with a line between. */
@Composable
internal fun BeforeAfter(store: ProjectStore, before: Image, after: Image, split: Float) {
    val s = strings
    BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(before.width.toFloat() / before.height.coerceAtLeast(1)).clipToBounds()) {
        ProjectImage(store.image(before.file), Modifier.fillMaxSize(), maxSize = 800)
        ProjectImage(
            store.image(after.file),
            Modifier.fillMaxSize().drawWithContent { clipRect(left = size.width * split) { this@drawWithContent.drawContent() } },
            maxSize = 1600,
        )
        Box(Modifier.offset(x = maxWidth * split).width(1.5.dp).fillMaxHeight().background(Color.White))
        Label(s.before, Modifier.align(Alignment.TopStart).padding(8.dp))
        Label(s.after, Modifier.align(Alignment.TopEnd).padding(8.dp))
    }
}

@Composable
private fun Label(text: String, modifier: Modifier) {
    Box(modifier.background(Color(0xD90F1014), RoundedCornerShape(10.dp)).padding(horizontal = 8.dp, vertical = 1.dp)) {
        Text(text, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Writes [layers] as one SVG, a group of an image for each, named, in their order: what an editor opens as layers. */
internal fun exportLayeredSvg(layers: List<Image>, names: List<String>, store: ProjectStore, ui: ProjectUi) {
    val file = chooseSaveFile(ui.strings.exportLayeredSvg, "layers.svg") ?: return
    val width = layers.maxOf { it.width }
    val height = layers.maxOf { it.height }
    val svg = buildString {
        append("""<?xml version="1.0" encoding="UTF-8"?>""").append('\n')
        append("""<svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" width="$width" height="$height" viewBox="0 0 $width $height">""").append('\n')
        layers.forEachIndexed { i, layer ->
            val data = java.util.Base64.getEncoder().encodeToString(java.nio.file.Files.readAllBytes(store.image(layer.file)))
            val name = names.getOrElse(i) { "Layer ${i + 1}" }.replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;")
            append("""  <g id="layer-${i + 1}" inkscape:label="$name" xmlns:inkscape="http://www.inkscape.org/namespaces/inkscape" inkscape:groupmode="layer">""").append('\n')
            append("""    <image width="$width" height="$height" xlink:href="data:image/png;base64,$data"/>""").append('\n')
            append("  </g>\n")
        }
        append("</svg>\n")
    }
    try {
        java.nio.file.Files.writeString(file, svg)
    } catch (e: Exception) {
        ui.toast = e.message
    }
}

