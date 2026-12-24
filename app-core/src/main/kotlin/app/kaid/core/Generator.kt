package app.kaid.core

import app.kaid.core.gemini.Content
import app.kaid.core.gemini.GeminiClient
import app.kaid.core.gemini.GeneratedImage
import app.kaid.core.gemini.ImageEvent
import app.kaid.core.gemini.ImageRequest
import app.kaid.core.gemini.Part
import java.io.ByteArrayInputStream
import java.nio.file.Files
import javax.imageio.ImageIO

/**
 * What the user asked, which one call makes (several calls in parallel make the versions of an image, or the images of a turn).
 *
 * @property node The node of the image that the action starts from.
 * @property source The image that the action starts from; null for a new prompt of a root.
 */
public sealed interface Action {
    public val prompt: String
    public val params: Params
    public val operation: Operation

    /**
     * A new prompt of [root], or of a new discussion when it is null: an image of a root's turn. The prompts of the root before it go with it, not
     * their images ([Generator.promptHistory]).
     *
     * @property again The last prompt of [root] made again, into new images: the history is the one it had, without itself ([historyOf]).
     */
    public data class Generate(override val prompt: String, override val params: Params, val root: NodeId? = null, val again: Boolean = false) : Action {
        override val operation: Operation get() = Operation.Generation
    }

    /** A prompt applied to an image, with the history of its branch. */
    public data class Variation(val node: NodeId, val source: ImageId, override val prompt: String, override val params: Params) : Action {
        override val operation: Operation get() = Operation.Variation
    }

    /**
     * A prompt applied to the zone of an image that [mask] selects (white: what the model may change), with the image as the call's base image.
     *
     * @property base The image as it is sent, when it had to be made smaller (the API takes a base image of the 2K budget at most): the mask is
     *   of its size. Null to send the source as it is.
     * @property mask A PNG, of the size of the base image.
     */
    public class MaskEdit(
        public val node: NodeId,
        public val source: ImageId,
        override val prompt: String,
        override val params: Params,
        public val mask: ByteArray,
        public val base: ByteArray? = null,
    ) : Action {
        override val operation: Operation get() = Operation.MaskEdit
    }

    /** The image decomposed in layers: a background, then the elements on a transparent background, each of the image's size. */
    public data class Layers(val node: NodeId, val source: ImageId, override val prompt: String, override val params: Params) : Action {
        override val operation: Operation get() = Operation.Layers
    }

    /**
     * The objects of the image, each cut out on a transparent background.
     *
     * @property marked The image with the object to cut out marked by the user (a red box or arrow): only that one is cut out.
     */
    public class Segmentation(
        public val node: NodeId,
        public val source: ImageId,
        override val prompt: String,
        override val params: Params,
        public val marked: ByteArray? = null,
    ) : Action {
        override val operation: Operation get() = Operation.Segmentation
    }

    /**
     * The frame of the image made bigger ([plan]), what is out of it drawn by the model, with [prompt] (what to imagine there, or nothing): the
     * [composition]'s base image and mask go to the model, its image goes back over the model's ([Outpainting]).
     */
    public class Outpaint(
        public val node: NodeId,
        public val source: ImageId,
        override val prompt: String,
        override val params: Params,
        public val plan: OutpaintPlan,
        public val composition: Outpainting.Composition,
    ) : Action {
        override val operation: Operation get() = Operation.Outpaint
    }

    /** The image enlarged to [Params.imageSize], with no prompt. */
    public data class Upscale(val node: NodeId, val source: ImageId, override val params: Params) : Action {
        override val prompt: String get() = ""
        override val operation: Operation get() = Operation.Upscaling
    }
}

/**
 * The turns of [root] whose prompts go with a new one ([Generator.promptHistory]): a prompt made again just after itself is said once, so that new
 * images of a prompt do not change the history. With [again], the prompt of the last turns made again: the history is the one they had.
 */
