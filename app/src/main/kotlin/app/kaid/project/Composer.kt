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
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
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

/** What the composer says before it runs: where the new image goes, what it sends, and the label of its button. */
internal data class ComposerPlan(
    val continuation: Continuation,
    val header: String,
    val chip: String?,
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
        if (ui.rootMode == RootMode.Child && image != null) {
            val number = node.rootImages.indexOfFirst { it.id == image.id } + 1
            return ComposerPlan(
                Continuation.RootChild, s.newBranchFrom, "Image $number", s.newChildContext, s.createChild(ui.versions), null, ui.versions,
            )
        }
        // The prompts of the root go with the new one, not their images (Generator.promptHistory).
        val history = node.turns.count { it.prompt.isNotBlank() }
        val sub = when {
            history == 0 -> if (ui.parallel > 1) s.independentCalls(ui.parallel) else s.singleCallNoContext
            ui.parallel > 1 -> s.previousPrompts(history) + " · " + s.parallelCalls(ui.parallel)
            else -> s.previousPrompts(history)
        }
        return ComposerPlan(Continuation.RootTurn, s.newPromptFromScratch, null, sub, s.generateImages(ui.parallel), null, ui.parallel)
    }
    val frame = selection.frame
    val image = selection.image
    val contextSize = if (image != null) project.context(node.id, image.id).size else 0
    val sub = s.contextExchanges(contextSize)
    val continuation = project.continuationOf(node, image)
    val title = frame?.title ?: node.displayName
    val versions = ui.versions
    val several = (frame?.versions?.size ?: 0) > 1
    return when (continuation) {
        Continuation.Branch -> ComposerPlan(continuation, s.newBranchFrom, title, sub, s.withVersions(s.createBranch, versions), null, versions)
        Continuation.Cut -> {
            val next = selection.frameIndex + 2
            val nextTitle = node.frames.getOrNull(selection.frameIndex + 1)?.title ?: ""
            ComposerPlan(
                continuation, s.newBranchFrom, title, sub, s.withVersions(s.cutAndGenerate, versions),
                s.cutNote(next, node.frames.size, nextTitle), versions,
            )
        }
        Continuation.SiblingBranch -> {
            val retained = letter(frame?.retained ?: 0)
            val chosen = letter(selection.versionIndex)
            ComposerPlan(
                continuation, s.newBranchFromVersion(chosen), title, sub, s.withVersions(s.createSiblingBranch, versions),
                s.siblingNote(selection.frameIndex + 1, retained, chosen, selection.frameIndex.takeIf { it > 0 }), versions,
            )
        }
        else -> ComposerPlan(
            Continuation.Append,
            if (several) s.newImageAfterVersion(letter(selection.versionIndex)) else s.newImageAfter,
            title, sub, s.withVersions(s.generate, versions), null, versions,
        )
    }
}

/**
 * The composer, under the viewer: what the next call does ([composerPlan]), how many images or versions it makes, the note of a cut, and the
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
    Column(
        modifier.fillMaxWidth().background(colors.background).padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (selection.node.isRoot) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Pills(
                    listOf(RootMode.Reprompt, RootMode.Child),
                    if (selection.image == null) RootMode.Reprompt else ui.rootMode,
                    onSelect = { mode ->
                        if (mode == RootMode.Child && selection.image == null) {
                            selection.node.rootImages.lastOrNull()?.let { ui.selectRootImage(it.id) }
                        }
                        ui.rootMode = mode
                    },
                    label = { if (it == RootMode.Reprompt) s.rootModeReprompt else s.rootModeChild },
                )
                val child = plan.continuation == Continuation.RootChild
                Text(if (child) s.parallelVersions else s.parallelImages, color = colors.muted, fontSize = 12.sp)
                Pills(listOf(1, 2, 3, 4), if (child) ui.versions else ui.parallel, onSelect = { if (child) ui.versions = it else ui.parallel = it })
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(plan.header, color = colors.muted, fontSize = 12.sp)
                plan.chip?.let { Chip(it) }
                Text(plan.sub, color = colors.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(plan.header, color = colors.muted, fontSize = 12.sp)
                plan.chip?.let { Chip(it) }
                Spacer(Modifier.width(2.dp))
                Text(plan.sub, color = colors.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(s.parallelVersions, color = colors.muted, fontSize = 12.sp)
                Pills(listOf(1, 2, 3, 4), ui.versions, onSelect = { ui.versions = it })
            }
        }
        plan.note?.let { note ->
            Row(
                Modifier.fillMaxWidth().background(colors.warningBackground, RoundedCornerShape(4.dp)).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Icon(Icons.Scissors, colors.warning, 14.dp, Modifier.padding(top = 2.dp))
                Spacer(Modifier.width(8.dp))
                Text(note, color = colors.warning, fontSize = 12.sp)
            }
        }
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
                modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp).onSizeChanged { buttonWidth = with(density) { it.width.toDp() } },
            )
        }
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
                modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp).onSizeChanged { buttonWidth = with(density) { it.width.toDp() } },
            )
        }
    }
}
