package app.kaid.core

import kotlinx.serialization.Serializable
import java.awt.Color
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Where an image stays in the bigger frame of an outpainting: one of the nine places of a grid, as fractions of the room around it. */
@Serializable
public enum class Anchor(public val x: Double, public val y: Double) {
    TopLeft(0.0, 0.0), Top(0.5, 0.0), TopRight(1.0, 0.0),
    Left(0.0, 0.5), Center(0.5, 0.5), Right(1.0, 0.5),
    BottomLeft(0.0, 1.0), Bottom(0.5, 1.0), BottomRight(1.0, 1.0),
}

/**
 * The frame of an outpainting as it is sent: a canvas of [width] × [height], within the API's budget for a base image, where the image, made
 * [imageWidth] × [imageHeight], is at [x], [y]. The frame keeps it, to make the step again.
 */
@Serializable
public data class OutpaintPlan(val width: Int, val height: Int, val x: Int, val y: Int, val imageWidth: Int, val imageHeight: Int) {
    /**
     * The band along the sides of the image that touch the new area, which the model draws over too and the image's own pixels fade into: the
     * seam is drawn by the model, not cut.
     */
    val band: Int get() = max(16, (min(imageWidth, imageHeight) * 0.03).roundToInt())

    /** Whether the image touches the left, top, right, bottom side of the canvas: there, it has no new area, and no band. */
    private val atLeft get() = x <= 0
    private val atTop get() = y <= 0
    private val atRight get() = x + imageWidth >= width
    private val atBottom get() = y + imageHeight >= height

    /** The part of the image that the model keeps (black in the mask): the image, less its band on the sides that touch the new area. */
    public val kept: IntArray
        get() = intArrayOf(
            x + if (atLeft) 0 else band,
            y + if (atTop) 0 else band,
            x + imageWidth - if (atRight) 0 else band,
            y + imageHeight - if (atBottom) 0 else band,
        )

    /** How much of the image's own pixels go over the model's at [px], [py] of the image: 1 inside, down to 0 at the sides it fades from. */
    internal fun opacity(px: Int, py: Int): Double {
        fun ramp(distance: Int) = ((distance + 0.5) / band).coerceIn(0.0, 1.0)
        var o = 1.0
        if (!atLeft) o = min(o, ramp(px))
        if (!atTop) o = min(o, ramp(py))
        if (!atRight) o = min(o, ramp(imageWidth - 1 - px))
        if (!atBottom) o = min(o, ramp(imageHeight - 1 - py))
        return o
    }
}

/**
 * The outpainting of an image: the model draws what is out of its frame. The image goes on a bigger grey canvas, as its base image, with a mask
 * that selects the new area and a band along the image's sides; the model's image comes back at the canvas's size (see `ECARTS-API.adoc`), and
 * the image's own pixels go back over it, faded into the band, so that the image stays as it was and only the new area is the model's.
 */
public object Outpainting {
    /**
     * The frame of an image of [width] × [height] made bigger by [addWidth] and [addHeight] pixels of its own, placed at [anchor]: brought down to
     * the API's budget for a base image when it is over it ([maskSize]), up to its smallest side when it is under it. Null when nothing is added,
     * or when the frame is more elongated than 8:1.
     */
    public fun plan(width: Int, height: Int, addWidth: Int, addHeight: Int, anchor: Anchor): OutpaintPlan? {
        if (width <= 0 || height <= 0 || addWidth < 0 || addHeight < 0 || addWidth + addHeight == 0) return null
        val w = width + addWidth
        val h = height + addHeight
        if (w.toDouble() / h > Formats.MAX_ELONGATION || h.toDouble() / w > Formats.MAX_ELONGATION) return null
        val (fw, fh) = maskSize(w, h)
        var scale = fw.toDouble() / w
        // The API takes a base image of 512 pixels at least on each side.
        val smallest = min(w, h) * scale
        if (smallest < 512) scale *= 512 / smallest
        // Brought down to the budget, the frame is the size that fits it: its other side rounded up would take a row of patches more (6048 × 3024
        // gave 2881 × 1441, over the budget, which the API refuses).
        val toBudget = smallest >= 512 && (fw != w || fh != h)
        val canvasWidth = if (toBudget) fw else (w * scale).roundToInt()
        val canvasHeight = if (toBudget) fh else (h * scale).roundToInt()
        val imageWidth = (width * scale).roundToInt().coerceAtMost(canvasWidth)
        val imageHeight = (height * scale).roundToInt().coerceAtMost(canvasHeight)
        val x = ((canvasWidth - imageWidth) * anchor.x).roundToInt()
        val y = ((canvasHeight - imageHeight) * anchor.y).roundToInt()
        return OutpaintPlan(canvasWidth, canvasHeight, x, y, imageWidth, imageHeight)
    }

