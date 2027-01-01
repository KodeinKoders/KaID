package app.kaid.project

import app.kaid.core.Formats
import app.kaid.core.Image
import app.kaid.core.ImageModels
import app.kaid.core.Params
import app.kaid.core.Tool
import app.kaid.core.drawsOverCanvas
import app.kaid.core.forSource
import kotlin.math.abs
import kotlin.math.ln

/** A parameter of the right panel, that an action may fix. */
internal enum class Param { Model, Format, Size, Thinking, Thoughts, Transparent }

/** Why the panel greys sizes: an upscale makes only bigger ones, a first image of a custom format 2K at most. */
internal enum class SizesLimit { Upscale, Canvas }

/**
 * The parameters of the action set up, as the right panel shows them and as its call takes them: [params], of which those in [fixed] are the
 * action's own (the panel shows them greyed, with the value the call takes), and the sizes it cannot make ([disabledSizes], for [sizesLimit]).
 */
internal data class ToolParams(
    val params: Params,
    val fixed: Set<Param> = emptySet(),
    val disabledSizes: Set<String>? = null,
    val sizesLimit: SizesLimit = SizesLimit.Upscale,
)

/** The sides of the upscaling targets, in pixels: a target is offered when it enlarges the image. */
internal val UpscaleSides = linkedMapOf("2K" to 2048, "4K" to 4096, "8K" to 8192)

/**
 * How much a target must enlarge an image to be offered: a model's image is enlarged one and a half times at least (a 2K of 2720 pixels to 4K),
 * a photo that the user brought, of 4032 pixels, would be paid for 4K and barely enlarged.
 */
private const val UPSCALE_ENLARGES = 1.25

/**
 * The sizes that an upscale cannot make from an image whose longer side is [longer]: 1K, those that do not enlarge it enough
 * ([UPSCALE_ENLARGES]), and 8K from under 2K, which would invent too much (the API refuses it: the deviations' file says why).
 */
internal fun upscaleDisabled(longer: Int): Set<String> = buildSet {
    add("1K")
    if (longer < 2048) add("8K")
    UpscaleSides.forEach { (size, side) -> if (side < longer * UPSCALE_ENLARGES) add(size) }
}

/** The size that an upscale makes from an image whose longer side is [longer], unless another is chosen: the first that enlarges it enough. */
internal fun upscaleDefault(longer: Int): String = UpscaleSides.entries.firstOrNull { it.value >= longer * UPSCALE_ENLARGES }?.key ?: "4K"

/**
 * The format of an image of [width] × [height], which a mask edit, the layers, the objects keep: a format of the models that it is of; else the
 * first custom format of [custom] that it is of (the panel's, the last one written); else its own proportion, `53:74`. With [nearestOnly], the
 * format of the models that is the nearest, whatever its distance.
 */
internal fun formatOf(width: Int, height: Int, custom: List<String> = emptyList(), nearestOnly: Boolean = false): String {
    if (width <= 0 || height <= 0) return ImageModels.DEFAULT_ASPECT_RATIO
    val ratio = width.toDouble() / height
    val nearest = (ImageModels.shapes + ImageModels.shapes.map(ImageModels::flipped)).distinct().minBy { shape ->
        val (w, h) = shape.split(':').map(String::toDouble)
        abs(ln(w / h / ratio))
    }
    if (nearestOnly || Formats.matches(width, height, nearest)) return nearest
    custom.firstOrNull { Formats.isCustom(it) && Formats.matches(width, height, it) }?.let { return it }
    tailrec fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)
    val d = gcd(width, height)
    return Formats.of("${width / d}", "${height / d}") ?: nearest
}

/**
 * The parameters of [action] on [source] ([Generator.request][app.kaid.core.Generator.request] says what each sends): a variation takes the
 * panel's; a mask edit too, but keeps the image's format; the layers, the objects and an upscale are Nano Banana 3's, keep the image's format and
 * take no file. The layers think at the highest and have no transparent background (each layer has its own), the objects think at their own
 * level ([ProjectUi.segmentationThinking]) on a transparent background, an upscale only has its size ([ProjectUi.upscaleTarget]).
 */
