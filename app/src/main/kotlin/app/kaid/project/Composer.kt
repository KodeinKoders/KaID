package app.kaid.project

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kaid.core.Continuation
import app.kaid.core.Project
import app.kaid.core.context
import app.kaid.ui.Chip
import app.kaid.ui.Icon
import app.kaid.ui.Icons
import app.kaid.ui.Kaid
import app.kaid.ui.KaidButton
import app.kaid.ui.Pills
import app.kaid.ui.SUBMIT_SHORTCUT
import app.kaid.ui.Strings
import app.kaid.ui.TextInput
import app.kaid.ui.letter
import app.kaid.ui.strings
import org.jetbrains.jewel.ui.component.Text
import kotlinx.coroutines.launch

/** What the composer says before it runs: where the new image goes, what it sends, and the label of its button. */
internal data class ComposerPlan(
    val continuation: Continuation,
    val header: String,
    val sub: String,
    val button: String,
    val note: String?,
    val count: Int,
)

/** The plan of the composer for [selection] of [project], in the words of [s]. */
internal fun composerPlan(project: Project, selection: Resolved, ui: ProjectUi, s: Strings): ComposerPlan {
    val node = selection.node
    if (node.isRoot) {
        val image = selection.image
        if (image != null) {
            // The image is the first of a strip: one to come, which this call makes, or one that starts from it, beside which it makes another.
            val shown = ui.stripOfRootImage(project)
            // Beside the strip that is shown, as a cut before its first image would be: the scissors say so, and this note that it does not change.
            return ComposerPlan(
                Continuation.RootChild, if (shown != null) s.newBranchFrom else s.newImageAfter, s.newChildContext,
                if (shown != null) s.withVersions(s.createBranch, ui.versions) else s.createChild(ui.versions),
                shown?.let { s.originBranchNote(it.displayName) }, ui.versions,
            )
        }
        // The prompts of the root go with the new one, not their images (Generator.promptHistory).
        val history = app.kaid.core.historyOf(node).size
        val sub = when {
            history == 0 -> if (ui.parallel > 1) s.independentCalls(ui.parallel) else s.singleCallNoContext
            ui.parallel > 1 -> s.previousPrompts(history) + " · " + s.parallelCalls(ui.parallel)
            else -> s.previousPrompts(history)
        }
        return ComposerPlan(Continuation.RootTurn, s.newPromptFromScratch, sub, s.generateImages(ui.parallel), null, ui.parallel)
    }
    val frame = selection.frame
    val image = selection.image
    val contextSize = if (image != null) project.context(node.id, image.id).size else 0
    val sub = s.contextExchanges(contextSize)
    val continuation = project.continuationOf(node, image)
    val versions = ui.versions
    val several = (frame?.versions?.size ?: 0) > 1
    return when (continuation) {
        // From the first image of a strip shown from a strip before it, a branch goes beside the strip shown, which does not change.
        Continuation.Branch -> ComposerPlan(
            continuation, s.newBranchFrom, sub, s.withVersions(s.createBranch, versions),
            ui.stripShownFrom(project)?.let { s.originBranchNote(it.displayName) }, versions,
        )
        Continuation.Cut -> {
            val next = selection.frameIndex + 2
            val nextTitle = node.frames.getOrNull(selection.frameIndex + 1)?.title ?: ""
            ComposerPlan(
                continuation, s.newBranchFrom, sub, s.withVersions(s.cutAndGenerate, versions),
                s.cutNote(next, node.frames.size, nextTitle), versions,
            )
        }
        // A layer or an object is named, not lettered.
        Continuation.SiblingBranch -> if (frame != null && frame.hasParts) {
            val layers = frame.operation == app.kaid.core.Operation.Layers
            val chosen = versionName(frame, selection.versionIndex, s)
            ComposerPlan(
                continuation, s.newBranchFromPart(layers, chosen), sub, s.withVersions(s.createSiblingBranch, versions),
                s.siblingPartNote(selection.frameIndex + 1, layers, versionName(frame, frame.retained, s), chosen, selection.frameIndex.takeIf { it > 0 }),
                versions,
            )
        } else {
            val retained = letter(frame?.retained ?: 0)
            val chosen = letter(selection.versionIndex)
            ComposerPlan(
                continuation, s.newBranchFromVersion(chosen), sub, s.withVersions(s.createSiblingBranch, versions),
                s.siblingNote(selection.frameIndex + 1, retained, chosen, selection.frameIndex.takeIf { it > 0 }), versions,
            )
        }
        else -> ComposerPlan(
            Continuation.Append,
            when {
                frame != null && frame.hasParts -> s.newImageAfterPart(frame.operation == app.kaid.core.Operation.Layers, versionName(frame, selection.versionIndex, s))
                several -> s.newImageAfterVersion(letter(selection.versionIndex))
                else -> s.newImageAfter
            },
            sub, s.withVersions(s.generate, versions), null, versions,
        )
    }
}

