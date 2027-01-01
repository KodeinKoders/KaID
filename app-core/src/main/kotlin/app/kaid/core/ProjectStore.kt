package app.kaid.core

import org.slf4j.LoggerFactory
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import kotlin.io.path.extension
import kotlin.io.path.isRegularFile
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.name

/**
 * A project's folder: `project.json`, the tree of its discussions ([Project]), and `images/`, the PNG files of its images, masks, references and
 * thoughts' images.
 *
 * Images are never written over: each has a file of its own, named by a new id, which the nodes name ([Image.file]); a file that no node names any
 * more is deleted when the project is saved ([collect]).
 */
public class ProjectStore(public val folder: Path) {
    private val file = JsonFile(folder.resolve(PROJECT_FILE), Project.serializer(), ::Project, "the project is empty")

    public val images: Path get() = folder.resolve("images")

    /** The project's name: its folder's. */
    public val name: String get() = folder.fileName?.toString() ?: folder.toString()

    /**
     * Reads `project.json`, without what a call that did not end left (a turn or a frame whose images never came, when KaID quit while it ran):
     * the calls do not go on after a launch.
     */
    public fun load(): Project {
        var project = file.load().migrated()
        project.nodes.forEach { node ->
            node.turns.filter { it.images.isEmpty() }.forEach { project = project.abandon(it.id) }
            node.frames.filter { it.versions.isEmpty() }.forEach { project = project.abandon(it.id) }
        }
        // The calls that did not end leave fewer images than they asked.
        project = project.copy(
            nodes = project.nodes.map { node ->
                node.copy(
                    turns = node.turns.map { it.copy(count = it.images.size) },
                    frames = node.frames.map { it.copy(count = it.versions.size, retained = it.retained.coerceIn(0, (it.versions.size - 1).coerceAtLeast(0))) },
                )
            },
        )
        return project
    }

    /** Writes `project.json` durably. */
    @Synchronized
    public fun save(project: Project) {
        file.save(project)
    }

    /** The path of the image file [name] ([Image.file]). */
    public fun image(name: String): Path = images.resolve(name)

    /** Writes [bytes], a PNG (or another format, by [extension]), as a new file of `images/`, and returns its name. */
    public fun writeImage(bytes: ByteArray, extension: String = "png"): String {
        Files.createDirectories(images)
        val name = "${shortId()}.$extension"
        val temporary = images.resolve("$name.tmp")
        Files.write(temporary, bytes)
        Files.move(temporary, images.resolve(name), StandardCopyOption.ATOMIC_MOVE)
        return name
    }

    /** Copies the file [source] (a file that the user gave with a prompt) into `images/`, with its extension, and returns its name. */
    public fun importFile(source: Path): PromptFile {
        val extension = source.extension.lowercase().ifEmpty { "bin" }
        val name = source.fileName.toString()
        val bytes = Files.readAllBytes(source)
        return PromptFile(writeImage(bytes, extension), name, mimeTypeOf(name), bytes.size.toLong())
    }

    /**
     * Copies the image [source], which the user brought to start a strip from, into `images/` as KaID keeps images ([normalizeImage]: a PNG or a
     * JPEG as it is, turned upright when its EXIF says so, another format as a PNG, [convert] making one of what ImageIO does not read).
     *
     * @throws NotAnImage when it is not an image that KaID reads.
     */
    public fun importImage(source: Path, convert: (ByteArray) -> ByteArray? = { null }): ImportedImage {
        val (bytes, extension, decoded) = normalizeImage(Files.readAllBytes(source), convert)
        return ImportedImage(writeImage(bytes, extension), decoded.width, decoded.height)
    }

    /**
     * Deletes the files of `images/` that [project] does not name: those of the images, versions and nodes that were deleted. A file being
     * written ([writeImage]'s temporary one) is not one of them; one written but not yet named (a call whose image came between the save and this)
     * is kept for a while ([graceMillis]), as the files of [keep] (the references of a prompt being written).
     */
    public fun collect(project: Project, keep: Set<String> = emptySet(), graceMillis: Long = 10 * 60 * 1000L, now: Long = System.currentTimeMillis()) {
        if (!Files.isDirectory(images)) return
        val used = project.files() + keep
        images.listDirectoryEntries().filter { it.isRegularFile() && it.extension != "tmp" && it.name !in used }.forEach { path ->
            try {
                if (now - Files.getLastModifiedTime(path).toMillis() > graceMillis) Files.deleteIfExists(path)
            } catch (e: Exception) {
                logger.warn("Cannot delete {}", path, e)
            }
        }
    }

    public companion object {
        public const val PROJECT_FILE: String = "project.json"

        private val logger = LoggerFactory.getLogger(ProjectStore::class.java)

        /** Whether [folder] is a project: it has a `project.json`. */
        public fun isProject(folder: Path): Boolean = Files.isRegularFile(folder.resolve(PROJECT_FILE))

        /** The projects in [folder] (the projects' folder), the last modified first. */
        public fun list(folder: Path): List<Path> {
            if (!Files.isDirectory(folder)) return emptyList()
            return folder.listDirectoryEntries().filter(::isProject).sortedByDescending {
                Files.getLastModifiedTime(it.resolve(PROJECT_FILE)).toMillis()
            }
        }

        /** A folder in [parent] for a new project called [name], which does not exist yet (`name 2`, `name 3`… when it does). */
        public fun newFolder(parent: Path, name: String): Path {
            val clean = name.trim().replace(Regex("[/\\\\:*?\"<>|]"), "-").ifEmpty { "Projet" }
            var candidate = parent.resolve(clean)
            var n = 2
            while (Files.exists(candidate)) candidate = parent.resolve("$clean ${n++}")
            return candidate
        }

        /** Creates the project [folder], empty. */
        public fun create(folder: Path): ProjectStore {
            Files.createDirectories(folder.resolve("images"))
            return ProjectStore(folder).also { it.save(Project()) }
        }
    }
}
