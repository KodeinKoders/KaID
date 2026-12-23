package app.kaid.core.gemini

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.future.await
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.slf4j.LoggerFactory
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.Base64
import java.util.stream.Stream

/** A part of a message of the Gemini API: text, or an image (inline, base64 in JSON). */
public sealed interface Part {
    /** Whether the part is a summary of the model's reasoning (`thought: true`), not its answer. */
    public val thought: Boolean

    /** The `thoughtSignature` of the part, which the model gives with its answer and wants back with it in the context of a later call. */
    public val signature: String?

    public data class Text(val text: String, override val thought: Boolean = false, override val signature: String? = null) : Part

    /**
     * An image.
     *
     * @property referenceType What the image is for an edit: `BASE_IMAGE` (the image to edit) or `MASK` (where to edit it, white), sent as
     *   `imageMetadata.referenceType` (Nano Banana 3); null for another image (a reference, an image of the context).
     */
    public class Blob(
        public val mimeType: String,
        public val bytes: ByteArray,
        override val thought: Boolean = false,
        override val signature: String? = null,
        public val referenceType: String? = null,
    ) : Part {
        override fun toString(): String = "Blob($mimeType, ${bytes.size} bytes, thought=$thought)"
    }
}

/** A message: what the user sent (`user`) or what the model answered (`model`). */
public data class Content(val role: String, val parts: List<Part>) {
    public companion object {
        public fun user(vararg parts: Part): Content = Content("user", parts.toList())

        public fun model(vararg parts: Part): Content = Content("model", parts.toList())
    }
}

/**
 * A call that makes an image.
 *
 * @property contents The conversation: the context (the exchanges of the branch), then the user's message.
 * @property aspectRatio `imageConfig.aspectRatio`; null for the model's default (the input image's, for an edit).
 * @property imageSize `imageConfig.imageSize` (`1K`, `2K`, `4K`, `8K`).
 * @property thinkingLevel `thinkingConfig.thinkingLevel`, as KaID writes it (`minimal`, `medium`, `high`): sent in capitals, as the API wants them.
 * @property includeThoughts `thinkingConfig.includeThoughts`. The model only gives thoughts at the `high` level (seen with Nano Banana 3: none at
 *   `minimal` nor at `medium`).
 * @property transparent `imageConfig.background: TRANSPARENT` (Nano Banana 3): a PNG with an alpha channel.
 * @property task `imageConfig.task`: `UPSCALE` for an upscaling (Nano Banana 3), which takes no text and no aspect ratio, and answers with images
 *   only.
 */
public data class ImageRequest(
    val model: String,
    val contents: List<Content>,
    val aspectRatio: String? = null,
    val imageSize: String? = null,
    val thinkingLevel: String? = null,
    val includeThoughts: Boolean = false,
    val transparent: Boolean = false,
    val task: String? = null,
    val systemInstruction: String? = null,
)

/** What a call sends as it goes, when it streams: a thought as it comes, then the images. */
public sealed interface ImageEvent {
    public data class Thought(val text: String) : ImageEvent

    public class ThoughtImage(public val bytes: ByteArray, public val mimeType: String) : ImageEvent

    public data class Text(val text: String) : ImageEvent

    public class Image(public val bytes: ByteArray, public val mimeType: String) : ImageEvent
}

/**
 * An image that a call returned, with its `thoughtSignature`.
 *
 * @property caption What the model wrote right before it (since the image before), when it wrote something: the name of an object or a layer that
 *   it was asked to say.
 */
public class GeneratedImage(
    public val bytes: ByteArray,
    public val mimeType: String,
    public val signature: String?,
    public val caption: String? = null,
)

/**
 * The tokens that a call was billed, from the `usageMetadata` of its answer, by the prices they have: what was sent (the prompt, its images),
 * what the model wrote or thought, and the images it drew.
 */
public data class TokenUsage(val input: Int, val textOutput: Int, val imageOutput: Int)