public fun historyOf(root: Node, again: String? = null): List<Turn> {
    val turns = root.turns.filter { it.prompt.isNotBlank() }.let { all -> if (again == null) all else all.dropLastWhile { it.prompt == again } }
    return turns.filterIndexed { i, turn -> i == 0 || turn.prompt != turns[i - 1].prompt }
}

/** The node and the image that [this] starts from, null for a new prompt. */
public val Action.start: Pair<NodeId, ImageId>?
    get() = when (this) {
        is Action.Generate -> null
        is Action.Variation -> node to source
        is Action.MaskEdit -> node to source
        is Action.Layers -> node to source
        is Action.Segmentation -> node to source
        is Action.Upscale -> node to source
        is Action.Outpaint -> node to source
    }

/** What a call gave: its images, and what it was billed ([CallUsage], null when the answer did not say). */
public data class GeneratedCall(val images: List<Image>, val usage: CallUsage?)

/**
 * Makes the calls of [Action]s: builds each request from the project (the context of the branch, the references, the mask), calls the Gemini API,
 * and writes the images that come in the project's folder.
 *
 * @param keepThoughts Whether the thoughts are kept with the images (the settings').
 */
public class Generator(
    private val client: GeminiClient,
    private val store: ProjectStore,
    private val keepThoughts: () -> Boolean = { true },
) {
    /**
     * Makes one call of [action] on [project] (as it is when the action starts), gives each thought to [onThought] as it comes, and returns the
     * images, written in the project's folder but not yet in its tree. Throws a [app.kaid.core.gemini.GeminiException].
     */
    public suspend fun run(project: Project, action: Action, onThought: (String) -> Unit = {}): List<Image> =
        call(request(project, action), action, onThought)

    /**
     * Makes the call [request] (built by [request] before the action changed the tree: a version that becomes a node of its own is not where it was
     * any more), and returns its images, written in the project's folder but not yet in its tree.
     */
    public suspend fun call(request: ImageRequest, action: Action? = null, onThought: (String) -> Unit = {}): List<Image> =
        generate(request, action, onThought).images

    /**
     * Makes [request], as [call], and says what it was billed: the images it gave, and its [CallUsage] when the answer said it. The images of an
     * outpainting ([action]) are written with the image back over them ([Outpainting.recompose]).
     */
    public suspend fun generate(request: ImageRequest, action: Action? = null, onThought: (String) -> Unit = {}): GeneratedCall {
        val result = client.generate(request) { event -> if (event is ImageEvent.Thought) onThought(event.text) }
        val now = System.currentTimeMillis()
        val thoughts = if (keepThoughts() && request.includeThoughts) {
            result.thoughts.map { (text, image) -> Thought(text, image?.let { write(it).file }) }
        } else {
            emptyList()
        }
        val images = result.images.map { drawn ->
            val generated = if (action is Action.Outpaint) {
                GeneratedImage(Outpainting.recompose(drawn.bytes, action.composition.image, action.plan), "image/png", drawn.signature, drawn.caption)
            } else {
                drawn
            }
            write(generated).copy(
                createdAt = now,
                thoughts = thoughts,
                text = result.text,
                caption = generated.caption,
            )
        }
        return GeneratedCall(images, result.usage?.of(request.model, images.map { it.id }))
    }

    private fun write(image: GeneratedImage): Image {
        val extension = when (image.mimeType) {
            "image/jpeg" -> "jpg"
            "image/webp" -> "webp"
            "image/svg+xml" -> "svg"
            else -> "png"
        }
        val file = store.writeImage(image.bytes, extension)
        val signature = image.signature?.let { store.writeImage(it.toByteArray(Charsets.US_ASCII), "sig") }
        val size = imageSize(image.bytes)
        return Image(id = ImageId.random(), file = file, width = size.first, height = size.second, signature = signature)
    }

    /** The request of one call of [action] on [project]. */
    public fun request(project: Project, action: Action): ImageRequest {
        val params = action.params
        val model = ImageModels.of(params.model)
        // A file that is not there any more (deleted by hand) does not stop the call.
        val given = params.files.filter { Files.isRegularFile(store.image(it.file)) }
        val files = given.map(::part)
        val images = given.count { it.isImage }
        val bytes = given.sumOf { size(it.file) }
        val base = ImageRequest(
            model = model.id,
            contents = emptyList(),
            aspectRatio = params.aspectRatio,
            imageSize = params.imageSize,
            thinkingLevel = params.thinkingLevel,
            includeThoughts = params.includeThoughts,
            transparent = params.transparent && model.transparent,
        )
        // A custom format: a first image is drawn over a canvas of its format; an image made from one keeps it, when the call asks for none.
        val custom = Formats.isCustom(params.aspectRatio)
        return when (action) {
            is Action.Generate -> if (custom) {
                val canvas = canvas(model, params)
                base.copy(
                    aspectRatio = null,
                    imageSize = canvas.size,
                    contents = promptHistory(project, action.root, again = action.prompt.takeIf { action.again }, model, images + 2, bytes) +
                        Content("user", canvas.parts + files + Part.Text("$CANVAS_INSTRUCTION\n\n${action.prompt}")),
                )
            } else {
                base.copy(
                    contents = promptHistory(project, action.root, again = action.prompt.takeIf { action.again }, model, images, bytes) +
                        Content("user", files + Part.Text(action.prompt)),
                )
            }
            is Action.Variation -> {
                val source = project.position(action.node, action.source)?.image ?: throw NoSuchElementException("No image ${action.source}")
                when {
                    // The output keeps the format of the image, unless the user chose another one than its own: an API's, or a custom one that it
                    // is not of, drawn over its canvas after the context.
                    !custom -> base.copy(contents = contextContents(project, action.node, action.source, files, action.prompt, images, bytes, model))
                    Formats.matches(source.width, source.height, params.aspectRatio) -> base.copy(
                        aspectRatio = null,
                        contents = contextContents(project, action.node, action.source, files, action.prompt, images, bytes, model),
                    )
                    else -> {
                        val canvas = canvas(model, params)
                        base.copy(
                            aspectRatio = null,
                            imageSize = canvas.size,
                            contents = contextContents(
                                project, action.node, action.source, canvas.parts + files, "$CANVAS_INSTRUCTION\n\n${action.prompt}", images + 2, bytes, model,
                            ),
                        )
                    }
                }
            }
            is Action.MaskEdit -> {
                val source = project.position(action.node, action.source)?.image ?: throw NoSuchElementException("No image ${action.source}")
                // Nano Banana 3 takes a mask (`imageMetadata.referenceType`); the other models are told what the second image is.
                val native = model.id == ImageModels.nanoBanana3.id
                val image = action.base?.let { Part.Blob("image/png", it, referenceType = if (native) "BASE_IMAGE" else null) }
                    ?: blob(source.file, referenceType = if (native) "BASE_IMAGE" else null)
                val mask = Part.Blob("image/png", action.mask, referenceType = if (native) "MASK" else null)
                val text = if (native) action.prompt else "$MASK_INSTRUCTION\n\n${action.prompt}"
                base.copy(aspectRatio = null, contents = listOf(Content("user", listOf(image, mask) + files + Part.Text(text))))
            }
            is Action.Layers -> {
                val source = project.position(action.node, action.source)?.image ?: throw NoSuchElementException("No image ${action.source}")
                base.copy(
                    aspectRatio = null,
                    // The background is regenerated over the whole frame: the model needs its time.
                    thinkingLevel = model.thinkingLevels.lastOrNull(),
                    transparent = false,
                    contents = listOf(Content("user", listOf(blob(source.file), Part.Text(layersPrompt(action.prompt))))),
                )
            }
            is Action.Segmentation -> {
                val source = project.position(action.node, action.source)?.image ?: throw NoSuchElementException("No image ${action.source}")
                val parts = ArrayList<Part>()
                parts += blob(source.file)
                action.marked?.let { parts += Part.Blob("image/png", it) }
                parts += Part.Text(segmentationPrompt(action.prompt, marked = action.marked != null))
                base.copy(
                    aspectRatio = null,
                    // The level the user chose for the objects (minimal unless asked otherwise): cutting out what is there needs little thought.
                    transparent = true,
                    contents = listOf(Content("user", parts)),
                )
            }
            is Action.Outpaint -> {
                if (model.id != ImageModels.nanoBanana3.id) throw IllegalArgumentException("Only Nano Banana 3 takes a mask to draw out of an image")
                val canvas = Part.Blob("image/png", action.composition.base, referenceType = "BASE_IMAGE")
                val mask = Part.Blob("image/png", action.composition.mask, referenceType = "MASK")
                val text = if (action.prompt.isBlank()) OUTPAINT_INSTRUCTION else "$OUTPAINT_INSTRUCTION\n\n${action.prompt}"
                base.copy(
                    aspectRatio = null,
                    imageSize = Formats.sizeOf(action.plan.width, action.plan.height),
                    transparent = false,
                    contents = listOf(Content("user", listOf(canvas, mask) + files + Part.Text(text))),
                )
            }
            is Action.Upscale -> {
                val source = project.position(action.node, action.source)?.image ?: throw NoSuchElementException("No image ${action.source}")
                ImageRequest(
                    model = model.id,
                    contents = listOf(Content("user", listOf(blob(source.file)))),
                    imageSize = params.imageSize,
                    task = "UPSCALE",
                )
            }
        }
    }

    /** The canvas of a first image of a custom format, and its mask, as a call sends them; the size it is billed as. */
    private class Canvas(val parts: List<Part>, val size: String)

    /**
     * The canvas that an image of the custom format of [params] is drawn over, at its size (2K at most: [Formats.canvasSize]), with its mask, which
     * selects it all: Nano Banana 3 takes them as its base image and its mask; another model as two images, which [CANVAS_INSTRUCTION] explains.
     */
    private fun canvas(model: ImageModel, params: Params): Canvas {
        val (width, height) = Formats.canvasSize(params.aspectRatio, params.imageSize)
            ?: Formats.canvasSize(params.aspectRatio, "2K")
            ?: throw IllegalArgumentException("No canvas for the format ${params.aspectRatio}")
        val native = model.id == ImageModels.nanoBanana3.id
        return Canvas(
            listOf(
                Part.Blob("image/png", Formats.canvas(width, height), referenceType = if (native) "BASE_IMAGE" else null),
                Part.Blob("image/png", Formats.fullMask(width, height), referenceType = if (native) "MASK" else null),
            ),
            Formats.sizeOfCanvas(width, height),
        )
    }

    /**
     * The prompts of [root] before a new one, with their files but without their images: each the user's prompt, then the model's answer as a
     * text that stands for its image ([PREVIOUS_IMAGE]). The model reads what the discussion asked, and what was given with it ("give him the
     * features of this character" and the portrait); the images, heavy with their signatures, stay home.
     *
     * The files go within the limits of a call, with [extraImages] and [extraBytes] the new prompt's own: those of the nearest prompts first, and
     * none of a prompt older than one whose files did not fit. A file that does not go (over the limits, one that [model] does not read, one that
     * is not there any more) is named in its place ([FILE_LEFT]), so that its prompt still makes sense. The text weighs nothing: every prompt goes.
     *
     * The answer tells the model that a prompt was answered: without it, Nano Banana 2 Lite answers every prompt of the history in one image (see
     * `ECARTS-API.adoc`). A model's text needs no thought signature.
     */
    internal fun promptHistory(
        project: Project,
        root: NodeId?,
        again: String? = null,
        model: ImageModel = ImageModels.default,
        extraImages: Int = 0,
        extraBytes: Long = 0,
    ): List<Content> {
        val node = root?.let { project[it] }?.takeIf { it.isRoot } ?: return emptyList()
        val turns = historyOf(node, again)
        // The files that can go of each prompt, then those that do, from the nearest prompt back.
        val readable = turns.map { turn -> turn.params.files.filter { model.takes(it) && Files.isRegularFile(store.image(it.file)) } }
        val sent = arrayOfNulls<List<PromptFile>>(turns.size)
        var images = extraImages
        var bytes = extraBytes
        for (i in turns.indices.reversed()) {
            val files = readable[i]
            val count = files.count { it.isImage }
            val size = files.sumOf { size(it.file) }
            if (images + count > MAX_IMAGES || bytes + size > MAX_BYTES) break
            images += count
            bytes += size
            sent[i] = files
        }
        return turns.flatMapIndexed { i, turn ->
            val going = sent[i].orEmpty()
            val parts = turn.params.files.map { file -> if (file in going) part(file) else Part.Text(FILE_LEFT.format(file.name)) }
            listOf(Content("user", parts + Part.Text(turn.prompt)), Content("model", listOf(Part.Text(PREVIOUS_IMAGE))))
        }
    }

    /**
     * The contents of a call that starts from the image [image] of [node]: the exchanges of its branch ([context]), as many as the limits of a call
     * let through ([trimContext]), each the user's prompt then the model's image with its signature; then [files] and [prompt]. The files given
     * with the prompts of the context go with them when [model] reads them: a sound given to a model that hears it does not go to one that would
     * be billed for it without hearing it.
     *
     * An image without a signature (one that the user brought, or one whose signature is lost) cannot be a model's answer: the API refuses it. The
     * context then starts from it, sent as the user's image.
     */
    internal fun contextContents(
        project: Project,
        node: NodeId,
        image: ImageId,
        files: List<Part>,
        prompt: String,
        extraImages: Int,
        extraBytes: Long = 0,
        model: ImageModel = ImageModels.default,
    ): List<Content> {
        val context = project.context(node, image).map { exchange -> exchange.copy(inputs = exchange.inputs.filter(model::takes)) }
        val exchanges = trimContext(context, extraImages, extraBytes = extraBytes)
        val contents = ArrayList<Content>()
        exchanges.forEach { exchange ->
            val signature = exchange.output.signature?.let(::readSignature)
            val output = blob(exchange.output.file, signature = signature)
            if (signature == null) {
                contents.clear()
                contents += Content("user", listOf(Part.Blob(output.mimeType, output.bytes), Part.Text(CURRENT_IMAGE)))
            } else {
                val inputs = exchange.inputs.filter { Files.isRegularFile(store.image(it.file)) }.map(::part)
                contents += Content("user", inputs + Part.Text(exchange.prompt.ifBlank { CURRENT_IMAGE }))
                contents += Content("model", listOf(output))
            }
        }
        contents += Content("user", files + Part.Text(prompt))
        // The user's image that starts the context, and the prompt after it, are one message: the roles alternate.
        return contents.fold(emptyList()) { merged, content ->
            val previous = merged.lastOrNull()
            if (previous?.role == content.role) merged.dropLast(1) + Content(content.role, previous.parts + content.parts) else merged + content
        }
    }

    /**
     * The last exchanges of [exchanges] that a call can take, the nearest ones: at most [MAX_IMAGES] images in all (with [extraImages], the call's
     * own), and [MAX_BYTES] of files and signatures (with [extraBytes], the call's own files). The last exchange, the image that the call starts
     * from, is always there.
     */
    internal fun trimContext(
        exchanges: List<Exchange>,
        extraImages: Int,
        maxImages: Int = MAX_IMAGES,
        maxBytes: Long = MAX_BYTES,
        extraBytes: Long = 0,
    ): List<Exchange> {
        var images = extraImages
        var bytes = extraBytes
        var first = exchanges.size
        for (i in exchanges.indices.reversed()) {
            val exchange = exchanges[i]
            val count = 1 + exchange.inputs.count { it.isImage }
            val size = size(exchange.output.file) + (exchange.output.signature?.let(::size) ?: 0L) + exchange.inputs.sumOf { size(it.file) }
            if (first < exchanges.size && (images + count > maxImages || bytes + size > maxBytes)) break
            images += count
            bytes += size
            first = i
        }
        return exchanges.drop(first)
    }

    private fun size(file: String): Long = try {
        Files.size(store.image(file))
    } catch (_: Exception) {
        0L
    }

    private fun readSignature(file: String): String? = try {
        Files.readString(store.image(file), Charsets.US_ASCII).trim().ifEmpty { null }
    } catch (_: Exception) {
        null
    }

    private fun blob(file: String, signature: String? = null, referenceType: String? = null): Part.Blob {
        val path = store.image(file)
        val mime = mimeTypeOf(file).takeIf { it.startsWith("image/") } ?: "image/png"
        return Part.Blob(mime, Files.readAllBytes(path), signature = signature, referenceType = referenceType)
    }

    /**
     * A file of a prompt, as the model reads it: a text as a text part, which every model takes, under its name; any other file as data, of its
     * type.
     */
    private fun part(file: PromptFile): Part {
        val path = store.image(file.file)
        return if (file.isText) {
            // A text in another encoding than UTF-8 goes with its odd letters replaced, rather than not at all.
            Part.Text("File \"${file.name}\":\n${String(Files.readAllBytes(path), Charsets.UTF_8)}")
        } else {
            Part.Blob(file.mimeType, Files.readAllBytes(path))
        }
    }

    public companion object {
        /** The images that a call takes at most (the references, the context, the mask): the API's limit. */
        public const val MAX_IMAGES: Int = 14

        /**
         * What a call sends at most, images and signatures. The API took requests of 147 MB (the doc says 20), but each call uploads it all: 64 MB
         * keep two exchanges of 2K images, whose signatures weigh 20 MB each, and about ten of 1K images (see ECARTS-API.adoc).
         */
        public const val MAX_BYTES: Long = 64L * 1024 * 1024

        /** What stands for a file of a prompt of a root's history that does not go with it ([promptHistory]): its name. */
        internal const val FILE_LEFT: String = "[file: %s]"

        /** The model's answer to a prompt of a root's history: the image that it made, which is not sent ([promptHistory]). */
        internal const val PREVIOUS_IMAGE: String = "[image]"

        /** Said to a model that takes no mask, with the image and the mask. */
        internal const val MASK_INSTRUCTION: String =
            "The second image is a black and white mask of the first one. Change only the area that is white in the mask, " +
                "and keep everything in the black area exactly as it is. Do not draw the mask."

        /**
         * Said before the prompt of an image of a custom format, drawn over a canvas of that format ([Formats]): the canvas only gives its size, and
         * the picture covers it all, with no margin of the canvas left (the model left some, once, when it was not said).
         */
        internal const val CANVAS_INSTRUCTION: String =
            "The image that is uniformly grey is a blank canvas, and the one that is all white is its mask: they only give the picture its " +
                "exact size and format. Draw the picture asked below over the whole canvas, edge to edge: nothing of the grey canvas remains, " +
                "and there is no border, margin or frame that the prompt does not ask for."

        /**
         * Said before the prompt of an outpainting ([Outpainting]): the new area is out of the picture, and the model draws it as what the picture
         * did not show, from its edges.
         */
        internal const val OUTPAINT_INSTRUCTION: String =
            "The white area of the mask is outside the original picture: extend the scene into it, as if the camera saw more, continuing what is " +
                "at the edges of the picture (its perspective, its light, its colours, its style), with no border, frame or seam. Keep the black " +
                "area as it is."

        /** Said with an image that the user brought, so that the model takes it as the one to work on. */
        internal const val CURRENT_IMAGE: String = "This is the current image."

        /** The prompt of a decomposition in layers, with what the user added. */
        public fun layersPrompt(hint: String): String = buildString {
            append("Decompose this image into separate layers, in z-order. ")
            append("Layer 0 is the background, with every element removed and the space behind them filled in. ")
            append("Each following layer is one main element of the image, on a transparent background. ")
            append("Every layer keeps the exact canvas size and the exact original pixel positions. ")
            append("Return between 3 and 6 images in all. Right before each image, write the name of its layer in two to four words, on a line of its own.")
            if (hint.isNotBlank()) append("\n\n").append(hint.trim())
        }

        /** The prompt of a segmentation, with what the user added; [marked]: a second image marks the object to cut out. */
        public fun segmentationPrompt(hint: String, marked: Boolean): String = buildString {
            if (marked) {
                append("The second image is the first one with an object marked in red (a box, an arrow or a dot). ")
                append("Segment and extract only that object from the first image, on a transparent background, ")
                append("keeping the original canvas size and position. Do not draw the red mark. ")
                append("Right before the image, write the name of the object in one to three words, on a line of its own.")
            } else {
                append("Segment and extract each distinct object of this image as a separate image: one image per object, ")
                append("on a transparent background, keeping the original canvas size and position. ")
                append("Right before each image, write the name of its object in one to three words, on a line of its own.")
            }
            if (hint.isNotBlank()) append("\n\n").append(hint.trim())
        }

        /** The width and height of the image [bytes] (PNG, JPEG, WEBP…); 0 by 0 for one that ImageIO cannot read. */
        public fun imageSize(bytes: ByteArray): Pair<Int, Int> {
            // A PNG says it in its header, without decoding it.
            if (bytes.size > 24 && bytes[0] == 0x89.toByte() && bytes[1] == 'P'.code.toByte()) {
                fun int(at: Int) = ((bytes[at].toInt() and 0xff) shl 24) or ((bytes[at + 1].toInt() and 0xff) shl 16) or
                    ((bytes[at + 2].toInt() and 0xff) shl 8) or (bytes[at + 3].toInt() and 0xff)
                return int(16) to int(20)
            }
            return try {
                ImageIO.createImageInputStream(ByteArrayInputStream(bytes)).use { input ->
                    val reader = ImageIO.getImageReaders(input).asSequence().firstOrNull() ?: return 0 to 0
                    try {
                        reader.input = input
                        reader.getWidth(0) to reader.getHeight(0)
                    } finally {
                        reader.dispose()
                    }
                }
            } catch (_: Exception) {
                0 to 0
            }
        }
    }
}

