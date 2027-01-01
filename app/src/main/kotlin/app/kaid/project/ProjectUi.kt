package app.kaid.project

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.kaid.core.Action
import app.kaid.core.Frame
import app.kaid.core.Image
import app.kaid.core.ImageModel
import app.kaid.core.ImageId
import app.kaid.core.Formats
import app.kaid.core.ImageModels
import app.kaid.core.Node
import app.kaid.core.NodeId
import app.kaid.core.Params
import app.kaid.core.drawsOverCanvas
import app.kaid.core.forSource
import app.kaid.core.Placement
import app.kaid.core.Project
import app.kaid.core.ProjectSession
import app.kaid.core.StepId
import app.kaid.core.Turn
import app.kaid.core.continuation
import app.kaid.core.position

/** The tabs of the right panel. */
internal enum class SideTab { Params, Thoughts, Info }

/**
 * What a project's window shows and edits, apart from the tree itself ([ProjectSession]): the node and the image that are selected, the composer's
 * prompt and parameters, the panels that are open.
 *
 * The selection is by the stable ids of the model: a node, and in it a frame ([StepId]) and a version, or a root's image. A cut moves frames to
 * other nodes: [resolve] finds them where they are.
 */
internal class ProjectUi(val session: ProjectSession) {
    var node by mutableStateOf<NodeId?>(null)
        private set

    init {
        // The files of the prompt being written are files of the project's folder before a call names them.
        session.held = { params.files.map { it.file }.toSet() }
    }

    /**
     * True while the user writes the first prompt of a new discussion ("+"): no node is selected, the composer makes a root with the parameters of
     * the panel. An empty project is in this state too ([newDiscussion]).
     */
    var drafting by mutableStateOf(false)
        private set

    /** The parameters that a new discussion starts with: those of the settings (the default model, the thoughts). */
    var newDiscussionParams: () -> Params = { Params() }

    /** Whether the composer starts a new discussion: the user asked for one, or there is nothing else to select. */
    val newDiscussion: Boolean get() = drafting || node == null

    /** The frame of a strip that is shown; null for the last one. */
    var frame by mutableStateOf<StepId?>(null)
        private set

    /**
     * The version of [frame] that is shown; null for the retained one, or, for a frame of layers or objects, all of them together (a click on the
     * frame in the line, rather than on one of its versions).
     */
    var version by mutableStateOf<Int?>(null)
        private set

    /**
     * The image of a root that is selected; null for none (the root's conversation, whose composer prompts again). A selected image of a root is
     * shown as the first image of a strip: the one of [originStrip], or a strip that does not exist yet, which its first call makes.
     */
    var rootImage by mutableStateOf<ImageId?>(null)
        private set

    /**
     * The strip shown from the selected image, first of its film, when the user came from it: from [rootImage] when several start from it, or from
     * a frame of a strip, whose strip the window would show otherwise ([stripShownFrom]).
     */
    var originStrip by mutableStateOf<NodeId?>(null)
        private set

    var prompt by mutableStateOf("")
    var params by mutableStateOf(Params())

    /** How many images a new prompt makes in parallel: 1, or what the user chose last (the settings keep it). */
    var parallel by mutableIntStateOf(1)

    /** How many versions a change makes in parallel: 1, or what the user chose last (the settings keep it), in the mask editor as well. */
    var versions by mutableIntStateOf(1)

    /** The thinking level of a segmentation, in its panel and in the mask editor's object tool: minimal, or what the user chose last (the settings keep it). */
    var segmentationThinking by mutableStateOf("minimal")

    /** How the outpainting being set up makes the frame bigger: kept from one image to the next, while the window is open. */
    var outpaint by mutableStateOf(OutpaintSetup())

    /** The last custom format written in the panel (`63:88`), which its "Personnalisé" chooses again: kept in the settings. */
    var customFormat by mutableStateOf(DEFAULT_CUSTOM_FORMAT)

    /**
     * The images that the next prompt's call adds to its files: the canvas of a custom format and its mask, for a first image of it or one from an
     * image of another format ([drawsOverCanvas]); none for an action, or for an image that keeps its format.
     */
    fun canvasImages(): Int = if (drawsOverCanvas()) 2 else 0

