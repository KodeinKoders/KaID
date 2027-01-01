package app.kaid.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.UUID

/** The id of a [Node] of a project: unique in its project, kept in `project.json`. */
@Serializable
@JvmInline
public value class NodeId(public val value: String) {
    override fun toString(): String = value

    public companion object {
        public fun random(): NodeId = NodeId(shortId())
    }
}

/** The id of an [Image] (a turn's image, or a version of a frame): unique in its project. */
@Serializable
@JvmInline
public value class ImageId(public val value: String) {
    override fun toString(): String = value

    public companion object {
        public fun random(): ImageId = ImageId(shortId())
    }
}

/** The id of a [Turn] or of a [Frame]: unique in its project. */
@Serializable
@JvmInline
public value class StepId(public val value: String) {
    override fun toString(): String = value

    public companion object {
        public fun random(): StepId = StepId(shortId())
    }
}

/** Twelve hexadecimal characters of a random UUID: enough for the few thousand ids of a project, short enough to be read in `project.json`. */
internal fun shortId(): String = UUID.randomUUID().toString().replace("-", "").take(12)

/** What made an image: the operation that the user ran, which the tree and the panel name. */
@Serializable
public enum class Operation {
    /** An image of the root, created from a prompt alone. */
    @SerialName("generation") Generation,

    /** A prompt applied to an image. */
    @SerialName("variation") Variation,

    /** A prompt applied to the zone of an image that a mask selects. */
    @SerialName("mask-edit") MaskEdit,

    /** One of the layers of an image (a background, or an element on a transparent background). */
    @SerialName("layers") Layers,

    /** One of the objects of an image, cut out on a transparent background. */
    @SerialName("segmentation") Segmentation,

    /** An image enlarged, with no prompt. */
    @SerialName("upscaling") Upscaling,

    /** An image whose frame was made bigger, what is out of it drawn by the model. */
    @SerialName("outpaint") Outpaint,

    /** An image that the user brought from a file, not made by a model: the first frame of a strip that has no parent ([Project.addImportedStrip]). */
    @SerialName("import") Import,
}

/**
 * A summary of the model's reasoning, received with an image when the call asked for it (`includeThoughts`), in the order it came.
 *
 * @property text The summary, in Markdown as the model writes it (its first line, in bold, is often a title).
 * @property image An image that the model drew while it reasoned (an interim render), a file of the project's `images` folder.
 */
@Serializable
public data class Thought(
    val text: String = "",
    val image: String? = null,
)

/**
 * An image of a project: a PNG file of its `images` folder, and how the model made it.
 *
 * @property file The name of the file in the project's `images` folder.
 * @property thoughts What the model thought while making it, when the call asked for it.
 * @property signature The file (in `images/`) of the `thoughtSignature` that the model gave with the image: sent back with it when it is in the
 *   context of a later call, which the API refuses without it (a model's image with no signature). Null for an image that a model did not make.
 *   A file, not a string of `project.json`: a signature is about as big as its image (a megabyte).
 * @property caption What the model wrote right before the image, when it named it (an object of a segmentation, a layer).
 * @property text What the model wrote with the image, when it wrote something (not its thoughts).
 * @property params What it was made with, when it is not what its frame says: a version made again with other parameters. Null otherwise.
 */
@Serializable
public data class Image(
    val id: ImageId,
    val file: String,
    val width: Int,
    val height: Int,
    val createdAt: Long = 0,
    val thoughts: List<Thought> = emptyList(),
    val signature: String? = null,
    val text: String? = null,
    val caption: String? = null,
    val params: Params? = null,
)

/**
 * A call that a turn or a frame made, and the tokens it was billed, which its cost is reckoned from ([cost]): kept with its step, so that a
 * version deleted afterwards still counts, since it was paid.
 *
 * @property model The model that it called, which sets the prices of its tokens.
 * @property input The tokens of what was sent: the prompt, the context, the images.
 * @property textOutput The tokens of what the model wrote and thought.
 * @property imageOutput The tokens of the images it drew.
 * @property images The images that it gave, of its step: one, or the layers or the objects of an image; none for a call that gave no image.
 */
@Serializable
public data class CallUsage(
    val model: String,
    val input: Int = 0,
    val textOutput: Int = 0,
    val imageOutput: Int = 0,
    val images: List<ImageId> = emptyList(),
)

