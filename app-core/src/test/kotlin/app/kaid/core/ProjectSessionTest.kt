package app.kaid.core

import app.kaid.core.gemini.GeminiClient
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteRecursively
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalPathApi::class)
class ProjectSessionTest {
    private val folder = Files.createTempDirectory("kaid-session")
    // Threads of their own for the calls, so that one that is held back does not hold the others.
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply { executor = java.util.concurrent.Executors.newCachedThreadPool() }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val requests = AtomicInteger()

    /** The answers of the server, in turn: an SSE body, or an error status. */
    private var answers: (Int) -> Pair<Int, String> = { 200 to sse }

    /** The answers of the server by what is asked, when it is set: the body of the request. */
    private var byRequest: ((String) -> Pair<Int, String>)? = null

    private val sse = javaClass.getResource("/gemini/stream-thoughts.sse")!!.readText()

    init {
        server.createContext("/") { exchange ->
            val request = exchange.requestBody.readAllBytes().decodeToString()
            val n = requests.getAndIncrement()
            val (status, body) = byRequest?.invoke(request) ?: answers(n)
            // -1: the connection drops, as when the network goes away.
            if (status == -1) {
                exchange.close()
                return@createContext
            }
            val bytes = body.toByteArray()
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
    }

    private val store = ProjectStore.create(folder)
    private val session = ProjectSession(
        store,
        Generator(GeminiClient({ "k" }, baseUrl = "http://127.0.0.1:${server.address.port}/v1beta"), store),
        scope,
        saveDelayMillis = 10,
    )

    @AfterTest
    fun stop() {
        // Waits for the writer too: Windows does not delete a file that it still has open.
        runBlocking { scope.coroutineContext.job.cancelAndJoin() }
        server.stop(0)
        folder.deleteRecursively()
    }

    private fun waitForCalls() = runBlocking {
        withTimeout(10_000) {
            delay(50)
            while (session.calls.value.isNotEmpty()) delay(20)
        }
    }

    @Test
    fun anOutpaintingPutsTheImageBackOverTheModelsInEachOfItsVersions() {
        val root = session.start(Action.Generate("a lighthouse", Params()), count = 1)!!.node
        waitForCalls()
        val source = session.project.value[root]!!.rootImages.single()
        // The model answers all blue.
        val blue = java.awt.image.BufferedImage(4, 4, java.awt.image.BufferedImage.TYPE_INT_RGB).apply {
            createGraphics().apply { color = java.awt.Color.BLUE; fillRect(0, 0, 4, 4); dispose() }
        }
        val bluePng = java.io.ByteArrayOutputStream().also { javax.imageio.ImageIO.write(blue, "png", it) }.toByteArray()
        val blueSse = sse.replace(Regex("\"data\": \"iVBOR[^\"]+\""), "\"data\": \"${java.util.Base64.getEncoder().encodeToString(bluePng)}\"")
        byRequest = { body -> 200 to if ("MASK" in body) blueSse else sse }
        val plan = Outpainting.plan(source.width, source.height, source.width, 0, Anchor.Left)!!
        val composition = Outpainting.compose(java.nio.file.Files.readAllBytes(store.image(source.file)), plan)
        val target = session.start(Action.Outpaint(root, source.id, "", Params(), plan, composition), count = 1)!!
        waitForCalls()
        fun versions() = session.project.value[target.node]!!.frames.single().versions
        val frame = session.project.value[target.node]!!.frames.single()
        assertEquals(plan, frame.outpaint)
        assertTrue(session.addVersions(frame.id, Action.Outpaint(root, source.id, "", Params(), plan, composition), 1))
        waitForCalls()
        assertEquals(2, versions().size)
        val image = javax.imageio.ImageIO.read(java.io.ByteArrayInputStream(composition.image))
        for (version in versions()) {
            val out = javax.imageio.ImageIO.read(store.image(version.file).toFile())
            assertEquals(plan.width to plan.height, out.width to out.height)
            // The image, as it was, inside its band; the model's blue in the new area.
            assertEquals(image.getRGB(plan.imageWidth / 2, plan.imageHeight / 2), out.getRGB(plan.x + plan.imageWidth / 2, plan.y + plan.imageHeight / 2))
            assertEquals(java.awt.Color.BLUE.rgb, out.getRGB(plan.width - 1, plan.height / 2))
        }
    }

    @Test
    fun aNewDiscussionGetsItsImagesAsTheyCome() {
        val root = session.start(Action.Generate("a lighthouse", Params()), count = 3)!!.node
        waitForCalls()
        val turn = session.project.value.node(root).turns.single()
        assertEquals(3, turn.images.size)
        assertTrue(turn.images.all { it.signature != null && Files.exists(store.image(it.signature!!)) })
        assertEquals(6, turn.images.first().thoughts.size)
        assertEquals(3, requests.get())
        // Each call is kept with what it was billed, and the image it gave.
        assertEquals(3, turn.calls.size)
        assertEquals(turn.images.map { it.id }.toSet(), turn.calls.flatMap { it.images }.toSet())
        assertTrue(turn.calls.all { it.model == ImageModels.nanoBanana3.id && it.imageOutput == 1120 && it.input == 13 })
        assertEquals(3, session.project.value.cost(root).calls)
    }

    @Test
    fun aSecondPromptOfARootSaysHowManyPromptsWentWithIt() {
        val root = session.start(Action.Generate("a lighthouse", Params()), count = 1)!!.node
        waitForCalls()
        session.start(Action.Generate("in winter", Params(), root), count = 1)
        waitForCalls()
        assertEquals(listOf(0, 1), session.project.value.node(root).turns.map { it.history })
    }

    @Test
    fun aFailedCallIsForgottenAndTheOthersKept() {
        answers = { n -> if (n == 1) 500 to """{"error":{"code":500,"message":"boom","status":"INTERNAL"}}""" else 200 to sse }
        val root = session.start(Action.Generate("a lighthouse", Params()), count = 3)!!.node
        waitForCalls()
        val turn = session.project.value.node(root).turns.single()
        assertEquals(2, turn.images.size)
        assertEquals(2, turn.count)
        assertIs<Notice.Other>(session.notices.value.single())
    }

    @Test
    fun whenEveryCallFailsTheCutIsUndone() {
        val root = session.start(Action.Generate("a lighthouse", Params()), count = 1)!!.node
        waitForCalls()
        val first = session.project.value.node(root).rootImages.single()
        val strip = session.start(Action.Variation(root, first.id, "a", Params()), 1)!!.node
        waitForCalls()
        session.start(Action.Variation(strip, session.project.value.node(strip).frames.last().shown!!.id, "b", Params()), 1)
        waitForCalls()
        assertEquals(listOf("a", "b"), session.project.value.node(strip).frames.map { it.prompt })
        answers = { 401 to """{"error":{"code":401,"message":"no","status":"UNAUTHENTICATED"}}""" }
        val a = session.project.value.node(strip).frames.first().shown!!
        session.start(Action.Variation(strip, a.id, "x", Params()), 2)
        waitForCalls()
        assertEquals(listOf("a", "b"), session.project.value.node(strip).frames.map { it.prompt })
        assertTrue(session.project.value.children(strip).isEmpty())
        assertIs<Notice.InvalidKey>(session.notices.value.single())
    }

    @Test
    fun aRetryAfterAPartialFailureAddsTheMissingVersion() {
        val root = session.start(Action.Generate("a lighthouse", Params()), count = 1)!!.node
        waitForCalls()
        val first = session.project.value.node(root).rootImages.single()
        answers = { n -> if (n == 2) -1 to "" else 200 to sse }
        val strip = session.start(Action.Variation(root, first.id, "a", Params()), 2)!!.node
        waitForCalls()
        assertEquals(1, session.project.value.node(strip).frames.single().versions.size)
        val notice = assertIs<Notice.Offline>(session.notices.value.single())
        notice.retry!!()
        waitForCalls()
        val project = session.project.value
        // The version that failed, in the same frame: no cut, no new strip.
        assertEquals(2, project.node(strip).frames.single().versions.size)
        assertEquals(2, project.node(strip).frames.single().count)
        assertEquals(listOf(strip), project.children(root).map { it.id })
    }

    @Test
    fun aRetryAfterATotalFailurePlacesTheActionAgain() {
        val root = session.start(Action.Generate("a lighthouse", Params()), count = 1)!!.node
        waitForCalls()
        val first = session.project.value.node(root).rootImages.single()
        answers = { n -> if (n == 1) -1 to "" else 200 to sse }
        session.start(Action.Variation(root, first.id, "a", Params()), 1)
        waitForCalls()
        assertTrue(session.project.value.children(root).isEmpty())
        assertIs<Notice.Offline>(session.notices.value.single()).retry!!()
        waitForCalls()
        val strip = session.project.value.children(root).single()
        assertEquals(1, strip.frames.single().versions.size)
    }

    @Test
    fun theProjectIsWrittenAndReadBack() {
        session.start(Action.Generate("a lighthouse", Params()), count = 1)
        waitForCalls()
        session.flush()
        val read = ProjectStore(folder).load()
        assertEquals(session.project.value, read)
    }

    @Test
    fun theLayersOfAnImageAreAFrameOfItsStripWithALayerForEachVersion() {
        val root = session.start(Action.Generate("a lighthouse", Params()), count = 1)!!.node
        waitForCalls()
        val image = session.project.value.node(root).rootImages.single()
        val target = session.start(Action.Layers(root, image.id, "", Params(transparent = true)), 1, title = "Couches")!!
        // Placed before the call returns, as a variation: the line shows where it will come.
        assertTrue(session.project.value.node(target.node).frames.single().versions.isEmpty())
        waitForCalls()
        val frame = session.project.value.node(target.node).frames.single()
        assertEquals(Operation.Layers, frame.operation)
        assertEquals("Couches", frame.title)
        assertTrue(frame.versions.isNotEmpty())
        assertEquals(frame.versions.size, frame.count)
    }

    @Test
    fun aToolThatFailsLeavesNoFrame() {
        val root = session.start(Action.Generate("a lighthouse", Params()), count = 1)!!.node
        waitForCalls()
        val image = session.project.value.node(root).rootImages.single()
        answers = { 400 to """{"error":{"code":400,"message":"Bad","status":"INVALID_ARGUMENT"}}""" }
        session.start(Action.Segmentation(root, image.id, "", Params()), 1, title = "Objets")
        waitForCalls()
        assertTrue(session.project.value.children(root).isEmpty())
    }

    @Test
    fun anUpscaleIsAFrameOfItsStrip() {
        val root = session.start(Action.Generate("a lighthouse", Params()), count = 1)!!.node
        waitForCalls()
        val image = session.project.value.node(root).rootImages.single()
        val target = session.start(Action.Upscale(root, image.id, Params(imageSize = "4K")), 1)!!
        waitForCalls()
        val frame = session.project.value.node(target.node).frames.single()
        assertEquals(Operation.Upscaling, frame.operation)
        assertEquals("Upscale 4K", frame.title)
        assertEquals(1, frame.versions.size)
    }

    @Test
    fun aFrameMadeAgainHasNewVersionsThatSayTheirParametersWhenTheyDiffer() {
        val root = session.start(Action.Generate("a lighthouse", Params()), count = 1)!!.node
        waitForCalls()
        val image = session.project.value.node(root).rootImages.single()
        val target = session.start(Action.Variation(root, image.id, "at night", Params()), 1)!!
        waitForCalls()
        // Twice more with the same parameters, once with others: versions of the same frame.
        assertTrue(session.addVersions(target.frame, Action.Variation(root, image.id, "at night", Params()), 2))
        waitForCalls()
        assertTrue(session.addVersions(target.frame, Action.Variation(root, image.id, "at night", Params(imageSize = "4K")), 1))
        waitForCalls()
        val strip = session.project.value.node(target.node)
        val frame = strip.frames.single()
        assertEquals(4, frame.versions.size)
        assertEquals(4, frame.count)
        assertEquals(listOf(null, null, null, "4K"), frame.versions.map { it.params?.imageSize })
        // A frame that is gone is not made again.
        assertFalse(session.addVersions(StepId.random(), Action.Variation(root, image.id, "at night", Params()), 1))
    }

    @Test
    fun eachThoughtIsAParagraph() {
        assertEquals("**A** one", joinThoughts("", "**A** one"))
        assertEquals("**A** one\n\n**B** two", joinThoughts("**A** one", "**B** two"))
        assertEquals("**A** one\n\n**B** two", joinThoughts("**A** one\n", "**B** two"))
        assertEquals("**A** one and more", joinThoughts("**A** one", " and more"))
    }

    @Test
    fun aProjectWrittenWhileCallsRanIsReadWithoutThem() {
        val root = session.start(Action.Generate("a lighthouse", Params()), count = 1)!!.node
        waitForCalls()
        val first = session.project.value.node(root).rootImages.single()
        val strip = session.start(Action.Variation(root, first.id, "a", Params()), 1)!!.node
        waitForCalls()
        // Two calls that never answer: one gives a version, the other nothing, and the window closes.
        val gate = java.util.concurrent.CountDownLatch(1)
        val answered = java.util.concurrent.atomic.AtomicBoolean()
        byRequest = { request ->
            // The first version of "b" comes; the other one, and the turn "another", wait.
            if ("\"b\"" in request && answered.compareAndSet(false, true)) 200 to sse
            else { gate.await(10, java.util.concurrent.TimeUnit.SECONDS); 200 to sse }
        }
        val a = session.project.value.node(strip).frames.single().shown!!
        session.start(Action.Variation(strip, a.id, "b", Params()), 2)
        session.start(Action.Generate("another", Params(), root), count = 1)
        runBlocking { withTimeout(10_000) { while (session.project.value.node(strip).frames.last().versions.isEmpty()) delay(20) } }
        session.flush()
        // As the next launch reads it: the frame keeps the version that came and waits for no other; the turn that got nothing is gone.
        val again = ProjectSession(store, Generator(GeminiClient({ "k" }, baseUrl = "http://127.0.0.1:1/v1beta"), store), scope)
        val project = again.project.value
        assertEquals(listOf(1), project.node(strip).frames.drop(1).map { it.versions.size })
        assertEquals(1, project.node(strip).frames.last().count)
        gate.countDown()
        assertEquals(1, project.node(root).turns.size)
    }
}
