package app.kaid.mask

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberWindowState
import androidx.compose.ui.platform.testTag
import app.kaid.core.Action
import app.kaid.core.Image
import app.kaid.core.ImageModels
import app.kaid.core.Params
import app.kaid.core.gemini.GeminiException
import app.kaid.core.maskSize
import app.kaid.core.position
import app.kaid.project.ImageRef
import app.kaid.project.ProjectUi
import app.kaid.ui.IconButton
import app.kaid.ui.Icons
import app.kaid.ui.ImageCache
import app.kaid.ui.Kaid
import app.kaid.ui.KaidButton
import app.kaid.ui.Pills
import app.kaid.ui.Spinner
import app.kaid.ui.strings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.jewel.ui.component.Slider
import org.jetbrains.jewel.ui.component.Text
import java.awt.image.BufferedImage

/** What the mask editor edits: the image, decoded at the editor's working size, and its selections. */
internal class MaskEditorState(val source: Image, val picture: BufferedImage, val model: MaskModel) {
    val bitmap: ImageBitmap = picture.toComposeImageBitmap()
    var tool by mutableStateOf(MaskTool.Brush)
    var add by mutableStateOf(true)
    var binaryView by mutableStateOf(false)
    var brushSize by mutableFloatStateOf(48f)
    var hardness by mutableFloatStateOf(0.8f)
    var zoom by mutableFloatStateOf(1f)
    var pan by mutableStateOf(Offset.Zero)
    var finding by mutableStateOf(false)

    /** Whether the composer's prompt has the focus: the keys are its letters then, not the tools'. */
    var typing by mutableStateOf(false)

    /** Whether Space is held: a drag moves the image then. */
    var spaceDown by mutableStateOf(false)
    var message by mutableStateOf<String?>(null)
}

/**
 * The mask of a mask edit on the image [ref] of the project of [ui], at the editor's working size, with the mask it starts with
 * ([ProjectUi.initialMask], which it takes); null when the image cannot be read.
 */
internal suspend fun loadMask(ui: ProjectUi, ref: ImageRef): MaskEditorState? {
    val source = ui.session.project.value.position(ref.node, ref.image)?.image ?: return null
    val initial = ui.initialMask
    ui.initialMask = null
    return withContext(Dispatchers.IO) {
        val full = ImageCache.read(ui.session.store.image(source.file)) ?: return@withContext null
        val (w, h) = maskSize(full.width, full.height)
        val picture = resized(full, w, h)
        val model = MaskModel(picture.width, picture.height)
        initial?.let { model.addMask(it) }
        MaskEditorState(source.copy(width = full.width, height = full.height), picture, model)
    }
}

/**
 * Starts the mask edit of [editor] on the image [ref]: the mask, white where it is selected, at the size of the image (or of the 2K budget,
 * with the image made as small, see [maskSize]), written in the project for the frame to keep, and its versions in parallel.
 */
internal suspend fun applyMask(editor: MaskEditorState, ui: ProjectUi, ref: ImageRef, params: Params, prompt: String, versions: Int): Boolean {
    val (w, h) = maskSize(editor.source.width, editor.source.height)
    val (mask, base) = withContext(Dispatchers.Default) {
        val mask = pngBytes(editor.model.binaryMask(w, h))
        // The image is sent at the mask's size when it is over the 2K budget of pixels; as it is otherwise.
        val base = if (w != editor.source.width || h != editor.source.height) pngBytes(resized(editor.picture, w, h)) else null
        mask to base
    }
    val name = ui.session.writeFile(mask)
    return ui.start(Action.MaskEdit(ref.node, ref.image, prompt.trim(), params, mask, base), versions, mask = name)
}

/**
 * The mask's keys, in the project's window while a mask edit is set up: B, R, O, L, the tools; X, add or subtract; ⌘Z, ⌘⇧Z; ⌘= and ⌘-, the zoom;
 * Space and a drag move the image; Escape ends the mask edit ([onClose]).
 */