    /**
     * Whether the next prompt's call draws over a canvas of its custom format, which no size of the panel's model can be: a format more elongated
     * than 4:1 needs 2K, which Nano Banana 2 Lite does not make. The composer waits.
     */
    fun canvasImpossible(): Boolean =
        drawsOverCanvas() && app.kaid.core.Formats.canvasSizes(params.aspectRatio, ImageModels.of(params.model).sizes).isEmpty()

    private fun drawsOverCanvas(): Boolean {
        val selection = if (newDiscussion) null else resolve(session.project.value)
        if (actionOn(selection).let { it != null && it.tool != app.kaid.core.Tool.Variation }) return false
        return params.drawsOverCanvas(selection?.image)
    }

    var tab by mutableStateOf(SideTab.Params)

    /** The nodes whose children the tree shows. */
    var expanded by mutableStateOf(setOf<NodeId>())

    /** The image shown alone, big (a click on the stage's image). */
    var zoomed by mutableStateOf<Image?>(null)

    var showSegmentation by mutableStateOf(false)

    /**
     * The nodes chosen together in the tree, two or more (⌘-click, ⇧-click): the menu of their rows, ⌫ and ⌘E act on them all. Empty when only
     * [node] is chosen. The window keeps showing [node].
     */
    var marked by mutableStateOf(setOf<NodeId>())
        private set

    /** Where a ⇧-click's range starts: the node ⌘-clicked last, or the one shown. */
    private var anchor: NodeId? = null

    /** The nodes of [marked] that [project] still has, in its order. */
    fun markedIn(project: Project): List<NodeId> = if (marked.isEmpty()) emptyList() else project.nodes.map { it.id }.filter { it in marked }

    /**
     * A click with ⌘ or ⇧ ([range]) on [id] in the tree, whose rows are [order]: ⌘ adds the node to the chosen ones or takes it away, ⇧ chooses
     * the rows from the anchor to it. When one node is left chosen, it is the selection again.
     */
    fun mark(id: NodeId, order: List<NodeId>, range: Boolean, project: Project = session.project.value) {
        val shown = shownNode(project)
        val chosen = if (range) {
            val from = order.indexOf(anchor ?: shown)
            val to = order.indexOf(id)
            if (from < 0 || to < 0) setOf(id) else order.subList(minOf(from, to), maxOf(from, to) + 1).toSet()
        } else {
            anchor = id
            val current = marked.ifEmpty { setOfNotNull(shown) }
            if (id in current) current - id else current + id
        }
        when (chosen.size) {
            0 -> marked = emptySet()
            1 -> {
                val only = chosen.single()
                if (only != shown) select(only, project)
                marked = emptySet()
            }
            else -> marked = chosen
        }
    }

    /** Forgets the nodes chosen together: only [node] is chosen. */
    fun unmark() {
        marked = emptySet()
        anchor = null
    }

    /** The layers or the objects that the stage hides, by frame: their indexes in its versions. */
    var hiddenParts by mutableStateOf(mapOf<StepId, Set<Int>>())

    /** Shows the layer or object [index] of [frame] on the stage if it is hidden, hides it otherwise. */
    fun togglePart(frame: StepId, index: Int) {
        val hidden = hiddenParts[frame].orEmpty()
        hiddenParts = hiddenParts + (frame to if (index in hidden) hidden - index else hidden + index)
    }

    /** Keeps [hiddenParts] of [frame] on the same layers once its version [index] is deleted: those after it move down by one. */
    fun partDeleted(frame: StepId, index: Int) {
        val hidden = hiddenParts[frame] ?: return
        hiddenParts = hiddenParts + (frame to hidden.mapNotNull { if (it == index) null else if (it > index) it - 1 else it }.toSet())
    }

    /** The node whose name is edited in the tree (F2). */
    var renaming by mutableStateOf<NodeId?>(null)

    /** What waits for the user's confirmation (a deletion). */
    var confirm by mutableStateOf<Confirmation?>(null)

    /**
     * The action that the composer sets up on an image, other than a variation (the composer's own): a mask edit, whose mask is drawn on the stage,
     * the layers, the objects, an upscale. All in the window, not in the right panel nor in a window of their own (the user's choice). It lasts while
     * its image is the selected one and the panel's model offers it ([actionOn]).
     */
    var action by mutableStateOf<ImageAction?>(null)

    /** The size that an upscale ([action]) makes, chosen in the right panel; null for the first that enlarges the image ([toolParams]). */
    var upscaleTarget by mutableStateOf<String?>(null)