/**
 * The parameters of a call: the model and what it lets the user choose.
 *
 * @property aspectRatio `imageConfig.aspectRatio` (`1:1`, `16:9`…), or a custom format that the API does not offer (`63:88`, see [Formats]).
 * @property imageSize `imageConfig.imageSize` (`1K`, `2K`…).
 * @property thinkingLevel `thinkingConfig.thinkingLevel` (`minimal`, `high`…), null for the model's default.
 * @property includeThoughts `thinkingConfig.includeThoughts`: the summaries of the model's reasoning come with the image.
 * @property transparent A PNG with an alpha channel, on a transparent background (the models that can).
 * @property files The files given to the model with the prompt (images, texts, PDFs, sounds, videos), copied in the project's folder.
 * @property references The images given with the prompt by the projects of before [files], which [migrated] makes files of the prompt.
 */
@Serializable
public data class Params(
    val model: String = ImageModels.default.id,
    val aspectRatio: String = ImageModels.DEFAULT_ASPECT_RATIO,
    val imageSize: String = "1K",
    val thinkingLevel: String? = null,
    val includeThoughts: Boolean = true,
    val transparent: Boolean = false,
    val files: List<PromptFile> = emptyList(),
    val references: List<String> = emptyList(),
) {
    /** These parameters with the [references] of an older project as [files]. */
    public fun migrated(): Params = if (references.isEmpty()) this else copy(files = references.map(PromptFile::of) + files, references = emptyList())

    /**
     * These parameters for [model]: a value that it does not offer is its first one ([ImageModel]), the default format for a format; a custom
     * format ([Formats]) stays, every model makes one.
     */
    public fun forModel(model: ImageModel): Params = copy(
        model = model.id,
        imageSize = if (imageSize in model.sizes) imageSize else model.sizes.first(),
        aspectRatio = when {
            aspectRatio in model.aspectRatios || Formats.isCustom(aspectRatio) -> aspectRatio
            ImageModels.DEFAULT_ASPECT_RATIO in model.aspectRatios -> ImageModels.DEFAULT_ASPECT_RATIO
            else -> model.aspectRatios.first()
        },
        thinkingLevel = when {
            model.thinkingLevels.isEmpty() -> null
            thinkingLevel in model.thinkingLevels -> thinkingLevel
            else -> model.thinkingLevels.first()
        },
        transparent = transparent && model.transparent,
    )
}

/**
 * A prompt of a root and the images it made, 1 to 4 calls in parallel, with the prompts of the root before it but not their images.
 *
 * @property count How many images were asked: those that are not yet in [images] are coming, or failed.
 * @property history How many prompts of the root went with it ([Generator.promptHistory]): none in a project of a KaID that sent the prompt alone.
 * @property calls The calls that it made, and what they were billed: none in a project of a KaID that did not keep them.
 */
@Serializable
public data class Turn(
    val id: StepId,
    val prompt: String,
    val params: Params,
    val count: Int = 1,
    val images: List<Image> = emptyList(),
    val createdAt: Long = 0,
    val history: Int = 0,
    val calls: List<CallUsage> = emptyList(),
)

/**
 * An image of a strip, in one or more versions (A, B, C, D: the same call made several times in parallel).
 *
 * @property title A short name, which the film strip shows (the prompt's start, until the user renames it).
 * @property retained The version that the strip goes on from ([versions]' index): the one that the film strip shows. While no version has a
 *   continuation it is the first one, and it can change.
 * @property outpaint The frame of an [Operation.Outpaint]: the canvas and where the image is on it, to make the step again.
 * @property mask The mask that the call was given (a file of the project's `images` folder), for [Operation.MaskEdit] and [Operation.Outpaint].
 * @property count How many versions were asked: those that are not yet in [versions] are coming, or failed.
 * @property calls The calls that it made, and what they were billed: none in a project of a KaID that did not keep them.
 */
@Serializable
public data class Frame(
    val id: StepId,
    val operation: Operation,
    val title: String,
    val prompt: String,
    val params: Params,
    val versions: List<Image> = emptyList(),
    val retained: Int = 0,
    val mask: String? = null,
    val outpaint: OutpaintPlan? = null,
    val count: Int = 1,
    val createdAt: Long = 0,
    val calls: List<CallUsage> = emptyList(),
) {
    /** The version that the strip shows and goes on from ([retained]), null while none came. */
    val shown: Image? get() = versions.getOrNull(retained) ?: versions.firstOrNull()
}

/** Whether a node is the root of a discussion (a conversation of [Turn]s) or a strip (a sequence of [Frame]s). */
@Serializable
public enum class NodeKind {
    @SerialName("root") Root,
    @SerialName("strip") Strip,
}

/**
 * A node of a discussion's tree.
 *
 * @property parent The node that this one comes from; null for a root, and for a strip that starts from an image that the user brought
 *   ([Operation.Import]).
 * @property origin The image of [parent] that this node starts from: an image of one of its turns for a root's child, the retained version of
 *   its last frame for a strip's child.
 * @property name The name that the user gave; null to show the default one ([displayName]).
 * @property model The model that the node was made with: the one of its first turn or frame, which the tree shows.
 */