/**
 * The composer, under the viewer: what the next call does ([composerPlan]), how many images or versions it makes, and the
 * prompt with its button. ⌘↩ runs it.
 */
@Composable
internal fun Composer(project: Project, selection: Resolved?, ui: ProjectUi, modifier: Modifier = Modifier) {
    val colors = Kaid.colors
    val s = strings
    val focus = remember { FocusRequester() }
    LaunchedEffect(ui.focusPrompt) { if (ui.focusPrompt > 0) runCatching { focus.requestFocus() } }
    if (ui.newDiscussion) {
        NewDiscussionComposer(project, ui, focus, modifier)
        return
    }
    selection ?: return
    val plan = composerPlan(project, selection, ui, s)
    // An action other than a variation is set up here: a mask edit, the layers, the objects, an upscale.
    ui.actionOn(selection)?.let { action ->
        ActionComposer(project, selection, ui, action, plan, focus, modifier)
        return
    }
    Column(
        modifier.fillMaxWidth().background(colors.background).padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (plan.continuation == Continuation.RootTurn) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(s.parallelImages, color = colors.muted, fontSize = 12.sp)
                Pills(listOf(1, 2, 3, 4), ui.parallel, onSelect = { ui.parallel = it })
                Spacer(Modifier.weight(1f))
                // The last prompt again, as many times as chosen, with the parameters as they are now.
                KaidButton(
                    s.generateAgain(ui.parallel), onClick = { ui.generateAgain(project) }, icon = app.kaid.ui.Icons.Redo,
                    enabled = selection.node.turns.any { it.prompt.isNotBlank() },
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(plan.header, color = colors.muted, fontSize = 12.sp)
                Text(plan.sub, color = colors.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(plan.header, color = colors.muted, fontSize = 12.sp)
                Spacer(Modifier.width(2.dp))
                Text(plan.sub, color = colors.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(s.parallelVersions, color = colors.muted, fontSize = 12.sp)
                Pills(listOf(1, 2, 3, 4), ui.versions, onSelect = { ui.versions = it })
                // The selected image made again, as many times as chosen, with the parameters as they are now: new versions of it.
                val frame = selection.frame
                if (!selection.node.isRoot && frame != null && frame.canBeMadeAgain) {
                    val scope = androidx.compose.runtime.rememberCoroutineScope()
                    Spacer(Modifier.weight(1f))
                    KaidButton(
                        s.generateVersions(ui.versions), onClick = { scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { ui.generateVersions(project) } }, icon = app.kaid.ui.Icons.Redo,
                        enabled = sourceRefOf(project, selection.node, selection.frameIndex) != null,
                    )
                }
            }
        }
        // The note of a cut (plan.note) is the tooltip of the scissors in the film, not here.
        val canRun = ui.prompt.isNotBlank() && (selection.node.isRoot || selection.image != null)
        val run = { ui.run(project) }
        // The prompt's lines stop before the button, as wide as its label.
        val density = LocalDensity.current
        var buttonWidth by remember { mutableStateOf(180.dp) }
        Box(Modifier.fillMaxWidth().background(colors.field, RoundedCornerShape(6.dp)).border(1.dp, colors.control, RoundedCornerShape(6.dp))) {
            TextInput(
                ui.prompt,
                { ui.prompt = it },
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
                placeholder = when {
                    plan.continuation == Continuation.RootTurn -> s.promptPlaceholderRoot
                    plan.continuation == Continuation.RootChild -> s.promptPlaceholderChild
                    else -> s.promptPlaceholderStrip
                },
                singleLine = false,
                minLines = 3,
                onSubmit = { if (canRun) run() },
                borderless = true,
                background = colors.field,
                contentPadding = PaddingValues(start = 14.dp, end = buttonWidth + 16.dp, top = 10.dp, bottom = 10.dp),
            )
            KaidButton(
                plan.button,
                onClick = { run() },
                primary = true,
                enabled = canRun,
                height = 30.dp,
                shortcut = SUBMIT_SHORTCUT,
                shortcutInLabel = true,
                modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp).onSizeChanged { buttonWidth = with(density) { it.width.toDp() } },
            )
        }
    }
}

/**
 * The composer of an action on the selected image other than a variation, which it sets up in the window rather than in a panel or a window of its
 * own (the user's choice): what it makes and where it goes, then a mask edit's versions and prompt (its mask is drawn on the stage), the layers' or
 * the objects' details (and the objects' thinking level), an upscale's size. ⌘↩ in its field runs it; the close button, or Escape, goes back to a
 * variation.
 */