    /** The mask of the mask edit ([action]), once its image is decoded: drawn on the stage, sent by the composer. */
    var mask by mutableStateOf<app.kaid.mask.MaskEditorState?>(null)

    /** The mask that the editor starts with: the objects of a segmentation ("Utiliser comme masque"), white where they are. */
    var initialMask by mutableStateOf<java.awt.image.BufferedImage?>(null)

    /** [action] while it is on the image of [selection], and the panel's model offers it; null otherwise (a variation). */
    fun actionOn(selection: Resolved?): ImageAction? {
        val action = action ?: return null
        val image = selection?.image ?: return null
        if (selection.node.id != action.ref.node || image.id != action.ref.image) return null
        return action.takeIf { ImageModels.of(params.model).offers(it.tool) }
    }

    /** The mask of [selection]'s mask edit, once it is decoded. */
    fun maskOn(selection: Resolved?): app.kaid.mask.MaskEditorState? = mask.takeIf { actionOn(selection)?.tool == app.kaid.core.Tool.MaskEdit }

    /** Whether files are dragged over the window: the prompt that would take them says so. */
    var draggingFiles by mutableStateOf(false)

    /** A short message at the bottom of the window (copied, exported…). */
    var toast by mutableStateOf<String?>(null)

    /** The texts of the window's language, for what runs out of a composition (a file dialog's title). */
    var strings: app.kaid.ui.Strings = app.kaid.ui.French

    /** Incremented to give the focus to the composer's prompt. */
    var focusPrompt by mutableIntStateOf(0)

    /** Selects [node], its last frame (or no image of a root), and takes its parameters for the next call. */
    fun select(node: NodeId?, project: Project = session.project.value) {
        this.node = node
        drafting = false
        unmark()
        frame = null
        version = null
        rootImage = null
        originStrip = null
        action = null
        val n = node?.let { project[it] } ?: return
        expanded = expanded + project.ancestors(n.id).map { it.id }
        // The node's parameters, but the files of the prompt being written, which stay with it.
        lastParams(n)?.let { params = it.forModel(ImageModels.of(it.model)).copy(files = params.files) }
    }

    /**
     * Gives the panel the parameters of the image of [selection], so that a variation is made as it was unless the user chooses otherwise: its
     * model (the default one for a model no longer offered), size, thinking level, thoughts and transparent background, and its format
     * ([imageFormat]); the files of the prompt being written stay. The thinking of an image that a tool made at its own level (an upscale, the
     * layers, the objects) is not the user's: the panel keeps its own.
     */
    fun takeParamsOf(selection: Resolved) {
        val image = selection.image ?: return
        val made = image.params ?: selection.frame?.params ?: selection.turnOf(image)?.params ?: return
        val model = ImageModels.of(made.model)
        val toolThinking = selection.frame?.operation in TOOL_THINKING
        val next = params.copy(
            model = model.id,
            imageSize = made.imageSize,
            transparent = made.transparent,
            thinkingLevel = if (toolThinking) params.thinkingLevel else made.thinkingLevel ?: params.thinkingLevel,
            includeThoughts = if (toolThinking) params.includeThoughts else made.includeThoughts,
            aspectRatio = imageFormat(image, made.aspectRatio, model),
        ).forModel(model)
        params = next
        if (Formats.isCustom(next.aspectRatio)) customFormat = next.aspectRatio
    }

    /**
     * The format of [image], asked at [asked], for [model]: the format it was asked at, when it is of it (an API's format within [ASKED_FORMAT]
     * that is the nearest to it, as the API rounds the sides of its images; a custom one within [Formats.SAME_FORMAT]); else the one of its pixels,
     * written as a custom format when the API has none such (a 63:88 card of 800 × 1120 with a bleed of 40 pixels, 880 × 1200, is 11:15); the
     * panel's for a format that the model does not have.
     */
    private fun imageFormat(image: Image, asked: String, model: ImageModel): String {
        val value = Formats.valueOf(asked)
        val ofTheApi = value != null && !Formats.isCustom(asked) &&
            kotlin.math.abs(image.width.toDouble() / image.height / value - 1) <= ASKED_FORMAT &&
            formatOf(image.width, image.height, nearestOnly = true) == asked
        val format = if (ofTheApi) asked else formatOf(image.width, image.height, listOf(asked, params.aspectRatio, customFormat))
        return if (format in model.aspectRatios || Formats.isCustom(format)) format else params.aspectRatio
    }