@Serializable
public data class Node(
    val id: NodeId,
    val kind: NodeKind,
    val parent: NodeId? = null,
    val origin: ImageId? = null,
    val name: String? = null,
    val model: String = ImageModels.default.id,
    val turns: List<Turn> = emptyList(),
    val frames: List<Frame> = emptyList(),
    val createdAt: Long = 0,
) {
    val isRoot: Boolean get() = kind == NodeKind.Root

    /** The images of a root, turn after turn, in the order the conversation shows them (those that came). */
    val rootImages: List<Image> get() = turns.flatMap { it.images }

    /** The name that the tree shows: the user's, else the first prompt (a root) or the first frame's title (a strip). */
    val displayName: String
        get() = name ?: when (kind) {
            NodeKind.Root -> turns.firstOrNull()?.prompt?.let(::titleOf) ?: ""
            NodeKind.Strip -> frames.firstOrNull()?.title ?: ""
        }

    /** The image that this node shows in the tree: the last one that came. */
    val thumbnail: Image?
        get() = when (kind) {
            NodeKind.Root -> rootImages.lastOrNull()
            NodeKind.Strip -> frames.lastOrNull { it.shown != null }?.shown
        }
}

/**
 * A project: a folder on disk, which holds the trees of its discussions (`project.json`) and their images.
 *
 * @property nodes Every node of every discussion: the roots in the order of the discussions, a node's children in the order they were made.
 */
@Serializable
public data class Project(
    val version: Int = 1,
    val nodes: List<Node> = emptyList(),
) {
    /** The roots of the discussions, in their order. */
    val roots: List<Node> get() = nodes.filter { it.isRoot }

    /** The nodes that have no parent, in their order, which the tree shows first: the roots, and the strips that start from a file. */
    val tops: List<Node> get() = nodes.filter { it.parent == null }

    public operator fun get(id: NodeId): Node? = nodes.firstOrNull { it.id == id }

    public fun node(id: NodeId): Node = get(id) ?: throw NoSuchElementException("No node $id")

    /** The children of [id], in the order they were made. */
    public fun children(id: NodeId): List<Node> = nodes.filter { it.parent == id }

    /** The children of [id] that start from its image [image]. */
    public fun childrenOf(id: NodeId, image: ImageId): List<Node> = nodes.filter { it.parent == id && it.origin == image }

    /** [id] and every node under it, parents before their children. */
    public fun subtree(id: NodeId): List<Node> {
        val result = ArrayList<Node>()
        fun walk(node: Node) {
            result += node
            children(node.id).forEach(::walk)
        }
        get(id)?.let(::walk)
        return result
    }

    /** The ancestors of [id], from its parent to its root. */
    public fun ancestors(id: NodeId): List<Node> {
        val result = ArrayList<Node>()
        var parent = get(id)?.parent
        while (parent != null) {
            val node = get(parent) ?: break
            result += node
            parent = node.parent
        }
        return result
    }

    /** The top of the tree that [id] is in ([tops]): the root of its discussion, or a strip that starts from a file. */
    public fun rootOf(id: NodeId): Node = ancestors(id).lastOrNull() ?: node(id)

    /** How deep [id] is in its tree: 0 for a root. */
    public fun depth(id: NodeId): Int = ancestors(id).size

    /** Every image file that the project uses (images, thoughts' images, masks, references): what is not one of them can be deleted. */
    public fun files(): Set<String> = buildSet {
        fun image(image: Image) {
            add(image.file)
            image.signature?.let(::add)
            image.thoughts.forEach { thought -> thought.image?.let(::add) }
        }
        nodes.forEach { node ->
            node.turns.forEach { turn ->
                turn.images.forEach(::image)
                turn.params.files.forEach { add(it.file) }
                addAll(turn.params.references)
            }
            node.frames.forEach { frame ->
                frame.versions.forEach(::image)
                frame.mask?.let(::add)
                frame.params.files.forEach { add(it.file) }
                addAll(frame.params.references)
            }
        }
    }

    /** Replaces the node of the same id as [node] by it, where it is. */
    public fun with(node: Node): Project = copy(nodes = nodes.map { if (it.id == node.id) node else it })
}

/** The title of an image or a discussion from its [prompt]: its first line, cut after a few words. */
public fun titleOf(prompt: String, maxLength: Int = 40): String {
    val line = prompt.trim().lineSequence().firstOrNull()?.trim().orEmpty()
    if (line.length <= maxLength) return line
    val cut = line.take(maxLength)
    val space = cut.lastIndexOf(' ')
    return (if (space > maxLength / 2) cut.take(space) else cut).trimEnd(',', ';', ':', '.', ' ') + "…"
}