internal fun ProjectUi.toolParams(action: ImageAction?, source: Image?): ToolParams {
    if (action == null || source == null || action.tool == Tool.Variation) {
        // A first image of a custom format, or one from an image of another format, is drawn over a canvas: 2K at most.
        if (!params.drawsOverCanvas(source)) return ToolParams(params)
        val possible = Formats.canvasSizes(params.aspectRatio, ImageModels.of(params.model).sizes)
        return ToolParams(params.forSource(source), disabledSizes = (listOf("1K", "2K", "4K", "8K") - possible.toSet()).toSet(), sizesLimit = SizesLimit.Canvas)
    }
    val own = formatOf(source.width, source.height, listOf(params.aspectRatio, customFormat))
    // The prompt's files do not go with them.
    val nb3 = params.forModel(ImageModels.nanoBanana3).copy(aspectRatio = own, files = emptyList())
    val nb3Tool = setOf(Param.Model, Param.Format)
    return when (action.tool) {
        Tool.MaskEdit -> ToolParams(params.forModel(ImageModels.of(params.model)).copy(aspectRatio = own), setOf(Param.Format))
        Tool.Layers -> ToolParams(
            nb3.copy(thinkingLevel = ImageModels.nanoBanana3.thinkingLevels.last(), transparent = false),
            nb3Tool + Param.Thinking + Param.Transparent,
        )
        Tool.Segmentation -> ToolParams(nb3.copy(thinkingLevel = segmentationThinking, transparent = true), nb3Tool + Param.Transparent)
        Tool.Outpaint -> {
            // Nano Banana 3 (the only one with a mask), at the format and the size of the new frame; with the prompt's files.
            val plan = outpaint.plan(source.width, source.height)
            val frame = plan?.let { formatOf(it.width, it.height, listOf(params.aspectRatio, customFormat)) } ?: own
            val size = plan?.let { Formats.sizeOf(it.width, it.height) } ?: params.imageSize
            ToolParams(
                params.forModel(ImageModels.nanoBanana3).copy(aspectRatio = frame, imageSize = size, transparent = false),
                setOf(Param.Model, Param.Format, Param.Size, Param.Transparent),
            )
        }
        else -> {
            val longer = maxOf(source.width, source.height)
            ToolParams(
                nb3.copy(imageSize = upscaleTarget ?: upscaleDefault(longer), thinkingLevel = null, includeThoughts = false, transparent = false),
                nb3Tool + Param.Thinking + Param.Thoughts + Param.Transparent,
                upscaleDisabled(longer),
            )
        }
    }
}

/**
 * Takes a change of the right panel, from [before] to [after], during [action]: a variation's are the panel's; the others keep what they fix, and
 * what they leave to the user goes where it is kept (the panel's parameters, the objects' level, an upscale's size).
 */
internal fun ProjectUi.changeToolParams(action: ImageAction?, before: Params, after: Params) {
    when (action?.tool) {
        // A size that the panel showed lowered for a canvas (2K at most) stays the one chosen, unless the user chose another.
        null, Tool.Variation -> params = after.copy(imageSize = if (after.imageSize == before.imageSize) params.imageSize else after.imageSize)
        // The format is the image's: the panel's stays for the variations.
        Tool.MaskEdit -> params = after.copy(aspectRatio = params.aspectRatio, files = params.files).forModel(ImageModels.of(after.model))
        Tool.Layers -> params = params.copy(imageSize = after.imageSize, includeThoughts = after.includeThoughts)
        Tool.Segmentation -> {
            if (after.thinkingLevel != before.thinkingLevel) after.thinkingLevel?.let { segmentationThinking = it }
            params = params.copy(imageSize = after.imageSize, includeThoughts = after.includeThoughts)
        }
        Tool.Upscaling -> upscaleTarget = after.imageSize
        // The level and the thoughts are the panel's, when its model takes that level.
        Tool.Outpaint -> params = params.copy(
            includeThoughts = after.includeThoughts,
            thinkingLevel = after.thinkingLevel?.takeIf { it in ImageModels.of(params.model).thinkingLevels } ?: params.thinkingLevel,
        )
    }
}