    private fun lastParams(node: Node): Params? = node.frames.lastOrNull()?.params ?: node.turns.lastOrNull()?.params

    /** Shows the frame [step] of the selected strip, at its version [version] (null: the retained one). */
    fun selectFrame(step: StepId, version: Int? = null) {
        frame = step
        this.version = version
        originStrip = null
    }

    /**
     * Selects the image [image] of the root that is selected, shown as the first image of [strip], or of the first strip that starts from it, or of
     * a strip to come; null goes back to the root's conversation. Nothing is made: a strip is made by the first call from the image.
     */
    fun selectRootImage(image: ImageId?, strip: NodeId? = null) {
        rootImage = image
        originStrip = strip?.takeIf { image != null }
        frame = null
        version = null
    }

    /** The strip that the selected image of a root is shown in: [originStrip], or the first that starts from it; null for one to come. */
    fun stripOfRootImage(project: Project): Node? {
        val root = node ?: return null
        val image = rootImage ?: return null
        val children = project.childrenOf(root, image)
        return children.firstOrNull { it.id == originStrip } ?: children.firstOrNull()
    }

    /**
     * The strip that the window shows from the selected image, which is its first: for an image of a root, [stripOfRootImage]; for a frame of a
     * strip, [originStrip] when the user came from it, which starts from that image. Null when the selection is shown where it is.
     */
    fun stripShownFrom(project: Project): Node? {
        val n = node?.let { project[it] } ?: return null
        if (n.isRoot) return stripOfRootImage(project)
        val id = originStrip ?: return null
        val image = resolve(project)?.image ?: return null
        return project[id]?.takeIf { it.parent == n.id && it.origin == image.id }
    }

    /** The node that the window shows: the strip shown from the selected image ([stripShownFrom]) rather than its node, which the tree marks. */
    fun shownNode(project: Project): NodeId? = stripShownFrom(project)?.id ?: node

    /**
     * Shows the node that [strip] starts from: its discussion, or the strip before it with the image that [strip] starts from selected there.
     */
    fun showOriginInParent(strip: Node, project: Project = session.project.value) {
        val parent = strip.parent?.let { project[it] } ?: return
        select(parent.id, project)
        if (parent.isRoot) return
        val position = strip.origin?.let { project.position(parent.id, it) } ?: return
        selectFrame(parent.frames[position.frameIndex].id, position.versionIndex)
    }

    /**
     * Selects the image that [strip] starts from, shown first of its film in [strip] itself: an image of a root, or a frame's version of the strip
     * before it. The calls from it start from that image, where it is.
     */
    fun selectOrigin(strip: Node, project: Project = session.project.value) {
        val parent = strip.parent?.let { project[it] } ?: return
        val origin = strip.origin ?: return
        select(parent.id, project)
        if (parent.isRoot) {
            selectRootImage(origin, strip.id)
        } else {
            project.position(parent.id, origin)?.let { selectFrame(parent.frames[it.frameIndex].id, it.versionIndex) }
            originStrip = strip.id
        }
    }

    /** Selects where an action that started went: the node, and its new frame. */
    fun selectTarget(target: Placement.Target, project: Project = session.project.value) {
        node = target.node
        drafting = false
        val n = project[target.node]
        frame = if (n?.isRoot == true) null else target.frame
        version = null
        rootImage = null
        originStrip = null
        if (n != null) expanded = expanded + project.ancestors(n.id).map { it.id }
    }

    /** Where the selection is in [project]: the node, its frame and version, or its root image. */
    fun resolve(project: Project): Resolved? {
        val n = node?.let { project[it] } ?: return null
        if (n.isRoot) {
            val image = rootImage?.let { id -> n.rootImages.firstOrNull { it.id == id } }
            return Resolved(n, null, -1, -1, image)
        }
        if (n.frames.isEmpty()) return Resolved(n, null, -1, -1, null)
        val index = frame?.let { step -> n.frames.indexOfFirst { it.id == step } }?.takeIf { it >= 0 } ?: n.frames.lastIndex
        val f = n.frames[index]
        val v = (version ?: f.retained).coerceIn(0, (f.versions.size - 1).coerceAtLeast(0))
        return Resolved(n, f, index, v, f.versions.getOrNull(v))
    }