@Composable
private fun ActionComposer(project: Project, selection: Resolved, ui: ProjectUi, action: ImageAction, plan: ComposerPlan, focus: FocusRequester, modifier: Modifier) {
    val colors = Kaid.colors
    val s = strings
    val source = selection.image ?: return
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var details by remember(action) { mutableStateOf("") }
    val (title, text) = when (action.tool) {
        app.kaid.core.Tool.MaskEdit -> s.maskEditorTitle to s.maskEditText
        app.kaid.core.Tool.Layers -> s.layersTitle to s.layersText
        app.kaid.core.Tool.Segmentation -> s.segmentationTitle to s.segmentationText
        else -> s.upscaleTitle to s.upscaleText
    }
    val nb3 = ui.params.forModel(app.kaid.core.ImageModels.nanoBanana3)
    // Once it runs, the composer is a variation's again, from the new frame that the call makes.
    fun started(placed: app.kaid.core.Placement.Target?) {
        placed ?: return
        ui.action = null
        ui.selectTarget(placed)
    }
    Column(
        modifier.fillMaxWidth().background(colors.background).padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 14.dp)
            .testTag(ACTION_COMPOSER),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, color = colors.text, fontSize = 12.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
            Text(text, color = colors.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            app.kaid.ui.IconButton(Icons.Close, s.backToVariation, onClick = { ui.action = null }, size = 24.dp, iconSize = 12.dp, shortcut = s.escapeKey)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(plan.header, color = colors.muted, fontSize = 12.sp)
            Text(plan.sub, color = colors.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        when (action.tool) {
            app.kaid.core.Tool.MaskEdit -> {
                val editor = ui.mask
                val empty = editor?.let { remember(editor.model.revision) { editor.model.isEmpty() } } ?: true
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(s.parallelVersions, color = colors.muted, fontSize = 12.sp)
                    Pills(listOf(1, 2, 3, 4), ui.versions, onSelect = { ui.versions = it })
                    Spacer(Modifier.width(4.dp))
                    // What is sent of the image: under the 2K of a mask edit, or brought down to it.
                    val (w, h) = app.kaid.core.maskSize(source.width, source.height)
                    val note = when {
                        minOf(source.width, source.height) < 512 -> s.baseImageTooSmall(source.width, source.height)
                        w != source.width -> s.baseImageTooBig(source.width, source.height, w, h)
                        else -> s.baseImageOk(source.width, source.height)
                    }
                    Text(if (empty) s.maskEmpty else note, color = colors.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (!app.kaid.core.ImageModels.of(ui.params.model).offers(app.kaid.core.Tool.Segmentation)) {
                    Text(s.maskNotNative, color = colors.warning, fontSize = 12.sp)
                }
                PromptField(
                    ui.prompt, { ui.prompt = it }, s.whatToChange, s.applyVersions(ui.versions),
                    enabled = editor != null && !empty && ui.prompt.isNotBlank(),
                    focus = focus,
                    onFocused = { editor?.typing = it },
                    onRun = {
                        val mask = editor ?: return@PromptField
                        val prompt = ui.prompt
                        scope.launch {
                            app.kaid.mask.applyMask(mask, ui, action.ref, ui.maskParams(), prompt, ui.versions)
                            ui.prompt = ""
                        }
                    },
                )
            }
            app.kaid.core.Tool.Layers, app.kaid.core.Tool.Segmentation -> {
                val layers = action.tool == app.kaid.core.Tool.Layers
                if (!layers) {
                    // Its own level, minimal by default, rather than the panel's: the layers keep the highest (they draw what is hidden).
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(s.thinkingLevel, color = colors.muted, fontSize = 12.sp)
                        app.kaid.ui.ChoiceRow(app.kaid.core.ImageModels.nanoBanana3.thinkingLevels, ui.segmentationThinking, { ui.segmentationThinking = it }, height = 26.dp)
                    }
                    Text(s.segmentationHint, color = colors.faint, fontSize = 11.sp)
                }
                PromptField(
                    details, { details = it }, s.instructionsPlaceholder, s.run, enabled = true, focus = focus,
                    onRun = {
                        val request = if (layers) {
                            app.kaid.core.Action.Layers(action.ref.node, source.id, details.trim(), nb3)
                        } else {
                            app.kaid.core.Action.Segmentation(action.ref.node, source.id, details.trim(), nb3.copy(thinkingLevel = ui.segmentationThinking))
                        }
                        started(ui.session.start(request, 1, title = if (layers) s.layersFrame else s.objectsFrame))
                    },
                )
            }
            else -> {
                val longer = maxOf(source.width, source.height)
                var target by remember(action) { mutableStateOf(UpscaleSides.entries.firstOrNull { it.value > longer }?.key ?: "4K") }
                val disabled = buildSet {
                    // 8K from an image under 2K would invent too much: the API refuses it (the deviations' file says why).
                    if (longer < 2048) add("8K")
                    UpscaleSides.forEach { (k, v) -> if (v <= longer) add(k) }
                }
                val factor = (UpscaleSides[target] ?: 4096).toDouble() / longer
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(s.targetSize, color = colors.muted, fontSize = 12.sp)
                    app.kaid.ui.ChoiceRow(UpscaleSides.keys.toList(), target, { target = it }, height = 28.dp, disabled = disabled, disabledHint = s.upscale8kNeeds2k)
                    Text(
                        s.upscaleNote(source.width, source.height, (source.width * factor).toInt(), (source.height * factor).toInt()),
                        color = colors.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                    )
                    KaidButton(
                        s.runUpscale(target),
                        onClick = { started(ui.session.start(app.kaid.core.Action.Upscale(action.ref.node, source.id, nb3.copy(imageSize = target)), 1)) },
                        primary = true, enabled = target !in disabled, height = 30.dp,
                    )
                }
                if (longer < 2048) Text(s.upscale8kNeeds2k, color = colors.faint, fontSize = 11.sp)
            }
        }
    }
}

