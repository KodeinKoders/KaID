package app.kaid.core

/** A tool that starts from an image, which a model may not offer. */
public enum class Tool {
    Variation,
    MaskEdit,
    Layers,
    Segmentation,
    Upscaling,
    Outpaint,
}

/**
 * A Nano Banana model, and what KaID lets the user choose with it.
 *
 * @property id The model's id in the Gemini API (`models/<id>`).
 * @property label Its name, as Google gives it.
 * @property short The short name that the tree shows.
 * @property sizes The values of `imageConfig.imageSize` that it accepts, the smallest first.
 * @property thinkingLevels The values of `thinkingConfig.thinkingLevel` that it accepts; empty for one that does not take a level.
 * @property transparent Whether it can draw on a transparent background (a PNG with an alpha channel).
 * @property maxReferences How many images it can be given with a prompt (the prompt's, and the images of the context).
 * @property fileTypes The types of the files, other than texts, that it reads with a prompt (a type, or the start of one): what it would take but
 *   ignore is not one of them (see `ECARTS-API.adoc`).
 * @property tools The tools that it offers.
 * @property price What its tokens cost.
 */
public data class ImageModel(
    val id: String,
    val label: String,
    val short: String,
    val sizes: List<String>,
    val thinkingLevels: List<String>,
    val transparent: Boolean,
    val maxReferences: Int,
    val tools: Set<Tool>,
    val price: Price,
    val aspectRatios: List<String> = ImageModels.aspectRatios,
    val fileTypes: Set<String> = ImageModels.imageTypes + "application/pdf",
) {
    public fun offers(tool: Tool): Boolean = tool in tools

    /** Whether it reads [file] with a prompt: a text, or a file of its [fileTypes]. */
    public fun takes(file: PromptFile): Boolean = file.isText || fileTypes.any { file.mimeType == it || (it.endsWith("/") && file.mimeType.startsWith(it)) }
}

/**
 * What the tokens of a model cost, in US dollars for a million, at the standard tier of the Gemini API (Google's pricing page, December 2026):
 * those that are sent (text or images), those that the model writes or thinks, and those of the images it draws.
 */
public data class Price(val input: Double, val textOutput: Double, val imageOutput: Double)

/** The models that KaID offers: the Nano Banana models of the Gemini API that make images. */
public object ImageModels {
    /**
     * The formats of `imageConfig.aspectRatio`, from the widest to the tallest: those of Google's guide for Nano Banana 3 and 2.1, more than the
     * design's six. Flash-Lite, which the guide does not list, took 2:3, 1:4, 1:8, 4:1 and 8:1 (`ECARTS-API.adoc`).
     */
    public val aspectRatios: List<String> = listOf(
        "8:1", "4:1", "21:9", "16:9", "3:2", "4:3", "5:4",
        "1:1", "4:5", "3:4", "2:3", "9:16", "1:4", "1:8",
    )

    /** The format of a call when nothing else chose one, or when its model does not offer the one chosen. */
    public const val DEFAULT_ASPECT_RATIO: String = "4:3"

    /**
     * The shapes of the formats, from the square to the most elongated, each written wide (`16:9`): a toggle shows them wide or high (`9:16`,
     * [flipped]). 21:9 has no high one in the API.
     */
    public val shapes: List<String> = listOf("1:1", "5:4", "4:3", "3:2", "16:9", "21:9", "4:1", "8:1")

    /** The types of the images that the models read (the API's: no GIF). Before the models, which name them. */
    public val imageTypes: Set<String> = setOf("image/png", "image/jpeg", "image/webp", "image/heic", "image/heif")

    /** [ratio] the other way round: `9:16` for `16:9`. */
    public fun flipped(ratio: String): String = ratio.split(':').let { (w, h) -> "$h:$w" }

    /** Whether [ratio] (`9:16`) is higher than wide. */
    public fun isPortrait(ratio: String): Boolean = !isLandscape(ratio) && ratio.split(':').let { (w, h) -> w != h }

    /** Whether [ratio] (`16:9`) is wider than high. */
    public fun isLandscape(ratio: String): Boolean {
        val (w, h) = ratio.split(':').map { it.toDouble() }
        return w > h
    }

    public val nanoBanana3: ImageModel = ImageModel(
        id = "gemini-nano-banana-3",
        label = "Nano Banana 3",
        short = "NB 3",
        sizes = listOf("1K", "2K", "4K", "8K"),
        thinkingLevels = listOf("minimal", "medium", "high"),
        transparent = true,
        maxReferences = 14,
        tools = Tool.entries.toSet(),
        price = Price(input = 1.50, textOutput = 7.50, imageOutput = 30.00),
        // It takes a sound, but does not hear it; it sees a video's images, not its sound.
        fileTypes = imageTypes + "application/pdf" + "video/",
    )

    /**
     * Nano Banana 2.1, which KaID no longer offers (the user's choice): neither cheaper nor quicker than Nano Banana 3. Kept so that the images that
     * it made say so, and that its calls keep their price ([known]); no call goes to it ([of]).
     */
    private val nanoBanana21: ImageModel = ImageModel(
        id = "gemini-nano-banana-2.1",
        label = "Nano Banana 2.1",
        short = "NB 2.1",
        sizes = listOf("1K", "2K", "4K"),
        thinkingLevels = listOf("minimal", "medium", "high"),
        transparent = false,
        maxReferences = 14,
        tools = setOf(Tool.Variation, Tool.MaskEdit),
        price = Price(input = 1.50, textOutput = 7.50, imageOutput = 30.00),
        fileTypes = imageTypes + "application/pdf" + "audio/" + "video/",
    )

    public val nanoBanana2Lite: ImageModel = ImageModel(
        id = "gemini-3.1-flash-lite-image",
        label = "Nano Banana 2 Lite",
        short = "NB 2 Lite",
        sizes = listOf("1K"),
        thinkingLevels = listOf("minimal", "high"),
        transparent = false,
        maxReferences = 3,
        tools = setOf(Tool.Variation, Tool.MaskEdit),
        price = Price(input = 0.25, textOutput = 1.50, imageOutput = 30.00),
        // It is billed a sound but does not follow it; it sees a video's images, not its sound.
        fileTypes = imageTypes + "application/pdf" + "video/",
    )

    /** The models that KaID offers. */
    public val all: List<ImageModel> = listOf(nanoBanana3, nanoBanana2Lite)

    /** The models that KaID offered and no longer does, which older projects name. */
    public val retired: List<ImageModel> = listOf(nanoBanana21)

    public val default: ImageModel get() = nanoBanana3

    /**
     * The model of id [id], for a call; the default one for an id that KaID does not offer (a model that a later version added, or one that it
     * no longer offers: [retired]).
     */
    public fun of(id: String): ImageModel = all.firstOrNull { it.id == id } ?: default

    /** The model of id [id] as it made an image, a [retired] one included; null for one that KaID does not know. */
    public fun find(id: String): ImageModel? = (all + retired).firstOrNull { it.id == id }

    /** The model of id [id] as it made an image, to say its name: a [retired] one included, the default one for one that KaID does not know. */
    public fun known(id: String): ImageModel = find(id) ?: default
}