internal fun maskKeys(editor: MaskEditorState, down: Boolean, key: Key, meta: Boolean, shift: Boolean, onClose: () -> Unit): Boolean {
    if (key == Key.Spacebar && !editor.typing) {
        editor.spaceDown = down
        return true
    }
    if (!down) return false
    val model = editor.model
    return when {
        meta && key == Key.Z && shift -> { model.redo(); true }
        meta && key == Key.Z -> { model.undo(); true }
        meta && (key == Key.Equals || key == Key.Plus) -> { editor.zoom = (editor.zoom * 1.25f).coerceAtMost(8f); true }
        meta && key == Key.Minus -> { editor.zoom = (editor.zoom / 1.25f).coerceAtLeast(0.25f); true }
        meta && key == Key.Zero -> { editor.zoom = 1f; editor.pan = Offset.Zero; true }
        key == Key.Escape -> { onClose(); true }
        editor.typing -> false
        key == Key.B -> { editor.tool = MaskTool.Brush; true }
        key == Key.R -> { editor.tool = MaskTool.Rectangle; true }
        key == Key.O -> { editor.tool = MaskTool.Ellipse; true }
        key == Key.L -> { editor.tool = MaskTool.Lasso; true }
        key == Key.X -> { editor.add = !editor.add; true }
        else -> false
    }
}

/** Asks Nano Banana 3 for the object under ([x], [y]) (marked in red on a copy of the image) and adds its cutout to the current selection. */
internal fun findObject(editor: MaskEditorState, ui: ProjectUi, ref: ImageRef, params: Params, x: Float, y: Float, scope: kotlinx.coroutines.CoroutineScope) {
    if (editor.finding) return
    editor.finding = true
    editor.message = null
    scope.launch {
        try {
            val marked = withContext(Dispatchers.Default) {
                val copy = BufferedImage(editor.picture.width, editor.picture.height, BufferedImage.TYPE_INT_RGB)
                val g = copy.createGraphics()
                g.drawImage(editor.picture, 0, 0, null)
                g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON)
                g.color = java.awt.Color.RED
                val r = maxOf(editor.picture.width, editor.picture.height) / 40f
                g.stroke = java.awt.BasicStroke(r / 3)
                g.draw(java.awt.geom.Ellipse2D.Float(x - r, y - r, r * 2, r * 2))
                g.dispose()
                pngBytes(copy)
            }
            val nb3 = params.forModel(ImageModels.nanoBanana3).copy(includeThoughts = false, thinkingLevel = ui.segmentationThinking)
            val images = ui.session.runOnce(Action.Segmentation(ref.node, ref.image, "", nb3, marked = marked))
            val cut = images.firstOrNull() ?: throw GeminiException.NoImage(null, null)
            val mask = withContext(Dispatchers.IO) {
                val cutout = ImageCache.read(ui.session.store.image(cut.file)) ?: return@withContext null
                val mask = BufferedImage(cutout.width, cutout.height, BufferedImage.TYPE_BYTE_GRAY)
                for (yy in 0 until cutout.height) for (xx in 0 until cutout.width) {
                    if ((cutout.getRGB(xx, yy) ushr 24) > 127) mask.raster.setSample(xx, yy, 0, 255)
                }
                mask
            }
            if (mask != null) {
                editor.model.checkpoint()
                editor.model.addMask(mask)
                editor.message = ui.strings.objectFound(cut.caption?.trim()?.take(40) ?: ui.strings.objectNumber(1))
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            editor.message = e.message ?: e.toString()
        } finally {
            editor.finding = false
        }
    }
}

/** The tag of the mask's canvas, for the tests that paint on it. */
internal const val MASK_CANVAS = "mask-canvas"

/** The tag of the stage of a mask edit, for the tests. */
internal const val MASK_STAGE = "mask-stage"

/**
 * The stage of a mask edit, in the project's window: the tools on the left, the options of the mask and its selections over the image, the image
 * and what is painted on it, and under it its size, the zoom and undo. The prompt and Apply are the composer's.
 */
