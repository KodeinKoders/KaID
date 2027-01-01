package app.kaid

import app.kaid.core.Action
import app.kaid.core.Generator
import app.kaid.core.Params
import app.kaid.core.ProjectSession
import app.kaid.core.gemini.GeminiClient
import app.kaid.project.ProjectScreen
import app.kaid.ui.French
import app.kaid.project.ProjectUi
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.awt.AlphaComposite
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.Base64
import java.util.concurrent.Executors
import javax.imageio.ImageIO
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteRecursively
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel

/**
 * Draws what the design's "States" and "Results" boards show: a generation that runs, with its thoughts; the notices of the errors; the results
 * of the segmentation, the layers and the upscaling. A local server answers as the Gemini API does, with the pictures of the design's scene.
 */
@OptIn(ExperimentalPathApi::class)
class StatesRenderTest {
    private val folder = Files.createTempDirectory("kaid-states").resolve("Phares de Bretagne")
    private val sample = SampleProject(folder)
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply { executor = Executors.newCachedThreadPool() }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** What the server does with a call. */
    private var handler: (HttpExchange) -> Unit = { answer(it, 200, "") }

    init {
        server.createContext("/") { exchange ->
            exchange.requestBody.readAllBytes()
            handler(exchange)
        }
        server.start()
    }

    private val session = ProjectSession(
        sample.store,
        Generator(GeminiClient({ "k" }, baseUrl = "http://127.0.0.1:${server.address.port}/v1beta"), sample.store),
        scope,
        saveDelayMillis = 10,
    )

    @AfterTest
    fun stop() {
        scope.cancel()
        server.stop(0)
        runCatching { folder.parent.deleteRecursively() }
    }

    private fun ui() = ProjectUi(session).apply {
        params = Params(thinkingLevel = "high")
        expanded = setOf(sample.root)
    }