/**
 * What a call returned.
 *
 * @property images The images of the answer (not the thoughts'): one, usually; several when asked (the layers of an image).
 * @property thoughts The summaries of the model's reasoning, in order, each with the interim image drawn with it, if any.
 * @property text What the model wrote in its answer.
 * @property usage The tokens it was billed, null when the answer did not say.
 */
public class ImageResult(
    public val images: List<GeneratedImage>,
    public val thoughts: List<Pair<String, GeneratedImage?>>,
    public val text: String?,
    public val finishReason: String?,
    public val usage: TokenUsage? = null,
)

/** A model that the key can call, as `models.list` describes it. */
public data class ModelInfo(val id: String, val displayName: String, val methods: List<String>)

/** Why a call failed, which KaID tells the user, each with what can be done. */
public sealed class GeminiException(message: String, cause: Throwable? = null) : Exception(message, cause) {
    /** There is no key, or Google refused it (revoked, of a disabled project, mistyped). */
    public class InvalidKey(message: String) : GeminiException(message)

    /** Too many calls in a short time (`429`, `RESOURCE_EXHAUSTED`): [retryAfter] says when to call again, when Google says it. */
    public class RateLimited(message: String, public val retryAfter: Duration?) : GeminiException(message)

    /** The project's prepaid credit is spent (`402`, also `RESOURCE_EXHAUSTED`): calling again will not help. */
    public class CreditExhausted(message: String) : GeminiException(message)

    /** The model answered without an image (a safety filter, or text alone): [reason] is the `finishReason` or the `blockReason`. */
    public class NoImage(public val reason: String?, public val text: String?, public val usage: TokenUsage? = null) : GeminiException("No image: $reason")

    /** The API cannot be reached. */
    public class Offline(cause: Throwable) : GeminiException("The Gemini API cannot be reached", cause)

    /** Any other error of the API: its HTTP status and its message. */
    public class Api(public val status: Int, message: String) : GeminiException(message)
}

/**
 * The Gemini API's REST client, for the Nano Banana models: `generateContent` (streamed, with `streamGenerateContent`, so that the thoughts come
 * as the model has them) and `models.list`.
 *
 * @param key The API key, read for each call (it changes in the settings).
 */
