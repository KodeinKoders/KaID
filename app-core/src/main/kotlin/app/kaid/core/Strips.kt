package app.kaid.core

/**
 * What happens to the tree when an action starts from an image, which the composer's button says before the user runs it.
 *
 * The rules (the spec's section on strips): a node other than a root is a strip, a sequence of images; only its last image has children, and it
 * has none or at least two (one would be a strip in disguise). A root is a conversation, whose images can each have any number of children.
 */
public enum class Continuation {
    /** A new prompt of a root, from nothing: a turn more, no node. */
    RootTurn,

    /** From an image of a root: a child of the root, attached to that image. */
    RootChild,

    /** From the last image of a strip without children: the image is added to the strip ("Générer"). */
    Append,

    /** From the last image of a strip that has children: a child more, sibling of the others ("Créer une branche"). */
    Branch,

    /**
     * From an image of a strip that is not its last: the strip is cut after it, the images that follow become a node, and the new image another
     * one, both children of the strip ("Couper et générer").
     */
    Cut,

    /**
     * From a version of an image that has a continuation, other than the retained one: the strip is cut before that image, and the two versions
     * become the first images of two sibling nodes, children of the image before (or of the strip's parent, from its first image) ("Créer une
     * branche sœur").
     */
    SiblingBranch,
}

/** Where an image is in a project: its node, and for a strip, its frame and its version. */
public data class ImagePosition(
    val node: Node,
    val image: Image,
    /** The frame of a strip that holds the image; -1 in a root. */
    val frameIndex: Int,
    /** The version of [frameIndex] that the image is; -1 in a root. */
    val versionIndex: Int,
    /** The turn of a root that holds the image; -1 in a strip. */
    val turnIndex: Int,
)

/** Where the image [image] of node [node] is; null when it is not there (deleted meanwhile). */
public fun Project.position(node: NodeId, image: ImageId): ImagePosition? {
    val n = get(node) ?: return null
    n.turns.forEachIndexed { t, turn ->
        turn.images.firstOrNull { it.id == image }?.let { return ImagePosition(n, it, -1, -1, t) }
    }
    n.frames.forEachIndexed { f, frame ->
        val v = frame.versions.indexOfFirst { it.id == image }
        if (v >= 0) return ImagePosition(n, frame.versions[v], f, v, -1)
    }
    return null
}

/** Whether the frame [frameIndex] of [node] has a continuation: an image after it in the strip, or children. */
public fun Project.hasContinuation(node: Node, frameIndex: Int): Boolean =
    frameIndex < node.frames.lastIndex || children(node.id).isNotEmpty()

/** What an action that starts from the image [image] of [node] does to the tree; [Continuation.RootTurn] with no image. */
public fun Project.continuation(node: NodeId, image: ImageId?): Continuation {
    val n = node(node)
    if (n.isRoot) return if (image == null) Continuation.RootTurn else Continuation.RootChild
    val position = image?.let { position(node, it) } ?: return Continuation.Append
    val frame = n.frames[position.frameIndex]
    return when {
        !hasContinuation(n, position.frameIndex) -> Continuation.Append
        position.versionIndex != frame.retained -> Continuation.SiblingBranch
        position.frameIndex == n.frames.lastIndex -> Continuation.Branch
        else -> Continuation.Cut
    }
}

/**
 * Where the frames of an action went in the tree once it started ([place]): the node and the frame of each, which the calls fill as their images
 * come.
 */
public data class Placement(val targets: List<Target>) {
    public data class Target(val node: NodeId, val frame: StepId)
}

/**
 * Places [frames], the results of an action that starts from the image [image] of [node], in the tree, by the rules of [Continuation]:
 *
 * 1. The tree is first changed so that the image is the retained version of the last frame of a strip (the anchor), or is a root's image: the
 *    strip is cut after it ([Continuation.Cut]), or before it, with its version moved to a node of its own ([Continuation.SiblingBranch]).
 * 2. One frame, from an anchor without children, is added to it. Otherwise each frame becomes a child of the anchor: the layers or the objects of
 *    an image, which are at least two, or a root's child.
 *
 * Returns the changed project and where each frame went, in the order of [frames].
 */
