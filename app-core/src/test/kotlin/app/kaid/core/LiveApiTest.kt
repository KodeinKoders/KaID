package app.kaid.core

import app.kaid.core.gemini.GeminiClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assume.assumeTrue
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteRecursively
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * Calls the real Gemini API, with the key of `.nano-banana-test.env`: each operation of KaID once, at 1K, the cheapest. Paid calls, so only with
 * `KAID_LIVE_TESTS=1`. The project is kept in `build/live` when `KAID_LIVE_KEEP=1`, to look at the images.
 */
@OptIn(ExperimentalPathApi::class)
class LiveApiTest {
    private val key: String? = System.getenv("KAID_TEST_ENV_FILE")?.let(::readKeyFile)
    private val keep = System.getenv("KAID_LIVE_KEEP") == "1"
    private val folder: Path = if (keep) {
        Path.of("build/live").also { it.toFile().deleteRecursively(); Files.createDirectories(it) }.resolve("Live")
    } else {
        Files.createTempDirectory("kaid-live").resolve("Live")
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val store by lazy { ProjectStore.create(folder) }
    private val generator by lazy { Generator(GeminiClient({ key }), store) }
    private val session by lazy { ProjectSession(store, generator, scope, saveDelayMillis = 10) }

    /** The size of the body of the request of [action], as it would be sent. */
    private fun bodySize(action: Action): Int = GeminiClient.requestBody(generator.request(session.project.value, action)).toString().length

    private fun signatureSize(image: Image): Long = image.signature?.let { Files.size(store.image(it)) } ?: 0

    @AfterTest
    fun stop() {
        scope.cancel()
        runCatching { session.flush() }
        if (!keep) folder.parent.deleteRecursively()
    }

    private val nb3 = Params(model = ImageModels.nanoBanana3.id, imageSize = "1K", aspectRatio = "16:9", thinkingLevel = "minimal", includeThoughts = false)

    /** Waits until no call runs, and fails on a notice. */
    private suspend fun settle() {
        withTimeout(240_000) {
            delay(300)
            while (session.calls.value.isNotEmpty()) delay(200)
        }
        session.notices.value.firstOrNull()?.let { fail("The API answered with a notice: $it") }
    }

    private fun images(node: NodeId): List<Image> {
        val project = session.project.value
        val n = project[node] ?: fail("No node $node")
        return n.turns.flatMap { it.images } + n.frames.flatMap { it.versions }
    }

    @Test
    fun everyOperationOfKaid() = runBlocking {
        assumeTrue("KAID_LIVE_TESTS=1 calls the real Gemini API", System.getenv("KAID_LIVE_TESTS") == "1" && key != null)

        // A new discussion with the cheapest model.
        val lite = session.start(Action.Generate("A small red lighthouse on a rock, flat illustration", Params(model = "gemini-3.1-flash-lite-image", imageSize = "1K")), 1)!!
        settle()
        assertTrue(images(lite.node).size == 1, "Flash-Lite generation")
        println("Flash-Lite: ${images(lite.node).single()}")

        // A new discussion with Nano Banana 3, with its thoughts.
        val root = session.start(Action.Generate("A Breton lighthouse at dusk, calm sea, golden light", nb3.copy(thinkingLevel = "high", includeThoughts = true)), 1)!!
        settle()
        val first = images(root.node).single()
        println("NB3: $first, thoughts: ${first.thoughts.size}")

        // A variation: the model's image goes back with its thought signature.
        val variation = session.start(Action.Variation(root.node, first.id, "Same scene with a stormy sky", nb3), 1)!!
        settle()
        val stormy = images(variation.node).single()
        println("Variation: $stormy")

        // And another one after it, so that the history has two exchanges of the model.
        val next = session.start(Action.Variation(variation.node, stormy.id, "Add heavy rain", nb3), 1)!!
        settle()
        println("Variation 2: ${images(next.node).last()}")

        // A mask edit: the right half.
        val source = ImageIO.read(store.image(first.file).toFile())
        val mask = BufferedImage(source.width, source.height, BufferedImage.TYPE_BYTE_GRAY)
        mask.createGraphics().apply { color = java.awt.Color.WHITE; fillRect(source.width / 2, 0, source.width / 2, source.height); dispose() }
        val maskBytes = ByteArrayOutputStream().also { ImageIO.write(mask, "png", it) }.toByteArray()
        val masked = session.start(Action.MaskEdit(root.node, first.id, "Add a seagull flying in the masked area", nb3, maskBytes), 1)!!
        settle()
        println("Mask edit: ${images(masked.node).last()}")

        // The tools: each a frame, the layers or the objects its versions.
        for (action in listOf(
            Action.Segmentation(root.node, first.id, "", nb3),
            Action.Layers(root.node, first.id, "", nb3.copy(transparent = true)),
        )) {
            val target = session.start(action, 1) ?: fail("No call for ${action.operation}")
            settle()
            val versions = session.project.value[target.node]?.frames?.firstOrNull { it.id == target.frame }?.versions.orEmpty()
            println("${action.operation}: ${versions.size} image(s): ${versions.map { "${it.width}×${it.height} ${it.caption}" }}")
            assertTrue(versions.isNotEmpty(), "${action.operation} gave images")
        }
        val upscale = session.start(Action.Upscale(root.node, first.id, nb3.copy(imageSize = "2K")), 1)!!
        settle()
        println("Upscaling: ${images(upscale.node).last()}")
    }

    /** The share of the pixels of the 6 pixels at the edge of [image] that are still the grey of a canvas: what the model left of it. */
    private fun greyEdge(image: Image): Double {
        val pixels = ImageIO.read(store.image(image.file).toFile())
        var grey = 0
        var all = 0
        for (y in 0 until pixels.height) for (x in 0 until pixels.width) {
            if (x in 6 until pixels.width - 6 && y in 6 until pixels.height - 6) continue
            val rgb = pixels.getRGB(x, y)
            val channels = listOf(rgb shr 16 and 0xff, rgb shr 8 and 0xff, rgb and 0xff)
            all++
            if (channels.all { kotlin.math.abs(it - 128) <= 12 }) grey++
        }
        return grey.toDouble() / all
    }

    /**
     * A custom format, a poker card (63:88), as KaID makes one: a first image over a canvas of its format, with a prompt that says nothing of it, by
     * each model; a variation of it at 4K, which asks for no format; a variation into it from an image of another format, after its context; a
     * transparent one; and an upscale that doubles an image of it.
     */
    @Test
    fun aCustomFormat() = runBlocking {
        assumeTrue("KAID_LIVE_TESTS=1 calls the real Gemini API", System.getenv("KAID_LIVE_TESTS") == "1" && key != null)
        val card = nb3.copy(aspectRatio = "63:88", imageSize = "2K")
        fun report(label: String, image: Image) =
            println("$label: ${image.width}×${image.height}, ratio ${"%.5f".format(image.width.toDouble() / image.height)} (63:88 = ${"%.5f".format(63.0 / 88)}), grey edge ${"%.1f".format(100 * greyEdge(image))} %")

        val root = session.start(Action.Generate("Le roi de cœur, carte à jouer de style Art nouveau, avec ses index dans les quatre coins", card), 1)!!
        settle()
        val king = images(root.node).single()
        report("NB3 2K", king)
        assertTrue(king.width == 1696 && king.height == 2368, "NB3 draws at the size of its canvas")

        val lite = session.start(Action.Generate("La dame de pique, carte à jouer de style Art déco", card.copy(model = ImageModels.nanoBanana2Lite.id, imageSize = "1K", thinkingLevel = null)), 1)!!
        settle()
        val queen = images(lite.node).single()
        report("Flash-Lite 1K", queen)
        assertTrue(Formats.matches(queen.width, queen.height, "63:88"), "Flash-Lite keeps the format of its canvas")

        val big = session.start(Action.Variation(root.node, king.id, "Le même roi, tenant un lys", card.copy(imageSize = "4K")), 1)!!
        settle()
        val lily = images(big.node).last()
        report("Variation 4K", lily)
        assertTrue(Formats.matches(lily.width, lily.height, "63:88"), "A variation keeps the custom format")

        val wide = session.start(Action.Generate("A Breton lighthouse at dusk, flat illustration", nb3.copy(aspectRatio = "3:4")), 1)!!
        settle()
        val lighthouse = images(wide.node).single()
        val into = session.start(Action.Variation(wide.node, lighthouse.id, "Make it a playing card: the ace of spades, with this lighthouse inside the spade", card.copy(imageSize = "1K")), 1)!!
        settle()
        val ace = images(into.node).last()
        report("Variation into 63:88", ace)
        assertTrue(Formats.matches(ace.width, ace.height, "63:88"), "A variation from another format is drawn over the canvas")

        val clear = session.start(Action.Generate("A single ornate golden crown, nothing else", card.copy(imageSize = "1K", transparent = true)), 1)!!
        settle()
        val crown = images(clear.node).single()
        val alpha = ImageIO.read(store.image(crown.file).toFile()).colorModel.hasAlpha()
        report("Transparent", crown)
        println("Transparent: alpha $alpha")

        val upscale = session.start(Action.Upscale(lite.node, queen.id, nb3.copy(imageSize = "2K")), 1)!!
        settle()
        val enlarged = images(upscale.node).last()
        println("Upscale of ${queen.width}×${queen.height}: ${enlarged.width}×${enlarged.height}")
        assertTrue(enlarged.width * queen.height == enlarged.height * queen.width, "An upscale that doubles the image keeps its proportions")
    }

    /**
     * An outpainting: a 3:4 image made 16:9-ish by adding to its right, with no prompt; the image stays as it was, and a variation goes on from
     * the outpainted one (its image is not the model's any more, but goes with the model's signature).
     */
    @Test
    fun anOutpainting() = runBlocking {
        assumeTrue("KAID_LIVE_TESTS=1 calls the real Gemini API", System.getenv("KAID_LIVE_TESTS") == "1" && key != null)
        val root = session.start(Action.Generate("A Breton lighthouse on a cliff at dusk, flat illustration", nb3.copy(aspectRatio = "3:4")), 1)!!
        settle()
        val first = images(root.node).single()
        // 864 + 50 %: a frame whose width is not in whole patches.
        val plan = Outpainting.plan(first.width, first.height, first.width / 2, 0, Anchor.Left)!!
        val composition = Outpainting.compose(Files.readAllBytes(store.image(first.file)), plan)
        // The model's own image, before KaID puts the image back over it: its size, and how far it kept the image.
        val raw = GeminiClient({ key }).generate(generator.request(session.project.value, Action.Outpaint(root.node, first.id, "", nb3, plan, composition)))
            .images.single()
        val drawn = ImageIO.read(java.io.ByteArrayInputStream(raw.bytes))
        if (keep) Files.write(folder.resolve("outpaint-raw.png"), raw.bytes)
        val original = ImageIO.read(java.io.ByteArrayInputStream(composition.image))
        val (kl, kt, kr, kb) = plan.kept.toList()
        var rawDiff = 0L
        var count = 0
        if (drawn.width == plan.width && drawn.height == plan.height) {
            for (y in kt until kb step 4) for (x in kl until kr step 4) {
                rawDiff += kotlin.math.abs((original.getRGB(x - plan.x, y - plan.y) shr 8 and 0xff) - (drawn.getRGB(x, y) shr 8 and 0xff))
                count++
            }
        }
        println("Outpaint raw: plan ${plan.width}×${plan.height}, model ${drawn.width}×${drawn.height}, mean difference in the kept area ${if (count > 0) rawDiff.toDouble() / count else -1.0}")
        val out = session.start(Action.Outpaint(root.node, first.id, "", nb3, plan, composition), 1, title = "outpaint")!!
        settle()
        val wide = images(out.node).last()
        println("Outpaint of ${first.width}×${first.height}: plan $plan, band ${plan.band}, image ${wide.width}×${wide.height}")
        assertTrue(wide.width == plan.width && wide.height == plan.height, "The image is the frame's size")
        // The image is as it was, where the model kept it.
        val before = ImageIO.read(store.image(first.file).toFile())
        val after = ImageIO.read(store.image(wide.file).toFile())
        var diff = 0L
        for (y in 0 until before.height step 4) for (x in 0 until before.width - plan.band step 4) {
            val a = before.getRGB(x, y)
            val b = after.getRGB(x, y)
            diff += kotlin.math.abs((a shr 8 and 0xff) - (b shr 8 and 0xff))
        }
        println("Outpaint: mean difference in the image ${diff.toDouble() / ((before.height / 4) * ((before.width - plan.band) / 4))}")
        val next = session.start(Action.Variation(out.node, wide.id, "The same at night", nb3.copy(aspectRatio = "16:9")), 1)!!
        settle()
        println("Variation after the outpaint: ${images(next.node).last()}")
    }

    /**
     * The formats of Flash-Lite that Google's guide does not list: a common portrait one (2:3) and the newest, very tall or very wide (1:4,
     * 1:8, 4:1, 8:1). Each must be accepted, and the image must have that format.
     */
    @Test
    fun theFormatsOfFlashLite() = runBlocking {
        assumeTrue("KAID_LIVE_TESTS=1 calls the real Gemini API", System.getenv("KAID_LIVE_TESTS") == "1" && key != null)
        val only = System.getenv("KAID_LIVE_RATIOS")?.split(',')
        val ratios = listOf("2:3" to 2.0 / 3, "1:4" to 1.0 / 4, "1:8" to 1.0 / 8, "4:1" to 4.0, "8:1" to 8.0).filter { only == null || it.first in only }
        for ((ratio, expected) in ratios) {
            val params = Params(model = ImageModels.nanoBanana2Lite.id, imageSize = "1K", aspectRatio = ratio)
            val call = session.start(Action.Generate("A tall red lighthouse on a rock, flat illustration", params), 1)!!
            settle()
            val image = images(call.node).single()
            val actual = image.width.toDouble() / image.height
            println("Flash-Lite $ratio: ${image.width}×${image.height}")
            assertTrue(kotlin.math.abs(actual / expected - 1) < 0.05, "Flash-Lite at $ratio made a ${image.width}×${image.height} image")
        }
    }

    /**
     * The context at the default size, 2K, and from a 4K upscale: a branch of variations, with the size of each request before it is sent. The
     * API takes 20 MB at most.
     */
    @Test
    fun theContextAt2kAnd4k() = runBlocking {
        assumeTrue("KAID_LIVE_TESTS=1 calls the real Gemini API", System.getenv("KAID_LIVE_TESTS") == "1" && key != null)
        val p2k = nb3.copy(imageSize = "2K")
        val root = session.start(Action.Generate("A Breton lighthouse at dusk, calm sea, golden light", p2k), 1)!!
        settle()
        var node = root.node
        var image = images(node).single()
        println("2K: ${image.width}×${image.height}, png ${Files.size(store.image(image.file))}, signature ${signatureSize(image)}")
        for (step in 1..3) {
            val action = Action.Variation(node, image.id, listOf("Make the sky stormy", "Add heavy rain", "Add a boat")[step - 1], p2k)
            println("Variation $step: body ${bodySize(action)} bytes")
            val target = session.start(action, 1)!!
            settle()
            node = target.node
            image = images(node).last()
            println("  → ${image.width}×${image.height}, png ${Files.size(store.image(image.file))}, signature ${signatureSize(image)}")
        }

        // A 4K upscale of the last one, a frame of the strip, then a variation of it.
        val placed = session.start(Action.Upscale(node, image.id, p2k.copy(imageSize = "4K")), 1)!!
        settle()
        val upscaled = images(placed.node).last()
        println("4K: ${upscaled.width}×${upscaled.height}, png ${Files.size(store.image(upscaled.file))}, signature ${signatureSize(upscaled)}")
        val from4k = Action.Variation(placed.node, upscaled.id, "Make it night", p2k)
        println("Variation from 4K: body ${bodySize(from4k)} bytes")
        session.start(from4k, 1)
        settle()
        println("  → ${images(placed.node).last()}")
    }

    /** A mask edit on a 2K image of NB3 (2720 × 1530 in 16:9) as it is: the "2K patch budget" of the base image is a number of pixels. */
    @Test
    fun aMaskEditOnA2kImage() = runBlocking {
        assumeTrue("KAID_LIVE_TESTS=1 calls the real Gemini API", System.getenv("KAID_LIVE_TESTS") == "1" && key != null)
        val p2k = nb3.copy(imageSize = "2K")
        val root = session.start(Action.Generate("A Breton lighthouse at dusk, calm sea", p2k), 1)!!
        settle()
        val first = images(root.node).single()
        println("2K: ${first.width}×${first.height}")
        val mask = BufferedImage(first.width, first.height, BufferedImage.TYPE_BYTE_GRAY)
        mask.createGraphics().apply { color = java.awt.Color.WHITE; fillRect(first.width / 2, 0, first.width / 2, first.height / 2); dispose() }
        val maskBytes = ByteArrayOutputStream().also { ImageIO.write(mask, "png", it) }.toByteArray()
        val masked = session.start(Action.MaskEdit(root.node, first.id, "Add a seagull flying in the masked area", p2k, maskBytes), 1)!!
        settle()
        println("Mask edit: ${images(masked.node).last()}")
    }

    /**
     * A mask edit on a 4K upscale, which the mask editor sends made smaller, to 2048² pixels (its `maskSize`), with the mask at that size; and the
     * mask editor's object tool: a segmentation of the object marked by a red circle.
     */
    @Test
    fun aMaskOnA4kImageAndAMarkedObject() = runBlocking {
        assumeTrue("KAID_LIVE_TESTS=1 calls the real Gemini API", System.getenv("KAID_LIVE_TESTS") == "1" && key != null)
        val root = session.start(Action.Generate("A Breton lighthouse at dusk, calm sea", nb3), 1)!!
        settle()
        val first = images(root.node).single()
        val placed = session.start(Action.Upscale(root.node, first.id, nb3.copy(imageSize = "4K")), 1)!!
        settle()
        val big = images(placed.node).last()
        println("4K: ${big.width}×${big.height}")

        val (w, h) = maskSize(big.width, big.height)
        val source = ImageIO.read(store.image(big.file).toFile())
        val base = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB).also { it.createGraphics().apply { drawImage(source, 0, 0, w, h, null); dispose() } }
        val mask = BufferedImage(w, h, BufferedImage.TYPE_BYTE_GRAY)
        mask.createGraphics().apply { color = java.awt.Color.WHITE; fillRect(w / 2, 0, w / 2, h / 2); dispose() }
        fun png(image: BufferedImage) = ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
        val edited = session.start(Action.MaskEdit(placed.node, big.id, "Add a seagull flying in the masked area", nb3, png(mask), png(base)), 1)!!
        settle()
        println("Mask edit on a ${w}×$h base: ${images(edited.node).last()}")

        val small = ImageIO.read(store.image(first.file).toFile())
        val marked = BufferedImage(small.width, small.height, BufferedImage.TYPE_INT_RGB)
        marked.createGraphics().apply {
            drawImage(small, 0, 0, null)
            color = java.awt.Color.RED
            stroke = java.awt.BasicStroke(small.width / 120f)
            val r = small.width / 40
            drawOval(small.width / 2 - r, small.height / 2 - r, r * 2, r * 2)
            dispose()
        }
        val objects = session.runOnce(Action.Segmentation(root.node, first.id, "", nb3, marked = png(marked)))
        println("Marked object: ${objects.map { "${it.width}×${it.height} ${it.caption}" }}")
        assertTrue(objects.isNotEmpty(), "The marked object was cut out")
    }

