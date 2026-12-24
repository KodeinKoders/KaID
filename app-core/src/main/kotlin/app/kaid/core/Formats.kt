package app.kaid.core

import java.awt.Color
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/**
 * The formats that the user writes (`63:88`, a poker card), which the API does not offer: it takes a closed list of formats
 * ([ImageModels.aspectRatios]), but an image whose base is of any size comes back at that size (see `ECARTS-API.adoc`). A first image of a custom
 * format is drawn over a blank canvas of its format, wholly masked ([canvasSize]); an image made from one keeps its format when the call asks for
 * none.
 *
 * The API counts an image in patches of 32 pixels: a size is a number of them (1K about 1024, 2K 4096), and an upscale keeps the proportions of an
 * image exactly only when its sides are whole patches. The sizes here are.
 */
public object Formats {
    /** The side of the patches that the API counts images in. */
    public const val PATCH: Int = 32

    /** How far from its format a size may be: 0.1 %, 0.06 mm on a 63 mm card. A bigger image within it is better than an exact smaller one. */
    public const val TOLERANCE: Double = 0.001

    /** How far an image may be from a format to be of it: an image that a model made at a custom format, rounded to its own pixels. */
    public const val SAME_FORMAT: Double = 0.01

    /** The smallest side of a base image, in patches: 512 pixels (the API's minimum). */
    public const val MIN_SIDE: Int = 512 / PATCH

    /** The most elongated format, either way: the API takes a base image of 8:1 at most. */
    public const val MAX_ELONGATION: Double = 8.0

    /** The patches of an image of [size] (`1K`, `2K`…): 1024 for 1K, four times more at each step. */
    public fun patchesOf(size: String): Int = when (size) {
        "1K" -> 1024
        "2K" -> 4096
        "4K" -> 16384
        else -> 65536
    }

    /** Whether [ratio] is a format that the API does not offer, written by the user. */
    public fun isCustom(ratio: String): Boolean = ratio !in ImageModels.aspectRatios && valueOf(ratio) != null

    /** The width of [ratio] (`63:88`) over its height; null for one that is not a format, or one too elongated ([MAX_ELONGATION]). */
    public fun valueOf(ratio: String): Double? {
        val sides = ratio.split(':')
        if (sides.size != 2) return null
        val (w, h) = sides.map { it.trim().replace(',', '.').toDoubleOrNull() ?: return null }
        if (!(w > 0 && h > 0 && w.isFinite() && h.isFinite())) return null
        val value = w / h
        return value.takeIf { it <= MAX_ELONGATION * (1 + 1e-9) && it >= 1 / MAX_ELONGATION * (1 - 1e-9) }
    }