    /**
     * Starts a new strip, with no parent, from each image file of [paths] (the user's choice: an image of theirs to change, enlarge, cut out…),
     * and selects the last one; says which files are not images that KaID reads. Each strip takes the panel's parameters, at the format and the
     * size of its image ([importParams]).
     */
    suspend fun importImages(paths: List<java.nio.file.Path>) {
        var last: NodeId? = null
        val refused = ArrayList<String>()
        for (path in paths) {
            try {
                last = session.importImage(path, ::decodedAsPng) { width, height -> importParams(width, height) }
            } catch (_: app.kaid.core.NotAnImage) {
                refused += path.fileName.toString()
            } catch (e: java.io.IOException) {
                logger.warn("Cannot import {}", path, e)
                refused += path.fileName.toString()
            }
        }
        last?.let { id ->
            select(id)
            resolve(session.project.value)?.let(::takeParamsOf)
        }
        if (refused.isNotEmpty()) toast = strings.notImages(refused)
    }

    /**
     * The parameters that the panel shows for an image of [width] × [height] that the user brought: the panel's, without the files of the prompt
     * being written, at the format of its pixels and the size of its longer side.
     */
    internal fun importParams(width: Int, height: Int): Params {
        val model = ImageModels.of(params.model)
        val longer = maxOf(width, height)
        val size = when {
            longer <= 1536 -> "1K"
            longer <= 3072 -> "2K"
            else -> "4K"
        }
        val format = formatOf(width, height, listOf(customFormat))
        return params.copy(files = emptyList(), imageSize = size, aspectRatio = format).forModel(model)
    }

    /**
     * Starts a new discussion where the project's are shown ("+"): nothing is selected, the panel takes the parameters of [newDiscussionParams],
     * and the composer takes the focus.
     */
    fun startNewDiscussion() {
        drafting = true
        unmark()
        node = null
        frame = null
        version = null
        rootImage = null
        originStrip = null
        action = null
        // The files of the prompt being written stay with it, as they do when a node is selected.
        params = newDiscussionParams().let { it.copy(files = (params.files + it.files).distinct()) }
        tab = SideTab.Params
        focusPrompt++
    }

    /** The node selected when [project] no longer has the one that was (deleted, merged): its parent, or the first root. */
    fun ensureSelection(project: Project) {
        if (drafting) return
        val n = node
        if (n != null && project[n] != null) {
            // A frame that moved to another node (a cut, a sibling branch) is followed there.
            val step = frame
            if (step != null && project.node(n).frames.none { it.id == step }) {
                project.nodes.firstOrNull { node -> node.frames.any { it.id == step } }?.let { node = it.id }
            }
            return
        }
        node = project.tops.firstOrNull()?.id
        frame = null
        version = null
        rootImage = null
        originStrip = null
    }

    /**
     * Runs the composer: a new prompt of the selected root, or a change of the selected image, with the parameters of the panel. Returns false when
     * there is nothing to run.
     */
    fun run(project: Project): Boolean {
        val text = prompt.trim()
        if (text.isEmpty()) return false
        if (newDiscussion) {
            val target = session.start(Action.Generate(text, params.forSource(null)), parallel) ?: return false
            prompt = ""
            params = params.copy(files = emptyList())
            selectTarget(target)
            return true
        }
        val selection = resolve(project) ?: return false
        val target = if (selection.node.isRoot) {
            val image = selection.image
            if (image != null) {
                session.start(Action.Variation(selection.node.id, image.id, text, params.forSource(image)), versions)
            } else {
                session.start(Action.Generate(text, params.forSource(null), selection.node.id), parallel)
            }
        } else {
            val image = selection.image ?: return false
            session.start(Action.Variation(selection.node.id, image.id, text, params.forSource(image)), versions)
        } ?: return false
        // The files went with this prompt: the next one starts without.
        prompt = ""
        params = params.copy(files = emptyList())
        selectTarget(target)
        return true
    }

