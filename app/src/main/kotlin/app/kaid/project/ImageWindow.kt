package app.kaid.project

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.rememberWindowState
import app.kaid.AppIcon
import app.kaid.core.Image
import app.kaid.core.Node
import app.kaid.core.Project
import app.kaid.core.Tool
import app.kaid.ui.isShortcutPressed
import app.kaid.ui.IconButton
import app.kaid.ui.Icons
import app.kaid.ui.Kaid
import app.kaid.ui.KaidButton
import app.kaid.ui.ModalTo
import app.kaid.ui.rememberImage
import app.kaid.ui.strings
import org.jetbrains.jewel.ui.component.Text
import org.jetbrains.jewel.window.DecoratedWindow
import org.jetbrains.jewel.window.TitleBar
import kotlin.math.pow

/**
 * How an image is shown in a viewport: its [scale] (pixels of the screen for a pixel of the image) and the point of the image at the centre of
 * the viewport ([center], in pixels of the image). It starts at [fit], the whole image in the viewport, and never goes under it nor under its
 * real size, whichever is the smaller ([minScale]: a small image goes down to 100 %), nor over [MAX_SCALE]; a side of the image bigger than the
 * viewport covers it, without an empty margin; a smaller one is centred.
 */
internal class ZoomState(val imageWidth: Int, val imageHeight: Int) {
    var viewport by mutableStateOf(IntSize.Zero)
        private set

    /** Null while the image is fitted: it stays fitted when the viewport changes. */
    private var chosen by mutableStateOf<Float?>(null)

    var center by mutableStateOf(Offset(imageWidth / 2f, imageHeight / 2f))
        private set

    val fit: Float
        get() = if (viewport.width <= 0 || viewport.height <= 0) 1f else minOf(viewport.width.toFloat() / imageWidth, viewport.height.toFloat() / imageHeight)

    /** The whole image, or its real size when it is smaller than the viewport. */
    val minScale: Float get() = minOf(fit, 1f)

    val maxScale: Float get() = maxOf(fit, MAX_SCALE)

    val scale: Float get() = (chosen ?: fit).coerceIn(minScale, maxScale)

    /** Whether the image is bigger than the viewport: it can be moved then. */
    val zoomed: Boolean get() = scale > fit * 1.001f

    /** Whether it is shown whole in the viewport, at [fit]. */
    val fitted: Boolean get() = kotlin.math.abs(scale - fit) <= fit * 0.001f

    fun resize(size: IntSize) {
        viewport = size
        center = clamped(center, scale)
    }

    /** Scales the image by [factor], keeping the point under [at] (in the viewport, its centre by default) where it is. */
    fun zoomBy(factor: Float, at: Offset? = null) = zoomTo(scale * factor, at)

    fun zoomTo(target: Float, at: Offset? = null) {
        val next = target.coerceIn(minScale, maxScale)
        val middle = Offset(viewport.width / 2f, viewport.height / 2f)
        val pointer = at ?: middle
        // The point of the image under the pointer stays under it.
        val under = center + (pointer - middle) / scale
        chosen = if (kotlin.math.abs(next - fit) <= fit * 0.001f) null else next
        center = clamped(under - (pointer - middle) / next, next)
    }

    /** The whole image in the viewport. */
    fun fitToViewport() {
        chosen = null
        center = Offset(imageWidth / 2f, imageHeight / 2f)
    }

    /** Moves the image by [delta], pixels of the viewport: a drag. */
    fun pan(delta: Offset) {
        center = clamped(center - delta / scale, scale)
    }

    /** Where the image's top left corner is in the viewport, and the size it is drawn at. */
    fun placement(): Pair<Offset, Size> {
        val size = Size(imageWidth * scale, imageHeight * scale)
        return Offset(viewport.width / 2f - center.x * scale, viewport.height / 2f - center.y * scale) to size
    }

    private fun clamped(point: Offset, scale: Float): Offset {
        fun axis(value: Float, image: Int, view: Int): Float {
            val half = view / 2f / scale
            return if (image <= half * 2) image / 2f else value.coerceIn(half, image - half)
        }
        return Offset(axis(point.x, imageWidth, viewport.width), axis(point.y, imageHeight, viewport.height))
    }

    companion object {
        /** Eight pixels of the screen for one of the image: enough to see them. */
        const val MAX_SCALE: Float = 8f

        /** The step of a button, a key, or a notch of the wheel. */
        const val STEP: Float = 1.25f
    }
}