public fun Project.place(node: NodeId, image: ImageId, frames: List<Frame>, now: Long = System.currentTimeMillis()): Pair<Project, Placement> {
    require(frames.isNotEmpty()) { "Nothing to place" }
    val position = position(node, image) ?: throw NoSuchElementException("No image $image in $node")
    var project = this
    val anchor: NodeId
    when (project.continuation(node, image)) {
        Continuation.RootTurn, Continuation.RootChild -> anchor = node
        Continuation.Append, Continuation.Branch -> {
            anchor = node
            val n = position.node
            project = project.with(n.copy(frames = n.frames.mapIndexed { i, f -> if (i == position.frameIndex) f.copy(retained = position.versionIndex) else f }))
        }
        Continuation.Cut -> {
            anchor = node
            project = project.cutAfter(node, position.frameIndex, now)
        }
        Continuation.SiblingBranch -> {
            val (cut, sibling) = project.splitVersion(node, position.frameIndex, position.versionIndex, now)
            project = cut
            anchor = sibling
        }
    }
    val anchorNode = project.node(anchor)
    val targets = ArrayList<Placement.Target>()
    if (!anchorNode.isRoot && frames.size == 1 && project.children(anchor).isEmpty()) {
        project = project.with(anchorNode.copy(frames = anchorNode.frames + frames.single()))
        targets += Placement.Target(anchor, frames.single().id)
    } else {
        val origin = if (anchorNode.isRoot) image else anchorNode.frames.last().shown!!.id
        val children = frames.map { frame ->
            Node(
                id = NodeId.random(),
                kind = NodeKind.Strip,
                parent = anchor,
                origin = origin,
                model = frame.params.model,
                frames = listOf(frame),
                createdAt = now,
            )
        }
        project = project.copy(nodes = project.nodes.insertAfterSubtree(project, anchor, children))
        children.forEach { targets += Placement.Target(it.id, it.frames.single().id) }
    }
    return project to Placement(targets)
}

/** Adds a turn to the root [root]: a new prompt, from nothing. */
public fun Project.addTurn(root: NodeId, turn: Turn): Project {
    val n = node(root)
    require(n.isRoot) { "$root is not a root" }
    return with(n.copy(turns = n.turns + turn))
}

/** Adds a new discussion, after the others, whose root starts with [turn]. */
public fun Project.addDiscussion(turn: Turn, now: Long = System.currentTimeMillis()): Pair<Project, NodeId> {
    val root = Node(id = NodeId.random(), kind = NodeKind.Root, model = turn.params.model, turns = listOf(turn), createdAt = now)
    return copy(nodes = nodes + root) to root.id
}

/**
 * Cuts the strip [node] after its frame [frameIndex]: the frames that follow, and the children, become a node of their own, child of [node]
 * (which keeps its id, its name and its frames up to [frameIndex]).
 */
internal fun Project.cutAfter(node: NodeId, frameIndex: Int, now: Long): Project {
    val n = node(node)
    require(!n.isRoot && frameIndex < n.frames.lastIndex) { "Nothing to cut after frame $frameIndex of $node" }
    val kept = n.frames.take(frameIndex + 1)
    val rest = Node(
        id = NodeId.random(),
        kind = NodeKind.Strip,
        parent = node,
        origin = kept.last().shown!!.id,
        model = n.frames[frameIndex + 1].params.model,
        frames = n.frames.drop(frameIndex + 1),
        createdAt = now,
    )
    val moved = nodes.map {
        when {
            it.id == node -> n.copy(frames = kept)
            it.parent == node -> it.copy(parent = rest.id)
            else -> it
        }
    }
    return copy(nodes = moved.insertAfter(node, listOf(rest)))
}

/**
 * Cuts the strip [node] before its frame [frameIndex], and moves its version [versionIndex] to a node of its own: the frame and what follows
 * become a node (with the other versions of the frame), the version another, both children of the frame before (or of the strip's parent, when
 * [frameIndex] is the first frame: then the first one is the strip itself). Returns the project and the node of the version.
 */
