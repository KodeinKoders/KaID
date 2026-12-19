package app.kaid.core

import app.kaid.core.gemini.GeminiClient
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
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
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalPathApi::class)
class ProjectSessionTest {
    private val folder = Files.createTempDirectory("kaid-session")
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val requests = AtomicInteger()

    /** The answers of the server, in turn: an SSE body, or an error status. */
    private var answers: (Int) -> Pair<Int, String> = { 200 to sse }

    private val sse = javaClass.getResource("/gemini/stream-thoughts.sse")!!.readText()

    init {
        server.createContext("/") { exchange ->
            exchange.requestBody.readAllBytes()
            val (status, body) = answers(requests.getAndIncrement())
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
        scope.cancel()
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
    fun aNewDiscussionGetsItsImagesAsTheyCome() {
        val root = session.start(Action.Generate("a lighthouse", Params()), count = 3)!!.node
        waitForCalls()
        val turn = session.project.value.node(root).turns.single()
        assertEquals(3, turn.images.size)
        assertTrue(turn.images.all { it.signature != null && Files.exists(store.image(it.signature!!)) })
        assertEquals(6, turn.images.first().thoughts.size)
        assertEquals(3, requests.get())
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
    fun theProjectIsWrittenAndReadBack() {
        session.start(Action.Generate("a lighthouse", Params()), count = 1)
        waitForCalls()
        session.flush()
        val read = ProjectStore(folder).load()
        assertEquals(session.project.value, read)
        assertNull(session.results.value)
    }
}