/**
 * The selected image alone, in a modal window over the project's [owner] (which `ProjectWindow` disables meanwhile), always maximised: the bar of the actions on it, then the image, which
 * the wheel, the buttons and ⌘+ ⌘- ⌘0 zoom, and a drag moves once it is zoomed. An action closes the window, then acts in the project's (its
 * panel, its composer, the mask editor), except Export. Escape and ⌘W close it.
 */
@Composable
internal fun ImageWindow(ui: ProjectUi, image: Image, owner: java.awt.Window) {
    val s = strings
    val project by ui.session.project.collectAsState()
    val selection = ui.resolve(project)
    val close = { ui.zoomed = null }
    val state = rememberWindowState(placement = WindowPlacement.Maximized)
    // Always maximised: what would make it otherwise makes it maximised again.
    LaunchedEffect(state) { snapshotFlow { state.placement }.collect { if (it != WindowPlacement.Maximized) state.placement = WindowPlacement.Maximized } }
    val zoom = remember(image.id) { ZoomState(image.width.coerceAtLeast(1), image.height.coerceAtLeast(1)) }
    val actions = remember(ui) { ClosingImageActions(WindowImageActions(ui), ui) }
    DecoratedWindow(
        onCloseRequest = close,
        title = imageTitle(selection, s),
        icon = remember { AppIcon.painter() },
        state = state,
        onPreviewKeyEvent = { event -> imageWindowKey(event, zoom, selection, image, actions, close) },
    ) {
        ModalTo(owner, window)
        TitleBar {
            Text(imageTitle(selection, s), fontWeight = FontWeight.SemiBold, modifier = Modifier.align(Alignment.Start).padding(start = 8.dp))
        }
        CompositionLocalProvider(LocalImageActions provides actions) {
            ImageWindowContent(project, selection, image, ui, zoom, actions)
        }
    }
}

/** What the window says it shows: the node and the image of the strip. */
private fun imageTitle(selection: Resolved?, s: app.kaid.ui.Strings): String =
    listOfNotNull(selection?.node?.displayName, selection?.frame?.title).joinToString(" · ").ifEmpty { s.zoomTitle }

/** The keys of the image's window: Escape and ⌘W close it, ⌘+ ⌘- ⌘0 zoom, ⌘E exports, ↩ and M are the variation and the mask, as in the project's. */
private fun imageWindowKey(event: KeyEvent, zoom: ZoomState, selection: Resolved?, image: Image, actions: ImageActions, close: () -> Unit): Boolean {
    if (event.type != KeyEventType.KeyDown) return false
    val node = selection?.node
    return when {
        event.key == Key.Escape || (event.isShortcutPressed && event.key == Key.W) -> { close(); true }
        event.isShortcutPressed && (event.key == Key.Equals || event.key == Key.Plus) -> { zoom.zoomBy(ZoomState.STEP); true }
        event.isShortcutPressed && event.key == Key.Minus -> { zoom.zoomBy(1 / ZoomState.STEP); true }
        event.isShortcutPressed && event.key == Key.Zero -> { zoom.fitToViewport(); true }
        event.isShortcutPressed && event.key == Key.E && !event.isShiftPressed -> { actions.export(image); true }
        event.isShortcutPressed -> false
        node != null && event.key == Key.Enter -> { actions.tool(Tool.Variation, node, image); true }
        node != null && event.key == Key.M -> { actions.tool(Tool.MaskEdit, node, image); true }
        else -> false
    }
}

/** The actions of the project's window, which first close the image's: they go on there. Export stays. */
internal class ClosingImageActions(private val actions: ImageActions, private val ui: ProjectUi) : ImageActions by actions {
    override fun tool(tool: Tool, node: Node, image: Image) {
        ui.zoomed = null
        actions.tool(tool, node, image)
    }
}