internal fun Project.splitVersion(node: NodeId, frameIndex: Int, versionIndex: Int, now: Long): Pair<Project, NodeId> {
    val n = node(node)
    val frame = n.frames[frameIndex]
    require(frame.versions.size > 1 && versionIndex != frame.retained) { "Version $versionIndex of frame $frameIndex of $node is the retained one" }
    val version = frame.versions[versionIndex]
    val others = frame.versions.filterIndexed { i, _ -> i != versionIndex }
    val retainedId = frame.versions[frame.retained].id
    val rest = frame.copy(versions = others, retained = others.indexOfFirst { it.id == retainedId }.coerceAtLeast(0), count = others.size)
    val alone = frame.copy(id = StepId.random(), versions = listOf(version), retained = 0, count = 1)
    return if (frameIndex == 0) {
        val sibling = Node(
            id = NodeId.random(),
            kind = NodeKind.Strip,
            parent = n.parent,
            origin = n.origin,
            model = frame.params.model,
            frames = listOf(alone),
            createdAt = now,
        )
        val changed = with(n.copy(frames = listOf(rest) + n.frames.drop(1)))
        changed.copy(nodes = changed.nodes.insertAfterSubtree(changed, node, listOf(sibling))) to sibling.id
    } else {
        val kept = n.frames.take(frameIndex)
        val origin = kept.last().shown!!.id
        val following = Node(
            id = NodeId.random(),
            kind = NodeKind.Strip,
            parent = node,
            origin = origin,
            model = frame.params.model,
            frames = listOf(rest) + n.frames.drop(frameIndex + 1),
            createdAt = now,
        )
        val sibling = Node(
            id = NodeId.random(),
            kind = NodeKind.Strip,
            parent = node,
            origin = origin,
            model = frame.params.model,
            frames = listOf(alone),
            createdAt = now,
        )
        val moved = nodes.map {
            when {
                it.id == node -> n.copy(frames = kept)
                it.parent == node -> it.copy(parent = following.id)
                else -> it
            }
        }
        copy(nodes = moved.insertAfter(node, listOf(following, sibling))) to sibling.id
    }
}

/**
 * Deletes the node [id] and everything under it. When its parent is a strip that is left with one child, that child's strip is joined to the end
 * of the parent's (a node never has exactly one child); under a root, the child stays a node.
 */
public fun Project.deleteNode(id: NodeId): Project {
    val n = get(id) ?: return this
    val gone = subtree(id).map { it.id }.toSet()
    val project = copy(nodes = nodes.filter { it.id !in gone })
    val parent = n.parent?.let(project::get) ?: return project
    return project.mergeSingleChild(parent.id)
}

/**
 * Deletes the nodes [ids] and everything under them, all at once: the strips left with one child are joined as [deleteNode] does, the deepest
 * first, so that a strip joined to its parent brings what was joined to it. Deleted one by one, a joined strip's id would be gone before its turn.
 */
public fun Project.deleteNodes(ids: Collection<NodeId>): Project {
    val gone = ids.flatMap { subtree(it) }.map { it.id }.toSet()
    val parents = ids.mapNotNull { get(it)?.parent }.filter { it !in gone }.distinct().sortedByDescending { ancestors(it).size }
    return parents.fold(copy(nodes = nodes.filter { it.id !in gone })) { project, parent -> project.mergeSingleChild(parent) }
}

/** Joins the only child of the strip [id] to its end, when it has only one. */
internal fun Project.mergeSingleChild(id: NodeId): Project {
    val parent = get(id) ?: return this
    if (parent.isRoot) return this
    val child = children(id).singleOrNull() ?: return this
    val merged = parent.copy(frames = parent.frames + child.frames)
    return copy(
        nodes = nodes.mapNotNull {
            when {
                it.id == id -> merged
                it.id == child.id -> null
                it.parent == child.id -> it.copy(parent = id)
                else -> it
            }
        },
    )
}

/**
 * Deletes the frame [frameIndex] of the strip [node] and everything after it (the frames that follow, the children): the strip ends before it.
 * The first frame deletes the node ([deleteNode]).
 */
public fun Project.deleteFrom(node: NodeId, frameIndex: Int): Project {
    val n = get(node) ?: return this
    if (frameIndex <= 0) return deleteNode(node)
    val gone = children(node).flatMap { subtree(it.id) }.map { it.id }.toSet()
    return copy(nodes = nodes.filter { it.id !in gone }.map { if (it.id == node) n.copy(frames = n.frames.take(frameIndex)) else it })
}

