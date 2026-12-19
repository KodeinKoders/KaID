package app.kaid

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberWindowState
import app.kaid.core.ImageModels
import app.kaid.core.Params
import app.kaid.core.ProjectStore
import app.kaid.project.ProjectUi
import app.kaid.project.chooseFiles
import app.kaid.project.dashedBorder
import app.kaid.ui.ChoiceRow
import app.kaid.ui.IconButton
import app.kaid.ui.Icons
import app.kaid.ui.Kaid
import app.kaid.ui.KaidButton
import app.kaid.ui.KaidColors
import app.kaid.ui.ProjectImage
import app.kaid.ui.TextInput
import app.kaid.ui.ToggleRow
import app.kaid.ui.strings
import org.jetbrains.jewel.ui.component.Text
import org.jetbrains.jewel.ui.component.VerticallyScrollableContainer
import org.jetbrains.jewel.window.DecoratedWindow
import org.jetbrains.jewel.window.TitleBar
import org.slf4j.LoggerFactory
import java.awt.datatransfer.DataFlavor
import java.awt.dnd.DnDConstants
import java.awt.dnd.DropTarget
import java.awt.dnd.DropTargetAdapter
import java.awt.dnd.DropTargetDropEvent
import java.io.File
import java.nio.file.Path

private val logger = LoggerFactory.getLogger("app.kaid.NewDiscussionWindow")

/**
 * The window of a new discussion: its prompt, its model and parameters, how many images in parallel, the reference images (dropped on the window
 * or browsed), and what the call will send. ⌘↩ generates.
 */
@Composable
internal fun NewDiscussionWindow(app: KaidApp, ui: ProjectUi, onClose: () -> Unit) {
    val s = strings
    val state = rememberWindowState(position = WindowPosition(Alignment.Center), size = DpSize(860.dp, 830.dp))
    val initial = remember {
        Params(includeThoughts = app.settings.showThoughts).forModel(ImageModels.of(app.settings.defaultModel))
    }
    var params by remember { mutableStateOf(initial) }
    // Its references are held while it is open: the project does not name them before the call.
    DisposableEffect(Unit) { onDispose { ui.draftReferences = emptyList() } }
    LaunchedEffect(params.references) { ui.draftReferences = params.references }
    DecoratedWindow(
        onCloseRequest = onClose,
        title = s.newDiscussionTitle,
        icon = remember { AppIcon.painter() },
        state = state,
        onPreviewKeyEvent = { event ->
            val close = event.type == KeyEventType.KeyDown && (event.key == Key.Escape || event.isMetaPressed && event.key == Key.W)
            if (close) onClose()
            close
        },
    ) {
        // Files dropped anywhere on the window become references.
        DisposableEffect(window) {
            val target = DropTarget(window.contentPane, DnDConstants.ACTION_COPY, object : DropTargetAdapter() {
                override fun drop(event: DropTargetDropEvent) {
                    try {
                        event.acceptDrop(DnDConstants.ACTION_COPY)
                        @Suppress("UNCHECKED_CAST")
                        val files = event.transferable.getTransferData(DataFlavor.javaFileListFlavor) as List<File>
                        params = addReferences(ui.session.store, params, files.map { it.toPath() })
                        event.dropComplete(true)
                    } catch (e: Exception) {
                        logger.warn("Cannot take the dropped files", e)
                        event.dropComplete(false)
                    }
                }
            })
            onDispose { target.component = null }
        }
        TitleBar { Text(s.newDiscussionTitle, fontWeight = FontWeight.Medium, modifier = Modifier.align(Alignment.CenterHorizontally)) }
        NewDiscussionContent(ui.session.store, params, { params = it }, onCancel = onClose, onGenerate = { prompt, count ->
            ui.newDiscussion(prompt, params, count)
            onClose()
        })
    }
}

/** [params] with the images of [files] as references, imported in the project's folder, as many as its model takes. */
internal fun addReferences(store: ProjectStore, params: Params, files: List<Path>): Params {
    val max = ImageModels.of(params.model).maxReferences
    val room = (max - params.references.size).coerceAtLeast(0)
    val names = files.take(room).mapNotNull { file ->
        try {
            store.importImage(file)
        } catch (e: Exception) {
            logger.warn("Cannot import the reference {}", file, e)
            null
        }
    }
    return params.copy(references = params.references + names)
}

