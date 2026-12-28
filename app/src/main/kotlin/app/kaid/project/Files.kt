package app.kaid.project

import app.kaid.platform.linux.choosePortalFile
import app.kaid.platform.linux.showInFileManager
import java.awt.FileDialog
import java.awt.Frame
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.nio.file.Path
import java.nio.file.Paths

/**
 * The system's dialog that asks where to save a file, [title] over it and [name] in its field; null when it is cancelled. It is modal: the window
 * waits for it, as it does on macOS with any application. On Linux, the desktop's own (its portal), AWT's without one.
 */
internal fun chooseSaveFile(title: String, name: String): Path? {
    if (onLinux) choosePortalFile(title, null, save = true, name = name)?.let { return it.path }
    val dialog = FileDialog(null as Frame?, title, FileDialog.SAVE)
    dialog.file = name
    dialog.isVisible = true
    val file = dialog.file ?: return null
    return Paths.get(dialog.directory, file)
}

/**
 * The system's dialog that chooses files to open, images by default; empty when it is cancelled. On Linux, the desktop's own (its portal, which is
 * given no filter), AWT's without one.
 */
internal fun chooseFiles(title: String, images: Boolean = true): List<Path> {
    if (onLinux) choosePortalFile(title, null, directory = false, multiple = true)?.let { return it.paths }
    val dialog = FileDialog(null as Frame?, title, FileDialog.LOAD)
    dialog.isMultipleMode = true
    // Windows' dialog takes no filter, but a pattern as the file's name (KaSH's finding).
    if (images && onWindows) dialog.file = "*.png;*.jpg;*.jpeg;*.webp"
    if (images) dialog.setFilenameFilter { _, n -> n.lowercase().let { it.endsWith(".png") || it.endsWith(".jpg") || it.endsWith(".jpeg") || it.endsWith(".webp") } }
    dialog.isVisible = true
    return dialog.files.map { it.toPath() }
}

/**
 * The system's dialog that chooses a folder (macOS' own, told to choose folders: `apple.awt.fileDialogForDirectories`), [start] first; null when
 * it is cancelled. AWT's dialog of Windows only chooses files: there, Swing's, with the look of Windows. On Linux, the desktop's own (its portal),
 * Swing's without one, AWT's choosing only files there too.
 */
internal fun chooseFolder(title: String, start: Path? = null): Path? {
    if (onLinux) choosePortalFile(title, start?.toString())?.let { return it.path }
    if (onWindows || onLinux) return chooseFolderWithSwing(title, start)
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

private val onWindows = System.getProperty("os.name").startsWith("Windows")
private val onLinux = System.getProperty("os.name").startsWith("Linux")

/** Swing's dialog of folders, in the look of the system (once: it is Swing's, which nothing else of KaID uses). */
private fun chooseFolderWithSwing(title: String, start: Path?): Path? {
    if (javax.swing.UIManager.getLookAndFeel().javaClass.name != javax.swing.UIManager.getSystemLookAndFeelClassName()) {
        runCatching { javax.swing.UIManager.setLookAndFeel(javax.swing.UIManager.getSystemLookAndFeelClassName()) }
    }
    val chooser = javax.swing.JFileChooser(start?.toFile()).apply {
        dialogTitle = title
        fileSelectionMode = javax.swing.JFileChooser.DIRECTORIES_ONLY
        isAcceptAllFileFilterUsed = false
    }
    return if (chooser.showOpenDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) chooser.selectedFile?.toPath() else null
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

/** Shows [folder] chosen in the Finder, in File Explorer, or in the file manager of Linux (its folder opened when it cannot be asked). */
internal fun reveal(folder: Path) {
    runCatching {
        val os = System.getProperty("os.name")
        if (os.startsWith("Mac")) {
            ProcessBuilder("open", "-R", folder.toString()).start()
        } else if (os.startsWith("Windows")) {
            // Two arguments: Java quotes one that has a space, and File Explorer reads "/select,C:\a b" as another folder (KaTTY's finding).
            ProcessBuilder("explorer", "/select,", folder.toAbsolutePath().toString()).start()
        } else if (!showInFileManager(folder)) {
            java.awt.Desktop.getDesktop().open((folder.toAbsolutePath().parent ?: folder).toFile())
        }
    }
}

/** Opens [uri] in the browser. */
internal fun browse(uri: String) {
    runCatching { java.awt.Desktop.getDesktop().browse(java.net.URI(uri)) }
}
