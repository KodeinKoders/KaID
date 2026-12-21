package app.kaid.project

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.kaid.core.Action
import app.kaid.core.Frame
import app.kaid.core.Image
import app.kaid.core.ImageId
import app.kaid.core.ImageModels
import app.kaid.core.Node
import app.kaid.core.NodeId
import app.kaid.core.Params
import app.kaid.core.Placement
import app.kaid.core.Project
import app.kaid.core.ProjectSession
import app.kaid.core.StepId
import app.kaid.core.Turn
import app.kaid.core.continuation
import app.kaid.core.position
import app.kaid.core.resultOf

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
        // The references of the panel are files of the project's folder before a call names them.
        session.held = { params.references.toSet() }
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

    /** The version of [frame] that is shown; null for the retained one. */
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

    /**
     * The tool's result ([app.kaid.core.ToolResult]) shown on the stage in place of the selected image, which it was made from; null for the
     * image itself. Any other selection forgets it.
     */
    var result by mutableStateOf<StepId?>(null)
        private set
    var prompt by mutableStateOf("")
    var params by mutableStateOf(Params())

    /** How many images a new prompt makes in parallel: 1, or what the user chose last (the settings keep it). */
    var parallel by mutableIntStateOf(1)

    /** How many versions a change makes in parallel: 1, or what the user chose last (the settings keep it), in the mask editor as well. */
    var versions by mutableIntStateOf(1)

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

    /** The node whose name is edited in the tree (F2). */
    var renaming by mutableStateOf<NodeId?>(null)

    /** What waits for the user's confirmation (a deletion). */
    var confirm by mutableStateOf<Confirmation?>(null)

    /** The image that the mask editor edits, when it is open. */
    var maskEditor by mutableStateOf<ImageRef?>(null)

    /** The mask that the editor starts with: the objects of a segmentation ("Utiliser comme masque"), white where they are. */
    var initialMask by mutableStateOf<java.awt.image.BufferedImage?>(null)

    /** The panel of a tool (layers, segmentation, upscaling) that replaces the right panel's tabs, from an image. */
    var toolPanel by mutableStateOf<ToolPanel?>(null)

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
        result = null
        frame = null
        version = null
        rootImage = null
        originStrip = null
        val n = node?.let { project[it] } ?: return
        expanded = expanded + project.ancestors(n.id).map { it.id }
        lastParams(n)?.let { params = it.forModel(ImageModels.of(it.model)) }
    }

    private fun lastParams(node: Node): Params? = node.frames.lastOrNull()?.params ?: node.turns.lastOrNull()?.params

    /** Shows the frame [step] of the selected strip, at its version [version] (null: the retained one). */
    fun selectFrame(step: StepId, version: Int? = null) {
        frame = step
        this.version = version
        originStrip = null
        result = null
    }

    /**
     * Shows the tool's result [id] on the stage, its image selected: in the line of [line] when the image is the one that it starts from (the
     * user stays on that strip), in its own strip's line otherwise.
     */
    fun selectResult(id: StepId, line: Node? = null, project: Project = session.project.value) {
        val (node, image, _) = project.resultOf(id) ?: return
        when {
            resolve(project)?.image?.id == image.id && (line == null || line.id == shownNode(project)) -> {}
            line != null && line.id != node.id && line.origin == image.id -> selectOrigin(line, project)
            node.isRoot -> {
                select(node.id, project)
                selectRootImage(image.id)
            }
            else -> {
                select(node.id, project)
                project.position(node.id, image.id)?.let { selectFrame(node.frames[it.frameIndex].id, it.versionIndex) }
            }
        }
        result = id
    }

    /**
     * The tool's result that the stage shows: [result] while it is still on the selected image. A result that went (its call failed or was
     * stopped, the user deleted it) is not, and the image is shown again.
     */
    fun shownResult(project: Project): app.kaid.core.AttachedResult? {
        val attached = result?.let { project.resultOf(it) } ?: return null
        return attached.takeIf { resolve(project)?.image?.id == it.image.id }
    }

    /** Shows the image again in place of its tool's result. */
    fun closeResult() {
        result = null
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
        result = null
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
        result = null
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
     * Starts a new discussion where the project's are shown ("+"): nothing is selected, the panel takes the parameters of [newDiscussionParams],
     * and the composer takes the focus.
     */
    fun startNewDiscussion() {
        drafting = true
        unmark()
        result = null
        node = null
        frame = null
        version = null
        rootImage = null
        originStrip = null
        toolPanel = null
        params = newDiscussionParams()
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
        node = project.roots.firstOrNull()?.id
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
            val target = session.start(Action.Generate(text, params), parallel) ?: return false
            prompt = ""
            selectTarget(target)
            return true
        }
        val selection = resolve(project) ?: return false
        val target = if (selection.node.isRoot) {
            val image = selection.image
            if (image != null) {
                session.start(Action.Variation(selection.node.id, image.id, text, params), versions)
            } else {
                session.start(Action.Generate(text, params, selection.node.id), parallel)
            }
        } else {
            val image = selection.image ?: return false
            session.start(Action.Variation(selection.node.id, image.id, text, params), versions)
        } ?: return false
        prompt = ""
        selectTarget(target)
        return true
    }

    /** Starts [action], [count] times in parallel, from the image of the selection, and selects where it went. */
    fun start(action: Action, count: Int = 1, mask: String? = null) {
        val target = session.start(action, count, mask = mask) ?: return
        selectTarget(target)
    }
}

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

/** An image of a node, for the windows that work on it (the mask editor). */
internal data class ImageRef(val node: NodeId, val image: ImageId)

/** The panel of the tool [operation] on the image [ref]. */
internal data class ToolPanel(val operation: app.kaid.core.Operation, val ref: ImageRef)

/** A question before something that cannot be undone. */
internal data class Confirmation(val title: String, val text: String, val action: String, val onConfirm: () -> Unit)

/** What the composer's action does from [image] of [node] (see [continuation]). */
internal fun Project.continuationOf(node: Node, image: Image?): app.kaid.core.Continuation =
    continuation(node.id, image?.id?.takeIf { position(node.id, it) != null })
