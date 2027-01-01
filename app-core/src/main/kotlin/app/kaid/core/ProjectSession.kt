package app.kaid.core

import app.kaid.core.gemini.GeminiException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import java.time.Duration
import java.util.concurrent.atomic.AtomicLong

/**
 * A call that runs: where its image will go ([step]: a turn, a frame, or a tool's result), and what the model thought so far, which the generation
 * panel shows live.
 *
 * @property node The node that holds [step] when the call started (a cut may move it: [Project.nodeOf] says where it is now).
 * @property index Which of the parallel calls of [step] it is, from 0.
 * @property waitingUntil When the call will be made again, after the API said that there were too many: null while it runs.
 */
public data class RunningCall(
    val id: Long,
    val step: StepId?,
    val node: NodeId?,
    val index: Int,
    val model: String,
    val operation: Operation,
    val startedAt: Long,
    val thoughts: String = "",
    val waitingUntil: Long? = null,
)

/** Why calls failed, which the window says, with what can be done. */
public sealed interface Notice {
    public val id: Long

    /** The key is missing or refused: the settings are where to give one. */
    public data class InvalidKey(override val id: Long) : Notice

    /** Too many calls: KaID made them again, and they still failed. */
    public data class RateLimited(override val id: Long, val retryAfterSeconds: Long, val retry: (() -> Unit)? = null) : Notice

    /** The model answered without an image (a filter): the prompt is what to change. */
    public data class NoImage(override val id: Long, val reason: String?, val prompt: String) : Notice

    /** The API cannot be reached. */
    public data class Offline(override val id: Long, val retry: (() -> Unit)? = null) : Notice

    /** The project's credit is spent. */
    public data class CreditExhausted(override val id: Long) : Notice

    /** Another error of the API, with its message. */
    public data class Other(override val id: Long, val message: String) : Notice
}

/**
 * A project open in a window: its tree, which every change goes through ([update]) and which is written to `project.json` shortly after it changes,
 * and the calls that run for it.
 *
 * @param scope Where the calls and the writes run: cancelled when the window closes, after [flush].
 */
