package app.kaid.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StripsTest {
    private var counter = 0

    private fun image(): Image = Image(id = ImageId("i${++counter}"), file = "f$counter.png", width = 10, height = 10)

    private fun frame(title: String, versions: Int = 1, retained: Int = 0): Frame =
        Frame(StepId.random(), Operation.Variation, title, title, Params(), List(versions) { image() }, retained = retained, count = versions)

    /** A root with one turn of [images] images, and its project. */
    private fun discussion(images: Int = 3): Pair<Project, Node> {
        val turn = Turn(StepId.random(), "a lighthouse", Params(), images, List(images) { image() })
        val (project, root) = Project().addDiscussion(turn)
        return project to project.node(root)
    }

    /** A strip of [frames], child of the first image of a new root. */
    private fun strip(vararg frames: Frame): Pair<Project, NodeId> {
        val (project, root) = discussion()
        val first = root.rootImages.first()
        val (placed, placement) = project.place(root.id, first.id, listOf(frames.first()))
        var p = placed
        val node = placement.targets.single().node
        frames.drop(1).forEach { f -> p = p.with(p.node(node).let { it.copy(frames = it.frames + f) }) }
        return p to node
    }

    /** Checks the rule of strips: no strip has exactly one child, and children start from the retained version of its last frame. */
    private fun Project.checkRules() {
        nodes.filter { !it.isRoot }.forEach { node ->
            val kids = children(node.id)
            assertTrue(kids.size != 1, "${node.displayName} has exactly one child")
            kids.forEach { assertEquals(node.frames.last().shown!!.id, it.origin, "${it.displayName} does not start from the last image") }
            assertTrue(node.frames.isNotEmpty())
        }
    }

    @Test
    fun rootPromptIsATurnAndRootImageMakesAChild() {
        val (project, root) = discussion()
        assertEquals(Continuation.RootTurn, project.continuation(root.id, null))
        val third = root.rootImages[2]
        assertEquals(Continuation.RootChild, project.continuation(root.id, third.id))
        val (placed, placement) = project.place(root.id, third.id, listOf(frame("night")))
        val child = placed.node(placement.targets.single().node)
        assertEquals(root.id, child.parent)
        assertEquals(third.id, child.origin)
        // A root may have only one child.
        assertEquals(1, placed.children(root.id).size)
        placed.checkRules()
    }

    @Test
    fun editingTheLastImageAppendsToTheStrip() {
        val (project, node) = strip(frame("gull"))
        val last = project.node(node).frames.last().shown!!
        assertEquals(Continuation.Append, project.continuation(node, last.id))
        val (placed, placement) = project.place(node, last.id, listOf(frame("moon")))
        assertEquals(node, placement.targets.single().node)
        assertEquals(listOf("gull", "moon"), placed.node(node).frames.map { it.title })
        assertTrue(placed.children(node).isEmpty())
    }

    @Test
    fun anIntermediateImageCutsTheStrip() {
        val (project, node) = strip(frame("a"), frame("b"), frame("c"), frame("d"))
        val b = project.node(node).frames[1].shown!!
        assertEquals(Continuation.Cut, project.continuation(node, b.id))
        val (placed, placement) = project.place(node, b.id, listOf(frame("x")))
        assertEquals(listOf("a", "b"), placed.node(node).frames.map { it.title })
        val kids = placed.children(node)
        assertEquals(2, kids.size)
        assertEquals(listOf("c", "d"), kids[0].frames.map { it.title })
        assertEquals(listOf("x"), kids[1].frames.map { it.title })
        assertEquals(kids[1].id, placement.targets.single().node)
        placed.checkRules()
    }

    @Test
    fun theLastImageOfAStripWithChildrenBranches() {
        val (project, node) = strip(frame("a"), frame("b"), frame("c"))
        val (cut, _) = project.place(node, project.node(node).frames[1].shown!!.id, listOf(frame("x")))
        val b = cut.node(node).frames.last().shown!!
        assertEquals(Continuation.Branch, cut.continuation(node, b.id))
        val (placed, _) = cut.place(node, b.id, listOf(frame("y")))
        assertEquals(3, placed.children(node).size)
        placed.checkRules()
    }

    @Test
    fun theCutMovesTheChildren() {
        val (project, node) = strip(frame("a"), frame("b"), frame("c"))
        // c gets two children, then the strip is cut after a: c's children go with b and c.
        val c = project.node(node).frames.last().shown!!
        val (withKids, _) = project.place(node, c.id, listOf(frame("k1"), frame("k2")))
        assertEquals(2, withKids.children(node).size)
        val a = withKids.node(node).frames.first().shown!!
        val (placed, _) = withKids.place(node, a.id, listOf(frame("x")))
        val rest = placed.children(node).first()
        assertEquals(listOf("b", "c"), rest.frames.map { it.title })
        assertEquals(listOf("k1", "k2"), placed.children(rest.id).map { it.displayName })
        placed.checkRules()
    }

    @Test
    fun anotherVersionOfAnImageThatGoesOnMakesSiblings() {
        val (project, node) = strip(frame("a"), frame("b", versions = 3, retained = 1), frame("c"))
        val b = project.node(node).frames[1]
        val other = b.versions[2]
        assertEquals(Continuation.SiblingBranch, project.continuation(node, other.id))
        val (placed, placement) = project.place(node, other.id, listOf(frame("x")))
        assertEquals(listOf("a"), placed.node(node).frames.map { it.title })
        val kids = placed.children(node)
        assertEquals(2, kids.size)
        // The strip goes on with the retained version, the other versions stay with it.
        assertEquals(listOf("b", "c"), kids[0].frames.map { it.title })
        assertEquals(listOf(b.versions[0].id, b.versions[1].id), kids[0].frames[0].versions.map { it.id })
        assertEquals(b.versions[1].id, kids[0].frames[0].shown!!.id)
        // The version starts a node of its own, with the new image after it.
        assertEquals(listOf(other.id), kids[1].frames[0].versions.map { it.id })
        assertEquals(listOf("b", "x"), kids[1].frames.map { it.title })
        assertEquals(kids[1].id, placement.targets.single().node)
        placed.checkRules()
    }

    @Test
    fun anotherVersionOfTheFirstImageMakesSiblingsUnderTheParent() {
        val (project, node) = strip(frame("a", versions = 2, retained = 0), frame("b"))
        val root = project.node(node).parent!!
        val other = project.node(node).frames[0].versions[1]
        val (placed, _) = project.place(node, other.id, listOf(frame("x")))
        val kids = placed.children(root)
        assertEquals(2, kids.size)
        assertEquals(node, kids[0].id)
        assertEquals(listOf("a", "b"), kids[0].frames.map { it.title })
        assertEquals(listOf("a", "x"), kids[1].frames.map { it.title })
        assertEquals(kids[0].origin, kids[1].origin)
        placed.checkRules()
    }

    @Test
    fun anyVersionOfTheLastImageAppendsAndBecomesRetained() {
        val (project, node) = strip(frame("a", versions = 3))
        val third = project.node(node).frames[0].versions[2]
        assertEquals(Continuation.Append, project.continuation(node, third.id))
        val (placed, _) = project.place(node, third.id, listOf(frame("b")))
        assertEquals(third.id, placed.node(node).frames[0].shown!!.id)
        assertEquals(2, placed.node(node).frames.size)
    }

    @Test
    fun severalResultsBecomeChildrenAndOneIsAppended() {
        val (project, node) = strip(frame("a"))
        val a = project.node(node).frames[0].shown!!
        val (layers, placement) = project.place(node, a.id, listOf(frame("bg"), frame("l1"), frame("l2")))
        assertEquals(3, layers.children(node).size)
        assertEquals(3, placement.targets.size)
        layers.checkRules()
        val (single, _) = project.place(node, a.id, listOf(frame("only")))
        assertTrue(single.children(node).isEmpty())
        assertEquals(2, single.node(node).frames.size)
    }

    @Test
    fun deletingABranchJoinsTheStrips() {
        val (project, node) = strip(frame("a"), frame("b"), frame("c"))
        val (cut, placement) = project.place(node, project.node(node).frames[0].shown!!.id, listOf(frame("x")))
        val x = placement.targets.single().node
        val deleted = cut.deleteNode(x)
        assertEquals(listOf("a", "b", "c"), deleted.node(node).frames.map { it.title })
        assertTrue(deleted.children(node).isEmpty())
        deleted.checkRules()
    }

    @Test
    fun deletingSeveralBranchesAtOnceJoinsEveryStripLeftWithOneChild() {
        val (project, node) = strip(frame("a"), frame("b"), frame("c"))
        val c = project.node(node).frames.last().shown!!
        val (withKids, _) = project.place(node, c.id, listOf(frame("k1"), frame("k2")))
        val (placed, placement) = withKids.place(node, withKids.node(node).frames.first().shown!!.id, listOf(frame("x")))
        val x = placement.targets.single().node
        val rest = placed.children(node).first()
        val k1 = placed.children(rest.id).first()
        // x leaves the strip with rest alone, k1 leaves rest with k2 alone: everything joins in the strip, rest and k2 with it.
        val deleted = placed.deleteNodes(listOf(x, k1.id))
        assertEquals(listOf("a", "b", "c", "k2"), deleted.node(node).frames.map { it.title })
        assertTrue(deleted.children(node).isEmpty())
        deleted.checkRules()
        // A node and one under it: the one under goes with it.
        assertNull(placed.deleteNodes(listOf(rest.id, k1.id))[rest.id])
        assertEquals(listOf("a", "x"), placed.deleteNodes(listOf(rest.id, k1.id)).node(node).frames.map { it.title })
    }

    @Test
    fun theLayersOfAnImageAreTheVersionsOfOneFrame() {
        val (project, node) = strip(frame("a"))
        val step = StepId.random()
        val (placed, _) = project.place(node, project.node(node).frames[0].shown!!.id, listOf(frame("layers").copy(id = step, versions = emptyList())))
        val layers = List(4) { image() }
        val filled = placed.addResults(step, layers)
        val f = filled.node(node).frames.last()
        assertEquals(layers, f.versions)
        assertEquals(4, f.count)
        assertEquals(layers[0], f.shown)
    }

    @Test
    fun deletingAChildOfARootKeepsTheOtherAsANode() {
        val (project, root) = discussion()
        val image = root.rootImages.first()
        val (placed, placement) = project.place(root.id, image.id, listOf(frame("x"), frame("y")))
        val deleted = placed.deleteNode(placement.targets.first().node)
        assertEquals(1, deleted.children(root.id).size)
    }

    @Test
    fun deletingFromAnImageEndsTheStrip() {
        val (project, node) = strip(frame("a"), frame("b"), frame("c"))
        val deleted = project.deleteFrom(node, 1)
        assertEquals(listOf("a"), deleted.node(node).frames.map { it.title })
        assertNull(project.deleteFrom(node, 0)[node])
    }

    @Test
    fun versionsCanBeDeletedButNotTheRetainedOneThatGoesOn() {
        val (project, node) = strip(frame("a", versions = 3, retained = 1), frame("b"))
        assertTrue(!project.canDeleteVersion(node, 0, 1))
        assertTrue(project.canDeleteVersion(node, 0, 0))
        val deleted = project.deleteVersion(node, 0, 0)
        assertEquals(2, deleted.node(node).frames[0].versions.size)
        assertEquals(project.node(node).frames[0].versions[1].id, deleted.node(node).frames[0].shown!!.id)
        assertTrue(!project.canDeleteVersion(node, 1, 0))
    }

    @Test
    fun abandoningTheOnlyFrameOfABranchUndoesTheCut() {
        val (project, node) = strip(frame("a"), frame("b"), frame("c"))
        val (cut, placement) = project.place(node, project.node(node).frames[0].shown!!.id, listOf(frame("x")))
        val target = placement.targets.single()
        val undone = cut.abandon(target.frame)
        assertEquals(listOf("a", "b", "c"), undone.node(node).frames.map { it.title })
    }

    @Test
    fun anImageThatComesAfterTheStripWasCutGoesToItsFrameWhereverItIs() {
        val (project, node) = strip(frame("a"), frame("b"))
        val b = project.node(node).frames.last().shown!!
        val (placed, placement) = project.place(node, b.id, listOf(frame("c", versions = 0)))
        val step = placement.targets.single().frame
        // While the call of c runs, the user cuts the strip after a: c is now in another node.
        val (cut, _) = placed.place(node, placed.node(node).frames[0].shown!!.id, listOf(frame("x")))
        assertTrue(cut.node(node).frames.none { it.id == step })
        val image = image()
        val done = cut.addResult(step, image)
        assertEquals(image.id, done.nodeOf(step)!!.frames.single { it.id == step }.versions.single().id)
        assertEquals(done.node(node).frames.size, 1)
    }

    @Test
    fun theContextFollowsTheBranch() {
        val (project, node) = strip(frame("a"), frame("b", versions = 2, retained = 0), frame("c"))
        val root = project.rootOf(node)
        val b2 = project.node(node).frames[1].versions[1]
        val context = project.context(node, b2.id)
        assertEquals(listOf("a lighthouse", "a", "b"), context.map { it.prompt })
        assertEquals(root.rootImages.first().id, context.first().output.id)
        assertEquals(b2.id, context.last().output.id)
        // From a root image, only its prompt.
        assertEquals(1, project.context(root.id, root.rootImages[1].id).size)
    }

    @Test
    fun duplicatingAStripMakesASibling() {
        val (project, node) = strip(frame("a"), frame("b"))
        val c = project.node(node).frames.last().shown!!
        val (withKids, _) = project.place(node, c.id, listOf(frame("k1"), frame("k2")))
        val kid = withKids.children(node).first().id
        val (copied, copy) = withKids.duplicate(kid)
        assertEquals(3, copied.children(node).size)
        assertEquals(copied.node(kid).origin, copied.node(copy).origin)
        copied.checkRules()
        val (whole, wholeCopy) = withKids.duplicate(node)
        assertEquals(2, whole.children(wholeCopy).size)
        whole.checkRules()
    }

    /** A strip with no parent, from an image that the user brought, and its project. */
    private fun imported(project: Project = Project()): Pair<Project, NodeId> =
        project.addImportedStrip(image(), "photo", Params(aspectRatio = "4:3"))

    @Test
    fun aStripFromAFileHasNoParentAndIsTheTopOfItsTree() {
        val (withRoot, root) = discussion()
        val (project, strip) = imported(withRoot)
        val node = project.node(strip)
        assertNull(node.parent)
        assertEquals(NodeKind.Strip, node.kind)
        assertEquals(Operation.Import, node.frames.single().operation)
        assertEquals("", node.frames.single().prompt)
        assertEquals("photo", node.displayName)
        // After the discussion, a top of its own, not a discussion.
        assertEquals(listOf(root.id, strip), project.tops.map { it.id })
        assertEquals(listOf(root.id), project.roots.map { it.id })
        assertEquals(ProjectCounts(discussions = 1, strips = 1, images = 4), project.counts())
        assertEquals(strip, project.rootOf(strip).id)
    }

    @Test
    fun aStripFromAFileGoesOnAsAnyStrip() {
        val (project, strip) = imported()
        val photo = project.node(strip).frames.single().shown!!
        // A variation of the image is added to the strip.
        assertEquals(Continuation.Append, project.continuation(strip, photo.id))
        val (appended, first) = project.place(strip, photo.id, listOf(frame("night")))
        assertEquals(strip, first.targets.single().node)
        assertEquals(2, appended.node(strip).frames.size)
        // From the photo again: the strip is cut after it, and both go on as its children.
        assertEquals(Continuation.Cut, appended.continuation(strip, photo.id))
        val (cut, second) = appended.place(strip, photo.id, listOf(frame("day")))
        val children = cut.children(strip)
        assertEquals(2, children.size)
        assertEquals(strip, cut.node(second.targets.single().node).parent)
        assertEquals(listOf(strip), cut.tops.map { it.id })
        cut.checkRules()
        // Deleting one child joins the other to the strip, which stays without a parent.
        val joined = cut.deleteNode(second.targets.single().node)
        assertEquals(2, joined.node(strip).frames.size)
        assertNull(joined.node(strip).parent)
        joined.checkRules()
    }

    @Test
    fun aStripFromAFileIsDuplicatedAndDeletedAsATop() {
        val (project, strip) = imported()
        val (copied, copy) = project.duplicate(strip, { "$it copy" })
        assertNull(copied.node(copy).parent)
        assertEquals(listOf(strip, copy), copied.tops.map { it.id })
        val deleted = copied.deleteNode(strip)
        assertEquals(listOf(copy), deleted.tops.map { it.id })
        // Its first frame is the strip: deleting from it deletes the strip.
        assertTrue(deleted.deleteFrom(copy, 0).nodes.isEmpty())
    }

    @Test
    fun theContextOfAStripFromAFileStartsFromItsImage() {
        val (project, strip) = imported()
        val photo = project.node(strip).frames.single().shown!!
        val (appended, _) = project.place(strip, photo.id, listOf(frame("night")))
        val night = appended.node(strip).frames.last().shown!!
        val context = appended.context(strip, night.id)
        assertEquals(listOf("", "night"), context.map { it.prompt })
        assertEquals(photo.id, context.first().output.id)
    }
}