    private fun answer(exchange: HttpExchange, status: Int, body: String) {
        val bytes = body.toByteArray()
        exchange.sendResponseHeaders(status, if (bytes.isEmpty()) -1 else bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }

    private fun event(parts: String, finish: String? = null): String =
        "data: {\"candidates\": [{\"content\": {\"role\": \"model\", \"parts\": [$parts]}${finish?.let { ", \"finishReason\": \"$it\"" } ?: ""}}]}\r\n\r\n"

    private fun quoted(text: String) = "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\""

    private fun thought(text: String) = event("{\"text\": ${quoted(text)}, \"thought\": true}")

    private fun caption(text: String) = event("{\"text\": ${quoted(text)}}")

    private fun image(picture: BufferedImage): String {
        val bytes = ByteArrayOutputStream().also { ImageIO.write(picture, "png", it) }.toByteArray()
        return event("{\"inlineData\": {\"mimeType\": \"image/png\", \"data\": \"${Base64.getEncoder().encodeToString(bytes)}\"}, \"thoughtSignature\": \"c2ln\"}")
    }

    private val done = event("", "STOP")

    /** [source] where [keep] is true, transparent elsewhere: a cutout or a layer. */
    private fun cut(source: BufferedImage, keep: (Int, Int) -> Boolean): BufferedImage {
        val out = BufferedImage(source.width, source.height, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until source.height) for (x in 0 until source.width) if (keep(x, y)) out.setRGB(x, y, source.getRGB(x, y))
        return out
    }

    private fun waitFor(condition: () -> Boolean) {
        val until = System.currentTimeMillis() + 15_000
        while (!condition()) {
            check(System.currentTimeMillis() < until) { "Timed out" }
            Thread.sleep(50)
        }
    }

    @Test
    fun aGenerationThatRunsWithItsThoughts() {
        handler = { exchange ->
            exchange.sendResponseHeaders(200, 0)
            val out = exchange.responseBody
            for (text in listOf(
                "**Analyse de la demande.** Phare isolé, lumière de fin de journée, mer calme.",
                "**Composition.** Phare au tiers gauche, soleil bas à droite, horizon à 60 % de la hauteur.",
                "**Palette et lumière.** Ciel violet vers orange, reflets dorés sur l'eau, tour claire pour le contraste",
            )) {
                out.write(thought(text).toByteArray())
                out.flush()
            }
            runCatching { Thread.sleep(20_000) }
            runCatching { out.close() }
        }
        val ui = ui()
        val strip = sample.strip
        val last = session.project.value[strip]!!.frames.last().shown!!
        session.start(Action.Variation(strip, last.id, "Ajoute un orage au loin", Params(thinkingLevel = "high")), 2)
        waitFor { session.calls.value.size == 2 && session.calls.value.all { it.thoughts.contains("Palette") } }
        ui.select(strip)
        ui.selectFrame(session.project.value[strip]!!.frames.last().id, 0)
        for (dark in listOf(true, false)) {
            render("state-generating-${if (dark) "dark" else "light"}", 1440, 920, dark) { ProjectScreen(ui, "Phares de Bretagne", {}) }
        }
    }

    /** A tool that runs: a frame of the strip, on the stage, with the call. */
    @Test
    fun aToolThatRuns() {
        handler = { exchange ->
            exchange.sendResponseHeaders(200, 0)
            runCatching { Thread.sleep(20_000) }
            runCatching { exchange.responseBody.close() }
        }
        val ui = ui()
        ui.select(sample.root)
        ui.selectRootImage(sample.dusk.id)
        ui.selectTarget(session.start(Action.Layers(sample.root, sample.dusk.id, "", Params(transparent = true)), 1, title = French.layersFrame)!!)
        waitFor { session.calls.value.isNotEmpty() }
        render("state-tool-running-light", 1440, 920, false) { ProjectScreen(ui, "Phares de Bretagne", {}) }
    }

    @Test
    fun theNoticesOfTheErrors() {
        val ui = ui()
        val root = sample.root
        val image = sample.dusk
        fun fail(body: (HttpExchange) -> Unit) {
            handler = body
            session.start(Action.Variation(root, image.id, "Un phare", Params()), 1)
            waitFor { session.calls.value.isEmpty() }
        }
        fail { answer(it, 400, """{"error":{"code":400,"message":"API key not valid.","status":"INVALID_ARGUMENT","details":[{"reason":"API_KEY_INVALID"}]}}""") }
        fail { answer(it, 429, """{"error":{"code":429,"message":"Quota","status":"RESOURCE_EXHAUSTED","details":[{"retryDelay":"1s"}]}}""") }
        fail { answer(it, 200, event("", "IMAGE_SAFETY")) }
        fail { it.close() }
        assertEquals(4, session.notices.value.size)
        ui.select(root)
        for (dark in listOf(true, false)) {
            render("state-notices-${if (dark) "dark" else "light"}", 1440, 920, dark) { ProjectScreen(ui, "Phares de Bretagne", {}) }
        }
    }

    /** The frame of [action] on the first image of the discussion, its layers or objects as versions, on the stage. */
    private fun results(name: String, sse: String, action: Action, title: String): ProjectUi {
        handler = { answer(it, 200, sse) }
        val ui = ui()
        val target = session.start(action, 1, title = title)!!
        waitFor { session.calls.value.isEmpty() }
        assertTrue(session.project.value[target.node]!!.frames.single().versions.size > 1)
        ui.selectTarget(target)
        for (dark in listOf(true, false)) {
            render("results-$name-${if (dark) "dark" else "light"}", 1440, 920, dark) { ProjectScreen(ui, "Phares de Bretagne", {}) }
        }
        return ui
    }

    private val scene = picture(Scene.Dusk, 640, 360)

    // The places of the design's scene, in a picture of 640 × 360 (4 times its box of 160 × 90).
    private fun lighthouse(x: Int, y: Int) = x in 136..192 && y in 72..232
    private fun rock(x: Int, y: Int) = x in 88..240 && y in 232..288
    private fun sun(x: Int, y: Int) = (x - 472) * (x - 472) + (y - 184) * (y - 184) <= 36 * 36

    @Test
    fun theResultsOfASegmentation() {
        val sse = thought("**Repérer les objets.** Un phare, le rocher qui le porte, le soleil bas.") + caption("Phare\n") + image(cut(scene, ::lighthouse)) + caption("Rocher\n") + image(cut(scene, ::rock)) +
            caption("Soleil\n") + image(cut(scene, ::sun)) + done
        val ui = results("segmentation", sse, Action.Segmentation(sample.root, sample.dusk.id, "", Params()), French.objectsFrame)
        // An object, shown over the image it was cut from.
        for (shown in listOf(false, true)) {
            ui.showSegmentation = shown
            render("segmentation-node-${if (shown) "shown" else "cutout"}-dark", 1440, 920, true) { ProjectScreen(ui, "Phares de Bretagne", {}) }
        }
    }

    @Test
    fun theResultsOfLayers() {
        val background = BufferedImage(640, 360, BufferedImage.TYPE_INT_RGB).also { it.createGraphics().apply { drawImage(scene, 0, 0, null); dispose() } }
        val sse = thought("**Séparer les plans.** Le ciel et la mer forment le fond, le soleil, le rocher et le phare viennent devant.") +
            caption("Arrière-plan\n") + image(background) + caption("Soleil et reflets\n") + image(cut(scene, ::sun)) +
            caption("Rocher\n") + image(cut(scene, ::rock)) + caption("Phare\n") + image(cut(scene, ::lighthouse)) + done
        results("layers", sse, Action.Layers(sample.root, sample.dusk.id, "", Params(transparent = true)), French.layersFrame)
    }

    @Test
    fun theResultsOfAnUpscale() {
        val big = BufferedImage(1280, 720, BufferedImage.TYPE_INT_RGB).also {
            it.createGraphics().apply {
                composite = AlphaComposite.Src
                drawImage(picture(Scene.Dusk, 1280, 720), 0, 0, null)
                dispose()
            }
        }
        // An upscale is a frame of its strip, compared on the stage with the image it enlarged.
        handler = { answer(it, 200, image(big) + done) }
        val ui = ui()
        val last = session.project.value[sample.strip]!!.frames.last().shown!!
        val target = session.start(Action.Upscale(sample.strip, last.id, Params(imageSize = "4K")), 1)!!
        waitFor { session.calls.value.isEmpty() }
        ui.selectTarget(target)
        for (dark in listOf(true, false)) {
            render("results-upscale-${if (dark) "dark" else "light"}", 1440, 920, dark) { ProjectScreen(ui, "Phares de Bretagne", {}) }
        }
    }

    @Test
    fun aStripFromAnImageFile() {
        // A photo of the user's, and a file that is not an image, brought at once: a strip with no parent for the photo, a word for the other.
        val photo = folder.parent.resolve("Pointe du Raz.jpg")
        ImageIO.write(picture(Scene.Dusk, 1200, 900), "jpeg", photo.toFile())
        val notes = folder.parent.resolve("notes.txt").also { Files.writeString(it, "not an image") }
        val ui = ui()
        kotlinx.coroutines.runBlocking { ui.importImages(listOf(photo, notes)) }
        val project = session.project.value
        val strip = project.tops.last()
        assertEquals(null, strip.parent)
        assertEquals(app.kaid.core.Operation.Import, strip.frames.single().operation)
        assertEquals("Pointe du Raz", strip.displayName)
        assertEquals(strip.id, ui.node)
        assertEquals(1200 to 900, strip.frames.single().shown!!.let { it.width to it.height })
        // The panel takes the image's format and size, and keeps its model.
        assertEquals("4:3", ui.params.aspectRatio)
        assertEquals("1K", ui.params.imageSize)
        assertEquals(French.notImages(listOf("notes.txt")), ui.toast)
        ui.toast = null
        for (dark in listOf(true, false)) {
            render("strip-from-file-${if (dark) "dark" else "light"}", 1440, 920, dark) { ProjectScreen(ui, "Phares de Bretagne", {}) }
        }
        // Its Infos: its file rather than a model, no cost.
        ui.tab = app.kaid.project.SideTab.Info
        render("strip-from-file-infos-light", 1440, 920, false) { ProjectScreen(ui, "Phares de Bretagne", {}) }
        ui.tab = app.kaid.project.SideTab.Params
        // A tool on it, through the server: an extended frame, which puts the photo's own pixels back over the model's, follows it in its strip.
        val source = strip.frames.single().shown!!
        val plan = app.kaid.core.Outpainting.plan(source.width, source.height, source.width / 2, 0, app.kaid.core.Anchor.Left)!!
        val composition = app.kaid.core.Outpainting.compose(Files.readAllBytes(sample.store.image(source.file)), plan)
        handler = { answer(it, 200, image(picture(Scene.Dusk, plan.width, plan.height)) + done) }
        val action = Action.Outpaint(strip.id, source.id, "", Params(model = app.kaid.core.ImageModels.nanoBanana3.id), plan, composition)
        val target = session.start(action, 1)!!
        waitFor { session.calls.value.isEmpty() }
        assertEquals(strip.id, target.node)
        val extended = session.project.value.node(strip.id).frames
        assertEquals(listOf(app.kaid.core.Operation.Import, app.kaid.core.Operation.Outpaint), extended.map { it.operation })
        assertEquals(plan.width to plan.height, extended.last().shown!!.let { it.width to it.height })
    }
}