/** What the new discussion's window shows under its title bar. */
@Composable
internal fun NewDiscussionContent(
    store: ProjectStore,
    params: Params,
    onParams: (Params) -> Unit,
    onCancel: () -> Unit,
    onGenerate: (String, Int) -> Unit,
    initialPrompt: String = "",
    initialCount: Int = 2,
) {
    val colors = Kaid.colors
    val s = strings
    var prompt by remember { mutableStateOf(initialPrompt) }
    var count by remember { mutableStateOf(initialCount) }
    val model = ImageModels.of(params.model)
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val generate = { if (prompt.isNotBlank()) onGenerate(prompt, count) }
    Column(Modifier.fillMaxSize().background(colors.background)) {
        val scroll = rememberScrollState()
        VerticallyScrollableContainer(scrollState = scroll, modifier = Modifier.weight(1f).fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Column {
                    SectionLabel(s.prompt)
                    TextInput(
                        prompt, { prompt = it }, Modifier.fillMaxWidth().focusRequester(focus), placeholder = s.newDiscussionPlaceholder,
                        singleLine = false, minLines = 3, onSubmit = generate,
                    )
                }
                Column {
                    SectionLabel(s.model)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (candidate in ImageModels.all) {
                            val selected = candidate.id == model.id
                            Column(
                                Modifier.weight(1f).height(96.dp)
                                    .background(if (selected) colors.selection else colors.background, RoundedCornerShape(6.dp))
                                    .border(1.dp, if (selected) KaidColors.Accent else colors.control, RoundedCornerShape(6.dp))
                                    .clickable { onParams(params.forModel(candidate)) }
                                    .padding(12.dp),
                            ) {
                                Text(candidate.label, fontWeight = FontWeight.SemiBold, color = colors.text)
                                Text(candidate.id, color = colors.muted, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                                Spacer(Modifier.height(4.dp))
                                Text(s.modelCapabilities(candidate.id), color = colors.text, fontSize = 12.sp)
                            }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Column(Modifier.weight(1f)) {
                        SectionLabel(s.format)
                        ChoiceRow(model.aspectRatios, params.aspectRatio, { onParams(params.copy(aspectRatio = it)) })
                    }
                    Column(Modifier.weight(1f)) {
                        SectionLabel(s.resolution.substringBefore(" ("))
                        ChoiceRow(model.sizes, params.imageSize, { onParams(params.copy(imageSize = it)) }, fill = true)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Column(Modifier.weight(1f)) {
                        if (model.thinkingLevels.isNotEmpty()) {
                            SectionLabel(s.thinkingLevel.substringBefore(" ("))
                            ChoiceRow(model.thinkingLevels, params.thinkingLevel, { onParams(params.copy(thinkingLevel = it)) }, fill = true)
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        ToggleRow(
                            s.showThoughts, s.showThoughtsSub, params.includeThoughts, { onParams(params.copy(includeThoughts = it)) },
                            extra = if (params.includeThoughts && params.thinkingLevel != "high") s.thoughtsOnlyHigh else null,
                        )
                        ToggleRow(
                            s.transparentBackground, "PNG RGBA", params.transparent, { onParams(params.copy(transparent = it)) }, enabled = model.transparent,
                            extra = if (model.transparent) null else s.modelRequired(ImageModels.nanoBanana3.label),
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(s.parallelImages, fontWeight = FontWeight.SemiBold, color = colors.text)
                    ChoiceRow(listOf(1, 2, 3, 4), count, { count = it }, minWidth = 40.dp, height = 28.dp)
                    Text(s.parallelSub, color = colors.muted, fontSize = 12.sp)
                }
                Column {
                    Row(verticalAlignment = Alignment.Bottom) {
                        SectionLabel(s.references)
                        Spacer(Modifier.width(8.dp))
                        Text(s.referencesCount(params.references.size, model.maxReferences), color = colors.muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 6.dp))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        for (reference in params.references) {
                            Box(Modifier.size(64.dp)) {
                                ProjectImage(store.image(reference), Modifier.fillMaxSize().border(1.dp, colors.control, RoundedCornerShape(4.dp)), maxSize = 160, contentScale = ContentScale.Crop)
                                IconButton(
                                    Icons.Close, s.removeReference, onClick = { onParams(params.copy(references = params.references - reference)) },
                                    modifier = Modifier.align(Alignment.TopEnd).background(colors.panel, RoundedCornerShape(5.dp)), size = 20.dp, iconSize = 10.dp,
                                )
                            }
                        }
                        if (params.references.size < model.maxReferences) {
                            Box(
                                Modifier.weight(1f).height(64.dp).dashedBorder(colors.control, 1.dp)
                                    .clickable { onParams(addReferences(store, params, chooseFiles(s.references))) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(s.dropReferences, color = colors.muted)
                            }
                        }
                    }
                }
                Column {
                    SectionLabel(s.callPreview)
                    Box(Modifier.fillMaxWidth().background(colors.panel, RoundedCornerShape(6.dp)).border(1.dp, colors.line, RoundedCornerShape(6.dp)).padding(12.dp)) {
                        Text(callPreview(params, count, s), fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = colors.text)
                    }
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.separator))
        Row(Modifier.fillMaxWidth().background(colors.panel).padding(horizontal = 20.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            KaidButton(s.cancel, onClick = onCancel, height = 34.dp)
            KaidButton(s.generateImages(count), onClick = generate, primary = true, enabled = prompt.isNotBlank(), height = 34.dp)
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(text, fontWeight = FontWeight.SemiBold, color = Kaid.colors.text, modifier = Modifier.padding(bottom = 8.dp))
}

/** What the call sends, as the API names it (generationConfig): the design's "Aperçu de l'appel". */
internal fun callPreview(params: Params, count: Int, s: app.kaid.ui.Strings): String = buildString {
    append("model: ").append(params.model).append('\n')
    append("imageConfig: { aspectRatio: ").append(params.aspectRatio).append(", imageSize: ").append(params.imageSize)
    if (params.transparent) append(", background: TRANSPARENT")
    append(" }\n")
    params.thinkingLevel?.let {
        append("thinkingConfig: { thinkingLevel: ").append(it.uppercase()).append(", includeThoughts: ").append(params.includeThoughts).append(" }\n")
    }
    if (params.references.isNotEmpty()) append("contents: prompt + ").append(params.references.size).append(" image(s)\n")
    append("// ").append(s.parallelCallsPreview(count))
}