/** Deletes the image [image] of the root [root], and the nodes that start from it; the turn goes with its last image, the root with its last turn. */
public fun Project.deleteRootImage(root: NodeId, image: ImageId): Project {
    val n = get(root) ?: return this
    val gone = childrenOf(root, image).flatMap { subtree(it.id) }.map { it.id }.toSet()
    val turns = n.turns.mapNotNull { turn ->
        if (turn.images.none { it.id == image }) return@mapNotNull turn
        val images = turn.images.filter { it.id != image }
        if (images.isEmpty()) null else turn.copy(images = images, count = turn.count - 1)
    }
    if (turns.isEmpty()) return deleteNode(root)
    return copy(nodes = nodes.filter { it.id !in gone }.map { if (it.id == root) n.copy(turns = turns) else it })
}

/** Whether the version [versionIndex] of the frame [frameIndex] of [node] can be deleted: not the only one, nor the retained one of a frame that goes on. */
public fun Project.canDeleteVersion(node: NodeId, frameIndex: Int, versionIndex: Int): Boolean {
    val n = get(node) ?: return false
    val frame = n.frames.getOrNull(frameIndex) ?: return false
    if (frame.versions.size < 2) return false
    return versionIndex != frame.retained || !hasContinuation(n, frameIndex)
}

/** Deletes the version [versionIndex] of the frame [frameIndex] of [node], when it can be ([canDeleteVersion]). */
public fun Project.deleteVersion(node: NodeId, frameIndex: Int, versionIndex: Int): Project {
    if (!canDeleteVersion(node, frameIndex, versionIndex)) return this
    val n = node(node)
    val frame = n.frames[frameIndex]
    val retainedId = frame.versions[frame.retained].id
    val versions = frame.versions.filterIndexed { i, _ -> i != versionIndex }
    val retained = versions.indexOfFirst { it.id == retainedId }.coerceAtLeast(0)
    val changed = frame.copy(versions = versions, retained = retained, count = (frame.count - 1).coerceAtLeast(versions.size))
    return with(n.copy(frames = n.frames.mapIndexed { i, f -> if (i == frameIndex) changed else f }))
}

/** Renames the node [id]; a blank [name] gives it back its default name. */
public fun Project.rename(id: NodeId, name: String): Project {
    val n = get(id) ?: return this
    return with(n.copy(name = name.trim().ifEmpty { null }))
}

/**
 * Duplicates the node [id] and everything under it, with new ids and the same image files: a root's copy is a new discussion after it, a strip's
 * a sibling (same parent, same origin), named by [copyName] from the original's name. Returns the project and the copy's id.
 */
public fun Project.duplicate(id: NodeId, copyName: (String) -> String = { it }, now: Long = System.currentTimeMillis()): Pair<Project, NodeId> {
    val source = node(id)
    val nodeIds = HashMap<NodeId, NodeId>()
    val imageIds = HashMap<ImageId, ImageId>()
    val tree = subtree(id)
    tree.forEach { nodeIds[it.id] = NodeId.random() }
    // The results of a tool go with their image, under ids of their own, so that the copy's are not the original's.
    fun image(image: Image) = image.copy(
        id = ImageId.random().also { imageIds[image.id] = it },
        results = image.results.map { it.copy(id = StepId.random()) },
    )
    val copies = tree.map { node ->
        node.copy(
            id = nodeIds.getValue(node.id),
            turns = node.turns.map { turn -> turn.copy(id = StepId.random(), images = turn.images.map(::image)) },
            frames = node.frames.map { frame -> frame.copy(id = StepId.random(), versions = frame.versions.map(::image)) },
            createdAt = now,
        )
    }.map { node ->
        if (node.id == nodeIds[id]) {
            node.copy(name = copyName(source.displayName))
        } else {
            node.copy(parent = node.parent?.let { nodeIds[it] }, origin = node.origin?.let { imageIds[it] ?: it })
        }
    }
    return copy(nodes = nodes.insertAfterSubtree(this, id, copies)) to nodeIds.getValue(id)
}