    /**
     * The format of [width] × [height] as the user wrote them (millimetres, inches, pixels: only their proportion counts), `63:88`; a format of the
     * API when it is one (`6:8` is `3:4`); null when it is not a format.
     */
    public fun of(width: String, height: String): String? {
        fun clean(side: String) = side.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it > 0 && it.isFinite() }?.let { value ->
            if (value == floor(value)) value.toLong().toString() else value.toString().trimEnd('0').trimEnd('.')
        }
        val ratio = "${clean(width) ?: return null}:${clean(height) ?: return null}"
        val value = valueOf(ratio) ?: return null
        return ImageModels.aspectRatios.firstOrNull { abs(valueOf(it)!! / value - 1) < 1e-9 } ?: ratio
    }

    /** The width and the height of [ratio], as it is written. */
    public fun sidesOf(ratio: String): Pair<String, String> = ratio.split(':').let { it[0].trim() to it.getOrElse(1) { "" }.trim() }

    /** Whether an image of [width] × [height] is of the format [ratio], within [SAME_FORMAT]. */
    public fun matches(width: Int, height: Int, ratio: String): Boolean {
        val value = valueOf(ratio) ?: return false
        return width > 0 && height > 0 && abs(width.toDouble() / height / value - 1) <= SAME_FORMAT
    }

    /**
     * The biggest size in whole patches of the proportion [ratio] that takes at most [patches], with sides of at least [minSide] patches: within
     * [TOLERANCE] of it when one is, the nearest otherwise (the biggest of the nearest). Null when no size takes so few patches.
     */
    public fun grid(ratio: Double, patches: Int, minSide: Int = MIN_SIDE): Pair<Int, Int>? {
        var best: Triple<Double, Int, Pair<Int, Int>>? = null
        fun better(error: Double, area: Int, old: Triple<Double, Int, Pair<Int, Int>>?): Boolean = when {
            old == null -> true
            (error <= TOLERANCE) != (old.first <= TOLERANCE) -> error <= TOLERANCE
            error <= TOLERANCE -> area > old.second
            error != old.first -> error < old.first
            else -> area > old.second
        }
        for (a in minSide..patches / minSide) {
            for (b in listOf(floor(a / ratio).toInt(), ceil(a / ratio).toInt()).distinct()) {
                if (b < minSide || a.toLong() * b > patches) continue
                val error = abs(a.toDouble() / b / ratio - 1)
                if (better(error, a * b, best)) best = Triple(error, a * b, a to b)
            }
        }
        return best?.third?.let { (a, b) -> a * PATCH to b * PATCH }
    }

    /**
     * The canvas that a first image of the custom format [ratio] is drawn over at [size]: the biggest of its format in whole patches within the
     * size's patches, and the 2K budget at most (the API takes no bigger base image). Null when the format takes more patches than that at its
     * smallest (8:1 in 1K).
     */
    public fun canvasSize(ratio: String, size: String): Pair<Int, Int>? =
        valueOf(ratio)?.let { grid(it, minOf(patchesOf(size), MASK_PATCHES)) }

    /** The sizes (of [sizes]) that a first image of the custom format [ratio] can be made at: 2K at most, and those that it fits in. */
    public fun canvasSizes(ratio: String, sizes: List<String>): List<String> =
        sizes.filter { patchesOf(it) <= MASK_PATCHES && canvasSize(ratio, it) != null }

    /** The size, of those that the call takes, that a canvas of [width] × [height] is billed as: 1K up to its patches, 2K above. */
    public fun sizeOfCanvas(width: Int, height: Int): String = if ((width / PATCH) * (height / PATCH) <= patchesOf("1K")) "1K" else "2K"

    /** A blank canvas of [width] × [height], grey, as a PNG. */
    public fun canvas(width: Int, height: Int): ByteArray = plain(width, height, Color(128, 128, 128))

    /** A mask that selects the whole of [width] × [height], white, as a PNG. */
    public fun fullMask(width: Int, height: Int): ByteArray = plain(width, height, Color.WHITE)

    private fun plain(width: Int, height: Int, color: Color): ByteArray {
        val image = BufferedImage(width, height, BufferedImage.TYPE_BYTE_GRAY)
        val g = image.createGraphics()
        g.color = color
        g.fillRect(0, 0, width, height)
        g.dispose()
        return ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
    }

    /**
     * The size in whole patches that an image of [width] × [height] is brought to before an upscale, so that the upscale keeps its proportions
     * exactly: itself when its sides are whole patches; else the biggest of its proportions within the patches that the API counts it in.
     */
    public fun snapped(width: Int, height: Int): Pair<Int, Int> {
        if (width % PATCH == 0 && height % PATCH == 0) return width to height
        val patches = ((width + PATCH - 1) / PATCH) * ((height + PATCH - 1) / PATCH)
        return grid(width.toDouble() / height, patches, minSide = 1) ?: (width to height)
    }

    /** The image [bytes] at [width] × [height], as a PNG; [bytes] themselves when it is of that size, or when they cannot be read. */
    public fun resized(bytes: ByteArray, width: Int, height: Int): ByteArray {
        val source = try {
            ImageIO.read(ByteArrayInputStream(bytes))
        } catch (_: Exception) {
            null
        } ?: return bytes
        if (source.width == width && source.height == height) return bytes
        val type = if (source.colorModel.hasAlpha()) BufferedImage.TYPE_INT_ARGB else BufferedImage.TYPE_INT_RGB
        val target = BufferedImage(width, height, type)
        val g = target.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
        g.drawImage(source, 0, 0, width, height, null)
        g.dispose()
        return ByteArrayOutputStream().also { ImageIO.write(target, "png", it) }.toByteArray()
    }
}

/**
 * Whether a call of these parameters from [source] (null for a new prompt) draws over a canvas of its custom format: a first image, or one made
 * from an image of another format. An image of the format keeps it by itself.
 */
public fun Params.drawsOverCanvas(source: Image?): Boolean =
    Formats.isCustom(aspectRatio) && (source == null || !Formats.matches(source.width, source.height, aspectRatio))

/**
 * These parameters as a call from [source] takes them: over a canvas ([drawsOverCanvas]), at a size that a canvas can be (2K at most), the
 * biggest of them up to the one chosen.
 */
public fun Params.forSource(source: Image?): Params {
    if (!drawsOverCanvas(source)) return this
    val possible = Formats.canvasSizes(aspectRatio, ImageModels.of(model).sizes)
    if (possible.isEmpty() || imageSize in possible) return this
    val chosen = Formats.patchesOf(imageSize)
    return copy(imageSize = possible.lastOrNull { Formats.patchesOf(it) <= chosen } ?: possible.first())
}
