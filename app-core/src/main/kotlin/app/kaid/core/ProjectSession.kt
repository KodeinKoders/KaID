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
 * A call that runs: where its image will go ([step]), and what the model thought so far, which the generation panel shows live.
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
 * The results of a tool that are shown before they go into the tree (the layers, the objects, an upscaled image): the user chooses which become
 * nodes.
 */
public data class ToolResult(
    val node: NodeId,
    val source: ImageId,
    val operation: Operation,
    val prompt: String,
    val params: Params,
    val images: List<Image>,
)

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

    private val _results = MutableStateFlow<ToolResult?>(null)

    /** The results of the last tool that makes several images, until they go into the tree or are dismissed. */
    public val results: StateFlow<ToolResult?> = _results.asStateFlow()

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
            val results = _results.value?.images?.flatMap { listOfNotNull(it.file, it.signature) }.orEmpty()
            store.collect(project, keep = results.toSet() + held())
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
     * once, empty, and each image goes into it as its call returns it. Returns where the new turn or frame is, which the window shows; null when
     * the request cannot be made.
     *
     * @param mask The file of the mask, which the frame keeps (a mask edit).
     */
    public fun start(action: Action, count: Int, mask: String? = null): Placement.Target? {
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
                val history = action.root?.let { before[it] }?.turns?.count { it.prompt.isNotBlank() } ?: 0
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
                    title = titleOf(action.prompt).ifEmpty { action.params.imageSize },
                    prompt = action.prompt,
                    params = action.params,
                    mask = mask,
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

    private fun launchCall(step: StepId, node: NodeId?, index: Int, action: Action, request: app.kaid.core.gemini.ImageRequest, retry: () -> Unit) {
        val id = ids.incrementAndGet()
        val call = RunningCall(id, step, node, index, request.model, action.operation, System.currentTimeMillis())
        _calls.update { it + call }
        val job = scope.launch {
            var failure: Throwable? = null
            try {
                val images = withRetries(id) { generator.call(request) { thought -> appendThought(id, thought) } }
                // A variation or a turn takes one image: a model that answers with several gave versions of one.
                update { project -> project.addResult(step, images.first()) }
            } catch (e: CancellationException) {
                failure = e
            } catch (e: Throwable) {
                failure = e
                notify(noticeOf(e, action.prompt, retry))
            } finally {
                synchronized(jobs) { jobs.remove(id) }
                _calls.update { calls -> calls.filter { it.id != id } }
                if (failure != null) {
                    update { project ->
                        val forgotten = project.forgetCall(step)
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
     * Runs a tool whose results are shown before they go into the tree ([results]): the layers, the objects, an upscaled image. One call.
     */
    public fun runTool(action: Action) {
        val request = try {
            generator.request(project.value, action)
        } catch (e: Exception) {
            notify(Notice.Other(ids.incrementAndGet(), e.message ?: e.toString()))
            return
        }
        val (node, source) = action.start ?: return
        val id = ids.incrementAndGet()
        _results.value = null
        _calls.update { it + RunningCall(id, null, node, 0, request.model, action.operation, System.currentTimeMillis()) }
        val job = scope.launch {
            try {
                val images = withRetries(id) { generator.call(request) { thought -> appendThought(id, thought) } }
                _results.value = ToolResult(node, source, action.operation, action.prompt, action.params, images)
            } catch (_: CancellationException) {
            } catch (e: Throwable) {
                notify(noticeOf(e, action.prompt) { runTool(action) })
            } finally {
                synchronized(jobs) { jobs.remove(id) }
                _calls.update { calls -> calls.filter { it.id != id } }
            }
        }
        synchronized(jobs) { jobs[id] = job }
    }

    /**
     * Puts the images [chosen] of the results in the tree: one is added to the strip (or starts a child of a root), several become children
     * ([place]). Returns the node of the first.
     */
    public fun acceptResults(chosen: List<Image>, titles: List<String>): Placement.Target? {
        val result = _results.value ?: return null
        if (chosen.isEmpty()) return null
        val now = System.currentTimeMillis()
        val frames = chosen.mapIndexed { i, image ->
            Frame(
                id = StepId.random(),
                operation = result.operation,
                title = titles.getOrNull(i) ?: image.caption ?: result.operation.name,
                prompt = result.prompt,
                params = result.params,
                versions = listOf(image),
                count = 1,
                createdAt = now,
            )
        }
        var first: Placement.Target? = null
        update { project ->
            if (project.position(result.node, result.source) == null) return@update project
            val (placed, placement) = project.place(result.node, result.source, frames, now)
            first = placement.targets.first()
            placed
        }
        _results.value = null
        return first
    }

    /**
     * Makes [action] once and returns its images, without the tree nor the panel of results: the mask editor's object tool, which turns the cutout
     * into a selection. Throws a [GeminiException].
     */
    public suspend fun runOnce(action: Action): List<Image> = generator.call(generator.request(project.value, action))

    /** Forgets the results without putting them in the tree. */
    public fun dismissResults() {
        _results.value = null
    }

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