    /**
     * Which files each model takes with a prompt: those of the folder `KAID_LIVE_FILES` (a PDF, sounds, a video…), each with a prompt that asks to
     * follow it, at 1K. What it answers is printed, and its image written beside the files, to see whether the model read the file.
     */
    @Test
    fun theFilesThatEachModelTakes() = runBlocking {
        val folder = System.getenv("KAID_LIVE_FILES")?.let(Path::of)
        assumeTrue("KAID_LIVE_TESTS=1 and KAID_LIVE_FILES=<folder> call the real Gemini API", System.getenv("KAID_LIVE_TESTS") == "1" && key != null && folder != null)
        val client = GeminiClient({ key })
        val files = Files.list(folder!!).use { list -> list.filter { it.fileName.toString().startsWith("probe.") }.sorted().toList() }
        for (model in ImageModels.all) {
            for (file in files) {
                val mime = mimeTypeOf(file.fileName.toString())
                val request = app.kaid.core.gemini.ImageRequest(
                    model = model.id,
                    contents = listOf(
                        app.kaid.core.gemini.Content.user(
                            app.kaid.core.gemini.Part.Blob(mime, Files.readAllBytes(file)),
                            app.kaid.core.gemini.Part.Text("Follow the instruction of the attached file."),
                        ),
                    ),
                    aspectRatio = "1:1",
                    imageSize = "1K",
                    thinkingLevel = model.thinkingLevels.firstOrNull(),
                )
                val answer = try {
                    val result = client.generate(request)
                    result.images.firstOrNull()?.let { image ->
                        Files.write(folder.resolve("${model.id}-${file.fileName}.png"), image.bytes)
                    }
                    "OK, ${result.images.size} image(s), text: ${result.text?.take(120)}, usage: ${result.usage}"
                } catch (e: app.kaid.core.gemini.GeminiException) {
                    "${e::class.simpleName}: ${e.message?.take(300)}"
                }
                println("FILES ${model.id} $mime: $answer")
            }
        }
    }
}