/** The tag of the composer of an action, for the tests. */
internal const val ACTION_COMPOSER = "action-composer"

/** A prompt in its box, with its button in the corner, which its lines stop before: ⌘↩ in the field is the button. */
@Composable
private fun PromptField(
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    button: String,
    enabled: Boolean,
    focus: FocusRequester,
    onRun: () -> Unit,
    onFocused: (Boolean) -> Unit = {},
) {
    val colors = Kaid.colors
    val density = LocalDensity.current
    var buttonWidth by remember { mutableStateOf(180.dp) }
    Box(Modifier.fillMaxWidth().background(colors.field, RoundedCornerShape(6.dp)).border(1.dp, colors.control, RoundedCornerShape(6.dp))) {
        TextInput(
            value,
            onChange,
            modifier = Modifier.fillMaxWidth().focusRequester(focus).onFocusChanged { onFocused(it.isFocused) },
            placeholder = placeholder,
            singleLine = false,
            minLines = 3,
            onSubmit = { if (enabled) onRun() },
            borderless = true,
            background = colors.field,
            contentPadding = PaddingValues(start = 14.dp, end = buttonWidth + 16.dp, top = 10.dp, bottom = 10.dp),
        )
        KaidButton(
            button,
            onClick = onRun,
            primary = true,
            enabled = enabled,
            height = 30.dp,
            shortcut = SUBMIT_SHORTCUT,
            shortcutInLabel = true,
            modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp).onSizeChanged { buttonWidth = with(density) { it.width.toDp() } },
        )
    }
}

/**
 * The composer of a new discussion ("+", or a project without any): how many images in parallel, and the first prompt, which the parameters of the
 * panel go with.
 */
@Composable
private fun NewDiscussionComposer(project: Project, ui: ProjectUi, focus: FocusRequester, modifier: Modifier) {
    val colors = Kaid.colors
    val s = strings
    Column(
        modifier.fillMaxWidth().background(colors.background).padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(s.newDiscussion, color = colors.text, fontSize = 12.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
            Text(s.parallelImages, color = colors.muted, fontSize = 12.sp)
            Pills(listOf(1, 2, 3, 4), ui.parallel, onSelect = { ui.parallel = it })
            Text(
                if (ui.parallel > 1) s.independentCalls(ui.parallel) else s.singleCallNoContext,
                color = colors.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        val canRun = ui.prompt.isNotBlank()
        val run = { ui.run(project) }
        // The prompt's lines stop before the button, as wide as its label.
        val density = LocalDensity.current
        var buttonWidth by remember { mutableStateOf(180.dp) }
        Box(Modifier.fillMaxWidth().background(colors.field, RoundedCornerShape(6.dp)).border(1.dp, colors.control, RoundedCornerShape(6.dp))) {
            TextInput(
                ui.prompt,
                { ui.prompt = it },
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
                placeholder = s.newDiscussionPlaceholder,
                singleLine = false,
                minLines = 3,
                onSubmit = { if (canRun) run() },
                borderless = true,
                background = colors.field,
                contentPadding = PaddingValues(start = 14.dp, end = buttonWidth + 16.dp, top = 10.dp, bottom = 10.dp),
            )
            KaidButton(
                s.generateImages(ui.parallel),
                onClick = { run() },
                primary = true,
                enabled = canRun,
                height = 30.dp,
                shortcut = SUBMIT_SHORTCUT,
                shortcutInLabel = true,
                modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp).onSizeChanged { buttonWidth = with(density) { it.width.toDp() } },
            )
        }
    }
}
