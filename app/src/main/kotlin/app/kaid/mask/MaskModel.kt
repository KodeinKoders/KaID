package app.kaid.mask

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asComposeImageBitmap
import java.awt.AlphaComposite
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Graphics2D
import java.awt.RadialGradientPaint
import java.awt.RenderingHints
import java.awt.geom.Ellipse2D
import java.awt.geom.Path2D
import java.awt.geom.Rectangle2D
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

/** The tools of the mask editor. */
internal enum class MaskTool { Brush, Rectangle, Ellipse, Lasso, Object }

/** One of the colored selections: what it covers, at the editor's working size, in its color. */
internal class Selection(val number: Int, val color: Color, val pixels: BufferedImage) {
    var visible by mutableStateOf(true)

    /** Incremented at each change of its pixels: its picture on the screen is made again only then ([bitmap]). */
    var revision by mutableIntStateOf(0)
        internal set

    /** Its pixels, `0xAARRGGBB`, which the drawing writes in: read them without a copy. */
    val data: IntArray get() = (pixels.raster.dataBuffer as java.awt.image.DataBufferInt).data

    /** Its pixels as a picture for Compose, copied in one go (`toComposeImageBitmap` converts them one by one, several times slower). */
    fun bitmap(): androidx.compose.ui.graphics.ImageBitmap {
        val bytes = java.nio.ByteBuffer.allocate(data.size * 4).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        bytes.asIntBuffer().put(data)
        val bitmap = org.jetbrains.skia.Bitmap()
        bitmap.allocPixels(org.jetbrains.skia.ImageInfo(pixels.width, pixels.height, org.jetbrains.skia.ColorType.BGRA_8888, org.jetbrains.skia.ColorAlphaType.UNPREMUL))
        bitmap.installPixels(bytes.array())
        bitmap.setImmutable()
        return bitmap.asComposeImageBitmap()
    }
}

/** The colors of the selections, in turn: the design's red and amber first. */
internal val SelectionColors = listOf(
    Color(0xE5, 0x48, 0x4D), Color(0xF0, 0xA0, 0x30), Color(0x3F, 0xB8, 0xC9), Color(0xB1, 0x6C, 0xE8), Color(0x5F, 0xB8, 0x65),
)

/**
 * The selections of the mask editor, at a working size ([width] × [height]: the image's, or less for a big one), and what can be done to them: a
 * stroke of the brush (adding or subtracting), a shape, a lasso, an inversion, all undone and redone. The mask sent to the model is their union, white
 * where something is selected ([binaryMask]).
 */
internal class MaskModel(val width: Int, val height: Int) {
    val selections = mutableStateListOf<Selection>()
    var current by mutableIntStateOf(0)

    /** Incremented at each change: what reads every selection (the preview, Apply) reads it. */
    var revision by mutableIntStateOf(0)
        private set

    private fun changed(selection: Selection = this.selection) {
        selection.revision++
        revision++
    }

    private val undo = ArrayDeque<Pair<Int, BufferedImage>>()
    private val redo = ArrayDeque<Pair<Int, BufferedImage>>()
    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set

    init {
        addSelection()
    }

