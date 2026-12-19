package app.kaid.core

import app.kaid.core.gemini.GeminiClient
import app.kaid.core.gemini.Part
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.deleteRecursively
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(kotlin.io.path.ExperimentalPathApi::class)
class GeneratorTest {
    private val folder: Path = Files.createTempDirectory("kaid-generator")
    private val store = ProjectStore.create(folder)
    private val generator = Generator(GeminiClient({ "k" }), store)

    @AfterTest
    fun delete() = folder.deleteRecursively()

    /** An image written in the project: [bytes] bytes, with a signature of [signature] bytes (none for 0). */
    private fun image(bytes: Int = 10, signature: Int = 10): Image {
        val file = store.writeImage(ByteArray(bytes) { 1 })
        val sig = if (signature > 0) store.writeImage(ByteArray(signature) { 'a'.code.toByte() }, "sig") else null
        return Image(ImageId.random(), file, 10, 10, signature = sig)
    }

    private fun frame(title: String, image: Image) = Frame(StepId.random(), Operation.Variation, title, title, Params(), listOf(image))

    /** A discussion whose first image has a strip of [frames] images. */
    private fun branch(vararg images: Image, root: Image = image()): Pair<Project, NodeId> {
        val (project, rootId) = Project().addDiscussion(Turn(StepId.random(), "root prompt", Params(), 1, listOf(root)))
        val (placed, placement) = project.place(rootId, root.id, listOf(frame("p0", images.first())))
        val node = placement.targets.single().node
        var p = placed
        images.drop(1).forEachIndexed { i, image -> p = p.with(p.node(node).let { it.copy(frames = it.frames + frame("p${i + 1}", image)) }) }
        return p to node
    }

    @Test
    fun theContextAlternatesPromptsAndTheModelsImagesWithTheirSignatures() {
        val (project, node) = branch(image(), image())
        val last = project.node(node).frames.last().shown!!
        val contents = generator.request(project, Action.Variation(node, last.id, "add a moon", Params())).contents
        assertEquals(listOf("user", "model", "user", "model", "user", "model", "user"), contents.map { it.role })
        assertEquals(listOf("root prompt", "p0", "p1", "add a moon"), contents.filter { it.role == "user" }.map { (it.parts.last() as Part.Text).text })
        contents.filter { it.role == "model" }.forEach { assertTrue((it.parts.single() as Part.Blob).signature != null) }
    }

    @Test
    fun anImageWithoutSignatureStartsTheContextAsTheUsersImage() {
        val (project, node) = branch(image(), image(signature = 0), image())
        val last = project.node(node).frames.last().shown!!
        val contents = generator.request(project, Action.Variation(node, last.id, "add a moon", Params())).contents
        // The image without signature, then p2's prompt; p2's image; the new prompt.
        assertEquals(listOf("user", "model", "user"), contents.map { it.role })
        assertEquals("p2", (contents.first().parts.last() as Part.Text).text)
        assertEquals(Generator.CURRENT_IMAGE, (contents.first().parts[1] as Part.Text).text)
        assertNull((contents.first().parts[0] as Part.Blob).signature)
    }

    @Test
    fun theContextKeepsTheNearestExchangesThatFit() {
        val (project, node) = branch(image(), image(), image(), image())
        val last = project.node(node).frames.last().shown!!
        val exchanges = project.context(node, last.id)
        assertEquals(5, exchanges.size)
        assertEquals(listOf("p2", "p3"), generator.trimContext(exchanges, extraImages = 0, maxImages = 2).map { it.prompt })
        // Each exchange is 20 bytes: 45 bytes keep two of them.
        assertEquals(listOf("p2", "p3"), generator.trimContext(exchanges, extraImages = 0, maxBytes = 45).map { it.prompt })
        // The image that the call starts from is always there, however big.
        assertEquals(listOf("p3"), generator.trimContext(exchanges, extraImages = 20).map { it.prompt })
    }

    @Test
    fun aMaskEditOfNanoBanana3MarksTheBaseImageAndTheMask() {
        val (project, node) = branch(image())
        val last = project.node(node).frames.last().shown!!
        val parts = generator.request(project, Action.MaskEdit(node, last.id, "a gull", Params(), byteArrayOf(9))).contents.single().parts
        assertEquals(listOf("BASE_IMAGE", "MASK"), parts.take(2).map { (it as Part.Blob).referenceType })
        assertEquals("a gull", (parts.last() as Part.Text).text)
        val lite = Params().forModel(ImageModels.nanoBanana2Lite)
        val other = generator.request(project, Action.MaskEdit(node, last.id, "a gull", lite, byteArrayOf(9))).contents.single().parts
        assertNull((other[1] as Part.Blob).referenceType)
        assertTrue((other.last() as Part.Text).text.startsWith(Generator.MASK_INSTRUCTION))
    }

    @Test
    fun paramsForAnotherModelKeepWhatItOffers() {
        val params = Params(imageSize = "8K", thinkingLevel = "medium", transparent = true)
        val lite = params.forModel(ImageModels.nanoBanana2Lite)
        assertEquals("1K", lite.imageSize)
        assertEquals("minimal", lite.thinkingLevel)
        assertEquals(false, lite.transparent)
        assertEquals("4K", Params(imageSize = "4K").forModel(ImageModels.nanoBanana21).imageSize)
    }
}
