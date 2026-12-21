package app.kaid.project

import java.awt.FileDialog
import java.awt.Frame
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.nio.file.Path
import java.nio.file.Paths

/**
 * The system's dialog that asks where to save a file, [title] over it and [name] in its field; null when it is cancelled. It is modal: the window
 * waits for it, as it does on macOS with any application.
 */
internal fun chooseSaveFile(title: String, name: String): Path? {
    val dialog = FileDialog(null as Frame?, title, FileDialog.SAVE)
    dialog.file = name
    dialog.isVisible = true
    val file = dialog.file ?: return null
    return Paths.get(dialog.directory, file)
}

/** The system's dialog that chooses files to open, images by default; empty when it is cancelled. */
internal fun chooseFiles(title: String, images: Boolean = true): List<Path> {
    val dialog = FileDialog(null as Frame?, title, FileDialog.LOAD)
    dialog.isMultipleMode = true
    if (images) dialog.setFilenameFilter { _, n -> n.lowercase().let { it.endsWith(".png") || it.endsWith(".jpg") || it.endsWith(".jpeg") || it.endsWith(".webp") } }
    dialog.isVisible = true
    return dialog.files.map { it.toPath() }
}

/**
 * The system's dialog that chooses a folder (macOS' own, told to choose folders: `apple.awt.fileDialogForDirectories`), [start] first; null when
 * it is cancelled.
 */
internal fun chooseFolder(title: String, start: Path? = null): Path? {
    val property = "apple.awt.fileDialogForDirectories"
    System.setProperty(property, "true")
    try {
        val dialog = FileDialog(null as Frame?, title, FileDialog.LOAD)
        start?.let { dialog.directory = it.toString() }
        dialog.isVisible = true
        val file = dialog.file ?: return null
        return Paths.get(dialog.directory, file)
    } finally {
        System.clearProperty(property)
    }
}

/** [name] made a file name: without the characters that a file system refuses, or [fallback] when nothing is left. */
internal fun safeFileName(name: String, fallback: String): String =
    name.replace(Regex("[/\\\\:*?\"<>|]"), "-").trim().ifEmpty { fallback }

/**
 * The first name of [base] and [extension] that is neither in [folder] nor in [used] ("Phare.png", then "Phare 2.png"…), added to [used]: the
 * names of an export of several files, none of which overwrites another.
 */
internal fun freeFileName(folder: Path, base: String, extension: String, used: MutableSet<String>): String {
    val name = generateSequence(1) { it + 1 }
        .map { if (it == 1) "$base.$extension" else "$base $it.$extension" }
        .first { it !in used && !java.nio.file.Files.exists(folder.resolve(it)) }
    used += name
    return name
}

/** Puts [text] in the system's clipboard. */
internal fun copyToClipboard(text: String) {
    Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)
}

/** Shows [folder] in the Finder. */
internal fun reveal(folder: Path) {
    runCatching {
        if (System.getProperty("os.name").startsWith("Mac")) {
            ProcessBuilder("open", "-R", folder.toString()).start()
        } else {
            java.awt.Desktop.getDesktop().open(folder.toFile())
        }
    }
}

/** Opens [uri] in the browser. */
internal fun browse(uri: String) {
    runCatching { java.awt.Desktop.getDesktop().browse(java.net.URI(uri)) }
}