public class GeminiClient(
    private val key: () -> String?,
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val http: HttpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).build(),
) {
    /** The models that [apiKey] can call, which make images (their id has `image` or `banana`), to check a key and say how many it reaches. */
    public suspend fun listModels(apiKey: String? = null): List<ModelInfo> {
        val k = apiKey ?: key() ?: throw GeminiException.InvalidKey("No API key")
        val models = ArrayList<ModelInfo>()
        var pageToken: String? = null
        do {
            val query = "pageSize=1000" + (pageToken?.let { "&pageToken=$it" } ?: "")
            val request = HttpRequest.newBuilder(URI.create("$baseUrl/models?$query"))
                .header("x-goog-api-key", k)
                .timeout(Duration.ofSeconds(30))
                .GET()
                .build()
            val response = send(request, HttpResponse.BodyHandlers.ofString())
            val body = parse(response.body())
            if (response.statusCode() != 200) throw error(response.statusCode(), body, response.headers().firstValue("retry-after").orElse(null))
            body["models"]?.jsonArray?.forEach { element ->
                val model = element.jsonObject
                val id = model["name"]?.jsonPrimitive?.contentOrNull?.removePrefix("models/") ?: return@forEach
                models += ModelInfo(
                    id = id,
                    displayName = model["displayName"]?.jsonPrimitive?.contentOrNull ?: id,
                    methods = model["supportedGenerationMethods"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty(),
                )
            }
            pageToken = body["nextPageToken"]?.jsonPrimitive?.contentOrNull
        } while (pageToken != null)
        return models.filter { "image" in it.id || "banana" in it.id }
    }

    /**
     * Makes an image: streams the answer (`streamGenerateContent`, server-sent events), gives each thought, interim image and image to [onEvent]
     * as it comes, and returns them all. Throws a [GeminiException].
     */
    public suspend fun generate(request: ImageRequest, onEvent: (ImageEvent) -> Unit = {}): ImageResult {
        val k = key() ?: throw GeminiException.InvalidKey("No API key")
        val body = requestBody(request)
        val http = HttpRequest.newBuilder(URI.create("$baseUrl/models/${request.model}:streamGenerateContent?alt=sse"))
            .header("x-goog-api-key", k)
            .header("Content-Type", "application/json")
            .timeout(Duration.ofMinutes(10))
            .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
            .build()
        val response = send(http, HttpResponse.BodyHandlers.ofLines())
        if (response.statusCode() != 200) {
            val text = response.body().use { lines -> lines.toList().joinToString("\n") }
            throw error(response.statusCode(), parse(text), response.headers().firstValue("retry-after").orElse(null))
        }
        val lines = response.body()
        // The stream blocks between two events, for as long as the model thinks: closing it is what stops a call that is cancelled.
        val closing = currentCoroutineContext()[Job]?.invokeOnCompletion { if (it != null) lines.close() }
        try {
            return withContext(Dispatchers.IO) { readStream(lines, onEvent) }
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            if (e is GeminiException) throw e
            throw offlineOr(e as? IOException ?: IOException(e))
        } finally {
            closing?.dispose()
        }
    }

    private suspend fun readStream(lines: Stream<String>, onEvent: (ImageEvent) -> Unit): ImageResult {
        val images = ArrayList<GeneratedImage>()
        val thoughts = ArrayList<Pair<String, GeneratedImage?>>()
        val thoughtText = StringBuilder()
        val text = StringBuilder()
        var finishReason: String? = null
        var blockReason: String? = null
        var usage: TokenUsage? = null
        var pendingSignature: String? = null
        val caption = StringBuilder()
        val context = currentCoroutineContext()
        lines.use { stream ->
            val data = StringBuilder()
            val iterator = stream.iterator()
            fun flush() {
                if (data.isEmpty()) return
                val chunk = parse(data.toString())
                data.setLength(0)
                chunk["error"]?.let { throw error(500, chunk, null) }
                chunk["promptFeedback"]?.jsonObject?.get("blockReason")?.jsonPrimitive?.contentOrNull?.let { blockReason = it }
                // Each chunk says the usage so far: the last one is the call's.
                chunk["usageMetadata"]?.jsonObject?.let { usage = usageOf(it) }
                val candidate = chunk["candidates"]?.jsonArray?.firstOrNull()?.jsonObject ?: return
                candidate["finishReason"]?.jsonPrimitive?.contentOrNull?.let { finishReason = it }
                candidate["content"]?.jsonObject?.get("parts")?.jsonArray?.forEach { element ->
                    when (val part = toPart(element.jsonObject)) {
                        is Part.Text -> if (part.thought) {
                            // A thought comes in pieces: a new one starts with its title, in bold.
                            if (part.text.trimStart().startsWith("**") && thoughtText.isNotBlank()) {
                                thoughts += thoughtText.toString().trim() to null
                                thoughtText.setLength(0)
                            }
                            thoughtText.append(part.text)
                            onEvent(ImageEvent.Thought(part.text))
                        } else {
                            text.append(part.text)
                            caption.append(part.text)
                            if (part.signature != null) pendingSignature = part.signature
                            onEvent(ImageEvent.Text(part.text))
                        }
                        is Part.Blob -> if (part.thought) {
                            val image = GeneratedImage(part.bytes, part.mimeType, part.signature)
                            thoughts += thoughtText.toString().trim() to image
                            thoughtText.setLength(0)
                            onEvent(ImageEvent.ThoughtImage(part.bytes, part.mimeType))
                        } else {
                            images += GeneratedImage(part.bytes, part.mimeType, part.signature ?: pendingSignature, caption.toString().trim().ifEmpty { null })
                            pendingSignature = null
                            caption.setLength(0)
                            onEvent(ImageEvent.Image(part.bytes, part.mimeType))
                        }
                    }
                }
            }
            while (iterator.hasNext()) {
                context.ensureActive()
                val line = iterator.next()
                when {
                    line.startsWith("data:") -> data.append(line.removePrefix("data:").trimStart())
                    line.isBlank() -> flush()
                }
            }
            flush()
        }
        if (thoughtText.isNotBlank()) thoughts += thoughtText.toString().trim() to null
        if (images.isEmpty()) throw GeminiException.NoImage(blockReason ?: finishReason, text.toString().ifBlank { null }, usage)
        return ImageResult(images, thoughts, text.toString().ifBlank { null }, finishReason, usage)
    }

    private suspend fun <T> send(request: HttpRequest, handler: HttpResponse.BodyHandler<T>): HttpResponse<T> = try {
        http.sendAsync(request, handler).await()
    } catch (e: IOException) {
        throw offlineOr(e)
    } catch (e: java.util.concurrent.CompletionException) {
        val cause = e.cause
        if (cause is IOException) throw offlineOr(cause) else throw e
    }

    /** An error of the network, which KaID says as "offline": the API could not be reached, or the connection broke. */
    private fun offlineOr(e: IOException): Exception = GeminiException.Offline(e)

    public companion object {
        public const val DEFAULT_BASE_URL: String = "https://generativelanguage.googleapis.com/v1beta"

        private val logger = LoggerFactory.getLogger(GeminiClient::class.java)

        internal val JSON = Json { ignoreUnknownKeys = true }

        internal fun parse(text: String): JsonObject = try {
            JSON.parseToJsonElement(text).jsonObject
        } catch (e: Exception) {
            JsonObject(mapOf("raw" to JsonPrimitive(text.take(2000))))
        }

        /** The body of a `generateContent` call for [request]. */
        public fun requestBody(request: ImageRequest): JsonObject = buildJsonObject {
            request.systemInstruction?.let { instruction ->
                putJsonObject("systemInstruction") {
                    putJsonArray("parts") { add(buildJsonObject { put("text", instruction) }) }
                }
            }
            putJsonArray("contents") {
                request.contents.forEach { content ->
                    add(
                        buildJsonObject {
                            put("role", content.role)
                            put("parts", buildJsonArray { content.parts.forEach { add(partJson(it)) } })
                        },
                    )
                }
            }
            putJsonObject("generationConfig") {
                putJsonArray("responseModalities") {
                    // An upscaling answers with images only, and refuses anything else.
                    if (request.task == null) add(JsonPrimitive("TEXT"))
                    add(JsonPrimitive("IMAGE"))
                }
                putJsonObject("imageConfig") {
                    if (request.task == null) request.aspectRatio?.let { put("aspectRatio", it) }
                    request.imageSize?.let { put("imageSize", it) }
                    if (request.transparent) put("background", "TRANSPARENT")
                    request.task?.let { put("task", it) }
                }
                // Lossless images, which the project keeps as they came: Nano Banana 3 answers with a JPEG for an opaque image otherwise.
                putJsonObject("responseFormat") {
                    putJsonObject("image") { put("mimeType", "IMAGE_PNG") }
                }
                if (request.task == null && (request.thinkingLevel != null || request.includeThoughts)) {
                    putJsonObject("thinkingConfig") {
                        request.thinkingLevel?.let { put("thinkingLevel", it.uppercase()) }
                        if (request.includeThoughts) put("includeThoughts", true)
                    }
                }
            }
        }

        private fun partJson(part: Part): JsonObject = buildJsonObject {
            when (part) {
                is Part.Text -> put("text", part.text)
                is Part.Blob -> {
                    putJsonObject("inlineData") {
                        put("mimeType", part.mimeType)
                        put("data", Base64.getEncoder().encodeToString(part.bytes))
                    }
                    part.referenceType?.let { type -> putJsonObject("imageMetadata") { put("referenceType", type) } }
                }
            }
            if (part.thought) put("thought", true)
            part.signature?.let { put("thoughtSignature", it) }
        }

        /**
         * The tokens of a `usageMetadata`: the prompt's are the input; the answer's are images ([TokenUsage.imageOutput], `candidatesTokensDetails`
         * of modality `IMAGE`) or text, and the thoughts are billed as text. An answer that does not split its tokens by modality is counted as
         * images, the dearer: an image model's answer is mostly its image.
         */
        internal fun usageOf(json: JsonObject): TokenUsage {
            fun int(key: String) = json[key]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
            val candidates = int("candidatesTokenCount")
            val details = json["candidatesTokensDetails"]?.jsonArray
            val images = details?.sumOf { detail ->
                val d = detail.jsonObject
                if (d["modality"]?.jsonPrimitive?.contentOrNull == "IMAGE") d["tokenCount"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0 else 0
            } ?: candidates
            return TokenUsage(input = int("promptTokenCount"), textOutput = candidates - images + int("thoughtsTokenCount"), imageOutput = images)
        }

        internal fun toPart(json: JsonObject): Part {
            val thought = json["thought"]?.jsonPrimitive?.booleanOrNull == true
            val signature = json["thoughtSignature"]?.jsonPrimitive?.contentOrNull
            val inline = (json["inlineData"] ?: json["inline_data"])?.jsonObject
            if (inline != null) {
                val mime = (inline["mimeType"] ?: inline["mime_type"])?.jsonPrimitive?.contentOrNull ?: "image/png"
                val data = inline["data"]?.jsonPrimitive?.contentOrNull.orEmpty()
                return Part.Blob(mime, Base64.getDecoder().decode(data), thought, signature)
            }
            return Part.Text(json["text"]?.jsonPrimitive?.contentOrNull.orEmpty(), thought, signature)
        }

        /** The [GeminiException] of an error answer: its status, and its body's `error` (`status`, `message`, `details`). */
        internal fun error(status: Int, body: JsonObject, retryAfterHeader: String?): GeminiException {
            val error = body["error"]?.jsonObject
            val message = error?.get("message")?.jsonPrimitive?.contentOrNull ?: body["raw"]?.jsonPrimitive?.contentOrNull ?: "HTTP $status"
            val code = error?.get("status")?.jsonPrimitive?.contentOrNull
            val details = error?.get("details") as? JsonArray
            val reasons = details?.mapNotNull { (it as? JsonObject)?.get("reason")?.jsonPrimitive?.contentOrNull }.orEmpty()
            logger.warn("Gemini API error {} {}: {}", status, code, message)
            return when {
                "API_KEY_INVALID" in reasons || status == 401 || (status == 403 && code == "PERMISSION_DENIED") ||
                    (status == 400 && "API key" in message) -> GeminiException.InvalidKey(message)
                // Both say RESOURCE_EXHAUSTED: only the status tells a spent credit (402) from too many calls (429).
                status == 402 -> GeminiException.CreditExhausted(message)
                status == 429 -> GeminiException.RateLimited(message, retryDelay(details) ?: retryAfterHeader?.toLongOrNull()?.let(Duration::ofSeconds))
                else -> GeminiException.Api(status, message)
            }
        }

        /** The `retryDelay` of a `google.rpc.RetryInfo` of [details] (`"30s"`, `"1.5s"`). */
        private fun retryDelay(details: JsonArray?): Duration? {
            val delay = details?.firstNotNullOfOrNull { element ->
                (element as? JsonObject)?.get("retryDelay")?.jsonPrimitive?.contentOrNull
            } ?: return null
            val seconds = delay.removeSuffix("s").toDoubleOrNull() ?: return null
            return Duration.ofMillis((seconds * 1000).toLong())
        }
    }
}