@Composable
internal fun MaskStage(
    editor: MaskEditorState,
    params: Params,
    objectThinking: String,
    onObjectThinking: (String) -> Unit,
    onFindObject: (Float, Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Kaid.colors
    val s = strings
    val model = ImageModels.of(params.model)
    Row(modifier.fillMaxWidth().background(colors.background).testTag(MASK_STAGE)) {
        // The tools.
        Column(Modifier.width(52.dp).fillMaxHeight().background(colors.panel).padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val tools = listOf(
                Triple(MaskTool.Brush, Icons.Brush, s.brush),
                Triple(MaskTool.Rectangle, Icons.Rectangle, s.rectangle), Triple(MaskTool.Ellipse, Icons.Ellipse, s.ellipse),
                Triple(MaskTool.Lasso, Icons.Lasso, s.lasso), Triple(MaskTool.Object, Icons.ObjectClick, s.objectClick),
            )
            // The keys of maskKeys.
            val keys = mapOf(MaskTool.Brush to "B", MaskTool.Rectangle to "R", MaskTool.Ellipse to "O", MaskTool.Lasso to "L")
            for ((tool, icon, label) in tools) {
                val offered = tool != MaskTool.Object || model.offers(app.kaid.core.Tool.Segmentation)
                IconButton(
                    icon, if (offered) label else s.modelRequired(ImageModels.nanoBanana3.label), onClick = { editor.tool = tool },
                    size = 36.dp, iconSize = 20.dp, selected = editor.tool == tool, enabled = offered, shortcut = keys[tool],
                )
            }
        }
        Box(Modifier.width(1.dp).fillMaxHeight().background(colors.separator))
        Column(Modifier.weight(1f).fillMaxHeight()) {
            MaskOptions(editor, objectThinking, onObjectThinking)
            MaskCanvas(editor, onFindObject, Modifier.weight(1f).fillMaxWidth().testTag(MASK_CANVAS))
            Row(Modifier.fillMaxWidth().height(34.dp).background(colors.panel).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Text("${editor.source.width} × ${editor.source.height} px", color = colors.muted, fontSize = 12.sp)
                Text(s.zoom((editor.zoom * 100).toInt()), color = colors.muted, fontSize = 12.sp)
                Text(if (editor.tool == MaskTool.Object) s.clickAnObject else s.panHint, color = colors.muted, fontSize = 12.sp, maxLines = 1)
                if (editor.finding) {
                    Spinner(14.dp)
                    Text(s.findingObject, color = colors.muted, fontSize = 12.sp)
                }
                editor.message?.let { Text(it, color = colors.muted, fontSize = 12.sp, maxLines = 1) }
                Spacer(Modifier.weight(1f))
                IconButton(Icons.Undo, s.undo, onClick = { editor.model.undo() }, enabled = editor.model.canUndo, shortcut = "⌘Z")
                IconButton(Icons.Redo, s.redo, onClick = { editor.model.redo() }, enabled = editor.model.canRedo, shortcut = "⌘⇧Z")
            }
        }
    }
}

/**
 * The options of the mask, over its image: add or subtract, invert, clear, the view; then its selections, each with its eye and its menu (deleted,
 * unless it is the only one), and the settings of the tool chosen (the brush's size and hardness, the object tool's thinking level).
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun MaskOptions(editor: MaskEditorState, objectThinking: String, onObjectThinking: (String) -> Unit) {
    val colors = Kaid.colors
    val s = strings
    val model = editor.model
    Column(Modifier.fillMaxWidth().background(colors.panel).padding(horizontal = 12.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Pills(listOf(true, false), editor.add, { editor.add = it }, label = { if (it) s.add else s.subtract }, shortcut = "X")
            KaidButton(s.invertSelection, onClick = { editor.model.checkpoint(); editor.model.invert() })
            KaidButton(s.clearAll, onClick = { editor.model.selections.forEachIndexed { i, _ -> editor.model.current = i; editor.model.checkpoint() }; editor.model.clearAll() })
            Pills(listOf(false, true), editor.binaryView, { editor.binaryView = it }, label = { if (it) s.viewBinaryMask else s.viewImageAndMask })
        }
        androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            model.selections.forEachIndexed { index, selection ->
                var menuAt by remember { mutableStateOf<androidx.compose.ui.unit.IntOffset?>(null) }
                val shape = RoundedCornerShape(4.dp)
                Row(
                    Modifier.height(28.dp)
                        .background(if (index == model.current) colors.selection else colors.background, shape)
                        .border(1.dp, if (index == model.current) app.kaid.ui.KaidColors.Accent else colors.line, shape)
                        .clickable { model.current = index }
                        // Its menu: deleted, when it is not the only one.
                        .onPointerEvent(androidx.compose.ui.input.pointer.PointerEventType.Press) { event ->
                            if (event.button == androidx.compose.ui.input.pointer.PointerButton.Secondary && model.selections.size > 1) {
                                val p = event.changes.first().position
                                menuAt = androidx.compose.ui.unit.IntOffset(p.x.toInt(), p.y.toInt())
                            }
                        }
                        .padding(start = 8.dp, end = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    menuAt?.let { offset ->
                        app.kaid.ui.KaidMenu(
                            app.kaid.ui.menu { action(s.deleteSelection, danger = true) { model.removeSelection(index) } },
                            onDismiss = { menuAt = null },
                            offset = offset,
                        )
                    }
                    Box(Modifier.size(10.dp).background(Color(selection.color.rgb), RoundedCornerShape(2.dp)))
                    Spacer(Modifier.width(6.dp))
                    Text(s.selectionName(selection.number), fontWeight = FontWeight.SemiBold, color = colors.text, fontSize = 12.sp)
                    IconButton(if (selection.visible) Icons.Eye else Icons.EyeOff, s.showHide, onClick = { selection.visible = !selection.visible }, size = 24.dp, iconSize = 14.dp)
                }
            }
            KaidButton("+ " + s.newSelection, onClick = { model.addSelection() }, height = 28.dp, fontSize = 12.sp)
            Spacer(Modifier.width(10.dp))
            // The settings of the tool chosen, its own.
            if (editor.tool == MaskTool.Brush) {
                SliderRow(s.brushSize, editor.brushSize, 4f..256f, { editor.brushSize = it }, "${editor.brushSize.toInt()} px")
                SliderRow(s.hardness, editor.hardness, 0f..1f, { editor.hardness = it }, "${(editor.hardness * 100).toInt()} %")
            }
            if (editor.tool == MaskTool.Object) {
                Text(s.thinkingLevel, color = colors.muted, fontSize = 12.sp)
                app.kaid.ui.ChoiceRow(ImageModels.nanoBanana3.thinkingLevels, objectThinking, onObjectThinking, height = 26.dp)
            }
        }
    }
}

/** The image, its selections over it (or the binary mask alone), the brush's circle, and what the pointer draws. Space and a drag move it. */
@Composable
private fun MaskCanvas(editor: MaskEditorState, onFindObject: (Float, Float) -> Unit, modifier: Modifier) {
    val colors = Kaid.colors
    val model = editor.model
    var size by remember { mutableStateOf(IntSize.Zero) }
    var hover by remember { mutableStateOf<Offset?>(null) }
    var dragStart by remember { mutableStateOf<Offset?>(null) }
    var dragNow by remember { mutableStateOf<Offset?>(null) }
    var lasso by remember { mutableStateOf<List<Offset>>(emptyList()) }
    val spaceDown = editor.spaceDown
    // Each selection's picture is made again only when its pixels change: a stroke changes one.
    val overlays = model.selections.filter { it.visible }.map { selection -> key(selection) { remember(selection.revision) { selection.bitmap() } } }
    val w = model.width.toFloat()
    val h = model.height.toFloat()
    val fit = if (size.width == 0) 1f else minOf((size.width - 48f) / w, (size.height - 48f) / h).coerceAtLeast(0.01f)
    val scale = fit * editor.zoom
    val origin = Offset((size.width - w * scale) / 2f, (size.height - h * scale) / 2f) + editor.pan
    // Read by the pointer's loop, which is not started again when they change (a drag would be lost).
    val latestScale by rememberUpdatedState(scale)
    val latestOrigin by rememberUpdatedState(origin)
    fun toImage(p: Offset) = Offset((p.x - latestOrigin.x) / latestScale, (p.y - latestOrigin.y) / latestScale)
    Box(
        modifier
            .background(colors.stage)
            .onSizeChanged { size = it }
            .onPointerEvent(PointerEventType.Move) { hover = it.changes.first().position }
            .onPointerEvent(PointerEventType.Exit) { hover = null }
            .onPointerEvent(PointerEventType.Scroll) { event ->
                if (event.keyboardModifiers.isMetaPressed) {
                    val delta = event.changes.first().scrollDelta.y
                    editor.zoom = (editor.zoom * if (delta < 0) 1.1f else 1 / 1.1f).coerceIn(0.25f, 8f)
                } else {
                    editor.pan -= event.changes.first().scrollDelta * 20f
                }
            }
            .pointerInput(editor) {
                awaitPointerEventScope {
                    while (true) {
                        val down = awaitPointerEvent()
                        val change = down.changes.first()
                        if (!change.pressed) continue
                        val start = change.position
                        val panning = editor.spaceDown
                        val tool = editor.tool
                        if (tool == MaskTool.Object && !panning) {
                            val p = toImage(start)
                            if (p.x in 0f..w && p.y in 0f..h) onFindObject(p.x, p.y)
                            continue
                        }
                        val add = editor.add
                        if (!panning) model.checkpoint()
                        var last = start
                        dragStart = start
                        dragNow = start
                        lasso = listOf(start)
                        if (!panning && tool == MaskTool.Brush) {
                            val p = toImage(start)
                            model.dab(p.x, p.y, editor.brushSize, editor.hardness, add)
                        }
                        while (true) {
                            val event = awaitPointerEvent()
                            val c = event.changes.first()
                            hover = c.position
                            if (!c.pressed) break
                            if (panning) {
                                editor.pan += c.position - last
                            } else {
                                when (tool) {
                                    MaskTool.Brush -> {
                                        val a = toImage(last)
                                        val b = toImage(c.position)
                                        model.stroke(a.x, a.y, b.x, b.y, editor.brushSize, editor.hardness, add)
                                    }
                                    MaskTool.Lasso -> lasso = lasso + c.position
                                    else -> dragNow = c.position
                                }
                            }
                            last = c.position
                            c.consume()
                        }
                        if (!panning) {
                            when (tool) {
                                MaskTool.Rectangle, MaskTool.Ellipse -> {
                                    val a = toImage(start)
                                    val b = toImage(last)
                                    model.shape(tool, a.x, a.y, b.x, b.y, add)
                                }
                                MaskTool.Lasso -> model.lasso(lasso.map { toImage(it).let { p -> p.x to p.y } }, add)
                                else -> Unit
                            }
                        }
                        dragStart = null
                        dragNow = null
                        lasso = emptyList()
                    }
                }
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val dst = androidx.compose.ui.unit.IntOffset(origin.x.toInt(), origin.y.toInt())
            val dstSize = androidx.compose.ui.unit.IntSize((w * scale).toInt(), (h * scale).toInt())
            if (editor.binaryView) {
                drawRect(Color.Black, Offset(dst.x.toFloat(), dst.y.toFloat()), Size(dstSize.width.toFloat(), dstSize.height.toFloat()))
                for (overlay in overlays) {
                    drawImage(overlay, dstOffset = dst, dstSize = dstSize, colorFilter = ColorFilter.tint(Color.White, BlendMode.SrcIn), filterQuality = FilterQuality.Low)
                }
            } else {
                drawImage(editor.bitmap, dstOffset = dst, dstSize = dstSize, filterQuality = FilterQuality.Medium)
                for (overlay in overlays) drawImage(overlay, dstOffset = dst, dstSize = dstSize, alpha = 0.5f, filterQuality = FilterQuality.Low)
            }
            val start = dragStart
            val now = dragNow
            if (start != null && now != null && (editor.tool == MaskTool.Rectangle || editor.tool == MaskTool.Ellipse) && !spaceDown) {
                val topLeft = Offset(minOf(start.x, now.x), minOf(start.y, now.y))
                val box = Size(kotlin.math.abs(now.x - start.x), kotlin.math.abs(now.y - start.y))
                val dash = Stroke(1.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 4f)))
                if (editor.tool == MaskTool.Ellipse) drawOval(Color.White, topLeft, box, style = dash) else drawRect(Color.White, topLeft, box, style = dash)
            }
            if (lasso.size > 1) {
                for (i in 1 until lasso.size) drawLine(Color.White, lasso[i - 1], lasso[i], strokeWidth = 1.5f)
            }
            val pointer = hover
            if (pointer != null && editor.tool == MaskTool.Brush && !spaceDown) {
                val radius = editor.brushSize / 2 * scale
                drawCircle(Color.Black, radius + 1f, pointer, style = Stroke(1f))
                drawCircle(Color.White, radius, pointer, style = Stroke(1.5f))
            }
        }
    }
}

@Composable
private fun SliderRow(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit, shown: String) {
    val colors = Kaid.colors
    // Of its own width, in the options' row that wraps.
    Row(Modifier.width(250.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = colors.muted, fontSize = 12.sp, modifier = Modifier.padding(end = 8.dp))
        Slider(value, onChange, Modifier.weight(1f), valueRange = range)
        Spacer(Modifier.width(8.dp))
        Text(shown, color = colors.text, fontFamily = FontFamily.Monospace, fontSize = 12.sp, modifier = Modifier.width(50.dp))
    }
}