/** The image's window under its title bar: the bar of the actions, the image, and the zoom's buttons over it. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun ImageWindowContent(project: Project, selection: Resolved?, image: Image, ui: ProjectUi, zoom: ZoomState, actions: ImageActions) {
    val colors = Kaid.colors
    val s = strings
    // A sharp image to zoom in; a smaller one, quicker to decode, until it is there.
    val path = ui.session.store.image(image.file)
    val preview = rememberImage(path, 2048)
    val full = rememberImage(path)
    Column(Modifier.fillMaxSize().background(colors.background)) {
        // Its actions close it and go on in the project's window: none ends there.
        if (selection != null) ActionBar(project, selection, ui, actions, toggles = false)
        Box(
            // The zoomed image stays in its place, under the bar of the actions.
            Modifier.weight(1f).fillMaxWidth().clipToBounds().background(Color(0xFF0A0B0E))
                .onSizeChanged { zoom.resize(it) }
                // The wheel zooms where the pointer is; a drag moves the zoomed image.
                .onPointerEvent(PointerEventType.Scroll) { event ->
                    val change = event.changes.first()
                    val delta = change.scrollDelta.y
                    if (delta != 0f) zoom.zoomBy(ZoomState.STEP.pow(-delta), change.position)
                }
                .pointerInput(zoom) { detectDragGestures { change, drag -> change.consume(); zoom.pan(drag) } }
                .semantics { contentDescription = s.zoomTitle },
        ) {
            val bitmap = full ?: preview
            Canvas(Modifier.fillMaxSize()) {
                val (topLeft, size) = zoom.placement()
                if (bitmap != null) {
                    if (bitmap.hasAlpha) checkerboard(topLeft, size)
                    drawImage(
                        bitmap,
                        dstOffset = IntOffset(topLeft.x.toInt(), topLeft.y.toInt()),
                        dstSize = IntSize(size.width.toInt(), size.height.toInt()),
                        // Its pixels, sharp, once they are bigger than the screen's.
                        filterQuality = if (zoom.scale * image.width / bitmap.width >= 2f) FilterQuality.None else FilterQuality.High,
                    )
                }
            }
            // Over the image's dark background, in either theme: the dark theme's colors, so that its buttons are light on dark.
            CompositionLocalProvider(app.kaid.ui.LocalKaidColors provides app.kaid.ui.KaidColors.Dark) {
                ZoomBar(zoom, Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp))
            }
        }
    }
}

/** The grey squares under a transparent image (a layer, an object), where it is in the viewport only: a zoomed image is far bigger. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.checkerboard(topLeft: Offset, imageSize: Size, square: Float = 8f) {
    val left = maxOf(0f, topLeft.x)
    val top = maxOf(0f, topLeft.y)
    val right = minOf(size.width, topLeft.x + imageSize.width)
    val bottom = minOf(size.height, topLeft.y + imageSize.height)
    if (right <= left || bottom <= top) return
    drawRect(Color(0xFF9A9CA3), Offset(left, top), Size(right - left, bottom - top))
    val light = Color(0xFFC9CBD1)
    var row = 0
    var y = top
    while (y < bottom) {
        var x = left + if (row % 2 == 0) 0f else square
        while (x < right) {
            drawRect(light, Offset(x, y), Size(minOf(square, right - x), minOf(square, bottom - y)))
            x += square * 2
        }
        y += square
        row++
    }
}

/** The zoom's buttons: smaller, the scale (a click: the real size), bigger, and the whole image. */
@Composable
private fun ZoomBar(zoom: ZoomState, modifier: Modifier) {
    val s = strings
    Row(
        modifier.background(Color(0xE61E1F22), RoundedCornerShape(8.dp)).border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(8.dp))
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        IconButton(Icons.Minus, s.zoomOut, onClick = { zoom.zoomBy(1 / ZoomState.STEP) }, enabled = zoom.scale > zoom.minScale * 1.001f, tint = Color.White, shortcut = "⌘-")
        Text("${(zoom.scale * 100).toInt()} %", color = Color.White, fontSize = 12.sp, modifier = Modifier.widthIn(min = 48.dp).padding(horizontal = 4.dp))
        IconButton(Icons.Plus, s.zoomIn, onClick = { zoom.zoomBy(ZoomState.STEP) }, enabled = zoom.scale < zoom.maxScale * 0.999f, tint = Color.White, shortcut = "⌘+")
        Spacer(Modifier.width(4.dp))
        KaidButton(s.zoomFit, onClick = { zoom.fitToViewport() }, enabled = !zoom.fitted, height = 26.dp, fontSize = 12.sp, shortcut = "⌘0")
        KaidButton(s.zoomActual, onClick = { zoom.zoomTo(1f) }, height = 26.dp, fontSize = 12.sp)
    }
}
