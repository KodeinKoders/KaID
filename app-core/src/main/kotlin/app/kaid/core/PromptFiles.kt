package app.kaid.core

import kotlinx.serialization.Serializable

/**
 * A file given to the model with a prompt: an image, a text, a PDF, a sound, a video. It is copied in the project's folder, where [file] names it,
 * and keeps the [name] it had, which the windows show.
 *
 * @property mimeType What the file is ([mimeTypeOf] its name), which says how it is sent: an image or another file as data, a text as text.
 * @property size Its size in bytes, which a call limits; 0 for a reference image of an older project, small enough.
 */
@Serializable
public data class PromptFile(val file: String, val name: String, val mimeType: String, val size: Long = 0) {
    /** Whether the file is an image: one of the images that a call takes at most. */
    public val isImage: Boolean get() = mimeType.startsWith("image/")

    /** Whether the file is a text, sent as a text part of the prompt, which every model reads. */
    public val isText: Boolean get() = mimeType.startsWith("text/") || mimeType in TEXT_TYPES

    public companion object {
        /** A file of the project, from before the files of a prompt: a reference image, a mask. */
        public fun of(file: String): PromptFile = PromptFile(file, file, mimeTypeOf(file))
    }
}

/** The types that are texts, though not `text/…`. */
private val TEXT_TYPES = setOf("application/json", "application/xml", "application/x-yaml", "application/toml", "application/x-sh")

/** The extensions of the texts that have no type of their own: code, configuration. They are sent as plain text. */
private val PLAIN_TEXTS = setOf(
    "txt", "log", "adoc", "rst", "tex", "kt", "kts", "java", "scala", "groovy", "gradle", "py", "js", "mjs", "ts", "tsx", "jsx", "swift", "c", "h",
    "cpp", "hpp", "cc", "m", "mm", "rs", "go", "rb", "php", "pl", "lua", "r", "sql", "ini", "cfg", "conf", "properties", "env", "css", "scss",
    "svg", "srt", "vtt",
)

/** The type of a file from its [name]'s extension; `application/octet-stream` for one that KaID does not know. */
public fun mimeTypeOf(name: String): String = when (val extension = name.substringAfterLast('.', "").lowercase()) {
    "png" -> "image/png"
    "jpg", "jpeg" -> "image/jpeg"
    "webp" -> "image/webp"
    "heic" -> "image/heic"
    "heif" -> "image/heif"
    "gif" -> "image/gif"
    "pdf" -> "application/pdf"
    "md", "markdown" -> "text/markdown"
    "csv" -> "text/csv"
    "tsv" -> "text/tab-separated-values"
    "html", "htm" -> "text/html"
    "xml" -> "application/xml"
    "json" -> "application/json"
    "yaml", "yml" -> "application/x-yaml"
    "toml" -> "application/toml"
    "sh", "zsh", "bash" -> "application/x-sh"
    "wav" -> "audio/wav"
    "mp3" -> "audio/mp3"
    "aac" -> "audio/aac"
    "ogg" -> "audio/ogg"
    "flac" -> "audio/flac"
    "aiff", "aif" -> "audio/aiff"
    "m4a" -> "audio/mp4"
    "mp4", "m4v" -> "video/mp4"
    "mov" -> "video/quicktime"
    "webm" -> "video/webm"
    "mpeg", "mpg" -> "video/mpeg"
    "avi" -> "video/x-msvideo"
    else -> if (extension in PLAIN_TEXTS) "text/plain" else "application/octet-stream"
}

/** [this] with the reference images of an older project as files of their prompts ([Params.migrated]). */
internal fun Project.migrated(): Project = copy(
    nodes = nodes.map { node ->
        node.copy(
            turns = node.turns.map { turn -> turn.copy(params = turn.params.migrated(), images = turn.images.map { it.copy(params = it.params?.migrated()) }) },
            frames = node.frames.map { frame ->
                frame.copy(params = frame.params.migrated(), versions = frame.versions.map { it.copy(params = it.params?.migrated()) })
            },
        )
    },
)
