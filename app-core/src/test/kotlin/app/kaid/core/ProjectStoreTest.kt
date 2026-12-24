package app.kaid.core

import java.nio.file.Files
import java.nio.file.attribute.FileTime
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteRecursively
import kotlin.io.path.exists
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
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
                Node(root, NodeKind.Root, turns = listOf(Turn(StepId("t"), "p", Params(files = listOf(PromptFile(turnReference, "notes.pdf", "application/pdf"))), 1, listOf(shown)))),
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

    @Test
    fun theReferenceImagesOfAnOlderProjectAreFilesOfTheirPrompts() {
        val root = NodeId("r")
        val shown = Image(ImageId("i"), "i.png", 1, 1, params = Params(references = listOf("v.png")))
        store.save(
            Project(nodes = listOf(Node(root, NodeKind.Root, turns = listOf(Turn(StepId("t"), "p", Params(references = listOf("a.jpg")), 1, listOf(shown)))))),
        )
        val turn = store.load().node(root).turns.single()
        assertEquals(listOf(PromptFile("a.jpg", "a.jpg", "image/jpeg")), turn.params.files)
        assertTrue(turn.params.references.isEmpty())
        assertEquals(listOf(PromptFile("v.png", "v.png", "image/png")), turn.images.single().params?.files)
    }

    @Test
    fun aFileGivenWithAPromptIsCopiedWithItsNameAndType() {
        val source = Files.createTempFile("brief", ".pdf")
        Files.write(source, byteArrayOf(9, 9))
        val file = store.importFile(source)
        assertEquals(source.fileName.toString(), file.name)
        assertEquals("application/pdf", file.mimeType)
        assertTrue(file.file.endsWith(".pdf"))
        assertTrue(store.image(file.file).exists())
        Files.delete(source)
    }
}
