package app.kaid.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.nio.file.Path
import java.nio.file.Paths

/** The theme of KaID's windows: Jewel's Int UI, light or dark, or the one of the system. */
@Serializable
public enum class ThemeChoice {
    @SerialName("dark") Dark,
    @SerialName("light") Light,
    @SerialName("system") System,
}

/** The language of KaID's interface. */
@Serializable
public enum class Language(public val tag: String) {
    @SerialName("fr") French("fr"),
    @SerialName("en") English("en"),
    ;

    public companion object {
        /** The language of the system's locale, when KaID speaks it; French otherwise (KaID's first language). */
        public fun ofSystem(locale: java.util.Locale = java.util.Locale.getDefault()): Language =
            entries.firstOrNull { it.tag == locale.language } ?: French
    }
}

/**
 * What the user chose in the settings. The API key is not here: it is in the system's keychain ([SecretStore]).
 *
 * @property defaultModel The model that a new discussion starts with.
 * @property showThoughts Whether a new discussion asks for the model's thoughts (`includeThoughts`).
 * @property keepThoughts Whether the thoughts are kept in the project once the image came (else they are only shown while it is made).
 * @property language French until the user chooses: KaID speaks French first. Null for the system's ([Language.ofSystem]).
 * @property projectsFolder Where new projects are made; null for the default one ([KaidDirectories.defaultProjects]).
 * @property parallelImages How many images a new prompt makes in parallel: the last count that the user chose, 1 until then.
 * @property parallelVersions How many versions a change of an image makes in parallel: the last count that the user chose, 1 until then.
 * @property segmentationThinking The thinking level of a segmentation and of the mask editor's object tool: the last one chosen, minimal until then.
 * @property customFormat The last custom format written in the right panel ([Formats]), null until one is.
 * @property updateCheck How often KaID looks for a new version of itself (see [UpdatePolicy]: an organization may impose it).
 * @property updateAction What it does with one that it finds.
 */
@Serializable
public data class Settings(
    val defaultModel: String = ImageModels.default.id,
    val showThoughts: Boolean = true,
    val keepThoughts: Boolean = true,
    val theme: ThemeChoice = ThemeChoice.Dark,
    val language: Language? = Language.French,
    val projectsFolder: String? = null,
    /** Whether the user went through the welcome screen once (its "Commencer"). */
    val welcomed: Boolean = false,
    val parallelImages: Int = 1,
    val parallelVersions: Int = 1,
    val segmentationThinking: String = "minimal",
    val customFormat: String? = null,
    val updateCheck: UpdateCheck = UpdateCheck.DAILY,
    val updateAction: UpdateAction = UpdateAction.INSTALL_ON_QUIT,
) {
    public val effectiveLanguage: Language get() = language ?: Language.ofSystem()

    public fun projectsFolder(directories: KaidDirectories): Path = projectsFolder?.let { Paths.get(it) } ?: directories.defaultProjects
}

/**
 * What KaID keeps between launches, besides the settings: the projects that were open, and those opened before.
 *
 * @property open The folders of the projects whose windows were open when KaID quit, which open again at the next launch.
 * @property recent The folders of the projects opened lately, the last first.
 */
@Serializable
public data class AppState(
    val version: Int = 1,
    val settings: Settings = Settings(),
    val open: List<String> = emptyList(),
    val recent: List<String> = emptyList(),
) {
    /** [folder] first in the recent projects, at most [max] of them. */
    public fun opened(folder: Path, max: Int = 12): AppState {
        val path = folder.toAbsolutePath().normalize().toString()
        return copy(recent = (listOf(path) + recent.filter { it != path }).take(max))
    }
}

/** `settings.json`: the settings and the projects ([AppState]). */
public class AppStateFile(path: Path) {
    private val file = JsonFile(path, AppState.serializer(), ::AppState, "the settings are the default ones")

    public fun load(): AppState = file.load()

    public fun save(state: AppState): Unit = file.save(state)
}

/**
 * Where KaID keeps what it writes.
 *
 * @param support The directory of the application's files (`~/Library/Application Support/KaID` on macOS, `%APPDATA%\KaID` on Windows,
 * `~/.local/share/KaID` on Linux).
 * @param home The user's home, under which the projects are by default.
 * @param projects The default folder of the projects, when it is not `~/Pictures/KaID`: a tried KaID's keeps them in its own [support], and Linux's
 * pictures are in the folder that the desktop names in the user's language (`~/Images` in French).
 */