    /** A new, empty selection in the next color, which becomes the current one. */
    fun addSelection() {
        val number = (selections.maxOfOrNull { it.number } ?: 0) + 1
        selections += Selection(number, SelectionColors[(number - 1) % SelectionColors.size], BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB))
        current = selections.lastIndex
        revision++
    }

    /**
     * Deletes the selection [index], unless it is the only one. What undoes its strokes goes with it; the others' undo stays on them, whose
     * indexes move down.
     */
    fun removeSelection(index: Int) {
        if (selections.size < 2 || index !in selections.indices) return
        selections.removeAt(index)
        for (stack in listOf(undo, redo)) {
            val kept = stack.filter { it.first != index }.map { (i, pixels) -> (if (i > index) i - 1 else i) to pixels }
            stack.clear()
            stack.addAll(kept)
        }
        canUndo = undo.isNotEmpty()
        canRedo = redo.isNotEmpty()
        current = when {
            current > index -> current - 1
            current == index -> index.coerceAtMost(selections.lastIndex)
            else -> current
        }
        revision++
    }

    val selection: Selection get() = selections[current.coerceIn(0, selections.lastIndex)]

    /** Keeps the current selection as it is, to undo what follows. */
    fun checkpoint() {
        undo.addLast(current to copy(selection.pixels))
        if (undo.size > MAX_UNDO) undo.removeFirst()
        redo.clear()
        canUndo = true
        canRedo = false
    }

    fun undo() = swap(undo, redo)

    fun redo() = swap(redo, undo)

    private fun swap(from: ArrayDeque<Pair<Int, BufferedImage>>, to: ArrayDeque<Pair<Int, BufferedImage>>) {
        val (index, pixels) = from.removeLastOrNull() ?: return
        val selection = selections.getOrNull(index) ?: return
        to.addLast(index to copy(selection.pixels))
        val g = selection.pixels.createGraphics()
        g.composite = AlphaComposite.Src
        g.drawImage(pixels, 0, 0, null)
        g.dispose()
        current = index
        canUndo = undo.isNotEmpty()
        canRedo = redo.isNotEmpty()
        changed(selection)
    }

    private fun graphics(add: Boolean): Graphics2D {
        val g = selection.pixels.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        if (add) {
            g.composite = AlphaComposite.SrcOver
            g.color = selection.color
        } else {
            g.composite = AlphaComposite.DstOut
            g.color = Color.BLACK
        }
        return g
    }

    /**
     * A dab of the brush at ([x], [y]), [size] wide: hard to [hardness] of its radius, then fading. A stroke is dabs along the pointer's path
     * ([stroke]).
     */
    fun dab(x: Float, y: Float, size: Float, hardness: Float, add: Boolean) {
        val g = graphics(add)
        val radius = (size / 2).coerceAtLeast(0.5f)
        val base = if (add) selection.color else Color.BLACK
        if (hardness >= 0.99f) {
            g.fill(Ellipse2D.Float(x - radius, y - radius, radius * 2, radius * 2))
        } else {
            val solid = Color(base.red, base.green, base.blue, 255)
            val clear = Color(base.red, base.green, base.blue, 0)
            g.paint = RadialGradientPaint(x, y, radius, floatArrayOf(hardness.coerceIn(0f, 0.98f), 1f), arrayOf(solid, clear))
            g.fill(Ellipse2D.Float(x - radius, y - radius, radius * 2, radius * 2))
        }
        g.dispose()
        changed()
    }

    /** Dabs from ([x0], [y0]) to ([x1], [y1]), close enough to make a line. */
    fun stroke(x0: Float, y0: Float, x1: Float, y1: Float, size: Float, hardness: Float, add: Boolean) {
        if (hardness >= 0.99f) {
            val g = graphics(add)
            g.stroke = BasicStroke(size, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            g.draw(java.awt.geom.Line2D.Float(x0, y0, x1, y1))
            g.dispose()
            changed()
            return
        }
        val distance = kotlin.math.hypot(x1 - x0, y1 - y0)
        val step = (size / 6).coerceAtLeast(1f)
        val count = (distance / step).toInt().coerceAtLeast(1)
        for (i in 1..count) {
            val t = i.toFloat() / count
            dab(x0 + (x1 - x0) * t, y0 + (y1 - y0) * t, size, hardness, add)
        }
    }

    /** Fills the rectangle or the ellipse from ([x0], [y0]) to ([x1], [y1]). */
    fun shape(tool: MaskTool, x0: Float, y0: Float, x1: Float, y1: Float, add: Boolean) {
        val left = minOf(x0, x1)
        val top = minOf(y0, y1)
        val w = kotlin.math.abs(x1 - x0)
        val h = kotlin.math.abs(y1 - y0)
        val g = graphics(add)
        g.fill(if (tool == MaskTool.Ellipse) Ellipse2D.Float(left, top, w, h) else Rectangle2D.Float(left, top, w, h))
        g.dispose()
        changed()
    }

    /** Fills the polygon of the lasso's [points]. */
    fun lasso(points: List<Pair<Float, Float>>, add: Boolean) {
        if (points.size < 3) return
        val path = Path2D.Float()
        path.moveTo(points[0].first, points[0].second)
        for ((x, y) in points.drop(1)) path.lineTo(x, y)
        path.closePath()
        val g = graphics(add)
        g.fill(path)
        g.dispose()
        changed()
    }

    /** Adds the white of [mask] (any size: it is scaled to the working one) to the current selection. */
    fun addMask(mask: BufferedImage) {
        val scaled = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
        scaled.createGraphics().apply {
            setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
            drawImage(mask, 0, 0, width, height, null)
            dispose()
        }
        val color = (selection.color.rgb and 0xFFFFFF) or (0xFF shl 24)
        val data = selection.data
        val mask = (scaled.raster.dataBuffer as java.awt.image.DataBufferInt).data
        for (i in data.indices) if ((mask[i] and 0xFF) > 127) data[i] = color
        changed()
    }

    /** The current selection inverted: what it covered is free, and the rest is covered. */
    fun invert() {
        val color = selection.color.rgb and 0xFFFFFF
        val data = selection.data
        for (i in data.indices) data[i] = color or ((255 - (data[i] ushr 24)) shl 24)
        changed()
    }

    /** Clears every selection. */
    fun clearAll() {
        for (selection in selections) {
            java.util.Arrays.fill(selection.data, 0)
            selection.revision++
        }
        revision++
    }

    /** Whether nothing is selected. */
    fun isEmpty(): Boolean = selections.none { selection -> selection.data.any { (it ushr 24) > 127 } }

    /** The union of the selections, at [outWidth] × [outHeight]: white where something is selected, black elsewhere, nothing between. */
    fun binaryMask(outWidth: Int = width, outHeight: Int = height): BufferedImage {
        val union = BufferedImage(width, height, BufferedImage.TYPE_BYTE_GRAY)
        val gray = (union.raster.dataBuffer as java.awt.image.DataBufferByte).data
        for (selection in selections) {
            val data = selection.data
            for (i in data.indices) if ((data[i] ushr 24) > 127) gray[i] = 0xFF.toByte()
        }
        if (outWidth == width && outHeight == height) return union
        val out = BufferedImage(outWidth, outHeight, BufferedImage.TYPE_BYTE_GRAY)
        out.createGraphics().apply {
            setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR)
            drawImage(union, 0, 0, outWidth, outHeight, null)
            dispose()
        }
        return out
    }

    /** A small picture of [binaryMask], [maxSide] on its longer side: the panel's preview, drawn at each change. */
    fun preview(maxSide: Int = 192): BufferedImage {
        val factor = maxSide.toDouble() / maxOf(width, height)
        val w = (width * factor).toInt().coerceAtLeast(1)
        val h = (height * factor).toInt().coerceAtLeast(1)
        val small = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
        val g = small.createGraphics()
        for (selection in selections) g.drawImage(selection.pixels, 0, 0, w, h, null)
        g.dispose()
        val out = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        for (y in 0 until h) {
            for (x in 0 until w) out.setRGB(x, y, if ((small.getRGB(x, y) ushr 24) > 127) 0xFFFFFF else 0)
        }
        return out
    }

    companion object {
        const val MAX_UNDO = 40

        private fun copy(image: BufferedImage): BufferedImage {
            val copy = BufferedImage(image.width, image.height, image.type)
            copy.createGraphics().apply {
                composite = AlphaComposite.Src
                drawImage(image, 0, 0, null)
                dispose()
            }
            return copy
        }
    }
}

/** [image] as PNG bytes. */
internal fun pngBytes(image: BufferedImage): ByteArray = ByteArrayOutputStream().use { out ->
    ImageIO.write(image, "png", out)
    out.toByteArray()
}

/** [image] drawn at exactly [width] × [height]: the base image that goes with a mask of that size. */
internal fun resized(image: BufferedImage, width: Int, height: Int): BufferedImage {
    if (image.width == width && image.height == height) return image
    val out = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
    out.createGraphics().apply {
        setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
        drawImage(image, 0, 0, width, height, null)
        dispose()
    }
    return out
}