/** A tool's result ([ToolResult]) where it is now: the node, and the image of its turn or frame that it was made from. */
public data class AttachedResult(val node: Node, val image: Image, val result: ToolResult)

/** Where the tool's result [id] is now: a cut or a join moves its image, and the result with it. */
public fun Project.resultOf(id: StepId): AttachedResult? {
    for (node in nodes) {
        val images = node.turns.flatMap { it.images } + node.frames.flatMap { it.versions }
        for (image in images) image.results.firstOrNull { it.id == id }?.let { return AttachedResult(node, image, it) }
    }
    return null
}

/** The images of the turns and frames of the nodes that [which] picks, changed by [change]. */
private fun Project.mapImages(which: (Node) -> Boolean = { true }, change: (Image) -> Image): Project = copy(
    nodes = nodes.map { node ->
        if (!which(node)) return@map node
        node.copy(
            turns = node.turns.map { turn -> turn.copy(images = turn.images.map(change)) },
            frames = node.frames.map { frame -> frame.copy(versions = frame.versions.map(change)) },
        )
    },
)

/** Keeps [result] on the image [image] of [node], where its line shows it; nothing when the image is not there any more. */
public fun Project.attachResult(node: NodeId, image: ImageId, result: ToolResult): Project {
    if (position(node, image) == null) return this
    return mapImages({ it.id == node }) { if (it.id == image) it.copy(results = it.results + result) else it }
}

/** Puts the [images] and [thoughts] that the call of the result [id] made into it, wherever it is now. */
public fun Project.fillResult(id: StepId, images: List<Image>, thoughts: List<Thought>): Project {
    val node = resultOf(id)?.node ?: return this
    return mapImages({ it.id == node.id }) { image ->
        if (image.results.none { it.id == id }) image
        else image.copy(results = image.results.map { if (it.id == id) it.copy(images = images, thoughts = thoughts) else it })
    }
}

/** Deletes the result [id] of a tool: the user's, or a call that failed or was stopped. */
public fun Project.deleteResult(id: StepId): Project {
    val node = resultOf(id)?.node ?: return this
    return mapImages({ it.id == node.id }) { image ->
        if (image.results.none { it.id == id }) image else image.copy(results = image.results.filter { it.id != id })
    }
}

/** This project without the results whose call did not end (the application quit while it ran): they would wait for images that never come. */
public fun Project.withoutEmptyResults(): Project {
    if (nodes.none { node -> (node.turns.flatMap { it.images } + node.frames.flatMap { it.versions }).any { image -> image.results.any { it.images.isEmpty() } } }) {
        return this
    }
    return mapImages { image -> if (image.results.none { it.images.isEmpty() }) image else image.copy(results = image.results.filter { it.images.isNotEmpty() }) }
}

/** The node that holds the turn or the frame [step] now: a cut or a join moves a frame to another node while its calls run. */
public fun Project.nodeOf(step: StepId): Node? = nodes.firstOrNull { node -> node.turns.any { it.id == step } || node.frames.any { it.id == step } }

/**
 * Removes the turn or the frame [step], whose calls all failed: a strip goes with its last frame ([deleteNode], which joins the strips that it
 * leaves with one child), a discussion with its last turn when nothing starts from it.
 */
public fun Project.abandon(step: StepId): Project {
    val n = nodeOf(step) ?: return this
    if (n.isRoot) {
        val turns = n.turns.filter { it.id != step }
        if (turns.isEmpty() && children(n.id).isEmpty()) return deleteNode(n.id)
        return with(n.copy(turns = turns))
    }
    val frames = n.frames.filter { it.id != step }
    if (frames.isEmpty()) return deleteNode(n.id)
    return with(n.copy(frames = frames))
}

/** Adds [image] to the turn or the frame [step], wherever it is now, as one of its calls returns it. */
public fun Project.addResult(step: StepId, image: Image): Project {
    val n = nodeOf(step) ?: return this
    return with(
        n.copy(
            turns = n.turns.map { if (it.id == step) it.copy(images = it.images + image) else it },
            frames = n.frames.map { if (it.id == step) it.copy(versions = it.versions + image) else it },
        ),
    )
}

