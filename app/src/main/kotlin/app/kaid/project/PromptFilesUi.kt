package app.kaid.project

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.kaid.core.Generator
import app.kaid.core.ImageModel
import app.kaid.core.ImageModels
import app.kaid.core.PromptFile
import app.kaid.core.ProjectStore
import app.kaid.core.Tool
import app.kaid.ui.Icon
import app.kaid.ui.IconButton
import app.kaid.ui.Icons
import app.kaid.ui.Kaid
import app.kaid.ui.hovered
import app.kaid.ui.strings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.jewel.ui.component.Text
import org.jetbrains.jewel.ui.component.Tooltip
import org.slf4j.LoggerFactory
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

private val logger = LoggerFactory.getLogger("app.kaid.project.PromptFiles")

/** Whether the composer of [action] gives files with its prompt: a new prompt, a variation, a mask edit; the layers, the objects, an upscale do not. */
internal fun takesFiles(action: ImageAction?): Boolean =
    action == null || action.tool == Tool.Variation || action.tool == Tool.MaskEdit || action.tool == Tool.Outpaint

/**
 * Copies [paths] in the project's folder, off the window's thread (a video is big), and gives them to the next prompt: the composer's files, which
 * go with the next call and then leave it.
 */
internal suspend fun ProjectUi.attachFiles(paths: List<Path>) {
    val regular = paths.filter { Files.isRegularFile(it) }
    if (regular.isEmpty()) return
    val files = withContext(Dispatchers.IO) {
        regular.mapNotNull { path ->
            try {
                session.store.importFile(path)
            } catch (e: Exception) {
                logger.warn("Cannot copy the file {}", path, e)
                null
            }
        }
    }
    params = params.copy(files = params.files + files)
}

/**
 * Opens [file] with the system's application for its type, as a copy that has its own name (in the project's folder, its name is an id). A copy
 * in the temporary folder: changing it changes nothing in the project.
 */
internal suspend fun openPromptFile(store: ProjectStore, file: PromptFile): Boolean = withContext(Dispatchers.IO) {
    try {
        java.awt.Desktop.getDesktop().open(copyToOpen(store, file).toFile())
        true
    } catch (e: Exception) {
        logger.warn("Cannot open the file {}", file, e)
        false
    }
}

/** The copy of [file] that is opened: in a folder of its own in [temporary], under the name it had. */
internal fun copyToOpen(store: ProjectStore, file: PromptFile, temporary: Path = Path.of(System.getProperty("java.io.tmpdir"))): Path {
    val folder = Files.createDirectories(temporary.resolve("kaid-files").resolve(file.file.substringBeforeLast('.')))
    val copy = folder.resolve(file.name.replace('/', '_').replace('\\', '_'))
    Files.copy(store.image(file.file), copy, StandardCopyOption.REPLACE_EXISTING)
    return copy
}

/**
 * What stops [files] from going with a call of [model]: files that it does not read, more images than it takes (with [extraImages], the canvas of
 * a custom format and its mask), more than a call sends (a call sends them all, in its body); null when nothing does.
 */
internal fun filesProblem(files: List<PromptFile>, model: ImageModel, s: app.kaid.ui.Strings, extraImages: Int = 0): String? = when {
    files.any { !model.takes(it) } -> s.filesNotTaken(model.label)
    files.count { it.isImage } > model.maxReferences - extraImages -> s.tooManyImages(model.label, (model.maxReferences - extraImages).coerceAtLeast(0))
    files.sumOf { it.size } > Generator.MAX_BYTES -> s.filesTooBig(Generator.MAX_BYTES / (1024 * 1024))
    else -> null
}

/**
 * The files given with the prompt being written, over it: each opens with a click and leaves with its cross; a file that the panel's model does not
 * read is red, and says so. Nothing when there is none.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ComposerFiles(ui: ProjectUi) {
    val files = ui.params.files
    val model = ImageModels.of(ui.params.model)
    val s = strings
    // A custom format that the model cannot draw over a canvas: the prompt waits, and says why.
    if (ui.canvasImpossible()) Text(s.formatNeeds2K(model.label), color = Kaid.colors.error, fontSize = 12.sp)
    if (files.isEmpty()) return
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (file in files) {
            FileChip(
                file,
                onOpen = { scope.launch { if (!openPromptFile(ui.session.store, file)) ui.toast = s.cannotOpenFile(file.name) } },
                problem = if (model.takes(file)) null else s.fileNotTaken(model.label),
                onRemove = { ui.params = ui.params.copy(files = ui.params.files - file) },
            )
        }
    }
    filesProblem(files, model, s, ui.canvasImages())?.let { Text(it, color = Kaid.colors.error, fontSize = 12.sp) }
}

/** The files that went with a prompt, which open with a click: in the conversation's bubbles and the Infos tab. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PromptFilesList(files: List<PromptFile>, ui: ProjectUi, modifier: Modifier = Modifier) {
    if (files.isEmpty()) return
    val s = strings
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (file in files) {
            FileChip(file, onOpen = { scope.launch { if (!openPromptFile(ui.session.store, file)) ui.toast = s.cannotOpenFile(file.name) } })
        }
    }
}

/** A file given with a prompt: its kind's icon and its name, a click opens it ([onOpen]); with [onRemove], a cross takes it off the prompt. */
@Composable
private fun FileChip(file: PromptFile, onOpen: () -> Unit, problem: String? = null, onRemove: (() -> Unit)? = null) {
    val colors = Kaid.colors
    val s = strings
    val source = remember { MutableInteractionSource() }
    val hover = hovered(source)
    val shape = RoundedCornerShape(4.dp)
    val tint = if (problem != null) colors.error else colors.muted
    Tooltip(tooltip = { Text(problem ?: s.openFile(file.name)) }) {
        Row(
            Modifier
                .height(26.dp)
                .background(if (hover) colors.hover else colors.background, shape)
                .border(1.dp, if (problem != null) colors.error else colors.control, shape)
                .hoverable(source)
                .clickable(source, null, role = Role.Button, onClick = onOpen)
                .pointerHoverIcon(PointerIcon.Hand)
                .padding(start = 8.dp, end = if (onRemove != null) 2.dp else 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(if (file.isImage) Icons.Picture else Icons.File, tint, 14.dp)
            Spacer(Modifier.width(6.dp))
            Text(
                file.name, color = if (problem != null) colors.error else colors.text, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 220.dp),
            )
            if (onRemove != null) {
                IconButton(Icons.Close, s.removeFile(file.name), onClick = onRemove, size = 22.dp, iconSize = 10.dp)
            }
        }
    }
}