    /**
     * Makes the last prompt of the selected root again, into [parallel] new images, with the parameters of the panel: a new turn, with the history
     * that prompt had ([app.kaid.core.historyOf]). The prompt being written stays.
     */
    fun generateAgain(project: Project): Boolean {
        val root = resolve(project)?.node?.takeIf { it.isRoot } ?: return false
        val last = root.turns.lastOrNull { it.prompt.isNotBlank() } ?: return false
        // With the files it had, not those of the prompt being written.
        val target = session.start(Action.Generate(last.prompt, params.copy(files = last.params.files).forSource(null), root.id, again = true), parallel) ?: return false
        selectTarget(target)
        return true
    }

    /**
     * Makes the selected frame again, into [versions] new versions, with the parameters of the panel: what made it (its prompt, its mask), from
     * the same image, with the same history. The prompt being written stays.
     */
    suspend fun generateVersions(project: Project) {
        val selection = resolve(project) ?: return
        val frame = selection.frame ?: return
        val action = actionAgain(project, selection.node, selection.frameIndex, params, session.store) ?: return
        if (session.addVersions(frame.id, action, versions)) selectFrame(frame.id)
    }

    /** Starts [action], [count] times in parallel, from the image of the selection, and selects where it went; false if it could not start. */
    fun start(action: Action, count: Int = 1, mask: String? = null, title: String? = null): Boolean {
        val target = session.start(action, count, mask = mask, title = title) ?: return false
        selectTarget(target)
        return true
    }

    /**
     * Starts the outpainting of [ref] by [plan] with [prompt], in [versions] parallel: its base image and mask made off the UI thread, the mask
     * written in the project for the frame to keep.
     */
    suspend fun outpaint(ref: ImageRef, source: Image, plan: app.kaid.core.OutpaintPlan, params: Params, prompt: String, title: String): Boolean {
        val composition = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            app.kaid.core.Outpainting.compose(java.nio.file.Files.readAllBytes(session.store.image(source.file)), plan)
        }
        val name = session.writeFile(composition.mask)
        return start(Action.Outpaint(ref.node, ref.image, prompt.trim(), params, plan, composition), versions, mask = name, title = title)
    }
}

/**
 * What makes the frame [frameIndex] of [node] again with [panel], from the image it was made from: null for a frame that cannot be (layers or
 * objects, made at once by one call; an image brought).
 */
internal suspend fun actionAgain(project: Project, node: Node, frameIndex: Int, panel: Params, store: app.kaid.core.ProjectStore): Action? {
    val frame = node.frames.getOrNull(frameIndex) ?: return null
    // The panel's parameters, with the files that the frame's prompt had (an upscale had none).
    val params = panel.copy(files = frame.params.files)
    val (source, image) = sourceRefOf(project, node, frameIndex) ?: return null
    return when (frame.operation) {
        app.kaid.core.Operation.Variation -> Action.Variation(source, image.id, frame.prompt, params.forSource(image))
        app.kaid.core.Operation.Upscaling -> Action.Upscale(source, image.id, params)
        app.kaid.core.Operation.MaskEdit -> {
            val maskFile = frame.mask ?: return null
            // The mask is at the size the image was sent at (the 2K budget): the image is made as small again.
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val mask = java.nio.file.Files.readAllBytes(store.image(maskFile))
                val (w, h) = app.kaid.core.maskSize(image.width, image.height)
                val base = if (w != image.width || h != image.height) {
                    val picture = javax.imageio.ImageIO.read(store.image(image.file).toFile()) ?: return@withContext null
                    app.kaid.mask.pngBytes(app.kaid.mask.resized(picture, w, h))
                } else {
                    null
                }
                Action.MaskEdit(source, image.id, frame.prompt, params, mask, base)
            }
        }
        app.kaid.core.Operation.Outpaint -> {
            val plan = frame.outpaint ?: return null
            // The same frame, from the same image.
            val composition = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                app.kaid.core.Outpainting.compose(java.nio.file.Files.readAllBytes(store.image(image.file)), plan)
            }
            Action.Outpaint(source, image.id, frame.prompt, params, plan, composition)
        }
        else -> null
    }
}

/** Whether the frame can be made again into new versions ([actionAgain]). */
internal val Frame.canBeMadeAgain: Boolean
    get() = operation == app.kaid.core.Operation.Variation || operation == app.kaid.core.Operation.Upscaling ||
        (operation == app.kaid.core.Operation.MaskEdit && mask != null) || (operation == app.kaid.core.Operation.Outpaint && outpaint != null)