public class ProjectSession(
    public val store: ProjectStore,
    private val generator: Generator,
    private val scope: CoroutineScope,
    private val saveDelayMillis: Long = 300,
) {
    private val _project = MutableStateFlow(store.load())
    public val project: StateFlow<Project> = _project.asStateFlow()

    private val _calls = MutableStateFlow<List<RunningCall>>(emptyList())

    /** The calls that run, in the order they started. */
    public val calls: StateFlow<List<RunningCall>> = _calls.asStateFlow()

    private val _notices = MutableStateFlow<List<Notice>>(emptyList())

    /** What went wrong, until the user dismisses it. */
    public val notices: StateFlow<List<Notice>> = _notices.asStateFlow()

    /**
     * The files that the windows hold and the project does not name yet: the references of a prompt being written. They are not collected, however
     * long the prompt takes.
     */
    @Volatile
    public var held: () -> Set<String> = { emptySet() }

    private val jobs = HashMap<Long, Job>()
    private val ids = AtomicLong()
    private val writer: Job

    init {
        @OptIn(FlowPreview::class)
        writer = scope.launch(Dispatchers.IO) {
            project.drop(1).debounce(saveDelayMillis).collect { save(it) }
        }
    }

    /** Changes the project by [change], atomically (calls change it from other threads). */
    public fun update(change: (Project) -> Project) {
        _project.update(change)
    }

    private fun save(project: Project) {
        try {
            store.save(project)
            store.collect(project, keep = held())
        } catch (e: Exception) {
            logger.error("Cannot save the project {}", store.folder, e)
        }
    }

    /** Writes the project now: the window closes, or the application quits. */
    public fun flush() {
        writer.cancel()
        save(project.value)
    }

    /**
     * Starts [action] with [count] calls in parallel (the images of a turn, the versions of an image): its turn or frame is placed in the tree at
     * once, empty, and each image goes into it as its call returns it. The layers and the objects of an image are one call, whose images are all
     * versions of its frame. Returns where the new turn or frame is, which the window shows; null when the request cannot be made.
     *
     * @param mask The file of the mask, which the frame keeps (a mask edit).
     * @param title The frame's title when the prompt gives none (the layers, the objects), in the window's language.
     */
    public fun start(action: Action, count: Int, mask: String? = null, title: String? = null): Placement.Target? {
        val now = System.currentTimeMillis()
        val before = project.value
        // The image may have gone since the action was asked (deleted, or moved by a cut before a retry).
        action.start?.let { (node, source) -> if (before.position(node, source) == null) return null }
        val request = try {
            generator.request(before, action)
        } catch (e: Exception) {
            logger.error("Cannot build the request of {}", action.operation, e)
            notify(Notice.Other(ids.incrementAndGet(), e.message ?: e.toString()))
            return null
        }
        var target: NodeId? = null
        val step = StepId.random()
        when (action) {
            is Action.Generate -> {
                val history = action.root?.let { before[it] }?.let { historyOf(it, action.prompt.takeIf { action.again }).size } ?: 0
                val turn = Turn(step, action.prompt, action.params, count, createdAt = now, history = history)
                update { project ->
                    val root = action.root
                    if (root != null && project[root] != null) {
                        target = root
                        project.addTurn(root, turn)
                    } else {
                        val (added, id) = project.addDiscussion(turn, now)
                        target = id
                        added
                    }
                }
            }
            else -> {
                val (node, source) = action.start!!
                val frame = Frame(
                    id = step,
                    operation = action.operation,
                    title = when {
                        action is Action.Upscale -> "Upscale ${action.params.imageSize}"
                        else -> titleOf(action.prompt).ifEmpty { title ?: action.params.imageSize }
                    },
                    prompt = action.prompt,
                    params = action.params,
                    mask = mask,
                    outpaint = (action as? Action.Outpaint)?.plan,
                    count = count,
                    createdAt = now,
                )
                update { project ->
                    val (placed, placement) = project.place(node, source, listOf(frame), now)
                    target = placement.targets.single().node
                    placed
                }
            }
        }
        // A call that failed for want of a network, or of patience from the API, can be made again, once: into its turn or frame while it is
        // still there (the other calls gave images), as a new action when it was undone (they all failed).
        lateinit var retry: () -> Unit
        retry = {
            val holder = project.value.nodeOf(step)
            if (holder == null) {
                start(action, 1, mask = mask)
            } else {
                update { it.expectCall(step) }
                val expected = project.value.nodeOf(step)?.let { n -> n.turns.firstOrNull { it.id == step }?.count ?: n.frames.firstOrNull { it.id == step }?.count } ?: 1
                launchCall(step, holder.id, expected - 1, action, request, retry)
            }
        }
        repeat(count) { index -> launchCall(step, target, index, action, request, retry) }
        return target?.let { Placement.Target(it, step) }
    }

    /**
     * Makes the frame [step] again: [count] more calls of [action] (what made it, with the parameters as they are now), each image a new version.
     * The history is the one it had, its source's. Returns false when the request cannot be made.
     */
    public fun addVersions(step: StepId, action: Action, count: Int): Boolean {
        val before = project.value
        val frame = before.nodeOf(step)?.frames?.firstOrNull { it.id == step } ?: return false
        action.start?.let { (node, source) -> if (before.position(node, source) == null) return false }
        val request = try {
            generator.request(before, action)
        } catch (e: Exception) {
            logger.error("Cannot build the request of {}", action.operation, e)
            notify(Notice.Other(ids.incrementAndGet(), e.message ?: e.toString()))
            return false
        }
        // What the new versions were made with, when the frame does not say it.
        val params = action.params.takeIf { it != frame.params }
        val first = maxOf(frame.count, frame.versions.size)
        update { project -> (1..count).fold(project) { p, _ -> p.expectCall(step) } }
        lateinit var retry: () -> Unit
        retry = {
            val holder = project.value.nodeOf(step)
            if (holder != null) {
                update { it.expectCall(step) }
                val expected = holder.frames.firstOrNull { it.id == step }?.count ?: 1
                launchCall(step, holder.id, expected, action, request, retry, params)
            }
        }
        val node = project.value.nodeOf(step)?.id
        repeat(count) { index -> launchCall(step, node, first + index, action, request, retry, params) }
        return true
    }

    private fun launchCall(
        step: StepId,
        node: NodeId?,
        index: Int,
        action: Action,
        request: app.kaid.core.gemini.ImageRequest,
        retry: () -> Unit,
        params: Params? = null,
    ) {
        val id = ids.incrementAndGet()
        val call = RunningCall(id, step, node, index, request.model, action.operation, System.currentTimeMillis())
        _calls.update { it + call }
        val job = scope.launch {
            var failure: Throwable? = null
            try {
                val result = withRetries(id) { generator.generate(request, action) { thought -> appendThought(id, thought) } }
                val images = result.images.map { it.copy(params = params) }
                update { project ->
                    val added = when (action.operation) {
                        // The layers of an image, or its objects: each image of the call is a version of the frame.
                        Operation.Layers, Operation.Segmentation -> project.addResults(step, images)
                        // A variation or a turn takes one image: a model that answers with several gave versions of one.
                        else -> project.addResult(step, images.first())
                    }
                    // What it was billed, with the image it kept: the others of a model that gave several are not in the step.
                    val kept = if (action.operation == Operation.Layers || action.operation == Operation.Segmentation) images else images.take(1)
                    result.usage?.let { added.addCall(step, it.copy(images = kept.map { image -> image.id })) } ?: added
                }
            } catch (e: CancellationException) {
                failure = e
            } catch (e: Throwable) {
                failure = e
                notify(noticeOf(e, action.prompt, retry))
            } finally {
                synchronized(jobs) { jobs.remove(id) }
                _calls.update { calls -> calls.filter { it.id != id } }
                if (failure != null) {
                    // A call that gave no image was billed all the same, for what it was sent and what the model thought.
                    val billed = (failure as? GeminiException.NoImage)?.usage?.of(request.model, emptyList())
                    update { project ->
                        val forgotten = project.forgetCall(step).let { p -> billed?.let { p.addCall(step, it) } ?: p }
                        val pending = _calls.value.any { it.step == step }
                        val holder = forgotten.nodeOf(step)
                        val empty = holder?.turns?.firstOrNull { it.id == step }?.images?.isEmpty()
                            ?: holder?.frames?.firstOrNull { it.id == step }?.versions?.isEmpty() ?: false
                        if (!pending && empty) forgotten.abandon(step) else forgotten
                    }
                }
            }
        }
        synchronized(jobs) { jobs[id] = job }
    }

    /**
     * Makes [action] once and returns its images, without the tree: the mask editor's object tool, which turns the cutout
     * into a selection. Throws a [GeminiException].
     */
    public suspend fun runOnce(action: Action): List<Image> = generator.call(generator.request(project.value, action), action)

    /** Stops the call [id]: it is as if it had failed, without a notice. */
    public fun cancel(id: Long) {
        synchronized(jobs) { jobs[id] }?.cancel()
    }

    /** Stops every call of the turn or frame [step]. */
    public fun cancelStep(step: StepId) {
        _calls.value.filter { it.step == step }.forEach { cancel(it.id) }
    }

    public fun dismiss(notice: Notice) {
        _notices.update { notices -> notices.filter { it.id != notice.id } }
    }

    private fun notify(notice: Notice) {
        // One notice of a kind at a time: four versions that fail for the same reason say it once.
        _notices.update { notices -> notices.filter { it::class != notice::class } + notice }
    }

    /** Adds [thought] to what the call [id] shows: a thought that starts with its bold title is a paragraph of its own, as the API sends one per event. */
    private fun appendThought(id: Long, thought: String) {
        _calls.update { calls -> calls.map { if (it.id == id) it.copy(thoughts = joinThoughts(it.thoughts, thought)) else it } }
    }

    /**
     * Runs [block], again after the time that the API says when it answers that there were too many calls (or [RATE_LIMIT_WAIT]), [RATE_LIMIT_TRIES]
     * times at most: the call shows when it will be made again.
     */
    private suspend fun <T> withRetries(id: Long, block: suspend () -> T): T {
        var tries = 0
        while (true) {
            try {
                return block()
            } catch (e: GeminiException.RateLimited) {
                if (++tries >= RATE_LIMIT_TRIES) throw e
                val wait = (e.retryAfter ?: RATE_LIMIT_WAIT).toMillis().coerceAtLeast(1_000)
                val until = System.currentTimeMillis() + wait
                _calls.update { calls -> calls.map { if (it.id == id) it.copy(waitingUntil = until, thoughts = "") else it } }
                delay(wait)
                _calls.update { calls -> calls.map { if (it.id == id) it.copy(waitingUntil = null) else it } }
            }
        }
    }

    private fun noticeOf(e: Throwable, prompt: String, retry: (() -> Unit)? = null): Notice {
        val id = ids.incrementAndGet()
        return when (e) {
            is GeminiException.InvalidKey -> Notice.InvalidKey(id)
            is GeminiException.RateLimited -> Notice.RateLimited(id, (e.retryAfter ?: RATE_LIMIT_WAIT).seconds, retry)
            is GeminiException.NoImage -> Notice.NoImage(id, e.reason, prompt)
            is GeminiException.Offline -> Notice.Offline(id, retry)
            is GeminiException.CreditExhausted -> Notice.CreditExhausted(id)
            is GeminiException.Api -> Notice.Other(id, e.message ?: "HTTP ${e.status}")
            else -> {
                logger.error("A call failed", e)
                Notice.Other(id, e.message ?: e.toString())
            }
        }
    }

    /**
     * Starts a new strip, with no parent, from the image file [source] ([Project.addImportedStrip]), copied into the project off the UI thread
     * ([ProjectStore.importImage]); [params] gives the parameters that the panel shows for it from its width and height. Returns the strip.
     *
     * @throws NotAnImage when the file is not an image that KaID reads.
     */
    public suspend fun importImage(source: java.nio.file.Path, convert: (ByteArray) -> ByteArray? = { null }, params: (Int, Int) -> Params): NodeId {
        val imported = withContext(Dispatchers.IO) { store.importImage(source, convert) }
        val now = System.currentTimeMillis()
        val image = Image(id = ImageId.random(), file = imported.file, width = imported.width, height = imported.height, createdAt = now)
        val title = source.fileName.toString().substringBeforeLast('.').ifBlank { source.fileName.toString() }
        var id: NodeId? = null
        update { project -> project.addImportedStrip(image, title, params(imported.width, imported.height), now).also { id = it.second }.first }
        return id!!
    }

    /** Writes [bytes] (a mask, an image that the user brought) in the project's folder, off the UI thread, and returns its name. */
    public suspend fun writeFile(bytes: ByteArray, extension: String = "png"): String = withContext(Dispatchers.IO) { store.writeImage(bytes, extension) }

    public companion object {
        private val logger = LoggerFactory.getLogger(ProjectSession::class.java)

        /** How many times a call is made when the API says that there are too many. */
        public const val RATE_LIMIT_TRIES: Int = 3

        /** How long to wait before calling again when the API does not say. */
        public val RATE_LIMIT_WAIT: Duration = Duration.ofSeconds(30)
    }
}

/** [thoughts] followed by [next]: in a new paragraph when [next] starts a thought (its bold title), right after otherwise (a thought in pieces). */
internal fun joinThoughts(thoughts: String, next: String): String = when {
    thoughts.isEmpty() -> next
    next.trimStart().startsWith("**") && !thoughts.endsWith("\n\n") -> thoughts.trimEnd() + "\n\n" + next.trimStart()
    else -> thoughts + next
}