    /** What the context of a later call says of an outpainting with [prompt]: its mask, without its canvas, would say nothing. */
    internal fun historyPrompt(prompt: String): String {
        val asked = "Extend the picture beyond its frame: draw what is out of it, the picture itself unchanged."
        return if (prompt.isBlank()) asked else "$asked\n\n$prompt"
    }

    /** What an outpainting sends and keeps: its base image, its mask, and the image as it is in the frame, which goes back over the model's. */
    public class Composition(public val base: ByteArray, public val mask: ByteArray, public val image: ByteArray)

    /** The base image, the mask and the image of the outpainting of [source] (an image's bytes) by [plan]. */
    public fun compose(source: ByteArray, plan: OutpaintPlan): Composition {
        // With its transparency, if it has any: over the grey for the model, over the model's image afterwards.
        val picture = scaled(read(source), plan.imageWidth, plan.imageHeight, BufferedImage.TYPE_INT_ARGB)
        val base = BufferedImage(plan.width, plan.height, BufferedImage.TYPE_INT_RGB)
        base.createGraphics().apply {
            color = Color(128, 128, 128)
            fillRect(0, 0, plan.width, plan.height)
            drawImage(picture, plan.x, plan.y, null)
            dispose()
        }
        val mask = BufferedImage(plan.width, plan.height, BufferedImage.TYPE_BYTE_GRAY)
        mask.createGraphics().apply {
            color = Color.WHITE
            fillRect(0, 0, plan.width, plan.height)
            color = Color.BLACK
            val (left, top, right, bottom) = plan.kept.toList()
            fillRect(left, top, right - left, bottom - top)
            dispose()
        }
        return Composition(png(base), png(mask), png(picture))
    }

    /**
     * The model's image [result] with the image [image] (as [compose] made it) back over it, faded into its band: the image as it was, the new area
     * the model's. [result] is brought to the canvas's size if it is not.
     */
    public fun recompose(result: ByteArray, image: ByteArray, plan: OutpaintPlan): ByteArray {
        val drawn = scaled(read(result), plan.width, plan.height)
        val picture = read(image)
        val out = BufferedImage(plan.width, plan.height, BufferedImage.TYPE_INT_RGB)
        out.createGraphics().apply { drawImage(drawn, 0, 0, null); dispose() }
        for (py in 0 until min(plan.imageHeight, picture.height)) {
            for (px in 0 until min(plan.imageWidth, picture.width)) {
                val ox = plan.x + px
                val oy = plan.y + py
                if (ox !in 0 until plan.width || oy !in 0 until plan.height) continue
                val mine = picture.getRGB(px, py)
                val o = plan.opacity(px, py) * (mine ushr 24) / 255.0
                if (o <= 0.0) continue
                if (o >= 1.0) {
                    out.setRGB(ox, oy, mine or (0xff shl 24))
                    continue
                }
                val theirs = out.getRGB(ox, oy)
                fun mix(shift: Int) = ((mine shr shift and 0xff) * o + (theirs shr shift and 0xff) * (1 - o)).roundToInt().coerceIn(0, 255) shl shift
                out.setRGB(ox, oy, mix(16) or mix(8) or mix(0))
            }
        }
        return png(out)
    }

    private fun read(bytes: ByteArray): BufferedImage = ImageIO.read(ByteArrayInputStream(bytes)) ?: throw IllegalArgumentException("Not an image")

    private fun scaled(image: BufferedImage, width: Int, height: Int, type: Int = BufferedImage.TYPE_INT_RGB): BufferedImage {
        if (image.width == width && image.height == height && image.type == type) return image
        val out = BufferedImage(width, height, type)
        out.createGraphics().apply {
            setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
            drawImage(image, 0, 0, width, height, null)
            dispose()
        }
        return out
    }

    private fun png(image: BufferedImage): ByteArray = ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
}