public class KaidDirectories(public val support: Path, public val home: Path, private val projects: Path? = null) {
    /** The settings and the open and recent projects ([AppStateFile]). */
    public val stateFile: Path get() = support.resolve("settings.json")

    /** Where each project's window was, how big ([WindowGeometries]). */
    public val windowsFile: Path get() = support.resolve("windows.json")

    /** The new versions of KaID while they are downloaded, and what the updates keep (the time of the last look). */
    public val updates: Path get() = support.resolve("updates")

    /** KaID's log, a file per launch. */
    public val logs: Path get() = support.resolve("logs")

    /**
     * The default folder of the projects: `~/Pictures/KaID` (the `KaID` of the desktop's pictures on Linux), or the `Projects` of the support
     * directory that `kaid.support` names.
     */
    public val defaultProjects: Path get() = projects ?: home.resolve("Pictures").resolve("KaID")

    public companion object {
        /**
         * The directories of the user that runs KaID, or those that the system property `kaid.support` names (the tests', a tried KaID's): its
         * projects are then in its `Projects` folder, away from the user's.
         */
        public fun ofUser(): KaidDirectories {
            val home = Paths.get(System.getProperty("user.home"))
            System.getProperty("kaid.support")?.let { Paths.get(it) }?.let { return KaidDirectories(it, home, it.resolve("Projects")) }
            val os = System.getProperty("os.name").lowercase()
            val support = run {
                when {
                    "mac" in os -> home.resolve("Library").resolve("Application Support").resolve("KaID")
                    "win" in os -> Paths.get(System.getenv("APPDATA") ?: home.resolve("AppData").resolve("Roaming").toString()).resolve("KaID")
                    // As KaSH's and KaTTY's: next to the installed copy (`KaID-app`, see LinuxInstall.kt), apart from it.
                    else -> Paths.get(System.getenv("XDG_DATA_HOME")?.takeIf { it.isNotEmpty() } ?: home.resolve(".local").resolve("share").toString()).resolve("KaID")
                }
            }
            if ("linux" in os) return KaidDirectories(support, home, linuxPictures(home).resolve("KaID"))
            return KaidDirectories(support, home)
        }

        /** The desktop's folder of pictures, as `user-dirs.dirs` of the XDG names it; `~/Pictures` when it names none. */
        private fun linuxPictures(home: Path): Path {
            val config = Paths.get(System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotEmpty() } ?: home.resolve(".config").toString())
            val text = try {
                java.nio.file.Files.readString(config.resolve("user-dirs.dirs"))
            } catch (_: java.io.IOException) {
                null
            }
            return text?.let { xdgPicturesDir(home, it) } ?: home.resolve("Pictures")
        }
    }
}

/** Where a window was on the screen, how big, and whether it was maximized. */
@Serializable
public data class WindowGeometry(
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int,
    val maximized: Boolean = false,
)

/** `windows.json`: the geometry of each project's window, by the project's folder. */
@Serializable
public data class WindowGeometries(
    val version: Int = 1,
    val projects: Map<String, WindowGeometry> = emptyMap(),
)

public class WindowGeometriesFile(path: Path) {
    private val file = JsonFile(path, WindowGeometries.serializer(), ::WindowGeometries, "the windows open where the system puts them", keepUnreadable = false)

    public fun load(): WindowGeometries = file.load()

    public fun save(value: WindowGeometries): Unit = file.save(value)
}

/**
 * The folder of pictures that [text] says, the content of `user-dirs.dirs` of the XDG (its line `XDG_PICTURES_DIR="$HOME/Images"`): under [home]
 * or absolute. Null when it says none, or the home itself, which is how it turns the folder off.
 */
internal fun xdgPicturesDir(home: Path, text: String): Path? {
    val value = text.lineSequence().map { it.trim() }.firstOrNull { it.startsWith("XDG_PICTURES_DIR=") }
        ?.substringAfter('=')?.trim()?.removeSurrounding("\"")?.trimEnd('/') ?: return null
    return when {
        value.startsWith("\$HOME/") -> home.resolve(value.removePrefix("\$HOME/"))
        value.startsWith("/") -> Paths.get(value)
        else -> null
    }
}