/** The side of the patches that the API counts a base image of a mask edit in. */
private const val MASK_PATCH = 32

/** The patches that a base image of a mask edit takes at most: the "2K budget", 2048² pixels in patches of 32 (see ECARTS-API.adoc). */
public const val MASK_PATCHES: Int = (2048 / MASK_PATCH) * (2048 / MASK_PATCH)

private fun maskPatches(width: Int, height: Int): Int = ((width + MASK_PATCH - 1) / MASK_PATCH) * ((height + MASK_PATCH - 1) / MASK_PATCH)

/**
 * The size at which an image of [width] × [height] is sent with a mask: as it is when it is in the 2K budget ([MASK_PATCHES]), else the
 * biggest one of its proportions that is. A 2K image of Nano Banana 3 (2720 × 1530 in 16:9) is in it; the API refused 2730 × 1536.
 */
public fun maskSize(width: Int, height: Int): Pair<Int, Int> {
    if (maskPatches(width, height) <= MASK_PATCHES) return width to height
    // The factor that makes the pixels the budget, then smaller, a pixel at a time, until the patches are too.
    var w = (width * kotlin.math.sqrt(2048.0 * 2048 / (width.toLong() * height))).toInt()
    while (w > 1) {
        val h = (height.toLong() * w / width).toInt().coerceAtLeast(1)
        if (maskPatches(w, h) <= MASK_PATCHES) return w to h
        w--
    }
    return 1 to 1
}
