package app.kaid.project

import app.kaid.core.Image
import app.kaid.core.ImageModels
import app.kaid.core.Params
import app.kaid.core.Tool
import kotlin.math.abs
import kotlin.math.ln

/** A parameter of the right panel, that an action may fix. */
internal enum class Param { Model, Format, Size, Thinking, Thoughts, Transparent }

/**
 * The parameters of the action set up, as the right panel shows them and as its call takes them: [params], of which those in [fixed] are the
 * action's own (the panel shows them greyed, with the value the call takes), and the sizes it cannot make ([disabledSizes], an upscale's).
 */
internal data class ToolParams(val params: Params, val fixed: Set<Param> = emptySet(), val disabledSizes: Set<String>? = null)

/** The sides of the upscaling targets, in pixels: a target is offered when it enlarges the image. */
internal val UpscaleSides = linkedMapOf("2K" to 2048, "4K" to 4096, "8K" to 8192)

/**
 * The sizes that an upscale cannot make from an image whose longer side is [longer]: 1K, those that do not enlarge it, and 8K from under 2K, which
 * would invent too much (the API refuses it: the deviations' file says why).
 */
internal fun upscaleDisabled(longer: Int): Set<String> = buildSet {
    add("1K")
    if (longer < 2048) add("8K")
    UpscaleSides.forEach { (size, side) -> if (side <= longer) add(size) }
}

/** The size that an upscale makes from an image whose longer side is [longer], unless another is chosen: the first that enlarges it. */
internal fun upscaleDefault(longer: Int): String = UpscaleSides.entries.firstOrNull { it.value > longer }?.key ?: "4K"

/** The format of the models nearest to an image of [width] × [height]: the one of the image that a mask edit, the layers, the objects keep. */
internal fun nearestRatio(width: Int, height: Int): String {
    if (width <= 0 || height <= 0) return ImageModels.DEFAULT_ASPECT_RATIO
    val ratio = width.toDouble() / height
    return (ImageModels.shapes + ImageModels.shapes.map(ImageModels::flipped)).distinct().minBy { shape ->
        val (w, h) = shape.split(':').map(String::toDouble)
        abs(ln(w / h / ratio))
    }
}

/**
 * The parameters of [action] on [source] ([Generator.request][app.kaid.core.Generator.request] says what each sends): a variation takes the
 * panel's; a mask edit too, but keeps the image's format; the layers, the objects and an upscale are Nano Banana 3's, keep the image's format and
 * take no file. The layers think at the highest and have no transparent background (each layer has its own), the objects think at their own
 * level ([ProjectUi.segmentationThinking]) on a transparent background, an upscale only has its size ([ProjectUi.upscaleTarget]).
 */
internal fun ProjectUi.toolParams(action: ImageAction?, source: Image?): ToolParams {
    if (action == null || source == null || action.tool == Tool.Variation) return ToolParams(params)
    val own = nearestRatio(source.width, source.height)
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
        null, Tool.Variation -> params = after
        // The format is the image's: the panel's stays for the variations.
        Tool.MaskEdit -> params = after.copy(aspectRatio = params.aspectRatio, files = params.files).forModel(ImageModels.of(after.model))
        Tool.Layers -> params = params.copy(imageSize = after.imageSize, includeThoughts = after.includeThoughts)
        Tool.Segmentation -> {
            if (after.thinkingLevel != before.thinkingLevel) after.thinkingLevel?.let { segmentationThinking = it }
            params = params.copy(imageSize = after.imageSize, includeThoughts = after.includeThoughts)
        }
        Tool.Upscaling -> upscaleTarget = after.imageSize
    }
}
