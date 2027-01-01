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
    fun aNewPromptOfARootGoesWithThePromptsBeforeItAndTheirFilesButNotTheirImages() {
        val reference = store.writeImage(ByteArray(10) { 2 })
        val (one, root) = Project().addDiscussion(Turn(StepId.random(), "a lighthouse at dusk", Params(files = listOf(PromptFile(reference, "phare.png", "image/png"))), 2, listOf(image(), image())))
        val project = one.addTurn(root, Turn(StepId.random(), "with a storm", Params(), 1, listOf(image())))
        val contents = generator.request(project, Action.Generate("the same in winter", Params(), root)).contents
        assertEquals(listOf("user", "model", "user", "model", "user"), contents.map { it.role })
        assertEquals(listOf("a lighthouse at dusk", "with a storm", "the same in winter"), contents.filter { it.role == "user" }.map { (it.parts.last() as Part.Text).text })
        // Each answer stands for the images, which stay home with their signatures; the files of a prompt before go with it.
        contents.filter { it.role == "model" }.forEach { assertEquals(Generator.PREVIOUS_IMAGE, (it.parts.single() as Part.Text).text) }
        assertEquals(listOf("image/png"), contents.flatMap { it.parts }.filterIsInstance<Part.Blob>().map { it.mimeType })
        assertTrue(contents.first().parts.first() is Part.Blob)
    }

    @Test
    fun theFilesOfAPromptGoBeforeItATextAsTextTheOthersAsDataOfTheirType() {
        fun file(bytes: ByteArray, name: String) = PromptFile(store.writeImage(bytes, name.substringAfterLast('.')), name, mimeTypeOf(name))
        val notes = file("Un phare breton, ciel d'orage".toByteArray(), "notes.md")
        val pdf = file(byteArrayOf(1, 2, 3), "brief.pdf")
        val photo = file(ByteArray(10) { 2 }, "photo.jpg")
        val params = Params(files = listOf(notes, pdf, photo))
        val (project, root) = Project().addDiscussion(Turn(StepId.random(), "a lighthouse", Params(), 1, listOf(image())))
        val parts = generator.request(project, Action.Generate("the same at night", params, root)).contents.last().parts
        assertEquals(4, parts.size)
        assertEquals("File \"notes.md\":\nUn phare breton, ciel d'orage", (parts[0] as Part.Text).text)
        assertEquals("application/pdf", (parts[1] as Part.Blob).mimeType)
        assertEquals("image/jpeg", (parts[2] as Part.Blob).mimeType)
        assertEquals("the same at night", (parts[3] as Part.Text).text)
        // From an image, the same after the context; and they are in the context of the calls after them.
        val image = project.node(root).turns.single().images.single()
        val variation = generator.request(project, Action.Variation(root, image.id, "with a moon", params)).contents.last().parts
        assertEquals(listOf("File \"notes.md\":\nUn phare breton, ciel d'orage", "with a moon"), variation.filterIsInstance<Part.Text>().map { it.text })
        val (withFiles, root2) = Project().addDiscussion(Turn(StepId.random(), "a lighthouse", params, 1, listOf(image())))
        val first = withFiles.node(root2).turns.single().images.single()
        val context = generator.request(withFiles, Action.Variation(root2, first.id, "with a moon", Params())).contents.first().parts
        assertEquals(listOf("application/pdf", "image/jpeg"), context.filterIsInstance<Part.Blob>().map { it.mimeType })
    }

    @Test
    fun theFilesOfTheContextOnlyGoToAModelThatReadsThem() {
        val sound = PromptFile(store.writeImage(byteArrayOf(1, 2), "wav"), "consigne.wav", "audio/wav")
        val pdf = PromptFile(store.writeImage(byteArrayOf(3), "pdf"), "brief.pdf", "application/pdf")
        val (project, root) = Project().addDiscussion(Turn(StepId.random(), "a lighthouse", Params(files = listOf(sound, pdf)), 1, listOf(image())))
        val first = project.node(root).turns.single().images.single()
        fun types(model: ImageModel) = generator.request(project, Action.Variation(root, first.id, "with a moon", Params().forModel(model)))
            .contents.flatMap { it.parts }.filterIsInstance<Part.Blob>().map { it.mimeType }.filter { !it.startsWith("image/") }
        // No model hears the sound: it would be billed without being heard. The PDF goes.
        assertEquals(listOf("application/pdf"), types(ImageModels.nanoBanana3))
        assertEquals(listOf("application/pdf"), types(ImageModels.nanoBanana2Lite))
    }

    @Test
    fun theFilesOfTheHistoryGoWithinTheLimitsTheNearestFirstAndANameStandsForThoseThatDoNot() {
        fun images(count: Int, prefix: String) = (1..count).map { PromptFile(store.writeImage(byteArrayOf(it.toByte()), "png"), "$prefix$it.png", "image/png") }
        val sound = PromptFile(store.writeImage(byteArrayOf(9), "wav"), "consigne.wav", "audio/wav")
        // 10 images, then 5 and a sound, then the new prompt with 1: the 10 of the oldest prompt do not fit in the 14 of a call.
        val (one, root) = Project().addDiscussion(Turn(StepId.random(), "a character", Params(files = images(10, "old")), 1, listOf(image())))
        val project = one.addTurn(root, Turn(StepId.random(), "give him these features", Params(files = images(5, "portrait") + sound), 1, listOf(image())))
        val contents = generator.request(project, Action.Generate("in winter", Params(files = images(1, "new")), root)).contents
        val users = contents.filter { it.role == "user" }
        // The oldest prompt goes, its files named in their place.
        assertEquals((1..10).map { "[file: old$it.png]" } + "a character", users[0].parts.map { (it as Part.Text).text })
        // The nearest one goes with its images; Nano Banana 3 does not hear the sound, which is named.
        assertEquals(5, users[1].parts.count { it is Part.Blob })
        assertTrue(users[1].parts.any { it is Part.Text && it.text == "[file: consigne.wav]" })
        assertEquals(1, users[2].parts.count { it is Part.Blob })
    }

    /** A PNG of [width] × [height], written in the project. */
    private fun png(width: Int, height: Int): String {
        val out = java.io.ByteArrayOutputStream()
        javax.imageio.ImageIO.write(java.awt.image.BufferedImage(width, height, java.awt.image.BufferedImage.TYPE_INT_RGB), "png", out)
        return store.writeImage(out.toByteArray(), "png")
    }

    @Test
    fun aFirstImageOfACustomFormatIsDrawnOverACanvasOfItsFormat() {
        val (project, root) = Project().addDiscussion(Turn(StepId.random(), "a lighthouse", Params(), 1, listOf(image())))
        val request = generator.request(project, Action.Generate("the king of hearts", Params(aspectRatio = "63:88", imageSize = "2K"), root))
        // No format: the API has none such, and refuses it.
        assertNull(request.aspectRatio)
        assertEquals("2K", request.imageSize)
        val last = request.contents.last().parts
        val (canvas, mask) = last.take(2).map { it as Part.Blob }
        assertEquals(listOf("BASE_IMAGE", "MASK"), listOf(canvas.referenceType, mask.referenceType))
        assertEquals(1696 to 2368, Generator.imageSize(canvas.bytes))
        assertEquals(1696 to 2368, Generator.imageSize(mask.bytes))
        assertEquals("${Generator.CANVAS_INSTRUCTION}\n\nthe king of hearts", (last.last() as Part.Text).text)
        // The history goes before it, with the user's prompt alone.
        assertEquals("a lighthouse", (request.contents.first().parts.last() as Part.Text).text)

        // Nano Banana 2 Lite takes no mask: two images, which the instruction explains; 1K is billed as 1K.
        val lite = generator.request(project, Action.Generate("the king", Params(model = ImageModels.nanoBanana2Lite.id, aspectRatio = "63:88"), root))
        assertEquals("1K", lite.imageSize)
        val parts = lite.contents.last().parts.take(2).map { it as Part.Blob }
        assertTrue(parts.all { it.referenceType == null })
        assertEquals(800 to 1120, Generator.imageSize(parts[0].bytes))
    }

    @Test
    fun aVariationKeepsTheCustomFormatOfItsImageOrIsDrawnOverItsCanvas() {
        val card = Image(ImageId.random(), png(1696, 2368), 1696, 2368, signature = store.writeImage(ByteArray(10) { 'a'.code.toByte() }, "sig"))
        val wide = Image(ImageId.random(), png(864, 1152), 864, 1152, signature = store.writeImage(ByteArray(10) { 'a'.code.toByte() }, "sig"))
        val (project, root) = Project().addDiscussion(Turn(StepId.random(), "cards", Params(), 2, listOf(card, wide)))
        val params = Params(aspectRatio = "63:88", imageSize = "4K")
        // An image of the format: no format, no canvas; the size asked.
        val same = generator.request(project, Action.Variation(root, card.id, "holding a lily", params))
        assertNull(same.aspectRatio)
        assertEquals("4K", same.imageSize)
        assertEquals(listOf("holding a lily"), same.contents.last().parts.map { (it as Part.Text).text })
        // An image of another format: its context, then the canvas of the format.
        val other = generator.request(project, Action.Variation(root, wide.id, "as a card", params))
        assertNull(other.aspectRatio)
        assertEquals("2K", other.imageSize)
        assertEquals(listOf("user", "model", "user"), other.contents.map { it.role })
        assertEquals(listOf("BASE_IMAGE", "MASK"), other.contents.last().parts.take(2).map { (it as Part.Blob).referenceType })
        // An API's format goes as it did.
        assertEquals("3:4", generator.request(project, Action.Variation(root, card.id, "x", Params(aspectRatio = "3:4"))).aspectRatio)
    }

    @Test
    fun anImageWithoutSignatureGoesInTheSameMessageAsTheCanvas() {
        val brought = Image(ImageId.random(), png(864, 1152), 864, 1152)
        val (project, root) = Project().addDiscussion(Turn(StepId.random(), "", Params(), 1, listOf(brought)))
        val contents = generator.request(project, Action.Variation(root, brought.id, "as a card", Params(aspectRatio = "63:88"))).contents
        // One message, the image first: the instruction names the canvas and its mask by their look, not by their place.
        val parts = contents.single().parts
        assertEquals(null, (parts[0] as Part.Blob).referenceType)
        assertEquals(listOf("BASE_IMAGE", "MASK"), parts.filterIsInstance<Part.Blob>().drop(1).map { it.referenceType })
        assertTrue(Generator.CANVAS_INSTRUCTION.contains("uniformly grey") && !Generator.CANVAS_INSTRUCTION.contains("first image"))
    }

    @Test
    fun anOutpaintingSendsItsCanvasAndItsMaskToNanoBanana3() {
        val photo = Image(ImageId.random(), png(864, 1152), 864, 1152)
        val (project, root) = Project().addDiscussion(Turn(StepId.random(), "a lighthouse", Params(), 1, listOf(photo)))
        val plan = Outpainting.plan(864, 1152, 648, 0, Anchor.Left)!!
        val composition = Outpainting.compose(java.nio.file.Files.readAllBytes(store.image(photo.file)), plan)
        val request = generator.request(project, Action.Outpaint(root, photo.id, "a beach", Params(aspectRatio = "16:9", imageSize = "4K"), plan, composition))
        assertNull(request.aspectRatio)
        assertEquals("2K", request.imageSize)
        val parts = request.contents.single().parts
        assertEquals(listOf("BASE_IMAGE", "MASK"), parts.take(2).map { (it as Part.Blob).referenceType })
        assertEquals(1512 to 1152, Generator.imageSize((parts[0] as Part.Blob).bytes))
        assertEquals("${Generator.OUTPAINT_INSTRUCTION}\n\na beach", (parts.last() as Part.Text).text)
        // Only Nano Banana 3 takes a mask.
        val lite = runCatching { generator.request(project, Action.Outpaint(root, photo.id, "", Params(model = ImageModels.nanoBanana2Lite.id), plan, composition)) }
        assertTrue(lite.isFailure)
    }

    @Test
    fun aTextThatIsNotUtf8GoesAllTheSame() {
        // "café" in Latin-1: its é is not UTF-8.
        val latin = PromptFile(store.writeImage(byteArrayOf(0x63, 0x61, 0x66, 0xE9.toByte()), "csv"), "menu.csv", "text/csv")
        val (project, root) = Project().addDiscussion(Turn(StepId.random(), "a lighthouse", Params(), 1, listOf(image())))
        val text = (generator.request(project, Action.Generate("a menu", Params(files = listOf(latin)), root)).contents.last().parts.first() as Part.Text).text
        assertTrue(text.startsWith("File \"menu.csv\":\ncaf"), text)
    }

    @Test
    fun theModelsTakeTheFilesThatTheyRead() {
        val sound = PromptFile("a.wav", "a.wav", "audio/wav")
        val video = PromptFile("a.mp4", "a.mp4", "video/mp4")
        val pdf = PromptFile("a.pdf", "a.pdf", "application/pdf")
        val code = PromptFile("a.kt", "a.kt", mimeTypeOf("a.kt"))
        val gif = PromptFile("a.gif", "a.gif", mimeTypeOf("a.gif"))
        assertEquals(listOf(false, true, true, true, false), listOf(sound, video, pdf, code, gif).map(ImageModels.nanoBanana3::takes))
        assertEquals(listOf(false, true, true, true, false), listOf(sound, video, pdf, code, gif).map(ImageModels.nanoBanana2Lite::takes))
    }

    @Test
    fun theLastPromptMadeAgainHasTheHistoryItHadAndIsSaidOnceAfter() {
        val (one, root) = Project().addDiscussion(Turn(StepId.random(), "a lighthouse at dusk", Params(), 1, listOf(image())))
        val two = one.addTurn(root, Turn(StepId.random(), "with a storm", Params(), 1, listOf(image())))
        fun prompts(project: Project, action: Action) = generator.request(project, action).contents.filter { it.role == "user" }.map { (it.parts.single() as Part.Text).text }
        // Made again: the prompts before it, not itself.
        val again = Action.Generate("with a storm", Params(imageSize = "4K"), root, again = true)
        assertEquals(listOf("a lighthouse at dusk", "with a storm"), prompts(two, again))
        assertEquals("4K", generator.request(two, again).imageSize)
        // Once its new images came, a new prompt goes with the same history as before: the prompt made again is said once.
        val three = two.addTurn(root, Turn(StepId.random(), "with a storm", Params(), 1, listOf(image())))
        assertEquals(listOf("a lighthouse at dusk", "with a storm", "in winter"), prompts(three, Action.Generate("in winter", Params(), root)))
        assertEquals(listOf("a lighthouse at dusk", "with a storm"), prompts(three, again))
        assertEquals(2, historyOf(three.node(root)).size)
    }

    @Test
    fun aNewDiscussionGoesAlone() {
        val (project, _) = branch(image())
        val contents = generator.request(project, Action.Generate("a lighthouse", Params())).contents
        assertEquals(listOf("user"), contents.map { it.role })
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
    fun aVariationOfAnImageThatTheUserBroughtSendsItAsTheUsers() {
        val photo = store.importImage(jpegFile(640, 480))
        val image = Image(ImageId.random(), photo.file, photo.width, photo.height)
        val (project, strip) = Project().addImportedStrip(image, "photo", Params(aspectRatio = "4:3"))
        val contents = generator.request(project, Action.Variation(strip, image.id, "at night", Params(aspectRatio = "4:3"))).contents
        // One message of the user: the photo, as a JPEG, said to be the image to change, then the prompt.
        assertEquals(listOf("user"), contents.map { it.role })
        val parts = contents.single().parts
        assertEquals("image/jpeg", (parts[0] as Part.Blob).mimeType)
        assertNull((parts[0] as Part.Blob).signature)
        assertEquals(Generator.CURRENT_IMAGE, (parts[1] as Part.Text).text)
        assertEquals("at night", (parts.last() as Part.Text).text)
    }

    @Test
    fun everyToolTakesAnImageThatTheUserBroughtOfAnySize() {
        // A photo off the API's grid, under the 2K budget, and a phone's, over it.
        for ((width, height) in listOf(1000 to 667, 4032 to 3024)) {
            val photo = store.importImage(jpegFile(width, height))
            val image = Image(ImageId.random(), photo.file, photo.width, photo.height)
            val (project, strip) = Project().addImportedStrip(image, "photo", Params())
            val nb3 = Params(model = ImageModels.nanoBanana3.id)
            fun sent(action: Action) = generator.request(project, action).contents.single().parts.first() as Part.Blob

            // The mask edit sends the image as it is when it is in the budget; the editor makes it smaller otherwise (maskSize), the mask too.
            val (mw, mh) = maskSize(width, height)
            assertEquals(width <= 2048 && height <= 2048, mw == width && mh == height)
            val mask = Formats.fullMask(mw, mh)
            val base = if (mw != width) Formats.canvas(mw, mh) else null
            val edited = sent(Action.MaskEdit(strip, image.id, "a hat", nb3, mask, base))
            assertEquals(if (base == null) "image/jpeg" else "image/png", edited.mimeType)
            assertEquals("image/jpeg", sent(Action.Layers(strip, image.id, "", nb3)).mimeType)
            assertEquals("image/jpeg", sent(Action.Segmentation(strip, image.id, "", nb3)).mimeType)
            val upscale = generator.request(project, Action.Upscale(strip, image.id, nb3.copy(imageSize = "4K")))
            assertEquals("UPSCALE", upscale.task)
            assertEquals("image/jpeg", (upscale.contents.single().parts.single() as Part.Blob).mimeType)

            // The extended frame is drawn at the API's budget at most, the photo brought down with it.
            val plan = Outpainting.plan(width, height, width / 2, 0, Anchor.Left)!!
            assertTrue(plan.width <= 2048 * 2 && maskSize(plan.width, plan.height) == (plan.width to plan.height))
            val composition = Outpainting.compose(Files.readAllBytes(store.image(photo.file)), plan)
            val outpaint = generator.request(project, Action.Outpaint(strip, image.id, "", nb3, plan, composition))
            assertEquals(Formats.sizeOf(plan.width, plan.height), outpaint.imageSize)
        }
    }

    private fun jpegFile(width: Int, height: Int): Path {
        val picture = java.awt.image.BufferedImage(width, height, java.awt.image.BufferedImage.TYPE_INT_RGB)
        val file = folder.resolve("photo-${width}x$height.jpg")
        javax.imageio.ImageIO.write(picture, "jpeg", file.toFile())
        return file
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
    fun aSegmentationThinksAtTheLevelAskedAndTheLayersAtTheHighest() {
        val (project, node) = branch(image())
        val last = project.node(node).frames.last().shown!!
        val nb3 = Params(thinkingLevel = "minimal").forModel(ImageModels.nanoBanana3)
        assertEquals("minimal", generator.request(project, Action.Segmentation(node, last.id, "", nb3)).thinkingLevel)
        assertEquals("medium", generator.request(project, Action.Segmentation(node, last.id, "", nb3.copy(thinkingLevel = "medium"))).thinkingLevel)
        // The layers draw what the objects hide: they keep the highest level.
        assertEquals("high", generator.request(project, Action.Layers(node, last.id, "", nb3)).thinkingLevel)
    }

    @Test
    fun paramsForAnotherModelKeepWhatItOffers() {
        val params = Params(imageSize = "8K", thinkingLevel = "medium", transparent = true)
        val lite = params.forModel(ImageModels.nanoBanana2Lite)
        assertEquals("1K", lite.imageSize)
        assertEquals("minimal", lite.thinkingLevel)
        assertEquals(false, lite.transparent)
    }

    @Test
    fun nanoBanana21IsNoLongerOfferedButTheImagesItMadeSaySoAndKeepTheirPrice() {
        val id = "gemini-nano-banana-2.1"
        assertTrue(ImageModels.all.none { it.id == id })
        // No call goes to it: a node of an older project goes on with the default model.
        assertEquals(ImageModels.nanoBanana3, ImageModels.of(id))
        assertEquals(ImageModels.nanoBanana3.id, Params(model = id).forModel(ImageModels.of(id)).model)
        // Its images say its name, and its calls keep their price.
        assertEquals("Nano Banana 2.1", ImageModels.known(id).label)
        assertEquals(0.0336, CallUsage(id, 0, 0, 1120, emptyList()).cost.dollars, 1e-9)
    }

    /** The sizes that the API asked for, when it refused bigger ones of each format (see ECARTS-API.adoc), and those it took. */
    @Test
    fun theBaseOfAMaskFitsTheBudgetOfTheApi() {
        assertEquals(2720 to 1530, maskSize(2720, 1530))
        assertEquals(2048 to 2048, maskSize(2048, 2048))
        assertEquals(1344 to 756, maskSize(1344, 756))
        val refused = mapOf(
            (2144 to 2144) to (2048 to 2048), (2626 to 1751) to (2495 to 1664), (2476 to 1857) to (2336 to 1752),
            (2859 to 1608) to (2674 to 1504), (1608 to 2859) to (1504 to 2674), (3276 to 1404) to (3061 to 1312), (2730 to 1536) to (2720 to 1530),
        )
        for ((size, asked) in refused) {
            val (w, h) = maskSize(size.first, size.second)
            // In the budget, and at least as big as what the API asked for, which is cautious: it took 2496 × 1664 (asked 2495 × 1664),
            // 2720 × 1529 (asked 2674 × 1504), 2347 × 1760 (asked 2336 × 1752) and 3104 × 1330 (asked 3061 × 1312).
            assertTrue(((w + 31) / 32) * ((h + 31) / 32) <= MASK_PATCHES, "$size gives ${w}x$h, over the budget")
            assertTrue(w >= asked.first - 1 && h >= asked.second - 1, "$size gives ${w}x$h, smaller than $asked")
        }
        val (w, h) = maskSize(5376, 3024)
        assertTrue(((w + 31) / 32) * ((h + 31) / 32) <= MASK_PATCHES)
    }
}
