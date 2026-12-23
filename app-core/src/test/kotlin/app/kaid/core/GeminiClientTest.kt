package app.kaid.core

import app.kaid.core.gemini.Content
import app.kaid.core.gemini.GeminiClient
import app.kaid.core.gemini.GeminiException
import app.kaid.core.gemini.ImageEvent
import app.kaid.core.gemini.ImageRequest
import app.kaid.core.gemini.Part
import app.kaid.core.gemini.TokenUsage
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GeminiClientTest {
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
    private val lastBody = AtomicReference<String>()
    private val lastKey = AtomicReference<String>()

    private fun answer(status: Int, body: String, headers: Map<String, String> = emptyMap()) {
        server.createContext("/") { exchange ->
            lastBody.set(exchange.requestBody.readAllBytes().decodeToString())
            lastKey.set(exchange.requestHeaders.getFirst("x-goog-api-key"))
            headers.forEach { (k, v) -> exchange.responseHeaders.add(k, v) }
            val bytes = body.toByteArray()
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        if (!started) server.start()
        started = true
    }

    private var started = false

    private fun client(key: String? = "test-key") = GeminiClient({ key }, baseUrl = "http://127.0.0.1:${server.address.port}/v1beta")

    @AfterTest
    fun stop() = server.stop(0)

    private fun fixture(name: String) = javaClass.getResource("/gemini/$name")!!.readText()

    @Test
    fun readsTheThoughtsAsTheyComeThenTheImageWithItsSignature() = runBlocking {
        answer(200, fixture("stream-thoughts.sse"))
        val thoughts = ArrayList<String>()
        val result = client().generate(ImageRequest("gemini-nano-banana-3", listOf(Content.user(Part.Text("a lighthouse"))), includeThoughts = true)) {
            if (it is ImageEvent.Thought) thoughts += it.text
        }
        assertEquals(6, thoughts.size)
        assertEquals(6, result.thoughts.size)
        assertTrue(result.thoughts.first().first.startsWith("**Synthesizing minimalist coastal scene**"))
        assertEquals(1, result.images.size)
        assertEquals("image/png", result.images.single().mimeType)
        assertEquals("c2lnbmF0dXJl", result.images.single().signature)
        assertEquals(2 to 2, Generator.imageSize(result.images.single().bytes))
        assertEquals("test-key", lastKey.get())
        // The last chunk's usage: the prompt, the image, and the thoughts billed as text.
        assertEquals(TokenUsage(input = 13, textOutput = 1647, imageOutput = 1120), result.usage)
    }

    @Test
    fun anAnswerWithoutAnImageSaysWhy() = runBlocking {
        answer(200, "data: {\"candidates\":[{\"content\":{\"parts\":[{\"text\":\"I can't draw that.\"}]},\"finishReason\":\"IMAGE_SAFETY\"}]}\r\n\r\n")
        val e = assertFailsWith<GeminiException.NoImage> { client().generate(ImageRequest("m", emptyList())) }
        assertEquals("IMAGE_SAFETY", e.reason)
        assertEquals("I can't draw that.", e.text)
        assertNull(e.usage)
    }

    @Test
    fun aRefusedKeyIsAnInvalidKey() = runBlocking {
        answer(
            400,
            """{"error":{"code":400,"message":"API key not valid. Please pass a valid API key.","status":"INVALID_ARGUMENT",
               "details":[{"@type":"type.googleapis.com/google.rpc.ErrorInfo","reason":"API_KEY_INVALID","domain":"googleapis.com"}]}}""",
        )
        assertFailsWith<GeminiException.InvalidKey> { client().listModels() }
        Unit
    }

    @Test
    fun tooManyCallsSaysWhenToRetryButASpentCreditDoesNot() = runBlocking {
        answer(
            429,
            """{"error":{"code":429,"message":"Quota exceeded","status":"RESOURCE_EXHAUSTED",
               "details":[{"@type":"type.googleapis.com/google.rpc.RetryInfo","retryDelay":"31s"}]}}""",
        )
        val e = assertFailsWith<GeminiException.RateLimited> { client().generate(ImageRequest("m", emptyList())) }
        assertEquals(31, e.retryAfter?.seconds)
        server.removeContext("/")
        answer(402, """{"error":{"code":402,"message":"Prepay credit exhausted","status":"RESOURCE_EXHAUSTED"}}""")
        assertFailsWith<GeminiException.CreditExhausted> { client().generate(ImageRequest("m", emptyList())) }
        Unit
    }

    @Test
    fun noKeyIsAnInvalidKeyWithoutACall() = runBlocking {
        answer(200, "")
        assertFailsWith<GeminiException.InvalidKey> { client(key = null).generate(ImageRequest("m", emptyList())) }
        assertNull(lastBody.get())
    }

    @Test
    fun anUnreachableApiIsOffline() = runBlocking {
        val closed = GeminiClient({ "k" }, baseUrl = "http://127.0.0.1:1/v1beta")
        assertFailsWith<GeminiException.Offline> { closed.listModels() }
        Unit
    }

    @Test
    fun listsTheImageModels() = runBlocking {
        answer(
            200,
            """{"models":[{"name":"models/gemini-nano-banana-3","displayName":"Nano Banana 3","supportedGenerationMethods":["generateContent"]},
               {"name":"models/gemini-2.5-pro","displayName":"Gemini 2.5 Pro"}]}""",
        )
        assertEquals(listOf("gemini-nano-banana-3"), client().listModels().map { it.id })
    }

    @Test
    fun theRequestSaysWhatTheApiWants() {
        val body = GeminiClient.requestBody(
            ImageRequest(
                model = "gemini-nano-banana-3",
                contents = listOf(
                    Content.user(Part.Blob("image/png", byteArrayOf(1), referenceType = "BASE_IMAGE"), Part.Text("edit")),
                    Content.model(Part.Blob("image/png", byteArrayOf(2), signature = "sig")),
                ),
                aspectRatio = "16:9",
                imageSize = "2K",
                thinkingLevel = "high",
                includeThoughts = true,
                transparent = true,
            ),
        )
        val config = body["generationConfig"]!!.jsonObject
        assertEquals("HIGH", config["thinkingConfig"]!!.jsonObject["thinkingLevel"]!!.jsonPrimitive.content)
        assertEquals("TRANSPARENT", config["imageConfig"]!!.jsonObject["background"]!!.jsonPrimitive.content)
        assertEquals("16:9", config["imageConfig"]!!.jsonObject["aspectRatio"]!!.jsonPrimitive.content)
        assertEquals("IMAGE_PNG", config["responseFormat"]!!.jsonObject["image"]!!.jsonObject["mimeType"]!!.jsonPrimitive.content)
        val parts = body["contents"]!!.jsonArray[0].jsonObject["parts"]!!.jsonArray
        assertEquals("BASE_IMAGE", parts[0].jsonObject["imageMetadata"]!!.jsonObject["referenceType"]!!.jsonPrimitive.content)
        assertEquals("sig", body["contents"]!!.jsonArray[1].jsonObject["parts"]!!.jsonArray[0].jsonObject["thoughtSignature"]!!.jsonPrimitive.content)
    }

    @Test
    fun anUpscalingHasNoTextNoRatioAndNoThinking() {
        val body = GeminiClient.requestBody(
            ImageRequest("gemini-nano-banana-3", listOf(Content.user(Part.Blob("image/png", byteArrayOf(1)))), aspectRatio = "16:9", imageSize = "4K", thinkingLevel = "high", task = "UPSCALE"),
        )
        val config = body["generationConfig"]!!.jsonObject
        assertEquals(listOf("IMAGE"), config["responseModalities"]!!.jsonArray.map { it.jsonPrimitive.content })
        val image = config["imageConfig"]!!.jsonObject
        assertEquals("UPSCALE", image["task"]!!.jsonPrimitive.content)
        assertFalse("aspectRatio" in image)
        assertFalse("thinkingConfig" in config)
        assertTrue(Json.encodeToString(JsonObject.serializer(), body).contains("\"imageSize\":\"4K\""))
    }
}