/** Lowers the number of images that the turn or frame [step] waits for, after one of its calls failed. */
public fun Project.forgetCall(step: StepId): Project {
    val n = nodeOf(step) ?: return this
    return with(
        n.copy(
            turns = n.turns.map { if (it.id == step) it.copy(count = (it.count - 1).coerceAtLeast(it.images.size)) else it },
            frames = n.frames.map { if (it.id == step) it.copy(count = (it.count - 1).coerceAtLeast(it.versions.size)) else it },
        ),
    )
}

/** One more call expected by the turn or the frame [step]: a call that failed, made again. */
public fun Project.expectCall(step: StepId): Project {
    val n = nodeOf(step) ?: return this
    return with(
        n.copy(
            turns = n.turns.map { if (it.id == step) it.copy(count = maxOf(it.count, it.images.size) + 1) else it },
            frames = n.frames.map { if (it.id == step) it.copy(count = maxOf(it.count, it.versions.size) + 1) else it },
        ),
    )
}

/** Sets the retained version of the frame [frameIndex] of [node], when the frame has no continuation (else it is the one that goes on). */
public fun Project.retain(node: NodeId, frameIndex: Int, versionIndex: Int): Project {
    val n = get(node) ?: return this
    if (hasContinuation(n, frameIndex)) return this
    return with(n.copy(frames = n.frames.mapIndexed { i, f -> if (i == frameIndex) f.copy(retained = versionIndex) else f }))
}

/**
 * One exchange of the context of a call: a prompt (with the images given with it) and the image that the model answered.
 *
 * @property inputs Files of the project given with the prompt, before it: the references, the mask.
 */
public data class Exchange(val prompt: String, val inputs: List<String>, val output: Image)

/**
 * The context of an action that starts from the image [image] of [node]: the history of the branch, the exchanges of the ancestor strips, then
 * those of the strip up to the image (its version, for that frame). From an image of a root, only the exchange that made it (its prompt).
 */
public fun Project.context(node: NodeId, image: ImageId): List<Exchange> {
    val position = position(node, image) ?: return emptyList()
    if (position.node.isRoot) {
        val turn = position.node.turns[position.turnIndex]
        return listOf(Exchange(turn.prompt, turn.params.references, position.image))
    }
    val exchanges = ArrayList<Exchange>()
    // From the root down: each node's images up to the one that its child starts from.
    val chain = (ancestors(node).reversed() + position.node)
    chain.forEachIndexed { i, n ->
        val until = chain.getOrNull(i + 1)?.origin
        if (n.isRoot) {
            n.turns.forEach { turn ->
                turn.images.firstOrNull { it.id == until }?.let { exchanges += Exchange(turn.prompt, turn.params.references, it) }
            }
        } else {
            val last = if (n.id == node) position.frameIndex else n.frames.lastIndex
            n.frames.take(last + 1).forEachIndexed { f, frame ->
                val shown = if (n.id == node && f == position.frameIndex) position.image else frame.shown ?: return@forEachIndexed
                exchanges += Exchange(frame.prompt, frame.params.references + listOfNotNull(frame.mask), shown)
            }
        }
    }
    return exchanges
}

/** The number of images of [project]'s nodes (each version counts) and of strips, which the tree's footer shows. */
public data class ProjectCounts(val discussions: Int, val strips: Int, val images: Int)

public fun Project.counts(): ProjectCounts = ProjectCounts(
    discussions = roots.size,
    strips = nodes.count { !it.isRoot },
    images = nodes.sumOf { node -> node.turns.sumOf { it.images.size } + node.frames.sumOf { it.versions.size } },
)

/** [nodes] with [inserted] right after the node [after]. */
private fun List<Node>.insertAfter(after: NodeId, inserted: List<Node>): List<Node> {
    val index = indexOfFirst { it.id == after }
    if (index < 0) return this + inserted
    return take(index + 1) + inserted + drop(index + 1)
}

/** [this] with [inserted] after the node [after] and its whole subtree, as [project] has them. */
private fun List<Node>.insertAfterSubtree(project: Project, after: NodeId, inserted: List<Node>): List<Node> {
    val subtree = project.subtree(after).map { it.id }.toSet()
    val index = indexOfLast { it.id in subtree }
    if (index < 0) return this + inserted
    return take(index + 1) + inserted + drop(index + 1)
}