/** The selection, found in the project. */
internal data class Resolved(
    val node: Node,
    val frame: Frame?,
    val frameIndex: Int,
    val versionIndex: Int,
    val image: Image?,
) {
    /** The turn of a root that has [image]. */
    fun turnOf(image: Image): Turn? = node.turns.firstOrNull { turn -> turn.images.any { it.id == image.id } }
}

/** An image of a node, that an action works on. */
internal data class ImageRef(val node: NodeId, val image: ImageId)

/** The action [tool] that the composer sets up on the image [ref]. */
internal data class ImageAction(val tool: app.kaid.core.Tool, val ref: ImageRef)

/** A question before something that cannot be undone. */
internal data class Confirmation(val title: String, val text: String, val action: String, val onConfirm: () -> Unit)

/** What the composer's action does from [image] of [node] (see [continuation]). */
internal fun Project.continuationOf(node: Node, image: Image?): app.kaid.core.Continuation =
    continuation(node.id, image?.id?.takeIf { position(node.id, it) != null })

/** The custom format that the panel offers until the user writes one: a poker card, 63 × 88 mm. */
internal const val DEFAULT_CUSTOM_FORMAT: String = "63:88"

/** How far an image may be from the API's format it was asked at and still be of it: the API rounds its sides (NB2 Lite's 1:8 is 352 × 2928). */
private const val ASKED_FORMAT = 0.04

/** The operations whose call thinks at a level of its own, not the panel's. */
private val TOOL_THINKING = setOf(app.kaid.core.Operation.Upscaling, app.kaid.core.Operation.Layers, app.kaid.core.Operation.Segmentation)

/**
 * How an outpainting makes the frame of an image bigger: by [horizontal] and [vertical], in percents of the image's sides or in its [pixels], the
 * image at [anchor] in the new frame. The texts are as they are typed.
 */
internal data class OutpaintSetup(
    val pixels: Boolean = false,
    val horizontal: String = "50",
    val vertical: String = "0",
    val anchor: app.kaid.core.Anchor = app.kaid.core.Anchor.Center,
) {
    /** The pixels added to the width and the height of an image of [width] × [height]; null for a text that is not a number, or is negative. */
    fun added(width: Int, height: Int): Pair<Int, Int>? {
        fun amount(text: String, side: Int): Int? {
            val value = text.trim().replace(',', '.').ifEmpty { "0" }.toDoubleOrNull()?.takeIf { it >= 0 && it.isFinite() } ?: return null
            return if (pixels) value.toInt() else (side * value / 100).roundToIntSafely()
        }
        return (amount(horizontal, width) ?: return null) to (amount(vertical, height) ?: return null)
    }

    /** The frame of an image of [width] × [height] made bigger by these: null when nothing is added, or when it would be too elongated. */
    fun plan(width: Int, height: Int): app.kaid.core.OutpaintPlan? =
        added(width, height)?.let { (w, h) -> app.kaid.core.Outpainting.plan(width, height, w, h, anchor) }

    /**
     * These made to bring an image of [width] × [height] to the format [ratio] (an API's or a custom one), by adding to one side only, in pixels:
     * the image stays whole. Themselves when it is already of that format.
     */
    fun toFormat(width: Int, height: Int, ratio: String): OutpaintSetup {
        val value = app.kaid.core.Formats.valueOf(ratio) ?: return this
        val current = width.toDouble() / height
        return if (value > current) {
            copy(pixels = true, horizontal = (height * value - width).roundToIntSafely().coerceAtLeast(0).toString(), vertical = "0")
        } else {
            copy(pixels = true, horizontal = "0", vertical = (width / value - height).roundToIntSafely().coerceAtLeast(0).toString())
        }
    }
}

private fun Double.roundToIntSafely(): Int = if (this.isNaN()) 0 else kotlin.math.round(this).coerceIn(0.0, 1e6).toInt()

private val logger = org.slf4j.LoggerFactory.getLogger(ProjectUi::class.java)

/** The PNG of the image [bytes] that ImageIO does not read (a WebP), as Skia decodes it; null when Skia does not read it either. */
internal fun decodedAsPng(bytes: ByteArray): ByteArray? = runCatching {
    val image = org.jetbrains.skia.Image.makeFromEncoded(bytes)
    try {
        image.encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)?.bytes
    } finally {
        image.close()
    }
}.getOrNull()
