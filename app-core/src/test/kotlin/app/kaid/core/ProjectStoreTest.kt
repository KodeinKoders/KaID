package app.kaid.core

import java.nio.file.Files
import java.nio.file.attribute.FileTime
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteRecursively
import kotlin.io.path.exists
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What the collection of `images/` deletes, and what it never does. */
@OptIn(ExperimentalPathApi::class)
class ProjectStoreTest {
    private val folder = Files.createTempDirectory("kaid-store")
    private val store = ProjectStore.create(folder)

    @AfterTest
    fun clean() {
        folder.deleteRecursively()
    }

    /** A file of `images/`, written long ago: past the grace of the collection. */
    private fun old(extension: String = "png"): String {
        val name = store.writeImage(byteArrayOf(1, 2, 3), extension)
        Files.setLastModifiedTime(store.image(name), FileTime.fromMillis(System.currentTimeMillis() - 3_600_000))
        return name
    }

    @Test
    fun whatTheProjectNamesOrAWindowHoldsStays() {
        val image = old()
        val signature = old("sig")
        val mask = old()
        val turnReference = old()
        val frameReference = old()
        val held = old()
        val orphan = old()
        val recent = store.writeImage(byteArrayOf(4), "png")
        val root = NodeId("r")
        val shown = Image(ImageId("i"), image, 1, 1, signature = signature)
        val project = Project(
            nodes = listOf(
                Node(root, NodeKind.Root, turns = listOf(Turn(StepId("t"), "p", Params(references = listOf(turnReference)), 1, listOf(shown)))),
                Node(
                    NodeId("s"), NodeKind.Strip, parent = root, origin = shown.id,
                    frames = listOf(Frame(StepId("f"), Operation.MaskEdit, "m", "m", Params(references = listOf(frameReference)), listOf(shown), mask = mask)),
                ),
            ),
        )
        store.collect(project, keep = setOf(held))
        for (name in listOf(image, signature, mask, turnReference, frameReference, held, recent)) {
            assertTrue(store.image(name).exists(), "$name is kept")
        }
        assertFalse(store.image(orphan).exists(), "A file that nothing names is deleted")
    }
}
